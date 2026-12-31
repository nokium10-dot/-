package ru.pirtech.m4atomp3

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val ReadyAccent = Color(0xFF8FE5D5)
private val ReadyMuted = Color(0xFFAAA9BE)

@Composable
internal fun ReadyScreen(
    items: List<AudioItem>,
    onOpenFolder: (AudioItem) -> Unit,
    onPlay: (AudioItem) -> Unit,
    onRemove: (AudioItem) -> Unit
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Готовые файлы", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                Text("${items.size} MP3 · нажми на файл, чтобы открыть его папку", color = ReadyMuted, fontSize = 11.sp)
            }
            Box(
                Modifier.size(45.dp).clip(CircleShape).background(ReadyAccent.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.CheckCircle, null, tint = ReadyAccent, modifier = Modifier.size(25.dp))
            }
        }
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Default.Headphones, null, tint = ReadyAccent, modifier = Modifier.size(55.dp))
                    Text("Пока нет готовых MP3", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("После конвертации файлы появятся здесь.", color = ReadyMuted, fontSize = 11.sp)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 22.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                items(items, key = { it.id }) { item ->
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xB91E2031)),
                        modifier = Modifier.fillMaxWidth().clickable { onOpenFolder(item) }
                    ) {
                        Row(
                            Modifier.padding(start = 12.dp, end = 7.dp, top = 9.dp, bottom = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(ReadyAccent.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.MusicNote, null, tint = ReadyAccent)
                            }
                            Column(
                                Modifier.weight(1f).padding(horizontal = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(item.name.substringBeforeLast('.') + ".mp3", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Готово · 100% · ${formatReadySize(item.size)}", color = ReadyAccent, fontSize = 10.sp)
                                if (item.output.isNotBlank()) Text(item.output, color = ReadyMuted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { onPlay(item) }) {
                                Icon(Icons.Default.PlayArrow, "Прослушать", tint = ReadyAccent)
                            }
                            IconButton(onClick = { onOpenFolder(item) }) {
                                Icon(Icons.Default.FolderOpen, "Открыть папку", tint = Color(0xFFB8A7FF))
                            }
                            IconButton(onClick = { onRemove(item) }) {
                                Icon(Icons.Default.Delete, "Убрать из списка", tint = ReadyMuted)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatReadySize(bytes: Long): String = when {
    bytes <= 0L -> "размер неизвестен"
    bytes < 1024L * 1024L -> "${bytes / 1024L} КБ"
    else -> String.format(java.util.Locale.US, "%.1f МБ", bytes / 1024.0 / 1024.0)
}
