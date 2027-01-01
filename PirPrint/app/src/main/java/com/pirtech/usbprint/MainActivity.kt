package com.pirtech.usbprint

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
    private val settings = mutableStateOf(PrintSettings())
    private val pageCount = mutableIntStateOf(0)
    private val previewPage = mutableIntStateOf(0)
    private val previewBitmap = mutableStateOf<Bitmap?>(null)
    private val showSettings = mutableStateOf(false)

    private var selectedUri: Uri? = null
    private var selectedUris: List<Uri> = emptyList()
    private var currentDevice: UsbDevice? = null
    private var receiverRegistered = false
    private var pendingPermissionDeviceId: Int? = null
    private var deniedPermissionDeviceId: Int? = null

    private val permissionAction: String
        get() = packageName + ".PIRPRINT_USB_PERMISSION"

    private val openDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectDocument(uri)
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
                            statusText.value = "Разрешение получено. USB-принтер готов."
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
                        settings = settings.value,
                        pageCount = pageCount.intValue,
                        previewPage = previewPage.intValue,
                        previewBitmap = previewBitmap.value,
                        canPrint = printerReady.value && selectedUri != null && !printing.value && pageCount.intValue > 0,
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
                                    "application/vnd.ms-excel",
                                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                    "application/vnd.ms-powerpoint",
                                    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                                    "application/rtf",
                                    "text/rtf",
                                    "text/csv",
                                    "text/html",
                                    "text/plain",
                                    "image/jpeg",
                                    "image/png",
                                    "image/webp",
                                    "image/gif"
                                )
                            )
                        },
                        onSettings = { showSettings.value = true },
                        onPrint = { startPrint() },
                        onTestPage = { printTestPage() },
                        onPageChange = { index -> loadPreview(index) },
                        onSettingsChange = { updated -> settings.value = updated }
                    )

                    if (showSettings.value) {
                        PrintSettingsDialog(
                            settings = settings.value,
                            pageCount = pageCount.intValue,
                            onSettingsChange = { settings.value = it },
                            onDismiss = { showSettings.value = false },
                            onApply = {
                                showSettings.value = false
                                val uri = selectedUri
                                if (uri != null) loadPreview(previewPage.intValue)
                            }
                        )
                    }
                }
            }
        }

        receiveSharedDocument(intent)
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
        previewBitmap.value?.let {
            if (!it.isRecycled) it.recycle()
        }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receiveSharedDocument(intent)
        scanUsb(requestPermission = true)
    }

    @Suppress("DEPRECATION")
    private fun receiveSharedDocument(intent: Intent?) {
        if (intent == null) return

        val clipUris = intent.clipData?.let { clip ->
            (0 until clip.itemCount).mapNotNull { index -> clip.getItemAt(index).uri }
        }.orEmpty()

        val sharedUris = when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data) + clipUris
            Intent.ACTION_SEND -> {
                val stream = intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
                listOfNotNull(stream, intent.data) + clipUris
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val streams = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
                streams + clipUris
            }
            else -> emptyList()
        }.distinct()

        if (sharedUris.isNotEmpty()) selectDocuments(sharedUris)
    }

    private fun selectDocument(uri: Uri) = selectDocuments(listOf(uri))

    private fun selectDocuments(uris: List<Uri>) {
        val safeUris = uris.distinct()
        if (safeUris.isEmpty()) return
        selectedUris = safeUris
        val first = safeUris.first()
        selectedUri = first

        safeUris.forEach { uri ->
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
                // Shares from third-party apps often grant temporary, non-persistable access.
            }
        }

        val firstName = queryDisplayName(first)
        fileName.value = if (safeUris.size == 1) {
            firstName
        } else {
            safeUris.size.toString() + " файла · " + firstName
        }
        fileDetail.value = if (safeUris.size == 1) {
            "Проверка документа и подсчёт страниц…"
        } else {
            "Получено " + safeUris.size + " файлов. Предпросмотр первого; печать — по очереди."
        }
        pageCount.intValue = 0
        previewPage.intValue = 0
        settings.value = settings.value.copy(pageRange = "all")
        loadPreview(0)
    }

    private fun loadPreview(index: Int) {
        val uri = selectedUri ?: return
        statusText.value = "Подготовка предпросмотра…"
        lifecycleScope.launch {
            try {
                val pair = withContext(Dispatchers.IO) {
                    val count = PrintEngine.getPageCount(this@MainActivity, uri, settings.value)
                    val safeIndex = index.coerceIn(0, count - 1)
                    val preview = PrintEngine.createPreview(
                        this@MainActivity,
                        uri,
                        settings.value,
                        safeIndex
                    )
                    count to preview
                }
                val old = previewBitmap.value
                pageCount.intValue = pair.first
                previewPage.intValue = pair.second.pageIndex
                previewBitmap.value = pair.second.bitmap
                if (old != null && old !== pair.second.bitmap && !old.isRecycled) old.recycle()
                fileDetail.value = pair.first.toString() + " стр. · готово к предпросмотру" +
                    if (selectedUris.size > 1) " · ещё файлов: " + (selectedUris.size - 1) else ""
                statusText.value = "Предпросмотр обновлён."
            } catch (error: Exception) {
                fileDetail.value = "Не удалось подготовить документ"
                statusText.value = "Ошибка документа: " + (error.localizedMessage ?: error.javaClass.simpleName)
            }
        }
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
            statusText.value = "Принтер обнаружен. USB-разрешение есть."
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
            statusText.value = "Не удалось запросить USB-разрешение: " +
                (error.localizedMessage ?: "ошибка")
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
                    endpoint.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                    endpoint.direction == UsbConstants.USB_DIR_OUT
                ) {
                    bulkOut = true
                }
            }
        }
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
        val interfaces = (0 until device.interfaceCount).joinToString("/") {
            device.getInterface(it).interfaceClass.toString()
        }
        return "USB OTG · VID " + device.vendorId.toString(16).uppercase().padStart(4, '0') +
            " · PID " + device.productId.toString(16).uppercase().padStart(4, '0') +
            " · IF " + interfaces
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
        val uris = selectedUris.ifEmpty { listOfNotNull(selectedUri) }
        if (device == null || uris.isEmpty()) {
            statusText.value = "Сначала подключите принтер и выберите файл."
            return
        }
        if (!usbManager.hasPermission(device)) {
            requestUsbPermission(device)
            statusText.value = "Подтвердите разрешение на подключение USB-принтера."
            return
        }

        val snapshot = settings.value.safe()
        printing.value = true
        statusText.value = "Проверка документов и диапазонов страниц…"

        lifecycleScope.launch {
            try {
                val totalSheets = withContext(Dispatchers.IO) {
                    // Validate the same page-range expression against every file before
                    // sending the first byte to the printer.
                    val pageCounts = uris.map { uri ->
                        PrintEngine.getPageCount(this@MainActivity, uri, snapshot)
                    }
                    pageCounts.forEachIndexed { index, count ->
                        try {
                            PageRangeParser.parse(snapshot.pageRange, count)
                        } catch (error: Exception) {
                            throw IllegalArgumentException(
                                "Файл ${index + 1} из ${uris.size}: " +
                                    (error.localizedMessage ?: "неверный диапазон страниц")
                            )
                        }
                    }

                    val session = PrinterSession.open(usbManager, device)
                    try {
                        val id = session.deviceId
                        runOnUiThread {
                            if (id.isNotBlank()) printerDetail.value = id.take(220)
                        }
                        if (id.contains("CMD:", ignoreCase = true) &&
                            !id.contains("PCL", ignoreCase = true)
                        ) {
                            throw IllegalStateException(
                                "Принтер не сообщил поддержку PCL. Встроенный USB-драйвер рассчитан на PCL 5e."
                            )
                        }

                        var sentSheets = 0
                        uris.forEachIndexed { index, uri ->
                            val count = PrintEngine.print(
                                this@MainActivity,
                                uri,
                                session,
                                snapshot
                            ) { printed, message ->
                                runOnUiThread {
                                    statusText.value =
                                        "Файл ${index + 1}/${uris.size} · листов: ${sentSheets + printed} · $message"
                                }
                            }
                            sentSheets += count
                        }
                        sentSheets
                    } finally {
                        session.close()
                    }
                }
                statusText.value = "Задание передано принтеру. Файлов: " +
                    uris.size + " · листов: " + totalSheets + "."
            } catch (error: Exception) {
                statusText.value = "Ошибка печати: " +
                    (error.localizedMessage ?: error.javaClass.simpleName)
            } finally {
                printing.value = false
            }
        }
    }

    private fun printTestPage() {
        val device = currentDevice
        if (device == null) {
            statusText.value = "Сначала подключите USB-принтер."
            return
        }
        if (!usbManager.hasPermission(device)) {
            requestUsbPermission(device)
            return
        }
        printing.value = true
        statusText.value = "Печать тестовой страницы…"
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val session = PrinterSession.open(usbManager, device)
                    try {
                        session.printTestPage(settings.value)
                    } finally {
                        session.close()
                    }
                }
                statusText.value = "Тестовая страница отправлена."
            } catch (error: Exception) {
                statusText.value = "Тест печати: " +
                    (error.localizedMessage ?: error.javaClass.simpleName)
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
    settings: PrintSettings,
    pageCount: Int,
    previewPage: Int,
    previewBitmap: Bitmap?,
    canPrint: Boolean,
    onScan: () -> Unit,
    onChooseFile: () -> Unit,
    onSettings: () -> Unit,
    onPrint: () -> Unit,
    onTestPage: () -> Unit,
    onPageChange: (Int) -> Unit,
    onSettingsChange: (PrintSettings) -> Unit
) {
    val accent = Color(0xFF9A7BFF)
    val panel = Color(0xFF211F2D)
    val secondary = Color(0xFFAAA4BC)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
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
                Text("PIR PRINT PRO", fontSize = 21.sp, fontWeight = FontWeight.Black, color = Color.White)
                Text("USB OTG · PDF · OFFICE · PHOTO", fontSize = 10.sp, color = secondary, letterSpacing = 1.sp)
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = panel),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("ПРИНТЕР", fontSize = 11.sp, color = secondary, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                    Spacer(Modifier.weight(1f))
                    Surface(
                        color = if (printerReady) Color(0xFF1D4B39) else Color(0xFF443A2B),
                        shape = RoundedCornerShape(30.dp)
                    ) {
                        Text(
                            if (printerReady) "USB ГОТОВ" else "ОЖИДАНИЕ",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (printerReady) Color(0xFF9CF0C5) else Color(0xFFFFD18B)
                        )
                    }
                }
                Text(printerName, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(printerDetail, fontSize = 11.sp, color = secondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onScan,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF39334C), contentColor = Color.White),
                        shape = RoundedCornerShape(13.dp)
                    ) { Text("Найти USB") }
                    OutlinedButton(
                        onClick = onTestPage,
                        enabled = printerReady && !printing,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(13.dp)
                    ) { Text("Тестовая печать") }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = panel),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("ДОКУМЕНТ", fontSize = 11.sp, color = secondary, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                Text(fileName, fontSize = 16.sp, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(fileDetail, fontSize = 12.sp, color = secondary)
                Button(
                    onClick = onChooseFile,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF39334C), contentColor = Color.White),
                    shape = RoundedCornerShape(13.dp)
                ) { Text("Выбрать документ или фото") }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = panel),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("ПРЕДПРОСМОТР", fontSize = 11.sp, color = secondary, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (pageCount > 0) (previewPage + 1).toString() + " / " + pageCount else "—",
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (previewBitmap != null) {
                    Image(
                        bitmap = previewBitmap.asImageBitmap(),
                        contentDescription = "Предпросмотр страницы",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(380.dp)
                            .background(Color(0xFF34313F), RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Fit
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .background(Color(0xFF191823), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Выбери документ, чтобы увидеть страницы", color = secondary, fontSize = 12.sp)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onPageChange(previewPage - 1) },
                        enabled = pageCount > 0 && previewPage > 0,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(4.dp),
                        shape = RoundedCornerShape(11.dp)
                    ) { Text("← Назад") }
                    OutlinedButton(
                        onClick = { onPageChange(previewPage + 1) },
                        enabled = pageCount > 0 && previewPage < pageCount - 1,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(4.dp),
                        shape = RoundedCornerShape(11.dp)
                    ) { Text("Вперёд →") }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = panel),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ПАРАМЕТРЫ ПЕЧАТИ", fontSize = 11.sp, color = secondary, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                Text(
                    settings.paper.title + " · " + settings.quality.title + " · " + settings.dpi + " DPI",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
                Text(
                    settings.duplex.title + " · " + settings.pagesPerSheet + " на листе · " +
                        settings.copies + " коп.",
                    color = secondary,
                    fontSize = 12.sp
                )
                Text(
                    "Страницы: " + settings.pageRange.let { if (it == "all") "Все" else it },
                    color = secondary,
                    fontSize = 12.sp
                )
                OutlinedButton(
                    onClick = onSettings,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(13.dp)
                ) { Text("Все настройки печати") }
            }
        }

        Button(
            onClick = onPrint,
            enabled = canPrint,
            modifier = Modifier.fillMaxWidth().height(57.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = accent,
                contentColor = Color.White,
                disabledContainerColor = Color(0xFF393544),
                disabledContentColor = Color(0xFF928BA2)
            ),
            shape = RoundedCornerShape(17.dp)
        ) {
            Text(if (printing) "ОТПРАВКА…" else "ПЕЧАТАТЬ", fontSize = 15.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
        }

        Text(
            status,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            fontSize = 12.sp,
            color = if (status.startsWith("Ошибка")) Color(0xFFFF9C9C) else secondary
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF191823)),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("ДВИЖОК ПЕЧАТИ", fontSize = 10.sp, color = secondary, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                Text("PCL 5e · PDF Renderer · Word Reader · USB Printer Class", color = Color.White, fontSize = 12.sp)
                Text("Пакет рассчитан на HP LaserJet 1320 и PCL 5e-совместимые принтеры.", color = secondary, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(5.dp))
    }
}

@Composable
private fun PrintSettingsDialog(
    settings: PrintSettings,
    pageCount: Int,
    onSettingsChange: (PrintSettings) -> Unit,
    onDismiss: () -> Unit,
    onApply: () -> Unit
) {
    val secondary = Color(0xFFAAA4BC)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Расширенные настройки") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 610.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text("СТРАНИЦЫ", color = secondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = settings.pageRange,
                    onValueChange = { onSettingsChange(settings.copy(pageRange = it)) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Диапазон страниц") },
                    supportingText = {
                        Text("all · 1-5 · 1,3,7 · 2-4,8- · всего " + pageCount + " стр.")
                    },
                    singleLine = true
                )
                Text("Несколько диапазонов разделяй запятыми. Например: 1-3, 6, 9-12.", color = secondary, fontSize = 11.sp)

                Text("БУМАГА И РАСКЛАДКА", color = secondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                OptionLine("Формат", settings.paper.title) {
                    onSettingsChange(settings.copy(paper = nextEnum(settings.paper)))
                }
                OptionLine("Ориентация", settings.orientation.title) {
                    onSettingsChange(settings.copy(orientation = nextEnum(settings.orientation)))
                }
                OptionLine("Масштаб", settings.scaling.title) {
                    onSettingsChange(settings.copy(scaling = nextEnum(settings.scaling)))
                }
                OptionLine("Полей", settings.marginMm.toString() + " мм") {
                    onSettingsChange(settings.copy(marginMm = if (settings.marginMm >= 20) 2 else settings.marginMm + 2))
                }
                OptionLine("Страниц на листе", settings.pagesPerSheet.toString()) {
                    val options = listOf(1, 2, 4, 9, 16)
                    val next = options[(options.indexOf(settings.pagesPerSheet) + 1) % options.size]
                    onSettingsChange(settings.copy(pagesPerSheet = next))
                }

                Text("КАЧЕСТВО", color = secondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                OptionLine("Режим", settings.quality.title + " · " + settings.dpi + " DPI") {
                    onSettingsChange(settings.copy(quality = nextEnum(settings.quality)))
                }
                OptionLine("Обработка полутонов", settings.dither.title) {
                    onSettingsChange(settings.copy(dither = nextEnum(settings.dither)))
                }
                OptionSlider(
                    "Яркость",
                    settings.brightness.toFloat(),
                    -50f..50f
                ) { onSettingsChange(settings.copy(brightness = it.toInt())) }
                OptionSlider(
                    "Контраст",
                    settings.contrast.toFloat(),
                    50f..160f
                ) { onSettingsChange(settings.copy(contrast = it.toInt())) }
                SwitchLine("Экономия тонера", settings.tonerSave) {
                    onSettingsChange(settings.copy(tonerSave = it))
                }

                Text("ЗАДАНИЕ", color = secondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Количество копий", modifier = Modifier.weight(1f), fontSize = 13.sp)
                    OutlinedButton(
                        onClick = { onSettingsChange(settings.copy(copies = (settings.copies - 1).coerceAtLeast(1))) },
                        enabled = settings.copies > 1,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) { Text("−") }
                    Text(settings.copies.toString(), modifier = Modifier.padding(horizontal = 12.dp), fontWeight = FontWeight.Bold)
                    OutlinedButton(
                        onClick = { onSettingsChange(settings.copy(copies = (settings.copies + 1).coerceAtMost(50))) },
                        enabled = settings.copies < 50,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) { Text("+") }
                }
                SwitchLine("Сортировать копии", settings.collate) {
                    onSettingsChange(settings.copy(collate = it))
                }
                SwitchLine("В обратном порядке", settings.reverseOrder) {
                    onSettingsChange(settings.copy(reverseOrder = it))
                }
                OptionLine("Двусторонняя печать", settings.duplex.title) {
                    onSettingsChange(settings.copy(duplex = nextEnum(settings.duplex)))
                }
                OptionLine("Источник бумаги", settings.source.title) {
                    onSettingsChange(settings.copy(source = nextEnum(settings.source)))
                }
                OptionLine("Тип бумаги", settings.mediaType.title) {
                    onSettingsChange(settings.copy(mediaType = nextEnum(settings.mediaType)))
                }
                SwitchLine("Центрировать на листе", settings.centerOnPage) {
                    onSettingsChange(settings.copy(centerOnPage = it))
                }
                val rangeError = runCatching {
                    if (pageCount > 0) PageRangeParser.parse(settings.pageRange, pageCount)
                }.exceptionOrNull()
                if (rangeError != null) {
                    Text(
                        rangeError.localizedMessage ?: "Неверный диапазон страниц",
                        color = Color(0xFFFF9C9C),
                        fontSize = 11.sp
                    )
                } else if (pageCount > 0) {
                    Text("Выбрано страниц: " + PageRangeParser.parse(settings.pageRange, pageCount).size, color = Color(0xFF9CF0C5), fontSize = 11.sp)
                }
                Text("Двусторонняя печать, лотки и тип бумаги зависят от возможностей конкретной модели.", color = secondary, fontSize = 10.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = onApply) { Text("Применить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        }
    )
}

@Composable
private fun OptionLine(
    label: String,
    value: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 12.sp)
        OutlinedButton(
            onClick = onClick,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            shape = RoundedCornerShape(10.dp)
        ) {
            Text(value, fontSize = 11.sp)
        }
    }
}

@Composable
private fun OptionSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), fontSize = 12.sp)
            Text(value.toInt().toString(), fontSize = 11.sp, color = Color(0xFFAAA4BC))
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range
        )
    }
}

@Composable
private fun SwitchLine(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 12.sp)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private inline fun <reified T : Enum<T>> nextEnum(value: T): T {
    val all = enumValues<T>()
    return all[(all.indexOf(value) + 1) % all.size]
}
