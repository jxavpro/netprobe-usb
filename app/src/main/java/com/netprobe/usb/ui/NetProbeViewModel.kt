package com.netprobe.usb.ui

import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.netprobe.usb.model.CapturePhase
import com.netprobe.usb.model.DiscoveryNeighbor
import com.netprobe.usb.model.EthernetLinkState
import com.netprobe.usb.model.PingTestResult
import com.netprobe.usb.model.ReachabilityStatus
import com.netprobe.usb.model.UsbCaptureState
import com.netprobe.usb.model.UsbNicInfo
import com.netprobe.usb.network.EthernetMonitor
import com.netprobe.usb.network.PingEngine
import com.netprobe.usb.network.ReportFormatter
import com.netprobe.usb.protocol.EthernetFrameParser
import com.netprobe.usb.protocol.SampleFrames
import com.netprobe.usb.usb.UsbDiscoveryEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NetProbeUiState(
    val usbNics: List<UsbNicInfo> = emptyList(),
    val selectedUsbDeviceId: Int? = null,
    val linkState: EthernetLinkState = EthernetLinkState(),
    val captureState: UsbCaptureState = UsbCaptureState(),
    val neighbors: List<DiscoveryNeighbor> = emptyList(),
    val gatewayPing: PingTestResult? = null,
    val internetTarget: String = "1.1.1.1",
    val internetPing: PingTestResult? = null,
    val isRunningFullTest: Boolean = false
) {
    val selectedUsbNic: UsbNicInfo?
        get() = usbNics.firstOrNull { it.deviceId == selectedUsbDeviceId } ?: usbNics.firstOrNull()
}

class NetProbeViewModel(application: Application) : AndroidViewModel(application) {

    private val context: Context = application.applicationContext
    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val ethernetMonitor = EthernetMonitor(connectivityManager)
    private val pingEngine = PingEngine(connectivityManager)
    private val usbDiscoveryEngine = UsbDiscoveryEngine(usbManager)

    private val _uiState = MutableStateFlow(NetProbeUiState())
    val uiState: StateFlow<NetProbeUiState> = _uiState.asStateFlow()

    private var pendingStartCaptureAfterPermission = false

    private val usbPermissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (intent.action != ACTION_USB_PERMISSION) return
            val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            }
            val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
            refreshDevices()

            if (granted && device != null && pendingStartCaptureAfterPermission) {
                pendingStartCaptureAfterPermission = false
                beginUsbCapture(device)
            } else if (!granted) {
                pendingStartCaptureAfterPermission = false
                _uiState.update {
                    it.copy(
                        isRunningFullTest = false,
                        captureState = UsbCaptureState(
                            phase = CapturePhase.ERROR,
                            statusMessage = "USB Host permission was denied. Allow access to sniff CDP / LLDP."
                        )
                    )
                }
            }
        }
    }

    private val usbAttachDetachReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    refreshDevices()
                    ethernetMonitor.refreshNow()
                    _uiState.update { state ->
                        state.copy(
                            captureState = state.captureState.copy(needsReplugForKernelEth = false)
                        )
                    }
                }

                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    stopDiscoveryCapture()
                    refreshDevices()
                    ethernetMonitor.refreshNow()
                }
            }
        }
    }

    init {
        registerReceivers()
        ethernetMonitor.start()
        viewModelScope.launch {
            ethernetMonitor.linkState.collect { link ->
                _uiState.update { state ->
                    state.copy(
                        linkState = link,
                        captureState = if (link.isConnected) {
                            state.captureState.copy(needsReplugForKernelEth = false)
                        } else {
                            state.captureState
                        }
                    )
                }
            }
        }
        refreshDevices()
    }

    fun refreshAll() {
        refreshDevices()
        ethernetMonitor.refreshNow()
    }

    fun refreshDevices() {
        val nics = usbDiscoveryEngine.listConnectedNics()
        _uiState.update { state ->
            val selectedId = state.selectedUsbDeviceId?.takeIf { id -> nics.any { it.deviceId == id } }
                ?: nics.firstOrNull()?.deviceId
            state.copy(
                usbNics = nics,
                selectedUsbDeviceId = selectedId
            )
        }
    }

    fun selectUsbNic(deviceId: Int) {
        _uiState.update { it.copy(selectedUsbDeviceId = deviceId) }
    }

    fun updateInternetTarget(target: String) {
        _uiState.update { it.copy(internetTarget = target) }
    }

    /**
     * Runs the full recommended non-root test flow:
     * 1. Ping Gateway & Internet while Android OS owns eth0.
     * 2. Claim USB NIC via Android USB Host API to listen for CDP / LLDP frames.
     */
    fun runFullNetworkTest() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningFullTest = true) }
            refreshAll()

            val link = _uiState.value.linkState
            if (link.isConnected) {
                val gw = link.ipv4Gateway
                if (!gw.isNullOrBlank()) {
                    executeGatewayPingInternal(gw)
                }
                executeInternetPingInternal(_uiState.value.internetTarget)
            }

            _uiState.update { it.copy(isRunningFullTest = false) }
            startDiscoveryCapture()
        }
    }

    fun pingGateway() {
        val gw = _uiState.value.linkState.ipv4Gateway
        if (gw.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    gatewayPing = PingTestResult(
                        target = "Gateway",
                        status = ReachabilityStatus.ERROR,
                        errorMessage = "No IPv4 default gateway detected on USB Ethernet."
                    )
                )
            }
            return
        }
        viewModelScope.launch {
            executeGatewayPingInternal(gw)
        }
    }

    fun pingInternet(overrideTarget: String? = null) {
        val target = (overrideTarget ?: _uiState.value.internetTarget).trim()
        if (overrideTarget != null) {
            _uiState.update { it.copy(internetTarget = target) }
        }
        viewModelScope.launch {
            executeInternetPingInternal(target)
        }
    }

    fun startDiscoveryCapture() {
        refreshDevices()
        val nic = _uiState.value.selectedUsbNic
        if (nic == null) {
            _uiState.update {
                it.copy(
                    captureState = UsbCaptureState(
                        phase = CapturePhase.ERROR,
                        statusMessage = "No USB Ethernet adapter detected. Connect a USB-C / OTG NIC first."
                    )
                )
            }
            return
        }

        val device = usbDiscoveryEngine.findDeviceById(nic.deviceId)
        if (device == null) {
            _uiState.update {
                it.copy(
                    captureState = UsbCaptureState(
                        phase = CapturePhase.ERROR,
                        statusMessage = "Selected USB NIC is no longer attached."
                    )
                )
            }
            return
        }

        if (usbManager.hasPermission(device)) {
            beginUsbCapture(device)
        } else {
            pendingStartCaptureAfterPermission = true
            _uiState.update {
                it.copy(
                    captureState = UsbCaptureState(
                        phase = CapturePhase.REQUESTING_PERMISSION,
                        statusMessage = "Approve the Android USB Host permission prompt to capture CDP / LLDP..."
                    )
                )
            }
            val permissionIntent = Intent(ACTION_USB_PERMISSION).apply {
                setPackage(context.packageName)
            }
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getBroadcast(context, 0, permissionIntent, flags)
            usbManager.requestPermission(device, pendingIntent)
        }
    }

    fun stopDiscoveryCapture() {
        pendingStartCaptureAfterPermission = false
        usbDiscoveryEngine.stopCapture()
        _uiState.update { state ->
            val wasListening = state.captureState.phase == CapturePhase.LISTENING ||
                state.captureState.phase == CapturePhase.INITIALIZING_USB
            state.copy(
                captureState = state.captureState.copy(
                    phase = if (wasListening) CapturePhase.STOPPED else CapturePhase.IDLE,
                    statusMessage = if (wasListening) {
                        "USB capture stopped. Unplug and replug the USB NIC if Android Ethernet does not auto-reconnect."
                    } else {
                        state.captureState.statusMessage
                    }
                )
            )
        }
    }

    fun loadSampleDiscoveryFrames() {
        val sampleLldp = EthernetFrameParser.parseFrame(SampleFrames.buildSampleLldpFrame())
        val sampleCdp = EthernetFrameParser.parseFrame(SampleFrames.buildSampleCdpFrame())
        val decoded = listOfNotNull(sampleLldp, sampleCdp)
        _uiState.update { state ->
            state.copy(
                neighbors = decoded,
                captureState = state.captureState.copy(
                    discoveryFramesDecoded = decoded.size,
                    statusMessage = "Loaded sample CDP & LLDP frames (demo preview)."
                )
            )
        }
    }

    fun clearResults() {
        _uiState.update { state ->
            state.copy(
                neighbors = emptyList(),
                gatewayPing = null,
                internetPing = null,
                captureState = if (state.captureState.phase == CapturePhase.LISTENING) {
                    state.captureState.copy(discoveryFramesDecoded = 0)
                } else {
                    UsbCaptureState()
                }
            )
        }
    }

    fun buildShareReport(): String {
        val s = _uiState.value
        return ReportFormatter.buildTextReport(
            usbNic = s.selectedUsbNic,
            linkState = s.linkState,
            neighbors = s.neighbors,
            gatewayPing = s.gatewayPing,
            internetPing = s.internetPing
        )
    }

    private suspend fun executeGatewayPingInternal(gatewayIp: String) {
        _uiState.update {
            it.copy(
                gatewayPing = PingTestResult(
                    target = gatewayIp,
                    boundInterface = it.linkState.interfaceName,
                    status = ReachabilityStatus.RUNNING
                )
            )
        }
        val result = pingEngine.pingOverEthernet(
            target = gatewayIp,
            ethernetNetwork = ethernetMonitor.activeEthernetNetwork,
            linkState = _uiState.value.linkState,
            count = 4,
            timeoutSec = 2,
            enableTcpFallback = false
        )
        _uiState.update { it.copy(gatewayPing = result) }
    }

    private suspend fun executeInternetPingInternal(target: String) {
        _uiState.update {
            it.copy(
                internetPing = PingTestResult(
                    target = target,
                    boundInterface = it.linkState.interfaceName,
                    status = ReachabilityStatus.RUNNING
                )
            )
        }
        val result = pingEngine.pingOverEthernet(
            target = target,
            ethernetNetwork = ethernetMonitor.activeEthernetNetwork,
            linkState = _uiState.value.linkState,
            count = 4,
            timeoutSec = 2,
            enableTcpFallback = true
        )
        _uiState.update { it.copy(internetPing = result) }
    }

    private fun beginUsbCapture(device: UsbDevice) {
        usbDiscoveryEngine.startCapture(
            scope = viewModelScope,
            device = device,
            onStateChange = { newState ->
                _uiState.update { it.copy(captureState = newState) }
            },
            onNeighborDecoded = { neighbor ->
                _uiState.update { state ->
                    val updated = state.neighbors
                        .filterNot { it.protocol == neighbor.protocol && it.sourceMac == neighbor.sourceMac }
                        .toMutableList()
                    updated.add(0, neighbor)
                    state.copy(neighbors = updated)
                }
            }
        )
    }

    private fun registerReceivers() {
        val permFilter = IntentFilter(ACTION_USB_PERMISSION)
        ContextCompat.registerReceiver(
            context,
            usbPermissionReceiver,
            permFilter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        val usbEventsFilter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(
            context,
            usbAttachDetachReceiver,
            usbEventsFilter,
            ContextCompat.RECEIVER_EXPORTED
        )
    }

    override fun onCleared() {
        super.onCleared()
        usbDiscoveryEngine.stopCapture()
        ethernetMonitor.stop()
        runCatching { context.unregisterReceiver(usbPermissionReceiver) }
        runCatching { context.unregisterReceiver(usbAttachDetachReceiver) }
    }

    companion object {
        private const val ACTION_USB_PERMISSION = "com.netprobe.usb.USB_PERMISSION"
    }
}
