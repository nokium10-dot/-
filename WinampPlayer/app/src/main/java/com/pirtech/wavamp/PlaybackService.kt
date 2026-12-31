package com.pirtech.wavamp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer

class PlaybackService : Service() {

    inner class LocalBinder : Binder() {
        val service: PlaybackService get() = this@PlaybackService
    }

    private val binder = LocalBinder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var libVlc: LibVLC? = null
    private var player: MediaPlayer? = null
    private var queue: List<AudioTrack> = emptyList()
    private var queueIndex = -1
    private var equalizer: MediaPlayer.Equalizer? = null
    private var progressJob: Job? = null

    private val mutableState = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = mutableState.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        libVlc = LibVLC(this, arrayListOf("--no-video", "--audio-time-stretch"))
        player = MediaPlayer(libVlc).apply {
            setEventListener { event ->
                if (event.type == MediaPlayer.Event.EndReached) {
                    scope.launch { handleEndReached() }
                } else if (event.type == MediaPlayer.Event.EncounteredError) {
                    scope.launch { mutableState.value = mutableState.value.copy(isPlaying = false) }
                }
            }
        }
        progressJob = scope.launch {
            while (isActive) {
                val p = player
                if (p != null && mutableState.value.track != null) {
                    val time = p.time.coerceAtLeast(0L)
                    val duration = p.length.coerceAtLeast(mutableState.value.durationMs)
                    mutableState.value = mutableState.value.copy(
                        isPlaying = p.isPlaying,
                        positionMs = time,
                        durationMs = duration
                    )
                }
                delay(400)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> togglePlay()
            ACTION_PREVIOUS -> previous()
            ACTION_NEXT -> next()
            ACTION_STOP -> {
                stopPlayback()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForeground(NOTIFICATION_ID, buildNotification())
        } else {
            startForeground(NOTIFICATION_ID, buildNotification())
        }
        return START_NOT_STICKY
    }

    fun play(track: AudioTrack, newQueue: List<AudioTrack>, index: Int) {
        queue = newQueue
        queueIndex = index.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
        startForeground(NOTIFICATION_ID, buildNotification(track))
        playTrack(track)
    }

    private fun playTrack(track: AudioTrack) {
        val p = player ?: return
        try {
            p.stop()
            val vlc = libVlc ?: return
            val media = Media(vlc, Uri.parse(track.uri))
            media.setMeta(Media.Meta.Title, track.title)
            mediaPlayerSetMedia(p, media)
            media.release()
            p.play()
            mutableState.value = mutableState.value.copy(
                track = track,
                isPlaying = true,
                positionMs = 0L,
                durationMs = track.durationMs
            )
            updateNotification()
        } catch (_: Exception) {
            mutableState.value = mutableState.value.copy(isPlaying = false)
            updateNotification()
        }
    }

    private fun mediaPlayerSetMedia(p: MediaPlayer, media: Media) {
        p.media = media
    }

    fun togglePlay() {
        val p = player ?: return
        if (mutableState.value.track == null) return
        if (p.isPlaying) {
            p.pause()
            mutableState.value = mutableState.value.copy(isPlaying = false)
        } else {
            p.play()
            mutableState.value = mutableState.value.copy(isPlaying = true)
            startForeground(NOTIFICATION_ID, buildNotification())
        }
        updateNotification()
    }

    fun next() {
        if (queue.isEmpty()) return
        val current = mutableState.value
        if (current.shuffle && queue.size > 1) {
            var nextIndex = queue.indices.random()
            while (nextIndex == queueIndex) nextIndex = queue.indices.random()
            queueIndex = nextIndex
        } else if (queueIndex < queue.lastIndex) {
            queueIndex++
        } else if (current.repeatMode == 1) {
            queueIndex = 0
        } else {
            return
        }
        playTrack(queue[queueIndex])
    }

    fun previous() {
        val p = player ?: return
        if (p.time > 3000L) {
            p.time = 0L
            return
        }
        if (queue.isEmpty()) return
        queueIndex = if (queueIndex > 0) queueIndex - 1 else if (mutableState.value.repeatMode == 1) queue.lastIndex else 0
        playTrack(queue[queueIndex])
    }

    private fun handleEndReached() {
        val current = mutableState.value
        if (current.repeatMode == 2 && current.track != null) {
            playTrack(current.track)
        } else if (queueIndex < queue.lastIndex || current.repeatMode == 1) {
            next()
        } else {
            mutableState.value = current.copy(isPlaying = false, positionMs = current.durationMs)
            updateNotification()
        }
    }

    fun seekTo(positionMs: Long) {
        player?.time = positionMs.coerceAtLeast(0L)
        mutableState.value = mutableState.value.copy(positionMs = positionMs.coerceAtLeast(0L))
    }

    fun setShuffle(enabled: Boolean) {
        mutableState.value = mutableState.value.copy(shuffle = enabled)
    }

    fun cycleRepeat() {
        val nextMode = (mutableState.value.repeatMode + 1) % 3
        mutableState.value = mutableState.value.copy(repeatMode = nextMode)
    }

    fun setSpeed(speed: Float) {
        val safe = speed.coerceIn(0.5f, 2.0f)
        player?.setRate(safe)
        mutableState.value = mutableState.value.copy(speed = safe)
    }

    fun setVolume(volume: Int) {
        val safe = volume.coerceIn(0, 100)
        player?.volume = safe
        mutableState.value = mutableState.value.copy(volume = safe)
    }

    fun setEqualizerPreset(preset: Int) {
        try {
            val count = MediaPlayer.Equalizer.getPresetCount()
            if (count > 0) {
                equalizer = MediaPlayer.Equalizer.createFromPreset(preset.coerceIn(0, count - 1))
                player?.setEqualizer(equalizer)
            }
        } catch (_: Exception) { }
    }

    fun setEqualizerBand(index: Int, value: Float) {
        try {
            val eq = equalizer ?: MediaPlayer.Equalizer.create().also { equalizer = it }
            eq.setAmp(index, value.coerceIn(-20f, 20f))
            player?.setEqualizer(eq)
        } catch (_: Exception) { }
    }

    fun getEqualizerBandCount(): Int = MediaPlayer.Equalizer.getBandCount()

    fun getEqualizerBandFrequency(index: Int): Float =
        MediaPlayer.Equalizer.getBandFrequency(index)

    fun getEqualizerPresetCount(): Int = MediaPlayer.Equalizer.getPresetCount()

    fun getEqualizerPresetName(index: Int): String =
        MediaPlayer.Equalizer.getPresetName(index) ?: "Пресет " + (index + 1)

    fun stopPlayback() {
        player?.stop()
        mutableState.value = mutableState.value.copy(isPlaying = false, positionMs = 0L)
        updateNotification()
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(trackOverride: AudioTrack? = null): Notification {
        val track = trackOverride ?: mutableState.value.track
        val title = track?.title ?: "Wavamp"
        val subtitle = track?.artist ?: "Готов к воспроизведению"
        val openIntent = PendingIntent.getActivity(
            this, 20,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(mutableState.value.isPlaying)
            .addAction(android.R.drawable.ic_media_previous, "Назад", actionIntent(ACTION_PREVIOUS, 21))
            .addAction(
                if (mutableState.value.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (mutableState.value.isPlaying) "Пауза" else "Продолжить",
                actionIntent(ACTION_TOGGLE, 22)
            )
            .addAction(android.R.drawable.ic_media_next, "Далее", actionIntent(ACTION_NEXT, 23))
            .build()
    }

    private fun actionIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, PlaybackService::class.java).setAction(action)
        return PendingIntent.getService(
            this, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Воспроизведение музыки", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Управление текущим аудио" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        progressJob?.cancel()
        scope.cancel()
        player?.release()
        player = null
        libVlc?.release()
        libVlc = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_TOGGLE = "com.pirtech.wavamp.TOGGLE"
        const val ACTION_PREVIOUS = "com.pirtech.wavamp.PREVIOUS"
        const val ACTION_NEXT = "com.pirtech.wavamp.NEXT"
        const val ACTION_STOP = "com.pirtech.wavamp.STOP"
        private const val CHANNEL_ID = "wavamp_playback"
        private const val NOTIFICATION_ID = 8701
    }
}
