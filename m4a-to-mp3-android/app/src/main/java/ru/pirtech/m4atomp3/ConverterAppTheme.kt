package ru.pirtech.m4atomp3

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class ConverterAppTheme(
    val id: String,
    val title: String,
    val backgroundColors: List<Color>,
    val glowColor: Color
) {
    VIOLET("violet", "Violet", listOf(Color(0xFF171426), Color(0xFF101724), Color(0xFF1A1428)), Color(0xFFB8A7FF)),
    AMOLED("amoled", "AMOLED", listOf(Color.Black, Color(0xFF050509), Color.Black), Color(0xFF8FE5D5)),
    OCEAN("ocean", "Ocean", listOf(Color(0xFF0B1C32), Color(0xFF071525), Color(0xFF14243B)), Color(0xFF76CFF5)),
    ROSE("rose", "Rose", listOf(Color(0xFF291729), Color(0xFF171321), Color(0xFF321B31)), Color(0xFFFFB5D2));

    companion object {
        fun fromId(id: String?): ConverterAppTheme = values().firstOrNull { it.id == id } ?: VIOLET
    }
}

internal object ConverterAppThemeStore {
    private const val PREFS = "converter_app_theme"
    private const val KEY_THEME = "selected_theme"

    fun load(context: Context): ConverterAppTheme {
        val id = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_THEME, "violet")
        return ConverterAppTheme.fromId(id)
    }

    fun save(context: Context, theme: ConverterAppTheme) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_THEME, theme.id).apply()
    }
}

@Composable
internal fun AppThemeSettings(theme: ConverterAppTheme, onThemeChange: (ConverterAppTheme) -> Unit) {
    Card(
        shape = RoundedCornerShape(25.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xC31F2033)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ColorLens, null, tint = Color(0xFFB8A7FF))
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text("Тема приложения", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text("Выбери общий фон интерфейса", color = Color(0xFFAAA9BE), fontSize = 10.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ConverterAppTheme.values().forEach { option ->
                    val selected = option == theme
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(15.dp))
                            .background(if (selected) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                            .border(
                                if (selected) 1.dp else 0.5.dp,
                                if (selected) Color(0xFFB8A7FF).copy(alpha = 0.8f) else Color.White.copy(alpha = 0.10f),
                                RoundedCornerShape(15.dp)
                            )
                            .clickable { onThemeChange(option) }
                            .padding(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            Modifier.fillMaxWidth().size(35.dp).clip(RoundedCornerShape(10.dp))
                                .background(Brush.linearGradient(option.backgroundColors)),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(Modifier.size(13.dp).clip(CircleShape).background(option.glowColor))
                            if (selected) {
                                Icon(Icons.Default.Check, null, tint = Color.White,
                                    modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).size(12.dp))
                            }
                        }
                        Text(
                            option.title,
                            color = if (selected) Color.White else Color(0xFFAAA9BE),
                            fontSize = 9.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }
            Text("Тема применяется сразу и сохраняется после перезапуска.", color = Color(0xFFAAA9BE), fontSize = 10.sp)
        }
    }
}
