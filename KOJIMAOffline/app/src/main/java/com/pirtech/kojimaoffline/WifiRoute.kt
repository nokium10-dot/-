package com.pirtech.kojimaoffline

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Describes the phone's active Wi-Fi subnet.
 *
 * The app does not force-bind sockets to a selected Android Network. It uses
 * normal system routing; the user is expected to be connected to the home Wi-Fi.
 */
data class WifiRoute(
    val linkProperties: LinkProperties,
    val localAddress: Inet4Address,
    val prefixLength: Int
) {
    val localIp: String get() = localAddress.hostAddress ?: ""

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

    fun contains(ip: String): Boolean {
        val target = runCatching { InetAddress.getByName(ip) as? Inet4Address }.getOrNull() ?: return false
        val b = target.address
        val value = ((b[0].toInt() and 255) shl 24) or
            ((b[1].toInt() and 255) shl 16) or
            ((b[2].toInt() and 255) shl 8) or
            (b[3].toInt() and 255)
        return (value and mask) == networkInt
    }

    // Ordinary sockets use the system's active route; UDP is bound to the
    // local Wi-Fi address so local multicast/broadcast requests use that NIC.
    fun newTcpSocket(): Socket = Socket()

    fun newUdpSocket(port: Int = 0): DatagramSocket {
        val socket = DatagramSocket(null)
        try {
            socket.reuseAddress = true
            socket.broadcast = true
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
        val active = manager.activeNetwork ?: return null
        val capabilities = manager.getNetworkCapabilities(active) ?: return null
        if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return null

        val properties = manager.getLinkProperties(active) ?: return null
        val link = properties.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return null
        val address = link.address as Inet4Address
        if (link.prefixLength !in 8..30 || address.isAnyLocalAddress ||
            address.isLoopbackAddress || address.isLinkLocalAddress
        ) return null

        return WifiRoute(properties, address, link.prefixLength)
    }
}
