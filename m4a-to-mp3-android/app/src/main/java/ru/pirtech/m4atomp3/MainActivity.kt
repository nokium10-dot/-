package ru.pirtech.m4atomp3

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.expandIn
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.max

private val Bg = Color(0xFF10101B)
private val Violet = Color(0xFFB8A7FF)
private val Mint = Color(0xFF8FE5D5)
private val Pink = Color(0xFFFFB5D2)
private val Muted = Color(0xFFAAA9BE)

class MainActivity : ComponentActivity() {
    private val externalIntentState = mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        externalIntentState.value = intent.takeIf {
            it.action == Intent.ACTION_VIEW || it.action == Intent.ACTION_SEND
        }
        setContent {
            ConverterTheme {
                ConverterApp(
                    externalIntent = externalIntentState.value,
                    onExternalIntentHandled = { handled ->
                        if (externalIntentState.value === handled) externalIntentState.value = null
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        externalIntentState.value = intent.takeIf {
            it.action == Intent.ACTION_VIEW || it.action == Intent.ACTION_SEND
        }
    }
}

@Composable
private fun ConverterTheme(content: @Composable () -> Unit) {
    MaterialExpressiveTheme(
        colorScheme = darkColorScheme(
            primary = Violet, onPrimary = Bg, secondary = Mint, onSecondary = Bg,
            tertiary = Pink, background = Bg, onBackground = Color(0xFFF7F3FF),
            surface = Color(0xFF1B1B2A), onSurface = Color(0xFFF7F3FF),
            surfaceVariant = Color(0xFF28283D), onSurfaceVariant = Muted,
            outline = Color(0xFF5C5878)
        ),
        motionScheme = MotionScheme.expressive(),
        shapes = Shapes(
            small = RoundedCornerShape(14.dp),
            medium = RoundedCornerShape(22.dp),
            large = RoundedCornerShape(30.dp),
            extraLarge = RoundedCornerShape(38.dp)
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
private fun ConverterApp(
    externalIntent: Intent? = null,
    onExternalIntentHandled: (Intent) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val queue = remember { mutableStateListOf<AudioItem>().apply { addAll(QueueStore.read(context)) } }
    var tab by remember { mutableIntStateOf(0) }
    var toolTab by remember { mutableIntStateOf(0) }
    var glassAppearance by remember { mutableStateOf(GlassAppearanceStore.load(context)) }
    fun updateGlassAppearance(next: GlassAppearance) {
        glassAppearance = next
        GlassAppearanceStore.save(context, next)
    }
    var bitrate by remember { mutableIntStateOf(QueueStore.bitrate(context)) }
    var outputUri by remember { mutableStateOf(QueueStore.outputUri(context)) }
    var outputName by remember { mutableStateOf("Внутренняя память/Download/Конвертер м4а в мп3") }
    var showClear by remember { mutableStateOf(false) }
    var showDestinationChooser by remember { mutableStateOf(false) }
    var showBitratePicker by remember { mutableStateOf(false) }
    var showAllFilesExplanation by remember { mutableStateOf(false) }
    var pendingDirectPath by remember { mutableStateOf<String?>(null) }
    var pendingDirectLabel by remember { mutableStateOf<String?>(null) }
    var pendingVkUrl by remember { mutableStateOf<String?>(null) }
    var pendingVkFormat by remember { mutableStateOf("avi") }
    var progressPercent by remember { mutableIntStateOf(0) }
    var progressDone by remember { mutableIntStateOf(0) }
    var progressTotal by remember { mutableIntStateOf(0) }
    var progressEtaMs by remember { mutableStateOf(-1L) }
    var progressParallelism by remember { mutableIntStateOf(0) }
    var progressCurrent by remember { mutableStateOf("") }
    var previewItem by remember { mutableStateOf<AudioItem?>(null) }
    var appTheme by remember { mutableStateOf(ConverterAppThemeStore.load(context)) }
    var allFilesAccessGranted by remember {
        mutableStateOf(Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager())
    }
    fun updateAppTheme(next: ConverterAppTheme) {
        appTheme = next
        ConverterAppThemeStore.save(context, next)
    }
    val workInfos by WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(ConvertWorker.UNIQUE_WORK).collectAsStateWithLifecycle(initialValue = emptyList())
    val running = workInfos.any { !it.state.isFinished }
    val vkWorkInfos by WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(VKDownloadWorker.UNIQUE_WORK).collectAsStateWithLifecycle(initialValue = emptyList())
    val vkWorkInfo = vkWorkInfos.lastOrNull()
    BackHandler(enabled = showBitratePicker) { showBitratePicker = false }

    fun addFiles(uris: List<Uri>, requiredExtension: String = ".m4a", mediaLabel: String = "M4A") {
        var count = 0
        uris.forEach { uri ->
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val name = queryName(context, uri)
            val extension = "." + name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
            val accepted = when (requiredExtension) {
                "video" -> extension in setOf(".mp4", ".avi")
                "*" -> extension in setOf(".m4a", ".mp4", ".avi")
                else -> name.endsWith(requiredExtension, true)
            }
            if (accepted) {
                val item = AudioItem(UUID.randomUUID().toString(), uri.toString(), name, querySize(context, uri))
                if (QueueStore.addItem(context, item)) {
                    queue.add(item)
                    count++
                }
            }
        }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        Toast.makeText(
            context,
            if (count > 0) "Добавлено файлов: " + count else "Поддерживаемые файлы не найдены: " + mediaLabel,
            Toast.LENGTH_SHORT
        ).show()
    }

    val filesPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        if (it.isNotEmpty()) addFiles(it, ".m4a", "M4A")
    }
    val videoFilesPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        if (it.isNotEmpty()) addFiles(it, "video", "MP4 / AVI")
    }
    val allMediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        if (it.isNotEmpty()) addFiles(it, "*", "M4A / MP4 / AVI")
    }
    val sourceFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            scope.launch {
                val found = withContext(Dispatchers.IO) { scanSupportedMedia(context, uri) }
                addFiles(found, "*", "M4A / MP4 / AVI")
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

    fun persistDirectFolder(path: String, label: String) {
        outputUri = OutputTarget.encodeFileSystem(path)
        QueueStore.setOutputUri(context, outputUri)
        outputName = label
    }

    val allFilesAccessLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val path = pendingDirectPath
        val label = pendingDirectLabel
        if (path != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            Environment.isExternalStorageManager()
        ) {
            persistDirectFolder(path, label ?: File(path).name.ifBlank { "Корень памяти" })
            Toast.makeText(context, "Доступ включён. MP3 будут сохраняться в " + (label ?: path), Toast.LENGTH_LONG).show()
        } else if (path != null) {
            Toast.makeText(context, "Полный доступ к файлам не выдан. Место сохранения не изменено.", Toast.LENGTH_LONG).show()
        }
        allFilesAccessGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
        if (path == null) {
            Toast.makeText(context, if (allFilesAccessGranted) "Доступ к файлам включён." else "Доступ не выдан. Его можно включить позже в настройках.", Toast.LENGTH_LONG).show()
        }
        pendingDirectPath = null
        pendingDirectLabel = null
    }

    val legacyOutputPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val path = pendingDirectPath
        val label = pendingDirectLabel
        if (granted && path != null) {
            persistDirectFolder(path, label ?: File(path).name)
        } else {
            Toast.makeText(context, "Нет разрешения на запись в общую память.", Toast.LENGTH_LONG).show()
        }
        pendingDirectPath = null
        pendingDirectLabel = null
    }

    fun requestDirectFolder(path: String, label: String) {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                if (Environment.isExternalStorageManager()) {
                    persistDirectFolder(path, label)
                } else {
                    pendingDirectPath = path
                    pendingDirectLabel = label
                    showAllFilesExplanation = true
                }
            }
            Build.VERSION.SDK_INT == Build.VERSION_CODES.Q -> {
                Toast.makeText(context, "Android 10 выдаёт доступ через системный выбор папки.", Toast.LENGTH_LONG).show()
                outputPicker.launch(null)
            }
            Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED -> {
                pendingDirectPath = path
                pendingDirectLabel = label
                legacyOutputPermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
            else -> persistDirectFolder(path, label)
        }
    }

    fun enqueueConversion() {
        QueueStore.setBitrate(context, bitrate)
        WorkManager.getInstance(context).enqueueUniqueWork(
            ConvertWorker.UNIQUE_WORK,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<ConvertWorker>().build()
        )
    }

    val legacyStoragePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) enqueueConversion()
        else Toast.makeText(context, "Нужно разрешение на запись в общую папку Download на этой версии Android.", Toast.LENGTH_LONG).show()
    }

    fun enqueueVkDownload(url: String, format: String) {
        val request = OneTimeWorkRequestBuilder<VKDownloadWorker>()
            .setInputData(
                workDataOf(
                    VKDownloadWorker.KEY_URL to url,
                    VKDownloadWorker.KEY_FORMAT to format
                )
            )
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            VKDownloadWorker.UNIQUE_WORK,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    val legacyVkPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val url = pendingVkUrl
        val format = pendingVkFormat
        pendingVkUrl = null
        if (granted && !url.isNullOrBlank()) {
            enqueueVkDownload(url, format)
        } else if (!granted) {
            Toast.makeText(context, "Для сохранения видео в общую папку Download нужно разрешение на запись.", Toast.LENGTH_LONG).show()
        }
    }

    fun requestVkDownload(url: String, format: String) {
        val safeFormat = if (format.equals("mp4", true)) "mp4" else "avi"
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingVkUrl = url
            pendingVkFormat = safeFormat
            legacyVkPermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            enqueueVkDownload(url, safeFormat)
        }
    }

    fun requestConversionStart() {
        val needsLegacyPublicWrite = outputUri == null || OutputTarget.fileSystemPath(outputUri) != null
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P && needsLegacyPublicWrite &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            legacyStoragePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            enqueueConversion()
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            val prompts = context.getSharedPreferences("converter_permission_prompts", android.content.Context.MODE_PRIVATE)
            if (!prompts.getBoolean("all_files_prompted_v164", false)) {
                prompts.edit().putBoolean("all_files_prompted_v164", true).apply()
                delay(450)
                showAllFilesExplanation = true
            }
        }
    }

    LaunchedEffect(Unit) {
        val progressPrefs = context.getSharedPreferences("m4a_conversion_progress", android.content.Context.MODE_PRIVATE)
        while (true) {
            val fresh = QueueStore.read(context)
            if (fresh != queue.toList()) { queue.clear(); queue.addAll(fresh) }
            progressPercent = progressPrefs.getInt("percent", 0)
            progressDone = progressPrefs.getInt("done", 0)
            progressTotal = progressPrefs.getInt("total", 0)
            progressEtaMs = progressPrefs.getLong("eta_ms", -1L)
            progressParallelism = progressPrefs.getInt("parallelism", 0)
            progressCurrent = progressPrefs.getString("current", "") ?: ""
            delay(350)
        }
    }
    LaunchedEffect(outputUri) {
        if (outputUri != null) outputName = withContext(Dispatchers.IO) {
            val directPath = OutputTarget.fileSystemPath(outputUri)
            if (directPath != null) {
                File(directPath).name.ifBlank { "Корень внутренней памяти" }
            } else {
                DocumentFile.fromTreeUri(context, Uri.parse(outputUri))?.name ?: "Выбранная папка"
            }
        }
    }

    LaunchedEffect(externalIntent) {
        val incoming = externalIntent ?: return@LaunchedEffect
        try {
            val uri = extractIncomingMediaUri(incoming)
            if (uri == null) {
                Toast.makeText(context, "Не удалось получить выбранный медиафайл.", Toast.LENGTH_LONG).show()
            } else {
                val displayName = withContext(Dispatchers.IO) { queryName(context, uri) }.orEmpty()
                val incomingMime = incoming.type.orEmpty()
                val isM4a = M4aFilePolicy.isM4aFileName(displayName) &&
                    M4aFilePolicy.acceptsMimeType(incomingMime)
                val isVideo = (Mp4FilePolicy.isMp4FileName(displayName) || displayName.endsWith(".avi", true)) &&
                    (incomingMime.isBlank() || incomingMime.startsWith("video/", ignoreCase = true) ||
                        incomingMime.equals("application/octet-stream", true))
                if (!isM4a && !isVideo) {
                    Toast.makeText(context, "Поддерживаются M4A, MP4 и AVI.", Toast.LENGTH_LONG).show()
                } else {
                    val importedFile = withContext(Dispatchers.IO) {
                        copyIncomingMedia(context, uri, displayName)
                    }
                    val importedItem = AudioItem(
                        UUID.randomUUID().toString(),
                        Uri.fromFile(importedFile).toString(),
                        displayName,
                        importedFile.length()
                    )
                    if (QueueStore.addItem(context, importedItem)) {
                        queue.add(importedItem)
                    }
                    tab = 0
                    toolTab = if (isVideo) 1 else 0
                    enqueueConversion()
                    Toast.makeText(context, "Извлекаю аудио в MP3: " + displayName, Toast.LENGTH_LONG).show()
                }
            }
        } catch (error: Exception) {
            Toast.makeText(
                context,
                error.message?.takeIf { it.isNotBlank() } ?: "Не удалось импортировать медиафайл.",
                Toast.LENGTH_LONG
            ).show()
        } finally {
            onExternalIntentHandled(incoming)
        }
    }

    val screenBackdrop = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize()) {
      Box(Modifier.fillMaxSize().background(Brush.linearGradient(appTheme.backgroundColors)).layerBackdrop(screenBackdrop)) {
        Box(Modifier.align(Alignment.TopEnd).offset(x = 100.dp, y = (-100).dp).size(300.dp).background(Brush.radialGradient(listOf(appTheme.glowColor.copy(alpha = .20f), Color.Transparent)), CircleShape))
        Box(Modifier.align(Alignment.BottomStart).offset(x = (-110).dp, y = 90.dp).size(260.dp).background(Brush.radialGradient(listOf(Mint.copy(alpha = .12f), Color.Transparent)), CircleShape))
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            bottomBar = { Spacer(Modifier.height(88.dp)) }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).statusBarsPadding()) {
                AnimatedContent(
                    targetState = tab,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        (fadeIn(tween(190)) + slideInHorizontally(tween(280)) { it / 7 }) togetherWith
                            (fadeOut(tween(150)) + slideOutHorizontally(tween(190)) { -it / 10 })
                    },
                    label = "mainSectionTransition"
                ) { section ->
                    when (section) {
                        0 -> Column(Modifier.fillMaxSize()) {
                            Spacer(Modifier.height(73.dp))
AnimatedContent(
                                targetState = toolTab,
                                modifier = Modifier.weight(1f),
                                transitionSpec = {
                                    if (targetState >= initialState) {
                                        (fadeIn(tween(190)) + slideInHorizontally(tween(260)) { it / 8 }) togetherWith
                                            (fadeOut(tween(140)) + slideOutHorizontally(tween(190)) { -it / 12 })
                                    } else {
                                        (fadeIn(tween(190)) + slideInHorizontally(tween(260)) { -it / 8 }) togetherWith
                                            (fadeOut(tween(140)) + slideOutHorizontally(tween(190)) { it / 12 })
                                    }
                                },
                                label = "converterModeTransition"
                            ) { mode ->
                                when (mode) {
                                    0 -> HomeScreen(
                                        queue, bitrate, running, outputName,
                                        progressPercent, progressDone, progressTotal, progressEtaMs, progressParallelism, progressCurrent,
                                        onAddFiles = { filesPicker.launch(arrayOf("audio/*")) },
                                        onAddFolder = { sourceFolderPicker.launch(null) },
                                        onOpenQueue = { tab = 1 },
                                        onChooseBitrate = { showBitratePicker = true },
                                        onStart = {
                                            if (queue.none { it.status != "Готово" }) {
                                                Toast.makeText(context, "Сначала добавь M4A, MP4 или AVI", Toast.LENGTH_SHORT).show()
                                            } else {
                                                requestConversionStart()
                                            }
                                        },
                                        onStop = { WorkManager.getInstance(context).cancelUniqueWork(ConvertWorker.UNIQUE_WORK) }
                                    )
                                    1 -> VideoToMp3Screen(
                                        videoCount = queue.count { it.name.endsWith(".mp4", true) || it.name.endsWith(".avi", true) },
                                        pendingCount = queue.count {
                                            (it.name.endsWith(".mp4", true) || it.name.endsWith(".avi", true)) && it.status != "Готово"
                                        },
                                        running = running,
                                        progressPercent = progressPercent,
                                        onAdd = { videoFilesPicker.launch(arrayOf("video/*")) },
                                        onConvert = { requestConversionStart() },
                                        onOpenQueue = { tab = 1 }
                                    )
                                    else -> VKDownloadScreen(
                                        workInfo = vkWorkInfo,
                                        onStart = { url, format -> requestVkDownload(url, format) },
                                        onCancel = { WorkManager.getInstance(context).cancelUniqueWork(VKDownloadWorker.UNIQUE_WORK) }
                                    )
                                }
                            }
                        }
                        1 -> QueueScreen(
                            queue.filter { it.status != "Готово" }, running,
                            onRemove = { item ->
                                QueueStore.removeItem(context, item.id)
                                deletePrivateImportedSource(context, item)
                                queue.removeAll { it.id == item.id }
                            },
                            onClear = { showClear = true },
                            onStart = { requestConversionStart() },
                            onAdd = { allMediaPicker.launch(arrayOf("*/*")) }
                        )
                        2 -> ReadyScreen(
                            items = queue.filter { it.status == "Готово" },
                            onOpenFolder = { item -> openOutputFolder(context, item.output) },
                            onPlay = { item -> previewItem = item },
                            onRemove = { item ->
                                QueueStore.removeItem(context, item.id)
                                queue.removeAll { it.id == item.id }
                            }
                        )
                        else -> SettingsScreen(
                            outputName = outputName,
                            outputUri = outputUri,
                            onOutput = { showDestinationChooser = true },
                            onResetOutput = {
                                outputUri = null
                                outputName = "Внутренняя память/Download/Конвертер м4а в мп3"
                                QueueStore.setOutputUri(context, null)
                            },
                            glassAppearance = glassAppearance,
                            onGlassAppearanceChange = ::updateGlassAppearance,
                            appTheme = appTheme,
                            onAppThemeChange = ::updateAppTheme,
                            allFilesAccessGranted = allFilesAccessGranted,
                            onRequestStorageAccess = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
                                    showAllFilesExplanation = true
                                } else {
                                    Toast.makeText(context, "Доступ к файлам уже включён или не требуется на этой версии Android.", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    }
                }
            }
        }
      }
      if (tab == 0) {
        LiquidGlassModeTabs(
            selectedIndex = toolTab,
            onSelect = { toolTab = it },
            blurDp = glassAppearance.blurDp,
            surfaceAlpha = glassAppearance.surfaceAlpha,
            highlightAlpha = glassAppearance.highlightAlpha,
            liquidMode = glassAppearance.liquidMode,
            refractionEnabled = glassAppearance.refractionEnabled,
            backdrop = screenBackdrop,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 18.dp, vertical = 9.dp)
        )
      }
      LiquidGlassNavigationBar(
          selectedIndex = tab,
          onSelect = { tab = it },
          blurDp = glassAppearance.blurDp,
          surfaceAlpha = glassAppearance.surfaceAlpha,
          highlightAlpha = glassAppearance.highlightAlpha,
          liquidMode = glassAppearance.liquidMode,
          refractionEnabled = glassAppearance.refractionEnabled,
          backdrop = screenBackdrop,
          modifier = Modifier
              .align(Alignment.BottomCenter)
              .widthIn(max = 350.dp)
              .padding(horizontal = 10.dp)
              .navigationBarsPadding()
              .padding(bottom = 8.dp)
      )
      previewItem?.let { item ->
          AudioPreviewDialog(item = item, onDismiss = { previewItem = null })
      }
      BitratePickerOverlay(
          visible = showBitratePicker,
          selected = bitrate,
          onDismiss = { showBitratePicker = false },
          onSelect = { value ->
              bitrate = value
              QueueStore.setBitrate(context, value)
              haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              showBitratePicker = false
          }
      )
    }
    if (showClear) AlertDialog(
        onDismissRequest = { showClear = false },
        title = { Text("Очистить очередь?") },
        text = { Text("Готовые MP3 останутся на месте. Будут удалены только записи очереди.") },
        confirmButton = {
            ExpressiveTextButton("Очистить", Pink) {
                if (!running) {
                    queue.filter { it.status != "Готово" }.toList().forEach { item ->
                        deletePrivateImportedSource(context, item)
                        QueueStore.removeItem(context, item.id)
                    }
                    queue.removeAll { it.status != "Готово" }
                }
                showClear = false
            }
        },
        dismissButton = { ExpressiveTextButton("Отмена", Violet) { showClear = false } },
        containerColor = Color(0xFF222238)
    )
    if (showDestinationChooser) AlertDialog(
        onDismissRequest = { showDestinationChooser = false },
        title = { Text("Куда сохранять MP3?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(
                    "Можно выбрать Download, корень памяти или любую другую папку.",
                    color = Muted,
                    fontSize = 12.sp
                )
                OutlinedButton(
                    onClick = {
                        showDestinationChooser = false
                        requestDirectFolder(
                            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath,
                            "Внутренняя память/Download"
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Icon(Icons.Default.Download, null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(9.dp))
                    Text("Папка Download")
                }
                OutlinedButton(
                    onClick = {
                        showDestinationChooser = false
                        requestDirectFolder(
                            Environment.getExternalStorageDirectory().absolutePath,
                            "Корень внутренней памяти"
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Icon(Icons.Default.Storage, null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(9.dp))
                    Text("Корень телефона")
                }
                OutlinedButton(
                    onClick = {
                        showDestinationChooser = false
                        outputPicker.launch(null)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Icon(Icons.Default.FolderOpen, null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(9.dp))
                    Text("Другая папка")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { showDestinationChooser = false }) { Text("Закрыть") }
        },
        containerColor = Color(0xFF222238)
    )
    if (showAllFilesExplanation) AlertDialog(
        onDismissRequest = {
            showAllFilesExplanation = false
            pendingDirectPath = null
            pendingDirectLabel = null
        },
        title = { Text("Нужен полный доступ к файлам") },
        text = {
            Text(
                "Чтобы сохранять прямо в Download или корень телефона на Android 11 и новее, Android требует специальное разрешение «Доступ ко всем файлам». Сейчас откроются системные настройки. Выдай разрешение только если согласен предоставить приложению этот доступ.",
                color = Muted,
                fontSize = 13.sp
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    showAllFilesExplanation = false
                    val specific = Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + context.packageName)
                    )
                    try {
                        allFilesAccessLauncher.launch(specific)
                    } catch (_: Exception) {
                        allFilesAccessLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    }
                }
            ) { Text("Открыть настройки") }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    showAllFilesExplanation = false
                    pendingDirectPath = null
                    pendingDirectLabel = null
                }
            ) { Text("Отмена") }
        },
        containerColor = Color(0xFF222238)
    )
}

@Composable
private fun HomeScreen(
    queue: List<AudioItem>, bitrate: Int, running: Boolean, outputName: String,
    progressPercent: Int, progressDone: Int, progressTotal: Int, progressEtaMs: Long,
    progressParallelism: Int, progressCurrent: String,
    onAddFiles: () -> Unit, onAddFolder: () -> Unit, onOpenQueue: () -> Unit,
    onChooseBitrate: () -> Unit, onStart: () -> Unit, onStop: () -> Unit
) {
    val done = queue.count { it.status == "Готово" }
    val pending = queue.count { it.status != "Готово" }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(17.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("AUDIO WORKSPACE  ·  EXPRESSIVE", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.7.sp)
                    Text("M4A / MP4 / AVI  →  MP3", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.4).sp)
                    Text("Извлечение и конвертация аудио", color = Muted, fontSize = 12.sp)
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
                    if (running) {
                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("КОНВЕРТАЦИЯ В ПРОЦЕССЕ", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                                Spacer(Modifier.weight(1f))
                                Text(progressPercent.coerceIn(0, 100).toString() + "%", color = Mint, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            val animatedProgress by animateFloatAsState(
                                targetValue = progressPercent.coerceIn(0, 100) / 100f,
                                animationSpec = spring(dampingRatio = 0.9f, stiffness = 85f),
                                label = "expressiveQueueProgress"
                            )
                            LinearWavyProgressIndicator(
                                progress = { animatedProgress },
                                modifier = Modifier.fillMaxWidth().height(34.dp),
                                color = Mint,
                                trackColor = Color.White.copy(alpha = 0.12f),
                                wavelength = 34.dp,
                                waveSpeed = 26.dp
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "Обработано " + progressDone.coerceAtMost(progressTotal) + " из " + progressTotal,
                                    color = Muted,
                                    fontSize = 11.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    if (progressEtaMs >= 0L) "Осталось ≈ " + formatEta(progressEtaMs) else "Расчёт времени…",
                                    color = Mint,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            if (progressCurrent.isNotBlank()) {
                                Text(progressCurrent, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                "До " + progressParallelism + " параллельных задач · 75% доступных ядер",
                                color = Violet,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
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
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xCC202035)),
                modifier = Modifier.fillMaxWidth()
                    .border(1.dp, Brush.linearGradient(listOf(Violet.copy(alpha = .24f), Mint.copy(alpha = .12f))), RoundedCornerShape(26.dp))
                    .clickable(onClick = onChooseBitrate)
            ) {
                Row(
                    Modifier.padding(horizontal = 17.dp, vertical = 17.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(46.dp).clip(RoundedCornerShape(16.dp))
                            .background(Brush.linearGradient(listOf(Violet.copy(alpha = .24f), Violet.copy(alpha = .08f)))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Speed, null, tint = Violet, modifier = Modifier.size(25.dp))
                    }
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Качество MP3", color = Muted, fontSize = 12.sp)
                        AnimatedContent(
                            targetState = bitrate,
                            transitionSpec = {
                                (fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 4 }) togetherWith
                                    (fadeOut(tween(120)) + slideOutVertically(tween(120)) { -it / 4 })
                            },
                            label = "qualityLabel"
                        ) { value ->
                            Text(
                                if (value == AutoBitrateResolver.AUTO) "Авто" else "$value кбит/с",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 19.sp
                            )
                        }
                        Text(
                            if (bitrate == AutoBitrateResolver.AUTO) "Подбор для каждого исходного файла" else "Ручной битрейт · нажми, чтобы изменить",
                            color = Muted,
                            fontSize = 10.sp
                        )
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("ИЗМЕНИТЬ", color = Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = .8.sp)
                        Icon(Icons.Default.ArrowForward, null, tint = Violet, modifier = Modifier.size(20.dp))
                    }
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
private fun BitratePickerOverlay(
    visible: Boolean,
    selected: Int,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.fillMaxSize(),
        enter = fadeIn(tween(190)),
        exit = fadeOut(tween(150))
    ) {
        Box(
            Modifier.fillMaxSize()
                .background(Color(0x990A0A14))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(
                Modifier.fillMaxWidth(.90f)
                    .animateEnterExit(
                        enter = expandIn(
                            animationSpec = spring(dampingRatio = .78f, stiffness = 430f),
                            expandFrom = Alignment.Center
                        ) + scaleIn(
                            animationSpec = spring(dampingRatio = .72f, stiffness = 470f),
                            initialScale = .82f
                        ) + slideInVertically(
                            animationSpec = spring(dampingRatio = .78f, stiffness = 430f),
                            initialOffsetY = { it / 8 }
                        ),
                        exit = shrinkOut(tween(145), shrinkTowards = Alignment.Center) +
                            scaleOut(tween(145), targetScale = .92f) +
                            slideOutVertically(tween(145)) { it / 10 }
                    )
                    .clip(RoundedCornerShape(32.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xF32D2945), Color(0xF21C2638), Color(0xF32B203E))
                        )
                    )
                    .border(
                        1.dp,
                        Brush.linearGradient(listOf(Violet.copy(alpha = .58f), Mint.copy(alpha = .24f), Pink.copy(alpha = .26f))),
                        RoundedCornerShape(32.dp)
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .padding(19.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "НАСТРОЙКА КАЧЕСТВА",
                            color = Mint,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.5.sp
                        )
                        Text("Качество MP3", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
                        Text("Выбери режим для конвертации", color = Muted, fontSize = 11.sp)
                    }
                    IconActionButton(Icons.Default.Close, "Закрыть", Violet, onDismiss, size = 42.dp)
                }
                Spacer(Modifier.height(3.dp))
                BitrateOptionRow(
                    value = AutoBitrateResolver.AUTO,
                    selected = selected == AutoBitrateResolver.AUTO,
                    onClick = { onSelect(AutoBitrateResolver.AUTO) }
                )
                BitrateOptionRow(128, selected == 128, onClick = { onSelect(128) })
                BitrateOptionRow(192, selected == 192, onClick = { onSelect(192) })
                BitrateOptionRow(256, selected == 256, onClick = { onSelect(256) })
                BitrateOptionRow(320, selected == 320, onClick = { onSelect(320) })
                Text(
                    "Авто анализирует исходный аудиопоток отдельно для каждого файла.",
                    color = Muted,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(start = 3.dp, top = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun BitrateOptionRow(value: Int, selected: Boolean, onClick: () -> Unit) {
    val automatic = value == AutoBitrateResolver.AUTO
    val tint = if (automatic) Mint else Violet
    val shape = RoundedCornerShape(21.dp)
    val title = when (value) {
        AutoBitrateResolver.AUTO -> "Автоматически"
        else -> "$value кбит/с"
    }
    val description = when (value) {
        AutoBitrateResolver.AUTO -> "Подбор оптимального битрейта по исходнику"
        128 -> "Компактный размер · базовый режим"
        192 -> "Сбалансированный размер и качество"
        256 -> "Высокое качество · больше деталей"
        else -> "Максимальный битрейт MP3"
    }
    Row(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(
                if (selected) Brush.linearGradient(listOf(tint.copy(alpha = .21f), tint.copy(alpha = .09f)))
                else Brush.linearGradient(listOf(Color.White.copy(alpha = .045f), Color.White.copy(alpha = .025f)))
            )
            .border(
                1.dp,
                if (selected) tint.copy(alpha = .65f) else Color.White.copy(alpha = .055f),
                shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(39.dp).clip(RoundedCornerShape(14.dp)).background(tint.copy(alpha = if (selected) .22f else .10f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (automatic) Icons.Default.AutoAwesome else Icons.Default.GraphicEq,
                null,
                tint = tint,
                modifier = Modifier.size(21.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(description, color = Muted, fontSize = 10.sp)
        }
        if (selected) {
            Icon(Icons.Default.CheckCircle, null, tint = tint, modifier = Modifier.size(22.dp))
        } else {
            Icon(Icons.Default.ChevronRight, null, tint = Muted.copy(alpha = .6f), modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun NavigationAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp))
            .background(if (selected) tint.copy(alpha = .16f) else Color.Transparent)
            .softGlow(tint, onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(icon, null, tint = if (selected) tint else Muted, modifier = Modifier.size(20.dp))
        Text(label, color = if (selected) Color.White else Muted, fontSize = 10.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun IconActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    tint: Color,
    onClick: () -> Unit,
    enabled: Boolean = true,
    size: androidx.compose.ui.unit.Dp = 44.dp,
    iconSize: androidx.compose.ui.unit.Dp = 20.dp
) {
    val tapModifier = if (enabled) Modifier.softGlow(tint, onClick) else Modifier
    Box(
        Modifier.size(size).clip(RoundedCornerShape(15.dp))
            .background(tint.copy(alpha = if (enabled) .10f else .035f))
            .then(tapModifier),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, description, tint = if (enabled) tint else Muted.copy(alpha = .4f), modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun ExpressiveTextButton(
    text: String,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier.clip(RoundedCornerShape(15.dp))
            .background(tint.copy(alpha = .10f))
            .border(1.dp, tint.copy(alpha = .22f), RoundedCornerShape(15.dp))
            .softGlow(tint, onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, color = tint, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
    }
}

@Composable
private fun BitrateChip(value: Int, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(44.dp).clip(RoundedCornerShape(15.dp))
            .background(if (selected) Violet.copy(alpha = .20f) else Color(0xFF28283D))
            .border(1.dp, if (selected) Violet.copy(alpha = .55f) else Color.Transparent, RoundedCornerShape(15.dp))
            .softGlow(Violet, onClick)
            .padding(horizontal = 9.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selected) {
            Icon(Icons.Default.Check, null, tint = Violet, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(3.dp))
        }
        Text(value.toString(), color = if (selected) Color.White else Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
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
            IconActionButton(Icons.Default.Add, "Добавить", Violet, onAdd)
            IconActionButton(Icons.Default.ClearAll, "Очистить", Pink, onClear, enabled = queue.isNotEmpty() && !running)
        }
        if (queue.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.AudioFile, null, tint = Violet, modifier = Modifier.size(54.dp))
                    Text("Очередь пока пуста", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("Добавь M4A-файлы или открой вкладку MP4", color = Muted, fontSize = 12.sp)
                    ExpressiveButton("Добавить файлы", Icons.Default.Add, Violet, Modifier.fillMaxWidth(.7f), onAdd)
                }
            }
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                items(queue, key = { it.id }) { item -> QueueRow(item, canRemove = !running) { onRemove(item) } }
            }
            ExpressiveButton(if (running) "Добавить ожидающие файлы" else "Начать конвертацию", if (running) Icons.Default.Add else Icons.Default.PlayArrow, Mint, Modifier.fillMaxWidth().padding(bottom = 14.dp), onStart)
        }
    }
}

@Composable
private fun QueueRow(item: AudioItem, canRemove: Boolean, onRemove: () -> Unit) {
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
                if (item.status == "Конвертируется" || item.progress in 1..99) {
                    LinearWavyProgressIndicator(
                        progress = { item.progress.coerceIn(0, 100) / 100f },
                        modifier = Modifier.fillMaxWidth().height(13.dp),
                        color = Violet,
                        trackColor = Color.White.copy(alpha = 0.10f),
                        wavelength = 18.dp
                    )
                    Text(item.progress.coerceIn(0, 100).toString() + "%", color = Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                if (item.output.isNotBlank()) Text(item.output, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconActionButton(Icons.Default.Delete, "Удалить", Muted, onRemove, enabled = canRemove, size = 40.dp, iconSize = 18.dp)
        }
    }
}

@Composable
private fun SettingsScreen(
    outputName: String,
    outputUri: String?,
    onOutput: () -> Unit,
    onResetOutput: () -> Unit,
    glassAppearance: GlassAppearance,
    onGlassAppearanceChange: (GlassAppearance) -> Unit,
    appTheme: ConverterAppTheme,
    onAppThemeChange: (ConverterAppTheme) -> Unit,
    allFilesAccessGranted: Boolean,
    onRequestStorageAccess: () -> Unit
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Text("Настройки", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp))
        Text("Папка, темы и внешний вид приложения", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 18.dp))
        AppThemeSettings(theme = appTheme, onThemeChange = onAppThemeChange)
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
                if (outputUri != null) ExpressiveTextButton("Сбросить папку", Pink, Modifier.align(Alignment.End), onResetOutput)
                Text("По умолчанию: общая папка Download/Конвертер м4а в мп3 во внутренней памяти телефона.", color = Muted, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color(0xC31F2033)), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.FolderOpen, null, tint = Mint)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text("Доступ к файлам", color = Color.White, fontWeight = FontWeight.Bold)
                        Text(
                            if (allFilesAccessGranted) "Доступ включён · Download доступен"
                            else "Нужен для прямого сохранения в Download и выбранные папки",
                            color = Muted,
                            fontSize = 10.sp
                        )
                    }
                    Icon(if (allFilesAccessGranted) Icons.Default.CheckCircle else Icons.Default.Lock, null,
                        tint = if (allFilesAccessGranted) Mint else Pink)
                }
                ExpressiveButton(
                    if (allFilesAccessGranted) "Проверить доступ" else "Разрешить доступ",
                    Icons.Default.FolderOpen, Mint, Modifier.fillMaxWidth(), onRequestStorageAccess, outlined = true
                )
            }
        }
        Spacer(Modifier.height(15.dp))
        GlassAppearanceSettings(
            appearance = glassAppearance,
            onChange = onGlassAppearanceChange
        )
        Spacer(Modifier.height(15.dp))
        UpdateCard()
        Spacer(Modifier.height(15.dp))
        Card(shape = RoundedCornerShape(26.dp), colors = CardDefaults.cardColors(containerColor = Color(0xC31F2033)), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("О приложении", color = Color.White, fontWeight = FontWeight.Bold)
                Text("Конвертер медиа · 1.6.4", color = Violet, fontSize = 13.sp)
                Text("Локальная пакетная конвертация M4A и MP4, загрузка VK в AVI, очередь задач и встроенное обновление приложения.", color = Muted, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

internal data class AudioItem(
    val id: String,
    val uri: String,
    val name: String,
    val size: Long,
    val status: String = "В очереди",
    val output: String = "",
    val progress: Int = 0
)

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
                AudioItem(
                    o.getString("id"), o.getString("uri"), o.getString("name"),
                    o.optLong("size"), o.optString("status", "В очереди"),
                    o.optString("output"), o.optInt("progress", if (o.optString("status") == "Готово") 100 else 0)
                )
            }
        }.getOrDefault(emptyList())
    }
    @Synchronized
    fun addItem(context: android.content.Context, item: AudioItem): Boolean {
        val current = read(context).toMutableList()
        if (current.any { it.uri == item.uri }) return false
        current.add(item)
        write(context, current)
        return true
    }

    @Synchronized
    fun removeItem(context: android.content.Context, id: String) {
        write(context, read(context).filterNot { it.id == id })
    }

    @Synchronized
    fun clear(context: android.content.Context) {
        write(context, emptyList())
    }

    @Synchronized
    private fun write(context: android.content.Context, items: List<AudioItem>) {
        val array = org.json.JSONArray()
        items.forEach { item -> array.put(org.json.JSONObject().put("id", item.id).put("uri", item.uri).put("name", item.name)
            .put("size", item.size).put("status", item.status).put("output", item.output)
            .put("progress", item.progress.coerceIn(0, 100))) }
        prefs(context).edit().putString(KEY_QUEUE, array.toString()).apply()
    }
    @Synchronized
    fun updateItem(context: android.content.Context, id: String, transform: (AudioItem) -> AudioItem) {
        val current = read(context).toMutableList()
        val index = current.indexOfFirst { it.id == id }
        if (index >= 0) {
            current[index] = transform(current[index])
            write(context, current)
        }
    }
    fun bitrate(context: android.content.Context) = prefs(context).getInt(KEY_BITRATE, AutoBitrateResolver.AUTO)
    fun setBitrate(context: android.content.Context, value: Int) { prefs(context).edit().putInt(KEY_BITRATE, value).apply() }
    fun outputUri(context: android.content.Context) = prefs(context).getString(KEY_OUTPUT, null)
    fun setOutputUri(context: android.content.Context, value: String?) { prefs(context).edit().putString(KEY_OUTPUT, value).apply() }
}


private fun extractIncomingMediaUri(intent: Intent): Uri? {
    if (intent.action == Intent.ACTION_VIEW) return intent.data
    if (intent.action == Intent.ACTION_SEND) {
        val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        return streamUri ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
    }
    return null
}

private fun deletePrivateImportedSource(context: android.content.Context, item: AudioItem) {
    val uri = Uri.parse(item.uri)
    if (uri.scheme != "file") return
    val source = runCatching { File(uri.path ?: return).canonicalFile }.getOrNull() ?: return
    val ownedDirectory = runCatching {
        File(context.filesDir, "incoming_m4a").canonicalFile
    }.getOrNull() ?: return
    if (source.parentFile == ownedDirectory && source.isFile) {
        source.delete()
    }
}

private fun copyIncomingMedia(context: android.content.Context, sourceUri: Uri, displayName: String): File {
    val directory = File(context.filesDir, "incoming_m4a")
    if (!directory.exists() && !directory.mkdirs()) error("Не удалось создать временную папку для M4A.")
    val safeName = displayName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
    val destination = File(directory, UUID.randomUUID().toString() + "_" + safeName)
    try {
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            destination.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Файловый менеджер не передал доступ к M4A.")
        if (!destination.isFile || destination.length() == 0L) error("Полученный M4A-файл пуст.")
        return destination
    } catch (error: Exception) {
        destination.delete()
        throw error
    }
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
private fun scanSupportedMedia(context: android.content.Context, treeUri: Uri): List<Uri> {
    val result = mutableListOf<Uri>()
    val root = runCatching { DocumentFile.fromTreeUri(context, treeUri) }.getOrNull() ?: return result
    val supported = setOf(".m4a", ".mp4", ".avi")
    val folders = java.util.ArrayDeque<DocumentFile>()
    folders.addLast(root)
    while (folders.isNotEmpty()) {
        val folder = folders.removeFirst()
        val children = runCatching { folder.listFiles().toList() }.getOrDefault(emptyList())
        children.forEach { file ->
            when {
                file.isDirectory -> folders.addLast(file)
                file.isFile && file.name?.let { name -> supported.any { name.endsWith(it, true) } } == true -> result.add(file.uri)
            }
        }
    }
    return result
}
private fun formatSize(bytes: Long): String = when {
    bytes <= 0 -> "Размер неизвестен"
    bytes < 1024 * 1024 -> (bytes / 1024).toString() + " КБ"
    else -> String.format(java.util.Locale.US, "%.1f МБ", bytes / 1024.0 / 1024.0)
}


private fun formatEta(milliseconds: Long): String {
    if (milliseconds < 0L) return "—"
    val totalSeconds = (milliseconds / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}
