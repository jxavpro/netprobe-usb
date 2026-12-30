package com.netprobe.usb.usb

import android.hardware.usb.UsbConfiguration
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface

enum class UsbChipsetFamily(val displayName: String) {
    CDC_ECM("USB CDC-ECM"),
    REALTEK_RTL815X("Realtek RTL8152/8153/8156"),
    ASIX_AX88179("ASIX AX88179 / AX88178A"),
    ASIX_AX88772("ASIX AX88772 / AX88178"),
    GENERIC_USB_NIC("Generic USB Ethernet")
}

object UsbNicClassifier {

    private const val VID_REALTEK = 0x0BDA
    private const val VID_ASIX = 0x0B95
    private const val VID_TPLINK = 0x2357
    private const val VID_SAMSUNG = 0x04E8
    private const val VID_LENOVO = 0x17EF
    private const val VID_DELL = 0x413C
    private const val VID_APPLE = 0x05AC

    private val REALTEK_VID_PIDS = setOf(
        VID_REALTEK to 0x8152,
        VID_REALTEK to 0x8153,
        VID_REALTEK to 0x8156,
        VID_REALTEK to 0x8150,
        VID_TPLINK to 0x0601,
        VID_TPLINK to 0x0602,
        VID_SAMSUNG to 0xA101,
        VID_LENOVO to 0x720F,
        VID_LENOVO to 0x7214,
        VID_DELL to 0x81A7,
        VID_DELL to 0x81A8
    )

    private val ASIX_179_VID_PIDS = setOf(
        VID_ASIX to 0x1790,
        VID_ASIX to 0x178A
    )

    private val ASIX_772_VID_PIDS = setOf(
        VID_ASIX to 0x7720,
        VID_ASIX to 0x772A,
        VID_ASIX to 0x772B,
        VID_ASIX to 0x1720,
        VID_ASIX to 0x1780,
        VID_APPLE to 0x1402
    )

    // USB classes that are definitely NOT Ethernet NICs
    private val NON_NIC_CLASSES = setOf(
        UsbConstants.USB_CLASS_HUB,
        UsbConstants.USB_CLASS_HID,
        UsbConstants.USB_CLASS_MASS_STORAGE,
        UsbConstants.USB_CLASS_AUDIO,
        UsbConstants.USB_CLASS_VIDEO,
        UsbConstants.USB_CLASS_PRINTER,
        UsbConstants.USB_CLASS_STILL_IMAGE
    )

    fun isLikelyUsbNic(device: UsbDevice): Boolean {
        val pair = device.vendorId to device.productId
        if (pair in REALTEK_VID_PIDS || pair in ASIX_179_VID_PIDS || pair in ASIX_772_VID_PIDS) {
            return true
        }
        if (findCdcEcmConfiguration(device) != null) return true

        // Check if any interface is CDC-ECM (2/6), CDC-NCM (2/13), or Wireless RNDIS (224/1/3)
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (isCdcEcmInterface(iface) || isCdcNcmInterface(iface)) return true
        }

        // Known NIC vendors with vendor-specific bulk interfaces
        if ((device.vendorId == VID_REALTEK || device.vendorId == VID_ASIX) &&
            hasBulkInEndpoint(device)
        ) {
            return true
        }

        // Exclude obvious non-NIC classes (hubs, storage, HID, audio, video)
        if (device.deviceClass in NON_NIC_CLASSES) return false
        var allNonNic = device.interfaceCount > 0
        for (i in 0 until device.interfaceCount) {
            if (device.getInterface(i).interfaceClass !in NON_NIC_CLASSES) {
                allNonNic = false
                break
            }
        }
        if (allNonNic) return false

        // Fallback: vendor-specific class (0xFF) with both Bulk-IN and Bulk-OUT endpoints
        return hasBulkInAndOutEndpoints(device)
    }

    fun classify(device: UsbDevice): UsbChipsetFamily {
        val pair = device.vendorId to device.productId
        return when {
            pair in REALTEK_VID_PIDS -> UsbChipsetFamily.REALTEK_RTL815X
            pair in ASIX_179_VID_PIDS -> UsbChipsetFamily.ASIX_AX88179
            pair in ASIX_772_VID_PIDS -> UsbChipsetFamily.ASIX_AX88772
            findCdcEcmConfiguration(device) != null -> UsbChipsetFamily.CDC_ECM
            device.vendorId == VID_REALTEK -> UsbChipsetFamily.REALTEK_RTL815X
            device.vendorId == VID_ASIX -> UsbChipsetFamily.ASIX_AX88179
            else -> UsbChipsetFamily.GENERIC_USB_NIC
        }
    }

    fun findCdcEcmConfiguration(device: UsbDevice): UsbConfiguration? {
        for (c in 0 until device.configurationCount) {
            val config = device.getConfiguration(c)
            var hasCommEcm = false
            var hasBulkData = false
            for (i in 0 until config.interfaceCount) {
                val iface = config.getInterface(i)
                if (isCdcEcmInterface(iface)) {
                    hasCommEcm = true
                }
                if (iface.interfaceClass == UsbConstants.USB_CLASS_CDC_DATA &&
                    findBulkEndpoint(iface, UsbConstants.USB_DIR_IN) != null
                ) {
                    hasBulkData = true
                }
            }
            if (hasCommEcm && hasBulkData) {
                return config
            }
        }
        return null
    }

    fun isCdcEcmInterface(iface: UsbInterface): Boolean {
        return iface.interfaceClass == UsbConstants.USB_CLASS_COMM && iface.interfaceSubclass == 0x06
    }

    fun isCdcNcmInterface(iface: UsbInterface): Boolean {
        return iface.interfaceClass == UsbConstants.USB_CLASS_COMM && iface.interfaceSubclass == 0x0D
    }

    fun findBulkEndpoint(iface: UsbInterface, direction: Int): UsbEndpoint? {
        for (e in 0 until iface.endpointCount) {
            val ep = iface.getEndpoint(e)
            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK && ep.direction == direction) {
                return ep
            }
        }
        return null
    }

    private fun hasBulkInEndpoint(device: UsbDevice): Boolean {
        for (i in 0 until device.interfaceCount) {
            if (findBulkEndpoint(device.getInterface(i), UsbConstants.USB_DIR_IN) != null) {
                return true
            }
        }
        return false
    }

    private fun hasBulkInAndOutEndpoints(device: UsbDevice): Boolean {
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.interfaceClass == UsbConstants.USB_CLASS_VENDOR_SPEC &&
                findBulkEndpoint(iface, UsbConstants.USB_DIR_IN) != null &&
                findBulkEndpoint(iface, UsbConstants.USB_DIR_OUT) != null
            ) {
                return true
            }
        }
        return false
    }
}
