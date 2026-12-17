package com.pirtech.softhdr

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Look(val title: String, val brightness: String, val contrast: String, val saturation: String, val hint: String) {
    SOFT("Мягкий HDR", "0.035", "1.06", "1.04", "Мягкие света и спокойные цвета"),
    NATURAL("Естественный HDR", "0.045", "1.08", "1.07", "Сбалансированная картинка"),
    BRIGHT("Яркий HDR", "0.065", "1.10", "1.10", "Более заметное усиление")
}

private enum class ProcessingMode { HDR, LOFI }

private enum class LoFiPreset(
    val title: String,
    val hint: String,
    val fps: Int,
    val maxWidth: Int,
    val maxHeight: Int,
    val videoKbps: Int,
    val audioKbps: Int
) {
    SAMPLE("Как в присланном видео", "3 FPS · до 720×1280 · около 90 кбит/с", 3, 720, 1280, 90, 48),
    LOW("Сильная пикселизация", "3 FPS · до 360×640 · около 45 кбит/с", 3, 360, 640, 45, 32),
    EXTREME("Экстремально низкое качество", "2 FPS · до 240×426 · около 28 кбит/с", 2, 240, 426, 28, 24),
    POTATO("Максимально шакальное", "1 FPS · до 144×256 · около 12 кбит/с", 1, 144, 256, 12, 16)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(10, 12, 19)
        window.navigationBarColor = android.graphics.Color.rgb(10, 12, 19)
        setContent { SoftHdrScreen() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SoftHdrScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(listOf<Uri>()) }
    var look by remember { mutableStateOf(Look.SOFT) }
    var mode by remember { mutableStateOf(ProcessingMode.HDR) }
    var loFiPreset by remember { mutableStateOf(LoFiPreset.SAMPLE) }
    var loFiPasses by remember { mutableIntStateOf(1) }
    var running by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf("Добавь видео для начала") }
    var completed by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var progress by remember { mutableFloatStateOf(0f) }
    var logs by remember { mutableStateOf(listOf<String>()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) selected = (selected + uris).distinct()
    }
    val bg = Color(0xFF090B12)
    val panel = Color(0xFF151A27)
    val accent = Color(0xFF9B8CFF)

    MaterialTheme(colorScheme = darkColorScheme(primary = accent, background = bg, surface = panel)) {
        Scaffold(containerColor = bg) { pad ->
            LazyColumn(
                Modifier.fillMaxSize().padding(pad).padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(15.dp),
                contentPadding = PaddingValues(top = 22.dp, bottom = 32.dp)
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp).background(Brush.linearGradient(listOf(Color(0xFF7768FF), Color(0xFF35BFCB))), RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(26.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("SOFT HDR", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp)
                            Text("HDR10  •  LO-FI VIDEO STUDIO", color = Color(0xFF9BA5BA), fontSize = 10.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        Surface(color = Color(0xFF24223B), shape = RoundedCornerShape(30.dp)) {
                            Text("10-BIT", Modifier.padding(horizontal = 11.dp, vertical = 7.dp), color = Color(0xFFBDB4FF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                item {
                    Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF242341), Color(0xFF172A35))), RoundedCornerShape(24.dp)).padding(20.dp)) {
                        Text(if (mode == ProcessingMode.HDR) "Преобразуй видео в HDR" else "Сделай видео низкого качества", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(if (mode == ProcessingMode.HDR) "Пакетная SDR → HDR10 обработка. Исходники остаются нетронутыми." else "Сильное сжатие, низкое разрешение и мало кадров в секунду. Без HDR.", color = Color(0xFFBAC3D4), fontSize = 13.sp, lineHeight = 19.sp)
                        Spacer(Modifier.height(17.dp))
                        Button(onClick = { picker.launch(arrayOf("video/*")) }, enabled = !running, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(15.dp)) {
                            Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text("Выбрать видео", fontWeight = FontWeight.Bold)
                        }
                    }
                }
                item { SectionLabel("РЕЖИМ ОБРАБОТКИ") }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = mode == ProcessingMode.HDR,
                            onClick = { if (!running) mode = ProcessingMode.HDR },
                            enabled = !running,
                            modifier = Modifier.weight(1f),
                            label = { Text("HDR10") }
                        )
                        FilterChip(
                            selected = mode == ProcessingMode.LOFI,
                            onClick = { if (!running) mode = ProcessingMode.LOFI },
                            enabled = !running,
                            modifier = Modifier.weight(1f),
                            label = { Text("Lo-Fi · SDR") }
                        )
                    }
                }
                item { SectionLabel("ОЧЕРЕДЬ  ·  ${selected.size}") }
                if (selected.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().background(panel, RoundedCornerShape(18.dp)).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.VideoLibrary, null, tint = Color(0xFF78839A), modifier = Modifier.size(34.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("Пока нет выбранных файлов", color = Color(0xFF9BA5BA), fontSize = 13.sp)
                    }
                } else itemsIndexed(selected) { index, uri ->
                    Surface(color = panel, shape = RoundedCornerShape(15.dp)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Movie, null, tint = accent)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Видео ${index + 1}", color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text(uri.lastPathSegment?.takeLast(34) ?: "Медиафайл", color = Color(0xFF929DB1), fontSize = 11.sp, maxLines = 1)
                            }
                            TextButton(onClick = { selected = selected.toMutableList().also { it.removeAt(index) } }, enabled = !running) { Text("Убрать") }
                        }
                    }
                }
                if (selected.isNotEmpty()) item {
                    OutlinedButton(onClick = { selected = emptyList(); logs = emptyList() }, enabled = !running, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, null); Spacer(Modifier.width(7.dp)); Text("Очистить очередь")
                    }
                }
                item { SectionLabel(if (mode == ProcessingMode.HDR) "СТИЛЬ HDR" else "СТЕПЕНЬ ДЕГРАДАЦИИ") }
                item {
                    if (mode == ProcessingMode.HDR) {
                        Column(Modifier.fillMaxWidth().background(panel, RoundedCornerShape(18.dp)).padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Look.values().forEach { option ->
                                val active = option == look
                                Surface(onClick = { if (!running) look = option }, color = if (active) Color(0xFF302D50) else Color.Transparent, shape = RoundedCornerShape(13.dp), border = if (active) androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = .7f)) else null) {
                                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Tune, null, tint = if (active) accent else Color(0xFF8994A8))
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(option.title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                            Text(option.hint, color = Color(0xFF929DB1), fontSize = 11.sp)
                                        }
                                        RadioButton(selected = active, onClick = { if (!running) look = option })
                                    }
                                }
                            }
                        }
                    } else {
                        Column(Modifier.fillMaxWidth().background(panel, RoundedCornerShape(18.dp)).padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            LoFiPreset.values().forEach { option ->
                                val active = option == loFiPreset
                                Surface(onClick = { if (!running) loFiPreset = option }, color = if (active) Color(0xFF302D50) else Color.Transparent, shape = RoundedCornerShape(13.dp), border = if (active) androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = .7f)) else null) {
                                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.LowPriority, null, tint = if (active) accent else Color(0xFF8994A8))
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(option.title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                            Text(option.hint, color = Color(0xFF929DB1), fontSize = 11.sp)
                                        }
                                        RadioButton(selected = active, onClick = { if (!running) loFiPreset = option })
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Количество проходов", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text("Каждый проход повторно ухудшает уже сжатое видео", color = Color(0xFF929DB1), fontSize = 11.sp)
                            }
                            Text("$loFiPasses×", color = accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = loFiPasses.toFloat(),
                            onValueChange = { if (!running) loFiPasses = it.toInt().coerceIn(1, 10) },
                            valueRange = 1f..10f,
                            steps = 8,
                            enabled = !running
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("1 проход", color = Color(0xFF8994AA), fontSize = 10.sp)
                            Text("10 проходов", color = Color(0xFF8994AA), fontSize = 10.sp)
                        }
                    }
                }
                item {
                    Column(Modifier.fillMaxWidth().background(panel, RoundedCornerShape(18.dp)).padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Прогресс", color = Color.White, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            Text("$completed / $total", color = accent, fontSize = 12.sp)
                        }
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(7.dp), color = accent, trackColor = Color(0xFF30384A))
                        Spacer(Modifier.height(8.dp))
                        Text(progressText, color = Color(0xFF9BA6BA), fontSize = 12.sp)
                        logs.takeLast(4).forEach { Text(it, color = Color(0xFF9BA6BA), fontSize = 11.sp) }
                    }
                }
                item {
                    Button(
                        onClick = {
                            if (selected.isEmpty() || running) return@Button
                            running = true; total = selected.size; completed = 0; progress = 0f; logs = emptyList()
                            val queue = selected.toList()
                            val chosenMode = mode
                            val chosenLook = look
                            val chosenLoFi = loFiPreset
                            val chosenPasses = if (chosenMode == ProcessingMode.LOFI) loFiPasses else 1
                            scope.launch {
                                queue.forEachIndexed { index, uri ->
                                    progressText = "Обработка ${index + 1} из $total…"
                                    val result = withContext(Dispatchers.IO) {
                                        when (chosenMode) {
                                            ProcessingMode.HDR -> convertHdrOne(context, uri, chosenLook)
                                            ProcessingMode.LOFI -> convertLoFiOne(context, uri, chosenLoFi, chosenPasses)
                                        }
                                    }
                                    logs = logs + if (result.first) "✓ ${result.second}" else "Ошибка: ${result.second}"
                                    completed = index + 1; progress = completed.toFloat() / total
                                }
                                running = false
                                progressText = "Завершено: ${logs.count { it.startsWith("✓") }} из $total"
                            }
                        },
                        enabled = selected.isNotEmpty() && !running,
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        shape = RoundedCornerShape(17.dp)
                    ) {
                        if (running) CircularProgressIndicator(Modifier.size(19.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.PlayArrow, null)
                        Spacer(Modifier.width(8.dp)); Text(if (running) "Обработка…" else if (mode == ProcessingMode.HDR) "Преобразовать в HDR10" else "Создать Lo-Fi видео", fontWeight = FontWeight.Bold)
                    }
                }
                item {
                    Text(
                        if (mode == ProcessingMode.HDR)
                            "HDR: MP4 · HEVC Main10 · 1080p60 · BT.2020 · PQ. Рассчитано на SDR-видео BT.709."
                        else
                            "Lo-Fi: обычный SDR MP4 · H.264 · низкий FPS и битрейт. HDR-метаданные не добавляются. Файлы сохраняются в Movies/SoftHDR/LoFi.",
                        color = Color(0xFF707C92), fontSize = 11.sp, lineHeight = 16.sp
                    )
                }
            }
        }
    }
}

@Composable private fun SectionLabel(value: String) {
    Text(value, color = Color(0xFF8994AA), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
}

private suspend fun convertHdrOne(context: Context, uri: Uri, look: Look): Pair<Boolean, String> = withContext(Dispatchers.IO) {
    var input: File? = null
    var output: File? = null
    try {
        input = File(context.cacheDir, "softhdr_in_${System.nanoTime()}.media")
        context.contentResolver.openInputStream(uri)?.use { src -> input.outputStream().use { dst -> src.copyTo(dst) } }
            ?: return@withContext false to "Не удалось открыть файл"
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        output = File(context.cacheDir, "SoftHDR_${stamp}_${System.nanoTime()}.mp4")
        val filter = "fps=60,scale=1920:1080:force_original_aspect_ratio=decrease:force_divisible_by=2:flags=lanczos,pad=1920:1080:(ow-iw)/2:(oh-ih)/2,eq=brightness=${look.brightness}:contrast=${look.contrast}:saturation=${look.saturation},zscale=matrixin=bt709:transferin=bt709:primariesin=bt709:matrix=bt2020nc:transfer=smpte2084:primaries=bt2020:npl=1000,format=yuv420p10le"
        val cmd = "-y -i '${input.absolutePath}' -map 0:v:0 -map 0:a? -vf \"$filter\" -c:v libx265 -preset ultrafast -crf 23 -threads 4 -pix_fmt yuv420p10le -tag:v hvc1 -color_primaries bt2020 -color_trc smpte2084 -colorspace bt2020nc -x265-params \"hdr10=1:repeat-headers=1:colorprim=9:transfer=16:colormatrix=9:pools=4:frame-threads=2:wpp=0\" -c:a aac -b:a 160k -movflags +faststart '${output.absolutePath}'"
        // Force FFmpegKit's Java/JNI configuration class to initialize before starting work.
        val ffmpegKitVersion = FFmpegKitConfig.getVersion()
        if (ffmpegKitVersion.isNullOrBlank()) return@withContext false to "FFmpegKit не смог определить свою версию"
        val session = suspendCancellableCoroutine { continuation ->
            FFmpegKit.executeAsync(cmd) { completedSession ->
                if (continuation.isActive) continuation.resume(completedSession)
            }
        }
        if (!ReturnCode.isSuccess(session.returnCode) || !output.exists() || output.length() == 0L) {
            val error = session.failStackTrace ?: session.allLogsAsString.takeLast(350)
            return@withContext false to (error.ifBlank { "Ошибка FFmpeg" })
        }
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, output.name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/SoftHDR")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val destination = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext false to "Не удалось создать файл в галерее"
        context.contentResolver.openOutputStream(destination)?.use { sink -> output.inputStream().use { it.copyTo(sink) } }
        context.contentResolver.update(destination, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        true to "${output.name} сохранено в Movies/SoftHDR"
    } catch (e: Throwable) {
        val root = generateSequence(e) { it.cause }.last()
        val firstFrame = e.stackTrace.firstOrNull()?.toString() ?: "stack trace unavailable"
        val details = "${e.javaClass.name}: ${e.message ?: "без сообщения"} | Причина: ${root.javaClass.name}: ${root.message ?: "без сообщения"} | Вызов: $firstFrame"
        false to details.take(1200)
    } finally {
        input?.delete()
        output?.delete()
    }
}

 
private suspend fun convertLoFiOne(context: Context, uri: Uri, preset: LoFiPreset, passes: Int): Pair<Boolean, String> = withContext(Dispatchers.IO) {
    var originalInput: File? = null
    var finalOutput: File? = null
    val intermediateFiles = mutableListOf<File>()
    try {
        val inputFile = File(context.cacheDir, "lofi_in_${System.nanoTime()}.media")
        originalInput = inputFile
        context.contentResolver.openInputStream(uri)?.use { src -> inputFile.outputStream().use { dst -> src.copyTo(dst) } }
            ?: return@withContext false to "Не удалось открыть файл"

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        var currentInput: File = inputFile
        val safePasses = passes.coerceIn(1, 10)
        val fps = preset.fps
        val maxWidth = preset.maxWidth
        val maxHeight = preset.maxHeight
        val videoBitrate = preset.videoKbps
        val audioBitrate = preset.audioKbps
        val gop = fps * 2

        // Every pass encodes the previous pass output, accumulating generation loss.
        val ffmpegKitVersion = FFmpegKitConfig.getVersion()
        if (ffmpegKitVersion.isNullOrBlank()) return@withContext false to "FFmpegKit не смог определить свою версию"

        for (pass in 1..safePasses) {
            val passOutput = File(context.cacheDir, "lofi_pass_${System.nanoTime()}_$pass.mp4")
            intermediateFiles.add(passOutput)
            val filter = "fps=$fps,scale=$maxWidth:$maxHeight:force_original_aspect_ratio=decrease:force_divisible_by=2:flags=neighbor"
            val cmd = "-y -i '${currentInput.absolutePath}' -map 0:v:0 -map 0:a? -vf \"$filter\" -c:v libx264 -preset ultrafast -tune zerolatency -b:v ${videoBitrate}k -maxrate ${videoBitrate}k -bufsize ${videoBitrate * 2}k -pix_fmt yuv420p -g $gop -keyint_min $gop -sc_threshold 0 -threads 4 -color_primaries bt709 -color_trc bt709 -colorspace bt709 -c:a aac -b:a ${audioBitrate}k -movflags +faststart '${passOutput.absolutePath}'"
            val session = suspendCancellableCoroutine { continuation ->
                FFmpegKit.executeAsync(cmd) { completedSession ->
                    if (continuation.isActive) continuation.resume(completedSession)
                }
            }
            if (!ReturnCode.isSuccess(session.returnCode) || !passOutput.exists() || passOutput.length() == 0L) {
                val error = session.failStackTrace ?: session.allLogsAsString.takeLast(350)
                return@withContext false to "Проход $pass из $safePasses: ${error.ifBlank { "Ошибка FFmpeg" }}"
            }
            currentInput = passOutput
            finalOutput = passOutput
        }

        val outputFile = finalOutput ?: return@withContext false to "Не удалось создать видео"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "LoFi_${stamp}_${safePasses}pass.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/SoftHDR/LoFi")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val destination = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext false to "Не удалось создать файл в галерее"
        val destinationStream = context.contentResolver.openOutputStream(destination)
        if (destinationStream == null) {
            context.contentResolver.delete(destination, null, null)
            return@withContext false to "Не удалось записать файл в галерею"
        }
        destinationStream.use { sink -> outputFile.inputStream().use { it.copyTo(sink) } }
        context.contentResolver.update(destination, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        true to "Сохранено: ${preset.title}, проходов: $safePasses · Movies/SoftHDR/LoFi (SDR)"
    } catch (e: Throwable) {
        val root = generateSequence(e) { it.cause }.last()
        val firstFrame = e.stackTrace.firstOrNull()?.toString() ?: "stack trace unavailable"
        val details = "${e.javaClass.name}: ${e.message ?: "без сообщения"} | Причина: ${root.javaClass.name}: ${root.message ?: "без сообщения"} | Вызов: $firstFrame"
        false to details.take(1200)
    } finally {
        originalInput?.delete()
        intermediateFiles.forEach { it.delete() }
    }
}
