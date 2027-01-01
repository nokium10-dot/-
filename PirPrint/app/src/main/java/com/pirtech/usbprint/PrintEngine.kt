package com.pirtech.usbprint

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.extractor.WordExtractor
import org.xmlpull.v1.XmlPullParser
import android.util.Xml
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.zip.ZipInputStream
import kotlin.math.min

object PrintEngine {
    private const val A4_PORTRAIT_WIDTH = 2480
    private const val A4_PORTRAIT_HEIGHT = 3508
    private const val PAGE_MARGIN = 120

    fun print(
        context: Context,
        uri: Uri,
        session: PrinterSession,
        copies: Int,
        onProgress: (printed: Int, message: String) -> Unit
    ): Int {
        val name = displayName(context.contentResolver, uri).lowercase()
        val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
        var printed = 0

        when {
            name.endsWith(".pdf") || mime == "application/pdf" -> {
                printed = printPdf(context, uri, session, copies, onProgress)
            }
            name.endsWith(".docx") ||
                mime == "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> {
                val text = readDocx(context, uri)
                printed = printText(text, session, copies, onProgress)
            }
            name.endsWith(".doc") || mime == "application/msword" -> {
                val text = readDoc(context, uri)
                printed = printText(text, session, copies, onProgress)
            }
            name.endsWith(".jpg") || name.endsWith(".jpeg") ||
                name.endsWith(".png") || name.endsWith(".webp") ||
                name.endsWith(".bmp") || mime.startsWith("image/") -> {
                printed = printImage(context, uri, session, copies, onProgress)
            }
            else -> throw IOException("Этот формат пока не поддерживается. Выберите PDF, DOC, DOCX или изображение.")
        }

        return printed
    }

    private fun printPdf(
        context: Context,
        uri: Uri,
        session: PrinterSession,
        copies: Int,
        onProgress: (Int, String) -> Unit
    ): Int {
        val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IOException("Не удалось открыть PDF-файл.")
        var printed = 0
        PdfRenderer(descriptor).use { renderer ->
            if (renderer.pageCount == 0) throw IOException("В PDF нет страниц.")
            repeat(copies.coerceIn(1, 10)) { copyIndex ->
                for (pageIndex in 0 until renderer.pageCount) {
                    val page = renderer.openPage(pageIndex)
                    try {
                        val landscape = page.width > page.height
                        val pageWidth = if (landscape) A4_PORTRAIT_HEIGHT else A4_PORTRAIT_WIDTH
                        val pageHeight = if (landscape) A4_PORTRAIT_WIDTH else A4_PORTRAIT_HEIGHT
                        val bitmap = whitePage(pageWidth, pageHeight)
                        val availableWidth = pageWidth - PAGE_MARGIN * 2
                        val availableHeight = pageHeight - PAGE_MARGIN * 2
                        val scale = min(
                            availableWidth.toFloat() / page.width.toFloat(),
                            availableHeight.toFloat() / page.height.toFloat()
                        )
                        val drawWidth = (page.width * scale).toInt().coerceAtLeast(1)
                        val drawHeight = (page.height * scale).toInt().coerceAtLeast(1)
                        val left = (pageWidth - drawWidth) / 2
                        val top = (pageHeight - drawHeight) / 2
                        page.render(
                            bitmap,
                            Rect(left, top, left + drawWidth, top + drawHeight),
                            null,
                            PdfRenderer.Page.RENDER_MODE_FOR_PRINT
                        )
                        session.printBitmap(bitmap, landscape)
                        bitmap.recycle()
                        printed++
                        onProgress(printed, "PDF: лист ${pageIndex + 1}/${renderer.pageCount}, копия ${copyIndex + 1}")
                    } finally {
                        page.close()
                    }
                }
            }
        }
        descriptor.close()
        return printed
    }

    private fun printImage(
        context: Context,
        uri: Uri,
        session: PrinterSession,
        copies: Int,
        onProgress: (Int, String) -> Unit
    ): Int {
        var source = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            ?: throw IOException("Не удалось прочитать изображение.")
        if (source.width <= 0 || source.height <= 0) throw IOException("Изображение повреждено или имеет неподдерживаемый формат.")

        val rotation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
        }.getOrDefault(0)
        if (rotation != 0) {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            val rotated = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
            if (rotated !== source) source.recycle()
            source = rotated
        }

        val landscape = source.width > source.height
        val pageWidth = if (landscape) A4_PORTRAIT_HEIGHT else A4_PORTRAIT_WIDTH
        val pageHeight = if (landscape) A4_PORTRAIT_WIDTH else A4_PORTRAIT_HEIGHT
        val page = whitePage(pageWidth, pageHeight)
        val canvas = Canvas(page)
        val availableWidth = pageWidth - PAGE_MARGIN * 2
        val availableHeight = pageHeight - PAGE_MARGIN * 2
        val scale = min(
            availableWidth.toFloat() / source.width.toFloat(),
            availableHeight.toFloat() / source.height.toFloat()
        )
        val targetWidth = source.width * scale
        val targetHeight = source.height * scale
        val left = (pageWidth - targetWidth) / 2f
        val top = (pageHeight - targetHeight) / 2f
        canvas.drawBitmap(
            source,
            null,
            RectF(left, top, left + targetWidth, top + targetHeight),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        )
        source.recycle()

        var printed = 0
        repeat(copies.coerceIn(1, 10)) { copyIndex ->
            session.printBitmap(page, landscape)
            printed++
            onProgress(printed, "Изображение: копия ${copyIndex + 1}")
        }
        page.recycle()
        return printed
    }

    private fun readDocx(context: Context, uri: Uri): String {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Не удалось открыть DOCX.")
        val documentXml = ZipInputStream(input).use { zip ->
            var found: ByteArray? = null
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == "word/document.xml") {
                    found = zip.readBytes()
                    break
                }
            }
            found
        } ?: throw IOException("В DOCX не найден основной текст документа.")

        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(ByteArrayInputStream(documentXml), "UTF-8")
        val text = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name.substringAfter(':')) {
                    "tab" -> text.append('\t')
                    "br", "cr" -> text.append('\n')
                }
                XmlPullParser.TEXT -> text.append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name.substringAfter(':')) {
                    "p" -> text.append('\n')
                    "tc" -> text.append("    |    ")
                    "tr" -> text.append('\n')
                }
            }
            event = parser.next()
        }
        return text.toString().ifBlank { "Документ не содержит доступного текстового содержимого." }
    }

    private fun readDoc(context: Context, uri: Uri): String {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Не удалось открыть DOC.")
        input.use { stream ->
            val document = HWPFDocument(stream)
            try {
                val extractor = WordExtractor(document)
                return try {
                    extractor.text.ifBlank { "Документ не содержит доступного текстового содержимого." }
                } finally {
                    extractor.close()
                }
            } finally {
                document.close()
            }
        }
    }

    private fun printText(
        text: String,
        session: PrinterSession,
        copies: Int,
        onProgress: (Int, String) -> Unit
    ): Int {
        val pageWidth = A4_PORTRAIT_WIDTH
        val pageHeight = A4_PORTRAIT_HEIGHT
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 42f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val contentWidth = pageWidth - PAGE_MARGIN * 2
        val lineHeight = 54f
        var printed = 0

        repeat(copies.coerceIn(1, 10)) { copyIndex ->
            var bitmap = whitePage(pageWidth, pageHeight)
            var canvas = Canvas(bitmap)
            var y = PAGE_MARGIN.toFloat()
            var hasContent = false

            fun sendPage() {
                if (!hasContent) return
                session.printBitmap(bitmap, false)
                printed++
                onProgress(printed, "Документ: страница ${printed}, копия ${copyIndex + 1}")
                bitmap.recycle()
                bitmap = whitePage(pageWidth, pageHeight)
                canvas = Canvas(bitmap)
                y = PAGE_MARGIN.toFloat()
                hasContent = false
            }

            val paragraphs = text.replace("\r", "").replace("\t", "    ").split('\n')
            for (paragraph in paragraphs) {
                val safeText = paragraph.ifEmpty { " " }
                val layout = StaticLayout.Builder
                    .obtain(safeText, 0, safeText.length, textPaint, contentWidth)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setIncludePad(false)
                    .setLineSpacing(0f, 1.12f)
                    .build()

                for (line in 0 until layout.lineCount) {
                    val start = layout.getLineStart(line)
                    val end = layout.getLineEnd(line)
                    val lineText = safeText.substring(start, end).trimEnd('\n', '\r')
                    if (y + lineHeight > pageHeight - PAGE_MARGIN) {
                        sendPage()
                    }
                    val baseline = y + textPaint.textSize
                    if (lineText.isNotEmpty()) {
                        canvas.drawText(lineText, PAGE_MARGIN.toFloat(), baseline, textPaint)
                    }
                    y += lineHeight
                    hasContent = true
                }
                y += 10f
            }
            sendPage()
            if (bitmap.isRecycled.not()) bitmap.recycle()
        }

        if (printed == 0) throw IOException("В документе нет текста для печати.")
        return printed
    }

    private fun whitePage(width: Int, height: Int): Bitmap {
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawColor(Color.WHITE)
        }
    }

    private fun displayName(resolver: ContentResolver, uri: Uri): String {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) return cursor.getString(index).orEmpty()
            }
        }
        return uri.lastPathSegment.orEmpty()
    }
}
