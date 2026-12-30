package com.netprobe.usb

import com.netprobe.usb.model.DiscoveryProtocol
import com.netprobe.usb.protocol.EthernetFrameParser
import com.netprobe.usb.protocol.SampleFrames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LldpParserTest {

    @Test
    fun parsesStandardLldpFrameWithOrgTlvs() {
        val frame = SampleFrames.buildSampleLldpFrame(
            systemName = "SW-FLOOR3-01",
            portId = "Gi1/0/18",
            portDesc = "Desk 3B-09",
            mgmtIpv4 = byteArrayOf(10, 50, 1, 25),
            pvid = 150,
            voiceVlan = 250
        )

        val neighbor = EthernetFrameParser.parseFrame(frame)
        assertNotNull(neighbor)
        neighbor!!

        assertEquals(DiscoveryProtocol.LLDP, neighbor.protocol)
        assertEquals("SW-FLOOR3-01", neighbor.switchName)
        assertEquals("Gi1/0/18", neighbor.portId)
        assertEquals("Desk 3B-09", neighbor.portDescription)
        assertEquals(listOf("10.50.1.25"), neighbor.managementAddresses)
        assertEquals(150, neighbor.nativeVlanId)
        assertEquals(250, neighbor.voiceVlanId)
        assertEquals(120, neighbor.ttlSeconds)
        assertEquals("00:1A:2B:3C:4D:5E", neighbor.sourceMac)
        assertTrue(neighbor.capabilities.contains("Switch (Bridge)"))
        assertTrue(neighbor.duplexOrLinkSpeed?.contains("1000BASE-T Full") == true)
        assertTrue(neighbor.poeInfo?.contains("25.5 W") == true)
    }

    @Test
    fun parses8021qTaggedLldpFrame() {
        val frame = SampleFrames.buildSampleLldpFrame(
            systemName = "TRUNK-SW-02",
            portId = "Te1/1/1",
            outerVlanTag = 99
        )

        val neighbor = EthernetFrameParser.parseFrame(frame)
        assertNotNull(neighbor)
        assertEquals(99, neighbor!!.outerVlanId)
        assertEquals("TRUNK-SW-02", neighbor.switchName)
        assertEquals("Te1/1/1", neighbor.portId)
    }

    @Test
    fun heuristicScannerFindsLldpInsideUnknownPrefixBuffer() {
        val lldp = SampleFrames.buildSampleLldpFrame(systemName = "HEURISTIC-SW")
        val junkPrefix = byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte(), 0x11, 0x22, 0x33)
        val combined = junkPrefix + lldp

        val found = EthernetFrameParser.scanRawBufferForDiscoveryFrames(combined, combined.size)
        assertEquals(1, found.size)
        assertEquals(DiscoveryProtocol.LLDP, found[0].protocol)
        assertEquals("HEURISTIC-SW", found[0].switchName)
    }

    @Test
    fun ignoresNonDiscoveryEthernetFrame() {
        // Standard IPv4 EtherType 0x0800
        val ipv4Frame = ByteArray(64)
        ipv4Frame[12] = 0x08
        ipv4Frame[13] = 0x00
        assertNull(EthernetFrameParser.parseFrame(ipv4Frame))
    }
}
