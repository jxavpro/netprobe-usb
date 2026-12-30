package com.netprobe.usb.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface

/**
 * Userspace RX driver for ASIX AX88772 / AX88772A / AX88772B / AX88178 USB 2.0 Ethernet adapters.
 */
class AsixAx88772Driver : UsbNicDriver {

    override val driverName: String = "ASIX AX88772 (Vendor Mode)"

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

        // AX_CMD_WRITE_RX_CTL (0x10):
        // PRO(0x0001) | AMALL(0x0002) | AB(0x0008) | AM(0x0010) | SO(0x0080) = 0x009B
        connection.controlTransfer(
            0x40,
            AX_CMD_WRITE_RX_CTL,
            0x009B,
            0,
            null,
            0,
            1000
        )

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

    companion object {
        private const val AX_CMD_WRITE_RX_CTL = 0x10

        /**
         * Parses ASIX AX88772 bulk-IN framing:
         * Each frame is preceded by a 4-byte LE header: [len16, (~len16) & 0xFFFF],
         * where length is in the low 11 bits (0x07FF) and frames are padded to 2-byte alignment.
         */
        fun extractFrames(buffer: ByteArray, length: Int): List<ByteArray> {
            val frames = mutableListOf<ByteArray>()
            val limit = minOf(length, buffer.size)
            var offset = 0

            while (offset + 4 <= limit) {
                val lenField = LittleEndian.readU16(buffer, offset) and 0x07FF
                val invField = LittleEndian.readU16(buffer, offset + 2) and 0x07FF
                offset += 4

                if ((lenField xor invField) != 0x07FF) {
                    break
                }
                if (lenField < 14 || offset + lenField > limit) {
                    break
                }

                frames.add(buffer.copyOfRange(offset, offset + lenField))
                // Pad to even (2-byte) boundary
                offset += (lenField + 1) and 1.inv()
            }
            return frames
        }
    }
}
