package com.flowbox.app

import android.content.Intent
import com.flowbox.core.data.BackgroundMediaBus
import com.flowbox.core.model.PlaybackSourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareIntentParserTest {

    @Test
    fun `extractFromSharedText pulls url out of surrounding title text`() {
        val shared = "東京夜景漫步 4K HDR https://youtu.be/abc123XYZ."
        assertEquals("https://youtu.be/abc123XYZ", ShareIntentParser.extractFromSharedText(shared))
    }

    @Test
    fun `extractFromSharedText prefers magnet link when present`() {
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Sample"
        val shared = "Download this torrent: $magnet"
        assertEquals(magnet, ShareIntentParser.extractFromSharedText(shared))
        assertTrue(ShareIntentParser.isMagnetUri(magnet))
    }

    @Test
    fun `extractFromSharedText rejects blank or plain text without url`() {
        assertNull(ShareIntentParser.extractFromSharedText(null))
        assertNull(ShareIntentParser.extractFromSharedText("   "))
        assertNull(ShareIntentParser.extractFromSharedText("Just some random note"))
        assertFalse(ShareIntentParser.isMagnetUri("https://example.com"))
    }

    @Test
    fun `isTorrentReference detects mime type and extension`() {
        assertTrue(ShareIntentParser.isTorrentReference("content://downloads/12", "application/x-bittorrent"))
        assertTrue(ShareIntentParser.isTorrentReference("https://example.com/file.torrent?token=1", null))
        assertFalse(ShareIntentParser.isTorrentReference("https://example.com/video.mp4", "video/mp4"))
    }

    @Test
    fun `bottom navigation tabs preserve locked chinese labels`() {
        assertEquals(
            listOf("YT影音", "下載", "瀏覽器", "檔案", "雲端"),
            FlowBoxTab.entries.map { it.label },
        )
        assertEquals(
            listOf("我的書籤", "網頁工具", "無痕瀏覽", "系統設定", "解析影片"),
            FloatingMenuCatalog.extraUtilities.map { it.label },
        )
    }

    @Test
    fun `resolveIncomingPlaybackPayload handles shared mkv m2ts and stream urls while ignoring magnet or oauth`() {
        val localMkv = ShareIntentParser.resolveIncomingPlaybackPayload(
            action = Intent.ACTION_VIEW,
            dataUriString = "content://com.synology.dsfile.provider/Movies/After%20Impact%20(2026).mkv",
            streamUriString = null,
            sharedText = null,
            mimeType = "application/octet-stream",
            resolvedDisplayName = "After Impact (2026).mkv",
        )
        assertNotNull(localMkv)
        assertEquals("After Impact (2026).mkv", localMkv?.title)
        assertEquals(PlaybackSourceType.LOCAL_FILE, localMkv?.sourceType)

        val sharedM2ts = ShareIntentParser.resolveIncomingPlaybackPayload(
            action = Intent.ACTION_SEND,
            dataUriString = null,
            streamUriString = "content://media/external/video/media/991",
            sharedText = null,
            mimeType = "video/mp2t",
            resolvedDisplayName = "00001.m2ts",
        )
        assertNotNull(sharedM2ts)
        assertEquals(PlaybackSourceType.LOCAL_FILE, sharedM2ts?.sourceType)

        val remoteStream = ShareIntentParser.resolveIncomingPlaybackPayload(
            action = Intent.ACTION_SEND,
            dataUriString = null,
            streamUriString = null,
            sharedText = "https://nas.example.com/movies/bluray.mkv",
            mimeType = "text/plain",
            resolvedDisplayName = null,
        )
        assertNotNull(remoteStream)
        assertEquals(PlaybackSourceType.DIRECT_HTTP, remoteStream?.sourceType)

        val ignoredOAuth = ShareIntentParser.resolveIncomingPlaybackPayload(
            action = Intent.ACTION_VIEW,
            dataUriString = "com.flowbox.app:/oauth2redirect?code=123",
            streamUriString = null,
            sharedText = null,
            mimeType = null,
        )
        assertNull(ignoredOAuth)
    }

    @Test
    fun `background media bus increments pause signal monotonically`() {
        val before = BackgroundMediaBus.pauseSignal.value
        BackgroundMediaBus.requestPauseAll()
        val afterFirst = BackgroundMediaBus.pauseSignal.value
        BackgroundMediaBus.requestPauseAll()
        val afterSecond = BackgroundMediaBus.pauseSignal.value
        assertEquals(before + 1, afterFirst)
        assertEquals(before + 2, afterSecond)
    }
}
