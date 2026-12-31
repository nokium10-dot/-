package ru.pirtech.m4atomp3

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegSession
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

class ConvertWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    companion object {
        const val UNIQUE_WORK = "m4a_to_mp3_conversion"
        private const val CHANNEL_ID = "m4a_converter"
        private const val NOTIFICATION_ID = 4107
        private const val PROGRESS_PREFS = "m4a_conversion_progress"
        private const val DOWNLOADS_FOLDER = "Конвертер м4а в мп3"
        private val OUTPUT_SAVE_LOCK = Any()
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        createChannel()
        setForeground(createForegroundInfo("Подготовка очереди"))

        val pending = QueueStore.read(applicationContext)
            .filter { it.status != "Готово" }
        if (pending.isEmpty()) {
            storeProgress(100, 0, 0, -1L, 0, "Готово")
            return@withContext Result.success()
        }

        // Run separate single-threaded FFmpeg sessions in parallel, capped at 75% of the
        // logical CPUs Android makes available to this app.
        val logicalCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val parallelism = ((logicalCores * 3) / 4).coerceAtLeast(1).coerceAtMost(pending.size)
        val limiter = Semaphore(parallelism)
        val completed = AtomicInteger(0)
        val fractions = ConcurrentHashMap<String, Float>()
        val activeNames = ConcurrentHashMap<String, String>()
        val startedAt = System.currentTimeMillis()
        val bitrate = QueueStore.bitrate(applicationContext)
        val outputUri = QueueStore.outputUri(applicationContext)

        fun publishProgress() {
            val partial = fractions.values.sum().coerceAtMost(pending.size.toFloat())
            val fraction = ((completed.get() + partial) / pending.size.toFloat()).coerceIn(0f, 1f)
            val percent = (fraction * 100f).toInt()
            val elapsed = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
            val eta = if (fraction >= 0.015f && fraction < 1f) {
                (elapsed.toDouble() * (1.0 - fraction) / fraction).toLong().coerceAtLeast(0L)
            } else {
                -1L
            }
            val names = activeNames.values.take(2).joinToString(" · ")
            val current = when {
                names.isBlank() -> "Обработка очереди"
                activeNames.size > 2 -> names + " · +" + (activeNames.size - 2)
                else -> names
            }
            storeProgress(percent, completed.get(), pending.size, eta, parallelism, current)
            setProgressAsync(
                workDataOf(
                    "progress" to percent,
                    "done" to completed.get(),
                    "total" to pending.size,
                    "eta_ms" to eta,
                    "parallelism" to parallelism,
                    "current" to current
                )
            )
        }

        storeProgress(0, 0, pending.size, -1L, parallelism, "Подготовка файлов")
        updateNotification("Одновременно обрабатывается до " + parallelism + " файлов")

        coroutineScope {
            pending.map { item ->
                async(Dispatchers.IO) {
                    limiter.withPermit {
                        if (isStopped) return@withPermit
                        activeNames[item.id] = item.name
                        fractions[item.id] = 0f
                        QueueStore.updateItem(applicationContext, item.id) {
                            it.copy(status = "Конвертируется", output = "", progress = 0)
                        }
                        publishProgress()
                        updateNotification("Конвертация · " + activeNames.size + " активных задач")

                        var lastItemProgress = -1
                        try {
                            val saved = convertOne(item, bitrate, outputUri) { fraction ->
                                val safeProgress = (fraction * 100f).toInt().coerceIn(0, 99)
                                fractions[item.id] = fraction.coerceIn(0f, 0.995f)
                                if (safeProgress != lastItemProgress) {
                                    lastItemProgress = safeProgress
                                    QueueStore.updateItem(applicationContext, item.id) {
                                        it.copy(progress = safeProgress)
                                    }
                                }
                                publishProgress()
                            }
                            QueueStore.updateItem(applicationContext, item.id) {
                                it.copy(status = "Готово", output = saved, progress = 100)
                            }
                            deleteImportedSourceIfOwned(item)
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            QueueStore.updateItem(applicationContext, item.id) {
                                if (it.status == "Конвертируется") it.copy(status = "В очереди", output = "", progress = 0) else it
                            }
                            throw cancelled
                        } catch (error: Exception) {
                            val message = error.message?.take(180) ?: "Ошибка конвертации"
                            QueueStore.updateItem(applicationContext, item.id) {
                                it.copy(status = "Ошибка", output = message)
                            }
                        } finally {
                            activeNames.remove(item.id)
                            fractions.remove(item.id)
                            completed.incrementAndGet()
                            publishProgress()
                            updateNotification("Обработано " + completed.get() + " из " + pending.size)
                        }
                    }
                }
            }.awaitAll()
        }

        val pendingIds = pending.mapTo(mutableSetOf()) { it.id }
        val finalItems = QueueStore.read(applicationContext).filter { it.id in pendingIds }
        val successes = finalItems.count { it.status == "Готово" }
        val failures = finalItems.count { it.status == "Ошибка" }
        storeProgress(100, pending.size, pending.size, 0L, parallelism, "Готово")
        updateNotification("Готово · " + successes + " успешно · ошибок: " + failures)
        Result.success()
    }

    private suspend fun convertOne(
        item: AudioItem,
        bitrate: Int,
        treeUri: String?,
        onProgress: (Float) -> Unit
    ): String {
        val inputExtension = when {
            item.name.endsWith(".mp4", true) -> "mp4"
            item.name.endsWith(".avi", true) -> "avi"
            else -> "m4a"
        }
        val input = File(applicationContext.cacheDir, "input_" + item.id + "." + inputExtension)
        val output = File(applicationContext.cacheDir, "output_" + item.id + ".mp3")
        try {
            val inputUri = Uri.parse(item.uri)
            val sourceStream = if (inputUri.scheme == "file") {
                File(inputUri.path ?: error("Некорректный путь к импортированному файлу")).inputStream()
            } else {
                applicationContext.contentResolver.openInputStream(inputUri)
                    ?: error("Не удалось открыть исходный файл")
            }
            sourceStream.use { source ->
                FileOutputStream(input).use { target -> source.copyTo(target) }
            }
            if (!input.exists() || input.length() == 0L) error("Исходный файл пуст")

            val durationSeconds = probeDuration(input)
            val outputBitrate = if (bitrate == AutoBitrateResolver.AUTO) {
                resolveAutoBitrate(input)
            } else {
                bitrate
            }
            val arguments = arrayOf(
                "-hide_banner",
                "-loglevel", "error",
                "-nostdin",
                "-y",
                "-threads", "1",
                "-i", input.absolutePath,
                "-map", "0:a:0",
                "-vn",
                "-c:a", "libmp3lame",
                "-threads", "1",
                "-b:a", outputBitrate.toString() + "k",
                "-map_metadata", "0",
                "-id3v2_version", "3",
                "-write_xing", "1",
                output.absolutePath
            )
            val session = executeWithStatistics(arguments) { timeMillis ->
                if (durationSeconds > 0.0) {
                    onProgress((timeMillis / (durationSeconds * 1000.0)).toFloat())
                }
            }
            if (!ReturnCode.isSuccess(session.returnCode)) {
                error(session.failStackTrace?.takeLast(500) ?: "FFmpeg не смог обработать аудио")
            }
            if (!output.exists() || output.length() < 128) error("MP3 не был создан")
            onProgress(1f)
            return synchronized(OUTPUT_SAVE_LOCK) {
                saveOutput(output, item.name, treeUri)
            }
        } finally {
            input.delete()
            output.delete()
        }
    }


    private fun resolveAutoBitrate(input: File): Int {
        return runCatching {
            val session = FFprobeKit.executeWithArguments(
                arrayOf(
                    "-v", "error",
                    "-select_streams", "a:0",
                    "-show_entries", "stream=codec_name,bit_rate:format=bit_rate",
                    "-of", "json",
                    input.absolutePath
                )
            )
            val root = org.json.JSONObject(session.output ?: "{}")
            val stream = root.optJSONArray("streams")?.optJSONObject(0)
            val codec = stream?.optString("codec_name")?.takeIf { it.isNotBlank() }
            val streamBitrate = stream?.optString("bit_rate")?.toLongOrNull()?.takeIf { it > 0L }
            val formatBitrate = root.optJSONObject("format")
                ?.optString("bit_rate")?.toLongOrNull()?.takeIf { it > 0L }
            AutoBitrateResolver.choose(codec, streamBitrate ?: formatBitrate)
        }.getOrDefault(192)
    }

    private fun probeDuration(input: File): Double {
        return runCatching {
            val session = FFprobeKit.executeWithArguments(
                arrayOf(
                    "-v", "error",
                    "-show_entries", "format=duration",
                    "-of", "default=noprint_wrappers=1:nokey=1",
                    input.absolutePath
                )
            )
            session.output?.trim()?.lineSequence()
                ?.firstOrNull()
                ?.toDoubleOrNull()
                ?.takeIf { it.isFinite() && it > 0.0 }
                ?: 0.0
        }.getOrDefault(0.0)
    }

    private suspend fun executeWithStatistics(
        arguments: Array<String>,
        onTime: (Double) -> Unit
    ): FFmpegSession = suspendCancellableCoroutine { continuation ->
        val session = FFmpegKit.executeWithArgumentsAsync(
            arguments,
            { completedSession ->
                if (continuation.isActive) continuation.resume(completedSession)
            },
            null,
            { statistics ->
                onTime(statistics.time)
            }
        )
        continuation.invokeOnCancellation {
            FFmpegKit.cancel(session.sessionId)
        }
    }

    private fun saveOutput(source: File, originalName: String, treeUri: String?): String {
        val base = originalName.substringBeforeLast('.', originalName)
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .ifBlank { "audio" }

        val directPath = OutputTarget.fileSystemPath(treeUri)
        if (directPath != null) {
            return saveToSelectedFileSystemFolder(source, base, File(directPath))
        }

        if (!treeUri.isNullOrBlank()) {
            val folder = DocumentFile.fromTreeUri(applicationContext, Uri.parse(treeUri))
                ?: error("Папка сохранения недоступна")
            if (!folder.canWrite()) error("Нет доступа на запись в выбранную папку")
            var candidate = base + ".mp3"
            var suffix = 2
            while (folder.findFile(candidate) != null) {
                candidate = base + " (" + suffix + ").mp3"
                suffix++
            }
            val target = folder.createFile("audio/mpeg", candidate)
                ?: error("Не удалось создать MP3")
            try {
                applicationContext.contentResolver.openOutputStream(target.uri, "w")?.use { out ->
                    source.inputStream().use { it.copyTo(out) }
                } ?: error("Не удалось записать MP3")
                return target.uri.toString()
            } catch (error: Exception) {
                target.delete()
                throw error
            }
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveToPublicDownloadsMediaStore(source, base)
        } else {
            saveToLegacyPublicDownloads(source, base)
        }
    }


    private fun saveToSelectedFileSystemFolder(source: File, base: String, directory: File): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            error("Доступ ко всем файлам отключён. Открой настройки места сохранения и выдай доступ снова.")
        }
        if (!directory.exists() && !directory.mkdirs()) {
            error("Не удалось создать или открыть папку: " + directory.absolutePath)
        }
        if (!directory.isDirectory || !directory.canWrite()) {
            error("Нет доступа на запись в папку: " + directory.absolutePath)
        }

        var target = File(directory, base + ".mp3")
        var suffix = 2
        while (target.exists()) {
            target = File(directory, base + " (" + suffix + ").mp3")
            suffix++
        }
        try {
            source.copyTo(target, overwrite = false)
            if (!target.isFile || target.length() != source.length()) {
                error("MP3 не удалось корректно сохранить в выбранную папку.")
            }
            return target.absolutePath
        } catch (error: Exception) {
            target.delete()
            throw error
        }
    }

    @android.annotation.TargetApi(Build.VERSION_CODES.Q)
    private fun saveToPublicDownloadsMediaStore(source: File, base: String): String {
        val resolver = applicationContext.contentResolver
        val relativePath = Environment.DIRECTORY_DOWNLOADS + "/" + DOWNLOADS_FOLDER + "/"
        var candidate = base + ".mp3"
        var suffix = 2

        fun exists(name: String): Boolean {
            val selection = MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " +
                MediaStore.MediaColumns.RELATIVE_PATH + "=?"
            return resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns._ID),
                selection,
                arrayOf(name, relativePath),
                null
            )?.use { it.moveToFirst() } ?: false
        }

        while (exists(candidate)) {
            candidate = base + " (" + suffix + ").mp3"
            suffix++
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, candidate)
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/mpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Android не смог создать MP3 в общей папке Download")
        try {
            val copied = resolver.openOutputStream(uri, "w")?.use { output ->
                source.inputStream().use { it.copyTo(output) }
            } ?: error("Не удалось записать MP3 в общую папку Download")
            if (copied != source.length()) {
                error("MP3 не удалось полностью записать в общую папку Download.")
            }
            val publish = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            val updated = resolver.update(uri, publish, null, null)
            if (updated <= 0) error("Android не смог опубликовать MP3 в Download.")
            return uri.toString()
        } catch (error: Exception) {
            resolver.delete(uri, null, null)
            throw error
        }
    }

    @Suppress("DEPRECATION")
    private fun saveToLegacyPublicDownloads(source: File, base: String): String {
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val directory = File(downloads, DOWNLOADS_FOLDER)
        if (!directory.exists() && !directory.mkdirs()) {
            error("Не удалось создать папку Download/" + DOWNLOADS_FOLDER)
        }
        var target = File(directory, base + ".mp3")
        var suffix = 2
        while (target.exists()) {
            target = File(directory, base + " (" + suffix + ").mp3")
            suffix++
        }
        try {
            source.copyTo(target, overwrite = false)
            if (!target.isFile || target.length() != source.length()) {
                error("MP3 не удалось полностью сохранить в общей папке Download.")
            }
            return target.absolutePath
        } catch (error: Exception) {
            target.delete()
            throw error
        }
    }

    private fun deleteImportedSourceIfOwned(item: AudioItem) {
        val uri = Uri.parse(item.uri)
        if (uri.scheme != "file") return
        val path = uri.path ?: return
        val source = runCatching { File(path).canonicalFile }.getOrNull() ?: return
        val ownedDirectory = runCatching {
            File(applicationContext.filesDir, "incoming_m4a").canonicalFile
        }.getOrNull() ?: return
        if (source.parentFile == ownedDirectory && source.isFile) {
            source.delete()
        }
    }

    private fun storeProgress(
        percent: Int,
        done: Int,
        total: Int,
        etaMillis: Long,
        parallelism: Int,
        current: String
    ) {
        applicationContext.getSharedPreferences(PROGRESS_PREFS, Context.MODE_PRIVATE).edit()
            .putInt("percent", percent.coerceIn(0, 100))
            .putInt("done", done)
            .putInt("total", total)
            .putLong("eta_ms", etaMillis)
            .putInt("parallelism", parallelism)
            .putString("current", current)
            .apply()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Конвертация аудио", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun createForegroundInfo(text: String): ForegroundInfo {
        val notification = buildNotification(text)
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

    private fun updateNotification(text: String) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification =
        NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Конвертер м4а в мп3")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
}
