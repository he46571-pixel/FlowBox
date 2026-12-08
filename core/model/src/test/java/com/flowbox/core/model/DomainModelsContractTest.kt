package com.flowbox.core.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainModelsContractTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun `theme presets and progress bar styles match 1_0 product spec`() {
        assertEquals(
            listOf(
                AppThemePreset.OBSIDIAN,
                AppThemePreset.PORCELAIN,
                AppThemePreset.MILK_TEA,
                AppThemePreset.MATCHA,
            ),
            AppThemePreset.entries,
        )
        assertEquals(
            listOf(
                ProgressBarStyle.SHIMMER_FLOW,
                ProgressBarStyle.LIQUID_WAVE,
                ProgressBarStyle.SOFT_PULSE,
            ),
            ProgressBarStyle.entries,
        )
    }

    @Test
    fun `download task round trips through json serialization`() {
        val original = DownloadTask(
            id = "task-1",
            title = "東京夜景漫步 4K HDR",
            sourceUrl = "https://example.com/watch?v=123",
            sourceType = DownloadSourceType.YT_DLP,
            status = DownloadStatus.DOWNLOADING,
            progress = 0.42f,
            downloadedBytes = 420_000_000L,
            totalBytes = 1_000_000_000L,
            speedBytesPerSec = 12_500_000L,
            etaSeconds = 46L,
            selectedFormat = MediaFormatOption.PRESET_1080P_MP4,
            torrentFiles = listOf(
                TorrentFileEntry(
                    index = 0,
                    relativePath = "video.mkv",
                    sizeBytes = 1_000_000_000L,
                    downloadedBytes = 500_000_000L,
                    selected = true,
                ),
            ),
            sequentialDownload = true,
            readyForStreaming = true,
            streamBufferPercent = 0.05f,
        )

        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<DownloadTask>(encoded)

        assertEquals(original, decoded)
        assertTrue(decoded.isActive)
        assertEquals(0.5f, decoded.torrentFiles.first().progress, 0.001f)
    }

    @Test
    fun `storage stats and app settings defaults are sane`() {
        val stats = StorageStats(
            totalBytes = 256_000_000_000L,
            usedBytes = 128_000_000_000L,
            freeBytes = 128_000_000_000L,
        )
        assertEquals(0.5f, stats.usedFraction, 0.001f)

        val settings = AppSettings()
        assertEquals(AppThemePreset.OBSIDIAN, settings.themePreset)
        assertEquals(ProgressBarStyle.SHIMMER_FLOW, settings.progressBarStyle)
        assertTrue(settings.autoStopSeedingOnComplete)
        assertTrue(settings.autoUpdateYtDlp)
        assertEquals(CloudSortField.NAME, settings.cloudSortField)
        assertEquals(SortDirection.ASCENDING, settings.cloudSortDirection)
        assertFalse(settings.schedulePolicy.enabled)

        val roundTripped = json.decodeFromString<AppSettings>(
            json.encodeToString(
                settings.copy(
                    autoUpdateYtDlp = false,
                    cloudSortField = CloudSortField.MODIFIED_DATE,
                    cloudSortDirection = SortDirection.DESCENDING,
                ),
            ),
        )
        assertFalse(roundTripped.autoUpdateYtDlp)
        assertEquals(CloudSortField.MODIFIED_DATE, roundTripped.cloudSortField)
        assertEquals(SortDirection.DESCENDING, roundTripped.cloudSortDirection)

        val transfer = CloudTransferTask(
            id = "xfer-1",
            accountId = "acct-1",
            direction = CloudTransferDirection.DOWNLOAD,
            localPath = "/tmp/a.mp4",
            remotePath = "/a.mp4",
            fileName = "a.mp4",
            totalBytes = 1000L,
            transferredBytes = 250L,
            speedBytesPerSec = 1_200_000L,
            status = CloudTransferStatus.RUNNING,
        )
        val decodedTransfer = json.decodeFromString<CloudTransferTask>(json.encodeToString(transfer))
        assertEquals(1_200_000L, decodedTransfer.speedBytesPerSec)
    }
}
