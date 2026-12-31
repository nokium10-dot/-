package com.pirtech.kojimaoffline

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

/**
 * ONVIF WS-Discovery probe. Sends a standards-based Probe to the local
 * WS-Discovery multicast group and records responding devices.
 */
class OnvifDiscovery {
    suspend fun discover(): List<FoundDevice> = withContext(Dispatchers.IO) {
        val probe = """<?xml version="1.0" encoding="UTF-8"?>
<e:Envelope xmlns:e="http://www.w3.org/2003/05/soap-envelope"
 xmlns:w="http://schemas.xmlsoap.org/ws/2004/08/addressing"
 xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery"
 xmlns:dn="http://www.onvif.org/ver10/network/wsdl">
 <e:Header>
  <w:MessageID>urn:uuid:kojima-home-offline-probe</w:MessageID>
  <w:To>urn:schemas-xmlsoap-org:ws:2005:04:discovery</w:To>
  <w:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action>
 </e:Header>
 <e:Body><d:Probe><d:Types>dn:NetworkVideoTransmitter</d:Types></d:Probe></e:Body>
</e:Envelope>""".trimIndent().toByteArray(Charsets.UTF_8)
        val results = linkedMapOf<String, FoundDevice>()
        try {
            DatagramSocket().use { socket ->
                socket.soTimeout = 350
                socket.send(DatagramPacket(probe, probe.size, InetAddress.getByName("239.255.255.250"), 3702))
                val deadline = System.currentTimeMillis() + 2300
                val buffer = ByteArray(16384)
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        socket.receive(packet)
                        val xml = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                        val ip = packet.address.hostAddress ?: continue
                        val xaddr = Regex("<(?:\\w+:)?XAddrs[^>]*>(.*?)</(?:\\w+:)?XAddrs>", RegexOption.IGNORE_CASE)
                            .find(xml)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                        val name = Regex("<(?:\\w+:)?Scopes[^>]*>(.*?)</(?:\\w+:)?Scopes>", RegexOption.IGNORE_CASE)
                            .find(xml)?.groupValues?.getOrNull(1)?.substringAfter("name/").orEmpty()
                            .substringBefore(" ").take(48).ifBlank { "ONVIF-камера $ip" }
                        results[ip] = FoundDevice(ip, name, "Камера / ONVIF", listOf(3702), if (xaddr.isBlank()) "Обнаружено через ONVIF WS-Discovery" else "ONVIF · $xaddr")
                    } catch (_: SocketTimeoutException) {
                        // Continue listening until the discovery window ends.
                    }
                }
            }
        } catch (_: Exception) {
            // Unsupported or blocked multicast is non-fatal.
        }
        results.values.toList()
    }
}
