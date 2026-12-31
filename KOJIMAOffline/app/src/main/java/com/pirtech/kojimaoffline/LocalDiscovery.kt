package com.pirtech.kojimaoffline

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * Additional LAN discovery methods. All destinations are local multicast addresses.
 * No DNS over the internet, cloud endpoints, or vendor accounts are used.
 */
class LocalDiscovery(private val context: Context) {
    suspend fun discover(): List<FoundDevice> = withContext(Dispatchers.IO) {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wifi.createMulticastLock("kojima-home-discovery")
        val found = java.util.concurrent.ConcurrentHashMap<String, FoundDevice>()
        try {
            lock.setReferenceCounted(false)
            lock.acquire()
            val ssdp = async { discoverSsdp() }
            val mdns = async { discoverMdns() }
            val onvif = async { OnvifDiscovery().discover() }
            val tuya = async { TuyaLanDiscovery(context).discover() }
            val yeelight = async { YeelightDiscovery().discover() }
            (ssdp.await() + mdns.await() + onvif.await() + tuya.await() + yeelight.await()).forEach { device ->
                val key = device.ip.ifBlank { device.name }
                found.merge(key, device) { old, newer ->
                    val oldGeneric = old.kind.contains("IoT") || old.kind.contains("сетев")
                    val newSpecific = !newer.kind.contains("IoT") && !newer.kind.contains("сетев")
                    FoundDevice(
                        ip = old.ip,
                        name = if (old.name.startsWith("Устройство ")) newer.name else old.name,
                        kind = if (oldGeneric && newSpecific) newer.kind else old.kind,
                        ports = (old.ports + newer.ports).distinct().sorted(),
                        detail = listOf(old.detail, newer.detail).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                    )
                }
            }
        } catch (_: Exception) {
            // Discovery is best-effort; ordinary subnet scan still runs.
        } finally {
            if (lock.isHeld) lock.release()
        }
        found.values.toList()
    }

    private suspend fun discoverSsdp(): List<FoundDevice> = withContext(Dispatchers.IO) {
        val message = (
            "M-SEARCH * HTTP/1.1\r\n" +
            "HOST: 239.255.255.250:1900\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "MX: 2\r\n" +
            "ST: ssdp:all\r\n\r\n"
        ).toByteArray(Charsets.US_ASCII)
        val results = linkedMapOf<String, FoundDevice>()
        try {
            DatagramSocket().use { socket ->
                socket.soTimeout = 450
                socket.broadcast = true
                val packet = DatagramPacket(message, message.size, InetAddress.getByName("239.255.255.250"), 1900)
                socket.send(packet)
                val until = System.currentTimeMillis() + 2600
                val buffer = ByteArray(8192)
                while (System.currentTimeMillis() < until) {
                    try {
                        val response = DatagramPacket(buffer, buffer.size)
                        socket.receive(response)
                        val text = String(response.data, response.offset, response.length, Charsets.ISO_8859_1)
                        val st = header(text, "ST").orEmpty()
                        val server = header(text, "SERVER").orEmpty()
                        val usn = header(text, "USN").orEmpty()
                        val kind = classify(st + " " + server + " " + usn)
                        val ip = response.address.hostAddress ?: continue
                        results[ip] = FoundDevice(ip, friendlyName(server, usn, ip), kind, listOf(1900), "Обнаружено через SSDP / UPnP")
                    } catch (_: java.net.SocketTimeoutException) { continue }
                }
            }
        } catch (_: Exception) { }
        results.values.toList()
    }

    private fun header(response: String, key: String): String? =
        response.lineSequence().firstOrNull { it.startsWith("$key:", true) }?.substringAfter(":")?.trim()

    private fun friendlyName(server: String, usn: String, ip: String): String {
        val candidate = (server.ifBlank { usn }).take(48)
        return if (candidate.isBlank()) "UPnP-устройство $ip" else candidate
    }

    private suspend fun discoverMdns(): List<FoundDevice> = coroutineScope {
        val types = listOf("_http._tcp.", "_hap._tcp.", "_googlecast._tcp.", "_airplay._tcp.", "_matter._tcp.", "_tuya._tcp.", "_miot._tcp.", "_yeelight._tcp.", "_services._dns-sd._udp.")
        types.map { type ->
            async {
                discoverNsdType(type)
            }
        }.awaitAll().flatten()
    }

    private suspend fun discoverNsdType(type: String): List<FoundDevice> {
        val manager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
        val output = java.util.concurrent.ConcurrentHashMap<String, FoundDevice>()
        val flow = callbackFlow<Unit> {
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) {}
                override fun onServiceFound(service: NsdServiceInfo) {
                    val info = service
                    val resolve = object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            val ip = serviceInfo.host?.hostAddress.orEmpty()
                            if (ip.isNotBlank()) {
                                val kind = classify("${serviceInfo.serviceType} ${serviceInfo.serviceName}")
                                output[ip] = FoundDevice(ip, serviceInfo.serviceName, kind, emptyList(), "Обнаружено через mDNS / Bonjour")
                            }
                        }
                    }
                    try { manager.resolveService(info, resolve) } catch (_: Exception) {}
                }
                override fun onServiceLost(service: NsdServiceInfo) {}
                override fun onDiscoveryStopped(serviceType: String) { close() }
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { close() }
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) { close() }
            }
            try { manager.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener) }
            catch (_: Exception) { close() }
            awaitClose { try { manager.stopServiceDiscovery(listener) } catch (_: Exception) {} }
        }
        withTimeoutOrNull(2600) { flow.collect { _: Unit -> } }
        // Give asynchronous resolve callbacks a short opportunity to complete.
        kotlinx.coroutines.delay(250)
        return output.values.toList()
    }

    private fun classify(value: String): String {
        KojimaProfiles.classify(value)?.let { return it }
        val s = value.lowercase()
        return when {
            "light" in s || "bulb" in s || "lamp" in s || "hue" in s -> "Освещение / умная лампа"
            "plug" in s || "socket" in s || "outlet" in s -> "Умная розетка"
            "camera" in s || "onvif" in s -> "Камера"
            "cast" in s || "airplay" in s || "tv" in s -> "ТВ / медиаприставка"
            "hap" in s || "homekit" in s || "matter" in s || "tuya" in s -> "Умное IoT-устройство"
            else -> "Устройство локальной сети"
        }
    }
}
