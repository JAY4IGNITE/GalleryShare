package com.galleryshare.app.core.discovery

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pManager
import com.galleryshare.app.model.ConnectionMode
import com.galleryshare.app.model.PeerDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.NetworkInterface

data class DiscoveryDiagnostics(
    val wifiConnected: Boolean = false,
    val hotspotLikelyActive: Boolean = false,
    val hotspotGatewayHint: String? = null,
    val wifiDirectSupported: Boolean = false,
    val wifiDirectNote: String = "Wi-Fi Direct between Android and Windows may require hotspot fallback.",
    val mDnsActive: Boolean = false,
)

class NetworkDiscoveryManager(private val context: Context) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private var multicastLock: WifiManager.MulticastLock? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    private val _peers = MutableStateFlow<List<PeerDevice>>(emptyList())
    val peers: StateFlow<List<PeerDevice>> = _peers.asStateFlow()

    private val _diagnostics = MutableStateFlow(DiscoveryDiagnostics())
    val diagnostics: StateFlow<DiscoveryDiagnostics> = _diagnostics.asStateFlow()

    private val discoveredMap = LinkedHashMap<String, PeerDevice>()

    fun refreshDiagnostics() {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNet = cm?.activeNetwork
        val caps = if (activeNet != null) cm.getNetworkCapabilities(activeNet) else null
        val wifiConnected = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true

        var hotspotHint: String? = null
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address) {
                        val ip = addr.hostAddress ?: ""
                        if (ip.startsWith("192.168.137.")) {
                            hotspotHint = "192.168.137.1"
                        } else if (ip.startsWith("192.168.43.") || iface.name.contains("ap", ignoreCase = true)) {
                            hotspotHint = ip
                        }
                    }
                }
            }
        }

        val p2pManager = context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
        _diagnostics.value = _diagnostics.value.copy(
            wifiConnected = wifiConnected,
            hotspotLikelyActive = hotspotHint != null,
            hotspotGatewayHint = hotspotHint,
            wifiDirectSupported = p2pManager != null,
        )
    }

    fun startDiscovery() {
        refreshDiagnostics()
        if (discoveryListener != null || nsdManager == null) return
        runCatching {
            multicastLock = wifiManager?.createMulticastLock("GalleryShareMdns")?.apply {
                setReferenceCounted(true)
                acquire()
            }
        }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {
                _diagnostics.value = _diagnostics.value.copy(mDnsActive = true)
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!serviceInfo.serviceType.contains("_gallerysync")) return
                resolvePeer(serviceInfo)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                synchronized(discoveredMap) {
                    val toRemove = discoveredMap.values.filter { it.displayName == serviceInfo.serviceName }.map { it.deviceId }
                    toRemove.forEach { discoveredMap.remove(it) }
                    _peers.value = discoveredMap.values.toList()
                }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                _diagnostics.value = _diagnostics.value.copy(mDnsActive = false)
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _diagnostics.value = _diagnostics.value.copy(mDnsActive = false)
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        discoveryListener = listener
        runCatching {
            nsdManager?.discoverServices("_gallerysync._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    @Suppress("DEPRECATION")
    private fun resolvePeer(serviceInfo: NsdServiceInfo) {
        nsdManager?.resolveService(
            serviceInfo,
            object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    val host = resolved.host?.hostAddress ?: return
                    val attrs = resolved.attributes
                    fun attr(key: String, fallback: String = ""): String =
                        attrs[key]?.toString(Charsets.UTF_8) ?: fallback

                    val devId = attr("id", resolved.serviceName)
                    val peer = PeerDevice(
                        deviceId = devId,
                        displayName = attr("name", resolved.serviceName),
                        platform = attr("platform", "windows"),
                        host = host,
                        httpPort = attr("http", "8765").toIntOrNull() ?: 8765,
                        tcpPort = attr("tcp", resolved.port.toString()).toIntOrNull() ?: 8766,
                        connectionMethod = if (host.startsWith("192.168.137.") || host.startsWith("192.168.43.")) {
                            "Hotspot"
                        } else {
                            "Wi-Fi mDNS"
                        },
                    )
                    synchronized(discoveredMap) {
                        discoveredMap[devId] = peer
                        _peers.value = discoveredMap.values.toList()
                    }
                }
            },
        )
    }

    fun stopDiscovery() {
        discoveryListener?.let { listener ->
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
        discoveryListener = null
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
        multicastLock = null
        _diagnostics.value = _diagnostics.value.copy(mDnsActive = false)
    }

    companion object {
        fun isUrlPermittedForMode(url: String, mode: ConnectionMode): Boolean {
            val lower = url.trim().lowercase()
            if (mode == ConnectionMode.OFFLINE_DIRECT) {
                val isPrivateIp = lower.startsWith("http://192.168.") ||
                    lower.startsWith("http://10.") ||
                    lower.startsWith("http://172.") ||
                    lower.startsWith("http://127.0.0.1")
                return isPrivateIp && !lower.contains("trycloudflare.com")
            }
            return lower.startsWith("http://") || lower.startsWith("https://")
        }
    }
}
