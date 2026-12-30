package ru.pirtech.m4atomp3

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import java.util.regex.Pattern

class VKDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    companion object {
        const val UNIQUE_WORK = "vk_video_avi_download"
        const val KEY_URL = "vk_url"
        private const val CHANNEL_ID = "vk_video_downloader"
        private const val NOTIFICATION_ID = 4108
        private const val PROCESS_ID = "vk-video-avi-download"
        private val SPEED_PATTERN = Pattern.compile("\\\\bat\\\\s+([0-9.]+\\\\s*[KMG]?i?B/s)", Pattern.CASE_INSENSITIVE)
        private val ETA_PATTERN = Pattern.compile("\\\\bETA\\\\s+([0-9:]+)", Pattern.CASE_INSENSITIVE)
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        createChannel()
        setForeground(createForegroundInfo("Подготовка загрузчика VK"))
        val sourceUrl = inputData.getString(KEY_URL)?.trim().orEmpty()
        if (sourceUrl.isBlank()) return@withContext Result.failure(workDataOf("error" to "Не передана ссылка VK."))

        val normalizedUrl = try {
            VKLinkNormalizer.normalize(sourceUrl)
        } catch (error: Exception) {
            return@withContext Result.failure(workDataOf("error" to (error.message ?: "Некорректная ссылка VK.")))
        }

        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val outputDirectory = File(downloads, "VK Видео")
        if (!outputDirectory.exists() && !outputDirectory.mkdirs()) {
            return@withContext Result.failure(workDataOf("error" to "Не удалось создать Download/VK Видео."))
        }

        val before = outputDirectory.listFiles()?.map { it.absolutePath }?.toSet().orEmpty()
        try {
            YoutubeDL.getInstance().init(applicationContext)
            FFmpeg.getInstance().init(applicationContext)

            val request = YoutubeDLRequest(normalizedUrl)
                .addOption("--no-playlist")
                .addOption("--no-mtime")
                .addOption("--newline")
                .addOption("--no-warnings")
                .addOption("--socket-timeout", "25")
                .addOption("--concurrent-fragments", "4")
                .addOption("-f", "bv*+ba/b")
                .addOption("--recode-video", "avi")
                .addOption(
                    "--postprocessor-args",
                    "VideoConvertor:-threads 0 -c:v mpeg4 -q:v 3 -c:a libmp3lame -b:a 192k"
                )
                .addOption("--no-keep-video")
                .addOption("-o", File(outputDirectory, "%(title).180B [%(id)s].%(ext)s").absolutePath)

            val lastNotificationAt = AtomicLong(0L)
            val response = YoutubeDL.getInstance().execute(request, PROCESS_ID) { percent, etaSeconds, line ->
                val matcher = SPEED_PATTERN.matcher(line)
                val speed = if (matcher.find()) matcher.group(1).orEmpty() else ""
                val etaMatcher = ETA_PATTERN.matcher(line)
                val eta = if (etaMatcher.find()) etaMatcher.group(1).orEmpty()
                    else if (etaSeconds > 0L) etaSeconds.toString() + " сек." else ""
                val safePercent = percent.toInt().coerceIn(0, 100)
                setProgressAsync(
                    workDataOf(
                        "progress" to safePercent,
                        "speed" to speed,
                        "eta" to eta,
                        "line" to line.takeLast(220)
                    )
                )
                val now = SystemClock.elapsedRealtime()
                if (now - lastNotificationAt.get() >= 900L) {
                    lastNotificationAt.set(now)
                    updateNotification(
                        "Скачивание " + safePercent + "%" +
                            if (speed.isNotBlank()) " · " + speed else ""
                    )
                }
            }

            val output = outputDirectory.listFiles()
                ?.filter { it.isFile && it.extension.equals("avi", true) && it.absolutePath !in before }
                ?.maxByOrNull { it.lastModified() }
                ?: outputDirectory.listFiles()
                    ?.filter { it.isFile && it.extension.equals("avi", true) }
                    ?.maxByOrNull { it.lastModified() }

            if (response.exitCode != 0 || output == null || output.length() < 1024L) {
                val detail = response.err.takeLast(500).ifBlank { response.out.takeLast(500) }
                error(detail.ifBlank { "yt-dlp завершился без готового AVI-файла." })
            }

            setProgress(workDataOf("progress" to 100, "speed" to "", "eta" to ""))
            updateNotification("Готово · " + output.name)
            Result.success(workDataOf("file_name" to output.name, "file_path" to output.absolutePath))
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            YoutubeDL.getInstance().destroyProcessById(PROCESS_ID)
            throw cancelled
        } catch (error: Exception) {
            YoutubeDL.getInstance().destroyProcessById(PROCESS_ID)
            val message = error.message?.take(500) ?: "Не удалось загрузить видео VK."
            updateNotification(message)
            Result.failure(workDataOf("error" to message))
        }
    }

    override fun onStopped() {
        runCatching { YoutubeDL.getInstance().destroyProcessById(PROCESS_ID) }
        super.onStopped()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Загрузчик VK", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun createForegroundInfo(message: String): ForegroundInfo {
        val notification = buildNotification(message)
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(message: String) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(message))
    }

    private fun buildNotification(message: String): Notification =
        NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Загрузчик VK · AVI")
            .setContentText(message)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, 0, true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
}
