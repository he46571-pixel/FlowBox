package com.flowbox.app

import android.content.Intent
import com.flowbox.core.model.PlaybackSourceType
import java.util.Locale

data class IncomingPlaybackPayload(
    val uri: String,
    val title: String,
    val mimeType: String?,
    val sourceType: PlaybackSourceType,
)

/**
 * Pure Kotlin helper to extract shareable download URLs, magnet links, torrent paths,
 * or incoming media playback targets from Android Share Sheet (`ACTION_SEND`) and `ACTION_VIEW` intents.
 */
object ShareIntentParser {
    private val MAGNET_REGEX = Regex("""magnet:\?[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val HTTP_URL_REGEX = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val PLAYABLE_MEDIA_EXTENSIONS = setOf(
        "mkv", "mp4", "m4v", "m2ts", "mts", "ts", "avi", "mov", "flv", "wmv", "webm",
        "3gp", "iso", "bdmv", "mpls", "m3u8", "mp3", "m4a", "flac", "aac", "wav", "ogg", "opus",
    )

    fun extractFromSharedText(rawText: String?): String? {
        val text = rawText?.trim().orEmpty()
        if (text.isEmpty()) return null

        MAGNET_REGEX.find(text)?.value?.let { return trimTrailingPunctuation(it) }
        HTTP_URL_REGEX.find(text)?.value?.let { return trimTrailingPunctuation(it) }

        if (text.startsWith("magnet:", ignoreCase = true) ||
            text.startsWith("http://", ignoreCase = true) ||
            text.startsWith("https://", ignoreCase = true) ||
            text.endsWith(".torrent", ignoreCase = true)
        ) {
            return text
        }
        return null
    }

    fun isMagnetUri(value: String?): Boolean =
        value?.trim()?.startsWith("magnet:", ignoreCase = true) == true

    fun isTorrentReference(uriString: String?, mimeType: String?): Boolean {
        if (mimeType.equals("application/x-bittorrent", ignoreCase = true)) return true
        return uriString?.trim()?.lowercase()?.substringBefore('?')?.endsWith(".torrent") == true
    }

    fun isDirectPlayableMedia(uriString: String?, mimeType: String?): Boolean {
        val normalizedMime = mimeType?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (normalizedMime.startsWith("video/") ||
            normalizedMime.startsWith("audio/") ||
            normalizedMime == "application/x-matroska" ||
            normalizedMime == "application/vnd.apple.mpegurl" ||
            normalizedMime == "application/x-mpegurl" ||
            normalizedMime == "application/mp4"
        ) {
            return true
        }
        val cleanUri = uriString?.trim().orEmpty()
        val ext = cleanUri
            .substringBefore('#')
            .substringBefore('?')
            .substringAfterLast('/', "")
            .substringAfterLast('.', "")
            .lowercase(Locale.ROOT)
        return ext in PLAYABLE_MEDIA_EXTENSIONS
    }

    fun resolveIncomingPlaybackPayload(
        action: String?,
        dataUriString: String?,
        streamUriString: String?,
        sharedText: String?,
        mimeType: String?,
        resolvedDisplayName: String? = null,
    ): IncomingPlaybackPayload? {
        val candidateUri = when (action) {
            Intent.ACTION_VIEW -> dataUriString?.trim()?.takeIf { it.isNotEmpty() }
            Intent.ACTION_SEND -> {
                streamUriString?.trim()?.takeIf { it.isNotEmpty() }
                    ?: extractFromSharedText(sharedText)?.takeIf { isDirectPlayableMedia(it, mimeType) }
            }
            else -> null
        } ?: return null

        if (isMagnetUri(candidateUri) || isTorrentReference(candidateUri, mimeType)) {
            return null
        }
        val scheme = extractScheme(candidateUri)
        if (scheme == "com.flowbox.app") {
            return null
        }
        if (!isDirectPlayableMedia(candidateUri, mimeType) &&
            scheme != "content" &&
            scheme != "file"
        ) {
            return null
        }
        val isHttp = scheme == "http" || scheme == "https"
        if (scheme !in setOf("content", "file", "http", "https")) {
            return null
        }
        val title = resolvedDisplayName?.trim()?.takeIf { it.isNotEmpty() }
            ?: candidateUri.substringBefore('#').substringBefore('?').substringAfterLast('/').ifBlank { "外部分享影片" }
        val inferredMime = mimeType?.takeIf { it.isNotBlank() } ?: when {
            title.endsWith(".mkv", ignoreCase = true) -> "video/x-matroska"
            title.endsWith(".mp4", ignoreCase = true) -> "video/mp4"
            title.endsWith(".m2ts", ignoreCase = true) || title.endsWith(".ts", ignoreCase = true) -> "video/mp2t"
            else -> "video/*"
        }
        return IncomingPlaybackPayload(
            uri = candidateUri,
            title = title,
            mimeType = inferredMime,
            sourceType = if (isHttp) PlaybackSourceType.DIRECT_HTTP else PlaybackSourceType.LOCAL_FILE,
        )
    }

    private fun extractScheme(uriString: String): String? =
        uriString.substringBefore(':', "").trim().takeIf {
            it.isNotEmpty() && !it.contains('/') && !it.contains('?')
        }?.lowercase(Locale.ROOT)

    private fun trimTrailingPunctuation(url: String): String =
        url.trimEnd('.', ',', ';', ')', ']', '}', '!', '?')
}
