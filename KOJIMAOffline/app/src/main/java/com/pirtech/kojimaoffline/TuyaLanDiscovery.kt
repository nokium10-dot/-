package com.pirtech.kojimaoffline

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Tuya LAN discovery for KOJIMA Wi-Fi sockets, lamps and switches.
 *
 * Listens on UDP 6666/6667 and actively asks 3.5 devices on UDP 7000.
 * The 7000 request is sent from the same bound socket used to receive replies,
 * as in the reference Tuya LAN discovery flow.
 */
class TuyaLanDiscovery(
    private val context: android.content.Context,
    private val route: WifiRoute
) {
    private val udpKey: ByteArray by lazy {
        MessageDigest.getInstance("MD5")
            .digest("yGAdlopoPVldABfn".toByteArray(Charsets.US_ASCII))
    }

    suspend fun discover(): List<FoundDevice> = withContext(Dispatchers.IO) {
        val found = ConcurrentHashMap<String, FoundDevice>()
        coroutineScope {
            listOf(6666, 6667, 7000).map { port ->
                async { listen(port, found) }
            }.awaitAll()
        }
        found.values.toList()
    }

    private suspend fun listen(port: Int, found: ConcurrentHashMap<String, FoundDevice>) =
        withContext(Dispatchers.IO) {
            try {
                route.newUdpSocket(port).use { socket ->
                    socket.soTimeout = 350
                    val deadline = System.currentTimeMillis() + 13500
                    var nextBroadcast = 0L
                    val buffer = ByteArray(8192)
                    while (System.currentTimeMillis() < deadline) {
                        if (port == 7000 && System.currentTimeMillis() >= nextBroadcast) {
                            sendV35DiscoveryBroadcast(socket)
                            nextBroadcast = System.currentTimeMillis() + 3500
                        }
                        try {
                            val packet = DatagramPacket(buffer, buffer.size)
                            socket.receive(packet)
                            val bytes = packet.data.copyOfRange(packet.offset, packet.offset + packet.length)
                            if (port != 6666 && !hasTuyaFrame(bytes)) continue
                            val ip = packet.address.hostAddress ?: continue
                            // Drop packets that arrived through VPN/other interfaces or from outside the home subnet.
                            if (!route.contains(ip) || route.isOwnAddress(ip)) continue
                            val json = decodeAnnouncement(bytes, port) ?: continue
                            val device = toFoundDevice(ip, port, json)
                            found.merge(ip, device) { old, newer -> mergeDevice(old, newer) }
                        } catch (_: SocketTimeoutException) {
                            // Continue listening and sending active probes until the scan window ends.
                        }
                    }
                }
            } catch (_: Exception) {
                // A UDP port can be reserved by another application or restricted by the router.
            }
        }

    private fun sendV35DiscoveryBroadcast(socket: java.net.DatagramSocket) {
        val request = buildV35DiscoveryPacket(route.localIp)
        runCatching {
            socket.send(DatagramPacket(request, request.size, route.broadcastAddress, 7000))
            // Some APs forward only the limited broadcast.
            if (route.broadcastAddress.hostAddress != "255.255.255.255") {
                socket.send(
                    DatagramPacket(request, request.size, InetAddress.getByName("255.255.255.255"), 7000)
                )
            }
        }
    }

    /**
     * TinyTuya-compatible 6699 REQ_DEVINFO frame:
     * 18-byte header + 12-byte GCM nonce + ciphertext/tag + 4-byte suffix.
     */
    private fun buildV35DiscoveryPacket(localIp: String): ByteArray {
        val payload = JSONObject()
            .put("from", "app")
            .put("ip", localIp)
            .toString()
            .toByteArray(Charsets.UTF_8)

        val header = ByteBuffer.allocate(18).order(ByteOrder.BIG_ENDIAN)
            .putInt(0x00006699)
            .putShort(0)
            .putInt(0)
            .putInt(0x25) // REQ_DEVINFO
            .putInt(payload.size + 28)
            .array()

        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(udpKey, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(header.copyOfRange(4, 18))
        val encryptedAndTag = cipher.doFinal(payload)
        val suffix = byteArrayOf(0x00, 0x00, 0x99.toByte(), 0x66)
        return header + iv + encryptedAndTag + suffix
    }

    private fun hasTuyaFrame(bytes: ByteArray): Boolean {
        if (bytes.size < 8 || bytes[0] != 0.toByte() || bytes[1] != 0.toByte()) return false
        return (bytes[2] == 0x55.toByte() && bytes[3] == 0xAA.toByte()) ||
            (bytes[2] == 0x66.toByte() && bytes[3] == 0x99.toByte())
    }

    private fun decodeAnnouncement(bytes: ByteArray, port: Int): JSONObject? {
        val candidates = mutableListOf<ByteArray>()
        if (port == 6666) {
            // 3.1 announcements may be JSON or raw AES-ECB encrypted JSON.
            candidates += bytes
            if (bytes.isNotEmpty() && bytes.size % 16 == 0) {
                runCatching {
                    val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
                    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(udpKey, "AES"))
                    candidates += cipher.doFinal(bytes)
                }
            }
        }

        if (bytes.size > 28 && bytes[0] == 0.toByte() && bytes[1] == 0.toByte() &&
            bytes[2] == 0x55.toByte() && bytes[3] == 0xAA.toByte()
        ) {
            // 55AA legacy frame: 16-byte header, 4-byte return code, payload, CRC/HMAC and suffix.
            val payload = bytes.copyOfRange(20, bytes.size - 8)
            candidates += payload
            if (payload.isNotEmpty() && payload.size % 16 == 0) {
                runCatching {
                    val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
                    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(udpKey, "AES"))
                    candidates += cipher.doFinal(payload)
                }
            }
        }

        if (bytes.size > 50 && bytes[0] == 0.toByte() && bytes[1] == 0.toByte() &&
            bytes[2] == 0x66.toByte() && bytes[3] == 0x99.toByte()
        ) {
            // 6699 3.5 frame: AES-GCM with the packet header as additional authenticated data.
            runCatching {
                val aad = bytes.copyOfRange(4, 18)
                val iv = bytes.copyOfRange(18, 30)
                val encryptedAndTag = bytes.copyOfRange(30, bytes.size - 4)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    SecretKeySpec(udpKey, "AES"),
                    GCMParameterSpec(128, iv)
                )
                cipher.updateAAD(aad)
                candidates += cipher.doFinal(encryptedAndTag)
            }
        }

        for (candidate in candidates) {
            val text = String(candidate, Charsets.UTF_8).trim('\u0000', ' ', '\n', '\r')
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            if (start >= 0 && end > start) {
                val parsed = runCatching { JSONObject(text.substring(start, end + 1)) }.getOrNull()
                if (parsed != null && isTuyaMetadata(parsed)) return parsed
            }
        }
        return null
    }

    private fun isTuyaMetadata(json: JSONObject): Boolean {
        return listOf("gwId", "devId", "id", "productKey", "product_id", "version", "dps")
            .any { key -> json.has(key) }
    }

    private fun toFoundDevice(ip: String, port: Int, json: JSONObject): FoundDevice {
        val id = json.optString("gwId").ifBlank { json.optString("devId") }.ifBlank { json.optString("id") }
        val version = json.optString("version")
        val product = json.optString("productKey").ifBlank { json.optString("product_id") }
        val metadata = listOf(
            json.optString("name"),
            json.optString("model"),
            json.optString("product_name"),
            product,
            json.optString("category"),
            json.optString("dev_type")
        ).joinToString(" ")
        val profile = KojimaProfiles.find(metadata)
        val name = profile?.model
            ?: json.optString("name").takeIf { it.isNotBlank() }
            ?: "Tuya Wi-Fi устройство"
        val kind = profile?.category ?: "Умное IoT-устройство"
        val detail = buildString {
            append("Tuya LAN · UDP $port")
            if (version.isNotBlank()) append(" · протокол $version")
            if (id.isNotBlank()) append(" · ID $id")
            if (product.isNotBlank()) append(" · Product $product")
            append(" · KOJIMA/Tuya-устройство; для локальных команд нужен индивидуальный localKey")
        }
        return FoundDevice(ip, name, kind, listOf(port, 6668), detail)
    }

    private fun mergeDevice(old: FoundDevice, newer: FoundDevice): FoundDevice {
        val oldGeneric = old.kind.contains("IoT") || old.name.startsWith("Tuya Wi-Fi")
        val newSpecific = !newer.kind.contains("IoT") && !newer.name.startsWith("Tuya Wi-Fi")
        return FoundDevice(
            ip = old.ip,
            name = if (oldGeneric && newSpecific) newer.name else old.name,
            kind = if (oldGeneric && newSpecific) newer.kind else old.kind,
            ports = (old.ports + newer.ports).distinct().sorted(),
            detail = listOf(old.detail, newer.detail).filter { it.isNotBlank() }.distinct().joinToString(" · ")
        )
    }
}
