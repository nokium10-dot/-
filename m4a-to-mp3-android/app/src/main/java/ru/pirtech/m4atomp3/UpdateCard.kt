package ru.pirtech.m4atomp3

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch

@Composable
internal fun UpdateCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableIntStateOf(0) }
    var downloadSpeed by remember { mutableLongStateOf(0L) }
    var downloadedBytes by remember { mutableLongStateOf(0L) }
    var totalBytes by remember { mutableLongStateOf(-1L) }
    var status by remember { mutableStateOf("Проверяй релизы GitHub прямо отсюда.") }
    var release by remember { mutableStateOf<AppRelease?>(null) }
    var installerUri by remember { mutableStateOf<Uri?>(null) }
    var installAllowed by remember {
        mutableStateOf(Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls())
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        installAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()
        status = if (installAllowed) {
            "Разрешение выдано. Теперь можно установить APK."
        } else {
            "Android пока не разрешил установку из этого приложения."
        }
    }

    Card(
        shape = RoundedCornerShape(30.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xC31F2033)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                androidx.compose.foundation.layout.Box(
                    Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFFB8A7FF).copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.material3.Icon(
                        Icons.Default.SystemUpdateAlt,
                        contentDescription = null,
                        tint = Color(0xFFB8A7FF),
                        modifier = Modifier.size(24.dp)
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text("Обновления", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("Проверка новых версий", color = Color(0xFFAAA9BE), fontSize = 11.sp)
                }
            }
            Text(
                status,
                color = Color(0xFFAAA9BE),
                fontSize = 12.sp
            )

            if (downloading) {
                LinearWavyProgressIndicator(
                    progress = { downloadProgress / 100f },
                    modifier = Modifier.fillMaxWidth().height(30.dp),
                    color = Color(0xFF8FE5D5),
                    trackColor = Color.White.copy(alpha = 0.12f),
                    wavelength = 30.dp
                )
                Text("Загрузка APK: " + downloadProgress + "%", color = Color(0xFF8FE5D5), fontSize = 11.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        formatDownloadSpeed(downloadSpeed),
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        formatDownloadSize(downloadedBytes) + if (totalBytes > 0L) " / " + formatDownloadSize(totalBytes) else " загружено",
                        color = Color(0xFFAAA9BE),
                        fontSize = 10.sp
                    )
                }
            }

            if (release != null && installerUri == null && !downloading) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Доступно: " + release!!.version,
                        color = Color(0xFF8FE5D5),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    if (release!!.notes.isNotBlank()) {
                        Text(release!!.notes.take(420), color = Color(0xFFAAA9BE), fontSize = 11.sp)
                    }
                }
            }

            if (installerUri != null && !installAllowed) {
                OutlinedButton(
                    onClick = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + context.packageName)
                        )
                        permissionLauncher.launch(intent)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text("Разрешить установку APK")
                }
                Text(
                    "Это системное разрешение Android. Оно нужно только для установки скачанного обновления.",
                    color = Color(0xFFAAA9BE),
                    fontSize = 10.sp
                )
            }

            if (installerUri != null && installAllowed) {
                Button(
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW)
                            .setDataAndType(installerUri, "application/vnd.android.package-archive")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8FE5D5), contentColor = Color(0xFF10101B))
                ) {
                    Text("Установить обновление", fontWeight = FontWeight.Bold)
                }
            }

            if (installerUri == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            scope.launch {
                                checking = true
                                status = "Подключаюсь к GitHub…"
                                release = null
                                when (val result = AppUpdater.checkLatest(context)) {
                                    is UpdateCheckResult.Available -> {
                                        release = result.release
                                        status = "Найдена новая версия."
                                    }
                                    is UpdateCheckResult.UpToDate -> {
                                        status = "Установлена последняя версия " + result.currentVersion + "."
                                    }
                                    is UpdateCheckResult.Failed -> {
                                        status = result.reason
                                    }
                                }
                                checking = false
                            }
                        },
                        enabled = !checking && !downloading,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(20.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB8A7FF), contentColor = Color(0xFF10101B))
                    ) {
                        Text(if (checking) "Проверка…" else "Проверить", fontWeight = FontWeight.Bold)
                    }
                    if (release != null && !downloading) {
                        Button(
                            onClick = {
                                val selected = release ?: return@Button
                                scope.launch {
                                    downloading = true
                                    downloadProgress = 0
                                    downloadSpeed = 0L
                                    downloadedBytes = 0L
                                    totalBytes = -1L
                                    status = "Скачиваю версию " + selected.version + "…"
                                    try {
                                        val file = AppUpdater.download(context, selected) { progress ->
                                            downloadProgress = progress.percent
                                            downloadSpeed = progress.bytesPerSecond
                                            downloadedBytes = progress.downloadedBytes
                                            totalBytes = progress.totalBytes
                                        }
                                        installerUri = FileProvider.getUriForFile(
                                            context,
                                            context.packageName + ".fileprovider",
                                            file
                                        )
                                        installAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                                            context.packageManager.canRequestPackageInstalls()
                                        status = "APK скачан и готов к установке."
                                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                        throw cancelled
                                    } catch (error: Exception) {
                                        status = error.message ?: "Не удалось скачать обновление."
                                    } finally {
                                        downloading = false
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(20.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8FE5D5), contentColor = Color(0xFF10101B))
                        ) {
                            Text("Скачать", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

 
private fun formatDownloadSpeed(bytesPerSecond: Long): String {
    val value = bytesPerSecond.coerceAtLeast(0L).toDouble()
    return when {
        value >= 1024.0 * 1024.0 -> String.format(java.util.Locale.US, "%.2f MB/s", value / (1024.0 * 1024.0))
        value >= 1024.0 -> String.format(java.util.Locale.US, "%.0f KB/s", value / 1024.0)
        else -> String.format(java.util.Locale.US, "%.0f B/s", value)
    }
}

private fun formatDownloadSize(bytes: Long): String {
    if (bytes < 0L) return "—"
    val value = bytes.toDouble()
    return when {
        value >= 1024.0 * 1024.0 -> String.format(java.util.Locale.US, "%.1f MB", value / (1024.0 * 1024.0))
        value >= 1024.0 -> String.format(java.util.Locale.US, "%.0f KB", value / 1024.0)
        else -> bytes.toString() + " B"
    }
}
