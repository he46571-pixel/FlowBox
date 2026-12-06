package com.flowbox.feature.browser

import android.webkit.CookieManager
import com.flowbox.core.data.CookieRepository
import com.flowbox.core.data.RemoteCredentials
import com.flowbox.core.data.security.SecureCredentialStore
import com.flowbox.core.model.SiteCookieRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI
import java.util.Locale

data class CookieSyncResult(
    val domain: String,
    val synced: Boolean,
    val cookiePairCount: Int,
)

/**
 * Pure domain/cookie helpers with zero raw-cookie logging.
 */
object DomainCookieHelper {
    fun extractHost(urlOrDomain: String): String? {
        val raw = urlOrDomain.trim()
        if (raw.isBlank()) return null
        val host = if (raw.contains("://")) {
            runCatching { URI(raw).host }.getOrNull()
        } else {
            raw.substringBefore('/').substringBefore('?').substringBefore(':')
        }
        return host?.trim()?.lowercase(Locale.ROOT)?.removePrefix(".")?.takeIf { it.isNotBlank() }
    }

    fun normalizeSyncDomain(urlOrDomain: String): String? {
        val host = extractHost(urlOrDomain) ?: return null
        return host.removePrefix("www.").removePrefix("m.").takeIf { it.isNotBlank() } ?: host
    }

    fun domainMatches(currentUrlOrDomain: String, savedDomain: String): Boolean {
        val host = extractHost(currentUrlOrDomain) ?: return false
        val normalizedSaved = savedDomain.trim().lowercase(Locale.ROOT).removePrefix(".")
        if (normalizedSaved.isBlank()) return false
        return host == normalizedSaved ||
            host.endsWith(".$normalizedSaved") ||
            normalizedSaved.endsWith(".$host")
    }

    fun countCookiePairs(cookieHeader: String?): Int {
        if (cookieHeader.isNullOrBlank()) return 0
        return cookieHeader.split(';')
            .map { it.trim() }
            .count { it.contains('=') && it.substringBefore('=').isNotBlank() }
    }
}

/**
 * Bridges Android WebView CookieManager -> CookieRepository & SecureCredentialStore.
 * Never logs raw cookie values.
 */
class WebViewCookieSync(
    private val cookieRepository: CookieRepository,
    private val credentialStore: SecureCredentialStore,
    private val cookieReader: (String) -> String? = { url ->
        runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
    },
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    suspend fun syncCookiesForUrl(url: String): CookieSyncResult? = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        if (trimmed.contains(':') && !BrowserUrlFormatter.isAllowedWebViewUrl(trimmed)) {
            return@withContext null
        }
        val domain = DomainCookieHelper.normalizeSyncDomain(trimmed) ?: return@withContext null
        val rawCookie = cookieReader(url)?.trim()?.takeIf { it.isNotBlank() } ?: return@withContext CookieSyncResult(
            domain = domain,
            synced = false,
            cookiePairCount = 0,
        )
        val count = DomainCookieHelper.countCookiePairs(rawCookie)
        if (count == 0) {
            return@withContext CookieSyncResult(domain = domain, synced = false, cookiePairCount = 0)
        }

        val now = clock()
        cookieRepository.saveCookie(
            SiteCookieRecord(
                domain = domain,
                cookieString = rawCookie,
                updatedAtMillis = now,
            ),
        )
        credentialStore.save(
            accountId = "cookie_$domain",
            credentials = RemoteCredentials(
                accessToken = rawCookie,
                domain = domain,
            ),
        )
        CookieSyncResult(domain = domain, synced = true, cookiePairCount = count)
    }

    suspend fun resolveCookieHeaderForUrl(url: String): String? = withContext(Dispatchers.IO) {
        val domain = DomainCookieHelper.normalizeSyncDomain(url)
        val stored = domain?.let { cookieRepository.getCookieForDomain(it)?.cookieString }
        if (!stored.isNullOrBlank()) return@withContext stored
        cookieReader(url)?.trim()?.takeIf { it.isNotBlank() }
    }

    suspend fun importCookiesForUrl(
        url: String,
        rawInput: String,
        webViewInjector: ((targetUrl: String, cookiePair: String) -> Unit)? = { targetUrl, pair ->
            runCatching { CookieManager.getInstance().setCookie(targetUrl, pair) }
        },
    ): CookieSyncResult? = withContext(Dispatchers.IO) {
        val trimmedUrl = url.trim()
        if (trimmedUrl.contains(':') && !BrowserUrlFormatter.isAllowedWebViewUrl(trimmedUrl)) {
            return@withContext null
        }
        val domain = DomainCookieHelper.normalizeSyncDomain(trimmedUrl) ?: return@withContext null
        val pairs = parseCookieInputPairs(rawInput)
        if (pairs.isEmpty()) {
            return@withContext CookieSyncResult(domain = domain, synced = false, cookiePairCount = 0)
        }
        val header = pairs.entries.joinToString("; ") { (k, v) -> "$k=$v" }
        val now = clock()
        cookieRepository.saveCookie(
            SiteCookieRecord(
                domain = domain,
                cookieString = header,
                updatedAtMillis = now,
            ),
        )
        credentialStore.save(
            accountId = "cookie_$domain",
            credentials = RemoteCredentials(
                accessToken = header,
                domain = domain,
            ),
        )
        if (webViewInjector != null) {
            val injectTargets = buildList {
                add("https://$domain/")
                add("https://www.$domain/")
                if (domain == "youtube.com") {
                    add("https://m.youtube.com/")
                    add("https://music.youtube.com/")
                    add("https://accounts.youtube.com/")
                } else if (domain == "bilibili.com") {
                    add("https://m.bilibili.com/")
                }
            }.distinct()
            injectTargets.forEach { target ->
                pairs.forEach { (k, v) ->
                    webViewInjector(target, "$k=$v; Path=/; Secure")
                }
            }
            runCatching { CookieManager.getInstance().flush() }
        }
        CookieSyncResult(domain = domain, synced = true, cookiePairCount = pairs.size)
    }

    companion object {
        private val CONTROL_CHARS = Regex("[\r\n\t\u0000]")

        fun parseCookieInputPairs(rawInput: String): Map<String, String> {
            val result = LinkedHashMap<String, String>()
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty()) return result
            val lines = trimmed.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            val looksLikeNetscape = lines.any { it.startsWith("# Netscape", true) || it.count { c -> c == '\t' } >= 6 }
            if (looksLikeNetscape) {
                for (line in lines) {
                    if (line.startsWith("#")) continue
                    val cols = line.split('\t')
                    if (cols.size >= 7) {
                        val name = cols[5].trim().replace(CONTROL_CHARS, "")
                        val value = cols[6].trim().replace(CONTROL_CHARS, "")
                        if (name.isNotEmpty()) result[name] = value
                    }
                }
            }
            if (result.isEmpty()) {
                val normalized = trimmed.removePrefix("Cookie:").removePrefix("cookie:").trim()
                normalized.split(';').forEach { part ->
                    val seg = part.trim()
                    val eqIdx = seg.indexOf('=')
                    if (eqIdx > 0) {
                        val name = seg.substring(0, eqIdx).trim().replace(CONTROL_CHARS, "")
                        val value = seg.substring(eqIdx + 1).trim().replace(CONTROL_CHARS, "")
                        if (name.isNotEmpty()) result[name] = value
                    }
                }
            }
            return result
        }
    }
}
