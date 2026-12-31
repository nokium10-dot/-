package com.pirtech.wavamp

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

private val Background = Color(0xFF080D12)
private val Panel = Color(0xFF121B24)
private val PanelRaised = Color(0xFF192630)
private val TextMain = Color(0xFFE8F0E7)
private val TextMuted = Color(0xFF8C9B9A)
private val Lime = Color(0xFFB7E332)
private val Orange = Color(0xFFF4A340)
private val Cyan = Color(0xFF57D9D0)

private val AudioExtensions = setOf(
    "mp3", "m4a", "m4b", "m4p", "mp4", "aac", "ac3", "eac3", "aiff", "aif",
    "alac", "ape", "amr", "au", "caf", "dff", "dsf", "dts", "flac", "mka",
    "mkv", "mid", "midi", "m4r", "m4v", "mpc", "oga", "ogg", "opus", "ra",
    "ram", "spx", "tta", "tak", "wav", "wave", "wma", "wv", "3ga"
)

private data class SavedPlaylist(val name: String, val uris: List<String>)
private data class RadioStation(val name: String, val url: String)

class MainActivity : ComponentActivity() {
    private var playbackService by mutableStateOf<PlaybackService?>(null)
    private var bound = false

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            playbackService = (binder as? PlaybackService.LocalBinder)?.service
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            playbackService = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { WavampApp(playbackService) }
    }

    override fun onStart() {
        super.onStart()
        bound = bindService(Intent(this, PlaybackService::class.java), serviceConnection, Context.BIND_AUTO_CREATE)
    }

    override fun onStop() {
        if (bound) {
            unbindService(serviceConnection)
            bound = false
        }
        playbackService = null
        super.onStop()
    }
}

@Composable
private fun WavampApp(service: PlaybackService?) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("wavamp_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val fallbackFlow = remember { MutableStateFlow(PlayerState()) }
    val playerState by (service?.state ?: fallbackFlow).collectAsState()
    var tracks by remember { mutableStateOf<List<AudioTrack>>(emptyList()) }
    var folderUri by remember { mutableStateOf(prefs.getString("music_folder", null)) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var searchText by rememberSaveable { mutableStateOf("") }
    var selectedTab by rememberSaveable { mutableStateOf("Главная") }
    var themeIndex by rememberSaveable { mutableIntStateOf(prefs.getInt("theme", 0)) }
    var isScanning by remember { mutableStateOf(false) }
    var playlists by remember { mutableStateOf(loadPlaylists(prefs.getString("playlists", "[]") ?: "[]")) }
    var stations by remember { mutableStateOf(loadStations(prefs.getString("stations", "[]") ?: "[]")) }
    var showPlaylistDialog by remember { mutableStateOf(false) }
    var showRadioDialog by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var sleepJob by remember { mutableStateOf<Job?>(null) }
    var selectedPlaylist by remember { mutableStateOf<String?>(null) }
    var toastText by remember { mutableStateOf<String?>(null) }

    val accent = when (themeIndex) {
        1 -> Cyan
        2 -> Color(0xFFBB91FF)
        3 -> Orange
        else -> Lime
    }
    val scheme = darkColorScheme(
        primary = accent,
        secondary = Orange,
        background = Background,
        surface = Panel,
        surfaceVariant = PanelRaised,
        onPrimary = Background,
        onBackground = TextMain,
        onSurface = TextMain,
        onSurfaceVariant = TextMuted
    )

    suspend fun refreshFromUri(uriString: String) {
        isScanning = true
        tracks = scanAudioFolder(context, Uri.parse(uriString))
        isScanning = false
        toastText = "Найдено файлов: " + tracks.size
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) { }
            folderUri = uri.toString()
            prefs.edit().putString("music_folder", folderUri).apply()
            scope.launch { refreshFromUri(uri.toString()) }
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val imported = withContext(Dispatchers.IO) {
                    uris.map { uri ->
                        try {
                            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        } catch (_: Exception) { }
                        val fileName = DocumentFile.fromSingleUri(context, uri)?.name ?: "Аудиофайл"
                        val fallbackTitle = fileName.substringBeforeLast('.', fileName)
                        var title = fallbackTitle
                        var artist = "Неизвестный исполнитель"
                        var album = "Без альбома"
                        var duration = 0L
                        val retriever = MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(context, uri)
                            title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() } ?: fallbackTitle
                            artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() } ?: artist
                            album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() } ?: album
                            duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                        } catch (_: Exception) {
                        } finally {
                            try { retriever.release() } catch (_: Exception) { }
                        }
                        AudioTrack(uri.toString(), title, artist, album, duration)
                    }
                }
                val unique = imported.filter { candidate -> tracks.none { it.uri == candidate.uri } }
                tracks = tracks + unique
                selectedTab = "Медиатека"
                toastText = if (unique.isEmpty()) "Эти файлы уже есть в медиатеке" else "Добавлено файлов: ${unique.size}"
            }
        }
    }

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        folderUri?.let { refreshFromUri(it) }
    }

    fun playTrack(index: Int, source: List<AudioTrack> = tracks) {
        val target = service
        if (target == null || source.isEmpty() || index !in source.indices) {
            toastText = "Плеер ещё запускается"
            return
        }
        ContextCompat.startForegroundService(context, Intent(context, PlaybackService::class.java))
        target.play(source[index], source, index)
        selectedTab = "Главная"
    }

    fun savePlaylists(updated: List<SavedPlaylist>) {
        playlists = updated
        prefs.edit().putString("playlists", encodePlaylists(updated)).apply()
    }

    fun saveStations(updated: List<RadioStation>) {
        stations = updated
        prefs.edit().putString("stations", encodeStations(updated)).apply()
    }

    MaterialTheme(colorScheme = scheme) {
        Box(Modifier.fillMaxSize().background(Background)) {
            Column(Modifier.fillMaxSize()) {
                Header(
                    accent = accent,
                    searching = searching,
                    searchText = searchText,
                    onSearchToggle = { searching = !searching; if (!searching) searchText = "" },
                    onSearchChange = { searchText = it },
                    onSettings = { selectedTab = "Настройки" },
                    onQueue = { selectedTab = "Очередь" },
                    onOpenFiles = { audioPicker.launch(arrayOf("audio/*", "application/octet-stream")) }
                )
                when (selectedTab) {
                    "Медиатека" -> LibraryScreen(
                        tracks = tracks.filter {
                            searchText.isBlank() ||
                                it.title.contains(searchText, true) ||
                                it.artist.contains(searchText, true) ||
                                it.album.contains(searchText, true)
                        },
                        allCount = tracks.size,
                        isScanning = isScanning,
                        accent = accent,
                        onChooseFolder = { folderPicker.launch(null) },
                        onRefresh = { folderUri?.let { uri -> scope.launch { refreshFromUri(uri) } } },
                        onPlay = { index -> playTrack(index, tracks.filter {
                            searchText.isBlank() ||
                                it.title.contains(searchText, true) ||
                                it.artist.contains(searchText, true) ||
                                it.album.contains(searchText, true)
                        }) },
                        onAddToPlaylist = { track ->
                            if (playlists.isEmpty()) showPlaylistDialog = true
                            else savePlaylists(playlists.mapIndexed { i, p ->
                                if (i == 0) p.copy(uris = (p.uris + track.uri).distinct()) else p
                            })
                            toastText = if (playlists.isEmpty()) "Создай плейлист" else "Добавлено в первый плейлист"
                        }
                    )
                    "Плейлисты" -> PlaylistScreen(
                        playlists = playlists,
                        tracks = tracks,
                        selected = selectedPlaylist,
                        accent = accent,
                        onCreate = { showPlaylistDialog = true },
                        onSelect = { selectedPlaylist = if (selectedPlaylist == it) null else it },
                        onPlay = { playlist ->
                            val list = playlist.uris.mapNotNull { uri -> tracks.firstOrNull { it.uri == uri } }
                            if (list.isNotEmpty()) playTrack(0, list) else toastText = "В этом плейлисте пока нет доступных треков"
                        },
                        onRemove = { name -> savePlaylists(playlists.filterNot { it.name == name }) }
                    )
                    "Радио" -> RadioScreen(
                        stations = stations,
                        accent = accent,
                        onAdd = { showRadioDialog = true },
                        onPlay = { station ->
                            val radioTracks = stations.map { AudioTrack(it.url, it.name, "Интернет-радио", isStream = true) }
                            val index = stations.indexOf(station).coerceAtLeast(0)
                            playTrack(index, radioTracks)
                        },
                        onRemove = { station -> saveStations(stations - station) }
                    )
                    "Звук" -> SoundScreen(service, accent, onSleep = { showSleepDialog = true })
                    "Настройки" -> SettingsScreen(
                        themeIndex = themeIndex,
                        accent = accent,
                        folderUri = folderUri,
                        onTheme = {
                            themeIndex = it
                            prefs.edit().putInt("theme", it).apply()
                        },
                        onFolder = { folderPicker.launch(null) },
                        onRescan = { folderUri?.let { uri -> scope.launch { refreshFromUri(uri) } } },
                        onSleep = { showSleepDialog = true }
                    )
                    "Очередь" -> QueueScreen(
                        state = playerState,
                        queue = tracks,
                        accent = accent,
                        onPlay = { index -> playTrack(index) },
                        onBack = { selectedTab = "Главная" }
                    )
                    else -> HomeScreen(
                        state = playerState,
                        tracks = tracks,
                        accent = accent,
                        onPickFolder = { folderPicker.launch(null) },
                        onPlay = { index -> playTrack(index) },
                        onToggle = { service?.togglePlay() },
                        onPrevious = { service?.previous() },
                        onNext = { service?.next() },
                        onSeek = { service?.seekTo(it) },
                        onShuffle = { service?.setShuffle(!playerState.shuffle) },
                        onRepeat = { service?.cycleRepeat() },
                        onQueue = { selectedTab = "Очередь" },
                        onEqualizer = { selectedTab = "Звук" },
                        onSleep = { showSleepDialog = true }
                    )
                }
                MiniPlayer(
                    state = playerState,
                    accent = accent,
                    onToggle = { service?.togglePlay() },
                    onOpen = { selectedTab = "Главная" }
                )
                BottomTabs(
                    selected = selectedTab,
                    accent = accent,
                    onSelect = { selectedTab = it }
                )
            }

            if (showPlaylistDialog) {
                TextEntryDialog(
                    title = "Новый плейлист",
                    hint = "Название плейлиста",
                    accent = accent,
                    onDismiss = { showPlaylistDialog = false },
                    onSave = { name ->
                        if (name.isNotBlank()) savePlaylists(playlists + SavedPlaylist(name.trim(), emptyList()))
                        showPlaylistDialog = false
                    }
                )
            }
            if (showRadioDialog) {
                RadioEntryDialog(
                    accent = accent,
                    onDismiss = { showRadioDialog = false },
                    onSave = { name, url ->
                        if (name.isNotBlank() && url.startsWith("http")) {
                            saveStations(stations + RadioStation(name.trim(), url.trim()))
                            showRadioDialog = false
                        } else toastText = "Укажи название и прямую http/https-ссылку на поток"
                    }
                )
            }
            if (showSleepDialog) {
                AlertDialog(
                    onDismissRequest = { showSleepDialog = false },
                    containerColor = PanelRaised,
                    title = { Text("Таймер сна", color = TextMain) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(15, 30, 45, 60, 90).forEach { minutes ->
                                OutlinedButton(
                                    onClick = {
                                        sleepJob?.cancel()
                                        sleepJob = scope.launch {
                                            delay(minutes * 60_000L)
                                            service?.stopPlayback()
                                            toastText = "Таймер завершил воспроизведение"
                                        }
                                        showSleepDialog = false
                                        toastText = "Остановка через " + minutes + " мин."
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(minutes.toString() + " минут") }
                            }
                            TextButton(onClick = {
                                sleepJob?.cancel()
                                sleepJob = null
                                showSleepDialog = false
                                toastText = "Таймер отменён"
                            }) { Text("Отменить таймер") }
                        }
                    },
                    confirmButton = { TextButton(onClick = { showSleepDialog = false }) { Text("Закрыть") } }
                )
            }
            toastText?.let { message ->
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 90.dp, start = 18.dp, end = 18.dp),
                    color = PanelRaised,
                    shape = RoundedCornerShape(14.dp),
                    shadowElevation = 8.dp
                ) {
                    Row(
                        Modifier.clickable { toastText = null }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(message, color = TextMain, fontSize = 13.sp)
                        Spacer(Modifier.width(10.dp))
                        Icon(Icons.Default.Close, null, tint = accent, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(
    accent: Color,
    searching: Boolean,
    searchText: String,
    onSearchToggle: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSettings: () -> Unit,
    onQueue: () -> Unit,
    onOpenFiles: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().background(Color(0xFF0D151D)).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(accent),
            contentAlignment = Alignment.Center
        ) {
            Text("W", fontSize = 27.sp, fontWeight = FontWeight.Black, color = Background)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("WAVAMP", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            Text("MUSIC PLAYER  •  CLASSIC MODE", color = accent, fontSize = 8.sp, letterSpacing = 1.1.sp)
        }
        if (searching) {
            OutlinedTextField(
                value = searchText,
                onValueChange = onSearchChange,
                modifier = Modifier.weight(1.3f).height(48.dp),
                singleLine = true,
                placeholder = { Text("Поиск", fontSize = 12.sp) }
            )
        }
        IconButton(onClick = onSearchToggle) { Icon(Icons.Default.Search, "Поиск", tint = accent) }
        IconButton(onClick = onOpenFiles) { Icon(Icons.Default.AddCircleOutline, "Добавить аудиофайлы", tint = accent) }
        IconButton(onClick = onQueue) { Icon(Icons.Default.QueueMusic, "Очередь", tint = TextMain) }
        IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Настройки", tint = TextMain) }
    }
}

@Composable
private fun HomeScreen(
    state: PlayerState,
    tracks: List<AudioTrack>,
    accent: Color,
    onPickFolder: () -> Unit,
    onPlay: (Int) -> Unit,
    onToggle: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onQueue: () -> Unit,
    onEqualizer: () -> Unit,
    onSleep: () -> Unit
) {
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("ТВОЯ МУЗЫКА", color = accent, fontSize = 10.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                    Text("Добро пожаловать", color = TextMain, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                }
                Surface(color = Panel, shape = RoundedCornerShape(10.dp)) {
                    Text("LOCAL  •  " + tracks.size, color = TextMuted, fontSize = 10.sp, modifier = Modifier.padding(10.dp))
                }
            }
        }
        item {
            NowPlayingCard(
                state = state,
                accent = accent,
                onToggle = onToggle,
                onPrevious = onPrevious,
                onNext = onNext,
                onSeek = onSeek,
                onShuffle = onShuffle,
                onRepeat = onRepeat,
                onQueue = onQueue,
                onEqualizer = onEqualizer,
                onSleep = onSleep
            )
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Недавно добавлено", color = TextMain, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(tracks.size.toString() + " треков", color = TextMuted, fontSize = 11.sp)
            }
        }
        if (tracks.isEmpty()) {
            item {
                EmptyCard(
                    accent = accent,
                    title = "Медиатека пока пуста",
                    subtitle = "Выбери папку с музыкой. Wavamp просканирует вложенные папки и соберёт аудиофайлы.",
                    button = "Выбрать папку с музыкой",
                    onClick = onPickFolder
                )
            }
        } else {
            itemsIndexed(tracks.take(8)) { index, track ->
                TrackRow(track, accent, index + 1, onClick = { onPlay(index) }, onMore = onQueue)
            }
        }
    }
}

@Composable
private fun NowPlayingCard(
    state: PlayerState,
    accent: Color,
    onToggle: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onQueue: () -> Unit,
    onEqualizer: () -> Unit,
    onSleep: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Panel),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("СЕЙЧАС ИГРАЕТ", color = accent, fontSize = 10.sp, letterSpacing = 1.8.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(if (state.isPlaying) "● LIVE" else "● READY", color = if (state.isPlaying) accent else TextMuted, fontSize = 9.sp)
            }
            Spacer(Modifier.height(12.dp))
            Visualizer(accent, Modifier.fillMaxWidth().height(78.dp), state.isPlaying)
            Spacer(Modifier.height(14.dp))
            Text(state.track?.title ?: "Выбери свой первый трек", color = TextMain, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(state.track?.artist ?: "Твоя музыка — твои правила", color = TextMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
            val duration = state.durationMs.coerceAtLeast(1L)
            Slider(
                value = (state.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f),
                onValueChange = { onSeek((it * duration).toLong()) },
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = PanelRaised)
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(state.positionMs), color = TextMuted, fontSize = 10.sp)
                Text(formatTime(state.durationMs), color = TextMuted, fontSize = 10.sp)
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onShuffle) {
                    Icon(Icons.Default.Shuffle, "Перемешать", tint = if (state.shuffle) accent else TextMuted)
                }
                IconButton(onClick = onPrevious, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.SkipPrevious, "Предыдущий трек", tint = TextMain, modifier = Modifier.size(32.dp))
                }
                IconButton(onClick = onToggle, modifier = Modifier.size(62.dp).clip(CircleShape).background(accent)) {
                    Icon(
                        if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        if (state.isPlaying) "Пауза" else "Играть",
                        tint = Background,
                        modifier = Modifier.size(38.dp)
                    )
                }
                IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.SkipNext, "Следующий трек", tint = TextMain, modifier = Modifier.size(32.dp))
                }
                IconButton(onClick = onRepeat) {
                    Icon(Icons.Default.Repeat, "Повтор", tint = if (state.repeatMode != 0) accent else TextMuted)
                }
            }
            HorizontalDivider(color = PanelRaised, modifier = Modifier.padding(vertical = 8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TinyAction(Icons.Default.QueueMusic, "Очередь", onQueue)
                TinyAction(Icons.Default.Equalizer, "Эквалайзер", onEqualizer)
                TinyAction(Icons.Default.Timer, "Таймер", onSleep)
                TinyAction(Icons.Default.Speed, String.format(Locale.US, "%.2fx", state.speed)) { }
            }
        }
    }
}

@Composable
private fun Visualizer(accent: Color, modifier: Modifier = Modifier, active: Boolean) {
    val transition = rememberInfiniteTransition(label = "viz")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "phase"
    )
    Canvas(modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF091117))) {
        val bars = 44
        val gap = size.width / (bars * 1.7f)
        val barWidth = gap * 0.72f
        for (i in 0 until bars) {
            val wave = kotlin.math.abs(kotlin.math.sin((i * 0.43f) + phase * 4.0f))
            val base = if (active) 0.18f + wave * 0.77f else 0.16f + wave * 0.2f
            val h = size.height * base
            val x = i * (barWidth + gap)
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(accent, Orange)),
                topLeft = androidx.compose.ui.geometry.Offset(x, (size.height - h) / 2f),
                size = androidx.compose.ui.geometry.Size(barWidth, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth)
            )
        }
    }
}

@Composable
private fun TinyAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, tint = TextMuted, modifier = Modifier.size(19.dp))
        Text(label, color = TextMuted, fontSize = 9.sp)
    }
}

@Composable
private fun LibraryScreen(
    tracks: List<AudioTrack>,
    allCount: Int,
    isScanning: Boolean,
    accent: Color,
    onChooseFolder: () -> Unit,
    onRefresh: () -> Unit,
    onPlay: (Int) -> Unit,
    onAddToPlaylist: (AudioTrack) -> Unit
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp, bottom = 10.dp)) {
            Column(Modifier.weight(1f)) {
                Text("МЕДИАТЕКА", color = accent, fontSize = 10.sp, letterSpacing = 2.sp)
                Text("Все треки", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(tracks.size.toString() + " из " + allCount, color = TextMuted, fontSize = 11.sp)
            }
            IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Обновить", tint = accent) }
            IconButton(onClick = onChooseFolder) { Icon(Icons.Default.FolderOpen, "Выбрать папку", tint = TextMain) }
        }
        if (isScanning) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = accent)
        }
        if (tracks.isEmpty()) {
            EmptyCard(
                accent = accent,
                title = "Файлы не найдены",
                subtitle = "Выбери музыкальную папку или нажми обновить.",
                button = "Открыть папку",
                onClick = onChooseFolder
            )
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(tracks) { index, track ->
                    TrackRow(track, accent, index + 1, onClick = { onPlay(index) }, onMore = { onAddToPlaylist(track) })
                }
            }
        }
    }
}

@Composable
private fun TrackRow(track: AudioTrack, accent: Color, index: Int, onClick: () -> Unit, onMore: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(9.dp)).background(PanelRaised), contentAlignment = Alignment.Center) {
            Text(index.toString().padStart(2, '0'), color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, color = TextMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist + "  •  " + track.album, color = TextMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(formatTime(track.durationMs), color = TextMuted, fontSize = 10.sp)
        IconButton(onClick = onMore, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Default.MoreVert, "Добавить", tint = accent, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun PlaylistScreen(
    playlists: List<SavedPlaylist>,
    tracks: List<AudioTrack>,
    selected: String?,
    accent: Color,
    onCreate: () -> Unit,
    onSelect: (String) -> Unit,
    onPlay: (SavedPlaylist) -> Unit,
    onRemove: (String) -> Unit
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.padding(top = 12.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("ТВОИ ПОДБОРКИ", color = accent, fontSize = 10.sp, letterSpacing = 2.sp)
                Text("Плейлисты", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
            FilledTonalButton(onClick = onCreate, colors = ButtonDefaults.filledTonalButtonColors(containerColor = accent, contentColor = Background)) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(4.dp))
                Text("Создать")
            }
        }
        if (playlists.isEmpty()) {
            EmptyCard(accent, "Здесь будет твоя музыка", "Создай плейлист и добавляй в него любимые треки из медиатеки.", "Создать плейлист", onCreate)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(playlists) { _, playlist ->
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.fillMaxWidth().clickable { onSelect(playlist.name) }.padding(13.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.PlaylistPlay, null, tint = accent, modifier = Modifier.size(27.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(playlist.name, color = TextMain, fontWeight = FontWeight.SemiBold)
                                    Text(playlist.uris.size.toString() + " треков", color = TextMuted, fontSize = 10.sp)
                                }
                                IconButton(onClick = { onPlay(playlist) }) { Icon(Icons.Default.PlayArrow, "Играть", tint = accent) }
                                IconButton(onClick = { onRemove(playlist.name) }) { Icon(Icons.Default.DeleteOutline, "Удалить", tint = TextMuted) }
                            }
                            AnimatedVisibility(visible = selected == playlist.name) {
                                Column {
                                    playlist.uris.take(10).forEach { uri ->
                                        val track = tracks.firstOrNull { it.uri == uri }
                                        Text(
                                            track?.title ?: "Файл недоступен",
                                            color = TextMuted,
                                            fontSize = 11.sp,
                                            modifier = Modifier.padding(start = 38.dp, top = 5.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RadioScreen(
    stations: List<RadioStation>,
    accent: Color,
    onAdd: () -> Unit,
    onPlay: (RadioStation) -> Unit,
    onRemove: (RadioStation) -> Unit
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.padding(top = 12.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("ОНЛАЙН", color = accent, fontSize = 10.sp, letterSpacing = 2.sp)
                Text("Радиостанции", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
            FilledTonalButton(onClick = onAdd, colors = ButtonDefaults.filledTonalButtonColors(containerColor = accent, contentColor = Background)) {
                Icon(Icons.Default.Add, null)
                Text("Добавить")
            }
        }
        if (stations.isEmpty()) {
            EmptyCard(accent, "Добавь своё радио", "Вставь прямую ссылку на аудиопоток. Станции сохраняются на устройстве.", "Добавить станцию", onAdd)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(stations) { _, station ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(40.dp).clip(CircleShape).background(PanelRaised), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Radio, null, tint = accent)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(station.name, color = TextMain, fontWeight = FontWeight.SemiBold)
                            Text(station.url, color = TextMuted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { onPlay(station) }) { Icon(Icons.Default.PlayArrow, "Слушать", tint = accent) }
                        IconButton(onClick = { onRemove(station) }) { Icon(Icons.Default.DeleteOutline, "Удалить", tint = TextMuted) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SoundScreen(service: PlaybackService?, accent: Color, onSleep: () -> Unit) {
    var preset by remember { mutableIntStateOf(0) }
    var volume by remember { mutableFloatStateOf(100f) }
    var speed by remember { mutableFloatStateOf(1f) }
    var eqValues by remember { mutableStateOf(List(10) { 0f }) }
    val presetNames = remember(service) {
        val count = service?.getEqualizerPresetCount() ?: 0
        (0 until count).map { service?.getEqualizerPresetName(it) ?: "Пресет " + (it + 1) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("НАСТРОЙКА ЗВУКА", color = accent, fontSize = 10.sp, letterSpacing = 2.sp, modifier = Modifier.padding(top = 12.dp))
        Text("Эквалайзер", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(14.dp)) {
                Text("ПРЕСЕТ", color = accent, fontSize = 10.sp, letterSpacing = 1.2.sp)
                var expanded by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(presetNames.getOrNull(preset) ?: "Ручной эквалайзер", modifier = Modifier.weight(1f))
                        Icon(Icons.Default.ArrowDropDown, null)
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        presetNames.forEachIndexed { index, name ->
                            DropdownMenuItem(text = { Text(name) }, onClick = {
                                preset = index
                                service?.setEqualizerPreset(index)
                                expanded = false
                            })
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                eqValues.forEachIndexed { index, value ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(listOf("60", "170", "310", "600", "1k", "3k", "6k", "12k", "14k", "16k")[index], color = TextMuted, fontSize = 9.sp, modifier = Modifier.width(30.dp))
                        Slider(
                            value = value,
                            onValueChange = {
                                eqValues = eqValues.toMutableList().also { list -> list[index] = it }
                                service?.setEqualizerBand(index, it)
                            },
                            valueRange = -12f..12f,
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                        )
                        Text(value.toInt().toString(), color = TextMuted, fontSize = 9.sp, modifier = Modifier.width(24.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Громкость", color = TextMain, modifier = Modifier.weight(1f))
                    Text(volume.toInt().toString() + "%", color = accent, fontSize = 11.sp)
                }
                Slider(value = volume, onValueChange = { volume = it; service?.setVolume(it.toInt()) }, colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Скорость", color = TextMain, modifier = Modifier.weight(1f))
                    Text(String.format(Locale.US, "%.2fx", speed), color = accent, fontSize = 11.sp)
                }
                Slider(value = speed, onValueChange = { speed = it; service?.setSpeed(it) }, valueRange = 0.5f..2f, colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent))
                OutlinedButton(onClick = onSleep, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Timer, null)
                    Spacer(Modifier.width(7.dp))
                    Text("Таймер сна")
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    themeIndex: Int,
    accent: Color,
    folderUri: String?,
    onTheme: (Int) -> Unit,
    onFolder: () -> Unit,
    onRescan: () -> Unit,
    onSleep: () -> Unit
) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("ПЕРСОНАЛИЗАЦИЯ", color = accent, fontSize = 10.sp, letterSpacing = 2.sp)
        Text("Настройки", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(14.dp)) {
                Text("Оформление", color = TextMain, fontWeight = FontWeight.Bold)
                Text("Цвет акцента интерфейса", color = TextMuted, fontSize = 11.sp)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(Lime, Cyan, Color(0xFFBB91FF), Orange).forEachIndexed { index, color ->
                        Box(
                            Modifier.size(42.dp).clip(CircleShape).background(color)
                                .clickable { onTheme(index) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (themeIndex == index) Icon(Icons.Default.Check, null, tint = Background)
                        }
                    }
                }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(14.dp)) {
                Text("Музыкальная папка", color = TextMain, fontWeight = FontWeight.Bold)
                Text(folderUri ?: "Папка ещё не выбрана", color = TextMuted, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onFolder, modifier = Modifier.weight(1f)) { Text("Выбрать папку") }
                    OutlinedButton(onClick = onRescan, modifier = Modifier.weight(1f)) { Text("Сканировать") }
                }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(14.dp)) {
                Text("Воспроизведение", color = TextMain, fontWeight = FontWeight.Bold)
                SettingsRow("Фоновое воспроизведение", "Работает через системный медиасервис")
                SettingsRow("Форматы", "MP3, M4A, AAC, FLAC, WAV, OGG, OPUS, WMA, APE, WV, AIFF, MIDI, DSD и другие — через LibVLC; зависит от кодека")
                SettingsRow("Язык", "Русский")
                OutlinedButton(onClick = onSleep, modifier = Modifier.fillMaxWidth()) { Text("Настроить таймер сна") }
            }
        }
        Text("Wavamp 1.0.1  •  независимый плеер в стиле классического Winamp", color = TextMuted, fontSize = 10.sp)
    }
}

@Composable
private fun SettingsRow(title: String, subtitle: String) {
    Column(Modifier.padding(top = 9.dp, bottom = 5.dp)) {
        Text(title, color = TextMain, fontSize = 12.sp)
        Text(subtitle, color = TextMuted, fontSize = 10.sp)
    }
}

@Composable
private fun QueueScreen(
    state: PlayerState,
    queue: List<AudioTrack>,
    accent: Color,
    onPlay: (Int) -> Unit,
    onBack: () -> Unit
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.padding(top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Назад", tint = TextMain) }
            Column(Modifier.weight(1f)) {
                Text("СЛЕДУЮЩИЕ ТРЕКИ", color = accent, fontSize = 10.sp, letterSpacing = 1.6.sp)
                Text("Очередь", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text("Сейчас: " + (state.track?.title ?: "ничего не играет"), color = TextMuted, fontSize = 11.sp, modifier = Modifier.padding(bottom = 10.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(queue) { index, track ->
                TrackRow(track, accent, index + 1, onClick = { onPlay(index) }, onMore = { })
            }
        }
    }
}

@Composable
private fun MiniPlayer(state: PlayerState, accent: Color, onToggle: () -> Unit, onOpen: () -> Unit) {
    AnimatedVisibility(visible = state.track != null) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)
                .clip(RoundedCornerShape(13.dp)).background(PanelRaised)
                .clickable(onClick = onOpen).padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(accent), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.MusicNote, null, tint = Background)
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(state.track?.title ?: "", color = TextMain, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(state.track?.artist ?: "", color = TextMuted, fontSize = 9.sp, maxLines = 1)
            }
            IconButton(onClick = onToggle) {
                Icon(if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = accent)
            }
        }
    }
}

@Composable
private fun BottomTabs(selected: String, accent: Color, onSelect: (String) -> Unit) {
    val tabs = listOf(
        Triple("Главная", Icons.Default.Home, "Главная"),
        Triple("Медиатека", Icons.Default.LibraryMusic, "Музыка"),
        Triple("Плейлисты", Icons.Default.PlaylistPlay, "Списки"),
        Triple("Радио", Icons.Default.Radio, "Радио"),
        Triple("Звук", Icons.Default.Equalizer, "Звук")
    )
    Row(
        Modifier.fillMaxWidth().background(Color(0xFF0D151D)).padding(horizontal = 4.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        tabs.forEach { (key, icon, label) ->
            val active = selected == key
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { onSelect(key) }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(icon, null, tint = if (active) accent else TextMuted, modifier = Modifier.size(20.dp))
                Text(label, color = if (active) accent else TextMuted, fontSize = 9.sp)
            }
        }
    }
}

@Composable
private fun EmptyCard(accent: Color, title: String, subtitle: String, button: String, onClick: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.LibraryMusic, null, tint = accent, modifier = Modifier.size(35.dp))
            Spacer(Modifier.height(10.dp))
            Text(title, color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = TextMuted, fontSize = 11.sp, lineHeight = 16.sp)
            Spacer(Modifier.height(13.dp))
            Button(onClick = onClick, colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Background)) {
                Text(button, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun TextEntryDialog(
    title: String,
    hint: String,
    accent: Color,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var value by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PanelRaised,
        title = { Text(title, color = TextMain) },
        text = {
            OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text(hint) }, singleLine = true)
        },
        confirmButton = {
            TextButton(onClick = { onSave(value) }) { Text("Сохранить", color = accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = TextMuted) } }
    )
}

@Composable
private fun RadioEntryDialog(
    accent: Color,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PanelRaised,
        title = { Text("Новая радиостанция", color = TextMain) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Название") }, singleLine = true)
                OutlinedTextField(url, { url = it }, label = { Text("Прямая ссылка на поток") }, singleLine = true)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, url) }) { Text("Добавить", color = accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = TextMuted) } }
    )
}

private suspend fun scanAudioFolder(context: Context, treeUri: Uri): List<AudioTrack> = withContext(Dispatchers.IO) {
    val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext emptyList()
    val result = mutableListOf<AudioTrack>()
    val visited = hashSetOf<String>()

    fun walk(folder: DocumentFile, depth: Int) {
        if (depth > 20 || result.size > 20000 || !visited.add(folder.uri.toString())) return
        val children = try { folder.listFiles() } catch (_: Exception) { emptyArray() }
        children.forEach { file ->
            if (file.isDirectory) {
                walk(file, depth + 1)
            } else if (file.isFile) {
                val name = file.name ?: return@forEach
                val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                val audioMime = file.type?.startsWith("audio/") == true
                if (ext in AudioExtensions || audioMime) {
                    val fallbackTitle = name.substringBeforeLast('.', name)
                    var title = fallbackTitle
                    var artist = "Неизвестный исполнитель"
                    var album = "Без альбома"
                    var duration = 0L
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, file.uri)
                        title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() } ?: fallbackTitle
                        artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() } ?: artist
                        album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() } ?: album
                        duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    } catch (_: Exception) {
                    } finally {
                        try { retriever.release() } catch (_: Exception) { }
                    }
                    result.add(AudioTrack(file.uri.toString(), title, artist, album, duration))
                }
            }
        }
    }
    walk(root, 0)
    result.sortedBy { it.title.lowercase(Locale.ROOT) }
}

private fun loadPlaylists(json: String): List<SavedPlaylist> = try {
    val array = JSONArray(json)
    (0 until array.length()).map { i ->
        val item = array.getJSONObject(i)
        val uris = item.optJSONArray("uris") ?: JSONArray()
        SavedPlaylist(item.optString("name", "Плейлист"), (0 until uris.length()).map { uris.optString(it) })
    }
} catch (_: Exception) { emptyList() }

private fun encodePlaylists(playlists: List<SavedPlaylist>): String {
    val array = JSONArray()
    playlists.forEach { playlist ->
        val uris = JSONArray()
        playlist.uris.forEach { uris.put(it) }
        array.put(JSONObject().put("name", playlist.name).put("uris", uris))
    }
    return array.toString()
}

private fun loadStations(json: String): List<RadioStation> = try {
    val array = JSONArray(json)
    (0 until array.length()).map { i ->
        val item = array.getJSONObject(i)
        RadioStation(item.optString("name"), item.optString("url"))
    }
} catch (_: Exception) { emptyList() }

private fun encodeStations(stations: List<RadioStation>): String {
    val array = JSONArray()
    stations.forEach { array.put(JSONObject().put("name", it.name).put("url", it.url)) }
    return array.toString()
}

private fun formatTime(milliseconds: Long): String {
    val total = (milliseconds.coerceAtLeast(0L) / 1000L).toInt()
    val minutes = total / 60
    val seconds = total % 60
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}
