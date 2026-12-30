package com.netprobe.usb.usb

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.netprobe.usb.model.CapturePhase
import com.netprobe.usb.model.DiscoveryNeighbor
import com.netprobe.usb.model.UsbCaptureState
import com.netprobe.usb.model.UsbNicInfo
import com.netprobe.usb.protocol.EthernetFrameParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Orchestrates non-rooted USB Host L2 packet capture to decode CDP and LLDP frames
 * directly from a plugged-in USB Ethernet NIC.
 */
class UsbDiscoveryEngine(
    private val usbManager: UsbManager
) {
    private var captureJob: Job? = null
    private var timerJob: Job? = null

    fun listConnectedNics(): List<UsbNicInfo> {
        return usbManager.deviceList.values
            .filter { UsbNicClassifier.isLikelyUsbNic(it) }
            .sortedBy { it.deviceId }
            .map { device ->
                val family = UsbNicClassifier.classify(device)
                val hasCdc = UsbNicClassifier.findCdcEcmConfiguration(device) != null
                val productName = device.productName?.takeIf { it.isNotBlank() }
                    ?: family.displayName
                UsbNicInfo(
                    deviceId = device.deviceId,
                    deviceName = device.deviceName,
                    vendorId = device.vendorId,
                    productId = device.productId,
                    productLabel = productName,
                    manufacturerName = device.manufacturerName?.takeIf { it.isNotBlank() },
                    chipsetName = if (hasCdc && family != UsbChipsetFamily.CDC_ECM) {
                        "${family.displayName} (CDC-ECM capable)"
                    } else {
                        family.displayName
                    },
                    hasPermission = usbManager.hasPermission(device),
                    supportsCdcEcm = hasCdc
                )
            }
    }

    fun findDeviceById(deviceId: Int): UsbDevice? {
        return usbManager.deviceList.values.firstOrNull { it.deviceId == deviceId }
    }

    fun startCapture(
        scope: CoroutineScope,
        device: UsbDevice,
        onStateChange: (UsbCaptureState) -> Unit,
        onNeighborDecoded: (DiscoveryNeighbor) -> Unit
    ) {
        stopCapture()

        val startTimeMs = System.currentTimeMillis()
        var currentState = UsbCaptureState(
            phase = CapturePhase.INITIALIZING_USB,
            statusMessage = "Claiming USB NIC via Android USB Host API..."
        )
        onStateChange(currentState)

        captureJob = scope.launch(Dispatchers.IO) {
            val connection = usbManager.openDevice(device)
            if (connection == null) {
                onStateChange(
                    UsbCaptureState(
                        phase = CapturePhase.ERROR,
                        statusMessage = "Unable to open USB device. Grant USB permission and retry."
                    )
                )
                return@launch
            }

            val driver = selectAndOpenDriver(device, connection)
            if (driver == null) {
                connection.close()
                onStateChange(
                    UsbCaptureState(
                        phase = CapturePhase.ERROR,
                        statusMessage = "Could not claim a bulk-IN USB Ethernet interface on this adapter."
                    )
                )
                return@launch
            }

            var totalFrames = 0L
            var decodedCount = 0

            currentState = UsbCaptureState(
                phase = CapturePhase.LISTENING,
                activeDriverName = driver.driverName,
                elapsedSeconds = 0,
                totalFramesRead = 0L,
                discoveryFramesDecoded = 0,
                statusMessage = "Listening for CDP (every 60s) and LLDP (every 30s) on ${driver.driverName}...",
                needsReplugForKernelEth = true
            )
            onStateChange(currentState)

            timerJob = scope.launch(Dispatchers.Default) {
                while (isActive) {
                    delay(1000L)
                    val elapsed = ((System.currentTimeMillis() - startTimeMs) / 1000L).toInt()
                    onStateChange(
                        currentState.copy(
                            elapsedSeconds = elapsed,
                            totalFramesRead = totalFrames,
                            discoveryFramesDecoded = decodedCount
                        )
                    )
                }
            }

            val readBuffer = ByteArray(16384)
            try {
                while (isActive) {
                    val frames = driver.readFrames(readBuffer, timeoutMs = 400)
                    if (frames.isEmpty()) continue

                    for (frame in frames) {
                        totalFrames++
                        val directNeighbor = EthernetFrameParser.parseFrame(frame)
                        if (directNeighbor != null) {
                            decodedCount++
                            onNeighborDecoded(directNeighbor)
                            currentState = currentState.copy(
                                elapsedSeconds = ((System.currentTimeMillis() - startTimeMs) / 1000L).toInt(),
                                totalFramesRead = totalFrames,
                                discoveryFramesDecoded = decodedCount,
                                statusMessage = "Decoded ${directNeighbor.protocol.name} from ${directNeighbor.switchName ?: directNeighbor.sourceMac}"
                            )
                            onStateChange(currentState)
                        } else if (driver is HeuristicRawDriver || frame.size >= 40) {
                            // Safety-net signature scan in case a vendor variant prepends extra bytes
                            val scanned = EthernetFrameParser.scanRawBufferForDiscoveryFrames(frame, frame.size)
                            for (neighbor in scanned) {
                                decodedCount++
                                onNeighborDecoded(neighbor)
                                currentState = currentState.copy(
                                    elapsedSeconds = ((System.currentTimeMillis() - startTimeMs) / 1000L).toInt(),
                                    totalFramesRead = totalFrames,
                                    discoveryFramesDecoded = decodedCount,
                                    statusMessage = "Decoded ${neighbor.protocol.name} from ${neighbor.switchName ?: neighbor.sourceMac}"
                                )
                                onStateChange(currentState)
                            }
                        }
                    }
                }
            } catch (_: CancellationException) {
                // Normal stop requested by user
            } catch (e: Exception) {
                onStateChange(
                    currentState.copy(
                        phase = CapturePhase.ERROR,
                        statusMessage = "USB capture interrupted: ${e.message ?: "I/O error"}"
                    )
                )
            } finally {
                timerJob?.cancel()
                timerJob = null
                runCatching { driver.close() }
                runCatching { connection.close() }
            }
        }
    }

    fun stopCapture() {
        timerJob?.cancel()
        timerJob = null
        captureJob?.cancel()
        captureJob = null
    }

    private fun selectAndOpenDriver(
        device: UsbDevice,
        connection: android.hardware.usb.UsbDeviceConnection
    ): UsbNicDriver? {
        val candidates = mutableListOf<UsbNicDriver>()
        val family = UsbNicClassifier.classify(device)

        // Prefer CDC-ECM when available (works cleanly on RTL8153 Config 2, AX88179A, and standard NICs)
        if (UsbNicClassifier.findCdcEcmConfiguration(device) != null) {
            candidates.add(CdcEcmDriver())
        }

        when (family) {
            UsbChipsetFamily.REALTEK_RTL815X -> candidates.add(RealtekRtl815xDriver())
            UsbChipsetFamily.ASIX_AX88179 -> candidates.add(AsixAx88179Driver())
            UsbChipsetFamily.ASIX_AX88772 -> candidates.add(AsixAx88772Driver())
            UsbChipsetFamily.CDC_ECM -> Unit
            UsbChipsetFamily.GENERIC_USB_NIC -> Unit
        }

        // Last-resort raw bulk-IN scanner for unknown USB NICs
        candidates.add(HeuristicRawDriver())

        for (driver in candidates) {
            if (runCatching { driver.open(device, connection) }.getOrDefault(false)) {
                return driver
            }
            runCatching { driver.close() }
        }
        return null
    }
}
