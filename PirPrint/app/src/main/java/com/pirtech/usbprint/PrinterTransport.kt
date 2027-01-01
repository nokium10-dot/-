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

    var deviceId: String = ""
        private set

    fun startJob(settings: PrintSettings) {
        checkOpen()
        val p = settings.safe()
        sendText("\u001B%-12345X")
        sendText("@PJL JOB NAME=\"PIRPRINT\"\\r\\n")
        sendText("@PJL ENTER LANGUAGE=PCL\\r\\n")
        sendText("\u001BE")
        // PCL page environment settings for this whole print job.
        sendText("\u001B&l" + p.duplex.pclValue + "S")
        sendText("\u001B&l" + p.source.pclValue + "H")
        sendText("\u001B&l" + p.mediaType.pclValue + "M")
        if (p.tonerSave || p.quality.tonerSave) {
            sendText("\u001B*o1Q")
        } else {
            sendText("\u001B*o0Q")
        }
    }

    fun printBitmap(bitmap: Bitmap, settings: PrintSettings, landscape: Boolean) {
        checkOpen()
        Pcl5RasterDriver.streamPage(bitmap, settings.safe(), landscape, ::writeAll)
    }

    fun printTestPage(settings: PrintSettings) {
        val safe = settings.safe().copy(
            paper = PaperSize.A4,
            orientation = PageOrientation.PORTRAIT,
            scaling = PageScaling.FIT,
            quality = PrintQuality.NORMAL,
            pagesPerSheet = 1,
            tonerSave = false
        )
        val dpi = safe.dpi
        val width = (210f / 25.4f * dpi).toInt()
        val height = (297f / 25.4f * dpi).toInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = android.graphics.Canvas(bitmap)
            canvas.drawColor(android.graphics.Color.WHITE)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.BLACK
                textSize = 32f
                typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            }
            canvas.drawText("PIR PRINT - TEST PAGE", 32f, 64f, paint)
            paint.textSize = 20f
            paint.typeface = android.graphics.Typeface.DEFAULT
            canvas.drawText("USB OTG / PCL 5e", 32f, 104f, paint)
            canvas.drawText("Resolution: " + dpi + " DPI", 32f, 142f, paint)
            canvas.drawText("If this text is readable, data was received.", 32f, 180f, paint)
            paint.style = android.graphics.Paint.Style.STROKE
            paint.strokeWidth = 3f
            canvas.drawRect(32f, 210f, width - 32f, height - 32f, paint)
            paint.style = android.graphics.Paint.Style.FILL
            for (i in 0..7) {
                val y = 250f + i * 36f
                paint.strokeWidth = 2f
                canvas.drawLine(48f, y, width - 48f, y, paint)
            }
            startJob(safe)
            printBitmap(bitmap, safe, false)
            endJob()
        } finally {
            bitmap.recycle()
        }
    }

    fun readPrinterDeviceId(): String {
        checkOpen()
        val buffer = ByteArray(2048)
        val result = connection.controlTransfer(
            0xA1,
            0x00,
            0,
            printerInterface.id,
            buffer,
            buffer.size,
            2000
        )
        if (result < 2) return ""
        val length = ((buffer[0].toInt() and 0xFF) shl 8) or (buffer[1].toInt() and 0xFF)
        val actual = minOf(result, length + 2, buffer.size)
        return runCatching {
            String(buffer, 2, (actual - 2).coerceAtLeast(0), StandardCharsets.US_ASCII)
                .trim('\u0000', '\r', '\n', ' ')
        }.getOrDefault("")
    }

    fun readPortStatus(): Int? {
        checkOpen()
        val buffer = ByteArray(1)
        val result = connection.controlTransfer(
            0xA1,
            0x01,
            0,
            printerInterface.id,
            buffer,
            1,
            1500
        )
        return if (result == 1) buffer[0].toInt() and 0xFF else null
    }

    fun endJob() {
        if (closed) return
        sendText("\u001B%-12345X")
        sendText("@PJL EOJ NAME=\"PIRPRINT\"\\r\\n")
        sendText("\u001B%-12345X")
    }

    private fun sendText(value: String) {
        writeAll(value.toByteArray(StandardCharsets.US_ASCII))
    }

    private fun writeAll(data: ByteArray) {
        checkOpen()
        var offset = 0
        while (offset < data.size) {
            val length = minOf(16 * 1024, data.size - offset)
            val sent = connection.bulkTransfer(output, data, offset, length, 60_000)
            if (sent <= 0) {
                throw IOException(
                    "Принтер не принял данные по USB (код " + sent + "). " +
                        "Проверьте OTG-переходник, кабель и состояние принтера."
                )
            }
            offset += sent
        }
    }

    private fun checkOpen() {
        if (closed) throw IOException("USB-соединение уже закрыто.")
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

            val selected = candidates.firstOrNull { (intf, _) ->
                intf.interfaceClass == 7 && intf.interfaceSubclass == 1
            } ?: candidates.firstOrNull { (intf, _) ->
                intf.interfaceClass == 7
            } ?: if (device.vendorId == 0x03F0) candidates.firstOrNull() else null

            if (selected == null) {
                connection.close()
                throw IOException(
                    "Не найден совместимый USB-интерфейс принтера. " +
                        "Устройство обнаружено, но канал печати не распознан."
                )
            }

            val (printerInterface, output) = selected
            if (!connection.claimInterface(printerInterface, true)) {
                connection.close()
                throw IOException("Не удалось открыть интерфейс печати USB.")
            }

            val session = PrinterSession(connection, printerInterface, output)
            session.deviceId = session.readPrinterDeviceId()
            return session
        }
    }
}

/**
 * HP PCL5e monochrome raster driver.
 *
 * Data is transferred one raster row at a time to keep memory use predictable.
 * TIFF PackBits compression is supported by PCL raster graphics mode 2.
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

        val buffer = ByteArrayOutputStream(48 * 1024)
        fun flushBuffer() {
            if (buffer.size() > 0) {
                send(buffer.toByteArray())
                buffer.reset()
            }
        }
        fun append(bytes: ByteArray) {
            if (buffer.size() + bytes.size > 48 * 1024) flushBuffer()
            buffer.write(bytes)
        }
        fun command(value: String) {
            append(value.toByteArray(StandardCharsets.US_ASCII))
        }

        // PCL5 raster sequence: resolution, presentation, width, height,
        // start-at-left-margin, compression, row transfers, end graphics.
        command("\u001BE")
        command("\u001B&l" + settings.paper.pclCode + "A")
        command(if (landscape) "\u001B&l1O" else "\u001B&l0O")
        command("\u001B&l0E")
        command("\u001B*t" + settings.dpi + "R")
        command("\u001B*r0F")
        command("\u001B*r" + width + "S")
        command("\u001B*r" + height + "T")
        command("\u001B*p0x0Y")
        command("\u001B*r0A")
        command("\u001B*b2M")

        val pixels = IntArray(width)
        val rowBytes = (width + 7) / 8
        val rawRow = ByteArray(rowBytes)
        val thresholdBase = when (settings.dither) {
            DitherMode.TEXT -> 144
            DitherMode.PHOTO -> 128
            DitherMode.MIXED -> 136
        }
        val bayer = arrayOf(
            intArrayOf(0, 8, 2, 10),
            intArrayOf(12, 4, 14, 6),
            intArrayOf(3, 11, 1, 9),
            intArrayOf(15, 7, 13, 5)
        )

        for (y in 0 until height) {
            bitmap.getPixels(pixels, 0, width, 0, y, width, 1)
            rawRow.fill(0)

            for (x in 0 until width) {
                val color = pixels[x]
                val red = (color ushr 16) and 0xFF
                val green = (color ushr 8) and 0xFF
                val blue = color and 0xFF
                var luminance = (red * 299 + green * 587 + blue * 114) / 1000

                luminance = ((luminance - 128) * settings.contrast / 100 +
                    128 + settings.brightness * 2).coerceIn(0, 255)

                val ditherOffset = if (settings.dither == DitherMode.PHOTO) {
                    (bayer[y and 3][x and 3] - 7) * 7
                } else {
                    0
                }
                val economyOffset = if (settings.tonerSave || settings.quality.tonerSave) 18 else 0
                val threshold = (thresholdBase + ditherOffset + economyOffset).coerceIn(60, 210)

                if (luminance < threshold) {
                    val byteIndex = x ushr 3
                    rawRow[byteIndex] = (
                        rawRow[byteIndex].toInt() or (1 shl (7 - (x and 7)))
                    ).toByte()
                }
            }

            val encoded = encodePackBits(rawRow)
            command("\u001B*b" + encoded.size + "W")
            append(encoded)
        }

        command("\u001B*rB")
        command("\u000C")
        flushBuffer()
    }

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
