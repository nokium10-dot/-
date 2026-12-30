package ru.pirtech.m4atomp3

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight

internal data class GlassAppearance(
    val liquidMode: Boolean = true,
    val blurDp: Float = 17f,
    val surfaceAlpha: Float = 0.66f,
    val highlightAlpha: Float = 0.72f,
    val refractionEnabled: Boolean = true
)

internal object GlassAppearanceStore {
    private const val PREFS = "liquid_glass_preferences"
    fun load(context: Context): GlassAppearance {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return GlassAppearance(
            liquidMode = prefs.getBoolean("liquid_mode", true),
            blurDp = prefs.getFloat("blur_dp", 17f).coerceIn(4f, 30f),
            surfaceAlpha = prefs.getFloat("surface_alpha", 0.66f).coerceIn(0.25f, 0.9f),
            highlightAlpha = prefs.getFloat("highlight_alpha", 0.72f).coerceIn(0f, 1f),
            refractionEnabled = prefs.getBoolean("refraction_enabled", true)
        )
    }

    fun save(context: Context, appearance: GlassAppearance) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("liquid_mode", appearance.liquidMode)
            .putFloat("blur_dp", appearance.blurDp.coerceIn(4f, 30f))
            .putFloat("surface_alpha", appearance.surfaceAlpha.coerceIn(0.25f, 0.9f))
            .putFloat("highlight_alpha", appearance.highlightAlpha.coerceIn(0f, 1f))
            .putBoolean("refraction_enabled", appearance.refractionEnabled)
            .apply()
    }
}

@Composable
internal fun GlassAppearanceSettings(
    backdrop: LayerBackdrop,
    appearance: GlassAppearance,
    onChange: (GlassAppearance) -> Unit
) {
    val previewBlur by animateFloatAsState(
        targetValue = appearance.blurDp,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 240f),
        label = "glassPreviewBlur"
    )

    Card(
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .drawBackdrop(
                backdrop = backdrop,
                shape = { RoundedCornerShape(28.dp) },
                effects = {
                    vibrancy()
                    blur(previewBlur.dp.toPx())
                    if (appearance.liquidMode && appearance.refractionEnabled) {
                        lens((previewBlur * 0.8f).dp.toPx(), (previewBlur * 1.2f).dp.toPx(), chromaticAberration = true)
                    }
                },
                highlight = { Highlight.Default.copy(alpha = appearance.highlightAlpha) },
                onDrawSurface = {
                    drawRect(Color(0xFF1D2031).copy(alpha = appearance.surfaceAlpha))
                }
            )
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.32f),
                        Color(0xFFB8A7FF).copy(alpha = 0.22f),
                        Color(0xFF8FE5D5).copy(alpha = 0.16f)
                    )
                ),
                RoundedCornerShape(28.dp)
            )
    ) {
        Column(
            Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(42.dp).clip(RoundedCornerShape(15.dp))
                        .background(Color(0xFFB8A7FF).copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.AutoAwesome, null, tint = Color(0xFFB8A7FF))
                }
                Column(Modifier.weight(1f).padding(start = 11.dp)) {
                    Text("Внешний вид стекла", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("Настрой внешний вид панели и переключателей", color = Color(0xFFAAA9BE), fontSize = 10.sp)
                }
                Icon(Icons.Default.Tune, null, tint = Color(0xFF8FE5D5))
            }

            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(19.dp))
                    .background(Color.Black.copy(alpha = 0.16f)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                GlassModeChoice(
                    label = "Acrylic Glass",
                    selected = !appearance.liquidMode,
                    modifier = Modifier.weight(1f),
                    onClick = { onChange(appearance.copy(liquidMode = false)) }
                )
                GlassModeChoice(
                    label = "Liquid Glass",
                    selected = appearance.liquidMode,
                    modifier = Modifier.weight(1f),
                    onClick = { onChange(appearance.copy(liquidMode = true)) }
                )
            }

            Row(
                Modifier.fillMaxWidth().height(64.dp)
                    .clip(RoundedCornerShape(19.dp))
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { RoundedCornerShape(19.dp) },
                        effects = {
                            vibrancy()
                            blur((previewBlur * 0.72f).dp.toPx())
                            if (appearance.liquidMode && appearance.refractionEnabled) {
                                lens((previewBlur * 0.55f).dp.toPx(), (previewBlur * 0.9f).dp.toPx(), chromaticAberration = true)
                            }
                        },
                        highlight = { Highlight.Default.copy(alpha = appearance.highlightAlpha) },
                        onDrawSurface = { drawRect(Color.White.copy(alpha = 0.075f)) }
                    )
                    .padding(horizontal = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Layers, null, tint = Color(0xFF8FE5D5), modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text("Предпросмотр панели", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Text(if (appearance.liquidMode) "Жидкое стекло · линзовое преломление" else "Акрил · мягкое матовое размытие", color = Color(0xFFAAA9BE), fontSize = 9.sp)
                }
                Box(
                    Modifier.size(30.dp).clip(RoundedCornerShape(11.dp))
                        .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.24f), Color(0xFFB8A7FF).copy(alpha = 0.22f)))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
            }

            GlassSliderRow(
                title = "Размытие",
                valueText = appearance.blurDp.toInt().toString() + " dp",
                value = appearance.blurDp,
                range = 4f..30f,
                onValueChange = { onChange(appearance.copy(blurDp = it)) }
            )
            GlassSliderRow(
                title = "Прозрачность",
                valueText = (appearance.surfaceAlpha * 100).toInt().toString() + "%",
                value = appearance.surfaceAlpha,
                range = 0.25f..0.9f,
                onValueChange = { onChange(appearance.copy(surfaceAlpha = it)) }
            )
            GlassSliderRow(
                title = "Интенсивность бликов",
                valueText = (appearance.highlightAlpha * 100).toInt().toString() + "%",
                value = appearance.highlightAlpha,
                range = 0f..1f,
                onValueChange = { onChange(appearance.copy(highlightAlpha = it)) }
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Линзовое преломление", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Text("Добавляет глубину и световой изгиб краёв", color = Color(0xFFAAA9BE), fontSize = 10.sp)
                }
                Switch(
                    checked = appearance.refractionEnabled,
                    onCheckedChange = { onChange(appearance.copy(refractionEnabled = it)) }
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Изменения применяются сразу и сохраняются", color = Color(0xFFAAA9BE), fontSize = 9.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { onChange(GlassAppearance()) }) {
                    Icon(Icons.Default.Refresh, null, modifier = Modifier.size(15.dp))
                    Text("Сбросить", fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun GlassModeChoice(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier
            .height(39.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(
                if (selected) Brush.linearGradient(
                    listOf(Color.White.copy(alpha = 0.2f), Color(0xFFB8A7FF).copy(alpha = 0.15f))
                ) else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
            )
            .border(
                1.dp,
                if (selected) Color.White.copy(alpha = 0.24f) else Color.Transparent,
                RoundedCornerShape(15.dp)
            )
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else Color(0xFFAAA9BE),
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
    // Click target is attached separately so the selection highlight stays visually stable.
        .clickable(onClick = onClick)
}

@Composable
private fun GlassSliderRow(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.BlurOn, null, tint = Color(0xFFB8A7FF), modifier = Modifier.size(15.dp))
            Text(title, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 7.dp).weight(1f))
            Text(valueText, color = Color(0xFF8FE5D5), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range
        )
    }
}
