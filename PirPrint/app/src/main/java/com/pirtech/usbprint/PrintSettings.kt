package com.pirtech.usbprint

import android.graphics.Bitmap
import kotlin.math.roundToInt

enum class PaperSize(
    val title: String,
    val widthMm: Float,
    val heightMm: Float,
    val pclCode: Int
) {
    A4("A4", 210f, 297f, 26),
    LETTER("Letter", 215.9f, 279.4f, 2),
    LEGAL("Legal", 215.9f, 355.6f, 3),
    A5("A5", 148f, 210f, 25),
    B5("B5", 176f, 250f, 65),
    EXECUTIVE("Executive", 184.15f, 266.7f, 1),
    PHOTO_4X6("Фото 10×15", 101.6f, 152.4f, 74),
    PHOTO_5X7("Фото 13×18", 127f, 177.8f, 122);

    fun pixelSize(dpi: Int, landscape: Boolean): Pair<Int, Int> {
        val width = widthMm / 25.4f * dpi
        val height = heightMm / 25.4f * dpi
        return if (landscape) height.roundToInt() to width.roundToInt()
        else width.roundToInt() to height.roundToInt()
    }
}

enum class PageOrientation(val title: String) {
    AUTO("Авто"),
    PORTRAIT("Книжная"),
    LANDSCAPE("Альбомная")
}

enum class PageScaling(val title: String) {
    FIT("Вписать"),
    FILL("Заполнить"),
    ACTUAL("Исходный размер")
}

enum class DuplexMode(val title: String, val pclValue: Int) {
    OFF("Односторонняя", 0),
    LONG_EDGE("Двусторонняя — длинный край", 1),
    SHORT_EDGE("Двусторонняя — короткий край", 2)
}

enum class PaperSource(val title: String, val pclValue: Int) {
    AUTO("Автовыбор", 7),
    MANUAL("Ручная подача", 2),
    TRAY_1("Лоток 1", 4),
    TRAY_2("Лоток 2", 1),
    TRAY_3("Лоток 3", 5)
}

enum class MediaType(val title: String, val pclValue: Int) {
    PLAIN("Обычная бумага", 0),
    LETTERHEAD("Бланк", 6),
    TRANSPARENCY("Плёнка", 4),
    LABELS("Этикетки", 6)
}

enum class PrintQuality(val title: String, val dpi: Int, val tonerSave: Boolean) {
    DRAFT("Черновик", 300, true),
    NORMAL("Обычное", 300, false),
    HIGH("Высокое", 600, false)
}

enum class DitherMode(val title: String) {
    TEXT("Текст — чёткие края"),
    PHOTO("Фото — плавные полутона"),
    MIXED("Смешанный режим")
}

data class PrintSettings(
    val paper: PaperSize = PaperSize.A4,
    val orientation: PageOrientation = PageOrientation.AUTO,
    val scaling: PageScaling = PageScaling.FIT,
    val quality: PrintQuality = PrintQuality.HIGH,
    val copies: Int = 1,
    val marginMm: Int = 8,
    val brightness: Int = 0,
    val contrast: Int = 100,
    val tonerSave: Boolean = false,
    val pageRange: String = "all",
    val duplex: DuplexMode = DuplexMode.OFF,
    val source: PaperSource = PaperSource.AUTO,
    val mediaType: MediaType = MediaType.PLAIN,
    val pagesPerSheet: Int = 1,
    val collate: Boolean = true,
    val reverseOrder: Boolean = false,
    val dither: DitherMode = DitherMode.MIXED,
    val rotateToFit: Boolean = true,
    val centerOnPage: Boolean = true
) {
    val dpi: Int get() = quality.dpi

    fun resolvedLandscape(sourceLandscape: Boolean): Boolean = when (orientation) {
        PageOrientation.AUTO -> if (rotateToFit) sourceLandscape else false
        PageOrientation.PORTRAIT -> false
        PageOrientation.LANDSCAPE -> true
    }

    fun safe(): PrintSettings = copy(
        copies = copies.coerceIn(1, 50),
        marginMm = marginMm.coerceIn(2, 25),
        brightness = brightness.coerceIn(-50, 50),
        contrast = contrast.coerceIn(50, 160),
        pageRange = pageRange.trim().ifBlank { "all" },
        pagesPerSheet = pagesPerSheet.takeIf { it in setOf(1, 2, 4, 9, 16) } ?: 1
    )
}

data class DocumentPreview(
    val bitmap: Bitmap,
    val pageCount: Int,
    val pageIndex: Int,
    val pageWidth: Int,
    val pageHeight: Int,
    val title: String
)

object PageRangeParser {
    /**
     * Accepts: all, 1, 1-4, 1,3,5-7, 2-.
     * Returns zero-based page indices, deduplicated and sorted.
     */
    fun parse(input: String, totalPages: Int): List<Int> {
        require(totalPages > 0) { "В документе нет страниц." }
        val value = input.trim().lowercase().replace('–', '-').replace('—', '-')
        if (value.isBlank() || value == "all" || value == "все" || value == "*") {
            return (0 until totalPages).toList()
        }

        val selected = sortedSetOf<Int>()
        val parts = value.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        require(parts.isNotEmpty()) { "Укажи номера страниц или выбери «Все»." }

        for (part in parts) {
            if (part.contains('-')) {
                val pair = part.split('-', limit = 2)
                require(pair.size == 2) { "Неверный диапазон страниц: $part" }
                val start = pair[0].trim().toIntOrNull()
                    ?: throw IllegalArgumentException("Неверный номер страницы: $part")
                val end = pair[1].trim().takeIf { it.isNotEmpty() }?.toIntOrNull() ?: totalPages
                require(start >= 1 && end >= start && end <= totalPages) {
                    "Диапазон $part выходит за пределы документа (1–$totalPages)."
                }
                for (page in start..end) selected.add(page - 1)
            } else {
                val page = part.toIntOrNull()
                    ?: throw IllegalArgumentException("Неверный номер страницы: $part")
                require(page in 1..totalPages) {
                    "Страница $page вне документа (1–$totalPages)."
                }
                selected.add(page - 1)
            }
        }

        require(selected.isNotEmpty()) { "Не выбраны страницы для печати." }
        return selected.toList()
    }
}
