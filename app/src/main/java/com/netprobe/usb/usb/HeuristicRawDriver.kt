package com.netprobe.usb.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface

/**
 * Fallback userspace bulk-IN reader for unrecognized USB Ethernet chipsets.
 * Returns raw bulk transfer chunks so the discovery engine can scan for CDP/LLDP signatures.
 */
class HeuristicRawDriver : UsbNicDriver {

    override val driverName: String = "Generic USB Raw Scanner"

    private var connection: UsbDeviceConnection? = null
    private var usbInterface: UsbInterface? = null
    private var bulkIn: UsbEndpoint? = null

    override fun open(device: UsbDevice, connection: UsbDeviceConnection): Boolean {
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            val epIn = UsbNicClassifier.findBulkEndpoint(iface, UsbConstants.USB_DIR_IN)
            if (epIn != null && connection.claimInterface(iface, true)) {
                this.connection = connection
                this.usbInterface = iface
                this.bulkIn = epIn
                return true
            }
        }
        return false
    }

    override fun readFrames(buffer: ByteArray, timeoutMs: Int): List<ByteArray> {
        val conn = connection ?: return emptyList()
        val ep = bulkIn ?: return emptyList()
        val read = conn.bulkTransfer(ep, buffer, buffer.size, timeoutMs)
        if (read <= 0) return emptyList()
        return listOf(buffer.copyOf(read))
    }

    override fun close() {
        val conn = connection ?: return
        usbInterface?.let { runCatching { conn.releaseInterface(it) } }
        usbInterface = null
        bulkIn = null
        connection = null
    }
}
