package ru.pirtech.m4atomp3

import com.wexpa.liquidglass.GlassTabBar
import com.wexpa.liquidglass.GlassTabBarStyle
import androidx.compose.foundation.layout.AlignmentLine
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DockAccent = listOf(
    Color(0xFFB8A7FF),
    Color(0xFFFFB5D2),
    Color(0xFF8FE5D5),
    Color(0xFFB8A7FF)
)

/**
 * The four destination dock. GlassTabBar owns its full gesture: it previews the moving
 * lens while the finger is down and commits the selected destination only on release.
 */
@Composable
internal fun LiquidGlassNavigationBar(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val labels = listOf("Конвертер", "Очередь", "Готовые", "Настройки")
    val icons = listOf(
        Icons.Default.AudioFile,
        Icons.Default.LibraryMusic,
        Icons.Default.DoneAll,
        Icons.Default.Tune
    )

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val dockWidth = maxWidth.coerceAtMost(360.dp)
        GlassTabBar(
            itemCount = labels.size,
            selectedIndex = selectedIndex.coerceIn(0, labels.lastIndex),
            onSelected = onSelect,
            style = GlassTabBarStyle.Calm(dark = true).copy(
                height = 64.dp,
                contentPadding = 5.dp,
                pillInset = 3.dp,
                lensOverflow = 4.dp,
                lensExtraWidth = 17.dp
            ),
            modifier = Modifier
                .width(dockWidth)
                .align(Alignment.Center)
                .shadow(18.dp, CircleShape, clip = false)
        ) { index, isSelected ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icons[index],
                    contentDescription = labels[index],
                    tint = if (isSelected) DockAccent[index] else Color(0xFFD0CFDA),
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

/**
 * Compact floating mode switch above the content. It uses the same real draggable
 * optical selector as the bottom dock, with shorter geometry and a smaller lens.
 */
@Composable
internal fun LiquidGlassModeTabs(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val labels = listOf("M4A", "Видео → MP3", "Ссылки")
    val icons = listOf(
        Icons.Default.AudioFile,
        Icons.Default.Movie,
        Icons.Default.Download
    )
    val accents = listOf(
        Color(0xFFB8A7FF),
        Color(0xFF8FE5D5),
        Color(0xFFFFB5D2)
    )

    GlassTabBar(
        itemCount = labels.size,
        selectedIndex = selectedIndex.coerceIn(0, labels.lastIndex),
        onSelected = onSelect,
        style = GlassTabBarStyle.Calm(dark = true).copy(
            height = 48.dp,
            contentPadding = 4.dp,
            pillInset = 2.dp,
            lensOverflow = 3.dp,
            lensExtraWidth = 12.dp,
            lensRise = 0.dp
        ),
        modifier = modifier
            .width(232.dp)
            .shadow(14.dp, CircleShape, clip = false)
    ) { index, isSelected ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icons[index],
                contentDescription = labels[index],
                tint = if (isSelected) accents[index] else Color(0xFFD0CFDA),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
