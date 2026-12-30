package com.netprobe.usb.usb

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection

/**
 * Userspace USB Ethernet RX driver contract for non-rooted Android L2 capture.
 */
interface UsbNicDriver {
    val driverName: String

    /**
     * Claims the required USB interfaces, configures promiscuous/all-multicast RX,
     * and prepares the bulk-IN endpoint. Returns true on success.
     */
    fun open(device: UsbDevice, connection: UsbDeviceConnection): Boolean

    /**
     * Performs a single bulk-IN USB read using [buffer] and returns zero or more
     * unwrapped raw Ethernet frames (starting at Destination MAC).
     */
    fun readFrames(buffer: ByteArray, timeoutMs: Int): List<ByteArray>

    /**
     * Releases all claimed USB interfaces cleanly.
     */
    fun close()
}

internal object LittleEndian {
    fun readU16(data: ByteArray, offset: Int): Int {
        return (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8)
    }

    fun readU32(data: ByteArray, offset: Int): Long {
        return (data[offset].toLong() and 0xFF) or
            ((data[offset + 1].toLong() and 0xFF) shl 8) or
            ((data[offset + 2].toLong() and 0xFF) shl 16) or
            ((data[offset + 3].toLong() and 0xFF) shl 24)
    }

    fun writeU16(value: Int): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte()
    )

    fun writeU32(value: Long): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 24) and 0xFF).toByte()
    )
}
