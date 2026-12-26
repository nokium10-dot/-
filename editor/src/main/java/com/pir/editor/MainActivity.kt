package com.pir.editor

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

private val bg = Color(0xFF090B12)
private val panel = Color(0xFF171B28)
private val accent = Color(0xFF8B7CFF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = accent, background = bg, surface = panel)) { EditorScreen() } }
    }
}

@Composable
fun EditorScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var video by remember { mutableStateOf<Uri?>(null) }
    var music by remember { mutableStateOf<Uri?>(null) }
    var speed by remember { mutableFloatStateOf(1f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var selected by remember { mutableStateOf("Glow") }
    var beatMarkers by remember { mutableStateOf(listOf<Long>()) }
    var status by remember { mutableStateOf("Добавь видео и музыку, чтобы начать монтаж") }
    val player = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(Unit) { onDispose { player.release() } }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            video = uri
            player.setMediaItem(MediaItem.fromUri(uri)); player.prepare(); player.playWhenReady = false
            status = "Видео добавлено"
        }
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { music = uri; status = "Музыка добавлена: ${uri.lastPathSegment ?: "аудио"}" }
    }
    val presets = listOf("Glow","Flash","Blur","RGB Split","Shake","Zoom","Velocity","VHS","Glitch","3D Spin","Fade","Chromatic")
    Column(Modifier.fillMaxSize().background(bg).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Column { Text("PIR EDITOR", color = Color.White, fontSize = 22.sp); Text("MOBILE VIDEO STUDIO", color = Color.Gray, fontSize = 10.sp) }
            Text("BETA 1.0", color = accent, fontSize = 11.sp)
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
            if (video != null) AndroidView(factory = { PlayerView(it).apply { this.player = player; useController = true } }, modifier = Modifier.fillMaxSize())
            else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Movie, null, tint = accent, modifier = Modifier.size(48.dp))
                Text("Предпросмотр проекта", color = Color.White)
                Text("Импортируй видео для начала", color = Color.Gray, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(status, color = Color.LightGray, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = { videoPicker.launch(arrayOf("video/*")) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.VideoLibrary,null); Spacer(Modifier.width(5.dp)); Text("Видео") }
            OutlinedButton(onClick = { audioPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.AudioFile,null); Spacer(Modifier.width(5.dp)); Text("Моя музыка") }
        }
        Card(colors = CardDefaults.cardColors(containerColor = panel), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Таймлайн / биты", color = Color.White)
                    Text("${beatMarkers.size} маркеров", color = accent, fontSize = 12.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { beatMarkers = beatMarkers + player.currentPosition; status = "Бит отмечен на ${player.currentPosition} мс" }, modifier = Modifier.weight(1f)) { Text("+ БИТ") }
                    OutlinedButton(onClick = { beatMarkers = emptyList() }, modifier = Modifier.weight(1f)) { Text("Очистить") }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    beatMarkers.forEachIndexed { i, marker ->
                        AssistChip(onClick = { player.seekTo(marker) }, label = { Text("${i+1}: ${marker/1000}s") })
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Скорость / растяжение", color = Color.White)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${"%.2f".format(speed)}×", color = accent, modifier = Modifier.width(55.dp))
            Slider(value = speed, onValueChange = { speed = it; player.setPlaybackSpeed(it) }, valueRange = 0.25f..3f)
        }
        Text("Масштаб кадра  ${"%.1f".format(zoom)}×", color = Color.White, fontSize = 12.sp)
        Slider(value = zoom, onValueChange = { zoom = it }, valueRange = 1f..2.5f)
        Text("Эффекты и пресеты", color = Color.White)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            items(presets) { preset -> FilterChip(selected = selected == preset, onClick = { selected = preset }, label = { Text(preset) }) }
        }
        Text("Выбран пресет: $selected", color = accent, fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        Text("Бета: импорт и предпросмотр видео, импорт музыки, скорость и ручные маркеры битов. Экспорт и реальные эффекты добавлю следующим этапом.", color = Color.Gray, fontSize = 10.sp)
    }
}
