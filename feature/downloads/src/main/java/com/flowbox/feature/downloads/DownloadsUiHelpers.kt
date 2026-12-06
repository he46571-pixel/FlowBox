package com.flowbox.feature.downloads

import android.content.ClipboardManager
import android.content.Context
import com.flowbox.core.model.DownloadSourceType
import com.flowbox.core.model.DownloadStatus
import com.flowbox.core.model.DownloadTask
import com.flowbox.core.model.PlaybackItem
import com.flowbox.core.model.PlaybackSourceType
import java.io.File

enum class DownloadQueueFilter(val label: String) {
    ACTIVE("進行中"),
    SCHEDULED("排程中"),
    COMPLETED("已完成"),
    TRANSFERS("傳輸紀錄"),
}

object DownloadsUiMapper {

    fun filterTasks(tasks: List<DownloadTask>, filter: DownloadQueueFilter): List<DownloadTask> =
        when (filter) {
            DownloadQueueFilter.ACTIVE -> tasks.filter {
                it.status in setOf(
                    DownloadStatus.ANALYZING,
                    DownloadStatus.DOWNLOADING,
                    DownloadStatus.PAUSED,
                    DownloadStatus.MERGING,
                    DownloadStatus.ARCHIVING,
                    DownloadStatus.FAILED,
                )
            }
            DownloadQueueFilter.SCHEDULED -> tasks.filter {
                it.status == DownloadStatus.SCHEDULED || it.status == DownloadStatus.QUEUED
            }
            DownloadQueueFilter.COMPLETED -> tasks.filter {
                it.status == DownloadStatus.COMPLETED || it.status == DownloadStatus.CANCELLED
            }
            DownloadQueueFilter.TRANSFERS -> emptyList()
        }

    fun detectClipboardDownloadUrl(context: Context): String? = runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return null
        if (!clipboard.hasPrimaryClip()) return null
        val clip = clipboard.primaryClip ?: return null
        if (clip.itemCount <= 0) return null
        val raw = clip.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
        extractFirstDownloadableUrl(raw)
    }.getOrNull()

    fun extractFirstDownloadableUrl(rawText: String): String? =
        SourceClassifier.extractUrlsFromBatch(rawText).firstOrNull()

    fun canPlayTask(task: DownloadTask): Boolean {
        if (task.outputPath.isNullOrBlank()) return false
        return (task.status == DownloadStatus.COMPLETED) ||
            (task.sequentialDownload && task.readyForStreaming &&
                (task.sourceType == DownloadSourceType.MAGNET || task.sourceType == DownloadSourceType.TORRENT_FILE))
    }

    fun toPlaybackItem(task: DownloadTask): PlaybackItem? {
        val path = task.outputPath?.takeIf { it.isNotBlank() } ?: return null
        val isTorrentSequential = (task.sourceType == DownloadSourceType.MAGNET || task.sourceType == DownloadSourceType.TORRENT_FILE) &&
            task.status != DownloadStatus.COMPLETED
        val ext = File(path).extension.lowercase()
        val mime = MediaStoreExporter.inferMimeType(ext)
        val uri = if (path.startsWith("http://", ignoreCase = true) ||
            path.startsWith("https://", ignoreCase = true) ||
            path.startsWith("content://", ignoreCase = true)
        ) {
            path
        } else {
            val absPath = File(path.removePrefix("file://").removePrefix("file:")).absolutePath
            runCatching { java.net.URI("file", "", absPath, null).toASCIIString() }
                .getOrElse { "file://$absPath" }
        }
        return PlaybackItem(
            id = task.id,
            title = task.title,
            uri = uri,
            sourceType = if (isTorrentSequential) {
                PlaybackSourceType.TORRENT_SEQUENTIAL
            } else {
                PlaybackSourceType.LOCAL_FILE
            },
            mimeType = mime,
            thumbnailUrl = task.thumbnailUrl,
        )
    }

    fun buildBadgeLabel(task: DownloadTask): String {
        val platform = SourceClassifier.detectPlatformBadge(task.sourceUrl, task.sourceType)
        return when {
            task.sourceType == DownloadSourceType.MAGNET || task.sourceType == DownloadSourceType.TORRENT_FILE -> {
                if (task.sequentialDownload) "BT · 邊下邊播" else "BT · 種子下載"
            }
            task.autoArchiveRuleId != null -> {
                val formatPart = task.selectedFormat?.container?.uppercase() ?: "MEDIA"
                "$formatPart · 自動歸檔"
            }
            else -> {
                val formatLabel = task.selectedFormat?.let { fmt ->
                    if (fmt.audioOnly) fmt.container.uppercase()
                    else "${fmt.resolutionLabel.ifBlank { "HD" }} ${fmt.container.uppercase()}".trim()
                } ?: "自動格式"
                "$formatLabel · $platform"
            }
        }
    }

    fun buildFormatPillLabel(task: DownloadTask): String = when {
        task.sourceType == DownloadSourceType.MAGNET || task.sourceType == DownloadSourceType.TORRENT_FILE -> {
            if (task.sequentialDownload) "BT 邊下邊播" else "BT 種子"
        }
        else -> {
            task.selectedFormat?.let { fmt ->
                if (fmt.audioOnly) fmt.container.uppercase()
                else "${fmt.resolutionLabel.ifBlank { "HD" }} ${fmt.container.uppercase()}".trim()
            } ?: "自動格式"
        }
    }

    fun buildSourcePillLabel(task: DownloadTask): String = when {
        task.autoArchiveRuleId != null -> "自動歸檔"
        else -> SourceClassifier.detectPlatformBadge(task.sourceUrl, task.sourceType)
    }

    fun buildTelemetryLabel(task: DownloadTask): String = when (task.status) {
        DownloadStatus.DOWNLOADING -> {
            val speed = SourceClassifier.formatSpeed(task.speedBytesPerSec)
            when {
                task.sequentialDownload && !task.readyForStreaming &&
                    (task.sourceType == DownloadSourceType.MAGNET || task.sourceType == DownloadSourceType.TORRENT_FILE) ->
                    "$speed · 順序緩衝中"
                task.etaSeconds != null && task.etaSeconds!! > 0L ->
                    "$speed · ${SourceClassifier.formatEta(task.etaSeconds)}"
                task.totalBytes > 0L ->
                    "$speed · ${SourceClassifier.formatBytes(task.downloadedBytes)} / ${SourceClassifier.formatBytes(task.totalBytes)}"
                else -> speed
            }
        }
        DownloadStatus.QUEUED -> "排隊等待開始..."
        DownloadStatus.ANALYZING -> "解析媒體中繼資料..."
        DownloadStatus.MERGING -> "合併音訊與影片軌道中..."
        DownloadStatus.ARCHIVING -> "上傳自動歸檔至遠端中..."
        DownloadStatus.PAUSED -> task.errorMessage?.takeIf { it.isNotBlank() } ?: "已暫停"
        DownloadStatus.SCHEDULED -> "排程中 · ${task.scheduledWindowLabel ?: "充電 + Wi-Fi"}"
        DownloadStatus.COMPLETED -> {
            val sizeLabel = if (task.totalBytes > 0L) SourceClassifier.formatBytes(task.totalBytes) else "已完成"
            "已完成 · $sizeLabel"
        }
        DownloadStatus.FAILED -> task.errorMessage?.takeIf { it.isNotBlank() } ?: "下載失敗，點擊重試"
        DownloadStatus.CANCELLED -> "已取消"
    }
}
