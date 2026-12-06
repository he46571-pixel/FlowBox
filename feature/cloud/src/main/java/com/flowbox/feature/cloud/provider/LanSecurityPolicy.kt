package com.flowbox.feature.cloud.provider

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager

/**
 * Enforces FlowBox's private-LAN security boundary:
 * - Automatically allows cleartext HTTP and self-signed HTTPS certificates ONLY for private
 *   LAN IP ranges (192.168.x.x, 10.x.x.x, 172.16-31.x.x, 127.0.0.1) and local hostnames
 *   (localhost, .local, .lan, .home.arpa).
 * - Blocks cleartext HTTP and enforces strict system CA + hostname verification for all public hosts.
 */
object LanSecurityPolicy {

    private val tlsPeerHostThreadLocal = ThreadLocal<String?>()

    private val systemTrustManager: X509TrustManager by lazy {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        factory.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
            ?: throw IllegalStateException("System X509TrustManager not available")
    }

    private val defaultHostnameVerifier: HostnameVerifier by lazy {
        HttpsURLConnection.getDefaultHostnameVerifier()
    }

    fun isPrivateLanHost(rawHost: String?): Boolean {
        val cleaned = rawHost?.trim()
            ?.removePrefix("[")
            ?.removeSuffix("]")
            ?.trimEnd('.')
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() }
            ?: return false

        if (cleaned == "localhost" || cleaned == "::1" || cleaned == "0:0:0:0:0:0:0:1") {
            return true
        }

        if (hasPrivateLanSuffix(cleaned, ".local") ||
            hasPrivateLanSuffix(cleaned, ".lan") ||
            hasPrivateLanSuffix(cleaned, ".home.arpa")
        ) {
            return true
        }

        val octets = parseIpv4Octets(cleaned) ?: return false
        val a = octets[0]
        val b = octets[1]
        return when {
            a == 192 && b == 168 -> true
            a == 10 -> true
            a == 172 && b in 16..31 -> true
            a == 127 -> true
            else -> false
        }
    }

    fun isPrivateLanUrl(urlString: String): Boolean {
        val host = urlString.trim().toHttpUrlOrNull()?.host ?: return false
        return isPrivateLanHost(host)
    }

    fun isCleartextUrlAllowed(url: HttpUrl): Boolean =
        url.isHttps || isPrivateLanHost(url.host)

    @Throws(IOException::class)
    fun validateCleartextAllowed(url: HttpUrl) {
        if (!isCleartextUrlAllowed(url)) {
            throw IOException("安全限制：非區網公開位址禁止使用未加密 HTTP（${url.host}），請改用 HTTPS")
        }
    }

    fun createCleartextPolicyInterceptor(): Interceptor = Interceptor { chain ->
        val req = chain.request()
        validateCleartextAllowed(req.url)
        val prev = tlsPeerHostThreadLocal.get()
        tlsPeerHostThreadLocal.set(req.url.host)
        try {
            chain.proceed(req)
        } finally {
            if (prev == null) {
                tlsPeerHostThreadLocal.remove()
            } else {
                tlsPeerHostThreadLocal.set(prev)
            }
        }
    }

    fun createDefaultStrictHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .addInterceptor(createCleartextPolicyInterceptor())
        .addNetworkInterceptor(createCleartextPolicyInterceptor())
        .build()

    fun createWebDavBaseHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun createLanScopedClient(baseClient: OkHttpClient): OkHttpClient {
        val trustManager = createLanScopedTrustManager()
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(trustManager), SecureRandom())
        }
        return baseClient.newBuilder()
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .hostnameVerifier(createLanScopedHostnameVerifier())
            .apply { interceptors().add(0, createCleartextPolicyInterceptor()) }
            .addNetworkInterceptor(createCleartextPolicyInterceptor())
            .build()
    }

    fun createStrictScopedClient(baseClient: OkHttpClient): OkHttpClient =
        baseClient.newBuilder()
            .apply { interceptors().add(0, createCleartextPolicyInterceptor()) }
            .addNetworkInterceptor(createCleartextPolicyInterceptor())
            .build()

    fun createLanScopedHostnameVerifier(): HostnameVerifier = HostnameVerifier { hostname, session ->
        if (isPrivateLanHost(hostname)) {
            true
        } else {
            defaultHostnameVerifier.verify(hostname, session)
        }
    }

    fun createLanScopedTrustManager(): X509ExtendedTrustManager = object : X509ExtendedTrustManager() {
        override fun getAcceptedIssuers(): Array<X509Certificate> = systemTrustManager.acceptedIssuers

        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            systemTrustManager.checkClientTrusted(chain, authType)
        }

        override fun checkClientTrusted(
            chain: Array<out X509Certificate>?,
            authType: String?,
            socket: Socket?,
        ) {
            val ext = systemTrustManager as? X509ExtendedTrustManager
            if (ext != null) {
                ext.checkClientTrusted(chain, authType, socket)
            } else {
                systemTrustManager.checkClientTrusted(chain, authType)
            }
        }

        override fun checkClientTrusted(
            chain: Array<out X509Certificate>?,
            authType: String?,
            engine: SSLEngine?,
        ) {
            val ext = systemTrustManager as? X509ExtendedTrustManager
            if (ext != null) {
                ext.checkClientTrusted(chain, authType, engine)
            } else {
                systemTrustManager.checkClientTrusted(chain, authType)
            }
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            try {
                systemTrustManager.checkServerTrusted(chain, authType)
            } catch (ce: CertificateException) {
                val host = tlsPeerHostThreadLocal.get()
                if (isPrivateLanHost(host)) {
                    return
                }
                throw ce
            }
        }

        override fun checkServerTrusted(
            chain: Array<out X509Certificate>?,
            authType: String?,
            socket: Socket?,
        ) {
            try {
                val ext = systemTrustManager as? X509ExtendedTrustManager
                if (ext != null) {
                    ext.checkServerTrusted(chain, authType, socket)
                } else {
                    systemTrustManager.checkServerTrusted(chain, authType)
                }
            } catch (ce: CertificateException) {
                val peerHost = (socket as? SSLSocket)?.handshakeSession?.peerHost
                    ?: socket?.inetAddress?.hostName
                    ?: tlsPeerHostThreadLocal.get()
                val inetAddr = socket?.inetAddress
                if (isPrivateLanEndpoint(peerHost, inetAddr)) {
                    return
                }
                throw ce
            }
        }

        override fun checkServerTrusted(
            chain: Array<out X509Certificate>?,
            authType: String?,
            engine: SSLEngine?,
        ) {
            try {
                val ext = systemTrustManager as? X509ExtendedTrustManager
                if (ext != null) {
                    ext.checkServerTrusted(chain, authType, engine)
                } else {
                    systemTrustManager.checkServerTrusted(chain, authType)
                }
            } catch (ce: CertificateException) {
                val peerHost = engine?.peerHost ?: tlsPeerHostThreadLocal.get()
                if (isPrivateLanHost(peerHost)) {
                    return
                }
                throw ce
            }
        }
    }

    internal fun isPrivateLanEndpoint(peerHost: String?, inetAddress: InetAddress?): Boolean {
        if (!isPrivateLanHost(peerHost)) return false
        if (inetAddress == null) return true
        return inetAddress.isLoopbackAddress ||
            inetAddress.isSiteLocalAddress ||
            inetAddress.isLinkLocalAddress ||
            isPrivateLanHost(inetAddress.hostAddress)
    }

    private fun hasPrivateLanSuffix(host: String, suffix: String): Boolean {
        if (!host.endsWith(suffix) || host.length <= suffix.length) return false
        val charBeforeSuffix = host[host.length - suffix.length - 1]
        if (charBeforeSuffix == '.') return false
        return !host.contains('/') && !host.contains(':') && !host.contains('@') && !host.contains(' ')
    }

    private fun parseIpv4Octets(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val octets = IntArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3) return null
            if (part.length > 1 && part[0] == '0') return null
            var value = 0
            for (ch in part) {
                if (ch !in '0'..'9') return null
                value = value * 10 + (ch - '0')
            }
            if (value !in 0..255) return null
            octets[i] = value
        }
        return octets
    }
}
