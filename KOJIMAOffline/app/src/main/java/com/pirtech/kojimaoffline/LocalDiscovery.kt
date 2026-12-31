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
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap

/**
 * LAN discovery pinned to the physical Wi-Fi route. This avoids returning
 * virtual VPN endpoints as home devices when a VPN is enabled on Android.
 */
class LocalDiscovery(
    private val context: Context,
    private val route: WifiRoute
) {
    suspend fun discover(): List<FoundDevice> = withContext(Dispatchers.IO) {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wifi.createMulticastLock("kojima-home-discovery")
        val found = ConcurrentHashMap<String, FoundDevice>()
        try {
            lock.setReferenceCounted(false)
            lock.acquire()
            val ssdp = async { runCatching { discoverSsdp() }.getOrDefault(emptyList()) }
            val mdns = async { runCatching { discoverMdns() }.getOrDefault(emptyList()) }
            val onvif = async { runCatching { OnvifDiscovery(route).discover() }.getOrDefault(emptyList()) }
            val tuya = async { runCatching { TuyaLanDiscovery(context, route).discover() }.getOrDefault(emptyList()) }
            val yeelight = async { runCatching { YeelightDiscovery(route).discover() }.getOrDefault(emptyList()) }
            val smartUdp = async { runCatching { SmartHomeUdpDiscovery(route).discover() }.getOrDefault(emptyList()) }
            (ssdp.await() + mdns.await() + onvif.await() + tuya.await() + yeelight.await() + smartUdp.await())
                .filter { route.contains(it.ip) && !route.isOwnAddress(it.ip) }
                .forEach { device ->
                    found.merge(device.ip.ifBlank { device.name }, device) { old, newer ->
                        val useNew = newer.discoveryRank() > old.discoveryRank()
                        FoundDevice(
                            ip = old.ip,
                            name = if (useNew) newer.name else old.name,
                            kind = if (useNew) newer.kind else old.kind,
                            ports = (old.ports + newer.ports).distinct().sorted(),
                            detail = listOf(old.detail, newer.detail).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                        )
                    }
                }
        } catch (_: Exception) {
            // Optional discovery protocols are best-effort; the subnet sweep still runs.
        } finally {
            if (lock.isHeld) lock.release()
        }
        found.values.toList()
    }

    private suspend fun discoverSsdp(): List<FoundDevice> = withContext(Dispatchers.IO) {
        val searchTargets = listOf(
            "ssdp:all",
            "upnp:rootdevice",
            "urn:schemas-upnp-org:device:Basic:1",
            "urn:schemas-upnp-org:device:InternetGatewayDevice:1",
            "urn:schemas-upnp-org:service:ContentDirectory:1",
            "urn:schemas-upnp-org:service:AVTransport:1",
            "urn:schemas-upnp-org:device:MediaRenderer:1",
            "urn:schemas-upnp-org:device:MediaServer:1",
            "urn:schemas-upnp-org:service:SwitchPower:1",
            "urn:schemas-upnp-org:service:BinaryLight:1",
            "urn:Belkin:device:controllee:1"
        )
        val results = ConcurrentHashMap<String, FoundDevice>()
        try {
            route.newUdpSocket().use { socket ->
                socket.soTimeout = 350
                val multicast = InetAddress.getByName("239.255.255.250")
                searchTargets.forEach { target ->
                    val message = (
                        "M-SEARCH * HTTP/1.1\r\n" +
                        "HOST: 239.255.255.250:1900\r\n" +
                        "MAN: \"ssdp:discover\"\r\n" +
                        "MX: 2\r\n" +
                        "ST: $target\r\n\r\n"
                    ).toByteArray(Charsets.US_ASCII)
                    socket.send(DatagramPacket(message, message.size, multicast, 1900))
                }
                val until = System.currentTimeMillis() + 4300
                val buffer = ByteArray(8192)
                while (System.currentTimeMillis() < until) {
                    try {
                        val response = DatagramPacket(buffer, buffer.size)
                        socket.receive(response)
                        val raw = String(response.data, response.offset, response.length, Charsets.ISO_8859_1)
                        val ip = response.address.hostAddress ?: continue
                        if (!route.contains(ip)) continue
                        val st = header(raw, "ST").orEmpty()
                        val server = header(raw, "SERVER").orEmpty()
                        val usn = header(raw, "USN").orEmpty()
                        val location = header(raw, "LOCATION").orEmpty()
                        val kind = classify("$st $server $usn $location")
                        val name = friendlyName(server, usn, ip)
                        val candidate = FoundDevice(
                            ip,
                            name,
                            kind,
                            listOf(1900) + locationPort(location),
                            "Обнаружено через SSDP / UPnP" + if (location.isNotBlank()) " · $location" else ""
                        )
                        results.merge(ip, candidate) { old, newer ->
                            val useNew = newer.discoveryRank() > old.discoveryRank()
                            FoundDevice(
                                old.ip,
                                if (useNew) newer.name else old.name,
                                if (useNew) newer.kind else old.kind,
                                (old.ports + newer.ports).distinct().sorted(),
                                listOf(old.detail, newer.detail).distinct().joinToString(" · ")
                            )
                        }
                    } catch (_: SocketTimeoutException) {
                        // Continue receiving other SSDP answers.
                    }
                }
            }
        } catch (_: Exception) { }
        results.values.toList()
    }

    private fun locationPort(location: String): List<Int> {
        val port = runCatching { java.net.URI(location).port }.getOrNull() ?: -1
        return if (port in 1..65535) listOf(port) else emptyList()
    }

    private fun header(response: String, key: String): String? =
        response.lineSequence().firstOrNull { it.startsWith("$key:", true) }?.substringAfter(":")?.trim()

    private fun friendlyName(server: String, usn: String, ip: String): String {
        val candidate = (server.ifBlank { usn }).take(48)
        return if (candidate.isBlank()) "UPnP-устройство $ip" else candidate
    }

    private suspend fun discoverMdns(): List<FoundDevice> = coroutineScope {
        val types = listOf(
            "_http._tcp.", "_https._tcp.", "_hap._tcp.",
            "_rtsp._tcp.", "_onvif._tcp.", "_camera._tcp.",
            "_hikvision._tcp.", "_dahua._tcp.",
            "_shelly._tcp.", "_tuya._tcp.", "_smartlife._tcp.",
            "_miio._tcp.", "_miot._tcp.", "_yeelight._tcp.",
            "_wled._tcp.", "_esphomelib._tcp.", "_arduino._tcp.",
            "_matter._tcp.", "_matterc._udp.",
            "_googlecast._tcp.", "_airplay._tcp.",
            "_ipp._tcp.", "_mqtt._tcp.", "_sonos._tcp.", "_home-assistant._tcp.",
            "_services._dns-sd._udp."
        )
        val all = mutableListOf<FoundDevice>()
        // Android limits the number of simultaneous NSD discovery sessions.
        // Query in small waves instead of launching every service type at once.
        for (group in types.chunked(3)) {
            val wave = group.map { type ->
                async { runCatching { discoverNsdType(type) }.getOrDefault(emptyList()) }
            }.awaitAll().flatten()
            all += wave
        }
        all.distinctBy { it.ip to it.name }
    }

    private suspend fun discoverNsdType(type: String): List<FoundDevice> {
        val manager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
        val output = ConcurrentHashMap<String, FoundDevice>()
        val flow = callbackFlow<Unit> {
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) {}
                override fun onServiceFound(service: NsdServiceInfo) {
                    val resolve = object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            val ip = serviceInfo.host?.hostAddress.orEmpty()
                            if (ip.isNotBlank() && route.contains(ip)) {
                                val kind = classify("${serviceInfo.serviceType} ${serviceInfo.serviceName}")
                                val candidate = FoundDevice(
                                    ip,
                                    serviceInfo.serviceName,
                                    kind,
                                    listOf(serviceInfo.port).filter { it in 1..65535 },
                                    "Обнаружено через mDNS / Bonjour · ${serviceInfo.serviceType}"
                                )
                                output.merge(ip, candidate) { old, newer ->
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
                        }
                    }
                    try { manager.resolveService(service, resolve) } catch (_: Exception) {}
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
        withTimeoutOrNull(1300) { flow.collect { _: Unit -> } }
        kotlinx.coroutines.delay(180)
        return output.values.toList()
    }

    private fun classify(value: String): String {
        KojimaProfiles.classify(value)?.let { return it }
        val s = value.lowercase()
        return when {
            "light" in s || "bulb" in s || "lamp" in s || "hue" in s || "wled" in s -> "Освещение / умная лампа"
            "plug" in s || "socket" in s || "outlet" in s -> "Умная розетка"
            "switch" in s || "relay" in s -> "Умный выключатель / реле"
            "camera" in s || "onvif" in s || "hikvision" in s || "dahua" in s || "reolink" in s || "axis" in s -> "Камера / видеоустройство"
            "cast" in s || "airplay" in s || "tv" in s || "sonos" in s -> "ТВ / медиаприставка"
            "shelly" in s || "esphome" in s || "tasmota" in s || "arduino" in s -> "Умное IoT-устройство"
            "hap" in s || "homekit" in s || "matter" in s || "tuya" in s || "smartlife" in s || "miio" in s -> "Умное IoT-устройство"
            else -> "Устройство локальной сети"
        }
    }
}
