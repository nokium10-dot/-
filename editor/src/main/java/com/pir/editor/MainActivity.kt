package com.pir.editor

import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay

private val Bg = Color(0xFF080A10)
private val Panel = Color(0xFF151A26)
private val Panel2 = Color(0xFF202638)
private val Accent = Color(0xFF9B8CFF)
private val Muted = Color(0xFF9BA4B8)

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialExpressiveTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFB7A7FF),
                    onPrimary = Color(0xFF21134F),
                    secondary = Color(0xFF78DCCB),
                    tertiary = Color(0xFFFFB86B),
                    background = Bg,
                    surface = Panel
                ),
                motionScheme = MotionScheme.expressive()
            ) {
                Surface(color = Bg) { PIRWorkspace() }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun EditorScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val videoPlayer = remember { ExoPlayer.Builder(context).build() }
    val musicPlayer = remember { ExoPlayer.Builder(context).build() }

    var videoUri by remember { mutableStateOf<Uri?>(null) }
    var musicUri by remember { mutableStateOf<Uri?>(null) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var trimStartMs by remember { mutableLongStateOf(0L) }
    var trimEndMs by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var videoVolume by remember { mutableFloatStateOf(1f) }
    var musicVolume by remember { mutableFloatStateOf(0.75f) }
    var musicOffsetMs by remember { mutableLongStateOf(0L) }
    var repeatClip by remember { mutableStateOf(false) }
    var preset by remember { mutableStateOf("Clean") }
    var bpmText by remember { mutableStateOf("120") }
    var tapTimes by remember { mutableStateOf(listOf<Long>()) }
    var beatMarkers by remember { mutableStateOf(listOf<Long>()) }
    var status by remember { mutableStateOf("Импортируй видео, затем добавь свой аудиотрек") }
    var exporting by remember { mutableStateOf(false) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var workspaceMode by remember { mutableStateOf("Монтаж") }

    DisposableEffect(Unit) {
        onDispose {
            videoPlayer.release()
            musicPlayer.release()
        }
    }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            videoUri = uri
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) { }
            videoPlayer.setMediaItem(MediaItem.fromUri(uri))
            videoPlayer.prepare()
            videoPlayer.playWhenReady = false
            playing = false
            trimStartMs = 0L
            trimEndMs = 0L
            beatMarkers = emptyList()
            status = "Видео добавлено"
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            musicUri = uri
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) { }
            musicPlayer.setMediaItem(MediaItem.fromUri(uri))
            musicPlayer.prepare()
            musicPlayer.playWhenReady = false
            musicPlayer.volume = musicVolume
            status = "Музыка добавлена. Она будет играть вместе с видео в предпросмотре."
        }
    }

    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { destination ->
        val source = videoUri
        if (destination != null && source != null) {
            exporting = true
            status = "Подготовка экспорта…"
            val tempFile = File(context.cacheDir, "pir-editor-${System.currentTimeMillis()}.mp4")
            val start = trimStartMs.coerceAtLeast(0L)
            val end = if (trimEndMs > start) trimEndMs else durationMs
            val clipped = MediaItem.Builder()
                .setUri(source)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(start)
                        .setEndPositionMs(end.coerceAtLeast(start + 500L))
                        .build()
                )
                .build()
            val listener = object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    try {
                        val output = context.contentResolver.openOutputStream(destination)
                            ?: throw IllegalStateException("Не удалось открыть файл назначения")
                        output.use { stream ->
                            tempFile.inputStream().use { input -> input.copyTo(stream) }
                        }
                        status = "Экспорт завершён. Видео сохранено."
                    } catch (error: Exception) {
                        status = "Ошибка сохранения: ${error.message ?: "неизвестная ошибка"}"
                    } finally {
                        tempFile.delete()
                        exporting = false
                    }
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    tempFile.delete()
                    exporting = false
                    status = "Ошибка экспорта: ${exportException.message ?: "проверь формат исходного видео"}"
                }
            }
            try {
                val transformer = Transformer.Builder(context).addListener(listener).build()
                transformer.start(EditedMediaItem.Builder(clipped).build(), tempFile.absolutePath)
            } catch (error: Exception) {
                tempFile.delete()
                exporting = false
                status = "Не удалось запустить экспорт: ${error.message ?: "ошибка"}"
            }
        }
    }

    LaunchedEffect(videoUri, musicUri, trimStartMs, trimEndMs, musicOffsetMs, repeatClip) {
        if (videoUri != null) {
            while (true) {
                val actualDuration = videoPlayer.duration
                if (actualDuration > 0L) {
                    durationMs = actualDuration
                    if (trimEndMs == 0L || trimEndMs > actualDuration) trimEndMs = actualDuration
                    if (videoPlayer.currentPosition < trimStartMs && videoPlayer.isPlaying) {
                        videoPlayer.seekTo(trimStartMs)
                    }
                    if (videoPlayer.currentPosition >= trimEndMs && videoPlayer.isPlaying) {
                        if (repeatClip) videoPlayer.seekTo(trimStartMs) else {
                            videoPlayer.pause()
                            musicPlayer.pause()
                            playing = false
                            videoPlayer.seekTo(trimStartMs)
                        }
                    }
                }
                currentPositionMs = videoPlayer.currentPosition.coerceAtLeast(0L)

                val musicPosition = videoPlayer.currentPosition - musicOffsetMs
                if (videoPlayer.isPlaying && musicUri != null && musicPosition >= 0L) {
                    if (!musicPlayer.isPlaying) musicPlayer.play()
                    if (abs(musicPlayer.currentPosition - musicPosition) > 450L) {
                        musicPlayer.seekTo(musicPosition)
                    }
                } else {
                    musicPlayer.pause()
                }
                delay(180L)
            }
        }
    }

    LaunchedEffect(videoVolume) { videoPlayer.volume = videoVolume }
    LaunchedEffect(musicVolume) { musicPlayer.volume = musicVolume }
    LaunchedEffect(speed) { videoPlayer.setPlaybackSpeed(speed) }

    val presets = listOf(
        "Clean", "Glow", "Flash", "Blur", "RGB", "Shake",
        "Zoom", "Velocity", "VHS", "Glitch", "Spin", "Fade",
        "Crossfade", "Whip", "Light Leak", "Film"
    )
    val previewScale = when (preset) {
        "Zoom" -> 1.12f
        "Shake" -> 1.025f
        "Spin" -> 1.06f
        else -> 1f
    }
    val previewRotation = when (preset) {
        "Spin" -> 2.5f
        "Whip" -> 1.5f
        else -> 0f
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("PIR EDITOR", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Black)
                Text("EXPRESSIVE VIDEO STUDIO", color = Muted, fontSize = 9.sp, letterSpacing = 1.4.sp)
            }
            Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(50)) {
                Text("2.1", color = MaterialTheme.colorScheme.onTertiaryContainer, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("Монтаж", "Музыка", "Эффекты", "Текст").forEach { mode ->
                ToggleButton(
                    checked = workspaceMode == mode,
                    onCheckedChange = { checked -> if (checked) workspaceMode = mode },
                    buttonSize = ToggleButtonSize.Small,
                    icon = {
                        Icon(
                            when (mode) {
                                "Монтаж" -> Icons.Default.Movie
                                "Музыка" -> Icons.Default.MusicNote
                                "Эффекты" -> Icons.Default.AutoAwesome
                                else -> Icons.Default.TextFields
                            },
                            contentDescription = null
                        )
                    }
                ) {
                    Text(mode)
                }
            }
        }

        // Preview monitor
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Color.Black)
                .padding(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(205.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF0D111B)),
                contentAlignment = Alignment.Center
            ) {
                if (videoUri != null) {
                    AndroidView(
                        factory = { viewContext ->
                            PlayerView(viewContext).apply {
                                player = videoPlayer
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoom * previewScale
                                scaleY = zoom * previewScale
                                rotationZ = previewRotation
                            }
                    )
                    if (preset == "Flash") {
                        Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.08f)))
                    }
                    if (preset == "VHS" || preset == "Glitch" || preset == "RGB") {
                        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                            repeat(8) {
                                Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.10f)))
                            }
                        }
                    }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Movie, null, tint = Accent, modifier = Modifier.size(44.dp))
                        Text("ПРЕДПРОСМОТР", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("Добавь клип, чтобы начать", color = Muted, fontSize = 11.sp)
                    }
                }
                HorizontalFloatingToolbar(
                    expanded = true,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                    content = {
                        IconButton(
                            onClick = {
                                if (videoUri != null) {
                                    videoPlayer.seekTo((videoPlayer.currentPosition - 5000L).coerceAtLeast(trimStartMs))
                                }
                            }
                        ) { Icon(Icons.Default.Replay5, contentDescription = "Назад на 5 секунд") }
                        IconButton(
                            onClick = {
                                if (videoPlayer.isPlaying) {
                                    videoPlayer.pause()
                                    musicPlayer.pause()
                                    playing = false
                                } else if (videoUri != null) {
                                    if (videoPlayer.currentPosition < trimStartMs || videoPlayer.currentPosition >= trimEndMs) {
                                        videoPlayer.seekTo(trimStartMs)
                                    }
                                    videoPlayer.play()
                                    playing = true
                                }
                            }
                        ) {
                            Icon(
                                if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (playing) "Пауза" else "Воспроизвести"
                            )
                        }
                        IconButton(
                            onClick = {
                                if (videoUri != null) {
                                    videoPlayer.seekTo((videoPlayer.currentPosition + 5000L).coerceAtMost(trimEndMs))
                                }
                            }
                        ) { Icon(Icons.Default.Forward5, contentDescription = "Вперёд на 5 секунд") }
                    }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(formatTime(currentPositionMs), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Text(formatTime(durationMs), color = Muted, fontSize = 11.sp)
            }
            LinearWavyProgressIndicator(
                progress = {
                    if (durationMs <= 0L) 0f
                    else (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
            )
        }

        Text(status, color = Muted, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { videoPicker.launch(arrayOf("video/*")) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(13.dp)
            ) {
                Icon(Icons.Default.VideoLibrary, null)
                Spacer(Modifier.width(6.dp))
                Text(if (videoUri == null) "Добавить видео" else "Заменить видео")
            }
            OutlinedButton(
                onClick = { audioPicker.launch(arrayOf("audio/*")) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(13.dp)
            ) {
                Icon(Icons.Default.MusicNote, null)
                Spacer(Modifier.width(5.dp))
                Text(if (musicUri == null) "Моя музыка" else "Заменить трек")
            }
        }

        // Timeline and trim
        SectionCard("МОНТАЖНАЯ ЛИНИЯ", "Клип, обрезка и точные позиции") {
            if (durationMs > 0L) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Начало  ${formatTime(trimStartMs)}", color = Color.White, fontSize = 11.sp)
                    Text("Конец  ${formatTime(trimEndMs)}", color = Color.White, fontSize = 11.sp)
                }
                Text("Точка начала", color = Muted, fontSize = 10.sp)
                Slider(
                    value = trimStartMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                    onValueChange = {
                        trimStartMs = it.toLong().coerceAtMost((trimEndMs - 500L).coerceAtLeast(0L))
                        videoPlayer.seekTo(trimStartMs)
                    },
                    valueRange = 0f..durationMs.toFloat()
                )
                Text("Точка окончания", color = Muted, fontSize = 10.sp)
                val endMin = (trimStartMs + 500L).coerceAtMost(durationMs).toFloat()
                Slider(
                    value = trimEndMs.toFloat().coerceIn(endMin, durationMs.toFloat()),
                    onValueChange = { trimEndMs = it.toLong().coerceAtLeast(trimStartMs + 500L).coerceAtMost(durationMs) },
                    valueRange = endMin..durationMs.toFloat()
                )
            } else {
                Text("Добавь видео, чтобы появилась шкала обрезки.", color = Muted, fontSize = 11.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = repeatClip, onCheckedChange = { repeatClip = it })
                Text("Зациклить выделенный фрагмент", color = Color.White, fontSize = 11.sp)
            }
        }

        // Playback speed and framing
        SectionCard("СКОРОСТЬ И КАДРИРОВАНИЕ", "Растяжение времени и масштаб предпросмотра") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${String.format(Locale.US, "%.2f", speed)}×", color = Accent, modifier = Modifier.width(58.dp), fontWeight = FontWeight.Bold)
                Slider(value = speed, onValueChange = { speed = it }, valueRange = 0.25f..3f)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f).forEach { value ->
                    AssistChip(onClick = { speed = value }, label = { Text("${value}×") })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("ZOOM ${String.format(Locale.US, "%.1f", zoom)}×", color = Muted, modifier = Modifier.width(90.dp), fontSize = 10.sp)
                Slider(value = zoom, onValueChange = { zoom = it }, valueRange = 1f..2f)
            }
        }

        // Audio mixing controls
        SectionCard("АУДИОДОРОЖКИ", "Импорт музыки, смещение и громкость") {
            Text(if (musicUri == null) "Музыкальный трек не добавлен" else "Музыка подключена к предпросмотру", color = if (musicUri == null) Muted else Color(0xFF42D6C8), fontSize = 11.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Видео", color = Color.White, modifier = Modifier.width(62.dp), fontSize = 11.sp)
                Slider(value = videoVolume, onValueChange = { videoVolume = it }, valueRange = 0f..1f)
                Text("${(videoVolume * 100).toInt()}%", color = Muted, modifier = Modifier.width(42.dp), fontSize = 10.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Музыка", color = Color.White, modifier = Modifier.width(62.dp), fontSize = 11.sp)
                Slider(value = musicVolume, onValueChange = { musicVolume = it }, valueRange = 0f..1f)
                Text("${(musicVolume * 100).toInt()}%", color = Muted, modifier = Modifier.width(42.dp), fontSize = 10.sp)
            }
            Text("Смещение трека: ${String.format(Locale.US, "%.1f", musicOffsetMs / 1000f)} c", color = Muted, fontSize = 10.sp)
            Slider(
                value = musicOffsetMs.toFloat(),
                onValueChange = { musicOffsetMs = it.toLong() },
                valueRange = 0f..15000f
            )
            Text("Музыкальная дорожка синхронизируется с видео во время предпросмотра.", color = Muted, fontSize = 10.sp)
        }

        // Beat tools
        SectionCard("БИТЫ И РИТМ", "Ручная разметка, Tap Tempo и сетка BPM") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = bpmText,
                    onValueChange = { value -> bpmText = value.filter { it.isDigit() || it == '.' }.take(6) },
                    label = { Text("BPM") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                )
                Button(
                    onClick = {
                        val now = SystemClock.elapsedRealtime()
                        val next = (tapTimes + now).takeLast(6)
                        tapTimes = next
                        if (next.size >= 2) {
                            val gaps = next.zipWithNext { a, b -> b - a }.filter { it > 0L }
                            if (gaps.isNotEmpty()) {
                                val average = gaps.average()
                                bpmText = String.format(Locale.US, "%.1f", 60000.0 / average)
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) { Text("TAP TEMPO") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        beatMarkers = (beatMarkers + videoPlayer.currentPosition).distinct().sorted()
                        status = "Маркер добавлен на ${formatTime(videoPlayer.currentPosition)}"
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("+ БИТ") }
                OutlinedButton(
                    onClick = {
                        val bpm = bpmText.toFloatOrNull()?.coerceIn(30f, 300f) ?: 120f
                        val step = (60000f / bpm).toLong().coerceAtLeast(1L)
                        val end = durationMs.takeIf { it > 0L } ?: 60000L
                        beatMarkers = generateSequence(0L) { it + step }
                            .takeWhile { it <= end }
                            .take(500)
                            .toList()
                        status = "Создана ритм-сетка: ${bpm.toInt()} BPM"
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("СЕТКА BPM") }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("${beatMarkers.size} маркеров", color = Accent, fontSize = 11.sp)
                TextButton(onClick = { beatMarkers = emptyList() }) { Text("Очистить") }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                beatMarkers.forEachIndexed { index, marker ->
                    AssistChip(
                        onClick = { videoPlayer.seekTo(marker.coerceIn(0L, durationMs.coerceAtLeast(marker))) },
                        label = { Text("${index + 1} · ${formatTime(marker)}") }
                    )
                }
            }
        }

        // Preset library
        SectionCard("ПРЕСЕТЫ И ПЕРЕХОДЫ", "Профили предпросмотра и монтажные идеи") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                items(presets) { item ->
                    FilterChip(
                        selected = preset == item,
                        onClick = { preset = item },
                        label = { Text(item) }
                    )
                }
            }
            Text("Выбран режим: $workspaceMode · пресет: $preset", color = Accent, fontSize = 11.sp)
            Text(
                "Профили Zoom / Spin / Shake меняют кадр предпросмотра. Остальные названия — наборы для будущих эффектов и переходов; они пока не являются полноценными GPU-фильтрами.",
                color = Muted,
                fontSize = 10.sp
            )
        }

        // Export
        SectionCard("ЭКСПОРТ", "Сохранение выделенного фрагмента в MP4") {
            Button(
                onClick = { exportPicker.launch("PIR-Editor-Export.mp4") },
                enabled = videoUri != null && durationMs > 0L && !exporting,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(13.dp)
            ) {
                if (exporting) {
                    CircularProgressIndicator(modifier = Modifier.size(17.dp), strokeWidth = 2.dp, color = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text("Экспорт…")
                } else {
                    Icon(Icons.Default.FileDownload, null)
                    Spacer(Modifier.width(7.dp))
                    Text("ЭКСПОРТИРОВАТЬ MP4")
                }
            }
            Text(
                "Экспорт сохраняет обрезанный исходный клип с исходной аудиодорожкой. Добавленная музыка сейчас смешивается в предпросмотре, но пока не встраивается в итоговый MP4; скорость также пока применяется к предпросмотру.",
                color = Muted,
                fontSize = 10.sp
            )
        }

        Text(
            "PIR EDITOR · Android · Media3",
            color = Color(0xFF586176),
            fontSize = 9.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
    }
}

@Composable
private fun SectionCard(
    title: String,
    subtitle: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(17.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
            Text(subtitle, color = Muted, fontSize = 10.sp)
            content()
        }
    }
}

private fun formatTime(valueMs: Long): String {
    val total = (valueMs / 1000L).coerceAtLeast(0L)
    val minutes = total / 60L
    val seconds = total % 60L
    val millis = (valueMs % 1000L).coerceAtLeast(0L) / 100L
    return String.format(Locale.US, "%02d:%02d.%d", minutes, seconds, millis)
}
