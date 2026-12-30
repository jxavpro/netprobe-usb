package com.netprobe.usb.network

import com.netprobe.usb.model.DiscoveryNeighbor
import com.netprobe.usb.model.EthernetLinkState
import com.netprobe.usb.model.PingTestResult
import com.netprobe.usb.model.UsbNicInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ReportFormatter {

    fun buildTextReport(
        usbNic: UsbNicInfo?,
        linkState: EthernetLinkState,
        neighbors: List<DiscoveryNeighbor>,
        gatewayPing: PingTestResult?,
        internetPing: PingTestResult?
    ): String = buildString {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(Date())
        appendLine("=== NetProbe USB Network Test Report ===")
        appendLine("Timestamp: $ts")
        if (usbNic != null) {
            appendLine("USB NIC: ${usbNic.productLabel} (${usbNic.vidPidHex}) - ${usbNic.chipsetName}")
        }
        appendLine()

        appendLine("--- Switch Discovery (CDP / LLDP) ---")
        if (neighbors.isEmpty()) {
            appendLine("No CDP or LLDP frames captured yet.")
        } else {
            neighbors.forEach { n ->
                appendLine("[${n.protocol.name}] Switch: ${n.switchName ?: "Unknown"}")
                appendLine("  Port: ${n.portId ?: "Unknown"}${n.portDescription?.let { " ($it)" } ?: ""}")
                n.nativeVlanId?.let { appendLine("  Native/Port VLAN: $it") }
                n.voiceVlanId?.let { appendLine("  Voice VLAN: $it") }
                if (n.managementAddresses.isNotEmpty()) {
                    appendLine("  Mgmt IP: ${n.managementAddresses.joinToString(", ")}")
                }
                n.platformOrDescription?.let { appendLine("  Platform: $it") }
                n.duplexOrLinkSpeed?.let { appendLine("  Link/Duplex: $it") }
                n.poeInfo?.let { appendLine("  PoE: $it") }
                appendLine("  Source MAC: ${n.sourceMac}")
            }
        }
        appendLine()

        appendLine("--- Ethernet & Gateway ---")
        if (linkState.isConnected) {
            appendLine("Interface: ${linkState.interfaceName ?: "Unknown"}")
            appendLine("IPv4: ${linkState.ipv4Cidr ?: "None"} (Mask: ${linkState.ipv4SubnetMask ?: "-"})")
            appendLine("Default Gateway: ${linkState.ipv4Gateway ?: "None"}")
            if (linkState.dnsServers.isNotEmpty()) {
                appendLine("DNS: ${linkState.dnsServers.joinToString(", ")}")
            }
        } else {
            appendLine("Ethernet Link: Disconnected")
        }

        gatewayPing?.let {
            appendLine("Gateway Ping (${it.target}): ${formatPingSummary(it)}")
        }
        appendLine()

        appendLine("--- Internet Connectivity ---")
        if (internetPing != null) {
            appendLine("Target: ${internetPing.target}${internetPing.resolvedIp?.let { ip -> if (ip != internetPing.target) " ($ip)" else "" } ?: ""}")
            appendLine("Result: ${formatPingSummary(internetPing)}")
        } else {
            appendLine("Internet ping not run yet.")
        }
    }

    private fun formatPingSummary(r: PingTestResult): String {
        val avg = r.avgRttMs?.let { "%.1f ms avg".format(it) } ?: "N/A"
        return when {
            r.tcpFallbackPort != null -> "TCP/${r.tcpFallbackPort} OK (%.1f ms), ICMP 100%% loss".format(r.tcpFallbackRttMs ?: 0.0)
            r.errorMessage != null && r.packetsReceived == 0 -> "${r.status.name} (${r.errorMessage})"
            else -> "${r.status.name} - ${r.packetsReceived}/${r.packetsTransmitted} rx (${"%.0f".format(r.packetLossPercent)}% loss), $avg"
        }
    }
}
