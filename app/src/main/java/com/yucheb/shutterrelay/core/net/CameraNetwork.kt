package com.yucheb.shutterrelay.core.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Network plumbing for a camera that either:
 *  - creates its own AP (no internet, so Android may prefer cellular), or
 *  - joins the phone's hotspot / a router (STA mode).
 *
 * We bind every camera socket to the Wi-Fi network explicitly instead of relying on
 * the default route. This is the single most important fix for "connection drops".
 */
class CameraNetwork(context: Context) {

    private val appContext = context.applicationContext
    private val cm = appContext.getSystemService(ConnectivityManager::class.java)
    private val wifiManager = appContext.getSystemService(WifiManager::class.java)

    fun wifiNetwork(): Network? {
        val networks = cm.allNetworks
        // Prefer a Wi-Fi network that is not a VPN; ignore cellular.
        return networks.firstOrNull { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@firstOrNull false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        }
    }

    fun isWifiConnected(): Boolean = wifiNetwork() != null

    fun currentSsid(): String? = runCatching {
        wifiManager.connectionInfo.ssid?.trim('"')
    }.getOrNull()?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }

    fun currentIp(): String? = wifiNetwork()?.let { localAddress(it)?.hostAddress }

    fun bind(socket: Socket, network: Network?) {
        if (network != null) {
            runCatching { network.bindSocket(socket) }
        }
    }

    /** Routes the whole process through the camera Wi-Fi; useful when per-socket bind is blocked by OEMs. */
    fun bindProcess(network: Network?) {
        runCatching { cm.bindProcessToNetwork(network) }
    }

    fun linkProperties(network: Network): LinkProperties? = cm.getLinkProperties(network)

    fun localAddress(network: Network): Inet4Address? =
        linkProperties(network)?.linkAddresses
            ?.mapNotNull { it.address as? Inet4Address }
            ?.firstOrNull { !it.isLoopbackAddress }

    fun gateway(network: Network): String? =
        linkProperties(network)?.routes
            ?.firstOrNull { it.isDefaultRoute }
            ?.gateway
            ?.hostAddress

    /**
     * Finds a host that accepts a TCP connection on port 15740.
     * Tries the gateway and common camera IPs first, then scans the local /24.
     */
    suspend fun discoverHost(network: Network, port: Int = 15740): String? = withContext(Dispatchers.IO) {
        val gateway = gateway(network)
        val local = localAddress(network)
        val common = buildList {
            if (gateway != null) add(gateway)
            add("192.168.1.1")
            add("192.168.0.1")
            add("10.0.0.1")
            if (local != null) {
                val prefix = local.hostAddress?.substringBeforeLast('.')
                if (prefix != null) {
                    add("$prefix.1")
                    add("$prefix.2")
                }
            }
        }.distinct()

        for (host in common) {
            if (probe(host, port)) return@withContext host
        }

        // Scan the local subnet in parallel; stop as soon as one camera answers.
        if (local != null) {
            val prefix = local.hostAddress?.substringBeforeLast('.') ?: return@withContext null
            val hosts = (1..254).map { "$prefix.$it" }.filter { it !in common }
            val found = coroutineScope {
                var result: String? = null
                for (chunk in hosts.chunked(32)) {
                    val hits = chunk.map { host -> async { if (probe(host, port)) host else null } }.awaitAll()
                    result = hits.firstOrNull { it != null }
                    if (result != null) break
                }
                result
            }
            if (found != null) return@withContext found
        }
        null
    }

    private fun probe(host: String, port: Int): Boolean = runCatching {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), 220)
        }
        true
    }.getOrDefault(false)

    /**
     * Common Android hotspot subnets. When the camera joins the phone's hotspot (STA mode)
     * there is no Wi-Fi [Network] object for the AP interface, so we probe the usual gateways.
     */
    fun hotspotCandidates(): List<String> = listOf(
        "192.168.43.1", "192.168.42.1", "192.168.137.1",
        "172.20.10.1", "192.168.49.1",
    )

    suspend fun discoverHotspotHost(): String? = withContext(Dispatchers.IO) {
        for (host in hotspotCandidates()) {
            if (probe(host, 15740)) return@withContext host
        }
        val prefixes = listOf("192.168.43", "192.168.42", "192.168.137", "172.20.10", "192.168.49")
        for (prefix in prefixes) {
            val hosts = (1..254).map { "$prefix.$it" }
            val found = coroutineScope {
                var result: String? = null
                for (chunk in hosts.chunked(32)) {
                    val hits = chunk.map { host -> async { if (probe(host, 15740)) host else null } }.awaitAll()
                    result = hits.firstOrNull { it != null }
                    if (result != null) break
                }
                result
            }
            if (found != null) return@withContext found
        }
        null
    }
}
