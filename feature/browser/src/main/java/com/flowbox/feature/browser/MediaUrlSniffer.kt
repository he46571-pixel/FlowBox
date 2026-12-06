package com.flowbox.feature.browser

import com.flowbox.core.model.SniffedMediaItem
import com.flowbox.core.model.SniffedMediaType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.net.URI
import java.util.Locale

data class SniffedMediaCandidate(
    val url: String,
    val title: String,
    val mimeType: String?,
    val mediaType: SniffedMediaType,
    val sizeBytes: Long? = null,
    val pageUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
)

/**
 * Pure Kotlin media URL & MIME sniffer with ad/segment filtering and per-page deduplication.
 * Safe to invoke from WebView's background `shouldInterceptRequest` thread.
 */
class MediaUrlSniffer(
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val lock = Any()
    private val seenKeys = LinkedHashSet<String>()
    private val items = mutableListOf<SniffedMediaItem>()
    private var activePageKey: String? = null

    private val _detectedItems = MutableStateFlow<List<SniffedMediaItem>>(emptyList())
    val detectedItems: StateFlow<List<SniffedMediaItem>> = _detectedItems.asStateFlow()

    fun resetForPage(pageUrl: String?) {
        val nextKey = normalizePageKey(pageUrl)
        synchronized(lock) {
            if (nextKey != null && nextKey == activePageKey) return
            activePageKey = nextKey
            seenKeys.clear()
            items.clear()
            _detectedItems.value = emptyList()
        }
    }

    fun clear() {
        synchronized(lock) {
            seenKeys.clear()
            items.clear()
            _detectedItems.value = emptyList()
        }
    }

    fun inspectRequest(
        url: String,
        requestHeaders: Map<String, String> = emptyMap(),
        mimeHint: String? = null,
        pageUrl: String? = null,
        sizeBytes: Long? = null,
    ): SniffedMediaItem? {
        val candidate = evaluateCandidate(
            url = url,
            requestHeaders = requestHeaders,
            mimeHint = mimeHint,
            pageUrl = pageUrl,
            sizeBytes = sizeBytes,
        ) ?: return null

        val dedupKey = canonicalDedupKey(candidate.url)
        synchronized(lock) {
            if (!seenKeys.add(dedupKey)) return null
            val item = SniffedMediaItem(
                id = "sniff_${dedupKey.hashCode().toUInt()}_${items.size}",
                url = candidate.url,
                title = candidate.title,
                mimeType = candidate.mimeType,
                mediaType = candidate.mediaType,
                sizeBytes = candidate.sizeBytes,
                pageUrl = candidate.pageUrl,
                headers = candidate.headers,
                detectedAtMillis = clock(),
            )
            items.add(0, item)
            _detectedItems.value = items.toList()
            return item
        }
    }

    companion object {
        private val SUPPORTED_EXTENSIONS = setOf(
            "m3u8", "mpd", "mp4", "webm", "mkv", "mov", "flv", "m4v", "avi",
            "m4a", "mp3", "aac", "flac", "opus", "ogg",
        )

        private val IGNORED_EXTENSIONS = setOf(
            "ts", "m4s", "aac", "vtt", "srt", "ass",
            "js", "mjs", "css", "map",
            "png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "bmp", "avif",
            "woff", "woff2", "ttf", "otf", "eot",
            "html", "htm", "json", "xml", "txt",
        )

        private val AD_AND_TRACKER_PATTERNS = listOf(
            Regex("""(^|[./_-])(doubleclick|googlesyndication|googleadservices|adservice|adserver|adsystem)([./_-]|$)""", RegexOption.IGNORE_CASE),
            Regex("""(^|[/?&_=-])(ads|adx|adunit|ad_break|preroll|midroll|postroll|telemetry|analytics|tracking|beacon|pixel|metrics)([/?&_=-]|$)""", RegexOption.IGNORE_CASE),
            Regex("""(^|[/?_-])(1x1|blank|empty|spacer|ping)\.(mp4|webm|m4a|mp3|gif|png)""", RegexOption.IGNORE_CASE),
        )

        private val SEGMENT_FILENAME_PATTERNS = listOf(
            Regex("""^(init|segment|seg|chunk|frag|fragment)[-_]?\d*\.mp4$""", RegexOption.IGNORE_CASE),
            Regex(""".*[-_](seg|chunk|frag|part)\d+\.(mp4|webm|m4a)$""", RegexOption.IGNORE_CASE),
            Regex("""^range-\d+-\d+.*""", RegexOption.IGNORE_CASE),
        )

        private val QUERY_FORMAT_HINTS = listOf(
            "mime=", "format=", "ext=", "type=", "content_type=", "media=",
        )

        private val SAFE_FORWARD_HEADERS = setOf(
            "referer", "origin", "user-agent", "accept",
        )

        fun evaluateCandidate(
            url: String,
            requestHeaders: Map<String, String> = emptyMap(),
            mimeHint: String? = null,
            pageUrl: String? = null,
            sizeBytes: Long? = null,
        ): SniffedMediaCandidate? {
            val trimmed = url.trim()
            if (!trimmed.startsWith("http://", ignoreCase = true) &&
                !trimmed.startsWith("https://", ignoreCase = true)
            ) {
                return null
            }

            if (sizeBytes != null && sizeBytes in 1L until 16_384L) {
                // Skip tiny tracking / range probe blobs (<16 KB) when size is known.
                return null
            }

            val parsed = runCatching { URI(trimmed) }.getOrNull() ?: return null
            val host = parsed.host?.lowercase(Locale.ROOT).orEmpty()
            val path = parsed.path?.lowercase(Locale.ROOT).orEmpty()
            val query = parsed.rawQuery?.lowercase(Locale.ROOT).orEmpty()
            val fileName = path.substringAfterLast('/', "")
            val ext = fileName.substringAfterLast('.', "").takeIf { fileName.contains('.') }.orEmpty()

            if (ext in IGNORED_EXTENSIONS) return null
            if (AD_AND_TRACKER_PATTERNS.any { it.containsMatchIn(trimmed) || it.containsMatchIn(host) }) {
                return null
            }
            if (SEGMENT_FILENAME_PATTERNS.any { it.matches(fileName) }) {
                return null
            }
            if (query.contains("bytestart=") || query.contains("bytestart=") || query.contains("sq=")) {
                // DASH/HLS byte-range segment URL (common on YouTube/Bilibili/CDN chunk requests)
                return null
            }

            val normalizedMime = mimeHint?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
            val detectedType = classifyMediaType(ext = ext, query = query, mime = normalizedMime) ?: return null

            val resolvedTitle = deriveTitle(fileName = fileName, host = host, mediaType = detectedType)
            val safeHeaders = requestHeaders
                .filterKeys { it.lowercase(Locale.ROOT) in SAFE_FORWARD_HEADERS }

            return SniffedMediaCandidate(
                url = trimmed,
                title = resolvedTitle,
                mimeType = normalizedMime ?: defaultMimeFor(detectedType, ext),
                mediaType = detectedType,
                sizeBytes = sizeBytes,
                pageUrl = pageUrl,
                headers = safeHeaders,
            )
        }

        internal fun classifyMediaType(
            ext: String,
            query: String,
            mime: String?,
        ): SniffedMediaType? {
            if (ext in SUPPORTED_EXTENSIONS) {
                return when (ext) {
                    "m3u8" -> SniffedMediaType.HLS_M3U8
                    "mpd" -> SniffedMediaType.DASH_MPD
                    "mp4", "webm", "mkv", "mov", "flv", "m4v", "avi" -> SniffedMediaType.MP4
                    "m4a", "mp3", "aac", "flac", "opus", "ogg" -> SniffedMediaType.AUDIO
                    else -> SniffedMediaType.OTHER
                }
            }

            if (mime != null) {
                when {
                    mime == "application/vnd.apple.mpegurl" ||
                        mime == "application/x-mpegurl" ||
                        mime == "audio/mpegurl" ||
                        mime == "audio/x-mpegurl" -> return SniffedMediaType.HLS_M3U8
                    mime == "application/dash+xml" -> return SniffedMediaType.DASH_MPD
                    mime.startsWith("video/") -> return SniffedMediaType.MP4
                    mime.startsWith("audio/") -> return SniffedMediaType.AUDIO
                }
            }

            val decodedQuery = query
                .replace("%2f", "/")
                .replace("%2F", "/")
            if (QUERY_FORMAT_HINTS.any { decodedQuery.contains(it) }) {
                when {
                    decodedQuery.contains("m3u8") || decodedQuery.contains("mpegurl") ->
                        return SniffedMediaType.HLS_M3U8
                    decodedQuery.contains(".mpd") || decodedQuery.contains("dash+xml") || decodedQuery.contains("format=mpd") ->
                        return SniffedMediaType.DASH_MPD
                    decodedQuery.contains("video/mp4") || decodedQuery.contains("video/webm") || decodedQuery.contains("format=mp4") ->
                        return SniffedMediaType.MP4
                    decodedQuery.contains("audio/mp4") || decodedQuery.contains("audio/mpeg") || decodedQuery.contains("format=mp3") || decodedQuery.contains("format=m4a") ->
                        return SniffedMediaType.AUDIO
                }
            }

            return null
        }

        private fun deriveTitle(
            fileName: String,
            host: String,
            mediaType: SniffedMediaType,
        ): String {
            if (fileName.isNotBlank() && fileName.length <= 72) {
                return fileName
            }
            val typeLabel = when (mediaType) {
                SniffedMediaType.HLS_M3U8 -> "HLS 串流 (m3u8)"
                SniffedMediaType.DASH_MPD -> "DASH 串流 (mpd)"
                SniffedMediaType.MP4 -> "MP4 影片"
                SniffedMediaType.AUDIO -> "音訊檔案"
                SniffedMediaType.OTHER -> "影音串流"
            }
            return if (host.isNotBlank()) "$host · $typeLabel" else typeLabel
        }

        private fun defaultMimeFor(type: SniffedMediaType, ext: String): String = when (type) {
            SniffedMediaType.HLS_M3U8 -> "application/vnd.apple.mpegurl"
            SniffedMediaType.DASH_MPD -> "application/dash+xml"
            SniffedMediaType.MP4 -> if (ext == "webm") "video/webm" else "video/mp4"
            SniffedMediaType.AUDIO -> if (ext == "mp3") "audio/mpeg" else "audio/mp4"
            SniffedMediaType.OTHER -> "application/octet-stream"
        }

        internal fun canonicalDedupKey(url: String): String {
            val parsed = runCatching { URI(url) }.getOrNull() ?: return url.substringBefore('#')
            val cleanQuery = parsed.rawQuery
                ?.split('&')
                ?.filterNot { param ->
                    val name = param.substringBefore('=').lowercase(Locale.ROOT)
                    name.startsWith("utm_") || name == "t" || name == "_" || name == "rnd" || name == "cb"
                }
                ?.joinToString("&")
                ?.takeIf { it.isNotBlank() }
            return buildString {
                append(parsed.scheme?.lowercase(Locale.ROOT) ?: "https")
                append("://")
                append(parsed.host?.lowercase(Locale.ROOT).orEmpty())
                if (parsed.port != -1) append(":").append(parsed.port)
                append(parsed.rawPath.orEmpty())
                if (cleanQuery != null) append("?").append(cleanQuery)
            }
        }

        private fun normalizePageKey(pageUrl: String?): String? {
            val trimmed = pageUrl?.trim()?.takeIf { it.isNotBlank() } ?: return null
            return trimmed.substringBefore('#')
        }
    }
}
