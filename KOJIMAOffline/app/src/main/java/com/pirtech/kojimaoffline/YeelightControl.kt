package com.pirtech.kojimaoffline

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

/** Yeelight LAN control only for bulbs that answered the Yeelight discovery probe. */
class YeelightControl {
    suspend fun setPower(ip: String, on: Boolean): Result<Unit> {
        val state = if (on) "on" else "off"
        return send(ip, """{"id":1,"method":"set_power","params":["$state","smooth",300]}""")
    }

    suspend fun setBrightness(ip: String, value: Int): Result<Unit> {
        val safe = value.coerceIn(1, 100)
        return send(ip, """{"id":2,"method":"set_bright","params":[$safe,"smooth",300]}""")
    }

    private suspend fun send(ip: String, command: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, 55443), 1800)
                socket.soTimeout = 1800
                socket.getOutputStream().write((command + "\r\n").toByteArray(Charsets.UTF_8))
                socket.getOutputStream().flush()
            }
        }
    }
}
