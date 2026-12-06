package com.flowbox.feature.browser

import com.flowbox.core.data.BookmarkRepository
import com.flowbox.core.model.BrowserBookmark
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

object BrowserBookmarksDefaults {
    private val LEGACY_PRESET_IDS = setOf(
        "preset_youtube",
        "preset_bilibili",
        "preset_x",
        "preset_ig",
    )

    val DefaultBookmarks: List<BrowserBookmark> = listOf(
        BrowserBookmark(
            id = "preset_youtube",
            title = "YouTube",
            url = "https://m.youtube.com",
            iconLabel = "YT",
            createdAtMillis = 16_000L,
        ),
        BrowserBookmark(
            id = "preset_bilibili",
            title = "嗶哩嗶哩",
            url = "https://m.bilibili.com",
            iconLabel = "B站",
            createdAtMillis = 15_000L,
        ),
        BrowserBookmark(
            id = "preset_facebook",
            title = "Facebook",
            url = "https://m.facebook.com",
            iconLabel = "FB",
            createdAtMillis = 14_000L,
        ),
        BrowserBookmark(
            id = "preset_ig",
            title = "Instagram",
            url = "https://www.instagram.com",
            iconLabel = "IG",
            createdAtMillis = 13_000L,
        ),
        BrowserBookmark(
            id = "preset_threads",
            title = "Threads",
            url = "https://www.threads.net",
            iconLabel = "TH",
            createdAtMillis = 12_000L,
        ),
        BrowserBookmark(
            id = "preset_x",
            title = "X / Twitter",
            url = "https://x.com",
            iconLabel = "X",
            createdAtMillis = 11_000L,
        ),
        BrowserBookmark(
            id = "preset_yt_music",
            title = "YT Music",
            url = "https://music.youtube.com",
            iconLabel = "YM",
            createdAtMillis = 10_000L,
        ),
        BrowserBookmark(
            id = "preset_tiktok",
            title = "TikTok",
            url = "https://www.tiktok.com",
            iconLabel = "TT",
            createdAtMillis = 9_000L,
        ),
        BrowserBookmark(
            id = "preset_ani_gamer",
            title = "巴哈動畫瘋",
            url = "https://ani.gamer.com.tw",
            iconLabel = "瘋",
            createdAtMillis = 8_000L,
        ),
        BrowserBookmark(
            id = "preset_gamer",
            title = "巴哈姆特",
            url = "https://www.gamer.com.tw",
            iconLabel = "巴哈",
            createdAtMillis = 7_000L,
        ),
        BrowserBookmark(
            id = "preset_dcard",
            title = "Dcard",
            url = "https://www.dcard.tw",
            iconLabel = "DC",
            createdAtMillis = 6_000L,
        ),
        BrowserBookmark(
            id = "preset_ptt",
            title = "PTT 批踢踢",
            url = "https://www.ptt.cc/bbs/index.html",
            iconLabel = "PT",
            createdAtMillis = 5_000L,
        ),
        BrowserBookmark(
            id = "preset_twitch",
            title = "Twitch",
            url = "https://m.twitch.tv",
            iconLabel = "TW",
            createdAtMillis = 4_000L,
        ),
        BrowserBookmark(
            id = "preset_line_today",
            title = "LINE TODAY",
            url = "https://today.line.me/tw/v2/tab",
            iconLabel = "LN",
            createdAtMillis = 3_000L,
        ),
        BrowserBookmark(
            id = "preset_yahoo_tw",
            title = "Yahoo 奇摩",
            url = "https://tw.yahoo.com",
            iconLabel = "YH",
            createdAtMillis = 2_000L,
        ),
        BrowserBookmark(
            id = "preset_google",
            title = "Google",
            url = "https://www.google.com",
            iconLabel = "G",
            createdAtMillis = 1_000L,
        ),
    )

    private val DEFAULT_PRESET_IDS: Set<String> by lazy {
        DefaultBookmarks.map { it.id }.toSet()
    }

    fun orderWithYouTubeFirst(bookmarks: List<BrowserBookmark>): List<BrowserBookmark> {
        if (bookmarks.isEmpty()) return DefaultBookmarks
        val (youtubeItems, others) = bookmarks.partition {
            it.id == "preset_youtube" || BrowserUserAgentHelper.isYouTubeUrl(it.url)
        }
        return youtubeItems + others
    }

    fun partitionPlatformAndCustom(
        bookmarks: List<BrowserBookmark>,
    ): Pair<List<BrowserBookmark>, List<BrowserBookmark>> {
        if (bookmarks.isEmpty()) return DefaultBookmarks to emptyList()
        val (platforms, custom) = bookmarks.partition { it.id in DEFAULT_PRESET_IDS }
        val orderedPlatforms = orderWithYouTubeFirst(platforms.ifEmpty { DefaultBookmarks })
        return orderedPlatforms to custom
    }

    suspend fun seedIfEmpty(bookmarkRepository: BookmarkRepository, existing: List<BrowserBookmark>) {
        if (existing.isEmpty()) {
            DefaultBookmarks.forEach { bookmarkRepository.upsertBookmark(it) }
            return
        }
        val existingIds = existing.map { it.id }.toSet()
        // Automatically upgrade legacy 4-bookmark default installations with the full Taiwan preset set.
        if (existingIds.all { it in LEGACY_PRESET_IDS }) {
            DefaultBookmarks.forEach { preset ->
                if (preset.id !in existingIds) {
                    bookmarkRepository.upsertBookmark(preset)
                }
            }
        }
    }

    suspend fun restoreMissingDefaults(bookmarkRepository: BookmarkRepository, existing: List<BrowserBookmark>) {
        val existingIds = existing.map { it.id }.toSet()
        DefaultBookmarks.forEach { preset ->
            if (preset.id !in existingIds) {
                bookmarkRepository.upsertBookmark(preset)
            }
        }
    }
}

object BrowserUrlFormatter {
    private val ALLOWED_SCHEMES = setOf("http", "https")
    private val SCHEME_PREFIX_REGEX = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")
    private val HOST_LIKE_REGEX = Regex("^[A-Za-z0-9.-]+\\.[A-Za-z]{2,}(?::\\d{1,5})?(?:/.*)?$")
    private val EMBEDDED_URL_REGEX = Regex("""(https?://[A-Za-z0-9\-._~:/?#\[\]@!$&'()*+,;=%]+|magnet:\?xt=urn:[A-Za-z0-9\-._~:/?#\[\]@!$&'()*+,;=%]+)""", RegexOption.IGNORE_CASE)

    fun extractFirstUrlOrMagnet(rawText: String): String? {
        val trimmed = rawText.trim().replace(Regex("[\r\n\u0000]"), " ")
        return EMBEDDED_URL_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.trimEnd(',', ';', '.', ')', ']', '}')
    }

    fun isAllowedWebViewUrl(url: String?): Boolean {
        val trimmed = url?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.any { it == '\u0000' || it == '\r' || it == '\n' }) {
            return false
        }
        val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        if (scheme !in ALLOWED_SCHEMES) return false
        return !uri.host.isNullOrBlank()
    }

    fun normalizeInput(rawInput: String): String {
        val trimmed = rawInput.trim().replace(Regex("[\r\n\u0000]"), "")
        if (trimmed.isBlank()) return "https://m.youtube.com"
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return if (isAllowedWebViewUrl(trimmed)) trimmed else "https://m.youtube.com"
        }
        // Reject dangerous or non-HTTP(S) schemes (javascript:, file:, content:, data:, intent:, etc.)
        if (SCHEME_PREFIX_REGEX.containsMatchIn(trimmed)) {
            val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name())
            return "https://www.google.com/search?q=$encoded"
        }
        extractFirstUrlOrMagnet(trimmed)?.let { embedded ->
            if (isAllowedWebViewUrl(embedded)) return embedded
        }
        val looksLikeDomain = !trimmed.contains(' ') && HOST_LIKE_REGEX.matches(trimmed)
        return if (looksLikeDomain) {
            "https://$trimmed"
        } else {
            val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name())
            "https://www.google.com/search?q=$encoded"
        }
    }

    fun formatAddressLabel(url: String): String {
        val cleaned = url
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
        return cleaned.ifBlank { "輸入網址或搜尋" }
    }

    fun formatBookmarkId(url: String): String {
        val host = DomainCookieHelper.extractHost(url) ?: "site"
        return "bm_${host.lowercase(Locale.ROOT)}_${url.hashCode().toUInt()}"
    }
}
