package ru.pirtech.m4atomp3

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.max

private val Bg = Color(0xFF10101B)
private val Violet = Color(0xFFB8A7FF)
private val Mint = Color(0xFF8FE5D5)
private val Pink = Color(0xFFFFB5D2)
private val Muted = Color(0xFFAAA9BE)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        setContent { ConverterTheme { ConverterApp() } }
    }
}

@Composable
private fun ConverterTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Violet, onPrimary = Bg, secondary = Mint, onSecondary = Bg,
            tertiary = Pink, background = Bg, onBackground = Color(0xFFF7F3FF),
            surface = Color(0xFF1B1B2A), onSurface = Color(0xFFF7F3FF),
            surfaceVariant = Color(0xFF28283D), onSurfaceVariant = Muted,
            outline = Color(0xFF48465F)
        ),
        content = content
    )
}

@Composable
private fun Modifier.softGlow(color: Color = Violet, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val alpha by animateFloatAsState(if (pressed) .42f else 0f, spring(dampingRatio = .55f, stiffness = 520f), label = "glow")
    return this
        .drawBehind {
            if (alpha > .001f) drawCircle(
                Brush.radialGradient(
                    listOf(color.copy(alpha = alpha), color.copy(alpha = alpha * .2f), Color.Transparent),
                    center = Offset(size.width / 2f, size.height / 2f),
                    radius = max(size.width, size.height) * .95f
                )
            )
        }
        .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
}

@Composable
private fun ConverterApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val queue = remember { mutableStateListOf<AudioItem>().apply { addAll(QueueStore.read(context)) } }
    var tab by remember { mutableIntStateOf(0) }
    var bitrate by remember { mutableIntStateOf(QueueStore.bitrate(context)) }
    var outputUri by remember { mutableStateOf(QueueStore.outputUri(context)) }
    var outputName by remember { mutableStateOf("Папка приложения") }
    var showClear by remember { mutableStateOf(false) }
    val workInfos by WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(ConvertWorker.UNIQUE_WORK).collectAsStateWithLifecycle(initialValue = emptyList())
    val running = workInfos.any { !it.state.isFinished }

    fun persist() = QueueStore.write(context, queue.toList())
    fun addFiles(uris: List<Uri>) {
        var count = 0
        uris.forEach { uri ->
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val name = queryName(context, uri)
            if (name.endsWith(".m4a", true) && queue.none { it.uri == uri.toString() }) {
                queue.add(AudioItem(UUID.randomUUID().toString(), uri.toString(), name, querySize(context, uri)))
                count++
            }
        }
        persist()
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        Toast.makeText(context, if (count > 0) "Добавлено файлов: " + count else "Новых M4A не найдено", Toast.LENGTH_SHORT).show()
    }

    // ACTION_OPEN_DOCUMENT via OpenMultipleDocuments opens the Android system DocumentsUI / Files picker (multi-select).
    val filesPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) addFiles(it) }
    val sourceFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            scope.launch {
                val found = withContext(Dispatchers.IO) { scanM4a(context, uri) }
                addFiles(found)
            }
        }
    }
    val outputPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            outputUri = uri.toString()
            QueueStore.setOutputUri(context, outputUri)
            outputName = DocumentFile.fromTreeUri(context, uri)?.name ?: "Выбранная папка"
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            val fresh = QueueStore.read(context)
            if (fresh != queue.toList()) { queue.clear(); queue.addAll(fresh) }
            delay(700)
        }
    }
    LaunchedEffect(outputUri) {
        if (outputUri != null) outputName = withContext(Dispatchers.IO) {
            DocumentFile.fromTreeUri(context, Uri.parse(outputUri))?.name ?: "Выбранная папка"
        }
    }

    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF171426), Color(0xFF101724), Color(0xFF1A1428))))) {
        Box(Modifier.align(Alignment.TopEnd).offset(x = 100.dp, y = (-100).dp).size(300.dp).background(Brush.radialGradient(listOf(Violet.copy(alpha = .18f), Color.Transparent)), CircleShape))
        Box(Modifier.align(Alignment.BottomStart).offset(x = (-110).dp, y = 90.dp).size(260.dp).background(Brush.radialGradient(listOf(Mint.copy(alpha = .12f), Color.Transparent)), CircleShape))
        Scaffold(
            containerColor = Color.Transparent,
            bottomBar = {
                NavigationBar(containerColor = Color(0xEE171725), tonalElevation = 0.dp) {
                    NavigationBarItem(tab == 0, { tab = 0 }, icon = { Icon(Icons.Default.Home, null) }, label = { Text("Главная") })
                    NavigationBarItem(tab == 1, { tab = 1 }, icon = { Icon(Icons.Default.LibraryMusic, null) }, label = { Text("Очередь") })
                    NavigationBarItem(tab == 2, { tab = 2 }, icon = { Icon(Icons.Default.Tune, null) }, label = { Text("Настройки") })
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).statusBarsPadding()) {
                when (tab) {
                    0 -> HomeScreen(
                        queue, bitrate, running, outputName,
                        onAddFiles = { filesPicker.launch(arrayOf("audio/*")) },
                        onAddFolder = { sourceFolderPicker.launch(null) },
                        onOpenQueue = { tab = 1 },
                        onStart = {
                            if (queue.none { it.status == "В очереди" || it.status == "Ошибка" }) {
                                Toast.makeText(context, "Сначала добавь M4A-файлы", Toast.LENGTH_SHORT).show()
                            } else {
                                QueueStore.setBitrate(context, bitrate)
                                WorkManager.getInstance(context).enqueueUniqueWork(ConvertWorker.UNIQUE_WORK, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<ConvertWorker>().build())
                            }
                        },
                        onStop = { WorkManager.getInstance(context).cancelUniqueWork(ConvertWorker.UNIQUE_WORK) }
                    )
                    1 -> QueueScreen(
                        queue, running,
                        onRemove = { item -> queue.removeAll { it.id == item.id }; persist() },
                        onClear = { showClear = true },
                        onStart = { WorkManager.getInstance(context).enqueueUniqueWork(ConvertWorker.UNIQUE_WORK, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<ConvertWorker>().build()) },
                        onAdd = { filesPicker.launch(arrayOf("audio/*")) }
                    )
                    else -> SettingsScreen(
                        bitrate, outputName, outputUri,
                        onBitrate = { bitrate = it; QueueStore.setBitrate(context, it) },
                        onOutput = { outputPicker.launch(null) },
                        onResetOutput = { outputUri = null; outputName = "Папка приложения"; QueueStore.setOutputUri(context, null) }
                    )
                }
            }
        }
    }
    if (showClear) AlertDialog(
        onDismissRequest = { showClear = false },
        title = { Text("Очистить очередь?") },
        text = { Text("Готовые MP3 останутся на месте. Будут удалены только записи очереди.") },
        confirmButton = { TextButton(onClick = { queue.clear(); persist(); showClear = false }) { Text("Очистить") } },
        dismissButton = { TextButton(onClick = { showClear = false }) { Text("Отмена") } },
        containerColor = Color(0xFF222238)
    )
}

@Composable
private fun HomeScreen(
    queue: List<AudioItem>, bitrate: Int, running: Boolean, outputName: String,
    onAddFiles: () -> Unit, onAddFolder: () -> Unit, onOpenQueue: () -> Unit,
    onStart: () -> Unit, onStop: () -> Unit
) {
    val done = queue.count { it.status == "Готово" }
    val pending = queue.count { it.status == "В очереди" || it.status == "Ошибка" }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(17.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("АУДИО · КОНВЕРТЕР", color = Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Text("M4A в MP3", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.2).sp)
                    Text("Чисто. Быстро. Без потери исходников.", color = Muted, fontSize = 12.sp)
                }
                Box(Modifier.size(58.dp).clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Color(0xFF6754A8), Color(0xFF314B69)))), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.GraphicEq, null, tint = Color.White, modifier = Modifier.size(31.dp))
                }
            }
        }
        item {
            Card(shape = RoundedCornerShape(30.dp), colors = CardDefaults.cardColors(containerColor = Color(0xCC29243F)), modifier = Modifier.fillMaxWidth().border(1.dp, Brush.linearGradient(listOf(Violet.copy(alpha = .45f), Mint.copy(alpha = .12f), Pink.copy(alpha = .22f))), RoundedCornerShape(30.dp))) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("ТВОЯ ОЧЕРЕДЬ", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
                            Text(queue.size.toString() + " файлов", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                        }
                        Box(Modifier.size(54.dp).clip(CircleShape).background(Violet.copy(alpha = .16f)), contentAlignment = Alignment.Center) { Icon(Icons.Default.MusicNote, null, tint = Violet, modifier = Modifier.size(28.dp)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatPill("Готово", done.toString(), Mint, Modifier.weight(1f))
                        StatPill("Ожидают", pending.toString(), Pink, Modifier.weight(1f))
                        StatPill("Формат", "MP3", Violet, Modifier.weight(1f))
                    }
                    if (running) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(17.dp), color = Mint, strokeWidth = 2.dp)
                        Text("Идёт пакетная конвертация…", color = Mint, fontSize = 13.sp)
                    }
                }
            }
        }
        item {
            Text("ДОБАВИТЬ АУДИО", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionTile("Выбрать файлы", "Можно сразу много", Icons.Default.Add, Violet, onAddFiles, Modifier.weight(1f))
                ActionTile("Выбрать папку", "Включая подпапки", Icons.Default.FolderOpen, Mint, onAddFolder, Modifier.weight(1f))
            }
        }
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color(0xB91C2030)), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Speed, null, tint = Violet)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Качество MP3", color = Muted, fontSize = 11.sp)
                        Text(bitrate.toString() + " кбит/с", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    }
                    Text("Настроить →", color = Violet, fontSize = 12.sp)
                }
            }
        }
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color(0xB91C2030)), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.FolderSpecial, null, tint = Mint)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Папка сохранения", color = Muted, fontSize = 11.sp)
                        Text(outputName, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("MP3", color = Mint, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (running) ExpressiveButton("Остановить", Icons.Default.Pause, Pink, Modifier.weight(1f), onStop)
                else ExpressiveButton("Конвертировать", Icons.Default.PlayArrow, Mint, Modifier.weight(1f), onStart)
                ExpressiveButton("Очередь", Icons.Default.LibraryMusic, Violet, Modifier.weight(1f), onOpenQueue, outlined = true)
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(Icons.Default.Info, null, tint = Muted, modifier = Modifier.size(15.dp))
                Text("Обработка полностью локальная. Исходные файлы не изменяются.", color = Muted, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun StatPill(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(color.copy(alpha = .09f)).padding(horizontal = 10.dp, vertical = 10.dp)) {
        Text(value, color = color, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Muted, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun ActionTile(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.height(142.dp).clip(RoundedCornerShape(24.dp))
        .background(Brush.linearGradient(listOf(tint.copy(alpha = .17f), Color(0xB91E2031))))
        .border(1.dp, tint.copy(alpha = .22f), RoundedCornerShape(24.dp))
        .softGlow(tint, onClick).padding(15.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(15.dp)).background(tint.copy(alpha = .18f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(23.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(subtitle, color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun ExpressiveButton(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, modifier: Modifier = Modifier, onClick: () -> Unit, outlined: Boolean = false) {
    Row(modifier.height(54.dp).clip(RoundedCornerShape(20.dp))
        .background(if (outlined) Brush.linearGradient(listOf(tint.copy(alpha = .08f), tint.copy(alpha = .08f))) else Brush.linearGradient(listOf(tint.copy(alpha = .95f), tint.copy(alpha = .72f))))
        .then(if (outlined) Modifier.border(1.dp, tint.copy(alpha = .45f), RoundedCornerShape(20.dp)) else Modifier)
        .softGlow(tint, onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Icon(icon, null, tint = if (outlined) tint else Bg, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(7.dp))
        Text(text, color = if (outlined) Color.White else Bg, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun QueueScreen(queue: List<AudioItem>, running: Boolean, onRemove: (AudioItem) -> Unit, onClear: () -> Unit, onStart: () -> Unit, onAdd: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Очередь", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text(queue.size.toString() + " файлов · порядок обработки", color = Muted, fontSize = 12.sp)
            }
            IconButton(onClick = onAdd) { Icon(Icons.Default.Add, "Добавить", tint = Violet) }
            IconButton(onClick = onClear, enabled = queue.isNotEmpty()) { Icon(Icons.Default.ClearAll, "Очистить", tint = Pink) }
        }
        if (queue.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.AudioFile, null, tint = Violet, modifier = Modifier.size(54.dp))
                    Text("Очередь пока пуста", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("Добавь несколько M4A или целую папку", color = Muted, fontSize = 12.sp)
                    ExpressiveButton("Добавить файлы", Icons.Default.Add, Violet, Modifier.fillMaxWidth(.7f), onAdd)
                }
            }
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                items(queue, key = { it.id }) { item -> QueueRow(item) { onRemove(item) } }
            }
            ExpressiveButton(if (running) "Конвертация выполняется" else "Начать конвертацию", if (running) Icons.Default.Refresh else Icons.Default.PlayArrow, Mint, Modifier.fillMaxWidth().padding(bottom = 14.dp), onStart)
        }
    }
}

@Composable
private fun QueueRow(item: AudioItem, onRemove: () -> Unit) {
    val tint = when (item.status) { "Готово" -> Mint; "Ошибка" -> Pink; "Конвертируется" -> Violet; else -> Muted }
    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color(0xB91E2031)), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 13.dp, end = 7.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(tint.copy(alpha = .13f)), contentAlignment = Alignment.Center) {
                Icon(if (item.status == "Готово") Icons.Default.CheckCircle else Icons.Default.AudioFile, null, tint = tint)
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(item.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(formatSize(item.size) + " · " + item.status, color = tint, fontSize = 11.sp)
                if (item.output.isNotBlank()) Text(item.output, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onRemove) { Icon(Icons.Default.Delete, "Удалить", tint = Muted, modifier = Modifier.size(19.dp)) }
        }
    }
}

@Composable
private fun SettingsScreen(bitrate: Int, outputName: String, outputUri: String?, onBitrate: (Int) -> Unit, onOutput: () -> Unit, onResetOutput: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Text("Настройки", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp))
        Text("Качество и место сохранения", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 20.dp))
        Card(shape = RoundedCornerShape(26.dp), colors = CardDefaults.cardColors(containerColor = Color(0xC31F2033)), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Speed, null, tint = Violet)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Битрейт MP3", color = Color.White, fontWeight = FontWeight.Bold)
                        Text("Выше битрейт — больше размер файла", color = Muted, fontSize = 11.sp)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(128, 192, 256, 320).forEach { value ->
                        FilterChip(selected = bitrate == value, onClick = { onBitrate(value) }, label = { Text(value.toString()) }, modifier = Modifier.weight(1f),
                            leadingIcon = if (bitrate == value) ({ Icon(Icons.Default.Check, null, Modifier.size(15.dp)) }) else null)
                    }
                }
                Text("320 кбит/с — максимальный битрейт MP3.", color = Muted, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
        Card(shape = RoundedCornerShape(26.dp), colors = CardDefaults.cardColors(containerColor = Color(0xC31F2033)), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.FolderSpecial, null, tint = Mint)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Папка сохранения", color = Color.White, fontWeight = FontWeight.Bold)
                        Text(outputName, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                ExpressiveButton("Выбрать папку", Icons.Default.FolderOpen, Mint, Modifier.fillMaxWidth(), onOutput, outlined = true)
                if (outputUri != null) TextButton(onClick = onResetOutput, modifier = Modifier.align(Alignment.End)) { Text("Сбросить папку") }
                Text("По умолчанию: Documents приложения.", color = Muted, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
        Card(shape = RoundedCornerShape(26.dp), colors = CardDefaults.cardColors(containerColor = Color(0xC31F2033)), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("О приложении", color = Color.White, fontWeight = FontWeight.Bold)
                Text("Конвертер м4а в мп3 · 1.0.0", color = Violet, fontSize = 13.sp)
                Text("Локальная пакетная конвертация. Очередь и настройки сохраняются между запусками.", color = Muted, fontSize = 11.sp)
            }
        }
    }
}

internal data class AudioItem(val id: String, val uri: String, val name: String, val size: Long, val status: String = "В очереди", val output: String = "")

internal object QueueStore {
    private const val PREFS = "converter_state"
    private const val KEY_QUEUE = "queue"
    private const val KEY_BITRATE = "bitrate"
    private const val KEY_OUTPUT = "output_uri"
    private fun prefs(context: android.content.Context) = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
    fun read(context: android.content.Context): List<AudioItem> {
        val raw = prefs(context).getString(KEY_QUEUE, "[]") ?: "[]"
        return runCatching {
            val array = org.json.JSONArray(raw)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                AudioItem(o.getString("id"), o.getString("uri"), o.getString("name"), o.optLong("size"), o.optString("status", "В очереди"), o.optString("output"))
            }
        }.getOrDefault(emptyList())
    }
    fun write(context: android.content.Context, items: List<AudioItem>) {
        val array = org.json.JSONArray()
        items.forEach { item -> array.put(org.json.JSONObject().put("id", item.id).put("uri", item.uri).put("name", item.name).put("size", item.size).put("status", item.status).put("output", item.output)) }
        prefs(context).edit().putString(KEY_QUEUE, array.toString()).apply()
    }
    fun bitrate(context: android.content.Context) = prefs(context).getInt(KEY_BITRATE, 320)
    fun setBitrate(context: android.content.Context, value: Int) { prefs(context).edit().putInt(KEY_BITRATE, value).apply() }
    fun outputUri(context: android.content.Context) = prefs(context).getString(KEY_OUTPUT, null)
    fun setOutputUri(context: android.content.Context, value: String?) { prefs(context).edit().putString(KEY_OUTPUT, value).apply() }
}

private fun queryName(context: android.content.Context, uri: Uri): String {
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "audio.m4a"
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) name = c.getString(0) ?: name }
    }
    return name
}
private fun querySize(context: android.content.Context, uri: Uri): Long = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst()) c.getLong(0) else 0L } ?: 0L
}.getOrDefault(0L)
private fun scanM4a(context: android.content.Context, treeUri: Uri): List<Uri> {
    val result = mutableListOf<Uri>()
    fun walk(folder: DocumentFile) {
        folder.listFiles().forEach { file ->
            if (file.isDirectory) walk(file) else if (file.isFile && file.name?.endsWith(".m4a", true) == true) result.add(file.uri)
        }
    }
    runCatching { DocumentFile.fromTreeUri(context, treeUri)?.let(::walk) }
    return result
}
private fun formatSize(bytes: Long): String = when {
    bytes <= 0 -> "Размер неизвестен"
    bytes < 1024 * 1024 -> (bytes / 1024).toString() + " КБ"
    else -> String.format(java.util.Locale.US, "%.1f МБ", bytes / 1024.0 / 1024.0)
}
