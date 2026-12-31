package ru.pirtech.m4atomp3

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.consume
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import kotlin.math.roundToInt

@Composable
internal fun LiquidMagnifierOverlay(backdrop: Backdrop) {
    BoxWithConstraints(Modifier.fillMaxSize().zIndex(5f)) {
        val density = LocalDensity.current
        val handleSizePx = with(density) { 140.dp.toPx() }
        val safeEdgePx = with(density) { 72.dp.toPx() }
        val containerWidthPx = with(density) { maxWidth.toPx() }
        val containerHeightPx = with(density) { maxHeight.toPx() }
        val initialCenter = remember(containerWidthPx, containerHeightPx, density) {
            Offset(
                x = (containerWidthPx - with(density) { 52.dp.toPx() }).coerceIn(safeEdgePx, (containerWidthPx - safeEdgePx).coerceAtLeast(safeEdgePx)),
                y = (containerHeightPx - with(density) { 150.dp.toPx() }).coerceIn(safeEdgePx, (containerHeightPx - safeEdgePx).coerceAtLeast(safeEdgePx))
            )
        }
        var center by remember { mutableStateOf(initialCenter) }
        var expanded by remember { mutableStateOf(false) }
        val lensSize by animateDpAsState(
            targetValue = if (expanded) 132.dp else 58.dp,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = 330f),
            label = "liquidMagnifierSize"
        )
        val lensSizePx = with(density) { lensSize.toPx() }
        val childOffset = with(density) { ((140.dp.toPx() - lensSizePx) / 2f).roundToInt() }

        Box(
            Modifier
                .offset {
                    IntOffset(
                        x = (center.x - handleSizePx / 2f).roundToInt(),
                        y = (center.y - handleSizePx / 2f).roundToInt()
                    )
                }
                .size(140.dp)
                .zIndex(1f)
                .pointerInput(maxWidth, maxHeight) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            expanded = true
                        },
                        onDragEnd = { expanded = false },
                        onDragCancel = { expanded = false },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            center = Offset(
                                (center.x + dragAmount.x).coerceIn(safeEdgePx, (containerWidthPx - safeEdgePx).coerceAtLeast(safeEdgePx)),
                                (center.y + dragAmount.y).coerceIn(safeEdgePx, (containerHeightPx - safeEdgePx).coerceAtLeast(safeEdgePx))
                            )
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .offset { IntOffset(childOffset, childOffset) }
                    .size(lensSize)
                    .graphicsLayer { clip = false }
                    .clip(CircleShape)
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { CircleShape },
                        effects = {
                            vibrancy()
                            blur(2.dp.toPx())
                            lens(
                                refractionHeight = if (expanded) 22.dp.toPx() else 9.dp.toPx(),
                                refractionAmount = if (expanded) 28.dp.toPx() else 11.dp.toPx(),
                                depthEffect = true,
                                chromaticAberration = expanded
                            )
                        },
                        highlight = {
                            Highlight.Default.copy(alpha = if (expanded) 1f else 0.78f)
                        },
                        onDrawBackdrop = { drawBackdrop ->
                            withTransform(
                                {
                                    val zoom = if (expanded) 1.48f else 1.10f
                                    scale(zoom, zoom, pivot = Offset(size.width / 2f, size.height / 2f))
                                },
                                drawBackdrop
                            )
                        },
                        onDrawSurface = {
                            drawCircle(Color.White.copy(alpha = if (expanded) 0.075f else 0.11f))
                        }
                    )
                    .border(
                        width = if (expanded) 2.dp else 1.5.dp,
                        color = Color.White.copy(alpha = if (expanded) 0.66f else 0.42f),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (!expanded) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Удерживай и перетаскивай увеличительную линзу",
                        tint = Color.White.copy(alpha = 0.92f),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}
