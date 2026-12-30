package com.netprobe.usb.protocol

import java.io.ByteArrayOutputStream

/**
 * Generates spec-compliant raw Ethernet LLDP and CDP frames for unit tests
 * and optional in-app demo inspection without a physical switch attached.
 */
object SampleFrames {

    fun buildSampleLldpFrame(
        sourceMac: ByteArray = byteArrayOf(0x00, 0x1A, 0x2B, 0x3C, 0x4D, 0x5E),
        systemName: String = "SW-IDF2-ACCESS01.corp.local",
        portId: String = "GigabitEthernet1/0/24",
        portDesc: String = "Wall Jack B2-14 (Data/Voice)",
        systemDesc: String = "Cisco IOS Software [Cupertino], Catalyst L3 Switch C9300-48P",
        mgmtIpv4: ByteArray = byteArrayOf(10, 20, 0, 12),
        pvid: Int = 120,
        voiceVlan: Int = 220,
        outerVlanTag: Int? = null
    ): ByteArray {
        val out = ByteArrayOutputStream()
        // Destination MAC: LLDP Multicast 01:80:C2:00:00:0E
        out.write(byteArrayOf(0x01, 0x80.toByte(), 0xC2.toByte(), 0x00, 0x00, 0x0E))
        out.write(sourceMac)

        if (outerVlanTag != null) {
            out.writeShortBE(0x8100)
            out.writeShortBE(outerVlanTag and 0x0FFF)
        }

        // EtherType 0x88CC (LLDP)
        out.writeShortBE(0x88CC)

        // TLV 1: Chassis ID (subtype 4 = MAC address)
        out.writeLldpTlv(1, byteArrayOf(0x04) + sourceMac)
        // TLV 2: Port ID (subtype 5 = Interface Name)
        out.writeLldpTlv(2, byteArrayOf(0x05) + portId.toByteArray(Charsets.UTF_8))
        // TLV 3: TTL = 120s
        out.writeLldpTlv(3, byteArrayOf(0x00, 0x78))
        // TLV 4: Port Description
        out.writeLldpTlv(4, portDesc.toByteArray(Charsets.UTF_8))
        // TLV 5: System Name
        out.writeLldpTlv(5, systemName.toByteArray(Charsets.UTF_8))
        // TLV 6: System Description
        out.writeLldpTlv(6, systemDesc.toByteArray(Charsets.UTF_8))
        // TLV 7: System Capabilities (Supported: Bridge+Router=0x0014, Enabled: Bridge=0x0004)
        out.writeLldpTlv(7, byteArrayOf(0x00, 0x14, 0x00, 0x04))
        // TLV 8: Management Address (IPv4)
        val mgmtPayload = byteArrayOf(
            0x05, // addr string len = 1 (subtype) + 4 (IPv4)
            0x01  // IANA IPv4
        ) + mgmtIpv4 + byteArrayOf(
            0x02, 0x00, 0x00, 0x00, 0x01, // ifIndex = 1
            0x00 // OID length = 0
        )
        out.writeLldpTlv(8, mgmtPayload)

        // Org TLV: IEEE 802.1 PVID
        out.writeLldpTlv(
            127,
            byteArrayOf(
                0x00, 0x80.toByte(), 0xC2.toByte(), 0x01,
                ((pvid ushr 8) and 0xFF).toByte(), (pvid and 0xFF).toByte()
            )
        )

        // Org TLV: IEEE 802.3 MAC/PHY (Auto-neg enabled, 1000BASE-T Full = MAU 30)
        out.writeLldpTlv(
            127,
            byteArrayOf(
                0x00, 0x12, 0x0F, 0x01,
                0x03, // auto-neg supported + enabled
                0x6C, 0x01, // PMD caps
                0x00, 0x1E // MAU type 30 = 1000BASE-T Full
            )
        )

        // Org TLV: IEEE 802.3 PoE (PSE enabled, Class 4, 25.5W requested & allocated)
        out.writeLldpTlv(
            127,
            byteArrayOf(
                0x00, 0x12, 0x0F, 0x02,
                0x07, // PSE + supported + enabled
                0x01, // signal pair
                0x05, // Class 4 (encoded as class + 1)
                0x00, // type / source / priority
                0x00, 0xFF.toByte(), // PD requested: 25.5W = 255 * 0.1W
                0x00, 0xFF.toByte()  // PSE allocated: 25.5W = 255 * 0.1W
            )
        )

        // Org TLV: TIA LLDP-MED Network Policy (App=1 Voice, Tagged=1, VLAN=voiceVlan)
        val b1 = 0x40 or ((voiceVlan ushr 7) and 0x1F)
        val b2 = (voiceVlan and 0x7F) shl 1
        out.writeLldpTlv(
            127,
            byteArrayOf(
                0x00, 0x12, 0xBB.toByte(), 0x02,
                0x01, b1.toByte(), b2.toByte(), 0x2E
            )
        )

        // TLV 0: End of LLDPDU
        out.writeLldpTlv(0, ByteArray(0))
        return out.toByteArray()
    }

    fun buildSampleCdpFrame(
        sourceMac: ByteArray = byteArrayOf(0x00, 0x1E, 0x49, 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte()),
        deviceId: String = "CORE-SW-01.hq.local",
        portId: String = "GigabitEthernet1/0/12",
        platform: String = "cisco WS-C2960X-48FPS-L",
        softwareVersion: String = "Cisco IOS Software, C2960X Software, Version 15.2(7)E",
        mgmtIpv4: ByteArray = byteArrayOf(10, 20, 0, 1),
        nativeVlan: Int = 100,
        voiceVlan: Int = 200,
        vtpDomain: String = "HQ-CAMPUS"
    ): ByteArray {
        val cdpPayload = ByteArrayOutputStream()
        // CDP Header: version=2, ttl=180, checksum=0x0000
        cdpPayload.write(byteArrayOf(0x02, 0xB4.toByte(), 0x00, 0x00))

        // Device ID (0x0001)
        cdpPayload.writeCdpTlv(0x0001, deviceId.toByteArray(Charsets.UTF_8))

        // Addresses (0x0002): 1 IPv4 address
        val addrBytes = byteArrayOf(
            0x00, 0x00, 0x00, 0x01, // count = 1
            0x01, 0x01, 0xCC.toByte(), // NLPID IPv4
            0x00, 0x04 // addr len = 4
        ) + mgmtIpv4
        cdpPayload.writeCdpTlv(0x0002, addrBytes)

        // Port ID (0x0003)
        cdpPayload.writeCdpTlv(0x0003, portId.toByteArray(Charsets.UTF_8))

        // Capabilities (0x0004): Switch + IGMP = 0x28
        cdpPayload.writeCdpTlv(0x0004, byteArrayOf(0x00, 0x00, 0x00, 0x28))

        // Software Version (0x0005)
        cdpPayload.writeCdpTlv(0x0005, softwareVersion.toByteArray(Charsets.UTF_8))

        // Platform (0x0006)
        cdpPayload.writeCdpTlv(0x0006, platform.toByteArray(Charsets.UTF_8))

        // VTP Domain (0x0009)
        cdpPayload.writeCdpTlv(0x0009, vtpDomain.toByteArray(Charsets.UTF_8))

        // Native VLAN (0x000A)
        cdpPayload.writeCdpTlv(
            0x000A,
            byteArrayOf(((nativeVlan ushr 8) and 0xFF).toByte(), (nativeVlan and 0xFF).toByte())
        )

        // Duplex (0x000B): Full = 1
        cdpPayload.writeCdpTlv(0x000B, byteArrayOf(0x01))

        // VoIP VLAN Reply (0x000E)
        cdpPayload.writeCdpTlv(
            0x000E,
            byteArrayOf(0x01, ((voiceVlan ushr 8) and 0xFF).toByte(), (voiceVlan and 0xFF).toByte())
        )

        // Power Available (0x001A): 30000 mW (30.0 W)
        cdpPayload.writeCdpTlv(
            0x001A,
            byteArrayOf(
                0x00, 0x00, 0x00, 0x01, // request ID
                0x00, 0x00, 0x00, 0x01, // mgmt ID
                0x00, 0x00, 0x75, 0x30  // 30000 mW
            )
        )

        val cdpBytes = cdpPayload.toByteArray()
        val llcSnap = byteArrayOf(
            0xAA.toByte(), 0xAA.toByte(), 0x03,
            0x00, 0x00, 0x0C,
            0x20, 0x00
        )

        val frame = ByteArrayOutputStream()
        // Destination MAC: Cisco CDP Multicast 01:00:0C:CC:CC:CC
        frame.write(byteArrayOf(0x01, 0x00, 0x0C, 0xCC.toByte(), 0xCC.toByte(), 0xCC.toByte()))
        frame.write(sourceMac)
        // IEEE 802.3 length = LLC/SNAP (8) + CDP payload
        frame.writeShortBE(llcSnap.size + cdpBytes.size)
        frame.write(llcSnap)
        frame.write(cdpBytes)
        return frame.toByteArray()
    }

    private fun ByteArrayOutputStream.writeShortBE(value: Int) {
        write((value ushr 8) and 0xFF)
        write(value and 0xFF)
    }

    private fun ByteArrayOutputStream.writeLldpTlv(type: Int, value: ByteArray) {
        val header = ((type and 0x7F) shl 9) or (value.size and 0x01FF)
        writeShortBE(header)
        write(value)
    }

    private fun ByteArrayOutputStream.writeCdpTlv(type: Int, value: ByteArray) {
        writeShortBE(type)
        writeShortBE(value.size + 4)
        write(value)
    }
}
