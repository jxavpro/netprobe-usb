package com.netprobe.usb.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface

/**
 * Userspace RX driver for Realtek RTL8152 / RTL8153 / RTL8156 vendor-specific mode.
 * Used when the adapter does not expose or activate a CDC-ECM USB configuration.
 */
class RealtekRtl815xDriver : UsbNicDriver {

    override val driverName: String = "Realtek RTL815x (Vendor Mode)"

    private var connection: UsbDeviceConnection? = null
    private var usbInterface: UsbInterface? = null
    private var bulkIn: UsbEndpoint? = null

    override fun open(device: UsbDevice, connection: UsbDeviceConnection): Boolean {
        val targetIface = findVendorInterface(device) ?: return false
        val epIn = UsbNicClassifier.findBulkEndpoint(targetIface, UsbConstants.USB_DIR_IN) ?: return false

        if (!connection.claimInterface(targetIface, true)) {
            return false
        }

        this.connection = connection
        this.usbInterface = targetIface
        this.bulkIn = epIn

        // Configure Realtek PLA registers to receive all multicast + promiscuous frames
        // PLA_MAR (0xCD00, 8 bytes): accept all multicast hash buckets
        writePlaBytes(connection, PLA_MAR, ByteArray(8) { 0xFF.toByte() })

        // PLA_RCR (0xC010, 4 bytes): RCR_AAP(0x01) | RCR_APM(0x02) | RCR_AM(0x04) | RCR_AB(0x08)
        val currentRcr = readPlaDword(connection, PLA_RCR)
        writePlaDword(connection, PLA_RCR, currentRcr or 0x0000000FL)

        // Ensure PLA_RMS (0xC016, 2 bytes) allows full-size Ethernet + VLAN frames (>= 1522)
        val currentRms = readPlaWord(connection, PLA_RMS)
        if (currentRms < 1518) {
            writePlaWord(connection, PLA_RMS, 1522)
        }

        // Ensure PLA_CR (0xE813, 1 byte) has CR_RE (0x08) receive enabled
        val currentCr = readPlaByte(connection, PLA_CR)
        if ((currentCr and 0x08) == 0) {
            writePlaByte(connection, PLA_CR, currentCr or 0x08)
        }

        return true
    }

    override fun readFrames(buffer: ByteArray, timeoutMs: Int): List<ByteArray> {
        val conn = connection ?: return emptyList()
        val ep = bulkIn ?: return emptyList()
        val read = conn.bulkTransfer(ep, buffer, buffer.size, timeoutMs)
        if (read <= RX_DESC_SIZE) return emptyList()
        return extractFrames(buffer, read)
    }

    override fun close() {
        val conn = connection ?: return
        usbInterface?.let { runCatching { conn.releaseInterface(it) } }
        usbInterface = null
        bulkIn = null
        connection = null
    }

    private fun findVendorInterface(device: UsbDevice): UsbInterface? {
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (UsbNicClassifier.findBulkEndpoint(iface, UsbConstants.USB_DIR_IN) != null) {
                return iface
            }
        }
        return null
    }

    private fun readPlaDword(conn: UsbDeviceConnection, reg: Int): Long {
        val buf = ByteArray(4)
        val ret = conn.controlTransfer(
            REQ_TYPE_IN, RTL8152_REQ_GET_REGS, reg, MCU_TYPE_PLA or BYTE_EN_DWORD, buf, 4, 1000
        )
        return if (ret == 4) LittleEndian.readU32(buf, 0) else 0L
    }

    private fun writePlaDword(conn: UsbDeviceConnection, reg: Int, value: Long) {
        val buf = LittleEndian.writeU32(value)
        conn.controlTransfer(
            REQ_TYPE_OUT, RTL8152_REQ_SET_REGS, reg, MCU_TYPE_PLA or BYTE_EN_DWORD, buf, 4, 1000
        )
    }

    private fun readPlaWord(conn: UsbDeviceConnection, reg: Int): Int {
        val aligned = reg and 0xFFFC
        val shift = (reg and 0x03) * 8
        return ((readPlaDword(conn, aligned) ushr shift) and 0xFFFF).toInt()
    }

    private fun writePlaWord(conn: UsbDeviceConnection, reg: Int, value: Int) {
        val buf = LittleEndian.writeU16(value)
        val byteEn = if ((reg and 0x02) != 0) 0x00CC else 0x0033
        conn.controlTransfer(
            REQ_TYPE_OUT, RTL8152_REQ_SET_REGS, reg and 0xFFFE, MCU_TYPE_PLA or byteEn, buf, 2, 1000
        )
    }

    private fun readPlaByte(conn: UsbDeviceConnection, reg: Int): Int {
        val aligned = reg and 0xFFFC
        val shift = (reg and 0x03) * 8
        return ((readPlaDword(conn, aligned) ushr shift) and 0xFF).toInt()
    }

    private fun writePlaByte(conn: UsbDeviceConnection, reg: Int, value: Int) {
        val shift = reg and 0x03
        val buf = ByteArray(4)
        buf[shift] = (value and 0xFF).toByte()
        val mask = (0x11 shl shift) and 0xFF
        conn.controlTransfer(
            REQ_TYPE_OUT, RTL8152_REQ_SET_REGS, reg and 0xFFFC, MCU_TYPE_PLA or mask, buf, 4, 1000
        )
    }

    private fun writePlaBytes(conn: UsbDeviceConnection, reg: Int, data: ByteArray) {
        conn.controlTransfer(
            REQ_TYPE_OUT, RTL8152_REQ_SET_REGS, reg, MCU_TYPE_PLA or BYTE_EN_DWORD, data, data.size, 1000
        )
    }

    companion object {
        private const val REQ_TYPE_IN = 0xC0
        private const val REQ_TYPE_OUT = 0x40
        private const val RTL8152_REQ_GET_REGS = 0x05
        private const val RTL8152_REQ_SET_REGS = 0x05
        private const val MCU_TYPE_PLA = 0x0100
        private const val BYTE_EN_DWORD = 0x00FF

        private const val PLA_RCR = 0xC010
        private const val PLA_RMS = 0xC016
        private const val PLA_MAR = 0xCD00
        private const val PLA_CR = 0xE813

        const val RX_DESC_SIZE = 24

        /**
         * Parses Realtek r8152/r8153 aggregated USB bulk-IN RX descriptors into raw Ethernet frames.
         */
        fun extractFrames(buffer: ByteArray, length: Int): List<ByteArray> {
            val frames = mutableListOf<ByteArray>()
            val limit = minOf(length, buffer.size)
            var offset = 0

            while (offset + RX_DESC_SIZE <= limit) {
                val opts1 = LittleEndian.readU32(buffer, offset)
                val pktLen = (opts1 and 0x7FFFL).toInt()
                if (pktLen < 14 || offset + RX_DESC_SIZE + pktLen > limit) {
                    break
                }

                // Strip 4-byte Ethernet FCS when present
                val ethLen = if (pktLen > 18) pktLen - 4 else pktLen
                val start = offset + RX_DESC_SIZE
                frames.add(buffer.copyOfRange(start, start + ethLen))

                // Next descriptor is aligned to an 8-byte boundary
                val alignedPktLen = (pktLen + 7) and 7.inv()
                offset += RX_DESC_SIZE + alignedPktLen
            }
            return frames
        }
    }
}
