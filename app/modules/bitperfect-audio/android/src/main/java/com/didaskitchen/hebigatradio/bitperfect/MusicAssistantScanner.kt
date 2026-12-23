package com.didaskitchen.hebigatradio.bitperfect

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URL
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Discovers Music Assistant servers on the local Wi-Fi network using both
 * Android NSD/mDNS (`_mass._tcp.`) and a fast parallel LAN subnet probe on
 * Music Assistant's default port 8095 (`/info`).
 */
internal object MusicAssistantScanner {
    private const val TAG = "MusicAssistantScan"
    private const val MA_SERVICE_TYPE = "_mass._tcp."
    private const val MA_DEFAULT_PORT = 8095

    fun scanServers(context: Context): List<Map<String, Any?>> {
        val found = Collections.synchronizedMap(LinkedHashMap<String, Map<String, Any?>>())
        val nsdLatch = CountDownLatch(1)

        // 1. mDNS / NSD discovery for `_mass._tcp.`
        val nsdManager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
        var discoveryListener: NsdManager.DiscoveryListener? = null
        if (nsdManager != null) {
            try {
                val listener = object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(regType: String) {}
                    override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                        runCatching {
                            @Suppress("DEPRECATION")
                            nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                                override fun onResolveFailed(si: NsdServiceInfo, errorCode: Int) {}
                                override fun onServiceResolved(resolved: NsdServiceInfo) {
                                    @Suppress("DEPRECATION")
                                    val host = resolved.host?.hostAddress ?: return
                                    val port = if (resolved.port > 0) resolved.port else MA_DEFAULT_PORT
                                    val url = "http://$host:$port"
                                    val name = resolved.serviceName?.takeIf { it.isNotBlank() } ?: "Music Assistant"
                                    found[url] = mapOf(
                                        "name" to name,
                                        "url" to url,
                                        "host" to host,
                                        "port" to port
                                    )
                                }
                            })
                        }
                    }

                    override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
                    override fun onDiscoveryStopped(serviceType: String) {}
                    override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                        nsdLatch.countDown()
                    }
                    override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                }
                discoveryListener = listener
                nsdManager.discoverServices(MA_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            } catch (e: Exception) {
                Log.d(TAG, "NSD start skipped: ${e.message}")
            }
        }

        // 2. Parallel LAN /24 subnet scan on port 8095 (fast TCP connect + /info check)
        val localIp = findLocalWifiIpv4()
        if (localIp != null) {
            val prefix = localIp.substringBeforeLast('.')
            val pool = Executors.newFixedThreadPool(32)
            try {
                for (lastOctet in 1..254) {
                    val host = "$prefix.$lastOctet"
                    pool.submit {
                        if (isPortOpen(host, MA_DEFAULT_PORT, 350)) {
                            val url = "http://$host:$MA_DEFAULT_PORT"
                            val serverName = probeMusicAssistantName(url)
                            if (serverName != null) {
                                found.putIfAbsent(
                                    url,
                                    mapOf(
                                        "name" to serverName,
                                        "url" to url,
                                        "host" to host,
                                        "port" to MA_DEFAULT_PORT
                                    )
                                )
                            }
                        }
                    }
                }
                pool.shutdown()
                pool.awaitTermination(4, TimeUnit.SECONDS)
            } catch (_: Exception) {
                pool.shutdownNow()
            }
        } else {
            runCatching { nsdLatch.await(2500, TimeUnit.MILLISECONDS) }
        }

        // Stop NSD discovery cleanly
        if (nsdManager != null && discoveryListener != null) {
            runCatching { nsdManager.stopServiceDiscovery(discoveryListener) }
        }

        return synchronized(found) { found.values.toList() }
    }

    private fun isPortOpen(host: String, port: Int, timeoutMs: Int): Boolean = try {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), timeoutMs)
            true
        }
    } catch (_: Exception) {
        false
    }

    private fun probeMusicAssistantName(baseUrl: String): String? {
        // Music Assistant exposes GET /info returning JSON with server_id/server_version/base_url
        val conn = runCatching { URL("$baseUrl/info").openConnection() as HttpURLConnection }.getOrNull()
            ?: return null
        return try {
            conn.connectTimeout = 900
            conn.readTimeout = 900
            conn.requestMethod = "GET"
            val code = conn.responseCode
            if (code in 200..299) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                if (body.contains("server_version") || body.contains("music_assistant") || body.contains("schema_version")) {
                    val ver = Regex("\"server_version\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.getOrNull(1)
                    if (!ver.isNullOrBlank()) "Music Assistant ($ver)" else "Music Assistant"
                } else {
                    "Music Assistant"
                }
            } else if (code == 401 || code == 403) {
                "Music Assistant (Auth Required)"
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun findLocalWifiIpv4(): String? {
        return try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            var fallback: String? = null
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        val ip = addr.hostAddress
                        if (iface.name.startsWith("wlan") || iface.name.startsWith("eth")) return ip
                        if (fallback == null) fallback = ip
                    }
                }
            }
            fallback
        } catch (_: Exception) {
            null
        }
    }
}
