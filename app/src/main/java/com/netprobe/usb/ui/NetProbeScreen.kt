package com.netprobe.usb.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NetworkPing
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netprobe.usb.model.CapturePhase
import com.netprobe.usb.model.DiscoveryNeighbor
import com.netprobe.usb.model.DiscoveryProtocol
import com.netprobe.usb.model.EthernetLinkState
import com.netprobe.usb.model.PingTestResult
import com.netprobe.usb.model.ReachabilityStatus
import com.netprobe.usb.model.UsbCaptureState
import com.netprobe.usb.model.UsbNicInfo
import com.netprobe.usb.ui.theme.Amber400
import com.netprobe.usb.ui.theme.Emerald400
import com.netprobe.usb.ui.theme.Rose400
import com.netprobe.usb.ui.theme.Sky400
import com.netprobe.usb.ui.theme.Slate400
import com.netprobe.usb.ui.theme.Slate700
import com.netprobe.usb.ui.theme.Slate800
import com.netprobe.usb.ui.theme.Slate900
import com.netprobe.usb.ui.theme.Slate950
import com.netprobe.usb.ui.theme.Violet400
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetProbeScreen(
    state: NetProbeUiState,
    onRefresh: () -> Unit,
    onRunFullTest: () -> Unit,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onPingGateway: () -> Unit,
    onPingInternet: (String?) -> Unit,
    onTargetChanged: (String) -> Unit,
    onSelectUsbNic: (Int) -> Unit,
    onLoadSample: () -> Unit,
    onClear: () -> Unit,
    onBuildReport: () -> String,
    onShareReport: (String) -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var menuExpanded by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Slate950,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Slate900,
                    titleContentColor = Color.White
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Lan,
                            contentDescription = null,
                            tint = Sky400,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "NetProbe USB",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "CDP / LLDP • Gateway • Internet Tester",
                                style = MaterialTheme.typography.labelSmall,
                                color = Slate400
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = Slate400)
                    }
                    IconButton(
                        onClick = {
                            val report = onBuildReport()
                            clipboard.setText(AnnotatedString(report))
                            scope.launch {
                                snackbarHostState.showSnackbar("Network report copied to clipboard")
                            }
                        }
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy report", tint = Slate400)
                    }
                    IconButton(onClick = { onShareReport(onBuildReport()) }) {
                        Icon(Icons.Default.Share, contentDescription = "Share report", tint = Slate400)
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More options", tint = Slate400)
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Load Sample CDP & LLDP") },
                                leadingIcon = { Icon(Icons.Default.Science, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onLoadSample()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Clear Results") },
                                leadingIcon = { Icon(Icons.Default.DeleteOutline, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onClear()
                                }
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                HardwareStatusCard(
                    nics = state.usbNics,
                    selectedNic = state.selectedUsbNic,
                    linkState = state.linkState,
                    captureState = state.captureState,
                    isRunningFullTest = state.isRunningFullTest,
                    onSelectUsbNic = onSelectUsbNic,
                    onRunFullTest = onRunFullTest
                )
            }

            item {
                SwitchDiscoverySection(
                    captureState = state.captureState,
                    neighbors = state.neighbors,
                    hasUsbNic = state.selectedUsbNic != null,
                    onStartCapture = onStartCapture,
                    onStopCapture = onStopCapture
                )
            }

            item {
                GatewayAndIpSection(
                    linkState = state.linkState,
                    gatewayPing = state.gatewayPing,
                    needsReplug = state.captureState.needsReplugForKernelEth && !state.linkState.isConnected,
                    onPingGateway = onPingGateway
                )
            }

            item {
                InternetPingSection(
                    target = state.internetTarget,
                    linkState = state.linkState,
                    pingResult = state.internetPing,
                    onTargetChanged = onTargetChanged,
                    onPingInternet = onPingInternet
                )
            }

            item {
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun HardwareStatusCard(
    nics: List<UsbNicInfo>,
    selectedNic: UsbNicInfo?,
    linkState: EthernetLinkState,
    captureState: UsbCaptureState,
    isRunningFullTest: Boolean,
    onSelectUsbNic: (Int) -> Unit,
    onRunFullTest: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Slate900),
        border = BorderStroke(1.dp, Slate700),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPill(
                    icon = Icons.Default.Usb,
                    label = if (selectedNic != null) "USB NIC Detected" else "No USB NIC",
                    color = if (selectedNic != null) Emerald400 else Amber400
                )
                StatusPill(
                    icon = Icons.Default.Lan,
                    label = when {
                        linkState.isConnected -> "${linkState.interfaceName ?: "eth0"} UP"
                        captureState.phase == CapturePhase.LISTENING -> "USB Host Capture"
                        else -> "Ethernet Down"
                    },
                    color = when {
                        linkState.isConnected -> Emerald400
                        captureState.phase == CapturePhase.LISTENING -> Sky400
                        else -> Slate400
                    }
                )
            }

            if (selectedNic != null) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = selectedNic.productLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    Text(
                        text = "${selectedNic.chipsetName} • VID:PID ${selectedNic.vidPidHex}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = Slate400
                    )
                }

                if (nics.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        nics.forEach { nic ->
                            FilterChip(
                                selected = nic.deviceId == selectedNic.deviceId,
                                onClick = { onSelectUsbNic(nic.deviceId) },
                                label = { Text(nic.vidPidHex, fontFamily = FontFamily.Monospace) }
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = "Connect a USB-C or USB-OTG Ethernet adapter (Realtek RTL8152/8153, ASIX AX88179/88772, or CDC-ECM) to begin testing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Slate400
                )
            }

            Button(
                onClick = onRunFullTest,
                enabled = !isRunningFullTest && (selectedNic != null || linkState.isConnected),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Sky400,
                    contentColor = Color(0xFF062030)
                )
            ) {
                if (isRunningFullTest) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color(0xFF062030)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Running Gateway & Internet Tests...", fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Run Full Test (Gateway → Ping → CDP/LLDP)", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SwitchDiscoverySection(
    captureState: UsbCaptureState,
    neighbors: List<DiscoveryNeighbor>,
    hasUsbNic: Boolean,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit
) {
    val isListening = captureState.phase == CapturePhase.LISTENING ||
        captureState.phase == CapturePhase.INITIALIZING_USB ||
        captureState.phase == CapturePhase.REQUESTING_PERMISSION

    Card(
        colors = CardDefaults.cardColors(containerColor = Slate900),
        border = BorderStroke(
            width = 1.dp,
            color = if (isListening) Sky400 else Slate700
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader(
                    icon = Icons.Default.Lan,
                    title = "Switch Discovery (CDP / LLDP)",
                    tint = Sky400
                )

                if (isListening) {
                    OutlinedButton(
                        onClick = onStopCapture,
                        border = BorderStroke(1.dp, Rose400),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, tint = Rose400, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Stop", color = Rose400)
                    }
                } else {
                    Button(
                        onClick = onStartCapture,
                        enabled = hasUsbNic,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Slate800,
                            contentColor = Sky400
                        )
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Listen USB")
                    }
                }
            }

            // Live capture telemetry strip
            Surface(
                color = Slate800,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isListening) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = Sky400
                            )
                        }
                        Text(
                            text = captureState.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (captureState.phase == CapturePhase.ERROR) Rose400 else Color.White
                        )
                    }

                    if (captureState.activeDriverName != null || captureState.totalFramesRead > 0) {
                        Text(
                            text = buildString {
                                captureState.activeDriverName?.let { append("Driver: $it  •  ") }
                                append("Time: ${captureState.elapsedSeconds}s  •  ")
                                append("L2 Frames: ${captureState.totalFramesRead}  •  ")
                                append("CDP/LLDP: ${captureState.discoveryFramesDecoded}")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = Slate400
                        )
                    }
                }
            }

            if (neighbors.isEmpty()) {
                Text(
                    text = "Tip: Switches broadcast LLDP every ~30s and CDP every ~60s. Non-root capture claims the USB NIC directly (detaching kernel eth0 while listening).",
                    style = MaterialTheme.typography.bodySmall,
                    color = Slate400
                )
            } else {
                neighbors.forEach { neighbor ->
                    NeighborDetailCard(neighbor = neighbor)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NeighborDetailCard(neighbor: DiscoveryNeighbor) {
    var showAdvanced by remember { mutableStateOf(false) }
    val badgeColor = if (neighbor.protocol == DiscoveryProtocol.CDP) Violet400 else Sky400

    Surface(
        color = Slate800,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = badgeColor.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = neighbor.protocol.name,
                        color = badgeColor,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                neighbor.ttlSeconds?.let { ttl ->
                    Text(
                        text = "TTL ${ttl}s",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = Slate400
                    )
                }
            }

            // Switch Name + Port ID hero block
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = neighbor.switchName ?: "Unknown Switch",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = "Port: ${neighbor.portId ?: "Unknown"}",
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = Emerald400
                )
                neighbor.portDescription?.let { desc ->
                    Text(
                        text = desc,
                        style = MaterialTheme.typography.bodySmall,
                        color = Slate400
                    )
                }
            }

            // VLAN / Link / PoE quick chips
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                neighbor.nativeVlanId?.let { vlan ->
                    MetricChip(label = "VLAN $vlan", color = Sky400)
                }
                neighbor.voiceVlanId?.let { vVlan ->
                    MetricChip(label = "Voice VLAN $vVlan", color = Violet400)
                }
                neighbor.outerVlanId?.let { tag ->
                    MetricChip(label = "802.1Q Tag $tag", color = Amber400)
                }
                neighbor.duplexOrLinkSpeed?.let { speed ->
                    MetricChip(label = speed, color = Emerald400)
                }
                neighbor.poeInfo?.let { poe ->
                    MetricChip(label = "PoE: $poe", color = Amber400)
                }
            }

            HorizontalDivider(color = Slate700)

            if (neighbor.managementAddresses.isNotEmpty()) {
                KeyValueRow("Mgmt IP", neighbor.managementAddresses.joinToString(", "))
            }
            neighbor.platformOrDescription?.let {
                KeyValueRow("Platform", it)
            }
            if (neighbor.capabilities.isNotEmpty()) {
                KeyValueRow("Capabilities", neighbor.capabilities.joinToString(", "))
            }
            neighbor.vtpDomain?.let {
                KeyValueRow("VTP Domain", it)
            }
            if (neighbor.vlanNames.isNotEmpty()) {
                KeyValueRow("VLAN Names", neighbor.vlanNames.joinToString(", "))
            }
            KeyValueRow("Switch MAC", neighbor.sourceMac)

            if (!neighbor.softwareVersion.isNullOrBlank() || neighbor.rawFrameHex.isNotBlank()) {
                TextButton(
                    onClick = { showAdvanced = !showAdvanced },
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text(
                        text = if (showAdvanced) "Hide Version / Raw Hex" else "Show Version / Raw Hex",
                        style = MaterialTheme.typography.labelMedium,
                        color = Sky400
                    )
                }
                AnimatedVisibility(visible = showAdvanced) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        neighbor.softwareVersion?.let {
                            KeyValueRow("Software", it)
                        }
                        if (neighbor.rawFrameHex.isNotBlank()) {
                            Text(
                                text = neighbor.rawFrameHex,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = Slate400,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GatewayAndIpSection(
    linkState: EthernetLinkState,
    gatewayPing: PingTestResult?,
    needsReplug: Boolean,
    onPingGateway: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Slate900),
        border = BorderStroke(1.dp, Slate700),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader(
                    icon = Icons.Default.Router,
                    title = "Gateway & IP Info",
                    tint = Emerald400
                )
                Button(
                    onClick = onPingGateway,
                    enabled = linkState.isConnected && !linkState.ipv4Gateway.isNullOrBlank() &&
                        gatewayPing?.status != ReachabilityStatus.RUNNING,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Slate800,
                        contentColor = Emerald400
                    )
                ) {
                    Icon(Icons.Default.NetworkPing, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Ping GW")
                }
            }

            if (needsReplug) {
                Surface(
                    color = Amber400.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Amber400.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.WarningAmber, contentDescription = null, tint = Amber400, modifier = Modifier.size(18.dp))
                        Text(
                            text = "USB Host capture detached Android's kernel Ethernet driver. Stop capture and unplug/replug the USB NIC to restore IP & ping tests.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Amber400
                        )
                    }
                }
            }

            if (!linkState.isConnected) {
                Text(
                    text = "Waiting for Android Ethernet link (DHCP / IPv4) on USB NIC...",
                    style = MaterialTheme.typography.bodySmall,
                    color = Slate400
                )
            } else {
                // Highlighted Gateway box
                Surface(
                    color = Slate800,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "DEFAULT GATEWAY",
                                style = MaterialTheme.typography.labelSmall,
                                color = Slate400
                            )
                            Text(
                                text = linkState.ipv4Gateway ?: "None",
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                        gatewayPing?.let { gwResult ->
                            PingStatusBadge(gwResult)
                        }
                    }
                }

                KeyValueRow("Interface", linkState.interfaceName ?: "-")
                KeyValueRow("IPv4 / CIDR", linkState.ipv4Cidr ?: "No IPv4")
                linkState.ipv4SubnetMask?.let { KeyValueRow("Subnet Mask", it) }
                if (linkState.dnsServers.isNotEmpty()) {
                    KeyValueRow("DNS Servers", linkState.dnsServers.joinToString(", "))
                }
                linkState.ipv6Gateway?.let { KeyValueRow("IPv6 Gateway", it) }
                linkState.domain?.let { KeyValueRow("Search Domain", it) }
                linkState.mtu?.let { KeyValueRow("MTU", "$it bytes") }

                gatewayPing?.let { gwResult ->
                    PingResultSummaryBox(gwResult)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InternetPingSection(
    target: String,
    linkState: EthernetLinkState,
    pingResult: PingTestResult?,
    onTargetChanged: (String) -> Unit,
    onPingInternet: (String?) -> Unit
) {
    val presets = listOf("1.1.1.1", "8.8.8.8", "google.com", "cloudflare.com")

    Card(
        colors = CardDefaults.cardColors(containerColor = Slate900),
        border = BorderStroke(1.dp, Slate700),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader(
                    icon = Icons.Default.Public,
                    title = "Internet Ping Test",
                    tint = Sky400
                )
                pingResult?.let { PingStatusBadge(it) }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = target,
                    onValueChange = onTargetChanged,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("Host or IP") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { onPingInternet(null) })
                )
                Button(
                    onClick = { onPingInternet(null) },
                    enabled = linkState.isConnected && pingResult?.status != ReachabilityStatus.RUNNING,
                    modifier = Modifier.height(54.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Sky400,
                        contentColor = Color(0xFF062030)
                    )
                ) {
                    Text("Ping", fontWeight = FontWeight.Bold)
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                presets.forEach { host ->
                    FilterChip(
                        selected = target.equals(host, ignoreCase = true),
                        onClick = {
                            onTargetChanged(host)
                            if (linkState.isConnected) onPingInternet(host)
                        },
                        label = { Text(host, fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
                    )
                }
            }

            Text(
                text = if (linkState.isConnected) {
                    "Strictly routed via USB Ethernet (${linkState.interfaceName ?: "eth0"}) — Wi-Fi/Cellular bypassed."
                } else {
                    "Connect USB Ethernet with IPv4 to run Internet ping tests."
                },
                style = MaterialTheme.typography.labelSmall,
                color = Slate400
            )

            pingResult?.let { result ->
                PingResultSummaryBox(result)
            }
        }
    }
}

@Composable
private fun PingResultSummaryBox(result: PingTestResult) {
    Surface(
        color = Slate800,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (result.status == ReachabilityStatus.RUNNING) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Sky400)
                    Text(
                        text = "Pinging ${result.target} over ${result.boundInterface ?: "Ethernet"}...",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White
                    )
                }
                return@Column
            }

            if (result.resolvedIp != null && result.resolvedIp != result.target) {
                val dnsText = result.dnsLookupMs?.let { " (DNS %.1f ms)".format(it) } ?: ""
                KeyValueRow("Resolved IP", "${result.resolvedIp}$dnsText")
            }

            if (result.packetsTransmitted > 0) {
                KeyValueRow(
                    "Packets",
                    "${result.packetsReceived}/${result.packetsTransmitted} received (${"%.0f".format(result.packetLossPercent)}% loss)"
                )
            }

            if (result.avgRttMs != null) {
                KeyValueRow(
                    "Latency (ms)",
                    "min %.1f / avg %.1f / max %.1f".format(
                        result.minRttMs ?: result.avgRttMs,
                        result.avgRttMs,
                        result.maxRttMs ?: result.avgRttMs
                    )
                )
            }

            if (result.packets.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    result.packets.forEach { pkt ->
                        Surface(
                            color = Emerald400.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "#${pkt.sequence}: ${"%.1f".format(pkt.rttMs ?: 0.0)}ms",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = Emerald400,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            result.errorMessage?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (result.status == ReachabilityStatus.TCP_ONLY) Amber400 else Rose400
                )
            }
        }
    }
}

@Composable
private fun PingStatusBadge(result: PingTestResult) {
    val (label, color) = when (result.status) {
        ReachabilityStatus.IDLE -> "Idle" to Slate400
        ReachabilityStatus.RUNNING -> "Pinging..." to Sky400
        ReachabilityStatus.REACHABLE -> {
            val ms = result.avgRttMs?.let { " • %.1f ms".format(it) } ?: ""
            "Reachable$ms" to Emerald400
        }
        ReachabilityStatus.TCP_ONLY -> "TCP/${result.tcpFallbackPort} OK" to Amber400
        ReachabilityStatus.UNREACHABLE -> "Unreachable" to Rose400
        ReachabilityStatus.ERROR -> "Error" to Rose400
    }
    MetricChip(label = label, color = color)
}

@Composable
private fun SectionHeader(icon: ImageVector, title: String, tint: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
    }
}

@Composable
private fun StatusPill(icon: ImageVector, label: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Icon(imageVector = icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = color
            )
        }
    }
}

@Composable
private fun MetricChip(label: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.15f),
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun KeyValueRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = Slate400,
            modifier = Modifier.width(108.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = Color.White,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
