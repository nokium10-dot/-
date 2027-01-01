package ru.pirtech.m4atomp3

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.work.WorkInfo

private val MediaAccent = Color(0xFF8FE5D5)
private val MediaViolet = Color(0xFFB8A7FF)
private val MediaMuted = Color(0xFFAAA9BE)

@Composable
internal fun VideoToMp3Screen(
    videoCount: Int,
    pendingCount: Int,
    running: Boolean,
    progressPercent: Int,
    onAdd: () -> Unit,
    onConvert: () -> Unit,
    onOpenQueue: () -> Unit
) {
    val safeProgress = progressPercent.coerceIn(0, 100)
    val animatedProgress by animateFloatAsState(
        targetValue = safeProgress / 100f,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 90f),
        label = "videoToMp3Progress"
    )
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("VIDEO AUDIO EXTRACTOR", color = MediaAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.7.sp)
            Text("MP4 / AVI → MP3", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
            Text("Формат каждого выбранного файла определяется автоматически.", color = MediaMuted, fontSize = 12.sp)
        }
        Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = Color(0xCC29243F)), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(19.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(50.dp).clip(RoundedCornerShape(17.dp)).background(MediaViolet.copy(alpha = 0.17f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.VideoFile, null, tint = MediaViolet, modifier = Modifier.size(28.dp))
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text("Видео в общей очереди", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text("$videoCount файлов · $pendingCount ожидают", color = MediaMuted, fontSize = 11.sp)
                    }
                }
                Text("Можно выбрать MP4 и AVI одновременно. Приложение определит контейнер автоматически, извлечёт аудиодорожку и сохранит MP3.", color = MediaMuted, fontSize = 11.sp)
                if (running) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("ИЗВЛЕЧЕНИЕ АУДИО", color = MediaMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Text("$safeProgress%", color = MediaAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    LinearWavyProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier.fillMaxWidth().height(27.dp),
                        color = MediaAccent,
                        trackColor = Color.White.copy(alpha = 0.12f),
                        wavelength = 28.dp
                    )
                }
                Button(onClick = onAdd, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(19.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MediaViolet, contentColor = Color(0xFF10101B))) {
                    Icon(Icons.Default.FolderOpen, null, modifier = Modifier.size(19.dp))
                    Text("  Выбрать MP4 / AVI", fontWeight = FontWeight.Bold)
                }
                Button(onClick = onConvert, enabled = pendingCount > 0 && !running,
                    modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(19.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MediaAccent, contentColor = Color(0xFF10101B))) {
                    Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(20.dp))
                    Text(if (running) "  Обработка выполняется" else "  Извлечь аудио в MP3", fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = onOpenQueue, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("Открыть общую очередь", color = MediaViolet, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Card(shape = RoundedCornerShape(23.dp), colors = CardDefaults.cardColors(containerColor = Color(0xB91C2030)), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AutoAwesome, null, tint = MediaAccent)
                Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Один конвертер для двух форматов", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("MP4 и AVI обрабатываются одинаково: видео не перекодируется, исходник остаётся нетронутым.", color = MediaMuted, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
internal fun OnlineVideoDownloadScreen(
    workInfo: WorkInfo?,
    onStart: (String, String) -> Unit,
    onCancel: () -> Unit
) {
    var url by rememberSaveable { mutableStateOf("") }
    var selectedFormat by rememberSaveable { mutableStateOf("mp4") }
    val state = workInfo?.state
    val isRunning = state != null && !state.isFinished
    val phase = workInfo?.progress?.getString("phase").orEmpty()
    val selectedWorkFormat = workInfo?.progress?.getString("format").orEmpty().ifBlank { selectedFormat }
    val formatLabel = if (selectedWorkFormat.equals("mp4", true)) "MP4" else "AVI"
    val detectedPlatform = remember(url) { runCatching { OnlineVideoLinkPolicy.normalize(url).platform.displayName }.getOrNull() }
    val platformProgress = workInfo?.progress?.getString("platform").orEmpty()
    val progress = workInfo?.progress?.getInt("progress", 0)?.coerceIn(0, 100) ?: 0
    val downloadProgress = workInfo?.progress?.getInt("download_progress", if (phase == "convert" || phase == "publish") 100 else progress)?.coerceIn(0, 100) ?: 0
    val conversionProgress = workInfo?.progress?.getInt("conversion_progress", 0)?.coerceIn(0, 100) ?: 0
    val stageTitle = when (phase) {
        "convert" -> "Перекодирование в AVI"
        "publish" -> "Сохранение " + formatLabel
        else -> "Скачивание видео"
    }
    val speed = workInfo?.progress?.getString("speed").orEmpty()
    val eta = workInfo?.progress?.getString("eta").orEmpty()
    val currentLine = workInfo?.progress?.getString("line").orEmpty()
    val error = workInfo?.outputData?.getString("error").orEmpty()
    val fileName = workInfo?.outputData?.getString("file_name").orEmpty()
    val savedLocation = workInfo?.outputData?.getString("location").orEmpty()
    val animatedProgress by animateFloatAsState(
        targetValue = progress / 100f,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 90f),
        label = "vkDownloadProgress"
    )

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("ONLINE VIDEO DOWNLOADER", color = MediaAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.7.sp)
            Text("VIDEO DOWNLOADER", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
            Text("Скачивание видео в выбранном формате.", color = MediaMuted, fontSize = 12.sp)
        }
        Card(
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xCC29243F)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(19.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(MediaAccent.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Link, null, tint = MediaAccent, modifier = Modifier.size(25.dp))
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text("Ссылка на видео", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("YouTube · Rutube · VK", color = MediaMuted, fontSize = 11.sp)
                    }
                }
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(17.dp),
                    label = { Text("Вставь ссылку на видео") },
                    placeholder = { Text("youtube.com / rutube.ru / vkvideo.ru") }
                )
                Text(
                    detectedPlatform?.let { "ОБНАРУЖЕН СЕРВИС · $it" } ?: "ССЫЛКА БУДЕТ ПРОВЕРЕНА ПЕРЕД СКАЧИВАНИЕМ",
                    color = detectedPlatform?.let { MediaAccent } ?: MediaMuted,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp
                )
                Text("ФОРМАТ ФАЙЛА", color = MediaMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("mp4" to "MP4", "avi" to "AVI").forEach { (value, label) ->
                        val selected = selectedFormat == value
                        Button(
                            onClick = { selectedFormat = value },
                            enabled = !isRunning,
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (selected) MediaAccent else Color(0xFF343147),
                                contentColor = if (selected) Color(0xFF10101B) else Color.White
                            )
                        ) {
                            Text(label, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Button(
                    onClick = { onStart(url.trim(), selectedFormat) },
                    enabled = url.trim().isNotBlank() && !isRunning,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(19.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MediaAccent, contentColor = Color(0xFF10101B))
                ) {
                    Icon(Icons.Default.Download, null, modifier = Modifier.size(20.dp))
                    Text("  Скачать в " + selectedFormat.uppercase(), fontWeight = FontWeight.Bold)
                }
                Text(
                    if (selectedFormat == "avi") "AVI будет перекодирован в MPEG‑4 с MP3-аудио. Процесс перекодирования будет показан отдельно."
                    else "Сохраняется MP4 с наилучшим доступным качеством без перекодирования, когда источник предоставляет MP4-поток.",
                    color = MediaMuted,
                    fontSize = 10.sp
                )
            }
        }

        if (workInfo != null) {
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xC31F2033)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            when {
                                state == WorkInfo.State.SUCCEEDED -> Icons.Default.CheckCircle
                                isRunning -> Icons.Default.Download
                                else -> Icons.Default.Movie
                            },
                            null,
                            tint = if (state == WorkInfo.State.SUCCEEDED) MediaAccent else MediaViolet
                        )
                        Text(
                            when {
                                state == WorkInfo.State.SUCCEEDED -> "Загрузка завершена"
                                state == WorkInfo.State.FAILED -> "Не удалось скачать видео"
                                state == WorkInfo.State.CANCELLED -> "Загрузка отменена"
                                state == WorkInfo.State.ENQUEUED -> "Ожидает загрузки"
                                isRunning -> stageTitle
                                else -> "Последняя задача"
                            },
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 9.dp)
                        )
                    }
                    if (isRunning) {
                        if (platformProgress.isNotBlank()) {
                            Text("Источник · " + platformProgress, color = MediaMuted, fontSize = 10.sp)
                        }
                        if (phase == "convert" || phase == "publish") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("СКАЧИВАНИЕ", color = MediaMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.weight(1f))
                                Text(downloadProgress.toString() + "% · ГОТОВО", color = MediaAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(if (phase == "publish") "СОХРАНЕНИЕ" else "ПЕРЕКОДИРОВАНИЕ " + formatLabel, color = MediaMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.weight(1f))
                                Text((if (phase == "publish") 100 else conversionProgress).toString() + "%", color = MediaAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        } else {
                            Text("СКАЧИВАНИЕ ВИДЕО", color = MediaMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                        LinearWavyProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier.fillMaxWidth().height(30.dp),
                            color = MediaAccent,
                            trackColor = Color.White.copy(alpha = 0.12f),
                            wavelength = 30.dp
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(progress.toString() + "%", color = MediaAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Spacer(Modifier.weight(1f))
                            Text(if (speed.isBlank()) "Скорость рассчитывается…" else speed, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (eta.isNotBlank()) {
                            Text(
                                (if (phase == "convert") "До завершения перекодирования: " else "Осталось примерно ") + eta,
                                color = MediaMuted,
                                fontSize = 11.sp
                            )
                        }
                        if (currentLine.isNotBlank()) Text(currentLine, color = MediaMuted, fontSize = 9.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.End)) {
                            Text("Отменить загрузку", color = Color(0xFFFFB5D2))
                        }
                    }
                    if (state == WorkInfo.State.SUCCEEDED) {
                        Text(
                            if (fileName.isNotBlank()) fileName else "Видео сохранено в Download/Видео.",
                            color = MediaAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (savedLocation.isNotBlank()) Text(savedLocation, color = MediaMuted, fontSize = 10.sp)
                    }
                    if (state == WorkInfo.State.FAILED) {
                        Text(error.ifBlank { "Проверь ссылку и доступность видео." }, color = Color(0xFFFFB5D2), fontSize = 11.sp)
                    }
                }
            }
        }
        Card(
            shape = RoundedCornerShape(23.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xB91C2030)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("Поддерживаемые источники", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(
                    "Работают публичные ссылки YouTube, Rutube и VK. Приватные ролики, платный доступ и DRM не поддерживаются.",
                    color = MediaMuted,
                    fontSize = 11.sp
                )
            }
        }
    }
}
