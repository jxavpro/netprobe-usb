package com.netprobe.usb.model

enum class DiscoveryProtocol {
    LLDP,
    CDP
}

data class DiscoveryNeighbor(
    val protocol: DiscoveryProtocol,
    val receivedAtMillis: Long = System.currentTimeMillis(),
    val sourceMac: String,
    val outerVlanId: Int? = null,
    val switchName: String? = null,
    val chassisId: String? = null,
    val portId: String? = null,
    val portDescription: String? = null,
    val managementAddresses: List<String> = emptyList(),
    val platformOrDescription: String? = null,
    val softwareVersion: String? = null,
    val nativeVlanId: Int? = null,
    val voiceVlanId: Int? = null,
    val vlanNames: List<String> = emptyList(),
    val capabilities: List<String> = emptyList(),
    val duplexOrLinkSpeed: String? = null,
    val poeInfo: String? = null,
    val vtpDomain: String? = null,
    val ttlSeconds: Int? = null,
    val rawFrameHex: String = ""
)

data class UsbNicInfo(
    val deviceId: Int,
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val productLabel: String,
    val manufacturerName: String?,
    val chipsetName: String,
    val hasPermission: Boolean,
    val supportsCdcEcm: Boolean
) {
    val vidPidHex: String
        get() = "%04X:%04X".format(vendorId, productId)
}

data class EthernetLinkState(
    val isConnected: Boolean = false,
    val interfaceName: String? = null,
    val ipv4Address: String? = null,
    val ipv4PrefixLength: Int? = null,
    val ipv4SubnetMask: String? = null,
    val ipv6Addresses: List<String> = emptyList(),
    val ipv4Gateway: String? = null,
    val ipv6Gateway: String? = null,
    val dnsServers: List<String> = emptyList(),
    val domain: String? = null,
    val mtu: Int? = null,
    val hasInternetCapability: Boolean = false,
    val isValidated: Boolean = false
) {
    val ipv4Cidr: String?
        get() = if (ipv4Address != null && ipv4PrefixLength != null) {
            "$ipv4Address/$ipv4PrefixLength"
        } else {
            ipv4Address
        }
}

data class PingPacketResult(
    val sequence: Int,
    val rttMs: Double?,
    val ttl: Int? = null,
    val timedOut: Boolean = false
)

enum class ReachabilityStatus {
    IDLE,
    RUNNING,
    REACHABLE,
    TCP_ONLY,
    UNREACHABLE,
    ERROR
}

data class PingTestResult(
    val target: String,
    val resolvedIp: String? = null,
    val dnsLookupMs: Double? = null,
    val boundInterface: String? = null,
    val status: ReachabilityStatus = ReachabilityStatus.IDLE,
    val packetsTransmitted: Int = 0,
    val packetsReceived: Int = 0,
    val packetLossPercent: Double = 0.0,
    val minRttMs: Double? = null,
    val avgRttMs: Double? = null,
    val maxRttMs: Double? = null,
    val tcpFallbackPort: Int? = null,
    val tcpFallbackRttMs: Double? = null,
    val packets: List<PingPacketResult> = emptyList(),
    val rawOutput: String = "",
    val errorMessage: String? = null
)

enum class CapturePhase {
    IDLE,
    REQUESTING_PERMISSION,
    INITIALIZING_USB,
    LISTENING,
    STOPPED,
    ERROR
}

data class UsbCaptureState(
    val phase: CapturePhase = CapturePhase.IDLE,
    val activeDriverName: String? = null,
    val elapsedSeconds: Int = 0,
    val totalFramesRead: Long = 0L,
    val discoveryFramesDecoded: Int = 0,
    val statusMessage: String = "Ready to listen for CDP / LLDP frames via USB Host.",
    val needsReplugForKernelEth: Boolean = false
)
