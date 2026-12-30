package com.netprobe.usb.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface

/**
 * Standard USB CDC-ECM (Communications Device Class - Ethernet Control Model) userspace RX driver.
 * Also works with multi-configuration Realtek RTL8153/8156 and ASIX AX88179A adapters that expose
 * a CDC-ECM USB configuration.
 */
class CdcEcmDriver : UsbNicDriver {

    override val driverName: String = "USB CDC-ECM (Promiscuous)"

    private var connection: UsbDeviceConnection? = null
    private var commInterface: UsbInterface? = null
    private var dataInterface: UsbInterface? = null
    private var bulkIn: UsbEndpoint? = null

    override fun open(device: UsbDevice, connection: UsbDeviceConnection): Boolean {
        val cdcConfig = UsbNicClassifier.findCdcEcmConfiguration(device) ?: return false

        // Switch USB configuration if the device exposes multiple configs (e.g. RTL8153 Config #2)
        if (device.configurationCount > 1) {
            connection.setConfiguration(cdcConfig)
        }

        var foundComm: UsbInterface? = null
        var foundData: UsbInterface? = null
        var foundBulkIn: UsbEndpoint? = null

        for (i in 0 until cdcConfig.interfaceCount) {
            val iface = cdcConfig.getInterface(i)
            if (UsbNicClassifier.isCdcEcmInterface(iface) && foundComm == null) {
                foundComm = iface
            }
            if (iface.interfaceClass == UsbConstants.USB_CLASS_CDC_DATA) {
                val epIn = UsbNicClassifier.findBulkEndpoint(iface, UsbConstants.USB_DIR_IN)
                if (epIn != null) {
                    foundData = iface
                    foundBulkIn = epIn
                }
            }
        }

        if (foundComm == null || foundData == null || foundBulkIn == null) {
            return false
        }

        if (!connection.claimInterface(foundComm, true)) {
            return false
        }
        if (!connection.claimInterface(foundData, true)) {
            connection.releaseInterface(foundComm)
            return false
        }

        // Activate the CDC-Data alternate setting containing the bulk endpoints
        connection.setInterface(foundData)

        // CDC-ECM SET_ETHERNET_PACKET_FILTER (0x43):
        // 0x0001 PROMISCUOUS | 0x0002 ALL_MULTICAST | 0x0004 DIRECTED | 0x0008 BROADCAST | 0x0010 MULTICAST
        connection.controlTransfer(
            0x21, // Host-to-device | Class | Interface
            0x43, // SET_ETHERNET_PACKET_FILTER
            0x001F,
            foundComm.id,
            null,
            0,
            1000
        )

        this.connection = connection
        this.commInterface = foundComm
        this.dataInterface = foundData
        this.bulkIn = foundBulkIn
        return true
    }

    override fun readFrames(buffer: ByteArray, timeoutMs: Int): List<ByteArray> {
        val conn = connection ?: return emptyList()
        val ep = bulkIn ?: return emptyList()
        val read = conn.bulkTransfer(ep, buffer, buffer.size, timeoutMs)
        if (read < 14) return emptyList()
        return listOf(buffer.copyOf(read))
    }

    override fun close() {
        val conn = connection ?: return
        dataInterface?.let { runCatching { conn.releaseInterface(it) } }
        commInterface?.let { runCatching { conn.releaseInterface(it) } }
        dataInterface = null
        commInterface = null
        bulkIn = null
        connection = null
    }
}
