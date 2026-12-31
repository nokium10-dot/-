package com.pirtech.kojimaoffline

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.SocketTimeoutException

/**
 * Yeelight-compatible local discovery, restricted to the selected Wi-Fi subnet.
 */
class YeelightDiscovery(private val route: WifiRoute) {
    suspend fun discover(): List<FoundDevice> = withContext(Dispatchers.IO) {
        val request = (
            "M-SEARCH * HTTP/1.1\\r\\n" +
            "HOST: 239.255.255.250:1982\\r\\n" +
            "MAN: \\"ssdp:discover\\"\\r\\n" +
            "ST: wifi_bulb\\r\\n\\r\\n"
        ).toByteArray(Charsets.US_ASCII)
        val results = linkedMapOf<String, FoundDevice>()
        try {
            route.newUdpSocket().use { socket ->
                socket.soTimeout = 350
                val packet = DatagramPacket(request, request.size, InetAddress.getByName("239.255.255.250"), 1982)
                repeat(3) { socket.send(packet) }
                val deadline = System.currentTimeMillis() + 3600
                val buffer = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val response = DatagramPacket(buffer, buffer.size)
                        socket.receive(response)
                        val text = String(response.data, response.offset, response.length, Charsets.UTF_8)
                        val ip = response.address.hostAddress ?: continue
                        if (!route.contains(ip) || route.isOwnAddress(ip)) continue
                        val model = text.lineSequence().firstOrNull { it.startsWith("model:", true) }?.substringAfter(":")?.trim()
                        val id = text.lineSequence().firstOrNull { it.startsWith("id:", true) }?.substringAfter(":")?.trim()
                        val name = model?.takeIf { it.isNotBlank() } ?: "Wi-Fi лампа (Yeelight-совместимая)"
                        results[ip] = FoundDevice(
                            ip, name, "Лампа / освещение", listOf(1982, 55443),
                            "Обнаружено через Yeelight LAN · " + (id ?: "идентификатор не передан")
                        )
                    } catch (_: SocketTimeoutException) { }
                }
            }
        } catch (_: Exception) { }
        results.values.toList()
    }
}
