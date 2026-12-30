package com.netprobe.usb.protocol

import com.netprobe.usb.model.DiscoveryNeighbor
import com.netprobe.usb.model.DiscoveryProtocol
import com.netprobe.usb.protocol.EthernetFrameParser.cleanAscii
import com.netprobe.usb.protocol.EthernetFrameParser.formatIpv4
import com.netprobe.usb.protocol.EthernetFrameParser.formatIpv6
import com.netprobe.usb.protocol.EthernetFrameParser.formatMac
import com.netprobe.usb.protocol.EthernetFrameParser.readUInt16

/**
 * IEEE 802.1AB LLDP decoder with IEEE 802.1 (VLAN), IEEE 802.3 (Speed/Duplex/PoE),
 * and TIA-1057 LLDP-MED (Voice VLAN / PoE / Inventory) organizational TLV support.
 */
object LldpParser {

    private const val TLV_END = 0
    private const val TLV_CHASSIS_ID = 1
    private const val TLV_PORT_ID = 2
    private const val TLV_TTL = 3
    private const val TLV_PORT_DESC = 4
    private const val TLV_SYSTEM_NAME = 5
    private const val TLV_SYSTEM_DESC = 6
    private const val TLV_SYSTEM_CAPS = 7
    private const val TLV_MGMT_ADDR = 8
    private const val TLV_ORG_SPECIFIC = 127

    private const val OUI_IEEE_8021 = 0x0080C2
    private const val OUI_IEEE_8023 = 0x00120F
    private const val OUI_TIA_MED = 0x0012BB

    fun parse(
        data: ByteArray,
        offset: Int,
        length: Int,
        sourceMac: String,
        outerVlanId: Int? = null,
        rawFrameHex: String = ""
    ): DiscoveryNeighbor? {
        val end = minOf(data.size, offset + length)
        var cursor = offset

        var chassisId: String? = null
        var portId: String? = null
        var ttlSeconds: Int? = null
        var portDesc: String? = null
        var systemName: String? = null
        var systemDesc: String? = null
        val capabilities = mutableListOf<String>()
        val mgmtAddresses = mutableListOf<String>()
        var nativeVlanId: Int? = null
        var voiceVlanId: Int? = null
        val vlanNames = mutableListOf<String>()
        var duplexOrSpeed: String? = null
        var poeInfo: String? = null
        var medModel: String? = null
        var medFirmware: String? = null
        var sawMandatoryTlv = false

        while (cursor + 2 <= end) {
            val tlvHeader = readUInt16(data, cursor)
            val tlvType = (tlvHeader ushr 9) and 0x7F
            val tlvLen = tlvHeader and 0x01FF
            cursor += 2

            if (tlvType == TLV_END) {
                break
            }
            if (cursor + tlvLen > end) {
                break
            }

            when (tlvType) {
                TLV_CHASSIS_ID -> if (tlvLen >= 2) {
                    sawMandatoryTlv = true
                    chassisId = decodeChassisOrPortId(data, cursor, tlvLen, isChassis = true)
                }

                TLV_PORT_ID -> if (tlvLen >= 2) {
                    sawMandatoryTlv = true
                    portId = decodeChassisOrPortId(data, cursor, tlvLen, isChassis = false)
                }

                TLV_TTL -> if (tlvLen >= 2) {
                    ttlSeconds = readUInt16(data, cursor)
                }

                TLV_PORT_DESC -> {
                    val value = cleanAscii(data, cursor, tlvLen)
                    if (value.isNotEmpty()) portDesc = value
                }

                TLV_SYSTEM_NAME -> {
                    val value = cleanAscii(data, cursor, tlvLen)
                    if (value.isNotEmpty()) systemName = value
                }

                TLV_SYSTEM_DESC -> {
                    val value = cleanAscii(data, cursor, tlvLen)
                    if (value.isNotEmpty()) systemDesc = value
                }

                TLV_SYSTEM_CAPS -> if (tlvLen >= 4) {
                    val enabled = readUInt16(data, cursor + 2)
                    val supported = readUInt16(data, cursor)
                    val mask = if (enabled != 0) enabled else supported
                    capabilities.addAll(decodeCapabilities(mask))
                }

                TLV_MGMT_ADDR -> if (tlvLen >= 2) {
                    decodeManagementAddress(data, cursor, tlvLen)?.let { addr ->
                        if (addr !in mgmtAddresses) mgmtAddresses.add(addr)
                    }
                }

                TLV_ORG_SPECIFIC -> if (tlvLen >= 4) {
                    val oui = ((data[cursor].toInt() and 0xFF) shl 16) or
                        ((data[cursor + 1].toInt() and 0xFF) shl 8) or
                        (data[cursor + 2].toInt() and 0xFF)
                    val subtype = data[cursor + 3].toInt() and 0xFF
                    val valOff = cursor + 4
                    val valLen = tlvLen - 4

                    when (oui) {
                        OUI_IEEE_8021 -> {
                            when (subtype) {
                                1 -> if (valLen >= 2) { // Port VLAN ID (PVID)
                                    nativeVlanId = readUInt16(data, valOff)
                                }

                                3 -> if (valLen >= 3) { // VLAN Name
                                    val vlanId = readUInt16(data, valOff)
                                    val nameLen = data[valOff + 2].toInt() and 0xFF
                                    if (valLen >= 3 + nameLen) {
                                        val name = cleanAscii(data, valOff + 3, nameLen)
                                        vlanNames.add(
                                            if (name.isNotEmpty()) "VLAN $vlanId ($name)" else "VLAN $vlanId"
                                        )
                                    }
                                }
                            }
                        }

                        OUI_IEEE_8023 -> {
                            when (subtype) {
                                1 -> if (valLen >= 5) { // MAC/PHY Configuration/Status
                                    val autoNegFlags = data[valOff].toInt() and 0xFF
                                    val mauType = readUInt16(data, valOff + 3)
                                    val mauText = decodeMauType(mauType)
                                    val autoNeg = if ((autoNegFlags and 0x02) != 0) "Auto-Neg On" else "Auto-Neg Off"
                                    duplexOrSpeed = "$mauText ($autoNeg)"
                                }

                                2 -> if (valLen >= 3) { // Power via MDI (PoE)
                                    poeInfo = decode8023Poe(data, valOff, valLen)
                                }
                            }
                        }

                        OUI_TIA_MED -> {
                            when (subtype) {
                                2 -> if (valLen >= 4) { // Network Policy (Voice VLAN)
                                    val appType = data[valOff].toInt() and 0xFF
                                    val b1 = data[valOff + 1].toInt() and 0xFF
                                    val b2 = data[valOff + 2].toInt() and 0xFF
                                    val unknownFlag = (b1 and 0x80) != 0
                                    val vlanId = ((b1 and 0x1F) shl 7) or ((b2 ushr 1) and 0x7F)
                                    if (!unknownFlag && vlanId in 1..4094 && (appType == 1 || appType == 2)) {
                                        voiceVlanId = vlanId
                                    }
                                }

                                4 -> if (valLen >= 3) { // Extended Power-via-MDI
                                    val wattsTenths = readUInt16(data, valOff + 1)
                                    val watts = wattsTenths / 10.0
                                    if (watts > 0.0) {
                                        poeInfo = poeInfo?.let { "$it | MED %.1f W".format(watts) }
                                            ?: "LLDP-MED PoE %.1f W".format(watts)
                                    }
                                }

                                6 -> medFirmware = cleanAscii(data, valOff, valLen).takeIf { it.isNotEmpty() }
                                10 -> medModel = cleanAscii(data, valOff, valLen).takeIf { it.isNotEmpty() }
                            }
                        }
                    }
                }
            }

            cursor += tlvLen
        }

        if (!sawMandatoryTlv && systemName == null) return null

        val description = buildString {
            if (!medModel.isNullOrBlank()) append(medModel)
            if (!systemDesc.isNullOrBlank()) {
                if (isNotEmpty()) append(" — ")
                append(systemDesc)
            }
        }.ifBlank { null }

        return DiscoveryNeighbor(
            protocol = DiscoveryProtocol.LLDP,
            sourceMac = sourceMac,
            outerVlanId = outerVlanId,
            switchName = systemName ?: chassisId,
            chassisId = chassisId,
            portId = portId,
            portDescription = portDesc,
            managementAddresses = mgmtAddresses,
            platformOrDescription = description,
            softwareVersion = medFirmware,
            nativeVlanId = nativeVlanId,
            voiceVlanId = voiceVlanId,
            vlanNames = vlanNames.distinct(),
            capabilities = capabilities.distinct(),
            duplexOrLinkSpeed = duplexOrSpeed,
            poeInfo = poeInfo,
            ttlSeconds = ttlSeconds,
            rawFrameHex = rawFrameHex
        )
    }

    private fun decodeChassisOrPortId(
        data: ByteArray,
        offset: Int,
        length: Int,
        isChassis: Boolean
    ): String {
        val subtype = data[offset].toInt() and 0xFF
        val valOff = offset + 1
        val valLen = length - 1
        if (valLen <= 0) return ""

        val macSubtype = if (isChassis) 4 else 3
        val netAddrSubtype = if (isChassis) 5 else 4

        return when (subtype) {
            macSubtype -> if (valLen >= 6) formatMac(data, valOff) else cleanAscii(data, valOff, valLen)
            netAddrSubtype -> decodeNetworkAddress(data, valOff, valLen)
            else -> cleanAscii(data, valOff, valLen)
        }
    }

    private fun decodeNetworkAddress(data: ByteArray, offset: Int, length: Int): String {
        if (length < 2) return ""
        val family = data[offset].toInt() and 0xFF
        return when {
            family == 1 && length >= 5 -> formatIpv4(data, offset + 1)
            family == 2 && length >= 17 -> formatIpv6(data, offset + 1)
            family == 6 && length >= 7 -> formatMac(data, offset + 1)
            else -> cleanAscii(data, offset + 1, length - 1)
        }
    }

    private fun decodeManagementAddress(data: ByteArray, offset: Int, length: Int): String? {
        val addrStrLen = data[offset].toInt() and 0xFF
        if (addrStrLen < 2 || offset + 1 + addrStrLen > data.size || 1 + addrStrLen > length) {
            return null
        }
        return decodeNetworkAddress(data, offset + 1, addrStrLen).takeIf { it.isNotBlank() }
    }

    private fun decodeCapabilities(mask: Int): List<String> {
        val names = listOf(
            0x0001 to "Other",
            0x0002 to "Repeater",
            0x0004 to "Switch (Bridge)",
            0x0008 to "WLAN AP",
            0x0010 to "Router",
            0x0020 to "Telephone",
            0x0040 to "DOCSIS",
            0x0080 to "Station"
        )
        return names.mapNotNull { (bit, label) -> if ((mask and bit) != 0) label else null }
    }

    private fun decodeMauType(mauType: Int): String = when (mauType) {
        10 -> "10BASE-T Half"
        11 -> "10BASE-T Full"
        15 -> "100BASE-TX Half"
        16 -> "100BASE-TX Full"
        29 -> "1000BASE-T Half"
        30 -> "1000BASE-T Full"
        36 -> "10GBASE-SR"
        40 -> "10GBASE-T Full"
        55 -> "2.5GBASE-T Full"
        56 -> "5GBASE-T Full"
        else -> "MAU Type $mauType"
    }

    private fun decode8023Poe(data: ByteArray, offset: Int, length: Int): String {
        val supportByte = data[offset].toInt() and 0xFF
        val powerClass = (data[offset + 2].toInt() and 0xFF) - 1
        val isPse = (supportByte and 0x01) != 0
        val mdiEnabled = (supportByte and 0x04) != 0

        val base = buildString {
            append(if (isPse) "PSE" else "PD")
            append(if (mdiEnabled) " Enabled" else " Disabled")
            if (powerClass in 0..8) append(" (Class $powerClass)")
        }

        // 802.3at TLV extension includes requested + allocated power (bytes 5..8)
        if (length >= 8) {
            val allocatedTenths = readUInt16(data, offset + 6)
            if (allocatedTenths > 0) {
                return "$base, %.1f W allocated".format(allocatedTenths / 10.0)
            }
        }
        return base
    }
}
