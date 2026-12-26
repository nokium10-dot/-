package ru.pirtech.m4atomp3

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class ConvertWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    companion object {
        const val UNIQUE_WORK = "m4a_to_mp3_conversion"
        private const val CHANNEL_ID = "m4a_converter"
        private const val NOTIFICATION_ID = 4107
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        createChannel()
        setForeground(createForegroundInfo("Подготовка очереди"))
        val items = QueueStore.read(applicationContext).toMutableList()
        val bitrate = QueueStore.bitrate(applicationContext)
        val outputUri = QueueStore.outputUri(applicationContext)
        var failures = 0

        for (index in items.indices) {
            if (isStopped) return@withContext Result.failure()
            val item = items[index]
            if (item.status == "Готово") continue

            items[index] = item.copy(status = "Конвертируется", output = "")
            QueueStore.write(applicationContext, items)
            updateNotification("Файл " + (index + 1) + " из " + items.size + ": " + item.name)

            val result = runCatching { convertOne(item, bitrate, outputUri) }
            if (result.isSuccess) {
                items[index] = item.copy(status = "Готово", output = result.getOrThrow())
            } else {
                failures++
                items[index] = item.copy(status = "Ошибка", output = result.exceptionOrNull()?.message?.take(120) ?: "Ошибка конвертации")
            }
            QueueStore.write(applicationContext, items)
        }

        updateNotification(if (failures == 0) "Готово · " + items.count { it.status == "Готово" } + " файлов" else "Завершено · ошибок: " + failures)
        Result.success()
    }

    private fun convertOne(item: AudioItem, bitrate: Int, treeUri: String?): String {
        val input = File(applicationContext.cacheDir, "input_" + item.id + ".m4a")
        val output = File(applicationContext.cacheDir, "output_" + item.id + ".mp3")
        try {
            applicationContext.contentResolver.openInputStream(Uri.parse(item.uri))?.use { source ->
                FileOutputStream(input).use { target -> source.copyTo(target) }
            } ?: error("Не удалось открыть исходный файл")
            if (!input.exists() || input.length() == 0L) error("Исходный файл пуст")

            val command = "-hide_banner -nostdin -y -i " + quote(input.absolutePath) +
                " -map 0:a:0 -vn -c:a libmp3lame -b:a " + bitrate + "k -map_metadata 0 -id3v2_version 3 " + quote(output.absolutePath)
            val session = FFmpegKit.execute(command)
            if (!ReturnCode.isSuccess(session.returnCode)) {
                error(session.failStackTrace?.takeLast(400) ?: "FFmpeg не смог обработать аудио")
            }
            if (!output.exists() || output.length() < 128) error("MP3 не был создан")
            return saveOutput(output, item.name, treeUri)
        } finally {
            input.delete()
            output.delete()
        }
    }

    private fun saveOutput(source: File, originalName: String, treeUri: String?): String {
        val base = originalName.substringBeforeLast('.', originalName).ifBlank { "audio" }
        val name = base + ".mp3"
        if (!treeUri.isNullOrBlank()) {
            val folder = DocumentFile.fromTreeUri(applicationContext, Uri.parse(treeUri)) ?: error("Папка сохранения недоступна")
            if (!folder.canWrite()) error("Нет доступа на запись в выбранную папку")
            var candidate = name
            var suffix = 2
            while (folder.findFile(candidate) != null) {
                candidate = base + " (" + suffix + ").mp3"
                suffix++
            }
            val target = folder.createFile("audio/mpeg", candidate) ?: error("Не удалось создать MP3")
            applicationContext.contentResolver.openOutputStream(target.uri, "w")?.use { out ->
                source.inputStream().use { it.copyTo(out) }
            } ?: error("Не удалось записать MP3")
            return target.name ?: candidate
        }

        val folder = File(applicationContext.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: applicationContext.filesDir, "M4A в MP3")
        if (!folder.exists() && !folder.mkdirs()) error("Не удалось создать папку Documents")
        var target = File(folder, name)
        var suffix = 2
        while (target.exists()) {
            target = File(folder, base + " (" + suffix + ").mp3")
            suffix++
        }
        source.copyTo(target, overwrite = false)
        return target.absolutePath
    }

    private fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Конвертация аудио", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun createForegroundInfo(text: String): ForegroundInfo {
        val notification = buildNotification(text)
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(NOTIFICATION_ID, notification)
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
