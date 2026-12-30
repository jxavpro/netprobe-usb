package com.netprobe.usb.protocol

import com.netprobe.usb.model.DiscoveryNeighbor

/**
 * Unwraps raw L2 Ethernet frames (including optional 802.1Q / 802.1ad VLAN tags)
 * and dispatches LLDP (0x88CC) and CDP (01:00:0c:cc:cc:cc LLC/SNAP) payloads.
 */
object EthernetFrameParser {

    private const val ETHERTYPE_VLAN_8021Q = 0x8100
    private const val ETHERTYPE_VLAN_8021AD = 0x88A8
    private const val ETHERTYPE_LLDP = 0x88CC

    private val CDP_DST_MAC = byteArrayOf(
        0x01, 0x00, 0x0C, 0xCC.toByte(), 0xCC.toByte(), 0xCC.toByte()
    )

    private val LLDP_DST_MACS = listOf(
        byteArrayOf(0x01, 0x80.toByte(), 0xC2.toByte(), 0x00, 0x00, 0x0E),
        byteArrayOf(0x01, 0x80.toByte(), 0xC2.toByte(), 0x00, 0x00, 0x03),
        byteArrayOf(0x01, 0x80.toByte(), 0xC2.toByte(), 0x00, 0x00, 0x00)
    )

    // 802.2 LLC (AA AA 03) + SNAP OUI (00 00 0C) + Cisco CDP PID (20 00)
    private val CDP_LLC_SNAP = byteArrayOf(
        0xAA.toByte(), 0xAA.toByte(), 0x03,
        0x00, 0x00, 0x0C,
        0x20, 0x00
    )

    /**
     * Parses a single Ethernet frame starting at [offset] with length [length].
     * Returns null if the frame is not a valid CDP or LLDP packet.
     */
    fun parseFrame(
        frame: ByteArray,
        offset: Int = 0,
        length: Int = frame.size - offset
    ): DiscoveryNeighbor? {
        if (offset < 0 || length < 18 || offset + length > frame.size) return null

        val sourceMac = formatMac(frame, offset + 6)
        var cursor = offset + 12
        val end = offset + length
        var outerVlan: Int? = null

        // Strip up to two 802.1Q / 802.1ad VLAN tags
        var tagsStripped = 0
        while (tagsStripped < 2 && cursor + 4 <= end) {
            val tpid = readUInt16(frame, cursor)
            if (tpid == ETHERTYPE_VLAN_8021Q || tpid == ETHERTYPE_VLAN_8021AD) {
                val tci = readUInt16(frame, cursor + 2)
                if (outerVlan == null) {
                    outerVlan = tci and 0x0FFF
                }
                cursor += 4
                tagsStripped++
            } else {
                break
            }
        }

        if (cursor + 2 > end) return null
        val etherTypeOrLen = readUInt16(frame, cursor)
        cursor += 2

        // 1. Check LLDP (EtherType 0x88CC)
        if (etherTypeOrLen == ETHERTYPE_LLDP) {
            return LldpParser.parse(
                data = frame,
                offset = cursor,
                length = end - cursor,
                sourceMac = sourceMac,
                outerVlanId = outerVlan,
                rawFrameHex = toHexPreview(frame, offset, length)
            )
        }

        // 2. Check CDP (IEEE 802.3 length <= 1500 + LLC/SNAP AA AA 03 00 00 0C 20 00)
        if (etherTypeOrLen <= 1500 && cursor + CDP_LLC_SNAP.size <= end) {
            if (matchesBytes(frame, cursor, CDP_LLC_SNAP)) {
                val llcEnd = minOf(end, cursor + etherTypeOrLen)
                val cdpStart = cursor + CDP_LLC_SNAP.size
                if (cdpStart < llcEnd) {
                    return CdpParser.parse(
                        data = frame,
                        offset = cdpStart,
                        length = llcEnd - cdpStart,
                        sourceMac = sourceMac,
                        outerVlanId = outerVlan,
                        rawFrameHex = toHexPreview(frame, offset, length)
                    )
                }
            }
        }

        return null
    }

    /**
     * Heuristic fallback scanner for unknown USB NIC framing headers.
     * Searches a raw bulk-IN buffer for LLDP or CDP destination MAC signatures
     * followed by valid LLDP EtherType or CDP LLC/SNAP headers.
     */
    fun scanRawBufferForDiscoveryFrames(buffer: ByteArray, length: Int): List<DiscoveryNeighbor> {
        val results = mutableListOf<DiscoveryNeighbor>()
        val limit = minOf(length, buffer.size)
        var i = 0
        while (i <= limit - 22) {
            val isCdpMac = matchesBytes(buffer, i, CDP_DST_MAC)
            val isLldpMac = !isCdpMac && LLDP_DST_MACS.any { matchesBytes(buffer, i, it) }

            if (isCdpMac || isLldpMac) {
                val candidate = parseFrame(buffer, i, limit - i)
                if (candidate != null) {
                    results.add(candidate)
                    i += 22
                    continue
                }
            }
            i++
        }
        return results
    }

    fun formatMac(data: ByteArray, offset: Int): String {
        if (offset < 0 || offset + 6 > data.size) return "00:00:00:00:00:00"
        return buildString(17) {
            for (i in 0 until 6) {
                if (i > 0) append(':')
                append("%02X".format(data[offset + i].toInt() and 0xFF))
            }
        }
    }

    fun readUInt16(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 8) or
            (data[offset + 1].toInt() and 0xFF)
    }

    fun readUInt32(data: ByteArray, offset: Int): Long {
        return ((data[offset].toLong() and 0xFF) shl 24) or
            ((data[offset + 1].toLong() and 0xFF) shl 16) or
            ((data[offset + 2].toLong() and 0xFF) shl 8) or
            (data[offset + 3].toLong() and 0xFF)
    }

    fun formatIpv4(data: ByteArray, offset: Int): String {
        return "${data[offset].toInt() and 0xFF}." +
            "${data[offset + 1].toInt() and 0xFF}." +
            "${data[offset + 2].toInt() and 0xFF}." +
            "${data[offset + 3].toInt() and 0xFF}"
    }

    fun formatIpv6(data: ByteArray, offset: Int): String {
        val groups = (0 until 8).map { idx ->
            "%x".format(readUInt16(data, offset + idx * 2))
        }
        return groups.joinToString(":")
    }

    fun cleanAscii(data: ByteArray, offset: Int, length: Int): String {
        if (length <= 0) return ""
        val slice = data.copyOfRange(offset, minOf(data.size, offset + length))
        return String(slice, Charsets.UTF_8)
            .replace("\u0000", "")
            .trim()
    }

    fun toHexPreview(data: ByteArray, offset: Int, length: Int, maxBytes: Int = 96): String {
        val count = minOf(length, maxBytes, data.size - offset)
        return buildString(count * 3) {
            for (i in 0 until count) {
                if (i > 0) append(' ')
                append("%02X".format(data[offset + i].toInt() and 0xFF))
            }
            if (length > count) append(" ...")
        }
    }

    private fun matchesBytes(data: ByteArray, offset: Int, pattern: ByteArray): Boolean {
        if (offset + pattern.size > data.size) return false
        for (j in pattern.indices) {
            if (data[offset + j] != pattern[j]) return false
        }
        return true
    }
}
