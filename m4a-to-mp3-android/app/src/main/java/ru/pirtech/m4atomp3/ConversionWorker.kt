package ru.pirtech.m4atomp3

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class ConversionWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        createNotificationChannel()
        setForeground(foregroundInfo("Подготовка очереди"))

        val queue = QueueStore.load(applicationContext).toMutableList()
        val bitrate = QueueStore.bitrate(applicationContext)
        val sameFolder = QueueStore.saveNextToOriginals(applicationContext)
        val outputTree = QueueStore.outputTree(applicationContext)
        val pending = queue.indices.filter {
            queue[it].status == QueueStatus.QUEUED ||
                queue[it].status == QueueStatus.FAILED
        }

        if (pending.isEmpty()) return@withContext Result.success()

        var completed = 0
        var failed = 0

        pending.forEachIndexed { order, index ->
            if (isStopped) return@withContext Result.retry()
            val item = queue[index]
            QueueStore.update(applicationContext, item.id) {
                it.copy(status = QueueStatus.PROCESSING, error = "")
            }
            setProgress(
                workDataOf(
                    "progress" to ((order * 100) / pending.size),
                    "current" to item.name,
                    "done" to order,
                    "total" to pending.size
                )
            )
            setForeground(foregroundInfo("Конвертация " + (order + 1) + " из " + pending.size))

            val input = File(applicationContext.cacheDir, "input_" + item.id + ".m4a")
            val output = File(applicationContext.cacheDir, "output_" + item.id + ".mp3")

            try {
                applicationContext.contentResolver.openInputStream(Uri.parse(item.uri)).use { source ->
                    requireNotNull(source) { "Не удалось открыть исходный файл." }
                    FileOutputStream(input).use { destination -> source.copyTo(destination) }
                }
                require(input.exists() && input.length() > 0L) { "Исходный файл пуст." }

                val arguments = arrayOf(
                    "-hide_banner",
                    "-loglevel", "error",
                    "-nostdin",
                    "-y",
                    "-i", input.absolutePath,
                    "-map", "0:a:0",
                    "-vn",
                    "-c:a", "libmp3lame",
                    "-b:a", bitrate.toString() + "k",
                    "-map_metadata", "0",
                    "-id3v2_version", "3",
                    "-write_xing", "1",
                    output.absolutePath
                )
                val session = FFmpegKit.executeWithArguments(arguments)
                if (!ReturnCode.isSuccess(session.returnCode)) {
                    val detail = session.failStackTrace ?: session.allLogsAsString
                    throw IllegalStateException(
                        detail?.takeLast(900)?.ifBlank { null }
                            ?: ("FFmpeg завершил конвертацию с кодом " + session.returnCode + ".")
                    )
                }
                require(output.exists() && output.length() > 1024L) {
                    "MP3 не был создан или получился повреждённым."
                }

                val resultUri = saveResult(item, output, sameFolder, outputTree)
                QueueStore.update(applicationContext, item.id) {
                    it.copy(
                        status = QueueStatus.DONE,
                        outputUri = resultUri,
                        error = ""
                    )
                }
                completed++
            } catch (error: Exception) {
                QueueStore.update(applicationContext, item.id) {
                    it.copy(
                        status = QueueStatus.FAILED,
                        error = error.message ?: "Неизвестная ошибка."
                    )
                }
                failed++
            } finally {
                input.delete()
                output.delete()
            }

            setProgress(
                workDataOf(
                    "progress" to (((order + 1) * 100) / pending.size),
                    "current" to item.name,
                    "done" to (order + 1),
                    "total" to pending.size
                )
            )
        }

        setProgress(
            workDataOf(
                "progress" to 100,
                "done" to pending.size,
                "total" to pending.size,
                "completed" to completed,
                "failed" to failed
            )
        )
        Result.success()
    }

    private fun saveResult(
        item: AudioItem,
        mp3: File,
        sameFolder: Boolean,
        outputTree: String?
    ): String {
        val selectedTree = when {
            sameFolder && !item.originTreeUri.isNullOrBlank() -> item.originTreeUri
            !sameFolder -> outputTree
            else -> null
        }

        if (!selectedTree.isNullOrBlank()) {
            var directory = DocumentFile.fromTreeUri(
                applicationContext,
                Uri.parse(selectedTree)
            ) ?: throw IllegalStateException("Нет доступа к папке сохранения.")

            if (sameFolder && item.relativeFolder.isNotBlank()) {
                item.relativeFolder.split('/').filter { it.isNotBlank() }.forEach { segment ->
                    val existing = directory.findFile(segment)
                    directory = when {
                        existing?.isDirectory == true -> existing
                        existing != null -> throw IllegalStateException("Путь сохранения занят файлом.")
                        else -> directory.createDirectory(segment)
                            ?: throw IllegalStateException("Не удалось создать подпапку.")
                    }
                }
            }

            val outputName = availableName(directory, item.name)
            val target = directory.createFile("audio/mpeg", outputName)
                ?: throw IllegalStateException("Не удалось создать MP3 в выбранной папке.")

            applicationContext.contentResolver.openOutputStream(target.uri, "w").use { stream ->
                requireNotNull(stream) { "Не удалось записать MP3 в выбранную папку." }
                mp3.inputStream().use { input -> input.copyTo(stream) }
            }
            return target.uri.toString()
        }

        val musicDirectory = File(
            applicationContext.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
                ?: applicationContext.filesDir,
            "Конвертер м4а в мп3"
        )
        if (!musicDirectory.exists() && !musicDirectory.mkdirs()) {
            throw IllegalStateException("Не удалось создать папку для MP3.")
        }

        val outputFile = File(musicDirectory, availableFileName(musicDirectory, item.name))
        mp3.copyTo(outputFile, overwrite = false)
        return outputFile.absolutePath
    }

    private fun availableName(directory: DocumentFile, inputName: String): String {
        val base = inputName.substringBeforeLast('.', inputName).ifBlank { "audio" }
        var candidate = base + ".mp3"
        var suffix = 1
        while (directory.findFile(candidate) != null) {
            candidate = base + " (" + suffix + ").mp3"
            suffix++
        }
        return candidate
    }

    private fun availableFileName(directory: File, inputName: String): String {
        val base = inputName.substringBeforeLast('.', inputName).ifBlank { "audio" }
        var candidate = base + ".mp3"
        var suffix = 1
        while (File(directory, candidate).exists()) {
            candidate = base + " (" + suffix + ").mp3"
            suffix++
        }
        return candidate
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = applicationContext.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Конвертация аудио",
                    NotificationManager.IMPORTANCE_LOW
                ).apply { description = "Состояние пакетной конвертации M4A в MP3" }
            )
        }
    }

    private fun foregroundInfo(text: String): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_status_audio)
            .setContentTitle("Конвертер м4а в мп3")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    override fun onStopped() {
        FFmpegKit.cancel()
        super.onStopped()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "m4a_to_mp3_conversion"
        private const val CHANNEL_ID = "m4a_mp3_conversion"
        private const val NOTIFICATION_ID = 2841
    }
}
