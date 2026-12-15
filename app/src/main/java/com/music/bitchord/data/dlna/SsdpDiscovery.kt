package com.music.bitchord.data.dlna

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException

/**
 * SSDP (UDP multicast 239.255.255.250:1900) discovery for DLNA/UPnP MediaRenderers
 * and LAN interface IPv4 resolution toward a target AVR.
 */
internal object SsdpDiscovery {
    private const val SSDP_ADDRESS = "239.255.255.250"
    private const val SSDP_PORT = 1900

    private val SEARCH_TARGETS = listOf(
        "urn:schemas-upnp-org:device:MediaRenderer:1",
        "urn:schemas-upnp-org:service:AVTransport:1",
        "ssdp:all"
    )

    /**
     * Broadcasts SSDP M-SEARCH probes and invokes [onLocationDiscovered] for each
     * unique `LOCATION` URL seen within [durationMs].
     */
    suspend fun discover(
        context: Context,
        durationMs: Long = 6_000L,
        onLocationDiscovered: (location: String, usn: String) -> Unit
    ) = withContext(Dispatchers.IO) {
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = runCatching {
            wifiManager?.createMulticastLock("hebigatradio-ssdp-lock")?.apply {
                setReferenceCounted(true)
                acquire()
            }
        }.getOrNull()

        var socket: DatagramSocket? = null
        try {
            val ssdpGroup = InetAddress.getByName(SSDP_ADDRESS)
            socket = DatagramSocket().apply {
                soTimeout = 1_500
            }

            for (target in SEARCH_TARGETS) {
                val mSearch = "M-SEARCH * HTTP/1.1\r\n" +
                    "HOST: $SSDP_ADDRESS:$SSDP_PORT\r\n" +
                    "MAN: \"ssdp:discover\"\r\n" +
                    "MX: 3\r\n" +
                    "ST: $target\r\n\r\n"
                val bytes = mSearch.toByteArray(Charsets.UTF_8)
                socket.send(DatagramPacket(bytes, bytes.size, ssdpGroup, SSDP_PORT))
            }

            val buffer = ByteArray(4096)
            val responsePacket = DatagramPacket(buffer, buffer.size)
            val discoveredLocations = mutableSetOf<String>()
            val deadline = System.currentTimeMillis() + durationMs

            while (currentCoroutineContext().isActive && System.currentTimeMillis() < deadline) {
                try {
                    socket.receive(responsePacket)
                    val text = String(responsePacket.data, 0, responsePacket.length, Charsets.UTF_8)
                    val location = extractHeader(text, "LOCATION")
                    val usn = extractHeader(text, "USN")
                    if (!location.isNullOrBlank() && discoveredLocations.add(location)) {
                        onLocationDiscovered(location, usn ?: location)
                    }
                } catch (_: SocketTimeoutException) {
                    // Continue waiting until deadline or cancellation.
                }
            }
        } catch (_: Exception) {
            // Socket closed or network unavailable.
        } finally {
            runCatching { socket?.close() }
            runCatching {
                if (multicastLock?.isHeld == true) {
                    multicastLock.release()
                }
            }
        }
    }

    /** Returns the phone's IPv4 address on the interface that routes to [host]. */
    fun localIpv4Toward(host: String): String? = try {
        DatagramSocket().use { s ->
            s.connect(InetAddress.getByName(host), SSDP_PORT)
            val addr = s.localAddress
            if (addr is Inet4Address && !addr.isAnyLocalAddress) addr.hostAddress else null
        }
    } catch (_: Exception) {
        null
    }

    internal fun extractHeader(response: String, name: String): String? {
        val lines = response.split("\r\n", "\n")
        for (line in lines) {
            val idx = line.indexOf(':')
            if (idx > 0 && line.substring(0, idx).trim().equals(name, ignoreCase = true)) {
                return line.substring(idx + 1).trim()
            }
        }
        return null
    }
}
