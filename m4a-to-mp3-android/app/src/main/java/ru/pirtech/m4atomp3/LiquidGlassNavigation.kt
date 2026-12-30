package ru.pirtech.m4atomp3

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
    modifier: Modifier = Modifier
) {
    val labels = listOf("M4A", "MP4", "VK", "Очередь", "Настройки")
    val icons = listOf(
        Icons.Default.AudioFile,
        Icons.Default.Movie,
        Icons.Default.Link,
        Icons.Default.LibraryMusic,
        Icons.Default.Tune
    )
    val accents = listOf(
        Color(0xFFB8A7FF),
        Color(0xFF8FE5D5),
        Color(0xFF8FE5D5),
        Color(0xFFFFB5D2),
        Color(0xFFB8A7FF)
    )

    Row(
        modifier
            .height(70.dp)
            .fillMaxWidth()
            .drawBackdrop(
                backdrop = backdrop,
                shape = { RoundedCornerShape(27.dp) },
                effects = {
                    vibrancy()
                    blur(13.dp.toPx())
                    lens(14.dp.toPx(), 23.dp.toPx(), chromaticAberration = true)
                },
                highlight = { Highlight.Default.copy(alpha = 0.72f) },
                onDrawSurface = { drawRect(Color(0xBA171827)) }
            )
            .padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        labels.forEachIndexed { index, label ->
            val selected = selectedIndex == index
            val color = accents[index]
            val scale by animateFloatAsState(
                targetValue = if (selected) 1.06f else 0.94f,
                animationSpec = spring(dampingRatio = 0.7f, stiffness = 420f),
                label = "liquidTabScale"
            )
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(21.dp))
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onSelect(index) }
                    )
                    .padding(vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    icons[index],
                    contentDescription = label,
                    tint = if (selected) color else Color(0xFFAAA9BE),
                    modifier = Modifier.size(21.dp)
                )
                Text(
                    label,
                    color = if (selected) Color.White else Color(0xFFAAA9BE),
                    fontSize = 9.sp,
                    maxLines = 1
                )
            }
        }
    }
}
