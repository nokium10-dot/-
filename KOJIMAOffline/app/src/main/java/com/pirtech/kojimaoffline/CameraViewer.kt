package com.pirtech.kojimaoffline

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

@Composable
fun CameraViewerDialog(ip: String, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var streamUrl by remember(ip) { mutableStateOf("rtsp://$ip:554/stream1") }
    var startToken by remember(ip) { mutableIntStateOf(0) }
    var playbackError by remember(ip) { mutableStateOf("") }

    val player = remember(startToken) {
        if (startToken == 0) null else ExoPlayer.Builder(context).build().apply {
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    playbackError = error.message ?: "Ошибка воспроизведения RTSP"
                }
            })
            setMediaItem(MediaItem.fromUri(streamUrl.trim()))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        onDispose { player?.release() }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxWidth().padding(12.dp), shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("Просмотр камеры", style = MaterialTheme.typography.titleLarge)
                Text("Локальная камера · $ip", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(value = streamUrl, onValueChange = { streamUrl = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("RTSP-адрес потока") }, placeholder = { Text("rtsp://логин:пароль@IP:554/путь") })
                Text("Путь потока зависит от модели камеры. Если /stream1 не подходит, укажи RTSP URL из настроек камеры или ONVIF-клиента.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { playbackError = ""; startToken++ }) { Text("Подключить") }
                    OutlinedButton(onClick = onDismiss) { Text("Закрыть") }
                }
                if (player != null) {
                    Spacer(Modifier.height(12.dp))
                    AndroidView(modifier = Modifier.fillMaxWidth().height(230.dp), factory = { viewContext -> PlayerView(viewContext).apply { useController = true; this.player = player } }, update = { it.player = player })
                }
                if (playbackError.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(playbackError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
