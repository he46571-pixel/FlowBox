package com.flowbox.feature.files

import com.flowbox.core.model.FileCategory
import com.flowbox.core.model.LocalFileItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileCategorizerAndStorageMathTest {

    @Test
    fun `categorizeFile maps extensions and mime types accurately`() {
        assertEquals(FileCategory.VIDEO, FileCategorizer.categorizeFile("tokyo_walk.mkv"))
        assertEquals(FileCategory.VIDEO, FileCategorizer.categorizeFile("clip.MP4"))
        assertEquals(FileCategory.IMAGE, FileCategorizer.categorizeFile("photo.heic"))
        assertEquals(FileCategory.AUDIO, FileCategorizer.categorizeFile("lofi_mix.flac"))
        assertEquals(FileCategory.AUDIO, FileCategorizer.categorizeFile("podcast.m4a"))
        assertEquals(FileCategory.DOCUMENT, FileCategorizer.categorizeFile("manual.pdf"))
        assertEquals(FileCategory.DOCUMENT, FileCategorizer.categorizeFile("subs.srt"))
        assertEquals(FileCategory.ARCHIVE, FileCategorizer.categorizeFile("photos.zip"))
        assertEquals(FileCategory.ARCHIVE, FileCategorizer.categorizeFile("backup.7z"))
        assertEquals(FileCategory.VIDEO, FileCategorizer.categorizeFile("unknown_ext", mimeType = "video/mp4"))
        assertEquals(FileCategory.OTHER, FileCategorizer.categorizeFile("folder", isDirectory = true))
        assertEquals(FileCategory.OTHER, FileCategorizer.categorizeFile("mystery.bin"))
    }

    @Test
    fun `sortFiles places directories first and sorts by date size and name`() {
        val dir = LocalFileItem("/tmp/ZFolder", "ZFolder", "/tmp", true, 0L, 100L)
        val aSmallOld = LocalFileItem("/tmp/alpha.mp4", "alpha.mp4", "/tmp", false, 500L, 1000L, category = FileCategory.VIDEO)
        val bLargeNew = LocalFileItem("/tmp/beta.mp4", "beta.mp4", "/tmp", false, 2000L, 3000L, category = FileCategory.VIDEO)
        val cMid = LocalFileItem("/tmp/charlie.zip", "charlie.zip", "/tmp", false, 1200L, 2000L, category = FileCategory.ARCHIVE)

        val input = listOf(aSmallOld, dir, bLargeNew, cMid)

        val byDateDesc = FileCategorizer.sortFiles(input, FileSortOption.DATE_DESC)
        assertEquals(listOf("ZFolder", "beta.mp4", "charlie.zip", "alpha.mp4"), byDateDesc.map { it.name })

        val bySizeDesc = FileCategorizer.sortFiles(input, FileSortOption.SIZE_DESC)
        assertEquals(listOf("ZFolder", "beta.mp4", "charlie.zip", "alpha.mp4"), bySizeDesc.map { it.name })

        val bySizeAsc = FileCategorizer.sortFiles(input, FileSortOption.SIZE_ASC)
        assertEquals(listOf("ZFolder", "alpha.mp4", "charlie.zip", "beta.mp4"), bySizeAsc.map { it.name })

        val byNameDesc = FileCategorizer.sortFiles(input, FileSortOption.NAME_DESC)
        assertEquals(listOf("ZFolder", "charlie.zip", "beta.mp4", "alpha.mp4"), byNameDesc.map { it.name })
    }

    @Test
    fun `filterFiles matches query and category filters`() {
        val items = listOf(
            LocalFileItem("/storage/emulated/0/Download/tokyo.mp4", "tokyo.mp4", "/storage/emulated/0/Download", false, 100L, 100L, "video/mp4", FileCategory.VIDEO),
            LocalFileItem("/storage/emulated/0/Download/notes.pdf", "notes.pdf", "/storage/emulated/0/Download", false, 50L, 200L, "application/pdf", FileCategory.DOCUMENT),
            LocalFileItem("/storage/emulated/0/Music/lofi.flac", "lofi.flac", "/storage/emulated/0/Music", false, 80L, 300L, "audio/flac", FileCategory.AUDIO),
            LocalFileItem("/storage/emulated/0/Download/Sub", "Sub", "/storage/emulated/0/Download", true, 0L, 400L),
        )

        val queryZip = FileCategorizer.filterFiles(items, "pdf")
        assertEquals(listOf("notes.pdf"), queryZip.map { it.name })

        val downloadsOnly = FileCategorizer.filterFiles(items, "", FileCategory.DOWNLOADS)
        assertEquals(listOf("tokyo.mp4", "notes.pdf"), downloadsOnly.map { it.name })

        val audioOnly = FileCategorizer.filterFiles(items, "lofi", FileCategory.AUDIO)
        assertEquals(listOf("lofi.flac"), audioOnly.map { it.name })
    }

    @Test
    fun `computeStorageStats calculates used other and segment fractions accurately`() {
        val gb = 1_000_000_000L
        val total = 256L * gb
        val free = 106L * gb
        val stats = FileCategorizer.computeStorageStats(
            totalBytes = total,
            freeBytes = free,
            categoryBytes = mapOf(
                FileCategory.VIDEO to 64L * gb,
                FileCategory.IMAGE to 32L * gb,
                FileCategory.DOWNLOADS to 24L * gb,
                FileCategory.AUDIO to 18L * gb,
                FileCategory.DOCUMENT to 10L * gb,
            ),
        )

        assertEquals(150L * gb, stats.usedBytes)
        assertEquals(2L * gb, stats.otherBytes)
        assertEquals(150f / 256f, stats.usedFraction, 0.0001f)

        val segments = FileCategorizer.computeStorageSegments(stats)
        assertEquals(6, segments.size)
        val totalFraction = segments.sumOf { it.fractionOfTotal.toDouble() }.toFloat()
        assertEquals(stats.usedFraction, totalFraction, 0.001f)
    }

    @Test
    fun `computeStorageStats scales proportionally when category totals exceed usedBytes`() {
        val stats = FileCategorizer.computeStorageStats(
            totalBytes = 1000L,
            freeBytes = 600L, // usedBytes = 400L
            categoryBytes = mapOf(
                FileCategory.VIDEO to 500L,
                FileCategory.IMAGE to 500L,
            ),
        )

        assertEquals(400L, stats.usedBytes)
        assertEquals(200L, stats.videoBytes)
        assertEquals(200L, stats.imageBytes)
        assertEquals(0L, stats.otherBytes)
        assertFalse(stats.usedFraction > 1f)
    }

    @Test
    fun `computeStorageStats handles zero capacity gracefully`() {
        val stats = FileCategorizer.computeStorageStats(0L, 0L, emptyMap())
        assertEquals(0f, stats.usedFraction, 0.0f)
        assertTrue(FileCategorizer.computeStorageSegments(stats).isEmpty())
    }

    @Test
    fun `parseFfmpegProgressTimeMs extracts milliseconds from ffmpeg stderr lines`() {
        val ms = MediaLightTools.parseFfmpegProgressTimeMs(
            "size=    2048kB time=00:01:23.50 bitrate= 200.8kbits/s speed=4.2x",
        )
        assertEquals(83_500L, ms)
    }

    @Test
    fun `apk categorization and local transfer progress fraction work accurately`() {
        assertEquals(FileCategory.APK, FileCategorizer.categorizeFile("flowbox-app-debug (1).apk"))
        assertEquals(
            FileCategory.APK,
            FileCategorizer.categorizeFile("installer.bin", mimeType = "application/vnd.android.package-archive"),
        )
        val byteProgress = LocalTransferProgress(
            mode = FolderPickerMode.COPY,
            currentFileName = "movie.mkv",
            completedItems = 0,
            totalItems = 2,
            transferredBytes = 500L,
            totalBytes = 1000L,
            speedBytesPerSec = 250L,
        )
        assertEquals(0.5f, byteProgress.fraction, 0.001f)
    }
}
