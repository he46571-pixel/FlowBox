package com.flowbox.feature.browser

import com.flowbox.core.model.SniffedMediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MediaUrlSnifferTest {

    @Test
    fun `detects supported video and audio extensions`() {
        val sniffer = MediaUrlSniffer(clock = { 1_000L })

        val hls = sniffer.inspectRequest("https://cdn.example.com/live/master.m3u8?token=abc")
        val dash = sniffer.inspectRequest("https://cdn.example.com/vod/manifest.mpd")
        val mp4 = sniffer.inspectRequest("https://cdn.example.com/videos/movie_1080p.mp4")
        val webm = sniffer.inspectRequest("https://cdn.example.com/videos/clip.webm")
        val m4a = sniffer.inspectRequest("https://cdn.example.com/audio/track.m4a")
        val mp3 = sniffer.inspectRequest("https://cdn.example.com/audio/podcast.mp3")

        assertEquals(SniffedMediaType.HLS_M3U8, hls?.mediaType)
        assertEquals(SniffedMediaType.DASH_MPD, dash?.mediaType)
        assertEquals(SniffedMediaType.MP4, mp4?.mediaType)
        assertEquals(SniffedMediaType.MP4, webm?.mediaType)
        assertEquals(SniffedMediaType.AUDIO, m4a?.mediaType)
        assertEquals(SniffedMediaType.AUDIO, mp3?.mediaType)
        assertEquals(6, sniffer.detectedItems.value.size)
    }

    @Test
    fun `detects media via mime hint and query hints when extension is absent`() {
        val sniffer = MediaUrlSniffer()

        val byMime = sniffer.inspectRequest(
            url = "https://stream.example.org/play?id=42",
            mimeHint = "application/vnd.apple.mpegurl; charset=utf-8",
        )
        val byQuery = sniffer.inspectRequest(
            url = "https://video.example.org/playback?mime=video%2Fmp4&itag=137",
        )

        assertEquals(SniffedMediaType.HLS_M3U8, byMime?.mediaType)
        assertEquals(SniffedMediaType.MP4, byQuery?.mediaType)
        assertEquals(2, sniffer.detectedItems.value.size)
    }

    @Test
    fun `filters out ads trackers segments and static assets`() {
        val sniffer = MediaUrlSniffer()

        assertNull(sniffer.inspectRequest("https://cdn.example.com/seg-001.ts"))
        assertNull(sniffer.inspectRequest("https://cdn.example.com/chunk-4.m4s"))
        assertNull(sniffer.inspectRequest("https://cdn.example.com/init.mp4"))
        assertNull(sniffer.inspectRequest("https://cdn.example.com/video-seg12.mp4"))
        assertNull(sniffer.inspectRequest("https://cdn.example.com/video.mp4?bytestart=0-4095"))
        assertNull(sniffer.inspectRequest("https://googleads.g.doubleclick.net/pagead/ad.mp4"))
        assertNull(sniffer.inspectRequest("https://metrics.example.com/analytics/ping.mp4"))
        assertNull(sniffer.inspectRequest("https://cdn.example.com/static/1x1.mp4"))
        assertNull(sniffer.inspectRequest("https://cdn.example.com/tiny_probe.mp4", sizeBytes = 2048L))
        assertNull(sniffer.inspectRequest("https://cdn.example.com/app.js"))
        assertNull(sniffer.inspectRequest("https://cdn.example.com/thumb.webp"))
        assertEquals(0, sniffer.detectedItems.value.size)
    }

    @Test
    fun `deduplicates per page and resets on new page navigation`() {
        val sniffer = MediaUrlSniffer()
        sniffer.resetForPage("https://example.com/watch?v=1")

        val first = sniffer.inspectRequest(
            url = "https://cdn.example.com/stream/master.m3u8?utm_source=web&t=123",
            requestHeaders = mapOf(
                "Referer" to "https://example.com/watch?v=1",
                "User-Agent" to "FlowBoxTest",
                "Cookie" to "secret=do_not_forward",
            ),
        )
        val duplicate = sniffer.inspectRequest(
            url = "https://cdn.example.com/stream/master.m3u8?utm_source=mobile&t=999",
        )

        assertNotNull(first)
        assertNull(duplicate)
        assertEquals(1, sniffer.detectedItems.value.size)
        assertEquals("https://example.com/watch?v=1", first?.headers?.get("Referer"))
        assertNull(first?.headers?.get("Cookie"))

        // Fragment change on same page preserves sniffed items
        sniffer.resetForPage("https://example.com/watch?v=1#comments")
        assertEquals(1, sniffer.detectedItems.value.size)

        // Navigating to a new page resets detected items
        sniffer.resetForPage("https://example.com/watch?v=2")
        assertEquals(0, sniffer.detectedItems.value.size)
    }
}
