package com.pirtech.kojimaoffline

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Physical Wi-Fi route used by LAN discovery.
 *
 * It works whether VPN is enabled or disabled: the app searches Android's
 * available networks for the real Wi-Fi transport and binds each probe to it.
 * The system default network is not assumed to be Wi-Fi.
 */
data class WifiRoute(
    val network: Network,
    val linkProperties: LinkProperties,
    val localAddress: Inet4Address,
    val prefixLength: Int
) {
    val localIp: String get() = localAddress.hostAddress ?: ""
    val interfaceName: String get() = linkProperties.interfaceName.orEmpty()

    private val addressInt: Int by lazy {
        val b = localAddress.address
        ((b[0].toInt() and 255) shl 24) or
            ((b[1].toInt() and 255) shl 16) or
            ((b[2].toInt() and 255) shl 8) or
            (b[3].toInt() and 255)
    }
    private val mask: Int by lazy { -1 shl (32 - prefixLength) }
    private val networkInt: Int by lazy { addressInt and mask }
    private val broadcastInt: Int by lazy { networkInt or mask.inv() }

    val broadcastAddress: InetAddress
        get() = InetAddress.getByAddress(
            byteArrayOf(
                (broadcastInt ushr 24).toByte(),
                (broadcastInt ushr 16).toByte(),
                (broadcastInt ushr 8).toByte(),
                broadcastInt.toByte()
            )
        )

    val hostCount: Int get() = (broadcastInt.toLong() - networkInt.toLong() - 1L)
        .coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    fun contains(ip: String): Boolean {
        val target = runCatching { InetAddress.getByName(ip) as? Inet4Address }.getOrNull() ?: return false
        val b = target.address
        val value = ((b[0].toInt() and 255) shl 24) or
            ((b[1].toInt() and 255) shl 16) or
            ((b[2].toInt() and 255) shl 8) or
            (b[3].toInt() and 255)
        return (value and mask) == networkInt
    }

    /** Must be called before bind/connect. */
    fun bind(socket: DatagramSocket) {
        network.bindSocket(socket)
    }

    fun newTcpSocket(): Socket = network.socketFactory.createSocket()

    fun newUdpSocket(port: Int = 0): DatagramSocket {
        val socket = DatagramSocket(null)
        try {
            socket.reuseAddress = true
            socket.broadcast = true
            bind(socket)
            socket.bind(InetSocketAddress(localAddress, port))
            return socket
        } catch (e: Exception) {
            socket.close()
            throw e
        }
    }

    fun isOwnAddress(ip: String): Boolean = ip == localIp
}

object WifiRouteFinder {
    fun find(context: Context): WifiRoute? {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val active = manager.activeNetwork

        val candidates = manager.allNetworks.mapNotNull { network ->
            val caps = manager.getNetworkCapabilities(network) ?: return@mapNotNull null
            // A physical Wi-Fi route is selected in both VPN and non-VPN sessions.
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return@mapNotNull null

            val props = manager.getLinkProperties(network) ?: return@mapNotNull null
            val iface = props.interfaceName.orEmpty().lowercase()
            val looksLikeVpnInterface = iface.startsWith("tun") || iface.startsWith("tap") ||
                iface.startsWith("ppp") || iface.startsWith("ipsec")
            val looksLikeWifiInterface = iface.startsWith("wlan") || iface.startsWith("wifi") ||
                iface.startsWith("ap") || iface.contains("wlan")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && !looksLikeWifiInterface) {
                return@mapNotNull null
            }
            if (looksLikeVpnInterface) return@mapNotNull null

            val link = props.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return@mapNotNull null
            val address = link.address as Inet4Address
            // Private IPv4 LANs are usual, but do not assume the provider uses one of
            // the RFC1918 ranges. Reject only unusable/link-local addresses.
            if (link.prefixLength !in 8..30 || address.isAnyLocalAddress ||
                address.isLoopbackAddress || address.isLinkLocalAddress
            ) return@mapNotNull null

            val score = (if (network == active) 100 else 0) +
                (if (looksLikeWifiInterface) 40 else 0) +
                (if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)) 10 else 0) +
                (if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) 5 else 0)
            Triple(score, network, WifiRoute(network, props, address, link.prefixLength))
        }

        // Without VPN the Wi-Fi network is normally active. With VPN, the physical
        // Wi-Fi network remains in allNetworks and is selected by interface/transport.
        return candidates.maxByOrNull { it.first }?.third
    }
}
