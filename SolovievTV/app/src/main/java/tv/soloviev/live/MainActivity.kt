package tv.soloviev.live

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Pattern

private data class StreamItem(
    val title: String,
    val url: String,
    val live: Boolean,
    val qualityUrls: Map<String, String> = emptyMap()
)
private data class RecordItem(val id: String, val title: String)

class MainActivity : Activity() {
    private val channel = "solovievlive"
    private val apiBase = "https://api.live.vkvideo.ru/v1/blog/$channel/public_video_stream"
    private val recordsPage = "https://live.vkvideo.ru/$channel/records"
    private val fallbackUrl = "https://vkvideo.ru/live-52620949_456308549"
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .callTimeout(22, TimeUnit.SECONDS)
        .build()
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val retrying = AtomicBoolean(false)

    private lateinit var root: FrameLayout
    private lateinit var playerView: PlayerView
    private lateinit var webView: WebView
    private lateinit var topText: TextView
    private lateinit var bottomText: TextView
    private lateinit var statusText: TextView
    private lateinit var controls: LinearLayout
    private lateinit var sidePanel: LinearLayout
    private lateinit var sidePanelScroll: ScrollView
    private lateinit var panelTitle: TextView
    private var player: ExoPlayer? = null
    private var controlsVisible = false
    private var panelVisible = false
    private var isLive = true
    private var titleVisible = true
    private var currentTitle = "Прямой эфир"
    private var qualityHeight = 360
    private var currentStream: StreamItem? = null
    private var currentQualityUrl: String? = null
    private val isCompactLayout: Boolean
        get() = resources.configuration.smallestScreenWidthDp < 600 ||
            (resources.displayMetrics.widthPixels / resources.displayMetrics.density) < 600f
    private val hideControlsTask = Runnable { hideControls() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            )

        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        titleVisible = getPreferences(MODE_PRIVATE).getBoolean("title_visible", true)
        playerView = PlayerView(this).apply {
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShutterBackgroundColor(Color.BLACK)
            setKeepContentOnPlayerReset(true)
            isClickable = true
            setOnClickListener { if (controlsVisible) hideControls() else showControls() }
        }
        root.addView(playerView, FrameLayout.LayoutParams(-1, -1))

        webView = WebView(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            webChromeClient = WebChromeClient()
        }
        root.addView(webView, FrameLayout.LayoutParams(-1, -1))

        topText = text("СОЛОВЬЁВ LIVE", 13f, Color.WHITE, true).apply {
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = rounded(Color.argb(150, 6, 8, 12), 10)
        }
        topText.maxLines = 1
        topText.maxWidth = dp(if (isCompactLayout) 300 else 760)
        val topParams = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            setMargins(dp(if (isCompactLayout) 12 else 22), dp(if (isCompactLayout) 10 else 18), dp(12), 0)
        }
        root.addView(topText, topParams)

        statusText = text("ПОДКЛЮЧЕНИЕ", 11f, Color.WHITE, true).apply {
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(Color.argb(170, 165, 25, 34), 10)
        }
        val statusParams = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
            setMargins(dp(12), dp(if (isCompactLayout) 10 else 18), dp(if (isCompactLayout) 12 else 22), 0)
        }
        root.addView(statusText, statusParams)

        bottomText = text(currentTitle, 12f, Color.WHITE, false).apply {
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = rounded(Color.argb(155, 6, 8, 12), 8)
            visibility = View.VISIBLE
        }
        val bottomParams = FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply {
            setMargins(dp(if (isCompactLayout) 12 else 22), 0, dp(12), dp(if (isCompactLayout) 12 else 20))
        }
        root.addView(bottomText, bottomParams)

        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = rounded(Color.argb(220, 10, 13, 19), 16)
            visibility = View.GONE
        }
        val controlsParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            setMargins(dp(if (isCompactLayout) 10 else 22), 0, dp(if (isCompactLayout) 10 else 22), dp(if (isCompactLayout) 10 else 18))
        }
        root.addView(controls, controlsParams)

        sidePanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = rounded(Color.argb(245, 12, 16, 23), 18)
            visibility = View.GONE
            elevation = dp(18).toFloat()
        }
        val screenWidthDp = (resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt()
        val panelWidthDp = minOf(380, screenWidthDp - if (isCompactLayout) 24 else 48).coerceAtLeast(240)
        val screenHeightDp = (resources.displayMetrics.heightPixels / resources.displayMetrics.density).toInt()
        val panelHeightDp = minOf(620, screenHeightDp - 32).coerceAtLeast(220)
        val panelParams = FrameLayout.LayoutParams(dp(panelWidthDp), dp(panelHeightDp), Gravity.END or Gravity.CENTER_VERTICAL).apply {
            setMargins(0, dp(16), dp(if (isCompactLayout) 8 else 24), dp(16))
        }
        sidePanelScroll = ScrollView(this).apply {
            visibility = View.GONE
            isFillViewport = true
            isVerticalScrollBarEnabled = true
            addView(sidePanel, ScrollView.LayoutParams(-1, -2))
        }
        root.addView(sidePanelScroll, panelParams)

        setContentView(root)
        createPlayer()
        updateTitles()
        startLatest()
    }

    private fun createPlayer() {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(5000, 22000, 1000, 2500)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Linux; Android 13; TV) AppleWebKit/537.36 Chrome/120 Safari/537.36")
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(
                mapOf(
                    "Referer" to "https://live.vkvideo.ru/$channel",
                    "Origin" to "https://live.vkvideo.ru"
                )
            )
        val dataSourceFactory = DefaultDataSource.Factory(this, httpDataSourceFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .build().also {
                playerView.player = it
                it.trackSelectionParameters = it.trackSelectionParameters.buildUpon()
                    .setMaxVideoSize(640, 360)
                    .build()
                it.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        refreshControls()
                        val q = if (qualityHeight <= 0) "АВТО" else "${qualityHeight}p"
                        statusText.text = if (isLive) "●  ЭФИР  ·  $q" else "ЗАПИСЬ  ·  $q"
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        statusText.text = "ВОССТАНОВЛЕНИЕ ЭФИРА"
                        if (isLive && retrying.compareAndSet(false, true)) {
                            main.postDelayed({
                                retrying.set(false)
                                startLatest()
                            }, 6500)
                        }
                    }
                })
            }
    }

    private fun startLatest() {
        statusText.text = "ПОИСК ЭФИРА"
        io.execute {
            try {
                val live = fetchStream(apiBase, true)
                if (live != null) {
                    main.post { playStream(live) }
                    return@execute
                }
                val records = fetchRecords()
                val newest = records.firstOrNull()
                if (newest != null) {
                    val vod = fetchStream("$apiBase/record/${newest.id}", false)
                    if (vod != null) {
                        main.post {
                            isLive = false
                            playStream(vod.copy(title = newest.title.ifBlank { vod.title }, live = false))
                            statusText.text = "ПОСЛЕДНЯЯ ЗАПИСЬ"
                        }
                        return@execute
                    }
                }
                main.post { showFallback("Не удалось получить прямой поток") }
            } catch (_: Exception) {
                main.post { showFallback("Подключаем официальный плеер VK") }
            }
        }
    }

    private fun fetchStream(url: String, live: Boolean): StreamItem? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 13; TV) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
            .header("Referer", "https://live.vkvideo.ru/$channel")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string() ?: return null
            val rootJson = JSONObject(body)
            val root = rootJson.optJSONObject("data")?.optJSONObject("record") ?: rootJson
            val title = root.optString("title").ifBlank {
                rootJson.optJSONObject("category")?.optString("title") ?: "Прямой эфир"
            }
            val entries = root.optJSONArray("data") ?: return null
            if (entries.length() == 0) return null
            val first = entries.optJSONObject(0) ?: return null
            val urls = first.optJSONArray("playerUrls") ?: return null
            val parsed = mutableListOf<Pair<String, String>>()
            for (i in 0 until urls.length()) {
                val obj = urls.optJSONObject(i) ?: continue
                val type = obj.optString("type")
                val streamUrl = obj.optString("url")
                if (streamUrl.startsWith("http")) parsed.add(type to streamUrl)
            }
            val qualityMap = if (live) emptyMap() else parsed
                .filter { it.first in setOf("low", "medium", "high", "full_hd", "quad_hd") }
                .associate { it.first to it.second }
            val priorities = if (live) {
                listOf("live_hls", "live_playback_hls", "live_ondemand_hls", "live_dash", "live_playback_dash")
            } else {
                listOf("low", "medium", "high", "full_hd", "quad_hd")
            }
            val selected = priorities.firstNotNullOfOrNull { key -> parsed.firstOrNull { it.first == key } }
                ?: parsed.firstOrNull() ?: return null
            return StreamItem(title, selected.second, live, qualityMap)
        }
    }

    private fun fetchRecords(): List<RecordItem> {
        val doc = Jsoup.connect(recordsPage)
            .userAgent("Mozilla/5.0 (Linux; Android 13; TV) AppleWebKit/537.36 Chrome/120 Safari/537.36")
            .timeout(15000)
            .get()
        val regex = Pattern.compile("/$channel/record/([^/?#]+)")
        val found = LinkedHashMap<String, RecordItem>()
        for (a in doc.select("a[href]")) {
            val href = a.attr("href")
            val matcher = regex.matcher(href)
            if (!matcher.find()) continue
            val id = matcher.group(1) ?: continue
            val title = a.attr("title").ifBlank { a.text() }
                .replace(Regex("\\s+"), " ").trim()
                .ifBlank { "Запись трансляции" }
            found.putIfAbsent(id, RecordItem(id, title))
        }
        return found.values.take(24).toList()
    }

    private fun playStream(item: StreamItem) {
        webView.visibility = View.GONE
        playerView.visibility = View.VISIBLE
        isLive = item.live
        currentTitle = item.title.ifBlank { if (item.live) "Прямой эфир" else "Запись трансляции" }
        currentStream = item
        currentQualityUrl = item.url
        updateTitles()
        applyQuality(qualityHeight, switchVod = false)
        val initialUrl = if (item.live) item.url else qualityUrlFor(item, qualityHeight) ?: item.url
        currentQualityUrl = initialUrl
        val media = MediaItem.fromUri(initialUrl)
        player?.apply {
            setMediaItem(media)
            prepare()
            playWhenReady = true
        }
        statusText.text = if (item.live) "●  ЭФИР  ·  360p" else "ЗАПИСЬ  ·  360p"
        refreshControls()
        hideControls()
    }

    private fun showFallback(message: String) {
        statusText.text = "VK VIDEO"
        bottomText.text = message
        playerView.visibility = View.GONE
        webView.visibility = View.VISIBLE
        webView.loadUrl(fallbackUrl)
    }

    private fun qualityUrlFor(item: StreamItem, height: Int): String? {
        val key = when (height) {
            360 -> "low"
            480 -> "medium"
            720 -> "high"
            1080 -> "full_hd"
            2160 -> "quad_hd"
            else -> "low"
        }
        return item.qualityUrls[key] ?: item.qualityUrls.values.firstOrNull()
    }

    private fun applyQuality(height: Int, switchVod: Boolean = true) {
        qualityHeight = height
        val width = when (height) {
            360 -> 640
            480 -> 854
            720 -> 1280
            1080 -> 1920
            2160 -> 3840
            else -> Int.MAX_VALUE
        }
        player?.let { exo ->
            val builder = exo.trackSelectionParameters.buildUpon()
            if (height <= 0) builder.clearVideoSizeConstraints()
            else builder.setMaxVideoSize(width, height)
            exo.trackSelectionParameters = builder.build()

            val item = currentStream
            if (switchVod && item != null && !item.live) {
                val nextUrl = qualityUrlFor(item, height) ?: item.url
                if (nextUrl != currentQualityUrl) {
                    currentQualityUrl = nextUrl
                    exo.setMediaItem(MediaItem.fromUri(nextUrl))
                    exo.prepare()
                    exo.playWhenReady = true
                }
            }
        }
        val qualityLabel = if (height <= 0) "АВТО" else "${height}p"
        statusText.text = if (isLive) "●  ЭФИР  ·  $qualityLabel" else "ЗАПИСЬ  ·  $qualityLabel"
        showControls()
    }

    private fun updateTitles() {
        topText.text = "СОЛОВЬЁВ LIVE   ·   ${currentTitle}"
        bottomText.text = currentTitle
        bottomText.visibility = if (titleVisible) View.VISIBLE else View.GONE
    }

    private fun showControls() {
        controlsVisible = true
        controls.visibility = View.VISIBLE
        buildControls()
        main.removeCallbacks(hideControlsTask)
        if (!panelVisible) main.postDelayed(hideControlsTask, 6500)
    }

    private fun hideControls() {
        if (panelVisible) return
        controlsVisible = false
        controls.visibility = View.GONE
    }

    private fun refreshControls() {
        if (!::controls.isInitialized || !controlsVisible) return
        buildControls()
    }

    private fun buildControls() {
        controls.removeAllViews()
        val playing = player?.isPlaying == true
        val actions: List<Pair<String, () -> Unit>> = listOf(
            (if (playing) "Ⅱ  Пауза" else "▶  Продолжить") to { togglePlayback() },
            "↶  10 сек" to { seekRelative(-10_000) },
            "↷  10 сек" to { seekRelative(10_000) },
            "К эфиру" to { goLive() },
            "Качество" to { showQualityPanel() },
            "Записи" to { showHistoryPanel() },
            "Настройки" to { showSettingsPanel() }
        )
        val rows = if (isCompactLayout) actions.chunked(3) else listOf(actions)
        rows.forEach { group ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            group.forEach { (label, action) ->
                row.addView(
                    actionButton(label, action),
                    LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(5) }
                )
            }
            controls.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(5)
            })
        }
        val seek = SeekBar(this).apply {
            max = 1000
            progress = 0
            isFocusable = false
            alpha = 0.8f
            val p = player
            if (p != null && !p.currentTimeline.isEmpty) {
                val w = androidx.media3.common.Timeline.Window()
                p.currentTimeline.getWindow(0, w)
                if (w.isSeekable && w.durationMs > 0) {
                    progress = ((p.currentPosition.toDouble() / w.durationMs.toDouble()) * 1000).toInt().coerceIn(0, 1000)
                }
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, value: Int, fromUser: Boolean) {}
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    val current = player ?: return
                    val w = androidx.media3.common.Timeline.Window()
                    if (!current.currentTimeline.isEmpty) {
                        current.currentTimeline.getWindow(0, w)
                        if (w.isSeekable && w.durationMs > 0) current.seekTo((w.durationMs * ((sb?.progress ?: 0) / 1000f)).toLong())
                    }
                }
            })
        }
        controls.addView(seek, LinearLayout.LayoutParams(-1, dp(24)).apply { topMargin = dp(4) })
    }

    private fun showQualityPanel() {
        openPanel("КАЧЕСТВО")
        listOf(360, 480, 720, 1080, 2160).forEach { h ->
            panelButton(if (h == qualityHeight) "✓  ${h}p" else "${h}p") {
                applyQuality(h)
                closePanel()
                showControls()
            }
        }
        panelButton("Авто") {
            applyQuality(0)
            closePanel()
            showControls()
        }
    }

    private fun showSettingsPanel() {
        openPanel("НАСТРОЙКИ")
        panelButton(if (titleVisible) "Название программы: ВКЛ" else "Название программы: ВЫКЛ") {
            titleVisible = !titleVisible
            getPreferences(MODE_PRIVATE).edit().putBoolean("title_visible", titleVisible).apply()
            updateTitles()
            showSettingsPanel()
        }
        panelButton("Качество изображения") { showQualityPanel() }
        panelButton("Список записей") { showHistoryPanel() }
        panelButton("Перейти к прямому эфиру") {
            closePanel()
            startLatest()
        }
        panelButton("Скрыть меню") { closePanel(); hideControls() }
    }

    private fun showHistoryPanel() {
        openPanel("ЗАПИСИ ЭФИРОВ")
        panelButton("Загружаем архив…") {}
        io.execute {
            val records = try { fetchRecords() } catch (_: Exception) { emptyList() }
            main.post {
                sidePanel.removeAllViews()
                panelHeader("ЗАПИСИ ЭФИРОВ")
                if (records.isEmpty()) {
                    panelButton("Архив сейчас недоступен") { closePanel() }
                } else {
                    records.take(24).forEach { record ->
                        panelButton(record.title) {
                            closePanel()
                            statusText.text = "ЗАГРУЗКА ЗАПИСИ"
                            io.execute {
                                try {
                                    val stream = fetchStream("$apiBase/record/${record.id}", false)
                                    main.post {
                                        if (stream != null) playStream(stream.copy(title = record.title, live = false))
                                        else Toast.makeText(this, "Не удалось открыть запись", Toast.LENGTH_SHORT).show()
                                    }
                                } catch (_: Exception) {
                                    main.post { Toast.makeText(this, "Ошибка загрузки записи", Toast.LENGTH_SHORT).show() }
                                }
                            }
                        }
                    }
                }
                panelButton("Назад") { showSettingsPanel() }
            }
        }
    }

    private fun openPanel(title: String) {
        main.removeCallbacks(hideControlsTask)
        panelVisible = true
        controlsVisible = false
        controls.visibility = View.GONE
        sidePanel.removeAllViews()
        panelHeader(title)
        sidePanelScroll.visibility = View.VISIBLE
    }

    private fun panelHeader(title: String) {
        panelTitle = text(title, 14f, Color.WHITE, true).apply {
            setPadding(dp(8), dp(8), dp(8), dp(14))
        }
        sidePanel.addView(panelTitle)
    }

    private fun panelButton(label: String, action: () -> Unit) {
        sidePanel.addView(actionButton(label, action), LinearLayout.LayoutParams(-1, dp(48)).apply {
            topMargin = dp(5)
        })
    }

    private fun closePanel() {
        panelVisible = false
        sidePanelScroll.visibility = View.GONE
        sidePanel.removeAllViews()
    }

    private fun seekRelative(delta: Long) {
        val p = player ?: return
        val window = androidx.media3.common.Timeline.Window()
        if (p.currentTimeline.isEmpty) {
            Toast.makeText(this, "Перемотка пока недоступна", Toast.LENGTH_SHORT).show()
            return
        }
        p.currentTimeline.getWindow(0, window)
        if (!window.isSeekable) {
            Toast.makeText(this, "VK не предоставляет перемотку в этом эфире", Toast.LENGTH_SHORT).show()
            return
        }
        if (delta < 0) p.seekBack() else p.seekForward()
        showControls()
    }

    private fun goLive() {
        if (!isLive) {
            startLatest()
            return
        }
        val p = player ?: return
        if (!p.currentTimeline.isEmpty) p.seekToDefaultPosition()
        showControls()
    }

    private fun actionButton(label: String, action: () -> Unit): TextView =
        text(label, 12f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(9), dp(10), dp(9))
            background = rounded(Color.rgb(34, 39, 49), 11)
            isFocusable = true
            isClickable = true
            setOnClickListener { action() }
            setOnFocusChangeListener { v, focused ->
                v.background = rounded(if (focused) Color.rgb(174, 33, 42) else Color.rgb(34, 39, 49), 11)
            }
        }

    private fun text(value: String, size: Float, color: Int, bold: Boolean) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 2
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    togglePlayback()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    player?.play()
                    showControls()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    player?.pause()
                    showControls()
                    return true
                }
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> {
                    showSettingsPanel()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (!panelVisible) showControls()
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (!panelVisible && controls.visibility != View.VISIBLE) {
                        seekRelative(-10_000)
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (!panelVisible && controls.visibility != View.VISIBLE) {
                        seekRelative(10_000)
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (!panelVisible && controls.visibility != View.VISIBLE) {
                        togglePlayback()
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && panelVisible) {
            closePanel()
            showControls()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_BACK && controlsVisible) {
            hideControls()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun togglePlayback() {
        player?.let { if (it.isPlaying) it.pause() else it.play() }
        showControls()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::topText.isInitialized) {
            topText.maxWidth = dp(if (isCompactLayout) 190 else 760)
        }
        if (::controls.isInitialized) {
            val lp = controls.layoutParams as FrameLayout.LayoutParams
            lp.setMargins(
                dp(if (isCompactLayout) 10 else 22), 0,
                dp(if (isCompactLayout) 10 else 22),
                dp(if (isCompactLayout) 10 else 18)
            )
            controls.layoutParams = lp
            if (controlsVisible) buildControls()
        }
        if (::sidePanelScroll.isInitialized) {
            val lp = sidePanelScroll.layoutParams as FrameLayout.LayoutParams
            val widthDp = (resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt()
            lp.width = dp(minOf(380, widthDp - if (isCompactLayout) 24 else 48).coerceAtLeast(240))
            sidePanelScroll.layoutParams = lp
        }
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized && webView.visibility == View.VISIBLE) webView.onResume()
    }

    override fun onPause() {
        if (::webView.isInitialized) webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        playerView.player = null
        player?.release()
        player = null
        if (::webView.isInitialized) webView.destroy()
        io.shutdownNow()
        super.onDestroy()
    }
}
