package com.pirtech.kojimaoffline

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

/**
 * Yeelight-compatible LAN discovery. This probe discovers compatible bulbs;
 * it does not assume every KOJIMA bulb implements the Yeelight control API.
 */
class YeelightDiscovery {
    suspend fun discover(): List<FoundDevice> = withContext(Dispatchers.IO) {
        val request = (
            "M-SEARCH * HTTP/1.1\r\n" +
            "HOST: 239.255.255.250:1982\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "ST: wifi_bulb\r\n\r\n"
        ).toByteArray(Charsets.US_ASCII)
        val results = linkedMapOf<String, FoundDevice>()
        try {
            DatagramSocket().use { socket ->
                socket.soTimeout = 400
                socket.send(DatagramPacket(request, request.size, InetAddress.getByName("239.255.255.250"), 1982))
                val deadline = System.currentTimeMillis() + 2200
                val buffer = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        socket.receive(packet)
                        val response = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                        val ip = packet.address.hostAddress ?: continue
                        val model = response.lineSequence().firstOrNull { it.startsWith("model:", true) }?.substringAfter(":")?.trim()
                        val id = response.lineSequence().firstOrNull { it.startsWith("id:", true) }?.substringAfter(":")?.trim()
                        val name = model?.takeIf { it.isNotBlank() } ?: "Wi-Fi лампа (Yeelight-совместимая)"
                        results[ip] = FoundDevice(ip, name, "Лампа / освещение", listOf(1982, 55443),
                            "Обнаружено через Yeelight LAN · " + (id ?: "идентификатор не передан"))
                    } catch (_: SocketTimeoutException) { }
                }
            }
        } catch (_: Exception) { }
        results.values.toList()
    }
}
