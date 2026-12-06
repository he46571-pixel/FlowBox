package com.flowbox.feature.player

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.charset.Charset
import java.nio.file.Files

class SubtitleProcessingTest {

    @Test
    fun `uri extension resolution extracts from query path decoded path and fallback label`() {
        val proxyAss = "http://127.0.0.1:45678/stream?accountId=acc1&path=%2Fanime%2FEP01.cht.ass&token=abc.def.ghi"
        assertEquals("ass", MediaUriExtensionResolver.extractExtension(proxyAss))
        assertEquals(MimeTypes.TEXT_SSA, MediaUriExtensionResolver.inferSubtitleMimeType(proxyAss))

        val proxyVtt = "http://127.0.0.1:45678/stream?path=/shows/Episode%2002.vtt&token=xyz"
        assertEquals("vtt", MediaUriExtensionResolver.extractExtension(proxyVtt))
        assertEquals(MimeTypes.TEXT_VTT, MediaUriExtensionResolver.inferSubtitleMimeType(proxyVtt))

        val nestedUrl = "https://proxy.local/fetch?url=https%3A%2F%2Fcdn.example.com%2Fsubs%2Ftest.ssa%3Fexp%3D1234"
        assertEquals("ssa", MediaUriExtensionResolver.extractExtension(nestedUrl))
        assertEquals(MimeTypes.TEXT_SSA, MediaUriExtensionResolver.inferSubtitleMimeType(nestedUrl))

        val localEncoded = "file:///storage/emulated/0/Movies/Clip%201%20%5BCHT%5D.vtt?v=1#frag"
        assertEquals("vtt", MediaUriExtensionResolver.extractExtension(localEncoded))
        assertEquals(MimeTypes.TEXT_VTT, MediaUriExtensionResolver.inferSubtitleMimeType(localEncoded))

        val contentWithLabel = "content://com.android.externalstorage.documents/document/primary%3A1234"
        assertEquals("ass", MediaUriExtensionResolver.extractExtension(contentWithLabel, fallbackLabel = "Movie.ass"))
        assertEquals(MimeTypes.TEXT_SSA, MediaUriExtensionResolver.inferSubtitleMimeType(contentWithLabel, fallbackLabel = "Movie.ass"))

        // Token containing dots without a path extension must safely fall back to SubRip instead of misreading token
        val tokenWithDotsOnly = "http://127.0.0.1:45678/stream?token=header.payload.signature"
        assertEquals("", MediaUriExtensionResolver.extractExtension(tokenWithDotsOnly))
        assertEquals(MimeTypes.APPLICATION_SUBRIP, MediaUriExtensionResolver.inferSubtitleMimeType(tokenWithDotsOnly))

        // Media playlist extension via proxy query param
        val proxyHls = "http://127.0.0.1:9000/proxy?path=%2Flive%2Fmaster.m3u8&token=abc"
        assertEquals(MimeTypes.APPLICATION_M3U8, MediaUriExtensionResolver.resolveExoMimeType(proxyHls, null))
        val proxyDash = "http://127.0.0.1:9000/proxy?file=stream.mpd"
        assertEquals(MimeTypes.APPLICATION_MPD, MediaUriExtensionResolver.resolveExoMimeType(proxyDash, null))
    }

    @Test
    fun `subtitle encoding detector handles UTF-8 BOM UTF-16 Big5 and GBK accurately`() {
        val tradSrt = """
            1
            00:00:01,000 --> 00:00:04,500
            你好，歡迎使用 FlowBox 播放器！
            這是一段繁體中文測試字幕，今天天氣真好。
        """.trimIndent()

        // UTF-8 without BOM
        val utf8Res = SubtitleEncodingDetector.decodeToUtf8(tradSrt.toByteArray(Charsets.UTF_8))
        assertEquals("UTF-8", utf8Res.charsetName)
        assertEquals(tradSrt, utf8Res.text)

        // UTF-8 with BOM
        val utf8BomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + tradSrt.toByteArray(Charsets.UTF_8)
        val utf8BomRes = SubtitleEncodingDetector.decodeToUtf8(utf8BomBytes)
        assertEquals("UTF-8", utf8BomRes.charsetName)
        assertEquals(tradSrt, utf8BomRes.text)
        assertFalse(utf8BomRes.text.startsWith("\uFEFF"))

        // UTF-16LE with BOM
        val utf16LeBytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + tradSrt.toByteArray(Charsets.UTF_16LE)
        val utf16LeRes = SubtitleEncodingDetector.decodeToUtf8(utf16LeBytes)
        assertEquals("UTF-16LE", utf16LeRes.charsetName)
        assertEquals(tradSrt, utf16LeRes.text)

        // Big5 Traditional Chinese
        val big5Charset = Charset.forName("Big5")
        val big5Bytes = tradSrt.toByteArray(big5Charset)
        val big5Decoded = SubtitleEncodingDetector.decodeToUtf8(big5Bytes)
        assertEquals("Big5", big5Decoded.charsetName)
        assertEquals(tradSrt, big5Decoded.text)

        // GBK Simplified Chinese
        val simpSrt = """
            1
            00:00:01,000 --> 00:00:04,500
            你好，欢迎使用 FlowBox 播放器！
            这是一段简体中文测试字幕，今天天气真好。
        """.trimIndent()
        val gbkCharset = Charset.forName("GBK")
        val gbkBytes = simpSrt.toByteArray(gbkCharset)
        val gbkDecoded = SubtitleEncodingDetector.decodeToUtf8(gbkBytes)
        assertTrue(gbkDecoded.charsetName.equals("GBK", ignoreCase = true) || gbkDecoded.charsetName.equals("GB18030", ignoreCase = true))
        assertEquals(simpSrt, gbkDecoded.text)

        // File transcode + shift integration test
        val tmpDir = Files.createTempDirectory("flowbox_sub_cache").toFile()
        try {
            val rawBig5File = File(tmpDir, "movie.cht.srt").apply { writeBytes(big5Bytes) }
            val cacheDir = File(tmpDir, "cache")
            val cachedUtf8 = SubtitleCacheProcessor.transcodeFileToUtf8Cache(
                sourceFile = rawBig5File,
                cacheSubtitlesDir = cacheDir,
                delayMs = 500L,
            )
            assertTrue(cachedUtf8.exists())
            assertTrue(cachedUtf8.name.endsWith(".srt"))
            val content = cachedUtf8.readText(Charsets.UTF_8)
            assertTrue(content.contains("00:00:01,500 --> 00:00:05,000"))
            assertTrue(content.contains("這是一段繁體中文測試字幕"))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun `timestamp shifting handles SRT VTT and ASS including negative clamp`() {
        val srt = """
            1
            00:00:01,000 --> 00:00:03,500 X1:10 X2:200
            第一句測試
            
            2
            00:01:02,250 --> 00:01:05,750
            第二句測試
        """.trimIndent()

        val srtPlus = SubtitleTimestampShifter.shiftSubtitleTimestamps(srt, "srt", 1_500L)
        assertTrue(srtPlus.contains("00:00:02,500 --> 00:00:05,000 X1:10 X2:200"))
        assertTrue(srtPlus.contains("00:01:03,750 --> 00:01:07,250"))

        val srtMinus = SubtitleTimestampShifter.shiftSubtitleTimestamps(srt, "srt", -2_000L)
        assertTrue(srtMinus.contains("00:00:00,000 --> 00:00:01,500 X1:10 X2:200"))
        assertTrue(srtMinus.contains("00:01:00,250 --> 00:01:03,750"))

        val vtt = """
            WEBVTT

            00:59.500 --> 01:02.250 align:start position:10%
            Short cue

            01:00:00.000 --> 01:00:04.500
            Hour cue
        """.trimIndent()

        val vttShifted = SubtitleTimestampShifter.shiftSubtitleTimestamps(vtt, "vtt", 1_000L)
        assertTrue(vttShifted.contains("00:01:00.500 --> 00:01:03.250 align:start position:10%"))
        assertTrue(vttShifted.contains("01:00:01.000 --> 01:00:05.500"))

        val ass = """
            [Script Info]
            Title: Test ASS

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:01.50,0:00:04.25,Default,,0,0,0,,你好, 0:00:01.50 不要改我
            Comment: 0,0:00:00.20,0:00:00.90,Default,,0,0,0,,Note
        """.trimIndent()

        val assPlus = SubtitleTimestampShifter.shiftSubtitleTimestamps(ass, "ass", 500L)
        assertTrue(assPlus.contains("Dialogue: 0,0:00:02.00,0:00:04.75,Default,,0,0,0,,你好, 0:00:01.50 不要改我"))
        assertTrue(assPlus.contains("Comment: 0,0:00:00.70,0:00:01.40,Default,,0,0,0,,Note"))

        val assMinus = SubtitleTimestampShifter.shiftSubtitleTimestamps(ass, "ass", -500L)
        assertTrue(assMinus.contains("Comment: 0,0:00:00.00,0:00:00.40,Default,,0,0,0,,Note"))
    }
}
