package ru.pirtech.m4atomp3

import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.io.File

@Composable
internal fun AudioPreviewDialog(item: AudioItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val player = remember(item.id) { MediaPlayer() }
    var prepared by remember(item.id) { mutableStateOf(false) }
    var isPlaying by remember(item.id) { mutableStateOf(false) }
    var durationMs by remember(item.id) { mutableIntStateOf(0) }
    var positionMs by remember(item.id) { mutableIntStateOf(0) }
    var errorMessage by remember(item.id) { mutableStateOf("") }

    DisposableEffect(player, item.id) {
        player.setOnPreparedListener { media ->
            durationMs = media.duration.coerceAtLeast(0)
            prepared = true
            media.start()
            isPlaying = true
        }
        player.setOnCompletionListener { media ->
            positionMs = media.duration.coerceAtLeast(0)
            isPlaying = false
        }
        player.setOnErrorListener { _, what, extra ->
            errorMessage = "Не удалось воспроизвести файл ($what/$extra)."
            isPlaying = false
            true
        }
        runCatching {
            val output = item.output
            val uri = Uri.parse(output)
            when {
                uri.scheme == "content" -> player.setDataSource(context, uri)
                uri.scheme == "file" -> player.setDataSource(uri.path ?: error("Путь к файлу недоступен"))
                output.isNotBlank() -> player.setDataSource(File(output).absolutePath)
                else -> error("Путь к готовому MP3 не сохранён.")
            }
            player.prepareAsync()
        }.onFailure { errorMessage = it.message ?: "Не удалось открыть MP3." }
        onDispose {
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.release() }
        }
    }

    LaunchedEffect(player, prepared) {
        if (prepared) {
            while (isActive) {
                if (runCatching { player.isPlaying }.getOrDefault(false)) {
                    positionMs = runCatching { player.currentPosition }.getOrDefault(positionMs)
                }
                delay(250)
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(27.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF202035)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                Modifier.padding(19.dp),
                verticalArrangement = Arrangement.spacedBy(13.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("ПРОСЛУШИВАНИЕ", color = Color(0xFF8FE5D5), fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Закрыть", tint = Color.White) }
                }
                Text(
                    item.name.substringBeforeLast('.') + ".mp3",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (errorMessage.isNotBlank()) errorMessage else if (!prepared) "Загрузка аудио…" else "Встроенный MP3-плеер",
                    color = if (errorMessage.isNotBlank()) Color(0xFFFFB5D2) else Color(0xFFAAA9BE),
                    fontSize = 11.sp
                )
                Slider(
                    value = positionMs.coerceIn(0, durationMs.coerceAtLeast(1)).toFloat(),
                    onValueChange = { value ->
                        val target = value.toInt().coerceIn(0, durationMs)
                        positionMs = target
                        if (prepared) runCatching { player.seekTo(target) }
                    },
                    valueRange = 0f..durationMs.coerceAtLeast(1).toFloat(),
                    enabled = prepared && errorMessage.isBlank()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatPlayerTime(positionMs), color = Color(0xFFAAA9BE), fontSize = 10.sp)
                    Text(formatPlayerTime(durationMs), color = Color(0xFFAAA9BE), fontSize = 10.sp)
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        enabled = prepared,
                        onClick = {
                            val target = (positionMs - 10_000).coerceAtLeast(0)
                            runCatching { player.seekTo(target) }
                            positionMs = target
                        }
                    ) { Icon(Icons.Default.Replay10, "Назад на 10 секунд", tint = Color.White, modifier = Modifier.size(29.dp)) }
                    IconButton(
                        enabled = prepared,
                        onClick = {
                            runCatching {
                                if (isPlaying) {
                                    player.pause()
                                    isPlaying = false
                                } else {
                                    if (positionMs >= durationMs) player.seekTo(0)
                                    player.start()
                                    isPlaying = true
                                }
                            }.onFailure { errorMessage = it.message ?: "Ошибка воспроизведения." }
                        },
                        modifier = Modifier.size(66.dp)
                    ) {
                        Icon(
                            if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            if (isPlaying) "Пауза" else "Воспроизвести",
                            tint = Color(0xFF8FE5D5),
                            modifier = Modifier.size(39.dp)
                        )
                    }
                    IconButton(
                        enabled = prepared,
                        onClick = {
                            val target = (positionMs + 10_000).coerceAtMost(durationMs)
                            runCatching { player.seekTo(target) }
                            positionMs = target
                        }
                    ) { Icon(Icons.Default.Forward10, "Вперёд на 10 секунд", tint = Color.White, modifier = Modifier.size(29.dp)) }
                }
            }
        }
    }
}

private fun formatPlayerTime(milliseconds: Int): String {
    val seconds = milliseconds.coerceAtLeast(0) / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
