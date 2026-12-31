package com.pirtech.kojimaoffline

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class FoundDevice(val ip: String, val name: String, val kind: String, val ports: List<Int>, val detail: String) {
    fun discoveryRank(): Int {
        val value = "$name $kind $detail".lowercase()
        return when {
            "kojima" in value -> 100
            "tuya" in value -> 85
            "onvif" in value || "камера" in value -> 80
            "лампа" in value || "освещ" in value || "розет" in value || "выключ" in value || "реле" in value -> 78
            "yeelight" in value || "shelly" in value -> 75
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

    suspend fun scan(onProgress: (Int, Int) -> Unit): List<FoundDevice> = withContext(Dispatchers.IO) {
        val route = WifiRouteFinder.find(context) ?: throw IllegalStateException("Не удалось определить физическую Wi-Fi-сеть. Проверьте подключение к Wi-Fi.")
        val discovered = ConcurrentHashMap<String, FoundDevice>()

        // All broadcast, multicast and TCP probes are pinned to the physical Wi-Fi,
        // not Android's default route (which can be a VPN tunnel).
        try {
            LocalDiscovery(context, route).discover().forEach { device ->
                if (route.contains(device.ip) && !route.isOwnAddress(device.ip)) {
                    discovered.merge(device.ip, device) { old, newer -> mergeDevices(old, newer) }
                }
            }
        } catch (_: Exception) {
            // Continue with the subnet port sweep if an optional protocol is unavailable.
        }

        val b = route.localAddress.address.map { it.toInt() and 255 }
        val ipInt = (b[0] shl 24) or (b[1] shl 16) or (b[2] shl 8) or b[3]
        val mask = (-1 shl (32 - route.prefixLength))
        val networkInt = ipInt and mask
        val broadcast = networkInt or mask.inv()
        val total = (broadcast.toLong() - networkInt.toLong() - 1L)
            .coerceAtLeast(0L).toInt() - 1
        val portsToCheck = listOf(
            22, 23, 53, 80, 81, 443, 445, 554, 8554,
            1883, 8883, 5000, 5001, 5002,
            6666, 6667, 6668, 7000,
            8000, 8001, 8008, 8080, 8081, 8082,
            8443, 8888, 8899, 9000, 9001, 9100, 9999, 10001,
            34567, 37777, 49152, 49153
        )
        val done = AtomicInteger(0)
        val semaphore = Semaphore(64)

        // Bounded batches avoid allocating tens of thousands of coroutines on /16 networks.
        val hosts = sequence {
            var address = networkInt + 1
            while (address < broadcast) {
                if (address != ipInt) yield(address)
                address++
            }
        }
        for (batch in hosts.chunked(64)) {
            coroutineScope {
                batch.map { address ->
                    async {
                        semaphore.withPermit {
                            val host = listOf(
                                (address ushr 24) and 255,
                                (address ushr 16) and 255,
                                (address ushr 8) and 255,
                                address and 255
                            ).joinToString(".")
                            var hostResponded = false
                            val open = portsToCheck.filter { port ->
                                try {
                                    route.newTcpSocket().use { socket ->
                                        socket.tcpNoDelay = true
                                        socket.connect(InetSocketAddress(host, port), 180)
                                        hostResponded = true
                                        true
                                    }
                                } catch (_: ConnectException) {
                                    // TCP RST / connection refused is still proof that this LAN host responded.
                                    hostResponded = true
                                    false
                                } catch (_: Exception) {
                                    false
                                }
                            }
                            val n = done.incrementAndGet()
                            if (n % 2 == 0 || n >= total) onProgress(n, total.coerceAtLeast(1))
                            if (open.isNotEmpty() || hostResponded) {
                                val kind = when {
                                    554 in open || 8554 in open || 34567 in open || 37777 in open -> "Камера / видеоустройство"
                                    1883 in open || 8883 in open || 6666 in open || 6667 in open || 6668 in open -> "Умное IoT-устройство"
                                    8008 in open || 8000 in open || 8001 in open -> "ТВ / медиаприставка"
                                    80 in open || 81 in open || 443 in open || 8080 in open || 8081 in open -> "Веб-интерфейс устройства"
                                    else -> "Устройство локальной сети"
                                }
                                val candidate = FoundDevice(
                                    host,
                                    "Устройство $host",
                                    kind,
                                    open,
                                    if (open.isEmpty()) "Хост ответил на TCP-проверку; проверенные порты закрыты" else "Открытые локальные TCP-порты"
                                )
                                discovered.merge(host, candidate) { old, newer -> mergeDevices(old, newer) }
                            }
                        }
                    }
                }.awaitAll()
            }
        }

        // Include neighbors already learned by Android's ARP cache, even when
        // they do not expose any of the TCP services probed above.
        runCatching {
            File("/proc/net/arp").useLines { lines ->
                lines.drop(1).forEach { line ->
                    val columns = line.trim().split(Regex("\\s+"))
                    if (columns.size >= 4) {
                        val ip = columns[0]
                        val mac = columns[3].uppercase()
                        if (route.contains(ip) && !route.isOwnAddress(ip) &&
                            mac != "00:00:00:00:00:00" && mac.matches(Regex("[0-9A-F]{2}(:[0-9A-F]{2}){5}"))
                        ) {
                            val arpDevice = FoundDevice(
                                ip, "Устройство $ip", "Устройство локальной сети", emptyList(),
                                "Найдено в ARP-кэше Android · MAC $mac"
                            )
                            discovered.merge(ip, arpDevice) { old, newer -> mergeDevices(old, newer) }
                        }
                    }
                }
            }
        }

        discovered.values.sortedWith(
            compareBy<FoundDevice> { it.ip.substringBeforeLast(".", "") }
                .thenBy { it.ip.substringAfterLast(".").toIntOrNull() ?: 0 }
        )
    }
}
