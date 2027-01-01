package com.pirtech.usbprint

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.nio.charset.StandardCharsets

class PrinterSession private constructor(
    private val connection: UsbDeviceConnection,
    private val printerInterface: UsbInterface,
    private val output: UsbEndpoint
) : Closeable {

    fun printBitmap(bitmap: Bitmap, landscape: Boolean) {
        val payload = Pcl5RasterDriver.makePage(bitmap, landscape)
        writeAll(payload)
    }

    private fun writeAll(data: ByteArray) {
        var offset = 0
        while (offset < data.size) {
            val length = minOf(16 * 1024, data.size - offset)
            val sent = connection.bulkTransfer(output, data, offset, length, 30_000)
            if (sent <= 0) {
                throw IOException("USB-передача прервана (код $sent). Проверьте OTG-кабель и питание принтера.")
            }
            offset += sent
        }
    }

    override fun close() {
        try {
            connection.releaseInterface(printerInterface)
        } catch (_: Exception) {
        }
        connection.close()
    }

    companion object {
        fun open(manager: UsbManager, device: UsbDevice): PrinterSession {
            val connection = manager.openDevice(device)
                ?: throw IOException("Android не смог открыть USB-принтер. Проверьте разрешение и OTG-переходник.")

            val interfaces = (0 until device.interfaceCount).map { device.getInterface(it) }
            val candidates = interfaces.filter { intf ->
                (0 until intf.endpointCount).any { index ->
                    val endpoint = intf.getEndpoint(index)
                    endpoint.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                        endpoint.direction == UsbConstants.USB_DIR_OUT
                }
            }

            val printerInterface = candidates.firstOrNull { it.interfaceClass == 7 }
                ?: candidates.firstOrNull()

            if (printerInterface == null) {
                connection.close()
                throw IOException("У USB-устройства не найден канал передачи печатных данных.")
            }

            val output = (0 until printerInterface.endpointCount)
                .map { printerInterface.getEndpoint(it) }
                .firstOrNull {
                    it.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                        it.direction == UsbConstants.USB_DIR_OUT
                }

            if (output == null) {
                connection.close()
                throw IOException("Принтер не предоставил Bulk OUT endpoint.")
            }

            if (!connection.claimInterface(printerInterface, true)) {
                connection.close()
                throw IOException("Не удалось занять USB-интерфейс принтера.")
            }

            return PrinterSession(connection, printerInterface, output)
        }
    }
}

/**
 * Built-in host-side PCL 5e raster driver.
 * It rasterizes each A4 page to 1-bit monochrome and sends PCL commands directly
 * over the printer's USB bulk-out endpoint. No system-wide Android driver is installed.
 */
private object Pcl5RasterDriver {
    private val bayer4 = arrayOf(
        intArrayOf(0, 8, 2, 10),
        intArrayOf(12, 4, 14, 6),
        intArrayOf(3, 11, 1, 9),
        intArrayOf(15, 7, 13, 5)
    )

    fun makePage(bitmap: Bitmap, landscape: Boolean): ByteArray {
        val width = bitmap.width
        val height = bitmap.height
        val rowBytes = (width + 7) / 8
        val stream = ByteArrayOutputStream((rowBytes + 12) * height + 128)

        fun command(value: String) {
            stream.write(value.toByteArray(StandardCharsets.US_ASCII))
        }

        // Reset printer state, select A4, orientation and 300 dpi raster graphics.
        command("\u001BE")
        command("\u001B&l26A")
        command(if (landscape) "\u001B&l1O" else "\u001B&l0O")
        command("\u001B*t300R")
        command("\u001B*r${width}S")
        command("\u001B*r${height}T")
        command("\u001B*b0M")
        command("\u001B*r1A")

        val pixels = IntArray(width)
        for (y in 0 until height) {
            bitmap.getPixels(pixels, 0, width, 0, y, width, 1)
            val row = ByteArray(rowBytes)
            for (x in 0 until width) {
                val color = pixels[x]
                val red = (color shr 16) and 0xFF
                val green = (color shr 8) and 0xFF
                val blue = color and 0xFF
                val luminance = (red * 299 + green * 587 + blue * 114) / 1000
                val threshold = 128 + (bayer4[y and 3][x and 3] - 7) * 13
                if (luminance < threshold) {
                    val index = x ushr 3
                    row[index] = (row[index].toInt() or (1 shl (7 - (x and 7)))).toByte()
                }
            }
            command("\u001B*b${rowBytes}W")
            stream.write(row)
        }

        command("\u001B*rB")
        command("\u000C")
        return stream.toByteArray()
    }
}
