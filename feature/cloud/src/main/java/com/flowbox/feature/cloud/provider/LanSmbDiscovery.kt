package com.flowbox.feature.cloud.provider

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

data class DiscoveredSmbHost(
    val host: String,
    val displayName: String,
    val port: Int = 445,
    val source: String,
)

class LanSmbDiscovery(context: Context) {

    private val appContext: Context = context.applicationContext

    suspend fun discoverHosts(timeoutMillis: Long = 2_500L): List<DiscoveredSmbHost> = withContext(Dispatchers.IO) {
        val boundedTimeout = timeoutMillis.coerceIn(MIN_TIMEOUT_MS, MAX_TIMEOUT_MS)
        val found = ConcurrentHashMap<String, DiscoveredSmbHost>()
        coroutineScope {
            val nsdJob = async { discoverViaNsd(found, boundedTimeout) }
            val subnetJob = async {
                withTimeoutOrNull(boundedTimeout + SUBNET_TIMEOUT_SLACK_MS) {
                    probeLocalSubnet(found)
                }
            }
            awaitAll(nsdJob, subnetJob)
        }
        found.values.sortedBy { it.host }
    }

    private suspend fun discoverViaNsd(
        found: ConcurrentHashMap<String, DiscoveredSmbHost>,
        timeoutMillis: Long,
    ) {
        val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = runCatching {
            wifiManager?.createMulticastLock("flowbox_smb_mdns")?.apply {
                setReferenceCounted(false)
            }
        }.getOrNull()

        val listener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
            override fun onDiscoveryStarted(serviceType: String?) = Unit
            override fun onDiscoveryStopped(serviceType: String?) = Unit
            override fun onServiceLost(serviceInfo: NsdServiceInfo?) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                runCatching {
                    @Suppress("DEPRECATION")
                    nsdManager.resolveService(
                        serviceInfo,
                        object : NsdManager.ResolveListener {
                            override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) = Unit
                            override fun onServiceResolved(resolved: NsdServiceInfo) {
                                @Suppress("DEPRECATION")
                                val hostAddr = resolved.host?.hostAddress ?: return
                                val port = if (resolved.port > 0) resolved.port else 445
                                val label = resolved.serviceName?.takeIf { it.isNotBlank() } ?: hostAddr
                                found[hostAddr] = DiscoveredSmbHost(
                                    host = hostAddr,
                                    displayName = label,
                                    port = port,
                                    source = "mDNS",
                                )
                            }
                        },
                    )
                }
            }
        }

        var discoveryStarted = false
        try {
            runCatching { multicastLock?.acquire() }
            withTimeoutOrNull(timeoutMillis) {
                runCatching {
                    nsdManager.discoverServices("_smb._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
                    discoveryStarted = true
                    delay(timeoutMillis)
                }
            }
        } finally {
            withContext(NonCancellable) {
                if (discoveryStarted) {
                    runCatching { nsdManager.stopServiceDiscovery(listener) }
                }
                runCatching {
                    if (multicastLock?.isHeld == true) {
                        multicastLock.release()
                    }
                }
            }
        }
    }

    private suspend fun probeLocalSubnet(
        found: ConcurrentHashMap<String, DiscoveredSmbHost>,
    ) = coroutineScope {
        val localIps = localIpv4Addresses()
        val prefixes = localIps.mapNotNull { ip ->
            val parts = ip.split('.')
            if (parts.size == 4) "${parts[0]}.${parts[1]}.${parts[2]}" else null
        }.distinct()

        for (prefix in prefixes) {
            val candidates = (1..254).map { "$prefix.$it" }.filterNot { it in localIps }
            candidates.chunked(32).forEach { batch ->
                batch.map { host ->
                    async {
                        if (isTcpPortOpen(host, 445, timeoutMs = 180)) {
                            val hostname = runCatching {
                                InetAddress.getByName(host).canonicalHostName
                            }.getOrNull()?.takeIf { it != host && it.isNotBlank() } ?: host
                            found.putIfAbsent(
                                host,
                                DiscoveredSmbHost(
                                    host = host,
                                    displayName = hostname,
                                    port = 445,
                                    source = "LAN 掃描",
                                ),
                            )
                        }
                    }
                }.awaitAll()
            }
        }
    }

    private fun localIpv4Addresses(): Set<String> {
        val result = mutableSetOf<String>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return result
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        addr.hostAddress?.let(result::add)
                    }
                }
            }
        }
        return result
    }

    private fun isTcpPortOpen(host: String, port: Int, timeoutMs: Int): Boolean =
        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        }.getOrDefault(false)

    companion object {
        private const val MIN_TIMEOUT_MS = 500L
        private const val MAX_TIMEOUT_MS = 10_000L
        private const val SUBNET_TIMEOUT_SLACK_MS = 2_000L
    }
}
