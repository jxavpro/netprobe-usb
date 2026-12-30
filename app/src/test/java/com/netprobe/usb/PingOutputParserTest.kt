package com.netprobe.usb

import com.netprobe.usb.model.ReachabilityStatus
import com.netprobe.usb.network.EthernetMonitor
import com.netprobe.usb.network.PingOutputParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class PingOutputParserTest {

    @Test
    fun parsesSuccessfulAndroidPingOutput() {
        val sampleOutput = """
            PING 1.1.1.1 (1.1.1.1) from 192.168.10.42 eth0: 56(84) bytes of data.
            64 bytes from 1.1.1.1: icmp_seq=1 ttl=57 time=11.4 ms
            64 bytes from 1.1.1.1: icmp_seq=2 ttl=57 time=12.8 ms
            64 bytes from 1.1.1.1: icmp_seq=3 ttl=57 time=10.9 ms
            64 bytes from 1.1.1.1: icmp_seq=4 ttl=57 time=12.1 ms

            --- 1.1.1.1 ping statistics ---
            4 packets transmitted, 4 received, 0% packet loss, time 3005ms
            rtt min/avg/max/mdev = 10.900/11.800/12.800/0.710 ms
        """.trimIndent()

        val result = PingOutputParser.parse(
            target = "1.1.1.1",
            resolvedIp = "1.1.1.1",
            dnsLookupMs = null,
            boundInterface = "eth0",
            rawOutput = sampleOutput,
            expectedCount = 4
        )

        assertEquals(ReachabilityStatus.REACHABLE, result.status)
        assertEquals(4, result.packetsTransmitted)
        assertEquals(4, result.packetsReceived)
        assertEquals(0.0, result.packetLossPercent, 0.01)
        assertEquals(4, result.packets.size)
        assertNotNull(result.avgRttMs)
        assertEquals(11.8, result.avgRttMs!!, 0.01)
    }

    @Test
    fun parsesUnreachablePingOutput() {
        val sampleOutput = """
            PING 192.0.2.1 (192.0.2.1) 56(84) bytes of data.

            --- 192.0.2.1 ping statistics ---
            4 packets transmitted, 0 received, 100% packet loss, time 3060ms
        """.trimIndent()

        val result = PingOutputParser.parse(
            target = "192.0.2.1",
            resolvedIp = "192.0.2.1",
            dnsLookupMs = null,
            boundInterface = "eth0",
            rawOutput = sampleOutput,
            expectedCount = 4
        )

        assertEquals(ReachabilityStatus.UNREACHABLE, result.status)
        assertEquals(0, result.packetsReceived)
        assertEquals(100.0, result.packetLossPercent, 0.01)
    }

    @Test
    fun convertsCidrPrefixToSubnetMask() {
        assertEquals("255.255.255.0", EthernetMonitor.prefixLengthToSubnetMask(24))
        assertEquals("255.255.252.0", EthernetMonitor.prefixLengthToSubnetMask(22))
        assertEquals("255.255.0.0", EthernetMonitor.prefixLengthToSubnetMask(16))
        assertEquals("255.255.255.252", EthernetMonitor.prefixLengthToSubnetMask(30))
        assertEquals("255.255.255.255", EthernetMonitor.prefixLengthToSubnetMask(32))
    }
}
