package com.pirtech.kojimaoffline

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val Bg = Color(0xFF080D17)
private val Panel = Color(0xFF111B2B)
private val Accent = Color(0xFF73E0C1)
private val Muted = Color(0xFF91A0B5)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { KojimaApp() }
    }
}

@Composable
fun KojimaApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var progressText by remember { mutableStateOf("Готово к поиску") }
    var devices by remember { mutableStateOf(emptyList<FoundDevice>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf("Все") }
    val filters = listOf("Все", "IoT", "Камеры", "ТВ", "Сеть")
    val shown = devices.filter {
        when (selected) {
            "IoT" -> it.kind.contains("IoT", true) || it.kind.contains("умная", true) ||
                it.kind.contains("лампа", true) || it.kind.contains("свет", true) ||
                it.kind.contains("розетка", true) || it.kind.contains("выключ", true) ||
                it.kind.contains("реле", true) || it.kind.contains("датчик", true) ||
                it.name.contains("Tuya", true) || it.name.contains("MiIO", true)
            "Камеры" -> DeviceActionTools.isCamera(it)
            "ТВ" -> it.kind.contains("ТВ") || it.kind.contains("приставка")
            "Сеть" -> it.kind.contains("Сетев") || it.kind.contains("локальной сети") || it.kind.contains("Веб")
            else -> true
        }
    }
    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Bg, surface = Panel, onPrimary = Color(0xFF06130F), onBackground = Color.White, onSurface = Color.White)) {
        Scaffold(containerColor = Bg) { padding ->
            Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF14283A), Bg))).padding(padding).padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(24.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).background(Accent.copy(alpha = .14f), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Hub, null, tint = Accent) }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("KOJIMA HOME", fontSize = 21.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
                        Text("OFFLINE NETWORK SCANNER", color = Muted, fontSize = 10.sp, letterSpacing = 1.6.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    Surface(color = Color(0xFF12352F), shape = CircleShape) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(6.dp).background(Accent, CircleShape))
                            Spacer(Modifier.width(6.dp))
                            Text("LOCAL", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
                Text("Устройства вашей сети", fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Text("Поиск работает с VPN и без него: Tuya, UPnP, ONVIF, mDNS, CoAP, BACnet, KNX, ECHONET и сканирование локальной сети.", color = Muted, fontSize = 13.sp)
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard("НАЙДЕНО", devices.size.toString(), Modifier.weight(1f))
                    StatCard("СЕЙЧАС", if (scanning) "Поиск" else "Ожидание", Modifier.weight(1f))
                }
                Spacer(Modifier.height(14.dp))
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(if (scanning) "Сканирование сети" else "Локальное сканирование", fontWeight = FontWeight.SemiBold)
                                Text(progressText, color = Muted, fontSize = 12.sp)
                            }
                            Button(onClick = {
                                if (!scanning) {
                                    scanning = true; error = null; progress = 0f; progressText = "Подключаемся напрямую к Wi-Fi…"
                                    scope.launch {
                                        try {
                                            val found = DeviceScanner(context).scan { done, total ->
                                                progress = if (total == 0) 0f else done.toFloat() / total
                                                progressText = "Проверено $done из $total адресов"
                                            }
                                            devices = found
                                            progressText = if (found.isEmpty()) "В Wi-Fi-подсети не найдено ответивших устройств" else "Поиск завершён · ${found.size} устройств"
                                        } catch (e: Exception) { error = e.message ?: "Не удалось просканировать сеть"; progressText = "Ошибка сканирования" }
                                        scanning = false
                                    }
                                }
                            }, enabled = !scanning, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color(0xFF07130F)), shape = RoundedCornerShape(14.dp)) {
                                Icon(Icons.Rounded.Radar, null, Modifier.size(17.dp)); Spacer(Modifier.width(7.dp)); Text(if (scanning) "Поиск…" else "Найти")
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        LinearProgressIndicator(progress = { if (scanning) progress else if (devices.isNotEmpty()) 1f else 0f }, modifier = Modifier.fillMaxWidth(), color = Accent, trackColor = Color(0xFF26364A))
                        error?.let { Text(it, color = Color(0xFFFF8B8B), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Обнаруженные устройства", fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("${shown.size}", color = Accent, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    filters.forEach { f -> FilterChip(selected = selected == f, onClick = { selected = f }, label = { Text(f, fontSize = 11.sp) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent, selectedLabelColor = Bg)) }
                }
                Spacer(Modifier.height(8.dp))
                if (shown.isEmpty()) {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Rounded.DevicesOther, null, tint = Color(0xFF52657D), modifier = Modifier.size(42.dp))
                            Spacer(Modifier.height(10.dp))
                            Text(if (devices.isEmpty()) "Пока ничего не найдено" else "В этой категории пусто", color = Muted)
                            Text("Нажмите «Найти», чтобы начать поиск", color = Color(0xFF65758A), fontSize = 12.sp)
                        }
                    }
                } else {
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                        items(shown, key = { it.ip }) { device ->
                            var controlStatus by remember(device.ip) { mutableStateOf("") }
                            var showCameraViewer by remember(device.ip) { mutableStateOf(false) }
                            var showDeviceInfo by remember(device.ip) { mutableStateOf(false) }
                            val isCamera = DeviceActionTools.isCamera(device)
                            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(42.dp).background(Color(0xFF1C3444), RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                                            Icon(when {
                                                isCamera -> Icons.Rounded.Videocam
                                                device.kind.contains("Лампа", true) || device.kind.contains("освещение", true) -> Icons.Rounded.Lightbulb
                                                device.kind.contains("ТВ", true) || device.kind.contains("приставка", true) -> Icons.Rounded.Tv
                                                device.kind.contains("IoT") -> Icons.Rounded.Lightbulb
                                                else -> Icons.Rounded.Router
                                            }, null, tint = Accent)
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(device.name, fontWeight = FontWeight.SemiBold)
                                            Text(device.kind, color = Muted, fontSize = 12.sp)
                                            Text("IP ${device.ip}  ·  Порты: ${device.ports.joinToString()}", color = Color(0xFF6F8299), fontSize = 10.sp)
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                        OutlinedButton(
                                            onClick = {
                                                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("IP-адрес устройства", device.ip))
                                                controlStatus = "IP-адрес скопирован"
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
                                        ) {
                                            Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("IP", fontSize = 11.sp)
                                        }
                                        OutlinedButton(
                                            onClick = { showDeviceInfo = true },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
                                        ) {
                                            Icon(Icons.Rounded.Info, null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Сведения", fontSize = 11.sp)
                                        }
                                        Button(
                                            onClick = {
                                                val uri = android.net.Uri.parse(DeviceActionTools.webUrl(device))
                                                try {
                                                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri))
                                                } catch (_: Exception) {
                                                    controlStatus = "Не удалось открыть адрес устройства"
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Bg)
                                        ) {
                                            Icon(Icons.Rounded.OpenInBrowser, null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Открыть", fontSize = 11.sp)
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    controlStatus = "Проверяю доступные сервисы…"
                                                    controlStatus = DeviceActionTools.testConnection(context, device)
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
                                        ) {
                                            Icon(Icons.Rounded.NetworkCheck, null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Проверить связь", fontSize = 11.sp)
                                        }
                                        if (isCamera) {
                                            OutlinedButton(
                                                onClick = { showCameraViewer = true },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
                                            ) {
                                                Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Просмотр", fontSize = 11.sp)
                                            }
                                        }
                                    }
                                    if (showDeviceInfo) {
                                        AlertDialog(
                                            onDismissRequest = { showDeviceInfo = false },
                                            title = { Text(device.name) },
                                            text = {
                                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text("Тип: " + device.kind)
                                                    Text("IP: " + device.ip)
                                                    Text("Порты: " + device.ports.joinToString().ifBlank { "не определены" })
                                                    Text("Обнаружение: " + device.detail.ifBlank { "локальная Wi-Fi-подсеть" })
                                                    Text("Доступны копирование IP, открытие адреса и диагностика связи.")
                                                }
                                            },
                                            confirmButton = {
                                                TextButton(onClick = { showDeviceInfo = false }) { Text("Закрыть") }
                                            },
                                            dismissButton = {
                                                TextButton(onClick = {
                                                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("IP", device.ip))
                                                    controlStatus = "IP-адрес скопирован"
                                                }) { Text("Копировать IP") }
                                            }
                                        )
                                    }
                                    if (isCamera && showCameraViewer) {
                                        CameraViewerDialog(ip = device.ip, onDismiss = { showCameraViewer = false })
                                    }
                                    if (55443 in device.ports && device.kind.contains("Лампа")) {
                                        Spacer(Modifier.height(10.dp))
                                        Text("Локальное управление Yeelight", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(onClick = {
                                                scope.launch {
                                                    controlStatus = "Отправляю команду…"
                                                    val result = YeelightControl().setPower(device.ip, true)
                                                    controlStatus = if (result.isSuccess) "Команда включения отправлена" else "Не удалось подключиться к лампе"
                                                }
                                            }) { Text("Включить") }
                                            OutlinedButton(onClick = {
                                                scope.launch {
                                                    controlStatus = "Отправляю команду…"
                                                    val result = YeelightControl().setPower(device.ip, false)
                                                    controlStatus = if (result.isSuccess) "Команда выключения отправлена" else "Не удалось подключиться к лампе"
                                                }
                                            }) { Text("Выключить") }
                                            OutlinedButton(onClick = {
                                                scope.launch {
                                                    controlStatus = "Меняю яркость…"
                                                    val result = YeelightControl().setBrightness(device.ip, 100)
                                                    controlStatus = if (result.isSuccess) "Команда яркости 100% отправлена" else "Не удалось изменить яркость"
                                                }
                                            }) { Text("100%") }
                                        }
                                    }
                                    if (controlStatus.isNotBlank()) {
                                        Text(controlStatus, color = Muted, fontSize = 10.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
                Text("Работает локально · данные не отправляются на сервер", color = Color(0xFF5F7187), fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp))
            }
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(label, color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
            Spacer(Modifier.height(4.dp))
            Text(value, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        }
    }
}
