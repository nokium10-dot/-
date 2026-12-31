package com.pirtech.kojimaoffline

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class FoundDevice(val ip: String, val name: String, val kind: String, val ports: List<Int>, val detail: String) {
    fun discoveryRank(): Int {
        val value = "$name $kind $detail".lowercase()
        return when {
            "kojima" in value -> 100
            "tuya" in value -> 85
            "onvif" in value || "hikvision" in value || "dahua" in value ||
                "reolink" in value || "camera" in value || "камера" in value -> 80
            "лампа" in value || "освещ" in value || "розет" in value ||
                "выключ" in value || "реле" in value -> 78
            "yeelight" in value || "shelly" in value || "wled" in value ||
                "coap" in value || "bacnet" in value || "knx" in value || "echonet" in value -> 75
            "умное iot" in value || "iot-устройство" in value -> 55
            "веб-интерфейс" in value -> 30
            "сетевое устройство" in value || "устройство локальной сети" in value -> 20
            "upnp-устройство" in value -> 15
            else -> 5
        }
    }
}

class DeviceScanner(private val context: Context) {
    private fun mergeDevices(old: FoundDevice, newer: FoundDevice): FoundDevice {
        val useNew = newer.discoveryRank() > old.discoveryRank()
        return FoundDevice(
            ip = old.ip,
            name = if (useNew) newer.name else old.name,
            kind = if (useNew) newer.kind else old.kind,
            ports = (old.ports + newer.ports).distinct().sorted(),
            detail = listOf(old.detail, newer.detail).filter { it.isNotBlank() }.distinct().joinToString(" · ")
        )
    }

    private fun ipString(address: Int): String = listOf(
        (address ushr 24) and 255,
        (address ushr 16) and 255,
        (address ushr 8) and 255,
        address and 255
    ).joinToString(".")

    private fun readArpNeighbors(route: WifiRoute): Map<String, String> {
        val result = linkedMapOf<String, String>()
        runCatching {
            File("/proc/net/arp").useLines { lines ->
                lines.drop(1).forEach { line ->
                    val columns = line.trim().split(Regex("\\s+"))
                    if (columns.size >= 4) {
                        val ip = columns[0]
                        val mac = columns[3].uppercase()
                        if (route.contains(ip) && !route.isOwnAddress(ip) &&
                            mac != "00:00:00:00:00:00" &&
                            mac.matches(Regex("[0-9A-F]{2}(:[0-9A-F]{2}){5}"))
                        ) result[ip] = mac
                    }
                }
            }
        }
        return result
    }

    /**
     * A one-byte UDP discard probe makes Android resolve each local next-hop
     * via ARP. Port 9 is the standard discard service; the payload is ignored.
     * This helps find LAN hosts even when their TCP ports are all closed.
     */
    private fun warmArpCache(route: WifiRoute, addresses: Sequence<Int>) {
        runCatching {
            route.newUdpSocket().use { socket ->
                val payload = byteArrayOf(0)
                for (address in addresses) {
                    val host = InetAddress.getByAddress(
                        byteArrayOf(
                            (address ushr 24).toByte(),
                            (address ushr 16).toByte(),
                            (address ushr 8).toByte(),
                            address.toByte()
                        )
                    )
                    runCatching {
                        socket.send(DatagramPacket(payload, payload.size, host, 9))
                    }
                }
            }
        }
    }

    suspend fun scan(onProgress: (Int, Int) -> Unit): List<FoundDevice> = withContext(Dispatchers.IO) {
        val route = WifiRouteFinder.find(context)
            ?: throw IllegalStateException("Не найдена активная Wi-Fi-сеть. Подключитесь к Wi-Fi; VPN можно оставить включённым или выключить.")
        if (route.prefixLength !in 16..30) {
            throw IllegalStateException("Слишком широкая или нестандартная Wi-Fi-подсеть (" + route.prefixLength + "). Поддерживается диапазон до /16.")
        }

        val discovered = ConcurrentHashMap<String, FoundDevice>()

        // All discovery protocols use the physical Wi-Fi route. This is identical
        // when VPN is on and off; the system default route is never assumed.
        try {
            LocalDiscovery(context, route).discover().forEach { device ->
                if (route.contains(device.ip) && !route.isOwnAddress(device.ip)) {
                    discovered.merge(device.ip, device) { old, newer -> mergeDevices(old, newer) }
                }
            }
        } catch (_: Exception) {
            // Continue with ARP and TCP host discovery if an optional protocol fails.
        }

        val b = route.localAddress.address.map { it.toInt() and 255 }
        val ipInt = (b[0] shl 24) or (b[1] shl 16) or (b[2] shl 8) or b[3]
        val mask = (-1 shl (32 - route.prefixLength))
        val networkInt = ipInt and mask
        val broadcast = networkInt or mask.inv()

        val fullSubnet = sequence {
            var address = networkInt + 1
            while (address < broadcast) {
                if (address != ipInt) yield(address)
                address++
            }
        }

        // Trigger neighbor resolution for the whole actual Wi-Fi subnet. This
        // avoids spending a TCP timeout on every port of every unused IP.
        val subnetAddresses = fullSubnet.toList()
        warmArpCache(route, subnetAddresses.asSequence())
        delay(300)

        val arp = readArpNeighbors(route)
        arp.forEach { (ip, mac) ->
            val item = FoundDevice(
                ip,
                "Устройство $ip",
                "Устройство локальной сети",
                emptyList(),
                "Найдено в ARP-кэше Wi-Fi · MAC $mac"
            )
            discovered.merge(ip, item) { old, newer -> mergeDevices(old, newer) }
        }

        // Probe every live ARP neighbor and every device already found by a
        // protocol. If Android hides ARP entries, fall back to a complete subnet sweep.
        val targetIps = if (arp.isNotEmpty()) {
            (arp.keys + discovered.keys).filter { route.contains(it) && !route.isOwnAddress(it) }.distinct()
        } else {
            subnetAddresses.map(::ipString)
        }

        val portsToCheck = listOf(
            21, 22, 23, 53, 80, 81, 443, 445, 554, 515, 631, 8554,
            1883, 8883, 5000, 5001, 5002,
            5357, 5683, 5684,
            6666, 6667, 6668, 7000,
            7070, 7443, 7681, 8000, 8001, 8003, 8008,
            8080, 8081, 8082, 8083, 8088, 8090, 8443, 8888, 8899,
            9000, 9001, 9090, 9100, 9999, 10001,
            34567, 37777, 49152, 49153, 49154, 49155, 49156, 49157
        )
        val done = AtomicInteger(0)
        val semaphore = Semaphore(64)
        val total = targetIps.size.coerceAtLeast(1)

        for (batch in targetIps.chunked(64)) {
            coroutineScope {
                batch.map { host ->
                    async {
                        semaphore.withPermit {
                            var hostResponded = host in arp
                            val open = portsToCheck.filter { port ->
                                try {
                                    route.newTcpSocket().use { socket ->
                                        socket.tcpNoDelay = true
                                        socket.connect(InetSocketAddress(host, port), 160)
                                        hostResponded = true
                                        true
                                    }
                                } catch (_: ConnectException) {
                                    // TCP RST / refused still confirms the host is alive.
                                    hostResponded = true
                                    false
                                } catch (_: Exception) {
                                    false
                                }
                            }

                            val n = done.incrementAndGet()
                            if (n % 2 == 0 || n >= total) onProgress(n, total)

                            if (open.isNotEmpty() || hostResponded) {
                                val kind = when {
                                    "hikvision" in discovered[host]?.name.orEmpty().lowercase() ||
                                        554 in open || 8554 in open || 8000 in open ||
                                        34567 in open || 37777 in open -> "Камера / видеоустройство"
                                    1883 in open || 8883 in open || 6666 in open ||
                                        6667 in open || 6668 in open || 5683 in open -> "Умное IoT-устройство"
                                    8008 in open || 8001 in open || 7681 in open -> "ТВ / медиаприставка"
                                    80 in open || 81 in open || 443 in open ||
                                        8003 in open || 8080 in open || 8081 in open ||
                                        8082 in open || 8443 in open || 8888 in open -> "Веб-интерфейс устройства"
                                    else -> "Устройство локальной сети"
                                }
                                val candidate = FoundDevice(
                                    host,
                                    "Устройство $host",
                                    kind,
                                    open,
                                    if (open.isEmpty()) "Хост доступен по ARP/TCP; открытые порты не определены"
                                    else "Открытые TCP-порты"
                                )
                                discovered.merge(host, candidate) { old, newer -> mergeDevices(old, newer) }
                            }
                        }
                    }
                }.awaitAll()
            }
        }

        discovered.values.sortedWith(
            compareBy<FoundDevice> { it.ip.substringBeforeLast(".", "") }
                .thenBy { it.ip.substringAfterLast(".").toIntOrNull() ?: 0 }
        )
    }
}
