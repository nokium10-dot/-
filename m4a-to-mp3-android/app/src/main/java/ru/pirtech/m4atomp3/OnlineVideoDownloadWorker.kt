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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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

class OnlineVideoDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    companion object {
        const val UNIQUE_WORK = "online_video_download"
        const val KEY_URL = "video_url"
        const val KEY_FORMAT = "video_format"
        private const val CHANNEL_ID = "online_video_downloader"
        private const val NOTIFICATION_ID = 4110
        private const val PROCESS_ID = "online-video-download"
        private val SPEED_PATTERN = Regex("""\bat\s+([0-9.]+\s*[KMG]?i?B/s)""", RegexOption.IGNORE_CASE)
        private val ETA_PATTERN = Regex("""\bETA\s+([0-9:]+)""", RegexOption.IGNORE_CASE)
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        createChannel()
        setForeground(createForegroundInfo("Подготовка загрузчика видео"))
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext Result.failure(workDataOf("error" to "Нет разрешения на сохранение видео в общей папке Download."))
        }
        val sourceUrl = inputData.getString(KEY_URL)?.trim().orEmpty()
        val outputFormat = inputData.getString(KEY_FORMAT)?.lowercase()?.takeIf { it == "mp4" || it == "avi" } ?: "mp4"
        if (sourceUrl.isBlank()) return@withContext Result.failure(workDataOf("error" to "Не передана ссылка на видео."))

        val normalizedLink = try {
            OnlineVideoLinkPolicy.normalize(sourceUrl)
        } catch (error: Exception) {
            return@withContext Result.failure(workDataOf("error" to (error.message ?: "Некорректная ссылка на видео.")))
        }
        val normalizedUrl = normalizedLink.url
        val platformName = normalizedLink.platform.displayName

        val temporaryRoot = applicationContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: applicationContext.cacheDir
        val outputDirectory = File(temporaryRoot, "online_video_temp")
        if (!outputDirectory.exists() && !outputDirectory.mkdirs()) {
            return@withContext Result.failure(workDataOf("error" to "Не удалось создать Download/Видео."))
        }

        outputDirectory.listFiles()?.forEach { stale -> runCatching { stale.deleteRecursively() } }
        val before = emptySet<String>()
        try {
            YoutubeDL.getInstance().init(applicationContext)
            maybeUpdateYtDlp()
            FFmpeg.getInstance().init(applicationContext)

            val request = YoutubeDLRequest(normalizedUrl)
                .addOption("--no-playlist")
                .addOption("--no-mtime")
                .addOption("--newline")
                .addOption("--no-warnings")
                .addOption("--socket-timeout", "25")
                .addOption("--concurrent-fragments", "4")
                .addOption("-f", if (outputFormat == "mp4") "bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]" else "bv*+ba/b")
                .apply { if (outputFormat == "mp4") addOption("--merge-output-format", "mp4") }
                .addOption("-o", File(outputDirectory, "%(title).180B [%(id)s].%(ext)s").absolutePath)

            val lastNotificationAt = AtomicLong(0L)
            val response = YoutubeDL.getInstance().execute(request, PROCESS_ID) { percent, etaSeconds, line ->
                val speed = SPEED_PATTERN.find(line)?.groupValues?.getOrNull(1).orEmpty()
                val eta = ETA_PATTERN.find(line)?.groupValues?.getOrNull(1).orEmpty()
                    .ifBlank { if (etaSeconds > 0L) etaSeconds.toString() + " сек." else "" }
                val safePercent = percent.toInt().coerceIn(0, 100)
                setProgressAsync(
                    workDataOf(
                        "phase" to "download",
                        "format" to outputFormat,
                        "platform" to platformName,
                        "progress" to safePercent,
                        "download_progress" to safePercent,
                        "conversion_progress" to 0,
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
                            if (speed.isNotBlank()) " · " + speed else "",
                        safePercent
                    )
                }
            }

            if (response.exitCode != 0) {
                val detail = response.err.takeLast(500).ifBlank { response.out.takeLast(500) }
                error(detail.ifBlank { "yt-dlp не смог скачать исходное видео." })
            }

            val downloaded = outputDirectory.listFiles()
                ?.filter {
                    it.isFile &&
                        !it.name.endsWith(".part", true) &&
                        !it.name.endsWith(".ytdl", true) &&
                        it.length() > 1024L
                }
                ?.maxByOrNull { it.lastModified() }
                ?: error("Загрузка завершилась, но исходный видеоролик не найден.")

            val baseName = downloaded.name.substringBeforeLast('.', downloaded.name).take(170)
            val output = if (outputFormat == "avi") {
                val aviFile = File(outputDirectory, baseName + ".avi").let { candidate ->
                    if (candidate.canonicalFile == downloaded.canonicalFile) {
                        File(outputDirectory, baseName + " (AVI).avi")
                    } else candidate
                }
                val durationSeconds = probeDuration(downloaded)
                transcodeToAvi(downloaded, aviFile, durationSeconds, outputFormat)
                if (!aviFile.isFile || aviFile.length() < 1024L) {
                    error("FFmpeg не создал готовый AVI-файл.")
                }
                downloaded.delete()
                aviFile
            } else {
                if (!downloaded.extension.equals("mp4", true)) {
                    error("Источник не предоставил совместимый MP4-поток для выбранного формата.")
                }
                downloaded
            }

            setProgress(
                workDataOf(
                    "phase" to "publish",
                    "format" to outputFormat,
                    "progress" to 100,
                    "download_progress" to 100,
                    "conversion_progress" to if (outputFormat == "avi") 100 else 0,
                    "speed" to "",
                    "eta" to "",
                    "line" to "Сохранение готового " + outputFormat.uppercase() + " в Download/Видео"
                )
            )
            val saved = try {
                publishToDownloads(output, outputFormat)
            } finally {
                cleanupNewFiles(outputDirectory, before)
            }
            updateNotification("Готово · " + saved.first)
            Result.success(workDataOf("file_name" to saved.first, "file_path" to saved.second, "location" to saved.third))
        } catch (cancelled: CancellationException) {
            runCatching { YoutubeDL.getInstance().destroyProcessById(PROCESS_ID) }
            cleanupNewFiles(outputDirectory, before)
            throw cancelled
        } catch (error: Exception) {
            runCatching { YoutubeDL.getInstance().destroyProcessById(PROCESS_ID) }
            cleanupNewFiles(outputDirectory, before)
            val message = error.message?.take(500) ?: "Не удалось загрузить видео."
            updateNotification(message)
            Result.failure(workDataOf("error" to message))
        }
    }

    /**
     * Refresh the bundled yt-dlp stable extractor weekly. If the device is offline or
     * the update endpoint is unavailable, the already bundled extractor remains usable.
     */
    private fun maybeUpdateYtDlp() {
        val prefs = applicationContext.getSharedPreferences("online_video_downloader", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastAttempt = prefs.getLong("last_engine_update_attempt", 0L)
        val oneWeekMs = 7L * 24L * 60L * 60L * 1000L
        if (now - lastAttempt < oneWeekMs) return

        prefs.edit().putLong("last_engine_update_attempt", now).apply()
        runCatching {
            YoutubeDL.getInstance().updateYoutubeDL(
                applicationContext,
                YoutubeDL.UpdateChannel.STABLE
            )
        }
    }

    private fun ffmpegEnvironment(): MutableMap<String, String> {
        val packages = File(File(applicationContext.noBackupFilesDir, "youtubedl-android"), "packages")
        val ffmpegLibs = File(packages, "ffmpeg/usr/lib")
        return mutableMapOf(
            "LD_LIBRARY_PATH" to ffmpegLibs.absolutePath + ":" + applicationContext.applicationInfo.nativeLibraryDir,
            "HOME" to applicationContext.noBackupFilesDir.absolutePath,
            "TMPDIR" to applicationContext.cacheDir.absolutePath
        )
    }

    private fun probeDuration(file: File): Double {
        return runCatching {
            val probe = File(applicationContext.applicationInfo.nativeLibraryDir, "libffprobe.so")
            if (!probe.isFile) return@runCatching 0.0
            val processBuilder = ProcessBuilder(
                probe.absolutePath,
                "-v", "error",
                "-show_entries", "format=duration",
                "-of", "default=noprint_wrappers=1:nokey=1",
                file.absolutePath
            ).redirectErrorStream(true)
            processBuilder.environment().putAll(ffmpegEnvironment())
            val process = processBuilder.start()
            val output = process.inputStream.bufferedReader().use { it.readText().trim() }
            val exitCode = process.waitFor()
            if (exitCode == 0) output.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            else 0.0
        }.getOrDefault(0.0)
    }

    private suspend fun transcodeToAvi(input: File, output: File, durationSeconds: Double, outputFormat: String) {
        val ffmpeg = File(applicationContext.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        if (!ffmpeg.isFile) error("В сборке отсутствует встроенный FFmpeg.")
        if (!ffmpeg.canExecute()) runCatching { ffmpeg.setExecutable(true, false) }

        val command = listOf(
            ffmpeg.absolutePath,
            "-hide_banner",
            "-loglevel", "warning",
            "-nostdin",
            "-y",
            "-i", input.absolutePath,
            "-map", "0:v:0?",
            "-map", "0:a:0?",
            "-sn",
            "-dn",
            "-c:v", "mpeg4",
            "-q:v", "1",
            "-qmin", "1",
            "-qmax", "1",
            "-vtag", "XVID",
            "-pix_fmt", "yuv420p",
            "-threads", "0",
            "-c:a", "libmp3lame",
            "-b:a", "320k",
            "-ar", "48000",
            "-threads", "0",
            "-f", "avi",
            "-progress", "pipe:1",
            "-nostats",
            output.absolutePath
        )
        val builder = ProcessBuilder(command).redirectErrorStream(true)
        builder.environment().putAll(ffmpegEnvironment())
        val process = builder.start()
        var latestPercent = 0
        var speed = ""
        var lastPublishAt = 0L
        val errorLines = ArrayDeque<String>()

        try {
            process.inputStream.bufferedReader().use { reader ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = reader.readLine() ?: break
                    val key = line.substringBefore('=', "")
                    val value = line.substringAfter('=', "")
                    when (key) {
                        "out_time_us", "out_time_ms" -> {
                            val micros = value.toLongOrNull()
                            if (micros != null && durationSeconds > 0.0) {
                                val seconds = micros.coerceAtLeast(0L) / 1_000_000.0
                                latestPercent = ((seconds / durationSeconds) * 100.0)
                                    .toInt().coerceIn(latestPercent, 99)
                            }
                        }
                        "speed" -> speed = value.trim()
                        "progress" -> if (value == "end") latestPercent = 100
                    }

                    if (key.isBlank() && line.isNotBlank()) {
                        errorLines.addLast(line.take(240))
                        while (errorLines.size > 18) errorLines.removeFirst()
                    }

                    val now = SystemClock.elapsedRealtime()
                    if (now - lastPublishAt >= 350L || latestPercent == 100) {
                        lastPublishAt = now
                        val speedValue = speed.removeSuffix("x").toDoubleOrNull()?.takeIf { it > 0.0 }
                        val eta = if (durationSeconds > 0.0 && speedValue != null) {
                            (((durationSeconds * (100 - latestPercent) / 100.0) / speedValue).toInt())
                                .coerceAtLeast(0).toString() + " сек."
                        } else ""
                        val status = if (speed.isNotBlank()) "Кодирование MPEG‑4 / MP3 · " + speed else "Кодирование MPEG‑4 / MP3"
                        setProgress(
                            workDataOf(
                                "phase" to "convert",
                                "progress" to latestPercent,
                                "download_progress" to 100,
                                "conversion_progress" to latestPercent,
                                "speed" to speed,
                                "eta" to eta,
                                "format" to outputFormat,
                                "line" to status
                            )
                        )
                        updateNotification(
                            "Перекодирование в AVI · " + latestPercent + "%" +
                                if (speed.isNotBlank()) " · " + speed else "",
                            latestPercent
                        )
                    }
                }
            }

            val exitCode = process.waitFor()
            if (exitCode != 0) {
                error(errorLines.joinToString("\n").takeLast(600).ifBlank {
                    "FFmpeg завершил перекодирование с кодом " + exitCode
                })
            }
            setProgress(
                workDataOf(
                    "phase" to "convert",
                    "progress" to 100,
                    "download_progress" to 100,
                    "conversion_progress" to 100,
                    "speed" to "",
                    "eta" to "",
                    "format" to outputFormat,
                    "line" to "Перекодирование AVI завершено"
                )
            )
            updateNotification("Перекодирование AVI · 100%", 100)
        } catch (cancelled: CancellationException) {
            process.destroy()
            throw cancelled
        } catch (error: Exception) {
            process.destroy()
            throw error
        } finally {
        }
    }

    private fun cleanupNewFiles(directory: File, previousFiles: Set<String>) {
        directory.listFiles()
            ?.filter { it.absolutePath !in previousFiles }
            ?.forEach { file -> runCatching { file.deleteRecursively() } }
    }

    private fun publishToDownloads(source: File, outputFormat: String): Triple<String, String, String> {
        val extension = if (outputFormat == "mp4") "mp4" else "avi"
        val mimeType = if (outputFormat == "mp4") "video/mp4" else "video/x-msvideo"
        val base = source.name.substringBeforeLast('.', source.name)
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .trim()
            .take(160)
            .ifBlank { "Видео" }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = applicationContext.contentResolver
            val relativePath = Environment.DIRECTORY_DOWNLOADS + "/Видео/"
            var name = base + "." + extension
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
                name = base + " (" + suffix + ")." + extension
                suffix++
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Android не смог создать " + extension.uppercase() + " в Download/Видео.")
            try {
                val copied = resolver.openOutputStream(uri, "w")?.use { target ->
                    source.inputStream().use { input -> input.copyTo(target) }
                } ?: error("Не удалось записать файл в общую папку Download.")
                if (copied != source.length()) {
                    error("Файл не удалось полностью записать в общую папку Download.")
                }
                val publish = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                val updated = resolver.update(uri, publish, null, null)
                if (updated <= 0) error("Android не смог опубликовать файл в Download.")
                return Triple(name, uri.toString(), "Download/Видео")
            } catch (error: Exception) {
                resolver.delete(uri, null, null)
                throw error
            }
        }

        @Suppress("DEPRECATION")
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val publicDirectory = File(downloads, "Видео")
        if (!publicDirectory.exists() && !publicDirectory.mkdirs()) {
            error("Не удалось создать Download/Видео.")
        }
        var name = base + "." + extension
        var suffix = 2
        while (File(publicDirectory, name).exists()) {
            name = base + " (" + suffix + ")." + extension
            suffix++
        }
        val destination = File(publicDirectory, name)
        try {
            val copied = source.inputStream().use { input ->
                destination.outputStream().use { output -> input.copyTo(output) }
            }
            if (!destination.isFile || copied != source.length() || destination.length() != source.length()) {
                error("Видео не удалось полностью сохранить в Download/Видео.")
            }
            return Triple(name, destination.absolutePath, "Download/Видео")
        } catch (error: Exception) {
            destination.delete()
            throw error
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Загрузчик видео", NotificationManager.IMPORTANCE_LOW)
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

    private fun updateNotification(message: String, progress: Int? = null) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(message, progress))
    }

    private fun buildNotification(message: String, progress: Int? = null): Notification =
        NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Загрузчик видео · YouTube / Rutube / VK")
            .setContentText(message)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress?.coerceIn(0, 100) ?: 0, progress == null)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
}
