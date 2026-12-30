package ru.pirtech.m4atomp3

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.Manifest
import android.content.pm.PackageManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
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

class VKDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    companion object {
        const val UNIQUE_WORK = "vk_video_avi_download"
        const val KEY_URL = "vk_url"
        private const val CHANNEL_ID = "vk_video_downloader"
        private const val NOTIFICATION_ID = 4108
        private const val PROCESS_ID = "vk-video-avi-download"
        private val SPEED_PATTERN = Regex("""\bat\s+([0-9.]+\s*[KMG]?i?B/s)""", RegexOption.IGNORE_CASE)
        private val ETA_PATTERN = Regex("""\bETA\s+([0-9:]+)""", RegexOption.IGNORE_CASE)
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        createChannel()
        setForeground(createForegroundInfo("Подготовка загрузчика VK"))
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext Result.failure(workDataOf("error" to "Нет разрешения на сохранение AVI в общей папке Download."))
        }
        val sourceUrl = inputData.getString(KEY_URL)?.trim().orEmpty()
        if (sourceUrl.isBlank()) return@withContext Result.failure(workDataOf("error" to "Не передана ссылка VK."))

        val normalizedUrl = try {
            VKLinkNormalizer.normalize(sourceUrl)
        } catch (error: Exception) {
            return@withContext Result.failure(workDataOf("error" to (error.message ?: "Некорректная ссылка VK.")))
        }

        val temporaryRoot = applicationContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: applicationContext.cacheDir
        val outputDirectory = File(temporaryRoot, "vk_video_temp")
        if (!outputDirectory.exists() && !outputDirectory.mkdirs()) {
            return@withContext Result.failure(workDataOf("error" to "Не удалось создать Download/VK Видео."))
        }

        outputDirectory.listFiles()?.forEach { stale -> runCatching { stale.deleteRecursively() } }
        val before = emptySet<String>()
        try {
            YoutubeDL.getInstance().init(applicationContext)
            FFmpeg.getInstance().init(applicationContext)

            val request = YoutubeDLRequest(normalizedUrl)
                .addOption("--no-playlist")
                .addOption("--no-mtime")
                .addOption("--newline")
                .addOption("--no-warnings")
                .addOption("--live-from-start")
                .addOption("--socket-timeout", "25")
                .addOption("--concurrent-fragments", "4")
                .addOption("-f", "bv*+ba/b")
                .addOption("--recode-video", "avi")
                .addOption(
                    "--postprocessor-args",
                    "VideoConvertor:-threads 0 -c:v mpeg4 -q:v 2 -c:a libmp3lame -b:a 320k"
                )
                .addOption("--no-keep-video")
                .addOption("-o", File(outputDirectory, "%(title).180B [%(id)s].%(ext)s").absolutePath)

            val lastNotificationAt = AtomicLong(0L)
            val response = YoutubeDL.getInstance().execute(request, PROCESS_ID) { percent, etaSeconds, line ->
                val speed = SPEED_PATTERN.find(line)?.groupValues?.getOrNull(1).orEmpty()
                val eta = ETA_PATTERN.find(line)?.groupValues?.getOrNull(1).orEmpty()
                    .ifBlank { if (etaSeconds > 0L) etaSeconds.toString() + " сек." else "" }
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

            if (response.exitCode != 0 || output == null || output.length() < 1024L) {
                val detail = response.err.takeLast(500).ifBlank { response.out.takeLast(500) }
                error(detail.ifBlank { "yt-dlp завершился без готового AVI-файла." })
            }

            setProgress(workDataOf("progress" to 100, "speed" to "", "eta" to ""))
            val saved = try {
                publishToDownloads(output)
            } finally {
                cleanupNewFiles(outputDirectory, before)
            }
            updateNotification("Готово · " + saved.first)
            Result.success(workDataOf("file_name" to saved.first, "file_path" to saved.second, "location" to saved.third))
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            runCatching { YoutubeDL.getInstance().destroyProcessById(PROCESS_ID) }
            cleanupNewFiles(outputDirectory, before)
            throw cancelled
        } catch (error: Exception) {
            runCatching { YoutubeDL.getInstance().destroyProcessById(PROCESS_ID) }
            cleanupNewFiles(outputDirectory, before)
            val message = error.message?.take(500) ?: "Не удалось загрузить видео VK."
            updateNotification(message)
            Result.failure(workDataOf("error" to message))
        }
    }

    override fun onStopped() {
        runCatching { YoutubeDL.getInstance().destroyProcessById(PROCESS_ID) }
        super.onStopped()
    }

    private fun cleanupNewFiles(directory: File, previousFiles: Set<String>) {
        directory.listFiles()
            ?.filter { it.absolutePath !in previousFiles }
            ?.forEach { file -> runCatching { file.deleteRecursively() } }
    }

    private fun publishToDownloads(source: File): Triple<String, String, String> {
        val base = source.name.substringBeforeLast('.', source.name)
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .trim()
            .take(160)
            .ifBlank { "VK видео" }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = applicationContext.contentResolver
            val relativePath = Environment.DIRECTORY_DOWNLOADS + "/VK Видео/"
            var name = base + ".avi"
            var suffix = 2

            fun exists(candidate: String): Boolean {
                val selection = MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " +
                    MediaStore.MediaColumns.RELATIVE_PATH + "=?"
                return resolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.MediaColumns._ID),
                    selection,
                    arrayOf(candidate, relativePath),
                    null
                )?.use { it.moveToFirst() } ?: false
            }

            while (exists(name)) {
                name = base + " (" + suffix + ").avi"
                suffix++
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/x-msvideo")
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Android не смог создать AVI в Download/VK Видео.")
            try {
                val copied = resolver.openOutputStream(uri, "w")?.use { target ->
                    source.inputStream().use { input -> input.copyTo(target) }
                } ?: error("Не удалось записать AVI в общую папку Download.")
                if (copied != source.length()) {
                    error("AVI не удалось полностью записать в общую папку Download.")
                }
                val publish = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                val updated = resolver.update(uri, publish, null, null)
                if (updated <= 0) error("Android не смог опубликовать AVI в Download.")
                return Triple(name, uri.toString(), "Download/VK Видео")
            } catch (error: Exception) {
                resolver.delete(uri, null, null)
                throw error
            }
        }

        // Android 7–9: write to public Downloads after requesting WRITE_EXTERNAL_STORAGE.
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val publicDirectory = File(downloads, "VK Видео")
        if (!publicDirectory.exists() && !publicDirectory.mkdirs()) {
            error("Не удалось создать Download/VK Видео.")
        }
        var name = base + ".avi"
        var suffix = 2
        while (File(publicDirectory, name).exists()) {
            name = base + " (" + suffix + ").avi"
            suffix++
        }
        val destination = File(publicDirectory, name)
        try {
            val copied = source.inputStream().use { input ->
                destination.outputStream().use { output -> input.copyTo(output) }
            }
            if (!destination.isFile || copied != source.length() || destination.length() != source.length()) {
                error("AVI не удалось полностью сохранить в Download/VK Видео.")
            }
            return Triple(name, destination.absolutePath, "Download/VK Видео")
        } catch (error: Exception) {
            destination.delete()
            throw error
        }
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
