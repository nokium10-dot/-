package com.pirtech.kojimaoffline

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.UUID

/**
 * ONVIF WS-Discovery probe pinned to the physical home Wi-Fi interface.
 */
class OnvifDiscovery(private val route: WifiRoute) {
    suspend fun discover(): List<FoundDevice> = withContext(Dispatchers.IO) {
        val probe = """<?xml version="1.0" encoding="UTF-8"?>
<e:Envelope xmlns:e="http://www.w3.org/2003/05/soap-envelope"
 xmlns:w="http://schemas.xmlsoap.org/ws/2004/08/addressing"
 xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery"
 xmlns:dn="http://www.onvif.org/ver10/network/wsdl">
 <e:Header>
  <w:MessageID>urn:uuid:${UUID.randomUUID()}</w:MessageID>
  <w:To>urn:schemas-xmlsoap-org:ws:2005:04:discovery</w:To>
  <w:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action>
 </e:Header>
 <e:Body><d:Probe><d:Types>dn:NetworkVideoTransmitter</d:Types></d:Probe></e:Body>
</e:Envelope>""".trimIndent().toByteArray(Charsets.UTF_8)
        val results = linkedMapOf<String, FoundDevice>()
        try {
            route.newUdpSocket().use { socket ->
                socket.soTimeout = 350
                val multicast = InetAddress.getByName("239.255.255.250")
                val packet = DatagramPacket(probe, probe.size, multicast, 3702)
                repeat(3) { socket.send(packet) }
                val deadline = System.currentTimeMillis() + 4300
                val buffer = ByteArray(16384)
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val response = DatagramPacket(buffer, buffer.size)
                        socket.receive(response)
                        val ip = response.address.hostAddress ?: continue
                        if (!route.contains(ip) || route.isOwnAddress(ip)) continue
                        val xml = String(response.data, response.offset, response.length, Charsets.UTF_8)
                        val xaddr = Regex("<(?:\\w+:)?XAddrs[^>]*>(.*?)</(?:\\w+:)?XAddrs>", RegexOption.IGNORE_CASE)
                            .find(xml)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                        val name = Regex("<(?:\\w+:)?Scopes[^>]*>(.*?)</(?:\\w+:)?Scopes>", RegexOption.IGNORE_CASE)
                            .find(xml)?.groupValues?.getOrNull(1)?.substringAfter("name/").orEmpty()
                            .substringBefore(" ").take(48).ifBlank { "ONVIF-камера $ip" }
                        val candidate = FoundDevice(
                            ip, name, "Камера / ONVIF",
                            listOf(3702) + runCatching { java.net.URI(xaddr.substringBefore(" ")).port }.getOrNull().let { if (it != null && it > 0) listOf(it) else emptyList() },
                            if (xaddr.isBlank()) "Обнаружено через ONVIF WS-Discovery" else "ONVIF · $xaddr"
                        )
                        results[ip] = candidate
                    } catch (_: SocketTimeoutException) {
                        // Continue receiving camera responses.
                    }
                }
            }
        } catch (_: Exception) { }
        results.values.toList()
    }
}
