package com.flowbox.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class SniffedMediaType {
    HLS_M3U8,
    DASH_MPD,
    MP4,
    AUDIO,
    OTHER,
}

@Serializable
data class SniffedMediaItem(
    val id: String,
    val url: String,
    val title: String,
    val mimeType: String? = null,
    val mediaType: SniffedMediaType,
    val sizeBytes: Long? = null,
    val pageUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val detectedAtMillis: Long = 0L,
)

@Serializable
data class BrowserBookmark(
    val id: String,
    val title: String,
    val url: String,
    val iconLabel: String = "",
    val createdAtMillis: Long = 0L,
)

@Serializable
data class SiteCookieRecord(
    val domain: String,
    val cookieString: String,
    val updatedAtMillis: Long = 0L,
)

@Serializable
enum class PlaybackSourceType {
    LOCAL_FILE,
    TORRENT_SEQUENTIAL,
    REMOTE_STREAM,
    DIRECT_HTTP,
}

@Serializable
data class SubtitleTrack(
    val id: String,
    val label: String,
    val language: String? = null,
    val uri: String,
    val isEmbedded: Boolean = false,
)

@Serializable
data class PlaybackItem(
    val id: String,
    val title: String,
    val uri: String,
    val sourceType: PlaybackSourceType,
    val mimeType: String? = null,
    val durationMillis: Long = 0L,
    val lastPositionMillis: Long = 0L,
    val subtitleTracks: List<SubtitleTrack> = emptyList(),
    val headers: Map<String, String> = emptyMap(),
    val remoteAccountId: String? = null,
    val remotePath: String? = null,
    val thumbnailUrl: String? = null,
)
