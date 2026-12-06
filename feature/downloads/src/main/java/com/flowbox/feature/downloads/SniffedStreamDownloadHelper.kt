package com.flowbox.feature.downloads

import com.flowbox.core.model.SniffedMediaItem
import com.flowbox.core.model.SniffedMediaType
import java.net.URI
import java.util.Locale

internal object SniffedStreamDownloadHelper {
    private val sensitiveHeaderNames = setOf(
        "cookie",
        "set-cookie",
        "authorization",
        "proxy-authorization",
    )

    private val genericTitles = setOf(
        "playlist",
        "index",
        "master",
        "video",
        "stream",
        "manifest",
        "chunklist",
        "media",
    )

    fun rankStreamsForDownload(streams: List<SniffedMediaItem>): List<SniffedMediaItem> {
        if (streams.isEmpty()) return emptyList()
        val seen = LinkedHashSet<String>()
        val unique = streams.filter { item ->
            val trimmed = item.url.trim()
            trimmed.isNotBlank() && seen.add(trimmed)
        }
        return unique
            .mapIndexed { idx, item -> idx to item }
            .sortedWith(
                compareBy<Pair<Int, SniffedMediaItem>>(
                    { priorityOf(it.second.mediaType) },
                    { -(it.second.sizeBytes ?: 0L) },
                    { it.first },
                ),
            )
            .map { it.second }
    }

    private fun priorityOf(type: SniffedMediaType): Int = when (type) {
        SniffedMediaType.HLS_M3U8 -> 0
        SniffedMediaType.MP4 -> 1
        SniffedMediaType.DASH_MPD -> 2
        SniffedMediaType.AUDIO -> 3
        SniffedMediaType.OTHER -> 4
    }

    fun buildStreamHeaders(
        item: SniffedMediaItem?,
        pageUrl: String,
        baseHeaders: Map<String, String> = emptyMap(),
    ): Map<String, String> {
        val merged = LinkedHashMap<String, String>()
        fun putSanitized(key: String, value: String) {
            val trimmedKey = key.trim()
            val lowerKey = trimmedKey.lowercase(Locale.ROOT)
            if (trimmedKey.isEmpty() || lowerKey in sensitiveHeaderNames) return
            val pair = DownloadSecuritySanitizer.sanitizeHeaderPair(trimmedKey, value) ?: return
            // Replace case-insensitively to prevent duplicate Referer / User-Agent keys.
            val existingKey = merged.keys.firstOrNull { it.equals(pair.first, ignoreCase = true) }
            if (existingKey != null) merged.remove(existingKey)
            merged[pair.first] = pair.second
        }

        baseHeaders.forEach { (k, v) -> putSanitized(k, v) }
        item?.headers?.forEach { (k, v) -> putSanitized(k, v) }

        val hasReferer = merged.keys.any { it.equals("Referer", ignoreCase = true) }
        if (!hasReferer) {
            val candidateRef = item?.pageUrl?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
                ?: pageUrl.trim().takeIf { it.startsWith("http", ignoreCase = true) }
            if (candidateRef != null) {
                putSanitized("Referer", candidateRef)
            }
        }
        return merged
    }

    fun isGenericStreamTitle(rawTitle: String?, url: String): Boolean {
        val title = rawTitle?.trim().orEmpty()
        if (title.isBlank()) return true
        val stem = title.substringBeforeLast('.').trim().lowercase(Locale.ROOT)
        if (stem in genericTitles) return true
        val inferred = SourceClassifier.inferTitleFromUrl(url).trim()
        return title.equals(inferred, ignoreCase = true) &&
            (title.endsWith(".m3u8", ignoreCase = true) || title.endsWith(".mpd", ignoreCase = true))
    }

    fun sanitizeAnalyzeError(
        rawError: String?,
        hasSniffedFallback: Boolean,
    ): String? {
        val trimmed = rawError?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val lower = trimmed.lowercase(Locale.ROOT)

        if ("cloudflare" in lower ||
            "anti-bot" in lower ||
            "impersonat" in lower ||
            "http error 403" in lower ||
            "403 forbidden" in lower
        ) {
            return if (hasSniffedFallback) {
                "網頁受防護（HTTP 403），已自動改用瀏覽器偵測到的影音串流"
            } else {
                "此網頁受防護（HTTP 403）且尚未抓到串流；請先在瀏覽器播放影片後再點下載"
            }
        }

        if ("unsupported url" in lower ||
            "no video formats" in lower ||
            "unable to download webpage" in lower ||
            "connection reset" in lower
        ) {
            return if (hasSniffedFallback) {
                "原網頁無法直接解析清單，已自動切換為瀏覽器偵測的影音串流"
            } else {
                "網頁尚未提供直連清單；請先在瀏覽器播放影片讓嗅探器捕捉串流"
            }
        }

        val cleaned = trimmed
            .lineSequence()
            .map { it.trim() }
            .firstOrNull { line ->
                line.isNotEmpty() &&
                    !line.contains("--extractor-args", ignoreCase = true) &&
                    !line.contains("impersonat", ignoreCase = true) &&
                    !line.contains("github.com/yt-dlp", ignoreCase = true)
            }
            ?: "解析未完整，仍可使用下方預設或偵測串流嘗試下載"

        return if (cleaned.length > 120) "${cleaned.take(117)}..." else cleaned
    }

    fun formatStreamChipLabel(index: Int, item: SniffedMediaItem): String {
        val kind = when (item.mediaType) {
            SniffedMediaType.HLS_M3U8 -> "HLS M3U8"
            SniffedMediaType.DASH_MPD -> "DASH MPD"
            SniffedMediaType.MP4 -> "MP4"
            SniffedMediaType.AUDIO -> "音訊"
            SniffedMediaType.OTHER -> "串流"
        }
        val sizePart = item.sizeBytes?.takeIf { it > 0L }?.let { " · ${SourceClassifier.formatBytes(it)}" }.orEmpty()
        val hostOrLeaf = runCatching {
            val uri = URI(item.url)
            val leaf = uri.path?.substringAfterLast('/')?.takeIf { it.isNotBlank() && it.length <= 18 }
            leaf ?: uri.host?.removePrefix("www.")
        }.getOrNull()
        val hint = hostOrLeaf?.let { " ($it)" }.orEmpty()
        return "#${index + 1} $kind$sizePart$hint"
    }
}
