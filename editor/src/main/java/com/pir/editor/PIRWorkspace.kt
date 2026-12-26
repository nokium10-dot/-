@file:OptIn(androidx.media3.common.util.UnstableApi::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.pir.editor

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale
import kotlin.math.min

private val WorkBg = Color(0xFF090B12)
private val WorkPanel = Color(0xFF171B29)
private val WorkPanelAlt = Color(0xFF22283A)
private val WorkMuted = Color(0xFFA8B0C2)
private val WorkAccent = Color(0xFFB7A7FF)
private val FilterPresets = listOf(
    "Clean", "Cinematic", "B&W", "Negative", "Blur", "Soft Focus",
    "Warm", "Cool", "Vivid", "Vintage", "Neon", "High Contrast",
    "Bright", "Sepia Tone", "Mirror", "Rotate 90", "Rotate 180",
    "Zoom", "Film", "Dream"
)
private val TransitionPresets = listOf("Cut", "Crossfade", "Zoom", "Slide", "Spin", "Push", "Rotate")

@Composable
fun PIRWorkspace() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val videoPlayer = remember { ExoPlayer.Builder(context).build() }
    val audioPlayers = remember { mutableStateListOf<ExoPlayer>() }
    var clips by remember { mutableStateOf<List<VideoClip>>(emptyList()) }
    var audioLanes by remember { mutableStateOf<List<AudioLane>>(emptyList()) }
    var selectedClipId by remember { mutableStateOf<String?>(null) }
    var currentPosition by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var bpm by remember { mutableStateOf("120") }
    var beatMarkers by remember { mutableStateOf<List<Long>>(emptyList()) }
    var tapTimes by remember { mutableStateOf<List<Long>>(emptyList()) }
    var caption by remember { mutableStateOf("") }
    var watermark by remember { mutableStateOf("@pirtech") }
    var aspect by remember { mutableStateOf("9:16") }
    var outputHeight by remember { mutableIntStateOf(1920) }
    var workspaceTab by remember { mutableStateOf("Монтаж") }
    var status by remember { mutableStateOf("Добавь клипы, музыку или открой сохранённый проект") }
    var isExporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(0f) }
    var repeatPreview by remember { mutableStateOf(false) }

    val selectedClip = clips.firstOrNull { it.id == selectedClipId } ?: clips.firstOrNull()
    val placements = remember(clips) { makeTimeline(clips) }
    val timelineDuration = placements.lastOrNull()?.endMs ?: 0L

    DisposableEffect(Unit) {
        onDispose {
            videoPlayer.release()
            audioPlayers.forEach { it.release() }
        }
    }

    val clipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            val imported = uris.mapIndexed { index, uri ->
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) { }
                val length = probeDuration(context, uri)
                VideoClip(
                    uri = uri.toString(),
                    name = queryDisplayName(context, uri) ?: "Clip ${clips.size + index + 1}",
                    sourceDurationMs = length.coerceAtLeast(1000L),
                    trimEndMs = length.coerceAtLeast(1000L)
                )
            }
            clips = clips + imported
            selectedClipId = imported.firstOrNull()?.id
            status = "Добавлено клипов: ${imported.size}"
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            val imported = uris.mapIndexed { index, uri ->
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) { }
                AudioLane(
                    uri = uri.toString(),
                    name = queryDisplayName(context, uri) ?: "Audio ${audioLanes.size + index + 1}",
                    loop = false
                )
            }
            audioLanes = audioLanes + imported
            status = "Добавлено аудиодорожек: ${imported.size}"
        }
    }

    val saveProjectPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            try {
                val json = makeProjectJson(clips, audioLanes, beatMarkers, bpm, caption, watermark, aspect, outputHeight)
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(json) }
                status = "Проект сохранён в JSON"
            } catch (error: Exception) {
                status = "Не удалось сохранить проект: ${error.message}"
            }
        }
    }

    val loadProjectPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) { }
            try {
                val json = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalStateException("Файл проекта недоступен")
                val project = parseProjectJson(json)
                clips = project.clips
                audioLanes = project.audioLanes
                beatMarkers = project.beatMarkers
                bpm = project.bpm
                caption = project.caption
                watermark = project.watermark
                aspect = project.aspect
                outputHeight = project.outputHeight
                selectedClipId = project.clips.firstOrNull()?.id
                status = "Проект загружен: ${clips.size} клипов"
            } catch (error: Exception) {
                status = "Ошибка открытия проекта: ${error.message}"
            }
        }
    }

    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { destination ->
        if (destination != null && clips.isNotEmpty()) {
            isExporting = true
            exportProgress = 0f
            status = "Рендер композиции…"
            val temp = File(context.cacheDir, "pir-editor-${System.currentTimeMillis()}.mp4")
            try {
                val composition = buildEditorComposition(
                    context = context,
                    clips = clips,
                    audioLanes = audioLanes,
                    overlayCaption = caption,
                    watermark = watermark,
                    aspect = aspect,
                    outputHeight = outputHeight
                )
                val transformer = Transformer.Builder(context)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            try {
                                context.contentResolver.openOutputStream(destination)?.use { out ->
                                    temp.inputStream().use { input -> input.copyTo(out) }
                                } ?: throw IllegalStateException("Файл назначения не открылся")
                                status = "Готово: финальный MP4 сохранён"
                            } catch (error: Exception) {
                                status = "Ошибка записи файла: ${error.message}"
                            } finally {
                                temp.delete()
                                isExporting = false
                                exportProgress = 1f
                            }
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            temp.delete()
                            isExporting = false
                            status = "Ошибка рендера: ${exportException.message}"
                        }
                    })
                    .build()
                transformer.start(composition, temp.absolutePath)
            } catch (error: Exception) {
                temp.delete()
                isExporting = false
                status = "Не удалось начать рендер: ${error.message}"
            }
        }
    }

    LaunchedEffect(clips.map { "${it.id}:${it.trimStartMs}:${it.trimEndMs}" }) {
        if (clips.isNotEmpty()) {
            val items = clips.map { clip ->
                MediaItem.Builder()
                    .setUri(Uri.parse(clip.uri))
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(clip.safeStart)
                            .setEndPositionMs(clip.safeEnd)
                            .build()
                    )
                    .build()
            }
            videoPlayer.setMediaItems(items)
            videoPlayer.prepare()
            videoPlayer.playWhenReady = false
            duration = clips.sumOf { it.outputDurationMs }
            currentPosition = 0L
        } else {
            videoPlayer.clearMediaItems()
            duration = 0L
        }
    }

    LaunchedEffect(clips.map { it.speed }) {
        selectedClip?.let { videoPlayer.setPlaybackSpeed(it.speed) }
    }

    LaunchedEffect(Unit) {
        while (true) {
            currentPosition = videoPlayer.currentPosition.coerceAtLeast(0L)
            val actualDuration = videoPlayer.duration
            if (actualDuration > 0L) duration = actualDuration
            delay(100L)
        }
    }

    LaunchedEffect(audioLanes) {
        audioPlayers.forEach { it.release() }
        audioPlayers.clear()
        audioLanes.filter { !it.muted }.forEach { lane ->
            val audioPlayer = ExoPlayer.Builder(context).build()
            audioPlayer.setMediaItem(MediaItem.fromUri(Uri.parse(lane.uri)))
            audioPlayer.volume = lane.volume
            audioPlayer.repeatMode = if (lane.loop) androidx.media3.common.Player.REPEAT_MODE_ONE else androidx.media3.common.Player.REPEAT_MODE_OFF
            audioPlayer.prepare()
            audioPlayers += audioPlayer
        }
    }

    LaunchedEffect(videoPlayer.isPlaying, currentPosition, audioLanes) {
        audioPlayers.forEachIndexed { index, player ->
            val lane = audioLanes.filter { !it.muted }.getOrNull(index) ?: return@forEachIndexed
            val wanted = currentPosition - lane.offsetMs
            if (videoPlayer.isPlaying && wanted >= 0L) {
                if (!player.isPlaying) player.play()
                if (kotlin.math.abs(player.currentPosition - wanted) > 500L) player.seekTo(wanted)
            } else {
                player.pause()
            }
        }
    }

    Column(
        Modifier.fillMaxSize().background(WorkBg).systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 13.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("PIR EDITOR", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Black)
                Text("EXPRESSIVE VIDEO WORKSTATION", color = WorkMuted, fontSize = 9.sp, letterSpacing = 1.6.sp)
            }
            Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(50)) {
                Text("2.2", modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onTertiaryContainer, fontWeight = FontWeight.Bold)
            }
        }

        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf("Монтаж", "Музыка", "Эффекты", "Текст", "Ритм", "Экспорт").forEach { tab ->
                ToggleButton(
                    checked = workspaceTab == tab,
                    onCheckedChange = { if (it) workspaceTab = tab },
                    buttonSize = ToggleButtonSize.Small
                ) {
                    Icon(
                        when (tab) {
                            "Монтаж" -> Icons.Default.Movie
                            "Музыка" -> Icons.Default.MusicNote
                            "Эффекты" -> Icons.Default.AutoAwesome
                            "Текст" -> Icons.Default.TextFields
                            "Ритм" -> Icons.Default.GraphicEq
                            else -> Icons.Default.FileDownload
                        },
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(tab)
                }
            }
        }

        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(25.dp)).background(Color.Black).padding(9.dp)) {
            Box(Modifier.fillMaxWidth().height(218.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF0D111B)), contentAlignment = Alignment.Center) {
                if (clips.isNotEmpty()) {
                    AndroidView(
                        factory = { PlayerView(it).apply { player = videoPlayer; useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT } },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Movie, null, tint = WorkAccent, modifier = Modifier.size(50.dp))
                        Text("ПРЕДПРОСМОТР", color = Color.White, fontWeight = FontWeight.Bold)
                        Text("Импортируй первый клип", color = WorkMuted, fontSize = 11.sp)
                    }
                }
                HorizontalFloatingToolbar(
                    expanded = true,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                    content = {
                        IconButton(onClick = { videoPlayer.seekTo((videoPlayer.currentPosition - 5000L).coerceAtLeast(0L)) }) {
                            Icon(Icons.Default.Replay5, "Назад на 5 секунд")
                        }
                        IconButton(onClick = {
                            if (videoPlayer.isPlaying) {
                                videoPlayer.pause()
                                audioPlayers.forEach { it.pause() }
                            } else if (clips.isNotEmpty()) {
                                videoPlayer.play()
                            }
                        }) {
                            Icon(if (videoPlayer.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "Воспроизведение")
                        }
                        IconButton(onClick = { videoPlayer.seekTo(videoPlayer.currentPosition + 5000L) }) {
                            Icon(Icons.Default.Forward5, "Вперёд на 5 секунд")
                        }
                    }
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatEditorTime(currentPosition), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Text(formatEditorTime(duration), color = WorkMuted, fontSize = 11.sp)
            }
            LinearWavyProgressIndicator(
                progress = { if (duration <= 0L) 0f else (currentPosition.toFloat() / duration).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(top = 5.dp)
            )
        }

        Text(status, color = WorkMuted, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = { clipPicker.launch(arrayOf("video/*")) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(17.dp)) {
                Icon(Icons.Default.AddToPhotos, null); Spacer(Modifier.width(6.dp)); Text("Клипы")
            }
            FilledTonalButton(onClick = { audioPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(17.dp)) {
                Icon(Icons.Default.LibraryMusic, null); Spacer(Modifier.width(6.dp)); Text("Музыка")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { loadProjectPicker.launch(arrayOf("application/json", "text/json", "*/*")) }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(5.dp)); Text("Открыть проект")
            }
            OutlinedButton(onClick = { saveProjectPicker.launch("PIR-Editor-Project.json") }, modifier = Modifier.weight(1f), enabled = clips.isNotEmpty()) {
                Icon(Icons.Default.Save, null); Spacer(Modifier.width(5.dp)); Text("Сохранить")
            }
        }

        if (workspaceTab == "Монтаж" || workspaceTab == "Экспорт") {
            WorkspaceCard("МНОГОДОРОЖЕЧНЫЙ ТАЙМЛАЙН", "${clips.size} клипов · ${audioLanes.size} аудиодорожек · ${formatEditorTime(timelineDuration)}") {
                if (clips.isEmpty()) Text("Здесь появятся добавленные клипы.", color = WorkMuted, fontSize = 11.sp)
                clips.forEachIndexed { index, clip ->
                    val active = clip.id == selectedClipId
                    Surface(
                        onClick = {
                            selectedClipId = clip.id
                            videoPlayer.seekTo(clip.safeStart)
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = if (active) MaterialTheme.colorScheme.primaryContainer else WorkPanelAlt
                    ) {
                        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(color = if (active) MaterialTheme.colorScheme.primary else WorkBg, shape = RoundedCornerShape(10.dp)) {
                                Text("${index + 1}", modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp), color = if (active) MaterialTheme.colorScheme.onPrimary else Color.White, fontWeight = FontWeight.Bold)
                            }
                            Column(Modifier.weight(1f).padding(horizontal = 9.dp)) {
                                Text(clip.name, color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text("${formatEditorTime(clip.outputDurationMs)} · ${clip.speed}× · ${clip.preset}", color = WorkMuted, fontSize = 10.sp)
                            }
                            IconButton(onClick = {
                                clips = clips.toMutableList().also { it.removeAll { item -> item.id == clip.id } }
                                if (selectedClipId == clip.id) selectedClipId = clips.firstOrNull()?.id
                            }) { Icon(Icons.Default.DeleteOutline, "Удалить клип", tint = WorkMuted) }
                        }
                    }
                }
                if (selectedClip != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                val index = clips.indexOfFirst { it.id == selectedClip.id }
                                if (index > 0) clips = clips.toMutableList().also {
                                    val item = it.removeAt(index); it.add(index - 1, item)
                                }
                            }, modifier = Modifier.weight(1f)
                        ) { Icon(Icons.Default.ArrowUpward, null); Text("Выше") }
                        OutlinedButton(
                            onClick = {
                                val index = clips.indexOfFirst { it.id == selectedClip.id }
                                if (index in 0 until clips.lastIndex) clips = clips.toMutableList().also {
                                    val item = it.removeAt(index); it.add(index + 1, item)
                                }
                            }, modifier = Modifier.weight(1f)
                        ) { Icon(Icons.Default.ArrowDownward, null); Text("Ниже") }
                    }
                }
            }
            selectedClip?.let { clip ->
                WorkspaceCard("ПАРАМЕТРЫ КЛИПА", "Обрезка, скорость, кадр и переход к следующему") {
                    Text("Скорость  ${String.format(Locale.US, "%.2f", clip.speed)}×", color = Color.White, fontSize = 12.sp)
                    Slider(value = clip.speed, onValueChange = { v -> updateClip(clips, clip.id) { copy(speed = v) }.also { clips = it } }, valueRange = 0.25f..3f)
                    Text("Начало  ${formatEditorTime(clip.trimStartMs)}", color = WorkMuted, fontSize = 10.sp)
                    Slider(value = clip.trimStartMs.toFloat().coerceIn(0f, clip.sourceDurationMs.toFloat()), onValueChange = { v -> clips = updateClip(clips, clip.id) { copy(trimStartMs = v.toLong().coerceAtMost(trimEndMs - 250L)) } }, valueRange = 0f..clip.sourceDurationMs.toFloat())
                    Text("Конец  ${formatEditorTime(clip.trimEndMs)}", color = WorkMuted, fontSize = 10.sp)
                    Slider(value = clip.trimEndMs.toFloat().coerceIn(clip.trimStartMs.toFloat() + 250f, clip.sourceDurationMs.toFloat()), onValueChange = { v -> clips = updateClip(clips, clip.id) { copy(trimEndMs = v.toLong().coerceAtLeast(trimStartMs + 250L).coerceAtMost(sourceDurationMs)) } }, valueRange = (clip.trimStartMs + 250L).coerceAtMost(clip.sourceDurationMs).toFloat()..clip.sourceDurationMs.toFloat())
                    Text("Масштаб  ${String.format(Locale.US, "%.2f", clip.zoom)}×", color = WorkMuted, fontSize = 10.sp)
                    Slider(value = clip.zoom, onValueChange = { v -> clips = updateClip(clips, clip.id) { copy(zoom = v) } }, valueRange = 0.5f..2.5f)
                    Text("Поворот  ${clip.rotation.toInt()}°", color = WorkMuted, fontSize = 10.sp)
                    Slider(value = clip.rotation, onValueChange = { v -> clips = updateClip(clips, clip.id) { copy(rotation = v) } }, valueRange = -180f..180f)
                    Text("Громкость исходного клипа  ${(clip.volume * 100).toInt()}%", color = WorkMuted, fontSize = 10.sp)
                    Slider(value = clip.volume, onValueChange = { v -> clips = updateClip(clips, clip.id) { copy(volume = v) } }, valueRange = 0f..1f)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = clip.muted, onCheckedChange = { v -> clips = updateClip(clips, clip.id) { copy(muted = v) } })
                        Text("Отключить звук клипа", color = Color.White, fontSize = 11.sp)
                    }
                    ExpressiveChoiceRow("Фильтр", FilterPresets, clip.preset) { v -> clips = updateClip(clips, clip.id) { copy(preset = v) } }
                    ExpressiveChoiceRow("Переход после клипа", TransitionPresets, clip.transitionAfter) { v -> clips = updateClip(clips, clip.id) { copy(transitionAfter = v) } }
                    Text("Длительность перехода  ${clip.transitionMs} мс", color = WorkMuted, fontSize = 10.sp)
                    Slider(value = clip.transitionMs.toFloat(), onValueChange = { v -> clips = updateClip(clips, clip.id) { copy(transitionMs = v.toLong()) } }, valueRange = 100f..1600f)
                }
            }
        }

        if (workspaceTab == "Музыка" || workspaceTab == "Экспорт") {
            WorkspaceCard("АУДИОДОРОЖКИ", "Каждый трек можно смещать, микшировать, зациклить и затухать") {
                if (audioLanes.isEmpty()) Text("Добавь MP3, WAV, M4A или другой поддерживаемый аудиофайл.", color = WorkMuted, fontSize = 11.sp)
                audioLanes.forEach { lane ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(WorkPanelAlt).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AudioFile, null, tint = WorkAccent)
                            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                                Text(lane.name, color = Color.White, maxLines = 1, fontWeight = FontWeight.SemiBold)
                                Text("Старт: ${formatEditorTime(lane.offsetMs)}", color = WorkMuted, fontSize = 10.sp)
                            }
                            IconButton(onClick = { audioLanes = audioLanes.filterNot { it.id == lane.id } }) {
                                Icon(Icons.Default.Close, "Удалить дорожку", tint = WorkMuted)
                            }
                        }
                        Text("Громкость  ${(lane.volume * 100).toInt()}%", color = WorkMuted, fontSize = 10.sp)
                        Slider(value = lane.volume, onValueChange = { v -> audioLanes = updateAudio(audioLanes, lane.id) { copy(volume = v) } }, valueRange = 0f..1f)
                        Text("Смещение  ${(lane.offsetMs / 1000f).let { String.format(Locale.US, "%.1f", it) }} с", color = WorkMuted, fontSize = 10.sp)
                        Slider(value = lane.offsetMs.toFloat().coerceIn(0f, 60000f), onValueChange = { v -> audioLanes = updateAudio(audioLanes, lane.id) { copy(offsetMs = v.toLong()) } }, valueRange = 0f..60000f)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = lane.loop, onCheckedChange = { v -> audioLanes = updateAudio(audioLanes, lane.id) { copy(loop = v) } })
                            Text("Повторять", color = Color.White, fontSize = 11.sp)
                            Spacer(Modifier.width(10.dp))
                            Checkbox(checked = lane.muted, onCheckedChange = { v -> audioLanes = updateAudio(audioLanes, lane.id) { copy(muted = v) } })
                            Text("Mute", color = Color.White, fontSize = 11.sp)
                        }
                        Text("Fade in  ${lane.fadeInMs} мс", color = WorkMuted, fontSize = 10.sp)
                        Slider(value = lane.fadeInMs.toFloat(), onValueChange = { v -> audioLanes = updateAudio(audioLanes, lane.id) { copy(fadeInMs = v.toLong()) } }, valueRange = 0f..5000f)
                        Text("Fade out  ${lane.fadeOutMs} мс", color = WorkMuted, fontSize = 10.sp)
                        Slider(value = lane.fadeOutMs.toFloat(), onValueChange = { v -> audioLanes = updateAudio(audioLanes, lane.id) { copy(fadeOutMs = v.toLong()) } }, valueRange = 0f..5000f)
                    }
                }
                FilledTonalButton(onClick = { audioPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Добавить аудиодорожки")
                }
            }
        }

        if (workspaceTab == "Эффекты") {
            WorkspaceCard("БИБЛИОТЕКА ФИЛЬТРОВ", "Реальные фильтры применяются во время MP4-рендера") {
                selectedClip?.let { clip ->
                    Text("Выбран клип: ${clip.name}", color = Color.White, fontSize = 11.sp)
                    LazyColumn(Modifier.heightIn(max = 230.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(FilterPresets) { item ->
                            FilterChip(selected = clip.preset == item, onClick = {
                                clips = updateClip(clips, clip.id) { copy(preset = item) }
                            }, label = { Text(item) })
                        }
                    }
                    Text("Яркость  ${String.format(Locale.US, "%.2f", clip.brightness)}", color = WorkMuted, fontSize = 10.sp)
                    Slider(value = clip.brightness, onValueChange = { v -> clips = updateClip(clips, clip.id) { copy(brightness = v) } }, valueRange = -0.5f..0.5f)
                    Text("Контраст  ${String.format(Locale.US, "%.2f", clip.contrast)}", color = WorkMuted, fontSize = 10.sp)
                    Slider(value = clip.contrast, onValueChange = { v -> clips = updateClip(clips, clip.id) { copy(contrast = v) } }, valueRange = -0.5f..0.5f)
                    Text("Насыщенность  ${clip.saturation.toInt()}", color = WorkMuted, fontSize = 10.sp)
                    Slider(value = clip.saturation, onValueChange = { v -> clips = updateClip(clips, clip.id) { copy(saturation = v) } }, valueRange = -100f..100f)
                } ?: Text("Сначала добавь видеоклип.", color = WorkMuted)
            }
        }

        if (workspaceTab == "Текст" || workspaceTab == "Экспорт") {
            WorkspaceCard("ТЕКСТ И ВОДЯНОЙ ЗНАК", "Титр и watermark будут наложены на весь финальный ролик") {
                OutlinedTextField(value = caption, onValueChange = { caption = it }, label = { Text("Текст / заголовок") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp))
                OutlinedTextField(value = watermark, onValueChange = { watermark = it }, label = { Text("Водяной знак") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp))
            }
        }

        if (workspaceTab == "Ритм" || workspaceTab == "Экспорт") {
            WorkspaceCard("БИТЫ И TAP TEMPO", "Маркируй точные удары и создавай ритм-сетку для монтажа") {
                OutlinedTextField(value = bpm, onValueChange = { bpm = it.filter { ch -> ch.isDigit() || ch == '.' }.take(6) }, label = { Text("BPM") }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Button(onClick = {
                        val now = SystemClock.elapsedRealtime()
                        val next = (tapTimes + now).takeLast(6)
                        tapTimes = next
                        if (next.size >= 2) {
                            val gaps = next.zipWithNext { a, b -> b - a }.filter { it > 0L }
                            if (gaps.isNotEmpty()) bpm = String.format(Locale.US, "%.1f", 60000.0 / gaps.average())
                        }
                    }, modifier = Modifier.weight(1f)) { Text("TAP TEMPO") }
                    OutlinedButton(onClick = {
                        beatMarkers = (beatMarkers + currentPosition).distinct().sorted()
                        status = "Маркер на ${formatEditorTime(currentPosition)}"
                    }, modifier = Modifier.weight(1f)) { Text("+ БИТ") }
                }
                OutlinedButton(onClick = {
                    val value = bpm.toFloatOrNull()?.coerceIn(30f, 300f) ?: 120f
                    val step = (60000f / value).toLong().coerceAtLeast(1L)
                    beatMarkers = generateSequence(0L) { it + step }.takeWhile { it <= timelineDuration }.take(1000).toList()
                    status = "Сетка ${value.toInt()} BPM: ${beatMarkers.size} ударов"
                }, modifier = Modifier.fillMaxWidth()) { Text("СОЗДАТЬ СЕТКУ BPM") }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${beatMarkers.size} битов", color = WorkAccent, fontSize = 11.sp)
                    TextButton(onClick = { beatMarkers = emptyList() }) { Text("Очистить") }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    beatMarkers.forEachIndexed { index, marker ->
                        AssistChip(onClick = { videoPlayer.seekTo(marker) }, label = { Text("${index + 1} · ${formatEditorTime(marker)}") })
                    }
                }
            }
        }

        if (workspaceTab == "Экспорт") {
            WorkspaceCard("ПАРАМЕТРЫ ЭКСПОРТА", "Рендер реальной композиции: клипы, музыка, эффекты, титры и переходы") {
                ExpressiveChoiceRow("Формат", listOf("9:16", "16:9", "1:1"), aspect) { aspect = it }
                ExpressiveChoiceRow("Разрешение", listOf("720", "1080", "1440", "2160"), outputHeight.toString()) { outputHeight = it.toInt() }
                Button(
                    onClick = { exportPicker.launch("PIR-Editor-Export.mp4") },
                    enabled = clips.isNotEmpty() && !isExporting,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    if (isExporting) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(9.dp))
                        Text("РЕНДЕР…")
                    } else {
                        Icon(Icons.Default.MovieFilter, null)
                        Spacer(Modifier.width(8.dp))
                        Text("ЭКСПОРТИРОВАТЬ MP4")
                    }
                }
                if (isExporting) LinearWavyProgressIndicator(progress = { exportProgress }, modifier = Modifier.fillMaxWidth())
                Text("Все выбранные клипы, transitions, фильтры, титры, водяной знак и аудиодорожки передаются в Media3 Transformer для итогового рендера.", color = WorkMuted, fontSize = 10.sp)
            }
        }

        HorizontalFloatingToolbar(
            expanded = true,
            modifier = Modifier.fillMaxWidth(),
            content = {
                IconButton(onClick = { clipPicker.launch(arrayOf("video/*")) }) { Icon(Icons.Default.Add, "Добавить клип") }
                IconButton(onClick = { saveProjectPicker.launch("PIR-Editor-Project.json") }, enabled = clips.isNotEmpty()) { Icon(Icons.Default.Save, "Сохранить проект") }
                IconButton(onClick = { exportPicker.launch("PIR-Editor-Export.mp4") }, enabled = clips.isNotEmpty() && !isExporting) { Icon(Icons.Default.FileDownload, "Экспорт") }
            }
        )
        Text("PIR EDITOR · Kotlin · Media3 Transformer · Material 3 Expressive", color = Color(0xFF657087), fontSize = 9.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable
private fun WorkspaceCard(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = WorkPanel),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 0.9.sp)
            Text(subtitle, color = WorkMuted, fontSize = 10.sp)
            content()
        }
    }
}

@Composable
private fun ExpressiveChoiceRow(title: String, choices: List<String>, selected: String, onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, color = WorkMuted, fontSize = 10.sp)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            choices.forEach { choice ->
                FilterChip(selected = selected == choice, onClick = { onSelect(choice) }, label = { Text(choice) })
            }
        }
    }
}

private fun updateClip(clips: List<VideoClip>, id: String, update: VideoClip.() -> VideoClip): List<VideoClip> =
    clips.map { if (it.id == id) it.update() else it }

private fun updateAudio(lanes: List<AudioLane>, id: String, update: AudioLane.() -> AudioLane): List<AudioLane> =
    lanes.map { if (it.id == id) it.update() else it }

private fun probeDuration(context: Context, uri: Uri): Long {
    val retriever = MediaMetadataRetriever()
    return try {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { descriptor ->
            retriever.setDataSource(descriptor.fileDescriptor, descriptor.startOffset, descriptor.length)
        }
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } catch (_: Exception) {
        0L
    } finally {
        try { retriever.release() } catch (_: Exception) { }
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    return try {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    } catch (_: Exception) { null }
}
