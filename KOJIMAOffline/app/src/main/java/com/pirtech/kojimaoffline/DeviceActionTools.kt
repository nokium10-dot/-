package com.pirtech.kojimaoffline

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.ConnectException
import java.net.InetSocketAddress

object DeviceActionTools {
    private val webPorts = listOf(80, 443, 81, 8080, 8081, 8082, 8443, 8888, 8003, 8000, 8001)

    fun isCamera(device: FoundDevice): Boolean {
        val text = "${device.name} ${device.kind} ${device.detail}".lowercase()
        return listOf("camera", "hikvision", "dahua", "reolink", "axis", "onvif", "камера", "видеоустройство")
            .any { it in text } || device.ports.any { it in listOf(554, 8554, 37777, 34567) }
    }

    fun webUrl(device: FoundDevice): String {
        val port = webPorts.firstOrNull { it in device.ports }
        val https = port == 443 || port == 8443
        val scheme = if (https) "https" else "http"
        return if (port == null || port == 80 || port == 443) {
            "$scheme://${device.ip}"
        } else {
            "$scheme://${device.ip}:$port"
        }
    }

    suspend fun testConnection(context: Context, device: FoundDevice): String = withContext(Dispatchers.IO) {
        val route = WifiRouteFinder.find(context)
            ?: return@withContext "Wi-Fi-сеть не найдена. Подключитесь к локальному Wi-Fi."
        if (!route.contains(device.ip)) {
            return@withContext "Устройство сейчас не относится к выбранной Wi-Fi-подсети."
        }

        val tcpPorts = (device.ports + listOf(
            80, 443, 554, 8000, 8003, 8080, 8443, 8554,
            1883, 5683, 6668, 7000, 8883, 9000
        )).distinct().filterNot { it in setOf(1900, 1982, 3702, 5353, 5683, 3671, 3610, 47808) }
            .take(18)

        val open = mutableListOf<Int>()
        var refused = 0
        for (port in tcpPorts) {
            try {
                route.newTcpSocket().use { socket ->
                    socket.connect(InetSocketAddress(device.ip, port), 350)
                    open += port
                }
            } catch (_: ConnectException) {
                refused++
            } catch (_: Exception) {
                // A filtered/UDP-only port is not counted as a TCP service.
            }
        }

        when {
            open.isNotEmpty() -> "Устройство отвечает. Доступные TCP-сервисы: ${open.joinToString()}"
            refused > 0 -> "Устройство отвечает на часть проверок, но доступные TCP-порты не подтвердились."
            else -> "Ответа по TCP нет. Возможно, устройство спит, использует UDP или изолировано роутером."
        }
    }
}
