package com.pirtech.usbprint

import kotlin.math.roundToInt

enum class PaperSize(
    val title: String,
    val widthMm: Float,
    val heightMm: Float,
    val pclCode: Int
) {
    A4("A4", 210f, 297f, 26),
    LETTER("Letter", 215.9f, 279.4f, 2),
    LEGAL("Legal", 215.9f, 355.6f, 3);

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

data class PrintSettings(
    val paper: PaperSize = PaperSize.A4,
    val orientation: PageOrientation = PageOrientation.AUTO,
    val scaling: PageScaling = PageScaling.FIT,
    val dpi: Int = 600,
    val copies: Int = 1,
    val marginMm: Int = 6,
    val brightness: Int = 0,
    val contrast: Int = 100,
    val tonerSave: Boolean = false,
    val firstPage: Int = 1,
    val lastPage: Int = Int.MAX_VALUE
) {
    fun resolvedLandscape(sourceLandscape: Boolean): Boolean = when (orientation) {
        PageOrientation.AUTO -> sourceLandscape
        PageOrientation.PORTRAIT -> false
        PageOrientation.LANDSCAPE -> true
    }

    fun safe(): PrintSettings = copy(
        dpi = if (dpi >= 600) 600 else 300,
        copies = copies.coerceIn(1, 50),
        marginMm = marginMm.coerceIn(0, 20),
        brightness = brightness.coerceIn(-50, 50),
        contrast = contrast.coerceIn(50, 160),
        firstPage = firstPage.coerceAtLeast(1),
        lastPage = lastPage.coerceAtLeast(firstPage)
    )
}

data class DocumentPreview(
    val bitmap: android.graphics.Bitmap,
    val pageCount: Int,
    val pageWidth: Int,
    val pageHeight: Int,
    val title: String
)
