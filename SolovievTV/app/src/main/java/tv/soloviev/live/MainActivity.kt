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
import androidx.media3.exoplayer.DefaultLoadControl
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

private data class StreamItem(val title: String, val url: String, val live: Boolean)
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
    private lateinit var panelTitle: TextView
    private var player: ExoPlayer? = null
    private var controlsVisible = false
    private var panelVisible = false
    private var isLive = true
    private var titleVisible = true
    private var currentTitle = "Прямой эфир"
    private var qualityHeight = 360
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
        playerView = PlayerView(this).apply {
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShutterBackgroundColor(Color.BLACK)
            setKeepContentOnPlayerReset(true)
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
        val topParams = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            setMargins(dp(22), dp(18), dp(22), 0)
        }
        root.addView(topText, topParams)

        statusText = text("ПОДКЛЮЧЕНИЕ", 11f, Color.WHITE, true).apply {
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(Color.argb(170, 165, 25, 34), 10)
        }
        val statusParams = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
            setMargins(dp(20), dp(18), dp(22), 0)
        }
        root.addView(statusText, statusParams)

        bottomText = text(currentTitle, 12f, Color.WHITE, false).apply {
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = rounded(Color.argb(155, 6, 8, 12), 8)
            visibility = View.VISIBLE
        }
        val bottomParams = FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply {
            setMargins(dp(22), 0, dp(22), dp(20))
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
            setMargins(dp(22), 0, dp(22), dp(18))
        }
        root.addView(controls, controlsParams)

        sidePanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = rounded(Color.argb(245, 12, 16, 23), 18)
            visibility = View.GONE
            elevation = dp(18).toFloat()
        }
        val panelParams = FrameLayout.LayoutParams(dp(380), -2, Gravity.END or Gravity.CENTER_VERTICAL).apply {
            setMargins(0, dp(24), dp(24), dp(24))
        }
        root.addView(sidePanel, panelParams)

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
        player = ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            .build().also {
                playerView.player = it
                it.trackSelectionParameters = it.trackSelectionParameters.buildUpon()
                    .setMaxVideoSize(640, 360)
                    .build()
                it.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        refreshControls()
                        statusText.text = if (isLive) "●  ЭФИР  ·  ${qualityHeight}p" else "ЗАПИСЬ  ·  ${qualityHeight}p"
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
            val priorities = if (live) {
                listOf("live_hls", "live_playback_hls", "live_ondemand_hls", "live_dash", "live_playback_dash")
            } else {
                listOf("low", "medium", "high", "full_hd", "quad_hd")
            }
            val selected = priorities.firstNotNullOfOrNull { key -> parsed.firstOrNull { it.first == key } }
                ?: parsed.firstOrNull() ?: return null
            return StreamItem(title, selected.second, live)
        }
    }

    private fun fetchRecords(): List<RecordItem> {
        val doc = Jsoup.connect(recordsPage)
            .userAgent("Mozilla/5.0 (Linux; Android 13; TV) AppleWebKit/537.36 Chrome/120 Safari/537.36")
            .timeout(15000)
            .get()
        val regex = Pattern.compile("/$channel/record/([0-9a-fA-F-]{36})")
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
        return found.values.toList()
    }

    private fun playStream(item: StreamItem) {
        webView.visibility = View.GONE
        playerView.visibility = View.VISIBLE
        isLive = item.live
        currentTitle = item.title.ifBlank { if (item.live) "Прямой эфир" else "Запись трансляции" }
        updateTitles()
        applyQuality(qualityHeight)
        val media = MediaItem.fromUri(item.url)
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

    private fun applyQuality(height: Int) {
        qualityHeight = height
        val width = when (height) {
            360 -> 640
            480 -> 854
            720 -> 1280
            1080 -> 1920
            else -> 3840
        }
        player?.let {
            it.trackSelectionParameters = it.trackSelectionParameters.buildUpon()
                .setMaxVideoSize(width, height)
                .build()
        }
        statusText.text = if (isLive) "●  ЭФИР  ·  ${height}p" else "ЗАПИСЬ  ·  ${height}p"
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
        refreshControls()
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
        // The labels are rebuilt on every interaction, so focus stays predictable on TV remotes.
    }

    private fun buildControls() {
        controls.removeAllViews()
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val playing = player?.isPlaying == true
        row.addView(actionButton(if (playing) "Ⅱ  Пауза" else "▶  Продолжить") {
            player?.let { if (it.isPlaying) it.pause() else it.play() }
            showControls()
        }, weightParams())
        row.addView(actionButton("↶  10 сек") { seekRelative(-10_000) }, weightParams())
        row.addView(actionButton("↷  10 сек") { seekRelative(10_000) }, weightParams())
        row.addView(actionButton("К началу эфира") { goLive() }, weightParams())
        row.addView(actionButton("Качество") { showQualityPanel() }, weightParams())
        row.addView(actionButton("Записи") { showHistoryPanel() }, weightParams())
        row.addView(actionButton("Настройки") { showSettingsPanel() }, weightParams())
        controls.addView(row)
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
            applyQuality(2160)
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
        sidePanel.visibility = View.VISIBLE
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
        sidePanel.visibility = View.GONE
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

    private fun weightParams() = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
        marginEnd = dp(5)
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
