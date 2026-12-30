package ru.pirtech.m4atomp3

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight

@Composable
internal fun LiquidGlassNavigationBar(
    backdrop: LayerBackdrop,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    blurDp: Float,
    surfaceAlpha: Float,
    highlightAlpha: Float,
    liquidMode: Boolean,
    refractionEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    AnimatedGlassTabs(
        backdrop = backdrop,
        labels = listOf("Конвертер", "Очередь", "Настройки"),
        icons = listOf(Icons.Default.AudioFile, Icons.Default.LibraryMusic, Icons.Default.Tune),
        accents = listOf(Color(0xFFB8A7FF), Color(0xFFFFB5D2), Color(0xFF8FE5D5)),
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        blurDp = blurDp,
        surfaceAlpha = surfaceAlpha,
        highlightAlpha = highlightAlpha,
        liquidMode = liquidMode,
        refractionEnabled = refractionEnabled,
        height = 68.dp,
        cornerRadius = 27.dp,
        iconSize = 20.dp,
        labelSize = 9.sp,
        modifier = modifier
    )
}

@Composable
internal fun LiquidGlassModeTabs(
    backdrop: LayerBackdrop,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    blurDp: Float,
    surfaceAlpha: Float,
    highlightAlpha: Float,
    liquidMode: Boolean,
    refractionEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    AnimatedGlassTabs(
        backdrop = backdrop,
        labels = listOf("M4A", "MP4", "VK → AVI"),
        icons = listOf(Icons.Default.AudioFile, Icons.Default.Movie, Icons.Default.Link),
        accents = listOf(Color(0xFFB8A7FF), Color(0xFF8FE5D5), Color(0xFF8FE5D5)),
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        blurDp = blurDp,
        surfaceAlpha = surfaceAlpha,
        highlightAlpha = highlightAlpha,
        liquidMode = liquidMode,
        refractionEnabled = refractionEnabled,
        height = 55.dp,
        cornerRadius = 23.dp,
        iconSize = 17.dp,
        labelSize = 11.sp,
        modifier = modifier
    )
}

@Composable
private fun AnimatedGlassTabs(
    backdrop: LayerBackdrop,
    labels: List<String>,
    icons: List<ImageVector>,
    accents: List<Color>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    blurDp: Float,
    surfaceAlpha: Float,
    highlightAlpha: Float,
    liquidMode: Boolean,
    refractionEnabled: Boolean,
    height: Dp,
    cornerRadius: Dp,
    iconSize: Dp,
    labelSize: androidx.compose.ui.unit.TextUnit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier
            .height(height)
            .fillMaxWidth()
            .drawBackdrop(
                backdrop = backdrop,
                shape = { RoundedCornerShape(cornerRadius) },
                effects = {
                    vibrancy()
                    blur(blurDp.coerceIn(2f, 34f).dp.toPx())
                    if (liquidMode && refractionEnabled) {
                        lens(
                            (blurDp.coerceIn(2f, 34f) * 0.78f).dp.toPx(),
                            (blurDp.coerceIn(2f, 34f) * 1.28f).dp.toPx(),
                            chromaticAberration = true
                        )
                    }
                },
                highlight = { Highlight.Default.copy(alpha = highlightAlpha.coerceIn(0f, 1f)) },
                onDrawSurface = {
                    drawRect(Color(0xFF171827).copy(alpha = surfaceAlpha.coerceIn(0.18f, 0.92f)))
                }
            )
            .padding(4.dp)
    ) {
        val safeIndex = selectedIndex.coerceIn(0, labels.lastIndex)
        val segmentWidth = maxWidth / labels.size
        val targetOffset = segmentWidth * safeIndex
        val indicatorOffset by animateDpAsState(
            targetValue = targetOffset,
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 360f),
            label = "glassTabIndicatorOffset"
        )

        Box(
            Modifier
                .offset(x = indicatorOffset)
                .padding(horizontal = 3.dp, vertical = 2.dp)
                .width(segmentWidth - 6.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(cornerRadius - 5.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = 0.19f),
                            accents[safeIndex].copy(alpha = 0.17f),
                            Color.White.copy(alpha = 0.075f)
                        )
                    )
                )
                .border(
                    1.dp,
                    Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = 0.38f),
                            accents[safeIndex].copy(alpha = 0.27f),
                            Color.White.copy(alpha = 0.12f)
                        )
                    ),
                    RoundedCornerShape(cornerRadius - 5.dp)
                )
        )

        Row(
            Modifier.fillMaxWidth().fillMaxHeight(),
            horizontalArrangement = Arrangement.spacedBy(0.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            labels.forEachIndexed { index, label ->
                val selected = index == safeIndex
                val accent = accents[index]
                val itemScale by animateFloatAsState(
                    targetValue = if (selected) 1f else 0.94f,
                    animationSpec = spring(dampingRatio = 0.68f, stiffness = 430f),
                    label = "glassTabItemScale"
                )
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(cornerRadius - 5.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSelect(index) }
                        )
                        .graphicsLayer {
                            scaleX = itemScale
                            scaleY = itemScale
                        }
                        .padding(horizontal = 2.dp, vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = icons[index],
                        contentDescription = label,
                        tint = if (selected) accent else Color(0xFFB7B6C7),
                        modifier = Modifier.size(iconSize)
                    )
                    Text(
                        text = label,
                        color = if (selected) Color.White else Color(0xFFB7B6C7),
                        fontSize = labelSize,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
