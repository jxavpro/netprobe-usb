package com.netprobe.usb

import com.netprobe.usb.model.DiscoveryProtocol
import com.netprobe.usb.protocol.EthernetFrameParser
import com.netprobe.usb.protocol.SampleFrames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CdpParserTest {

    @Test
    fun parsesCiscoCdpV2Frame() {
        val frame = SampleFrames.buildSampleCdpFrame(
            deviceId = "CISCO-DIST-01.corp.net",
            portId = "GigabitEthernet2/0/44",
            platform = "cisco C9300-48UXM",
            mgmtIpv4 = byteArrayOf(172.toByte(), 16, 10, 5),
            nativeVlan = 40,
            voiceVlan = 140,
            vtpDomain = "CORP-VTP"
        )

        val neighbor = EthernetFrameParser.parseFrame(frame)
        assertNotNull(neighbor)
        neighbor!!

        assertEquals(DiscoveryProtocol.CDP, neighbor.protocol)
        assertEquals("CISCO-DIST-01.corp.net", neighbor.switchName)
        assertEquals("GigabitEthernet2/0/44", neighbor.portId)
        assertEquals("cisco C9300-48UXM", neighbor.platformOrDescription)
        assertEquals(listOf("172.16.10.5"), neighbor.managementAddresses)
        assertEquals(40, neighbor.nativeVlanId)
        assertEquals(140, neighbor.voiceVlanId)
        assertEquals("CORP-VTP", neighbor.vtpDomain)
        assertEquals("Full Duplex", neighbor.duplexOrLinkSpeed)
        assertEquals(180, neighbor.ttlSeconds)
        assertTrue(neighbor.capabilities.contains("Switch"))
        assertTrue(neighbor.poeInfo?.contains("30.0 W") == true)
    }

    @Test
    fun heuristicScannerFindsCdpInsideRawBuffer() {
        val cdp = SampleFrames.buildSampleCdpFrame(deviceId = "SCAN-CDP-SW")
        val wrapped = ByteArray(12) { 0x55 } + cdp + ByteArray(8)
        val found = EthernetFrameParser.scanRawBufferForDiscoveryFrames(wrapped, wrapped.size)

        assertEquals(1, found.size)
        assertEquals(DiscoveryProtocol.CDP, found[0].protocol)
        assertEquals("SCAN-CDP-SW", found[0].switchName)
    }

    @Test
    fun handlesTruncatedCdpSafely() {
        val valid = SampleFrames.buildSampleCdpFrame()
        val truncated = valid.copyOf(24) // ends right after LLC/SNAP + 2 bytes
        assertNull(EthernetFrameParser.parseFrame(truncated))
    }
}
