package com.pirtech.usbprint

import android.graphics.Bitmap
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.nio.charset.StandardCharsets

class PrinterSession private constructor(
    private val connection: UsbDeviceConnection,
    private val printerInterface: UsbInterface,
    private val output: UsbEndpoint
) : Closeable {

    @Volatile
    private var closed = false

    fun printBitmap(bitmap: Bitmap, settings: PrintSettings, landscape: Boolean) {
        check(!closed) { "USB-соединение уже закрыто." }
        Pcl5RasterDriver.streamPage(bitmap, settings.safe(), landscape, ::writeAll)
    }

    private fun writeAll(data: ByteArray) {
        if (closed) throw IOException("USB-соединение уже закрыто.")
        var offset = 0
        while (offset < data.size) {
            val length = minOf(16 * 1024, data.size - offset)
            val sent = connection.bulkTransfer(output, data, offset, length, 60_000)
            if (sent <= 0) {
                throw IOException(
                    "Принтер не принял данные по USB (код $sent). " +
                        "Проверьте OTG-переходник, кабель и состояние принтера."
                )
            }
            offset += sent
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            connection.releaseInterface(printerInterface)
        } catch (_: Exception) {
        }
        try {
            connection.close()
        } catch (_: Exception) {
        }
    }

    companion object {
        fun open(manager: UsbManager, device: UsbDevice): PrinterSession {
            val connection = manager.openDevice(device)
                ?: throw IOException("Android не открыл USB-принтер. Проверьте системное разрешение.")

            val candidates = (0 until device.interfaceCount)
                .map { device.getInterface(it) }
                .mapNotNull { intf ->
                    val out = (0 until intf.endpointCount)
                        .map { intf.getEndpoint(it) }
                        .firstOrNull {
                            it.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                                it.direction == UsbConstants.USB_DIR_OUT
                        }
                    if (out != null) intf to out else null
                }

            // Prefer the USB Printer Class interface. HP vendor-specific interfaces
            // are considered only as a fallback for HP VID 03F0.
            val selected = candidates.firstOrNull { (intf, _) ->
                intf.interfaceClass == 7 && intf.interfaceSubclass == 1
            } ?: candidates.firstOrNull { (intf, _) -> intf.interfaceClass == 7 }
                ?: if (device.vendorId == 0x03F0) candidates.firstOrNull() else null

            if (selected == null) {
                connection.close()
                throw IOException(
                    "Не найден совместимый USB-интерфейс принтера. " +
                        "Устройство найдено, но его протокол печати не распознан."
                )
            }

            val (printerInterface, output) = selected
            if (!connection.claimInterface(printerInterface, true)) {
                connection.close()
                throw IOException("Не удалось открыть интерфейс печати USB.")
            }

            // USB Printer Class SOFT_RESET (best effort). Some HP models do not
            // implement this request; raw PCL printing can still proceed.
            runCatching {
                connection.controlTransfer(
                    0x21,
                    2,
                    0,
                    printerInterface.id,
                    null,
                    0,
                    1500
                )
            }

            return PrinterSession(connection, printerInterface, output)
        }
    }
}

/**
 * PCL 5e monochrome raster driver.
 *
 * Uses the documented PCL order: presentation, resolution, raster dimensions,
 * start graphics, compression, row transfers, end graphics. Rows use TIFF
 * PackBits (PCL compression method 2) to reduce USB transfer size.
 */
private object Pcl5RasterDriver {
    fun streamPage(
        bitmap: Bitmap,
        settings: PrintSettings,
        landscape: Boolean,
        send: (ByteArray) -> Unit
    ) {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0 || width > 32767 || height > 32767) {
            throw IOException("Размер страницы не поддерживается PCL 5.")
        }

        fun command(value: String) {
            send(value.toByteArray(StandardCharsets.US_ASCII))
        }

        val paper = settings.paper
        // Explicit PJL envelope prevents printers left in a previous language
        // or job state from interpreting the raster bytes as plain text.
        command("\u001B%-12345X")
        command("@PJL JOB NAME=\"PIRPRINT\"\r\n")
        command("@PJL ENTER LANGUAGE=PCL\r\n")
        command("\u001BE")
        command("\u001B&l${paper.pclCode}A")
        command(if (landscape) "\u001B&l1O" else "\u001B&l0O")
        command("\u001B&l0E")
        command("\u001B*r0F")
        command("\u001B*t${settings.dpi}R")
        command("\u001B*r${height}T")
        command("\u001B*r${width}S")
        command("\u001B*p0x0Y")
        command("\u001B*r0A")
        command("\u001B*b2M")

        val pixels = IntArray(width)
        val rowBytes = (width + 7) / 8
        val rawRow = ByteArray(rowBytes)
        for (y in 0 until height) {
            bitmap.getPixels(pixels, 0, width, 0, y, width, 1)
            rawRow.fill(0)

            for (x in 0 until width) {
                val color = pixels[x]
                val red = (color ushr 16) and 0xFF
                val green = (color ushr 8) and 0xFF
                val blue = color and 0xFF
                var luminance = (red * 299 + green * 587 + blue * 114) / 1000

                luminance = ((luminance - 128) * settings.contrast / 100 + 128 + settings.brightness * 2)
                    .coerceIn(0, 255)
                val economyOffset = if (settings.tonerSave) 18 else 0
                val threshold = 128 + economyOffset

                if (luminance < threshold) {
                    val byteIndex = x ushr 3
                    rawRow[byteIndex] = (rawRow[byteIndex].toInt() or (1 shl (7 - (x and 7)))).toByte()
                }
            }

            val encoded = encodePackBits(rawRow)
            command("\u001B*b${encoded.size}W")
            send(encoded)
        }

        command("\u001B*rB")
        command("\u000C")
        command("\u001B%-12345X")
    }

    /**
     * TIFF PackBits row encoding:
     * 0..127 => next control+1 bytes are literal;
     * -1..-127 => repeat next byte 1-control times.
     */
    private fun encodePackBits(source: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(source.size + 16)
        var index = 0

        while (index < source.size) {
            var run = 1
            while (
                index + run < source.size &&
                source[index + run] == source[index] &&
                run < 128
            ) {
                run++
            }

            if (run >= 3) {
                out.write(1 - run)
                out.write(source[index].toInt() and 0xFF)
                index += run
                continue
            }

            val literalStart = index
            index += run
            while (index < source.size && index - literalStart < 128) {
                var nextRun = 1
                while (
                    index + nextRun < source.size &&
                    source[index + nextRun] == source[index] &&
                    nextRun < 128
                ) {
                    nextRun++
                }
                if (nextRun >= 3) break
                if (index - literalStart + nextRun > 128) break
                index += nextRun
            }

            val literalLength = index - literalStart
            out.write(literalLength - 1)
            out.write(source, literalStart, literalLength)
        }

        return out.toByteArray()
    }
}
