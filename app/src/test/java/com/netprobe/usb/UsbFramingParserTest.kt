package com.netprobe.usb

import com.netprobe.usb.model.DiscoveryProtocol
import com.netprobe.usb.protocol.EthernetFrameParser
import com.netprobe.usb.protocol.SampleFrames
import com.netprobe.usb.usb.AsixAx88179Driver
import com.netprobe.usb.usb.AsixAx88772Driver
import com.netprobe.usb.usb.LittleEndian
import com.netprobe.usb.usb.RealtekRtl815xDriver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.ByteArrayOutputStream

class UsbFramingParserTest {

    @Test
    fun realtekRtl815xExtractsAggregatedLldpAndCdpFrames() {
        val lldp = SampleFrames.buildSampleLldpFrame(systemName = "RTL-LLDP-SW")
        val cdp = SampleFrames.buildSampleCdpFrame(deviceId = "RTL-CDP-SW")

        val bulk = ByteArrayOutputStream()
        for (ethFrame in listOf(lldp, cdp)) {
            val pktWithFcs = ethFrame + ByteArray(4) // 4-byte Ethernet FCS
            val desc = ByteArray(RealtekRtl815xDriver.RX_DESC_SIZE)
            val opts1 = LittleEndian.writeU32(pktWithFcs.size.toLong())
            System.arraycopy(opts1, 0, desc, 0, 4)
            bulk.write(desc)
            bulk.write(pktWithFcs)
            val pad = ((pktWithFcs.size + 7) and 7.inv()) - pktWithFcs.size
            if (pad > 0) bulk.write(ByteArray(pad))
        }

        val raw = bulk.toByteArray()
        val frames = RealtekRtl815xDriver.extractFrames(raw, raw.size)
        assertEquals(2, frames.size)

        val decoded0 = EthernetFrameParser.parseFrame(frames[0])
        val decoded1 = EthernetFrameParser.parseFrame(frames[1])
        assertNotNull(decoded0)
        assertNotNull(decoded1)
        assertEquals(DiscoveryProtocol.LLDP, decoded0!!.protocol)
        assertEquals("RTL-LLDP-SW", decoded0.switchName)
        assertEquals(DiscoveryProtocol.CDP, decoded1!!.protocol)
        assertEquals("RTL-CDP-SW", decoded1.switchName)
    }

    @Test
    fun asixAx88179ExtractsFramesWithIpePadAndTrailer() {
        val lldp = SampleFrames.buildSampleLldpFrame(systemName = "AX179-SW")
        val pkt = byteArrayOf(0x00, 0x00) + lldp // simulate 2-byte IPE pad
        val paddedLen = (pkt.size + 7) and 7.inv()

        val bulk = ByteArrayOutputStream()
        bulk.write(pkt)
        if (paddedLen > pkt.size) bulk.write(ByteArray(paddedLen - pkt.size))

        val hdrOff = paddedLen
        // 1 descriptor: pktLen in bits 16..28
        val desc = (pkt.size.toLong() shl 16)
        bulk.write(LittleEndian.writeU32(desc))

        // 4-byte trailer: pktCnt=1 in low 13 bits, hdrOff in high 16 bits
        val trailer = 1L or (hdrOff.toLong() shl 16)
        bulk.write(LittleEndian.writeU32(trailer))

        val raw = bulk.toByteArray()
        val frames = AsixAx88179Driver.extractFrames(raw, raw.size)
        assertEquals(1, frames.size)

        val decoded = EthernetFrameParser.parseFrame(frames[0])
        assertNotNull(decoded)
        assertEquals("AX179-SW", decoded!!.switchName)
    }

    @Test
    fun asixAx88772ExtractsLengthComplementFramedPackets() {
        val cdp = SampleFrames.buildSampleCdpFrame(deviceId = "AX772-SW")
        val len = cdp.size
        val invLen = len xor 0xFFFF

        val bulk = ByteArrayOutputStream()
        bulk.write(LittleEndian.writeU16(len))
        bulk.write(LittleEndian.writeU16(invLen))
        bulk.write(cdp)
        if (len % 2 != 0) bulk.write(0)

        val raw = bulk.toByteArray()
        val frames = AsixAx88772Driver.extractFrames(raw, raw.size)
        assertEquals(1, frames.size)

        val decoded = EthernetFrameParser.parseFrame(frames[0])
        assertNotNull(decoded)
        assertEquals("AX772-SW", decoded!!.switchName)
    }
}
