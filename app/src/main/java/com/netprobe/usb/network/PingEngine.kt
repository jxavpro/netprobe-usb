package com.netprobe.usb.network

import android.net.ConnectivityManager
import android.net.Network
import com.netprobe.usb.model.EthernetLinkState
import com.netprobe.usb.model.PingPacketResult
import com.netprobe.usb.model.PingTestResult
import com.netprobe.usb.model.ReachabilityStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.InetSocketAddress

/**
 * Pure parser for Android/Linux `/system/bin/ping` output so packet RTTs and summaries
 * can be parsed deterministically and unit tested.
 */
object PingOutputParser {

    private val SEQ_REGEX = Regex("""icmp_seq=(\d+)""")
    private val TTL_REGEX = Regex("""ttl=(\d+)""")
    private val TIME_REGEX = Regex("""time[=<]\s*([0-9.]+)\s*ms""")
    private val SUMMARY_REGEX = Regex("""(\d+)\s+packets transmitted,\s+(\d+)\s+(?:packets\s+)?received""")
    private val RTT_REGEX = Regex("""=\s*([0-9.]+)/([0-9.]+)/([0-9.]+)""")

    fun parse(
        target: String,
        resolvedIp: String?,
        dnsLookupMs: Double?,
        boundInterface: String?,
        rawOutput: String,
        expectedCount: Int
    ): PingTestResult {
        val packets = mutableListOf<PingPacketResult>()
        var transmitted = expectedCount
        var received = 0
        var minRtt: Double? = null
        var avgRtt: Double? = null
        var maxRtt: Double? = null

        rawOutput.lineSequence().forEach { line ->
            val seqMatch = SEQ_REGEX.find(line)
            val timeMatch = TIME_REGEX.find(line)
            if (seqMatch != null && timeMatch != null) {
                val seq = seqMatch.groupValues[1].toIntOrNull() ?: (packets.size + 1)
                val rtt = timeMatch.groupValues[1].toDoubleOrNull()
                val ttl = TTL_REGEX.find(line)?.groupValues?.get(1)?.toIntOrNull()
                packets.add(PingPacketResult(sequence = seq, rttMs = rtt, ttl = ttl, timedOut = false))
            }

            SUMMARY_REGEX.find(line)?.let { m ->
                transmitted = m.groupValues[1].toIntOrNull() ?: transmitted
                received = m.groupValues[2].toIntOrNull() ?: received
            }

            if (line.contains("min/avg/max")) {
                RTT_REGEX.find(line)?.let { m ->
                    minRtt = m.groupValues[1].toDoubleOrNull()
                    avgRtt = m.groupValues[2].toDoubleOrNull()
                    maxRtt = m.groupValues[3].toDoubleOrNull()
                }
            }
        }

        if (received == 0 && packets.isNotEmpty()) {
            received = packets.size
        }

        val rtts = packets.mapNotNull { it.rttMs }
        if (minRtt == null && rtts.isNotEmpty()) minRtt = rtts.minOrNull()
        if (avgRtt == null && rtts.isNotEmpty()) avgRtt = rtts.average()
        if (maxRtt == null && rtts.isNotEmpty()) maxRtt = rtts.maxOrNull()

        val lossPct = if (transmitted > 0) {
            ((transmitted - received).coerceAtLeast(0) * 100.0) / transmitted
        } else {
            100.0
        }

        val status = if (received > 0) ReachabilityStatus.REACHABLE else ReachabilityStatus.UNREACHABLE

        return PingTestResult(
            target = target,
            resolvedIp = resolvedIp,
            dnsLookupMs = dnsLookupMs,
            boundInterface = boundInterface,
            status = status,
            packetsTransmitted = transmitted,
            packetsReceived = received,
            packetLossPercent = lossPct,
            minRttMs = minRtt,
            avgRttMs = avgRtt,
            maxRttMs = maxRtt,
            packets = packets,
            rawOutput = rawOutput.trim()
        )
    }
}

/**
 * Runs DNS lookup, ICMP ping, and TCP fallback checks strictly bound to the USB Ethernet Network
 * so Wi-Fi or Cellular cannot mask a broken Ethernet uplink.
 */
class PingEngine(
    private val connectivityManager: ConnectivityManager
) {
    private val bindMutex = Mutex()

    suspend fun pingOverEthernet(
        target: String,
        ethernetNetwork: Network?,
        linkState: EthernetLinkState,
        count: Int = 4,
        timeoutSec: Int = 2,
        enableTcpFallback: Boolean = true
    ): PingTestResult = withContext(Dispatchers.IO) {
        val cleanTarget = target.trim()
        if (cleanTarget.isEmpty()) {
            return@withContext PingTestResult(
                target = cleanTarget,
                status = ReachabilityStatus.ERROR,
                errorMessage = "Target host or IP is empty."
            )
        }

        if (ethernetNetwork == null || !linkState.isConnected) {
            return@withContext PingTestResult(
                target = cleanTarget,
                status = ReachabilityStatus.ERROR,
                errorMessage = "USB Ethernet is not connected to Android OS. Unplug/replug adapter if you just finished USB Host CDP/LLDP capture."
            )
        }

        bindMutex.withLock {
            connectivityManager.bindProcessToNetwork(ethernetNetwork)
            try {
                // 1. Resolve target strictly using the Ethernet network's DNS
                val dnsStartNs = System.nanoTime()
                val resolvedIp: String = try {
                    val addresses = ethernetNetwork.getAllByName(cleanTarget)
                    val preferred = addresses.firstOrNull { it is Inet4Address } ?: addresses.firstOrNull()
                    preferred?.hostAddress ?: cleanTarget
                } catch (e: Exception) {
                    return@withLock PingTestResult(
                        target = cleanTarget,
                        boundInterface = linkState.interfaceName,
                        status = ReachabilityStatus.UNREACHABLE,
                        errorMessage = "DNS resolution failed over ${linkState.interfaceName ?: "Ethernet"}: ${e.message}"
                    )
                }
                val dnsLookupMs = if (resolvedIp != cleanTarget) {
                    (System.nanoTime() - dnsStartNs) / 1_000_000.0
                } else {
                    null
                }

                // 2. Run ICMP ping bound to Ethernet interface (fallback to source IP if SO_BINDTODEVICE denied)
                val iface = linkState.interfaceName
                val sourceIp = linkState.ipv4Address
                val pingBin = if (resolvedIp.contains(':')) "/system/bin/ping6" else "/system/bin/ping"

                var (exitCode, output) = runPingCommand(
                    pingBin = pingBin,
                    bindArg = iface ?: sourceIp,
                    count = count,
                    timeoutSec = timeoutSec,
                    destination = resolvedIp
                )

                // On some Android builds, `-I eth0` requires CAP_NET_RAW for SO_BINDTODEVICE;
                // retry using `-I <sourceIpv4>` (still process-bound to ethernetNetwork).
                if (exitCode != 0 &&
                    iface != null &&
                    sourceIp != null &&
                    (output.contains("SO_BINDTODEVICE", ignoreCase = true) ||
                        output.contains("Operation not permitted", ignoreCase = true))
                ) {
                    val retry = runPingCommand(
                        pingBin = pingBin,
                        bindArg = sourceIp,
                        count = count,
                        timeoutSec = timeoutSec,
                        destination = resolvedIp
                    )
                    output = retry.second
                }

                val parsed = PingOutputParser.parse(
                    target = cleanTarget,
                    resolvedIp = resolvedIp,
                    dnsLookupMs = dnsLookupMs,
                    boundInterface = iface ?: sourceIp,
                    rawOutput = output,
                    expectedCount = count
                )

                // 3. If ICMP is blocked (0 replies), verify TCP connectivity via Ethernet socketFactory
                if (parsed.status == ReachabilityStatus.UNREACHABLE && enableTcpFallback) {
                    val tcpCheck = probeTcpOverEthernet(ethernetNetwork, resolvedIp, timeoutMs = 2500)
                    if (tcpCheck != null) {
                        return@withLock parsed.copy(
                            status = ReachabilityStatus.TCP_ONLY,
                            tcpFallbackPort = tcpCheck.first,
                            tcpFallbackRttMs = tcpCheck.second,
                            errorMessage = "ICMP ping timed out (likely firewalled), but TCP port ${tcpCheck.first} responded in %.1f ms.".format(
                                tcpCheck.second
                            )
                        )
                    }
                }

                parsed
            } finally {
                connectivityManager.bindProcessToNetwork(null)
            }
        }
    }

    private fun runPingCommand(
        pingBin: String,
        bindArg: String?,
        count: Int,
        timeoutSec: Int,
        destination: String
    ): Pair<Int, String> {
        val cmd = mutableListOf(pingBin, "-c", count.toString(), "-W", timeoutSec.toString())
        if (!bindArg.isNullOrBlank()) {
            cmd.add("-I")
            cmd.add(bindArg)
        }
        cmd.add(destination)

        return try {
            val process = ProcessBuilder(cmd)
                .redirectErrorStream(true)
                .start()
            val output = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText() }
            val exitCode = process.waitFor()
            exitCode to output
        } catch (e: Exception) {
            -1 to "Failed to execute ping: ${e.message}"
        }
    }

    private fun probeTcpOverEthernet(
        network: Network,
        resolvedIp: String,
        timeoutMs: Int
    ): Pair<Int, Double>? {
        val ports = listOf(443, 53, 80)
        for (port in ports) {
            val startNs = System.nanoTime()
            val connected = runCatching {
                network.socketFactory.createSocket().use { socket ->
                    socket.connect(InetSocketAddress(resolvedIp, port), timeoutMs)
                    true
                }
            }.getOrDefault(false)
            if (connected) {
                val rttMs = (System.nanoTime() - startNs) / 1_000_000.0
                return port to rttMs
            }
        }
        return null
    }
}
