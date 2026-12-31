package com.pirtech.kojimaoffline

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class FoundDevice(val ip: String, val name: String, val kind: String, val ports: List<Int>, val detail: String)

class DeviceScanner(private val context: Context) {
    private fun mergeDevices(old: FoundDevice, newer: FoundDevice): FoundDevice {
        val oldGeneric = old.kind.contains("IoT") || old.kind.contains("сетев") || old.kind.contains("Веб-интерфейс")
        val newSpecific = !newer.kind.contains("IoT") && !newer.kind.contains("сетев") && !newer.kind.contains("Веб-интерфейс")
        return FoundDevice(
            ip = old.ip,
            name = if (old.name.startsWith("Устройство ")) newer.name else old.name,
            kind = if (oldGeneric && newSpecific) newer.kind else old.kind,
            ports = (old.ports + newer.ports).distinct().sorted(),
            detail = listOf(old.detail, newer.detail).filter { it.isNotBlank() }.distinct().joinToString(" · ")
        )
    }

    suspend fun scan(onProgress: (Int, Int) -> Unit): List<FoundDevice> = withContext(Dispatchers.IO) {
        val discovered = ConcurrentHashMap<String, FoundDevice>()
        // Protocol discovery first: catches devices which do not expose common TCP ports.
        try {
            LocalDiscovery(context).discover().forEach { device ->
                discovered.merge(device.ip, device) { old, newer -> mergeDevices(old, newer) }
            }
        } catch (_: Exception) { }

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return@withContext discovered.values.toList()
        val caps = cm.getNetworkCapabilities(network)
        if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true) return@withContext discovered.values.toList()
        val props: LinkProperties = cm.getLinkProperties(network) ?: return@withContext discovered.values.toList()
        val link = props.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return@withContext discovered.values.toList()
        val local = link.address as Inet4Address
        val prefix = link.prefixLength
        if (prefix !in 16..30) return@withContext discovered.values.toList()
        val b = local.address.map { it.toInt() and 255 }
        val ipInt = (b[0] shl 24) or (b[1] shl 16) or (b[2] shl 8) or b[3]
        val mask = (-1 shl (32 - prefix))
        val networkInt = ipInt and mask
        val broadcast = networkInt or mask.inv()
        val total = (broadcast - networkInt - 1).coerceAtMost(1022)
        val portsToCheck = listOf(80, 443, 554, 1883, 5000, 6666, 6667, 6668, 7000, 8008, 8080, 8888, 9000, 9999)
        val done = AtomicInteger(0)
        val semaphore = Semaphore(48)
        coroutineScope {
            (networkInt + 1 until broadcast).mapNotNull { address ->
                if (address == ipInt) return@mapNotNull null
                async {
                    semaphore.withPermit {
                        val host = listOf((address ushr 24) and 255, (address ushr 16) and 255, (address ushr 8) and 255, address and 255).joinToString(".")
                        val open = portsToCheck.filter { port ->
                            try { Socket().use { it.connect(InetSocketAddress(host, port), 220); true } }
                            catch (_: Exception) { false }
                        }
                        val n = done.incrementAndGet()
                        if (n % 4 == 0 || n == total) onProgress(n, total)
                        if (open.isNotEmpty()) {
                            val kind = when {
                                554 in open -> "Камера / видеоустройство"
                                1883 in open || 6666 in open || 6667 in open || 6668 in open -> "Умное IoT-устройство"
                                8008 in open || 7000 in open -> "Медиаприставка / ТВ"
                                80 in open || 8080 in open -> "Веб-интерфейс устройства"
                                else -> "Сетевое устройство"
                            }
                            val candidate = FoundDevice(
                                host,
                                "Устройство $host",
                                kind,
                                open,
                                "Проверка локальных TCP-портов"
                            )
                            discovered.merge(host, candidate) { old, newer -> mergeDevices(old, newer) }
                        }
                    }
                }
            }.awaitAll()
        }
        discovered.values.sortedWith(compareBy<FoundDevice> { it.ip.substringBeforeLast(".", "") }.thenBy { it.ip.substringAfterLast(".").toIntOrNull() ?: 0 })
    }
}
