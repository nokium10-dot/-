package com.pirtech.kojimaoffline

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

/**
 * Passive Tuya-LAN announcement listener. It does not send control commands
 * and does not attempt to decrypt device credentials or local keys.
 * Some firmware broadcasts only after a vendor-app discovery request, so
 * this method is best-effort and cannot discover every Tuya-based KOJIMA model.
 */
class TuyaLanDiscovery {
    suspend fun discover(): List<FoundDevice> = withContext(Dispatchers.IO) {
        coroutineScope {
            listOf(6666, 6667).map { port ->
                async { listen(port) }
            }.awaitAll().flatten().distinctBy { it.ip }
        }
    }

    private suspend fun listen(port: Int): List<FoundDevice> = withContext(Dispatchers.IO) {
        val found = linkedMapOf<String, FoundDevice>()
        try {
            DatagramSocket(null).use { socket ->
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(port))
                socket.soTimeout = 350
                val deadline = System.currentTimeMillis() + 1800
                val buffer = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        socket.receive(packet)
                        val bytes = packet.data.copyOfRange(packet.offset, packet.offset + packet.length)
                        if (!hasTuyaFrame(bytes)) continue
                        val ip = packet.address.hostAddress ?: continue
                        val printable = bytes.map { b -> b.toInt().toChar() }
                            .filter { it.code in 32..126 }.joinToString("")
                        val profile = KojimaProfiles.find(printable)
                        val name = profile?.model ?: "Tuya LAN-устройство"
                        val kind = profile?.category ?: "Умное IoT-устройство"
                        found[ip] = FoundDevice(
                            ip, name, kind, listOf(port),
                            "Обнаружено по локальному UDP-объявлению Tuya; управление ещё не проверено"
                        )
                    } catch (_: SocketTimeoutException) {
                        // Keep listening for announcements until the time window ends.
                    }
                }
            }
        } catch (_: Exception) {
            // Port may be unavailable or announcements may be disabled.
        }
        found.values.toList()
    }

    private fun hasTuyaFrame(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        val starts55aa = bytes[0] == 0x00.toByte() && bytes[1] == 0x00.toByte() &&
            bytes[2] == 0x55.toByte() && bytes[3] == 0xAA.toByte()
        val starts6699 = bytes[0] == 0x00.toByte() && bytes[1] == 0x00.toByte() &&
            bytes[2] == 0x66.toByte() && bytes[3] == 0x99.toByte()
        return starts55aa || starts6699
    }
}
