package com.netprobe.usb.protocol

import com.netprobe.usb.model.DiscoveryNeighbor
import com.netprobe.usb.model.DiscoveryProtocol
import com.netprobe.usb.protocol.EthernetFrameParser.cleanAscii
import com.netprobe.usb.protocol.EthernetFrameParser.formatIpv4
import com.netprobe.usb.protocol.EthernetFrameParser.formatIpv6
import com.netprobe.usb.protocol.EthernetFrameParser.readUInt16
import com.netprobe.usb.protocol.EthernetFrameParser.readUInt32

/**
 * Cisco Discovery Protocol (CDP v1/v2) decoder.
 */
object CdpParser {

    private const val TLV_DEVICE_ID = 0x0001
    private const val TLV_ADDRESSES = 0x0002
    private const val TLV_PORT_ID = 0x0003
    private const val TLV_CAPABILITIES = 0x0004
    private const val TLV_VERSION = 0x0005
    private const val TLV_PLATFORM = 0x0006
    private const val TLV_VTP_DOMAIN = 0x0009
    private const val TLV_NATIVE_VLAN = 0x000A
    private const val TLV_DUPLEX = 0x000B
    private const val TLV_VOIP_VLAN_REPLY = 0x000E
    private const val TLV_POWER_CONSUMPTION = 0x0010
    private const val TLV_MGMT_ADDRESSES = 0x0016
    private const val TLV_POWER_AVAILABLE = 0x001A

    fun parse(
        data: ByteArray,
        offset: Int,
        length: Int,
        sourceMac: String,
        outerVlanId: Int? = null,
        rawFrameHex: String = ""
    ): DiscoveryNeighbor? {
        val end = minOf(data.size, offset + length)
        if (end - offset < 4) return null

        val version = data[offset].toInt() and 0xFF
        if (version != 1 && version != 2) return null

        val ttlSeconds = data[offset + 1].toInt() and 0xFF
        var cursor = offset + 4 // skip version(1), ttl(1), checksum(2)

        var deviceId: String? = null
        var portId: String? = null
        var platform: String? = null
        var softwareVersion: String? = null
        var vtpDomain: String? = null
        var nativeVlanId: Int? = null
        var voiceVlanId: Int? = null
        var duplex: String? = null
        var poeInfo: String? = null
        val capabilities = mutableListOf<String>()
        val addresses = mutableListOf<String>()

        while (cursor + 4 <= end) {
            val tlvType = readUInt16(data, cursor)
            val tlvLen = readUInt16(data, cursor + 2)
            if (tlvLen < 4 || cursor + tlvLen > end) break

            val valOff = cursor + 4
            val valLen = tlvLen - 4

            when (tlvType) {
                TLV_DEVICE_ID -> deviceId = cleanAscii(data, valOff, valLen).takeIf { it.isNotEmpty() }
                TLV_ADDRESSES, TLV_MGMT_ADDRESSES -> {
                    decodeAddresses(data, valOff, valLen).forEach { addr ->
                        if (addr !in addresses) addresses.add(addr)
                    }
                }

                TLV_PORT_ID -> portId = cleanAscii(data, valOff, valLen).takeIf { it.isNotEmpty() }
                TLV_CAPABILITIES -> if (valLen >= 4) {
                    val mask = readUInt32(data, valOff).toInt()
                    capabilities.addAll(decodeCapabilities(mask))
                }

                TLV_VERSION -> softwareVersion = cleanAscii(data, valOff, valLen).takeIf { it.isNotEmpty() }
                TLV_PLATFORM -> platform = cleanAscii(data, valOff, valLen).takeIf { it.isNotEmpty() }
                TLV_VTP_DOMAIN -> vtpDomain = cleanAscii(data, valOff, valLen).takeIf { it.isNotEmpty() }
                TLV_NATIVE_VLAN -> if (valLen >= 2) {
                    nativeVlanId = readUInt16(data, valOff)
                }

                TLV_DUPLEX -> if (valLen >= 1) {
                    duplex = if ((data[valOff].toInt() and 0xFF) == 1) "Full Duplex" else "Half Duplex"
                }

                TLV_VOIP_VLAN_REPLY -> if (valLen >= 3) {
                    val vlan = readUInt16(data, valOff + 1)
                    if (vlan in 1..4094) voiceVlanId = vlan
                }

                TLV_POWER_CONSUMPTION -> if (valLen >= 2) {
                    val mw = readUInt16(data, valOff)
                    poeInfo = "%.1f W consumed (%d mW)".format(mw / 1000.0, mw)
                }

                TLV_POWER_AVAILABLE -> if (valLen >= 12) {
                    val mw = readUInt32(data, valOff + 8)
                    val availableStr = "%.1f W available".format(mw / 1000.0)
                    poeInfo = poeInfo?.let { "$it | $availableStr" } ?: availableStr
                }
            }

            cursor += tlvLen
        }

        if (deviceId == null && portId == null && platform == null) return null

        return DiscoveryNeighbor(
            protocol = DiscoveryProtocol.CDP,
            sourceMac = sourceMac,
            outerVlanId = outerVlanId,
            switchName = deviceId,
            chassisId = deviceId,
            portId = portId,
            managementAddresses = addresses,
            platformOrDescription = platform,
            softwareVersion = softwareVersion,
            nativeVlanId = nativeVlanId,
            voiceVlanId = voiceVlanId,
            capabilities = capabilities.distinct(),
            duplexOrLinkSpeed = duplex,
            poeInfo = poeInfo,
            vtpDomain = vtpDomain,
            ttlSeconds = ttlSeconds,
            rawFrameHex = rawFrameHex
        )
    }

    private fun decodeAddresses(data: ByteArray, offset: Int, length: Int): List<String> {
        if (length < 4) return emptyList()
        val end = offset + length
        val count = readUInt32(data, offset).toInt().coerceIn(0, 32)
        var cursor = offset + 4
        val result = mutableListOf<String>()

        repeat(count) {
            if (cursor + 2 > end) return result
            val protoType = data[cursor].toInt() and 0xFF
            val protoLen = data[cursor + 1].toInt() and 0xFF
            cursor += 2
            if (cursor + protoLen + 2 > end) return result

            val protoOffset = cursor
            cursor += protoLen

            val addrLen = readUInt16(data, cursor)
            cursor += 2
            if (cursor + addrLen > end) return result

            // NLPID IPv4: protoType=1, protoLen=1, proto=0xCC
            val isIpv4 = protoType == 1 && protoLen == 1 &&
                (data[protoOffset].toInt() and 0xFF) == 0xCC && addrLen == 4
            // NLPID IPv6 (0x8E) or SNAP IPv6 (proto ends in 0x86DD)
            val isIpv6 = addrLen == 16 && (
                (protoType == 1 && protoLen == 1 && (data[protoOffset].toInt() and 0xFF) == 0x8E) ||
                    (protoType == 2 && protoLen >= 2 && readUInt16(data, protoOffset + protoLen - 2) == 0x86DD)
                )

            when {
                isIpv4 -> result.add(formatIpv4(data, cursor))
                isIpv6 -> result.add(formatIpv6(data, cursor))
            }

            cursor += addrLen
        }
        return result
    }

    private fun decodeCapabilities(mask: Int): List<String> {
        val mapping = listOf(
            0x01 to "Router",
            0x02 to "Transparent Bridge",
            0x04 to "Source Route Bridge",
            0x08 to "Switch",
            0x10 to "Host",
            0x20 to "IGMP",
            0x40 to "Repeater",
            0x80 to "VoIP Phone"
        )
        return mapping.mapNotNull { (bit, label) -> if ((mask and bit) != 0) label else null }
    }
}
