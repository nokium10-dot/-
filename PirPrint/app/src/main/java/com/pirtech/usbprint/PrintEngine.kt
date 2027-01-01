package com.pirtech.usbprint

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.Html
import android.util.Xml
import androidx.exifinterface.media.ExifInterface
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.extractor.WordExtractor
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.WorkbookFactory
import org.apache.poi.xslf.usermodel.XMLSlideShow
import org.apache.poi.xslf.usermodel.XSLFTextShape
import org.apache.poi.hslf.usermodel.HSLFSlideShow
import org.apache.poi.hslf.usermodel.HSLFTextShape
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.zip.ZipInputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object PrintEngine {
    private const val PREVIEW_DPI = 120
    private const val WORD_FONT_POINTS = 11.5f
    private const val MAX_BITMAP_PIXELS = 40_000_000L

    private enum class DocumentType { PDF, IMAGE, DOC, DOCX, TEXT, SPREADSHEET, PRESENTATION }

    private data class RenderedPage(
        val bitmap: Bitmap,
        val landscape: Boolean
    )

    fun getPageCount(context: Context, uri: Uri, settings: PrintSettings): Int {
        val safe = settings.safe()
        val name = displayName(context, uri)
        val type = detectType(context, uri, name)
        return countPages(context, uri, type, safe)
    }

    fun createPreview(
        context: Context,
        uri: Uri,
        settings: PrintSettings,
        pageIndex: Int
    ): DocumentPreview {
        val safe = settings.safe()
        val name = displayName(context, uri)
        val type = detectType(context, uri, name)
        val count = countPages(context, uri, type, safe)
        require(pageIndex in 0 until count) {
            "Страница " + (pageIndex + 1) + " вне документа (1–" + count + ")."
        }

        val rendered = renderPage(context, uri, type, safe, pageIndex, PREVIEW_DPI)
        return DocumentPreview(
            bitmap = rendered.bitmap,
            pageCount = count,
            pageIndex = pageIndex,
            pageWidth = rendered.bitmap.width,
            pageHeight = rendered.bitmap.height,
            title = name
        )
    }

    fun print(
        context: Context,
        uri: Uri,
        session: PrinterSession,
        settings: PrintSettings,
        onProgress: (printed: Int, message: String) -> Unit
    ): Int {
        val safe = settings.safe()
        val name = displayName(context, uri)
        val type = detectType(context, uri, name)
        val totalPages = countPages(context, uri, type, safe)
        val selected = PageRangeParser.parse(safe.pageRange, totalPages).let {
            if (safe.reverseOrder) it.reversed() else it
        }
        val grouped = selected.chunked(safe.pagesPerSheet)
        var printedSheets = 0

        var jobStarted = false
        try {
            session.startJob(safe)
            jobStarted = true
            if (safe.collate) {
                for (copyIndex in 0 until safe.copies) {
                    for (group in grouped) {
                        val page = renderSheet(context, uri, type, safe, group)
                        try {
                            val landscape = resolveSheetLandscape(safe, type, uri, context)
                            session.printBitmap(page, safe, landscape)
                        } finally {
                            page.recycle()
                        }
                        printedSheets++
                        onProgress(
                            printedSheets,
                            "Листы " + formatPageGroup(group) + " из " + totalPages +
                                " · копия " + (copyIndex + 1) + "/" + safe.copies
                        )
                    }
                }
            } else {
                for (group in grouped) {
                    repeat(safe.copies) { copyIndex ->
                        val page = renderSheet(context, uri, type, safe, group)
                        try {
                            val landscape = resolveSheetLandscape(safe, type, uri, context)
                            session.printBitmap(page, safe, landscape)
                        } finally {
                            page.recycle()
                        }
                        printedSheets++
                        onProgress(
                            printedSheets,
                            "Листы " + formatPageGroup(group) + " из " + totalPages +
                                " · копия " + (copyIndex + 1) + "/" + safe.copies
                        )
                    }
                }
            }
        } finally {
            if (jobStarted) runCatching { session.endJob() }
        }
        return printedSheets
    }

    private fun formatPageGroup(group: List<Int>): String {
        return group.joinToString(",") { (it + 1).toString() }
    }

    private fun resolveSheetLandscape(
        settings: PrintSettings,
        type: DocumentType,
        uri: Uri,
        context: Context
    ): Boolean {
        if (settings.orientation == PageOrientation.LANDSCAPE) return true
        if (settings.orientation == PageOrientation.PORTRAIT) return false
        if (settings.pagesPerSheet == 2) return true
        if (type == DocumentType.PDF) {
            val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
            if (descriptor != null) {
                try {
                    PdfRenderer(descriptor).use { renderer ->
                        if (renderer.pageCount > 0) {
                            val p = renderer.openPage(0)
                            try {
                                return p.width > p.height
                            } finally {
                                p.close()
                            }
                        }
                    }
                } finally {
                    descriptor.close()
                }
            }
        }
        if (type == DocumentType.IMAGE) {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeStream(input, null, opts)
                return opts.outWidth > opts.outHeight
            }
        }
        return false
    }

    private fun renderSheet(
        context: Context,
        uri: Uri,
        type: DocumentType,
        settings: PrintSettings,
        pageIndices: List<Int>
    ): Bitmap {
        if (settings.pagesPerSheet == 1 || pageIndices.size == 1) {
            return renderPage(context, uri, type, settings, pageIndices.first(), settings.dpi).bitmap
        }

        val landscape = resolveSheetLandscape(settings, type, uri, context)
        val (sheetWidth, sheetHeight) = settings.paper.pixelSize(settings.dpi, landscape)
        val sheet = newWhitePage(sheetWidth, sheetHeight)
        val canvas = Canvas(sheet)
        val columns = when (settings.pagesPerSheet) {
            2 -> 2
            4 -> 2
            9 -> 3
            16 -> 4
            else -> 1
        }
        val rows = ceil(pageIndices.size.toDouble() / columns.toDouble()).toInt()
        val cellWidth = sheetWidth.toFloat() / columns
        val cellHeight = sheetHeight.toFloat() / rows
        val sourceDpi = min(settings.dpi, 300)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

        pageIndices.forEachIndexed { index, pageIndex ->
            val rendered = renderPage(context, uri, type, settings.copy(pagesPerSheet = 1), pageIndex, sourceDpi)
            try {
                val column = index % columns
                val row = index / columns
                val left = column * cellWidth
                val top = row * cellHeight
                val target = RectF(left, top, left + cellWidth, top + cellHeight)
                canvas.drawBitmap(rendered.bitmap, null, target, paint)
            } finally {
                rendered.bitmap.recycle()
            }
        }
        return sheet
    }

    private fun countPages(
        context: Context,
        uri: Uri,
        type: DocumentType,
        settings: PrintSettings
    ): Int {
        return when (type) {
            DocumentType.PDF -> {
                val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IOException("Не удалось открыть PDF-файл.")
                try {
                    PdfRenderer(descriptor).use { renderer ->
                        if (renderer.pageCount <= 0) throw IOException("В PDF нет страниц.")
                        renderer.pageCount
                    }
                } finally {
                    descriptor.close()
                }
            }
            DocumentType.IMAGE -> 1
            DocumentType.DOC -> countTextPages(readDoc(context, uri), settings, settings.dpi)
            DocumentType.DOCX -> countTextPages(readDocx(context, uri), settings, settings.dpi)
            DocumentType.TEXT -> countTextPages(readTextFile(context, uri, displayName(context, uri)), settings, settings.dpi)
            DocumentType.SPREADSHEET -> countTextPages(readSpreadsheet(context, uri), settings, settings.dpi)
            DocumentType.PRESENTATION -> countTextPages(readPresentation(context, uri, displayName(context, uri)), settings, settings.dpi)
        }
    }

    private fun renderPage(
        context: Context,
        uri: Uri,
        type: DocumentType,
        settings: PrintSettings,
        pageIndex: Int,
        dpi: Int
    ): RenderedPage {
        return when (type) {
            DocumentType.PDF -> renderPdfPage(context, uri, settings, pageIndex, dpi)
            DocumentType.IMAGE -> renderImagePage(context, uri, settings, dpi)
            DocumentType.DOC -> renderTextPage(readDoc(context, uri), settings, pageIndex, dpi)
            DocumentType.DOCX -> renderTextPage(readDocx(context, uri), settings, pageIndex, dpi)
            DocumentType.TEXT -> renderTextPage(readTextFile(context, uri, displayName(context, uri)), settings, pageIndex, dpi)
            DocumentType.SPREADSHEET -> renderTextPage(readSpreadsheet(context, uri), settings, pageIndex, dpi)
            DocumentType.PRESENTATION -> renderTextPage(readPresentation(context, uri, displayName(context, uri)), settings, pageIndex, dpi)
        }
    }

    private fun renderPdfPage(
        context: Context,
        uri: Uri,
        settings: PrintSettings,
        pageIndex: Int,
        dpi: Int
    ): RenderedPage {
        val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IOException("Не удалось открыть PDF-файл.")
        try {
            PdfRenderer(descriptor).use { renderer ->
                if (pageIndex !in 0 until renderer.pageCount) {
                    throw IOException("Страница PDF не существует.")
                }
                val page = renderer.openPage(pageIndex)
                try {
                    val landscape = settings.resolvedLandscape(page.width > page.height)
                    val (pageWidth, pageHeight) = settings.paper.pixelSize(dpi, landscape)
                    val bitmap = newWhitePage(pageWidth, pageHeight)
                    val margin = (settings.marginMm / 25.4f * dpi).roundToInt()
                    val availableWidth = (pageWidth - margin * 2).coerceAtLeast(1)
                    val availableHeight = (pageHeight - margin * 2).coerceAtLeast(1)
                    val sx = availableWidth.toFloat() / page.width.toFloat()
                    val sy = availableHeight.toFloat() / page.height.toFloat()
                    val scale = when (settings.scaling) {
                        PageScaling.FIT -> min(sx, sy)
                        PageScaling.FILL -> max(sx, sy)
                        PageScaling.ACTUAL -> dpi / 72f
                    }
                    val drawWidth = (page.width * scale).roundToInt().coerceAtLeast(1)
                    val drawHeight = (page.height * scale).roundToInt().coerceAtLeast(1)
                    val left = if (settings.centerOnPage) (pageWidth - drawWidth) / 2 else margin
                    val top = if (settings.centerOnPage) (pageHeight - drawHeight) / 2 else margin
                    val destination = Rect(left, top, left + drawWidth, top + drawHeight)
                    page.render(
                        bitmap,
                        destination,
                        null,
                        PdfRenderer.Page.RENDER_MODE_FOR_PRINT
                    )
                    return RenderedPage(bitmap, landscape)
                } finally {
                    page.close()
                }
            }
        } finally {
            descriptor.close()
        }
    }

    private fun renderImagePage(
        context: Context,
        uri: Uri,
        settings: PrintSettings,
        dpi: Int
    ): RenderedPage {
        var source = context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input)
        } ?: throw IOException("Не удалось прочитать изображение.")

        if (source.width <= 0 || source.height <= 0) {
            source.recycle()
            throw IOException("Изображение повреждено или имеет неподдерживаемый формат.")
        }

        val rotation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
        }.getOrDefault(0)
        if (rotation != 0) {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            val rotated = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
            if (rotated !== source) source.recycle()
            source = rotated
        }

        val landscape = settings.resolvedLandscape(source.width > source.height)
        val (pageWidth, pageHeight) = settings.paper.pixelSize(dpi, landscape)
        val page = newWhitePage(pageWidth, pageHeight)
        val canvas = Canvas(page)
        val margin = (settings.marginMm / 25.4f * dpi).roundToInt()
        val availableWidth = (pageWidth - margin * 2).coerceAtLeast(1)
        val availableHeight = (pageHeight - margin * 2).coerceAtLeast(1)
        val sx = availableWidth.toFloat() / source.width.toFloat()
        val sy = availableHeight.toFloat() / source.height.toFloat()
        val scale = when (settings.scaling) {
            PageScaling.FIT -> min(sx, sy)
            PageScaling.FILL -> max(sx, sy)
            PageScaling.ACTUAL -> dpi / 300f
        }
        val drawWidth = source.width * scale
        val drawHeight = source.height * scale
        val left = if (settings.centerOnPage) (pageWidth - drawWidth) / 2f else margin.toFloat()
        val top = if (settings.centerOnPage) (pageHeight - drawHeight) / 2f else margin.toFloat()
        canvas.save()
        canvas.clipRect(margin, margin, pageWidth - margin, pageHeight - margin)
        canvas.drawBitmap(
            source,
            null,
            RectF(left, top, left + drawWidth, top + drawHeight),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        )
        canvas.restore()
        source.recycle()
        return RenderedPage(page, landscape)
    }

    private fun countTextPages(text: String, settings: PrintSettings, dpi: Int): Int {
        val landscape = settings.resolvedLandscape(false)
        val (width, height) = settings.paper.pixelSize(dpi, landscape)
        val margin = (settings.marginMm / 25.4f * dpi).roundToInt()
        val contentWidth = (width - margin * 2).coerceAtLeast(1)
        val layout = makeTextLayout(text, contentWidth, dpi)
        val usableHeight = (height - margin * 2).coerceAtLeast(1)
        return max(1, ceil(layout.height.toDouble() / usableHeight.toDouble()).toInt())
    }

    private fun renderTextPage(
        text: String,
        settings: PrintSettings,
        pageIndex: Int,
        dpi: Int
    ): RenderedPage {
        val landscape = settings.resolvedLandscape(false)
        val (width, height) = settings.paper.pixelSize(dpi, landscape)
        val margin = (settings.marginMm / 25.4f * dpi).roundToInt()
        val contentWidth = (width - margin * 2).coerceAtLeast(1)
        val layout = makeTextLayout(text, contentWidth, dpi)
        val usableHeight = (height - margin * 2).coerceAtLeast(1)
        val pageCount = max(1, ceil(layout.height.toDouble() / usableHeight.toDouble()).toInt())
        if (pageIndex !in 0 until pageCount) {
            throw IOException("Страница документа не существует.")
        }

        val bitmap = newWhitePage(width, height)
        val canvas = Canvas(bitmap)
        canvas.save()
        canvas.clipRect(margin, margin, width - margin, height - margin)
        canvas.translate(margin.toFloat(), (margin - pageIndex * usableHeight).toFloat())
        layout.draw(canvas)
        canvas.restore()
        return RenderedPage(bitmap, landscape)
    }

    private fun makeTextLayout(text: String, width: Int, dpi: Int): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = WORD_FONT_POINTS * dpi / 72f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val safeText = text.ifBlank { " " }
        return StaticLayout.Builder
            .obtain(safeText, 0, safeText.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(true)
            .setLineSpacing(0f, 1.12f)
            .build()
    }

    private fun newWhitePage(width: Int, height: Int): Bitmap {
        if (width <= 0 || height <= 0 || width.toLong() * height.toLong() > MAX_BITMAP_PIXELS) {
            throw IOException("Страница слишком большая. Выберите более низкое качество печати.")
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawColor(Color.WHITE)
        }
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


    private fun readTextFile(context: Context, uri: Uri, name: String): String {
        val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
            it.readText()
        } ?: throw IOException("Не удалось открыть текстовый файл.")
        return when {
            name.endsWith(".html", ignoreCase = true) || name.endsWith(".htm", ignoreCase = true) ->
                Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString()
            name.endsWith(".rtf", ignoreCase = true) -> {
                raw.replace(Regex("\\{\\\\fonttbl.*?\\}"), "")
                    .replace(Regex("\\\\'[0-9a-fA-F]{2}"), " ")
                    .replace(Regex("\\\\[a-zA-Z]+-?[0-9]* ?"), " ")
                    .replace(Regex("[{}]"), "")
                    .replace("\\par", "\n")
            }
            else -> raw
        }.ifBlank { "Файл не содержит доступного текста." }
    }

    private fun readSpreadsheet(context: Context, uri: Uri): String {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Не удалось открыть таблицу Excel.")
        input.use { stream ->
            val workbook = WorkbookFactory.create(stream)
            try {
                val formatter = DataFormatter()
                val evaluator = workbook.creationHelper.createFormulaEvaluator()
                val result = StringBuilder()
                for (sheetIndex in 0 until workbook.numberOfSheets) {
                    val sheet = workbook.getSheetAt(sheetIndex)
                    result.append("ЛИСТ: ").append(sheet.sheetName).append('\n')
                    for (row in sheet) {
                        val values = ArrayList<String>()
                        for (cellIndex in 0 until row.lastCellNum.toInt().coerceAtLeast(0)) {
                            val cell = row.getCell(cellIndex)
                            values.add(if (cell == null) "" else formatter.formatCellValue(cell, evaluator))
                        }
                        result.append(values.joinToString("    |    ")).append('\n')
                    }
                    result.append("\n\n")
                }
                return result.toString().ifBlank { "В книге нет заполненных ячеек." }
            } finally {
                workbook.close()
            }
        }
    }

    private fun readPresentation(context: Context, uri: Uri, name: String): String {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Не удалось открыть презентацию.")
        input.use { stream ->
            val result = StringBuilder()
            if (name.endsWith(".ppt", ignoreCase = true)) {
                val slideshow = HSLFSlideShow(stream)
                try {
                    slideshow.slides.forEachIndexed { index, slide ->
                        result.append("СЛАЙД ").append(index + 1).append('\n')
                        slide.shapes.forEach { shape ->
                            if (shape is HSLFTextShape) {
                                result.append(shape.text).append('\n')
                            }
                        }
                        result.append("\n\n")
                    }
                } finally {
                    slideshow.close()
                }
            } else {
                val slideshow = XMLSlideShow(stream)
                try {
                    slideshow.slides.forEachIndexed { index, slide ->
                        result.append("СЛАЙД ").append(index + 1).append('\n')
                        slide.shapes.forEach { shape ->
                            if (shape is XSLFTextShape) {
                                result.append(shape.text).append('\n')
                            }
                        }
                        result.append("\n\n")
                    }
                } finally {
                    slideshow.close()
                }
            }
            return result.toString().ifBlank { "В презентации не найден текст." }
        }
    }

    private fun detectType(context: Context, uri: Uri, name: String): DocumentType {
        val lower = name.lowercase()
        val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
        return when {
            lower.endsWith(".pdf") || mime == "application/pdf" -> DocumentType.PDF
            lower.endsWith(".docx") || mime.contains("wordprocessingml.document") -> DocumentType.DOCX
            lower.endsWith(".doc") || mime == "application/msword" -> DocumentType.DOC
            lower.endsWith(".xlsx") || lower.endsWith(".xls") ||
                mime.contains("spreadsheet") || mime == "application/vnd.ms-excel" -> DocumentType.SPREADSHEET
            lower.endsWith(".pptx") || lower.endsWith(".ppt") ||
                mime.contains("presentation") || mime == "application/vnd.ms-powerpoint" -> DocumentType.PRESENTATION
            lower.endsWith(".txt") || lower.endsWith(".html") || lower.endsWith(".htm") ||
                lower.endsWith(".rtf") || lower.endsWith(".csv") || mime.startsWith("text/") -> DocumentType.TEXT
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
                lower.endsWith(".png") || lower.endsWith(".webp") ||
                lower.endsWith(".bmp") || lower.endsWith(".gif") ||
                mime.startsWith("image/") -> DocumentType.IMAGE
            else -> throw IOException("Формат не поддерживается. Выберите PDF, Word, Excel, PowerPoint, TXT или изображение.")
        }
    }

    private fun displayName(context: Context, uri: Uri): String {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) return cursor.getString(index).orEmpty()
            }
        }
        return uri.lastPathSegment.orEmpty()
    }
}
