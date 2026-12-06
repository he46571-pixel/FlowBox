package com.flowbox.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class DownloadStatus {
    QUEUED,
    ANALYZING,
    DOWNLOADING,
    PAUSED,
    SCHEDULED,
    MERGING,
    ARCHIVING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

@Serializable
enum class DownloadSourceType {
    YT_DLP,
    DIRECT_HTTP,
    MAGNET,
    TORRENT_FILE,
    HLS_M3U8,
    DASH_MPD,
}

@Serializable
data class MediaFormatOption(
    val id: String,
    val label: String,
    val container: String,
    val resolutionLabel: String = "",
    val fps: Int? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val audioOnly: Boolean = false,
    val estimatedBytes: Long? = null,
    val formatSelector: String = "bestvideo+bestaudio/best",
    val isQuickPreset: Boolean = false,
) {
    companion object {
        val PRESET_1080P_MP4 = MediaFormatOption(
            id = "preset_1080p_mp4",
            label = "1080p MP4",
            container = "mp4",
            resolutionLabel = "1080p",
            videoCodec = "h264",
            audioCodec = "aac",
            audioOnly = false,
            formatSelector = "bestvideo[height<=1080]+bestaudio/best[height<=1080]/best",
            isQuickPreset = true,
        )

        val PRESET_AUDIO_M4A = MediaFormatOption(
            id = "preset_audio_m4a",
            label = "極速原生 M4A",
            container = "m4a",
            resolutionLabel = "Audio",
            audioCodec = "aac",
            audioOnly = true,
            formatSelector = "bestaudio[ext=m4a]/bestaudio/best",
            isQuickPreset = true,
        )

        val PRESET_AUDIO_MP3 = MediaFormatOption(
            id = "preset_audio_mp3",
            label = "純音訊 MP3",
            container = "mp3",
            resolutionLabel = "Audio",
            audioCodec = "mp3",
            audioOnly = true,
            formatSelector = "bestaudio/best",
            isQuickPreset = true,
        )

        val PRESET_BEST_QUALITY = MediaFormatOption(
            id = "preset_best_quality",
            label = "最高畫質",
            container = "mp4",
            resolutionLabel = "4K/Best",
            audioOnly = false,
            formatSelector = "bestvideo+bestaudio/best",
            isQuickPreset = true,
        )

        val DEFAULT_QUICK_PRESETS: List<MediaFormatOption> = listOf(
            PRESET_1080P_MP4,
            PRESET_AUDIO_M4A,
            PRESET_AUDIO_MP3,
            PRESET_BEST_QUALITY,
        )
    }
}

@Serializable
data class TorrentFileEntry(
    val index: Int,
    val relativePath: String,
    val sizeBytes: Long,
    val downloadedBytes: Long = 0L,
    val selected: Boolean = true,
    val mimeType: String? = null,
) {
    val progress: Float
        get() = if (sizeBytes <= 0L) 0f else (downloadedBytes.toFloat() / sizeBytes.toFloat()).coerceIn(0f, 1f)
}

@Serializable
data class DownloadTask(
    val id: String,
    val title: String,
    val sourceUrl: String,
    val sourceType: DownloadSourceType,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,
    val thumbnailUrl: String? = null,
    val outputPath: String? = null,
    val selectedFormat: MediaFormatOption? = null,
    val torrentFiles: List<TorrentFileEntry> = emptyList(),
    val sequentialDownload: Boolean = false,
    val readyForStreaming: Boolean = false,
    val streamBufferPercent: Float = 0f,
    val autoArchiveRuleId: String? = null,
    val deleteLocalAfterArchive: Boolean = false,
    val saveToGallery: Boolean = false,
    val scheduledWindowLabel: String? = null,
    val errorMessage: String? = null,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
) {
    val isActive: Boolean
        get() = status in setOf(
            DownloadStatus.QUEUED,
            DownloadStatus.ANALYZING,
            DownloadStatus.DOWNLOADING,
            DownloadStatus.MERGING,
            DownloadStatus.ARCHIVING,
        )
}

@Serializable
data class PlaylistEntry(
    val id: String,
    val title: String,
    val url: String,
    val durationSeconds: Long? = null,
    val thumbnailUrl: String? = null,
    val selected: Boolean = true,
)

@Serializable
data class MediaInfo(
    val url: String,
    val title: String,
    val uploader: String? = null,
    val durationSeconds: Long? = null,
    val thumbnailUrl: String? = null,
    val sourceType: DownloadSourceType = DownloadSourceType.YT_DLP,
    val availableFormats: List<MediaFormatOption> = MediaFormatOption.DEFAULT_QUICK_PRESETS,
    val subtitleLanguages: List<String> = emptyList(),
    val torrentFiles: List<TorrentFileEntry> = emptyList(),
    val isPlaylist: Boolean = false,
    val playlistEntries: List<PlaylistEntry> = emptyList(),
)

@Serializable
data class DownloadRequest(
    val url: String,
    val title: String? = null,
    val sourceType: DownloadSourceType = DownloadSourceType.YT_DLP,
    val formatOption: MediaFormatOption = MediaFormatOption.PRESET_1080P_MP4,
    val outputDirectory: String? = null,
    val saveToGallery: Boolean = false,
    val autoArchiveRuleId: String? = null,
    val deleteLocalAfterArchive: Boolean = false,
    val scheduleForLater: Boolean = false,
    val selectedTorrentFileIndices: Set<Int> = emptySet(),
    val sequentialDownload: Boolean = false,
    val cookieHeader: String? = null,
    val customHeaders: Map<String, String> = emptyMap(),
    val embedThumbnail: Boolean = true,
    val embedMetadata: Boolean = true,
    val subtitleLanguage: String? = null,
    val threadCount: Int? = null,
)
