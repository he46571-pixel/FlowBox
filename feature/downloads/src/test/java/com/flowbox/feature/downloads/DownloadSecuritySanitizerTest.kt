package com.flowbox.feature.downloads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DownloadSecuritySanitizerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `validateHttpOrHttpsUrl accepts valid http and https urls`() {
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            DownloadSecuritySanitizer.validateHttpOrHttpsUrl("  https://www.youtube.com/watch?v=dQw4w9WgXcQ  "),
        )
        assertEquals(
            "http://nas.local:8080/video.mp4",
            DownloadSecuritySanitizer.validateHttpOrHttpsUrl("http://nas.local:8080/video.mp4"),
        )
    }

    @Test
    fun `validateHttpOrHttpsUrl blocks flag injection and unsafe schemes`() {
        val rejected = listOf(
            "--exec=id",
            "-o /tmp/pwn",
            "file:///etc/passwd",
            "javascript:alert(1)",
            "content://media/external/video/1",
            "https://example.com/v\n--exec=rm",
            "https://example.com/v\u0000.mp4",
            "https://example.com/video with spaces.mp4",
            "   ",
        )
        rejected.forEach { bad ->
            val result = runCatching { DownloadSecuritySanitizer.validateHttpOrHttpsUrl(bad) }
            assertTrue("Expected rejection for: $bad", result.isFailure)
        }
    }

    @Test
    fun `sanitizeFileName strips traversal separators nul bytes and leading dashes`() {
        assertEquals("evil.mp4", DownloadSecuritySanitizer.sanitizeFileName("../../evil.mp4", "mp4"))
        assertEquals("payload.bin", DownloadSecuritySanitizer.sanitizeFileName("..\\..\\dir\\payload.bin", "mp4"))
        assertEquals("video.mp4", DownloadSecuritySanitizer.sanitizeFileName("--video\u0000.mp4", "mp4"))
        assertEquals("download.mp4", DownloadSecuritySanitizer.sanitizeFileName("..", "mp4"))
        assertEquals("download.mp4", DownloadSecuritySanitizer.sanitizeFileName(".", "mp4"))
        assertEquals("download.bin", DownloadSecuritySanitizer.sanitizeFileName("   ", "../sh"))
        assertEquals("safe_name.mkv", DownloadSecuritySanitizer.sanitizeFileName("safe:name", "mkv"))
    }

    @Test
    fun `resolveSafeChildFile and resolveSafeRelativePath enforce directory containment`() {
        val baseDir = tempFolder.newFolder("downloads")
        val child = DownloadSecuritySanitizer.resolveSafeChildFile(baseDir, "../../escape.mp4")
        assertTrue(child.canonicalPath.startsWith(baseDir.canonicalPath + File.separator))
        assertEquals("escape.mp4", child.name)

        val validTorrentRel = DownloadSecuritySanitizer.resolveSafeRelativePath(baseDir, "Season 1/ep01.mkv")
        assertNotNull(validTorrentRel)
        assertTrue(validTorrentRel!!.canonicalPath.startsWith(baseDir.canonicalPath + File.separator))

        assertNull(DownloadSecuritySanitizer.resolveSafeRelativePath(baseDir, "../outside.mkv"))
        assertNull(DownloadSecuritySanitizer.resolveSafeRelativePath(baseDir, "/etc/passwd"))
        assertNull(DownloadSecuritySanitizer.resolveSafeRelativePath(baseDir, "C:\\Windows\\system32\\cmd.exe"))
        assertNull(DownloadSecuritySanitizer.resolveSafeRelativePath(baseDir, "a/b\u0000c.mkv"))
    }

    @Test
    fun `sanitizeYtDlpOptionValue and header sanitizers prevent option and crlf injection`() {
        assertEquals("bestvideo+bestaudio/best", DownloadSecuritySanitizer.sanitizeYtDlpOptionValue("bestvideo+bestaudio/best"))
        assertNull(DownloadSecuritySanitizer.sanitizeYtDlpOptionValue("--exec"))
        assertNull(DownloadSecuritySanitizer.sanitizeYtDlpOptionValue("best\n--exec"))

        assertEquals("zh-Hant,en", DownloadSecuritySanitizer.sanitizeSubtitleLanguage("zh-Hant,en"))
        assertNull(DownloadSecuritySanitizer.sanitizeSubtitleLanguage("--exec"))
        assertNull(DownloadSecuritySanitizer.sanitizeSubtitleLanguage("en; rm -rf /"))

        val cleanHeader = DownloadSecuritySanitizer.sanitizeHeaderPair("Referer", "https://example.com/\r\nX-Injected: 1")
        assertNotNull(cleanHeader)
        assertFalse(cleanHeader!!.second.contains("\r"))
        assertFalse(cleanHeader.second.contains("\n"))
        assertNull(DownloadSecuritySanitizer.sanitizeHeaderPair("Bad Header\r\n", "value"))
    }
}
