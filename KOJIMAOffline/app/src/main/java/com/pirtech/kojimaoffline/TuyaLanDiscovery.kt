package com.pirtech.kojimaoffline

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Tuya LAN discovery for UDP announcements. Supports readable v3.1 payloads
 * and the common AES-ECB encrypted discovery envelope used by later broadcasts.
 * It never guesses a per-device localKey and never sends control commands.
 */
class TuyaLanDiscovery {
    suspend fun discover(): List<FoundDevice> = withContext(Dispatchers.IO) {
        coroutineScope {
            listOf(6666, 6667).map { port -> async { listen(port) } }
                .awaitAll().flatten().distinctBy { it.ip }
        }
    }

    private suspend fun listen(port: Int): List<FoundDevice> = withContext(Dispatchers.IO) {
        val found = linkedMapOf<String, FoundDevice>()
        try {
            DatagramSocket(null).use { socket ->
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(port))
                socket.soTimeout = 400
                val deadline = System.currentTimeMillis() + 4200
                val buffer = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        socket.receive(packet)
                        val bytes = packet.data.copyOfRange(packet.offset, packet.offset + packet.length)
                        if (!hasTuyaFrame(bytes)) continue
                        val ip = packet.address.hostAddress ?: continue
                        val json = decodeAnnouncement(bytes, port)
                        val id = json?.optString("gwId").orEmpty().ifBlank { json?.optString("devId").orEmpty() }
                        val version = json?.optString("version").orEmpty()
                        val product = json?.optString("productKey").orEmpty()
                        val profile = KojimaProfiles.find("$id $product")
                        val name = profile?.model ?: if (product.isNotBlank()) "Tuya-устройство · $product" else "Tuya LAN-устройство"
                        val kind = profile?.category ?: "Умное IoT-устройство"
                        val detail = buildString {
                            append("Tuya LAN UDP $port")
                            if (version.isNotBlank()) append(" · протокол $version")
                            if (id.isNotBlank()) append(" · ID $id")
                            if (product.isNotBlank()) append(" · Product $product")
                            if (json == null) append(" · пакет получен, данные не удалось разобрать")
                            append(" · локальное управление требует индивидуальный localKey")
                        }
                        found[ip] = FoundDevice(ip, name, kind, listOf(port, 6668), detail)
                    } catch (_: SocketTimeoutException) {
                        // Continue listening during the scan window.
                    }
                }
            }
        } catch (_: Exception) {
            // Some Android builds or network policies may reserve these UDP ports.
        }
        found.values.toList()
    }

    private fun hasTuyaFrame(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        return bytes[0] == 0x00.toByte() && bytes[1] == 0x00.toByte() &&
            ((bytes[2] == 0x55.toByte() && bytes[3] == 0xAA.toByte()) ||
             (bytes[2] == 0x66.toByte() && bytes[3] == 0x99.toByte()))
    }

    private fun decodeAnnouncement(bytes: ByteArray, port: Int): JSONObject? {
        val candidates = mutableListOf<ByteArray>()
        if (port == 6666) candidates += bytes
        if (bytes.size > 28 && bytes[2] == 0x55.toByte() && bytes[3] == 0xAA.toByte()) {
            val encrypted = bytes.copyOfRange(20, bytes.size - 8)
            runCatching {
                val key = MessageDigest.getInstance("MD5").digest("yGAdlopoPVldABfn".toByteArray(Charsets.US_ASCII))
                val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
                candidates += cipher.doFinal(encrypted)
            }
        }
        for (candidate in candidates) {
            val text = String(candidate, Charsets.UTF_8).trim('\u0000', ' ', '\n', '\r')
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            if (start >= 0 && end > start) {
                val parsed = runCatching { JSONObject(text.substring(start, end + 1)) }.getOrNull()
                if (parsed != null) return parsed
            }
        }
        return null
    }
}
