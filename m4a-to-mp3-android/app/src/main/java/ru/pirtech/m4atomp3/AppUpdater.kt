package ru.pirtech.m4atomp3

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

internal data class AppRelease(
    val version: String,
    val tag: String,
    val apkUrl: String,
    val notes: String
)

internal data class AppDownloadProgress(
    val percent: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val bytesPerSecond: Long
)

internal sealed interface UpdateCheckResult {
    data class Available(val release: AppRelease) : UpdateCheckResult
    data class UpToDate(val currentVersion: String) : UpdateCheckResult
    data class Failed(val reason: String) : UpdateCheckResult
}

internal object AppUpdater {
    private const val RELEASES_URL =
        "https://api.github.com/repos/nokium10-dot/-/releases?per_page=50"
    private const val APK_PREFIX = "M4A-to-MP3-Android-"
    private const val APK_NAME = "M4A-to-MP3-update.apk"

    suspend fun checkLatest(context: Context): UpdateCheckResult = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            connection = URL(RELEASES_URL).openConnection() as HttpURLConnection
            connection.connectTimeout = 12_000
            connection.readTimeout = 12_000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            connection.setRequestProperty("User-Agent", "M4A-to-MP3-Android-Updater")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("GitHub вернул HTTP " + connection.responseCode)
            }

            val releases = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
            val candidates = mutableListOf<AppRelease>()
            for (index in 0 until releases.length()) {
                val item = releases.getJSONObject(index)
                val tag = item.optString("tag_name")
                if (item.optBoolean("draft") || item.optBoolean("prerelease") ||
                    !tag.startsWith("android-v")
                ) continue

                val version = tag.removePrefix("android-v")
                if (!version.matches(Regex("^[0-9]+(\\.[0-9]+)*$"))) continue

                val assets = item.optJSONArray("assets") ?: JSONArray()
                var apkUrl: String? = null
                for (assetIndex in 0 until assets.length()) {
                    val asset = assets.getJSONObject(assetIndex)
                    val name = asset.optString("name")
                    val url = asset.optString("browser_download_url")
                    if (name.startsWith(APK_PREFIX) && name.endsWith(".apk") &&
                        Uri.parse(url).let { it.scheme == "https" && it.host == "github.com" }
                    ) {
                        apkUrl = url
                        break
                    }
                }
                if (apkUrl != null) {
                    candidates += AppRelease(
                        version = version,
                        tag = tag,
                        apkUrl = apkUrl,
                        notes = item.optString("body").trim()
                    )
                }
            }

            val latest = candidates.maxWithOrNull { left, right ->
                compareVersions(left.version, right.version)
            }
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            val installed = packageInfo.versionName.orEmpty().substringBefore('-').ifBlank { "0.0.0" }
            if (latest == null) {
                UpdateCheckResult.Failed("На GitHub пока не найдено опубликованной Android-версии.")
            } else if (compareVersions(latest.version, installed) > 0) {
                UpdateCheckResult.Available(latest)
            } else {
                UpdateCheckResult.UpToDate(installed)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            UpdateCheckResult.Failed(
                error.message?.takeIf { it.isNotBlank() } ?: "Не удалось связаться с GitHub."
            )
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun download(
        context: Context,
        release: AppRelease,
        onProgress: (AppDownloadProgress) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val destinationDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: throw IOException("Внешнее хранилище недоступно для загрузки обновления.")
        if (!destinationDir.exists() && !destinationDir.mkdirs()) {
            throw IOException("Не удалось создать временную папку обновления.")
        }
        val destination = File(destinationDir, APK_NAME)
        if (destination.exists() && !destination.delete()) {
            throw IOException("Не удалось удалить предыдущий файл обновления.")
        }

        val request = DownloadManager.Request(Uri.parse(release.apkUrl))
            .setTitle("Обновление конвертера")
            .setDescription("Загрузка версии " + release.version)
            .setMimeType("application/vnd.android.package-archive")
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, APK_NAME)

        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val downloadId = manager.enqueue(request)
        try {
            withTimeout(20 * 60 * 1000L) {
                var previousBytes = 0L
                var previousAt = SystemClock.elapsedRealtime()
                var smoothedBytesPerSecond = 0.0
                while (true) {
                    var found = false
                    var state = -1
                    var reason = 0
                    var downloaded = 0L
                    var total = -1L
                    manager.query(DownloadManager.Query().setFilterById(downloadId))?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            found = true
                            state = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                            reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                            downloaded = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                            total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                        }
                    }
                    if (!found) throw IOException("Android Download Manager потерял задачу загрузки.")

                    val percent = if (total > 0L) {
                        ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                    } else 0
                    val now = SystemClock.elapsedRealtime()
                    val elapsed = (now - previousAt).coerceAtLeast(1L)
                    val deltaBytes = (downloaded - previousBytes).coerceAtLeast(0L)
                    val instantSpeed = deltaBytes * 1000.0 / elapsed.toDouble()
                    smoothedBytesPerSecond = when {
                        deltaBytes > 0L && smoothedBytesPerSecond <= 0.0 -> instantSpeed
                        deltaBytes > 0L -> smoothedBytesPerSecond * 0.65 + instantSpeed * 0.35
                        else -> smoothedBytesPerSecond * 0.80
                    }
                    previousBytes = downloaded
                    previousAt = now
                    val progress = AppDownloadProgress(
                        percent = percent,
                        downloadedBytes = downloaded,
                        totalBytes = total,
                        bytesPerSecond = smoothedBytesPerSecond.toLong().coerceAtLeast(0L)
                    )
                    withContext(Dispatchers.Main.immediate) { onProgress(progress) }

                    when (state) {
                        DownloadManager.STATUS_SUCCESSFUL -> {
                            if (!destination.isFile || destination.length() < 1_000_000L) {
                                throw IOException("Загруженный APK не прошёл проверку размера.")
                            }
                            withContext(Dispatchers.Main.immediate) {
                                onProgress(progress.copy(percent = 100))
                            }
                            return@withTimeout destination
                        }
                        DownloadManager.STATUS_FAILED -> {
                            throw IOException("Ошибка загрузки APK (код " + reason + ").")
                        }
                    }
                    delay(450L)
                }
                throw IOException("Загрузка прервана.")
            }
        } catch (error: Throwable) {
            runCatching { manager.remove(downloadId) }
            runCatching { destination.delete() }
            throw error
        }
    }

    private fun compareVersions(left: String, right: String): Int {
        val a = left.split('.').map { it.toIntOrNull() ?: 0 }
        val b = right.split('.').map { it.toIntOrNull() ?: 0 }
        for (index in 0 until maxOf(a.size, b.size)) {
            val first = a.getOrElse(index) { 0 }
            val second = b.getOrElse(index) { 0 }
            if (first != second) return first.compareTo(second)
        }
        return 0
    }
}
