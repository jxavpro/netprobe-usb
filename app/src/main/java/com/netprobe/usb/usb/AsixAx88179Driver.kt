package com.netprobe.usb.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface

/**
 * Userspace RX driver for ASIX AX88179 / AX88178A USB 3.0 Gigabit Ethernet adapters.
 */
class AsixAx88179Driver : UsbNicDriver {

    override val driverName: String = "ASIX AX88179 (Vendor Mode)"

    private var connection: UsbDeviceConnection? = null
    private var usbInterface: UsbInterface? = null
    private var bulkIn: UsbEndpoint? = null

    override fun open(device: UsbDevice, connection: UsbDeviceConnection): Boolean {
        val targetIface = findBulkInterface(device) ?: return false
        val epIn = UsbNicClassifier.findBulkEndpoint(targetIface, UsbConstants.USB_DIR_IN) ?: return false

        if (!connection.claimInterface(targetIface, true)) {
            return false
        }

        this.connection = connection
        this.usbInterface = targetIface
        this.bulkIn = epIn

        // Read current Medium Status Mode (0x22) and ensure RECEIVE_EN (0x0100) is active
        val mediumBuf = ByteArray(2)
        if (readMac(connection, AX_MEDIUM_STATUS_MODE, mediumBuf) == 2) {
            val medium = LittleEndian.readU16(mediumBuf, 0) or AX_MEDIUM_RECEIVE_EN
            writeMac(connection, AX_MEDIUM_STATUS_MODE, LittleEndian.writeU16(medium))
        }

        // Write RX Control Register (0x0B):
        // PRO(0x0001) | AMALL(0x0002) | AB(0x0008) | AM(0x0010) | SO(0x0080) | DROPCRCERR(0x0100)
        // Note: IPE (0x0200) intentionally omitted so Ethernet header starts at offset 0 cleanly.
        val rxCtl = 0x019B
        writeMac(connection, AX_RX_CTL, LittleEndian.writeU16(rxCtl))

        return true
    }

    override fun readFrames(buffer: ByteArray, timeoutMs: Int): List<ByteArray> {
        val conn = connection ?: return emptyList()
        val ep = bulkIn ?: return emptyList()
        val read = conn.bulkTransfer(ep, buffer, buffer.size, timeoutMs)
        if (read < 18) return emptyList()
        return extractFrames(buffer, read)
    }

    override fun close() {
        val conn = connection ?: return
        usbInterface?.let { runCatching { conn.releaseInterface(it) } }
        usbInterface = null
        bulkIn = null
        connection = null
    }

    private fun findBulkInterface(device: UsbDevice): UsbInterface? {
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (UsbNicClassifier.findBulkEndpoint(iface, UsbConstants.USB_DIR_IN) != null) {
                return iface
            }
        }
        return null
    }

    private fun readMac(conn: UsbDeviceConnection, reg: Int, out: ByteArray): Int {
        return conn.controlTransfer(
            0xC0, AX_ACCESS_MAC, reg, out.size, out, out.size, 1000
        )
    }

    private fun writeMac(conn: UsbDeviceConnection, reg: Int, data: ByteArray): Int {
        return conn.controlTransfer(
            0x40, AX_ACCESS_MAC, reg, data.size, data, data.size, 1000
        )
    }

    companion object {
        private const val AX_ACCESS_MAC = 0x01
        private const val AX_RX_CTL = 0x0B
        private const val AX_MEDIUM_STATUS_MODE = 0x22
        private const val AX_MEDIUM_RECEIVE_EN = 0x0100

        private const val AX_RXHDR_CRC_ERR = 1L shl 29
        private const val AX_RXHDR_DROP_ERR = 1L shl 31

        /**
         * Parses ASIX AX88179 aggregated bulk-IN transfer format:
         *  - Bytes [0 .. hdrOff): concatenated Ethernet packets aligned to 8-byte boundaries
         *  - Bytes [hdrOff .. length-4): pktCnt * 4-byte LE packet descriptors
         *  - Last 4 bytes [length-4 .. length): 4-byte LE RX trailer (pktCnt in low 13 bits, hdrOff in high 16 bits)
         */
        fun extractFrames(buffer: ByteArray, length: Int): List<ByteArray> {
            val limit = minOf(length, buffer.size)
            if (limit < 8) return emptyList()

            val trailer = LittleEndian.readU32(buffer, limit - 4)
            val pktCnt = (trailer and 0x1FFFL).toInt()
            val hdrOff = ((trailer ushr 16) and 0xFFFFL).toInt()

            if (pktCnt <= 0 || hdrOff < 0 || hdrOff + pktCnt * 4 > limit - 4) {
                return emptyList()
            }

            val frames = mutableListOf<ByteArray>()
            var pktOffset = 0
            var descOffset = hdrOff

            repeat(pktCnt) {
                val desc = LittleEndian.readU32(buffer, descOffset)
                descOffset += 4

                val pktLen = ((desc ushr 16) and 0x1FFFL).toInt()
                val hasError = (desc and (AX_RXHDR_CRC_ERR or AX_RXHDR_DROP_ERR)) != 0L

                if (pktLen <= 0 || pktOffset + pktLen > hdrOff) {
                    return frames
                }

                if (!hasError && pktLen >= 14) {
                    // Check if 2-byte IPE alignment padding was prepended by hardware
                    val ethStart = detectIpeOffset(buffer, pktOffset, pktLen)
                    val ethLen = pktLen - ethStart
                    if (ethLen >= 14) {
                        frames.add(buffer.copyOfRange(pktOffset + ethStart, pktOffset + pktLen))
                    }
                }

                pktOffset += (pktLen + 7) and 7.inv()
            }

            return frames
        }

        private fun detectIpeOffset(buf: ByteArray, offset: Int, len: Int): Int {
            // If bytes +0..+1 are 0x00,0x00 and bytes +2..+7 start with known multicast MACs (01:80:C2 or 01:00:0C), skip 2B IPE pad
            if (len >= 20 && buf[offset] == 0.toByte() && buf[offset + 1] == 0.toByte()) {
                val b2 = buf[offset + 2].toInt() and 0xFF
                val b3 = buf[offset + 3].toInt() and 0xFF
                val b4 = buf[offset + 4].toInt() and 0xFF
                if (b2 == 0x01 && ((b3 == 0x80 && b4 == 0xC2) || (b3 == 0x00 && b4 == 0x0C))) {
                    return 2
                }
            }
            return 0
        }
    }
}
