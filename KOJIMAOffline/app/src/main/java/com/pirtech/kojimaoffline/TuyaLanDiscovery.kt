package com.pirtech.kojimaoffline

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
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
 * Tuya LAN discovery used by KOJIMA Wi-Fi products.
 *
 * Listens for legacy 3.1/3.3 announcements and actively requests newer
 * 3.5 devices through the documented UDP 7000 discovery broadcast.
 * This only discovers a device; local control still requires that device's
 * own localKey, ID, protocol version and supported datapoint layout.
 */
class TuyaLanDiscovery(private val context: Context) {
    private val udpKey: ByteArray by lazy {
        MessageDigest.getInstance("MD5")
            .digest("yGAdlopoPVldABfn".toByteArray(Charsets.US_ASCII))
    }

    suspend fun discover(): List<FoundDevice> = withContext(Dispatchers.IO) {
        val found = ConcurrentHashMap<String, FoundDevice>()
        coroutineScope {
            val listeners = listOf(6666, 6667, 7000).map { port ->
                async { listen(port, found) }
            }
            // Let the UDP sockets bind before the active discovery broadcast.
            delay(250)
            sendV35DiscoveryBroadcast()
            listeners.awaitAll()
        }
        found.values.toList()
    }

    private suspend fun listen(port: Int, found: ConcurrentHashMap<String, FoundDevice>) =
        withContext(Dispatchers.IO) {
            try {
                DatagramSocket(null).use { socket ->
                    socket.reuseAddress = true
                    socket.broadcast = true
                    socket.bind(InetSocketAddress(port))
                    socket.soTimeout = 350
                    val deadline = System.currentTimeMillis() + 5600
                    val buffer = ByteArray(8192)
                    while (System.currentTimeMillis() < deadline) {
                        try {
                            val packet = DatagramPacket(buffer, buffer.size)
                            socket.receive(packet)
                            val bytes = packet.data.copyOfRange(packet.offset, packet.offset + packet.length)
                            if (!hasTuyaFrame(bytes)) continue
                            val ip = packet.address.hostAddress ?: continue
                            val json = decodeAnnouncement(bytes)
                            val device = toFoundDevice(ip, port, json)
                            found.merge(ip, device) { old, newer -> mergeDevice(old, newer) }
                        } catch (_: SocketTimeoutException) {
                            // Keep listening until the discovery window ends.
                        }
                    }
                }
            } catch (_: Exception) {
                // A port can be unavailable on some Android/network combinations.
            }
        }

    private fun sendV35DiscoveryBroadcast() {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return
        val caps = cm.getNetworkCapabilities(network) ?: return
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return
        val props: LinkProperties = cm.getLinkProperties(network) ?: return
        val link = props.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return
        val local = link.address as Inet4Address
        val prefix = link.prefixLength
        if (prefix !in 16..30) return

        val localBytes = local.address
        val ipInt = ((localBytes[0].toInt() and 255) shl 24) or
            ((localBytes[1].toInt() and 255) shl 16) or
            ((localBytes[2].toInt() and 255) shl 8) or
            (localBytes[3].toInt() and 255)
        val mask = -1 shl (32 - prefix)
        val broadcastInt = (ipInt and mask) or mask.inv()
        val broadcastBytes = byteArrayOf(
            (broadcastInt ushr 24).toByte(),
            (broadcastInt ushr 16).toByte(),
            (broadcastInt ushr 8).toByte(),
            broadcastInt.toByte()
        )
        val broadcast = InetAddress.getByAddress(broadcastBytes)
        val request = buildV35DiscoveryPacket(local.hostAddress ?: return)

        runCatching {
            DatagramSocket(null).use { socket ->
                socket.reuseAddress = true
                socket.broadcast = true
                socket.bind(InetSocketAddress(local, 0))
                socket.send(DatagramPacket(request, request.size, broadcast, 7000))
                // Some access points only forward the limited broadcast.
                if (broadcast.hostAddress != "255.255.255.255") {
                    socket.send(
                        DatagramPacket(
                            request,
                            request.size,
                            InetAddress.getByName("255.255.255.255"),
                            7000
                        )
                    )
                }
            }
        }
    }

    /**
     * TinyTuya-compatible UDP 7000 REQ_DEVINFO frame (Tuya 6699/AES-GCM).
     * Header bytes 4..17 are authenticated as GCM additional data.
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

    private fun decodeAnnouncement(bytes: ByteArray): JSONObject? {
        if (bytes.size < 8) return null
        val candidates = mutableListOf<ByteArray>()

        when {
            bytes[2] == 0x66.toByte() && bytes[3] == 0x99.toByte() -> {
                // 6699: 18-byte header, 12-byte nonce, ciphertext+tag, 4-byte suffix.
                if (bytes.size > 50) {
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
            }
            bytes[2] == 0x55.toByte() && bytes[3] == 0xAA.toByte() -> {
                // Some broadcasts carry plain JSON; others use the legacy UDP AES key.
                if (bytes.size > 28) {
                    val payload = runCatching { bytes.copyOfRange(20, bytes.size - 8) }.getOrNull()
                    if (payload != null) {
                        candidates += payload
                        if (payload.isNotEmpty() && payload.size % 16 == 0) {
                            runCatching {
                                val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
                                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(udpKey, "AES"))
                                candidates += cipher.doFinal(payload)
                            }
                        }
                    }
                }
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

    private fun toFoundDevice(ip: String, port: Int, json: JSONObject?): FoundDevice {
        val metadata = json?.let {
            listOf(
                it.optString("name"),
                it.optString("model"),
                it.optString("product_name"),
                it.optString("product_id"),
                it.optString("productKey"),
                it.optString("category"),
                it.optString("dev_type")
            ).joinToString(" ")
        }.orEmpty()
        val profile = KojimaProfiles.find(metadata)
        val id = json?.optString("gwId").orEmpty()
            .ifBlank { json?.optString("devId").orEmpty() }
        val version = json?.optString("version").orEmpty()
        val product = json?.optString("productKey").orEmpty()
        val name = profile?.model
            ?: json?.optString("name").orEmpty().takeIf { it.isNotBlank() }
            ?: "Tuya Wi-Fi устройство"
        val kind = profile?.category ?: "Умное IoT-устройство"
        val detail = buildString {
            append("Tuya LAN · UDP $port")
            if (version.isNotBlank()) append(" · протокол $version")
            if (id.isNotBlank()) append(" · ID $id")
            if (product.isNotBlank()) append(" · Product $product")
            if (json == null) append(" · пакет получен, модель не прочитана")
            append(" · локальное управление KOJIMA требует ID и localKey")
        }
        return FoundDevice(ip, name, kind, listOf(port, 6668), detail)
    }

    private fun mergeDevice(old: FoundDevice, newer: FoundDevice): FoundDevice {
        val oldGeneric = old.kind.contains("IoT") || old.kind.contains("сетев")
        val newSpecific = !newer.kind.contains("IoT") && !newer.kind.contains("сетев")
        return FoundDevice(
            ip = old.ip,
            name = if (old.name.startsWith("Устройство ") || old.name.startsWith("Tuya Wi-Fi")) newer.name else old.name,
            kind = if (oldGeneric && newSpecific) newer.kind else old.kind,
            ports = (old.ports + newer.ports).distinct().sorted(),
            detail = listOf(old.detail, newer.detail).filter { it.isNotBlank() }.distinct().joinToString(" · ")
        )
    }
}
