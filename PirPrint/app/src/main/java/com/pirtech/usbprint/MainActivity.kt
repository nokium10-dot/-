package com.pirtech.usbprint

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val usbManager by lazy { getSystemService(Context.USB_SERVICE) as UsbManager }
    private val printerName = mutableStateOf("Принтер не найден")
    private val printerDetail = mutableStateOf("Подключите принтер через USB OTG")
    private val printerReady = mutableStateOf(false)
    private val fileName = mutableStateOf("Файл не выбран")
    private val fileDetail = mutableStateOf("PDF · DOC · DOCX · JPG · PNG · WEBP")
    private val statusText = mutableStateOf("Подключите принтер и выберите документ")
    private val printing = mutableStateOf(false)
    private val copies = mutableIntStateOf(1)

    private var selectedUri: Uri? = null
    private var currentDevice: UsbDevice? = null
    private var receiverRegistered = false
    private var pendingPermissionDeviceId: Int? = null
    private var deniedPermissionDeviceId: Int? = null

    private val permissionAction: String
        get() = "$packageName.PIRPRINT_USB_PERMISSION"

    private val openDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedUri = uri
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
            fileName.value = queryDisplayName(uri)
            fileDetail.value = "Файл готов к обработке и печати"
            statusText.value = "Файл выбран. Проверьте подключение принтера."
        }
    }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                permissionAction -> {
                    val device = usbDeviceFrom(intent)
                    if (device != null) {
                        pendingPermissionDeviceId = null
                        currentDevice = device
                        val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                        if (granted) {
                            deniedPermissionDeviceId = null
                            printerReady.value = true
                            printerName.value = friendlyName(device)
                            printerDetail.value = usbDetails(device)
                            statusText.value = "Разрешение получено. Можно печатать."
                        } else {
                            deniedPermissionDeviceId = device.deviceId
                            printerReady.value = false
                            statusText.value = "Разрешение на USB-подключение не выдано."
                        }
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> scanUsb(requestPermission = true)
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val detached = usbDeviceFrom(intent)
                    if (detached == null || detached.deviceId == currentDevice?.deviceId) {
                        currentDevice = null
                        printerReady.value = false
                        printerName.value = "Принтер отключён"
                        printerDetail.value = "Подключите принтер через USB OTG"
                        statusText.value = "USB-принтер отключён."
                    }
                    scanUsb(requestPermission = false)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(16, 15, 24)
        window.navigationBarColor = android.graphics.Color.rgb(16, 15, 24)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            val bg = Color(0xFF100F18)
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF9A7BFF),
                    secondary = Color(0xFFB7A2FF),
                    background = bg,
                    surface = Color(0xFF211F2D),
                    onPrimary = Color.White,
                    onBackground = Color(0xFFF5F2FF),
                    onSurface = Color(0xFFF5F2FF)
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = bg) {
                    PrintHomeScreen(
                        printerName = printerName.value,
                        printerDetail = printerDetail.value,
                        printerReady = printerReady.value,
                        fileName = fileName.value,
                        fileDetail = fileDetail.value,
                        status = statusText.value,
                        printing = printing.value,
                        copies = copies.intValue,
                        canPrint = printerReady.value && selectedUri != null && !printing.value,
                        onScan = {
                            deniedPermissionDeviceId = null
                            scanUsb(requestPermission = true)
                        },
                        onChooseFile = {
                            openDocument.launch(
                                arrayOf(
                                    "application/pdf",
                                    "application/msword",
                                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                    "image/*"
                                )
                            )
                        },
                        onPrint = { startPrint() },
                        onCopiesChange = { copies.intValue = it.coerceIn(1, 10) }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(permissionAction)
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            }
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(usbReceiver, filter)
            }
            receiverRegistered = true
        }
        scanUsb(requestPermission = true)
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            try {
                unregisterReceiver(usbReceiver)
            } catch (_: Exception) {
            }
            receiverRegistered = false
        }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        scanUsb(requestPermission = true)
    }

    private fun scanUsb(requestPermission: Boolean) {
        val candidate = usbManager.deviceList.values.firstOrNull { looksLikePrinter(it) }
        if (candidate == null) {
            if (currentDevice == null || !usbManager.deviceList.containsKey(currentDevice?.deviceName)) {
                currentDevice = null
                printerReady.value = false
                printerName.value = "Принтер не найден"
                printerDetail.value = "Подключите HP или совместимый PCL-принтер через OTG"
                statusText.value = "Ожидание USB-принтера…"
            }
            return
        }

        currentDevice = candidate
        printerName.value = friendlyName(candidate)
        printerDetail.value = usbDetails(candidate)

        if (usbManager.hasPermission(candidate)) {
            pendingPermissionDeviceId = null
            deniedPermissionDeviceId = null
            printerReady.value = true
            statusText.value = "Принтер обнаружен и готов к печати."
        } else {
            printerReady.value = false
            statusText.value = "Найден принтер. Запрашиваем разрешение Android…"
            if (
                requestPermission &&
                pendingPermissionDeviceId != candidate.deviceId &&
                deniedPermissionDeviceId != candidate.deviceId
            ) {
                requestUsbPermission(candidate)
            }
        }
    }

    private fun requestUsbPermission(device: UsbDevice) {
        try {
            val requestIntent = Intent(permissionAction).setPackage(packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
            val pendingIntent = PendingIntent.getBroadcast(this, device.deviceId, requestIntent, flags)
            pendingPermissionDeviceId = device.deviceId
            usbManager.requestPermission(device, pendingIntent)
        } catch (error: Exception) {
            pendingPermissionDeviceId = null
            statusText.value = "Не удалось запросить USB-разрешение: ${error.localizedMessage ?: "ошибка"}"
        }
    }

    private fun looksLikePrinter(device: UsbDevice): Boolean {
        if (device.deviceClass == 7) return true
        var printerInterface = false
        var bulkOut = false
        for (i in 0 until device.interfaceCount) {
            val usbInterface = device.getInterface(i)
            if (usbInterface.interfaceClass == 7) printerInterface = true
            for (j in 0 until usbInterface.endpointCount) {
                val endpoint = usbInterface.getEndpoint(j)
                if (
                    endpoint.type == android.hardware.usb.UsbConstants.USB_ENDPOINT_XFER_BULK &&
                    endpoint.direction == android.hardware.usb.UsbConstants.USB_DIR_OUT
                ) {
                    bulkOut = true
                }
            }
        }
        // HP uses vendor-specific USB interfaces on some device generations.
        return printerInterface || (device.vendorId == 0x03F0 && bulkOut)
    }

    @Suppress("DEPRECATION")
    private fun usbDeviceFrom(intent: Intent): UsbDevice? {
        return if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
    }

    private fun friendlyName(device: UsbDevice): String {
        val manufacturer = runCatching { device.manufacturerName }.getOrNull().orEmpty()
        val product = runCatching { device.productName }.getOrNull().orEmpty()
        val label = listOf(manufacturer, product).filter { it.isNotBlank() }.distinct().joinToString(" ")
        return label.ifBlank { "USB-принтер" }
    }

    private fun usbDetails(device: UsbDevice): String {
        return "USB OTG · VID ${device.vendorId.toString(16).uppercase().padStart(4, '0')} · PID ${device.productId.toString(16).uppercase().padStart(4, '0')}"
    }

    private fun queryDisplayName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) return cursor.getString(index).orEmpty()
            }
        }
        return uri.lastPathSegment ?: "Выбранный файл"
    }

    private fun startPrint() {
        val device = currentDevice
        val uri = selectedUri
        if (device == null || uri == null) {
            statusText.value = "Сначала подключите принтер и выберите файл."
            return
        }
        if (!usbManager.hasPermission(device)) {
            requestUsbPermission(device)
            statusText.value = "Подтвердите разрешение на подключение USB-принтера."
            return
        }

        printing.value = true
        statusText.value = "Подготовка документа…"
        val selectedCopies = copies.intValue
        lifecycleScope.launch {
            try {
                val count = withContext(Dispatchers.IO) {
                    val session = PrinterSession.open(usbManager, device)
                    try {
                        PrintEngine.print(this@MainActivity, uri, session, selectedCopies) { printed, message ->
                            runOnUiThread {
                                statusText.value = "Отправлено страниц: $printed · $message"
                            }
                        }
                    } finally {
                        session.close()
                    }
                }
                statusText.value = "Готово. Отправлено страниц: $count."
            } catch (error: Exception) {
                statusText.value = "Ошибка печати: ${error.localizedMessage ?: error.javaClass.simpleName}"
            } finally {
                printing.value = false
            }
        }
    }
}

@Composable
private fun PrintHomeScreen(
    printerName: String,
    printerDetail: String,
    printerReady: Boolean,
    fileName: String,
    fileDetail: String,
    status: String,
    printing: Boolean,
    copies: Int,
    canPrint: Boolean,
    onScan: () -> Unit,
    onChooseFile: () -> Unit,
    onPrint: () -> Unit,
    onCopiesChange: (Int) -> Unit
) {
    val accent = Color(0xFF9A7BFF)
    val panel = Color(0xFF211F2D)
    val secondary = Color(0xFFAAA4BC)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(accent, RoundedCornerShape(15.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text("P", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Black)
            }
            Column(modifier = Modifier.padding(start = 12.dp)) {
                Text("PIR PRINT", fontSize = 22.sp, fontWeight = FontWeight.Black, color = Color.White)
                Text("USB OTG · ДОКУМЕНТЫ · ФОТО", fontSize = 10.sp, color = secondary, letterSpacing = 1.sp)
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = panel),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("ПРИНТЕР", fontSize = 11.sp, color = secondary, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                    Spacer(Modifier.weight(1f))
                    Surface(
                        color = if (printerReady) Color(0xFF1D4B39) else Color(0xFF443A2B),
                        shape = RoundedCornerShape(30.dp)
                    ) {
                        Text(
                            if (printerReady) "ГОТОВ" else "ОЖИДАНИЕ",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (printerReady) Color(0xFF9CF0C5) else Color(0xFFFFD18B)
                        )
                    }
                }
                Text(printerName, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(printerDetail, fontSize = 12.sp, color = secondary)
                Button(
                    onClick = onScan,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF39334C), contentColor = Color.White),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Найти USB-принтер")
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = panel),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                Text("ФАЙЛ ДЛЯ ПЕЧАТИ", fontSize = 11.sp, color = secondary, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                Text(fileName, fontSize = 17.sp, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(fileDetail, fontSize = 12.sp, color = secondary)
                OutlinedButton(
                    onClick = onChooseFile,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Выбрать документ или фото")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Копии", color = Color.White, fontSize = 14.sp)
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(
                        onClick = { onCopiesChange(copies - 1) },
                        enabled = copies > 1,
                        modifier = Modifier.size(width = 48.dp, height = 38.dp),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                    ) { Text("−", fontSize = 20.sp) }
                    Text(copies.toString(), modifier = Modifier.padding(horizontal = 16.dp), color = Color.White, fontWeight = FontWeight.Bold)
                    OutlinedButton(
                        onClick = { onCopiesChange(copies + 1) },
                        enabled = copies < 10,
                        modifier = Modifier.size(width = 48.dp, height = 38.dp),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                    ) { Text("+", fontSize = 20.sp) }
                }
            }
        }

        Button(
            onClick = onPrint,
            enabled = canPrint,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = accent,
                contentColor = Color.White,
                disabledContainerColor = Color(0xFF393544),
                disabledContentColor = Color(0xFF928BA2)
            ),
            shape = RoundedCornerShape(17.dp)
        ) {
            Text(if (printing) "ПЕЧАТЬ…" else "ПЕЧАТАТЬ", fontSize = 15.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF191823)),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ВСТРОЕННЫЕ МОДУЛИ", fontSize = 11.sp, color = secondary, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                DriverRow("HP PCL 5e", "LaserJet 1320 и PCL5-совместимые")
                DriverRow("PDF Renderer", "Постраничная растеризация")
                DriverRow("Word Reader", "DOC и DOCX → печатная страница")
                DriverRow("USB Host / OTG", "Поиск устройства и системное разрешение")
                Text(
                    "Драйверы находятся внутри приложения — отдельно устанавливать их в Android не нужно.",
                    fontSize = 11.sp,
                    color = secondary
                )
            }
        }

        Text(
            status,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            fontSize = 12.sp,
            color = if (status.startsWith("Ошибка")) Color(0xFFFF9C9C) else secondary
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun DriverRow(title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(Color(0xFF9A7BFF), CircleShape)
        )
        Column(modifier = Modifier.padding(start = 10.dp)) {
            Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Color(0xFFAAA4BC), fontSize = 11.sp)
        }
    }
}
