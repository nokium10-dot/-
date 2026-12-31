package com.pirtech.kojimaoffline

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Additional read-only smart-home discovery probes:
 * CoAP, BACnet/IP, KNXnet/IP, ECHONET Lite and Xiaomi MiIO.
 * Packets are only discovery/read requests; no device settings are changed.
 */
class SmartHomeUdpDiscovery(private val route: WifiRoute) {
    suspend fun discover(): List<FoundDevice> = withContext(Dispatchers.IO) {
        val found = ConcurrentHashMap<String, FoundDevice>()
        val transaction = AtomicInteger(1)
        try {
            route.newUdpSocket().use { socket ->
                socket.soTimeout = 300

                // CoAP resource discovery: GET /.well-known/core.
                val coap = byteArrayOf(
                    0x40, 0x01, 0x12, 0x34,
                    0xBB.toByte(), '.'.code.toByte(), 'w'.code.toByte(), 'e'.code.toByte(), 'l'.code.toByte(),
                    'l'.code.toByte(), '-'.code.toByte(), 'k'.code.toByte(), 'n'.code.toByte(), 'o'.code.toByte(),
                    'w'.code.toByte(), 'n'.code.toByte(),
                    0x04, 'c'.code.toByte(), 'o'.code.toByte(), 'r'.code.toByte(), 'e'.code.toByte()
                )
                send(socket, coap, "224.0.1.187", 5683)

                // BACnet/IP Who-Is broadcast (discovery only).
                val bacnet = byteArrayOf(
                    0x81.toByte(), 0x0B, 0x00, 0x08,
                    0x01, 0x20, 0x08, 0x10
                )
                send(socket, bacnet, route.broadcastAddress.hostAddress ?: "255.255.255.255", 47808)

                // KNXnet/IP Search Request.
                val knx = byteArrayOf(
                    0x06, 0x10, 0x02, 0x01, 0x00, 0x0E,
                    0x08, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00
                )
                send(socket, knx, "224.0.23.12", 3671)

                // ECHONET Lite read-only Node Profile request.
                val tx = transaction.getAndIncrement()
                val echonet = byteArrayOf(
                    0x10, 0x81.toByte(), 0x00, tx.toByte(),
                    0x0E, 0xF0.toByte(), 0x01,
                    0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
                    0x62, 0x01, 0xD5.toByte(), 0x00
                )
                send(socket, echonet, "224.0.23.0", 3610)

                // Xiaomi MiIO LAN discovery hello.
                val miio = byteArrayOf(
                    0x21, 0x31, 0x00, 0x20,
                    0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
                    0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
                    0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
                    0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
                    0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
                    0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
                    0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()
                )
                send(socket, miio, route.broadcastAddress.hostAddress ?: "255.255.255.255", 54321)

                val deadline = System.currentTimeMillis() + 2300
                val buffer = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        socket.receive(packet)
                        val ip = packet.address.hostAddress ?: continue
                        if (!route.contains(ip) || route.isOwnAddress(ip)) continue
                        val data = packet.data.copyOfRange(packet.offset, packet.offset + packet.length)
                        classify(data)?.let { (name, kind, port, description) ->
                            val item = FoundDevice(ip, name, kind, listOf(port), description)
                            found.merge(ip, item) { old, newer ->
                                val useNew = newer.discoveryRank() > old.discoveryRank()
                                FoundDevice(
                                    old.ip,
                                    if (useNew) newer.name else old.name,
                                    if (useNew) newer.kind else old.kind,
                                    (old.ports + newer.ports).distinct().sorted(),
                                    listOf(old.detail, newer.detail).distinct().joinToString(" · ")
                                )
                            }
                        }
                    } catch (_: SocketTimeoutException) {
                        // Continue waiting for discovery responses.
                    }
                }
            }
        } catch (_: Exception) {
            // UDP discovery is best-effort and must not stop subnet scanning.
        }
        found.values.toList()
    }

    private fun send(socket: java.net.DatagramSocket, data: ByteArray, host: String, port: Int) {
        runCatching {
            val packet = DatagramPacket(data, data.size, InetAddress.getByName(host), port)
            socket.send(packet)
        }
    }

    private fun classify(data: ByteArray): Quadruple? {
        if (data.isEmpty()) return null
        // CoAP response: Version 1, response code 2.xx or 4.xx.
        if (data.size >= 4 && ((data[0].toInt() ushr 6) and 0x03) == 1) {
            val code = data[1].toInt() and 0xFF
            if (code in 64..95 || code in 128..191) {
                return Quadruple("CoAP smart device", "Умное IoT-устройство · CoAP", 5683, "Ответ на CoAP resource discovery")
            }
        }
        // BACnet/IP BVLL response.
        if (data.size >= 4 && data[0] == 0x81.toByte()) {
            return Quadruple("BACnet/IP controller", "Автоматизация здания · BACnet", 47808, "Ответ на BACnet Who-Is")
        }
        // KNXnet/IP response service types include SEARCH_RESPONSE 0x0202 and DESCRIPTION_RESPONSE 0x0204.
        if (data.size >= 6 && data[0] == 0x06.toByte() && data[1] == 0x10.toByte() &&
            (data[3] == 0x02.toByte() || data[3] == 0x04.toByte())
        ) {
            return Quadruple("KNXnet/IP device", "Устройство автоматизации · KNX", 3671, "Ответ на KNXnet/IP Search")
        }
        // ECHONET Lite response frame.
        if (data.size >= 12 && data[0] == 0x10.toByte() && data[1] == 0x81.toByte()) {
            return Quadruple("ECHONET Lite device", "Умное IoT-устройство · ECHONET", 3610, "Ответ на ECHONET Lite Node Profile запрос")
        }
        // Xiaomi MiIO header; the reply payload can be encrypted.
        if (data.size >= 32 && data[0] == 0x21.toByte() && data[1] == 0x31.toByte()) {
            return Quadruple("Xiaomi MiIO device", "Умное IoT-устройство · MiIO", 54321, "Ответ на Xiaomi MiIO LAN discovery")
        }
        return null
    }

    private data class Quadruple(
        val name: String,
        val kind: String,
        val port: Int,
        val detail: String
    )
}
