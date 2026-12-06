package com.flowbox.feature.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.MimeTypes
import com.flowbox.core.model.SubtitleTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

object MediaUriExtensionResolver {
    private val QUERY_PATH_KEYS = listOf("path", "file", "filename", "name", "url", "src")
    private val KNOWN_SUBTITLE_EXTS = setOf("srt", "vtt", "ass", "ssa")

    fun extractExtension(uri: String, fallbackLabel: String? = null): String {
        val trimmed = uri.trim()
        if (trimmed.isNotEmpty()) {
            val fromQuery = extractExtensionFromQueryParams(trimmed)
            if (fromQuery.isNotEmpty()) return fromQuery

            val fromPath = extractExtensionFromPath(trimmed)
            if (fromPath.isNotEmpty()) return fromPath
        }

        if (!fallbackLabel.isNullOrBlank()) {
            val fromLabel = extractExtensionFromFileName(fallbackLabel)
            if (fromLabel in KNOWN_SUBTITLE_EXTS) return fromLabel
        }

        return ""
    }

    fun inferSubtitleMimeType(uri: String, fallbackLabel: String? = null): String {
        return when (extractExtension(uri, fallbackLabel)) {
            "vtt" -> MimeTypes.TEXT_VTT
            "ass", "ssa" -> MimeTypes.TEXT_SSA
            else -> MimeTypes.APPLICATION_SUBRIP
        }
    }

    fun resolveExoMimeType(uri: String, explicitMime: String?): String? {
        if (!explicitMime.isNullOrBlank()) return explicitMime
        return when (extractExtension(uri)) {
            "m3u8" -> MimeTypes.APPLICATION_M3U8
            "mpd" -> MimeTypes.APPLICATION_MPD
            else -> null
        }
    }

    private fun extractExtensionFromQueryParams(rawUri: String): String {
        val rawQuery = runCatching { URI(rawUri).rawQuery }.getOrNull()
            ?: rawUri.substringAfter('?', "").substringBefore('#')
        if (rawQuery.isBlank()) return ""

        val params = linkedMapOf<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isBlank()) continue
            val eqIdx = pair.indexOf('=')
            val key = (if (eqIdx >= 0) pair.substring(0, eqIdx) else pair)
                .let(::safeUrlDecode)
                .lowercase(Locale.ROOT)
            val value = if (eqIdx >= 0) safeUrlDecode(pair.substring(eqIdx + 1)) else ""
            if (key.isNotEmpty() && value.isNotEmpty()) {
                params[key] = value
            }
        }

        for (key in QUERY_PATH_KEYS) {
            val value = params[key] ?: continue
            val candidatePath = value.substringBefore('?').substringBefore('#')
            val ext = extractExtensionFromFileName(candidatePath)
            if (ext.isNotEmpty()) return ext
        }
        return ""
    }

    private fun extractExtensionFromPath(rawUri: String): String {
        val parsedPath = runCatching { URI(rawUri).path }.getOrNull()
        val pathCandidate = if (!parsedPath.isNullOrBlank()) {
            parsedPath
        } else {
            val withoutQuery = rawUri.substringBefore('?').substringBefore('#')
            safeUrlDecodePath(withoutQuery)
        }
        return extractExtensionFromFileName(pathCandidate)
    }

    internal fun extractExtensionFromFileName(pathOrName: String): String {
        val normalized = pathOrName.replace('\\', '/').trimEnd('/')
        val segment = normalized.substringAfterLast('/').trim()
        val dotIdx = segment.lastIndexOf('.')
        if (dotIdx <= 0 || dotIdx >= segment.lastIndex) return ""
        val ext = segment.substring(dotIdx + 1).lowercase(Locale.ROOT)
        return if (ext.length in 1..8 && ext.all { it.isLetterOrDigit() }) ext else ""
    }

    private fun safeUrlDecode(raw: String): String =
        runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrElse { raw }

    private fun safeUrlDecodePath(raw: String): String =
        runCatching { URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") }.getOrElse { raw }
}

data class DecodedSubtitle(
    val charsetName: String,
    val text: String,
)

object SubtitleEncodingDetector {
    private const val COMMON_CJK_CHARS =
        "，。！？：；「」『』（）—…、·《》〈〉" +
            "的一是不了我在他有這個人們來這說時來對會沒裡還經這為個大中為和要她出也得裡後自以會家可下而過天去能對小多然於心學麼之都好看起發當沒成只如事把還用第樣道想作種開美總從無情己面最女但現前些所同日手又行意動方期它頭經長兒回位分愛老因很給名法間知世什兩使身者被高已親其進此話常與活正感見明問力理點文幾定本公特做外孩相西果走將月十實向聲車全信重三機工物氣每並別真太新比才便夫再書部水像眼等體卻加電主界門利海受聽表德少克代員許先口由死安寫性馬光白或住難望教命花結樂色更拉東神記處讓母父應直字場平報友關放至張認接告入笑內英軍候民歲往何度山覺路帶萬邊變風解議做跟條演呢啊嗎吧哦啦呀哇怎誰哪你妳" +
            "这们说时来对会没里还经为个大中为和要她出也得后自以会家可下而过天去能小多然于心学么之都好看起发当没成只如事把还用第样道想作种开美总从无情己面最女但现前些所同日手又行意动方期它头经长儿回位分爱老因很给名法间知世什两使身者被高已亲其进此话常与活正感见明问力理点文几定本公特做外孩相西果走将月十实向声车全信重三机工物气每并别真太新比才便夫再书部水像眼等体却加电主界门利海受听表德少克代员许先口由死安写性马光白或住难望教命花结乐色更拉东神记处让母父应直字场平报友关放至张认接告入笑内英军候民岁往何度山觉路带万边变风解议做跟条演吗吧怎谁" +
            "试影视节繁简体欢迎线网连接剧错录传备设置选项确认取消开始结束暂停继续退出返回" +
            "字幕播放集第測試繁簡中文英語日韓動畫電影歡迎請謝"

    private val commonCjkSet: Set<Char> by lazy { COMMON_CJK_CHARS.toHashSet() }

    fun decodeToUtf8(bytes: ByteArray): DecodedSubtitle {
        if (bytes.isEmpty()) return DecodedSubtitle("UTF-8", "")

        // 1. Check BOM headers
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            val text = String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            return DecodedSubtitle("UTF-8", text)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            val text = String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            return DecodedSubtitle("UTF-16LE", text)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            val text = String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            return DecodedSubtitle("UTF-16BE", text)
        }

        // 2. Strict UTF-8 check
        val strictUtf8 = tryStrictDecode(bytes, Charsets.UTF_8)
        if (strictUtf8 != null && !strictUtf8.contains('\uFFFD')) {
            return DecodedSubtitle("UTF-8", strictUtf8)
        }

        // 3. Score Big5 vs GBK (and GB18030 if GBK encounters extra 4-byte/extension bytes)
        val candidates = listOf("Big5", "GBK", "GB18030")
            .filter { Charset.isSupported(it) }
            .map { charsetName -> evaluateCandidate(bytes, Charset.forName(charsetName)) }

        val best = candidates.maxByOrNull { it.score }
        if (best != null && (best.errorCount == 0 || best.cjkCount > 0)) {
            return DecodedSubtitle(best.charsetName, best.text)
        }

        // 4. Non-CJK single-byte fallback (e.g. Western European subtitle)
        if (Charset.isSupported("windows-1252")) {
            val cp1252 = Charset.forName("windows-1252")
            return DecodedSubtitle(cp1252.name(), String(bytes, cp1252))
        }
        return DecodedSubtitle("UTF-8", String(bytes, Charsets.UTF_8))
    }

    private data class CandidateEval(
        val charsetName: String,
        val text: String,
        val errorCount: Int,
        val cjkCount: Int,
        val score: Int,
    )

    private fun evaluateCandidate(bytes: ByteArray, charset: Charset): CandidateEval {
        val decoder = charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val input = ByteBuffer.wrap(bytes)
        val outBuf = CharBuffer.allocate((bytes.size * 2).coerceAtLeast(16))
        val sb = StringBuilder(bytes.size)
        var errorCount = 0

        while (true) {
            outBuf.clear()
            val result = decoder.decode(input, outBuf, true)
            outBuf.flip()
            sb.append(outBuf)
            if (result.isUnderflow) break
            if (result.isOverflow) continue
            if (result.isError) {
                errorCount++
                val skip = result.length().coerceAtLeast(1)
                repeat(skip) {
                    if (input.hasRemaining()) input.get()
                }
                sb.append('\uFFFD')
            }
        }
        outBuf.clear()
        decoder.flush(outBuf)
        outBuf.flip()
        sb.append(outBuf)

        val decoded = sb.toString()
        var score = -(errorCount * 100)
        var cjkCount = 0
        for (ch in decoded) {
            when {
                ch == '\uFFFD' -> score -= 40
                ch in commonCjkSet -> {
                    cjkCount++
                    score += 14
                }
                ch in '\u4E00'..'\u9FFF' -> {
                    cjkCount++
                    score += 1
                }
                ch in '\u0020'..'\u007E' || ch == '\n' || ch == '\r' || ch == '\t' -> {
                    score += 1
                }
                ch in '\uE000'..'\uF8FF' -> score -= 30
                ch in '\u0400'..'\u04FF' || ch in '\u2500'..'\u257F' -> score -= 12
                else -> score -= 2
            }
        }
        // Prefer GBK over GB18030 on exact ties so standard Simplified subtitles report "GBK"
        if (charset.name().equals("GBK", ignoreCase = true) && errorCount == 0) {
            score += 1
        }
        return CandidateEval(
            charsetName = charset.name(),
            text = decoded,
            errorCount = errorCount,
            cjkCount = cjkCount,
            score = score,
        )
    }

    private fun tryStrictDecode(bytes: ByteArray, charset: Charset): String? {
        return runCatching {
            val decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
    }
}

object SubtitleTimestampShifter {
    private val SRT_TIMING_REGEX = Regex(
        """^\s*(\d{1,3}:\d{2}:\d{2}[,.]\d{1,3})\s*-->\s*(\d{1,3}:\d{2}:\d{2}[,.]\d{1,3})(.*)$""",
    )
    private val VTT_TIMING_REGEX = Regex(
        """^\s*((?:\d{1,3}:)?\d{2}:\d{2}[.,]\d{1,3})\s*-->\s*((?:\d{1,3}:)?\d{2}:\d{2}[.,]\d{1,3})(.*)$""",
    )
    private val ASS_EVENT_REGEX = Regex(
        """^((?:Dialogue|Comment)\s*:\s*[^,]*,\s*)(\d{1,2}:\d{2}:\d{2}\.\d{1,2})(\s*,\s*)(\d{1,2}:\d{2}:\d{2}\.\d{1,2})(,.*)$""",
        RegexOption.IGNORE_CASE,
    )

    fun shiftSubtitleTimestamps(
        content: String,
        extensionHint: String = "",
        offsetMs: Long,
    ): String {
        if (offsetMs == 0L || content.isEmpty()) return content
        val format = resolveFormat(content, extensionHint)
        val lineBreak = if (content.contains("\r\n")) "\r\n" else "\n"
        val endsWithNewline = content.endsWith("\n")
        val lines = content.split(Regex("\r?\n"))
        val shifted = lines.map { line ->
            when (format) {
                SubtitleFormat.ASS -> shiftAssLine(line, offsetMs)
                SubtitleFormat.VTT -> shiftVttLine(line, offsetMs)
                SubtitleFormat.SRT -> shiftSrtLine(line, offsetMs)
            }
        }
        val joined = shifted.joinToString(lineBreak)
        return if (endsWithNewline && !joined.endsWith(lineBreak)) "$joined$lineBreak" else joined
    }

    private enum class SubtitleFormat { SRT, VTT, ASS }

    private fun resolveFormat(content: String, extensionHint: String): SubtitleFormat {
        return when (extensionHint.lowercase(Locale.ROOT).trimStart('.')) {
            "ass", "ssa" -> SubtitleFormat.ASS
            "vtt" -> SubtitleFormat.VTT
            "srt" -> SubtitleFormat.SRT
            else -> {
                val head = content.take(512)
                when {
                    head.contains("WEBVTT", ignoreCase = true) -> SubtitleFormat.VTT
                    head.contains("[Script Info]", ignoreCase = true) ||
                        head.contains("Dialogue:", ignoreCase = true) -> SubtitleFormat.ASS
                    else -> SubtitleFormat.SRT
                }
            }
        }
    }

    private fun shiftSrtLine(line: String, offsetMs: Long): String {
        val match = SRT_TIMING_REGEX.matchEntire(line) ?: return line
        val startMs = parseSrtOrVttMillis(match.groupValues[1]) ?: return line
        val endMs = parseSrtOrVttMillis(match.groupValues[2]) ?: return line
        val suffix = match.groupValues[3]
        val newStart = (startMs + offsetMs).coerceAtLeast(0L)
        val newEnd = (endMs + offsetMs).coerceAtLeast(newStart)
        return "${formatSrtMillis(newStart)} --> ${formatSrtMillis(newEnd)}$suffix"
    }

    private fun shiftVttLine(line: String, offsetMs: Long): String {
        val match = VTT_TIMING_REGEX.matchEntire(line) ?: return line
        val startMs = parseSrtOrVttMillis(match.groupValues[1]) ?: return line
        val endMs = parseSrtOrVttMillis(match.groupValues[2]) ?: return line
        val suffix = match.groupValues[3]
        val newStart = (startMs + offsetMs).coerceAtLeast(0L)
        val newEnd = (endMs + offsetMs).coerceAtLeast(newStart)
        return "${formatVttMillis(newStart)} --> ${formatVttMillis(newEnd)}$suffix"
    }

    private fun shiftAssLine(line: String, offsetMs: Long): String {
        val match = ASS_EVENT_REGEX.matchEntire(line) ?: return line
        val prefix = match.groupValues[1]
        val startMs = parseAssMillis(match.groupValues[2]) ?: return line
        val midComma = match.groupValues[3]
        val endMs = parseAssMillis(match.groupValues[4]) ?: return line
        val suffix = match.groupValues[5]
        val newStart = (startMs + offsetMs).coerceAtLeast(0L)
        val newEnd = (endMs + offsetMs).coerceAtLeast(newStart)
        return "$prefix${formatAssMillis(newStart)}$midComma${formatAssMillis(newEnd)}$suffix"
    }

    internal fun parseSrtOrVttMillis(token: String): Long? {
        val clean = token.trim().replace(',', '.')
        val dotParts = clean.split('.')
        if (dotParts.size != 2) return null
        val hmsParts = dotParts[0].split(':')
        val msStr = dotParts[1].padEnd(3, '0').take(3)
        val ms = msStr.toLongOrNull() ?: return null
        return when (hmsParts.size) {
            3 -> {
                val h = hmsParts[0].toLongOrNull() ?: return null
                val m = hmsParts[1].toLongOrNull() ?: return null
                val s = hmsParts[2].toLongOrNull() ?: return null
                ((h * 3600L) + (m * 60L) + s) * 1000L + ms
            }
            2 -> {
                val m = hmsParts[0].toLongOrNull() ?: return null
                val s = hmsParts[1].toLongOrNull() ?: return null
                ((m * 60L) + s) * 1000L + ms
            }
            else -> null
        }
    }

    internal fun parseAssMillis(token: String): Long? {
        val clean = token.trim()
        val dotParts = clean.split('.')
        if (dotParts.size != 2) return null
        val hmsParts = dotParts[0].split(':')
        if (hmsParts.size != 3) return null
        val h = hmsParts[0].toLongOrNull() ?: return null
        val m = hmsParts[1].toLongOrNull() ?: return null
        val s = hmsParts[2].toLongOrNull() ?: return null
        val cs = dotParts[1].padEnd(2, '0').take(2).toLongOrNull() ?: return null
        return ((h * 3600L) + (m * 60L) + s) * 1000L + (cs * 10L)
    }

    internal fun formatSrtMillis(millis: Long): String {
        val safe = millis.coerceAtLeast(0L)
        val h = safe / 3_600_000L
        val m = (safe % 3_600_000L) / 60_000L
        val s = (safe % 60_000L) / 1000L
        val ms = safe % 1000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, ms)
    }

    internal fun formatVttMillis(millis: Long): String {
        val safe = millis.coerceAtLeast(0L)
        val h = safe / 3_600_000L
        val m = (safe % 3_600_000L) / 60_000L
        val s = (safe % 60_000L) / 1000L
        val ms = safe % 1000L
        return String.format(Locale.US, "%02d:%02d:%02d.%03d", h, m, s, ms)
    }

    internal fun formatAssMillis(millis: Long): String {
        val safe = millis.coerceAtLeast(0L)
        val h = safe / 3_600_000L
        val m = (safe % 3_600_000L) / 60_000L
        val s = (safe % 60_000L) / 1000L
        val cs = (safe % 1000L) / 10L
        return String.format(Locale.US, "%d:%02d:%02d.%02d", h, m, s, cs)
    }
}

object SubtitleCacheProcessor {
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    /**
     * Pure-JVM helper to transcode a local subtitle file (Big5/GBK/UTF-16/UTF-8)
     * into a cached UTF-8 file with optional timestamp delay applied.
     */
    fun transcodeFileToUtf8Cache(
        sourceFile: File,
        cacheSubtitlesDir: File,
        delayMs: Long = 0L,
        extensionHint: String? = null,
    ): File {
        val bytes = sourceFile.readBytes()
        val ext = (extensionHint?.takeIf { it.isNotBlank() }
            ?: MediaUriExtensionResolver.extractExtensionFromFileName(sourceFile.name)
                .ifBlank { "srt" })
            .lowercase(Locale.ROOT)
        return writeProcessedBytesToCache(
            cacheKey = "${sourceFile.absolutePath}:${sourceFile.lastModified()}",
            rawBytes = bytes,
            cacheSubtitlesDir = cacheSubtitlesDir,
            ext = ext,
            delayMs = delayMs,
        )
    }

    suspend fun preparePlayableSubtitles(
        context: Context,
        tracks: List<SubtitleTrack>,
        delayMs: Long,
        httpHeaders: Map<String, String> = emptyMap(),
    ): List<SubtitleTrack> = withContext(Dispatchers.IO) {
        if (tracks.isEmpty()) return@withContext emptyList()
        val subCacheDir = File(context.cacheDir, "subtitles").apply { mkdirs() }
        pruneOldCacheFiles(subCacheDir)

        tracks.map { track ->
            if (track.isEmbedded) return@map track
            val rawUri = track.uri.trim()
            if (rawUri.isEmpty()) return@map track

            val ext = MediaUriExtensionResolver
                .extractExtension(rawUri, track.label)
                .ifBlank { "srt" }

            val isHttp = rawUri.startsWith("http://", ignoreCase = true) ||
                rawUri.startsWith("https://", ignoreCase = true)

            if (isHttp && delayMs == 0L) {
                return@map track
            }

            runCatching {
                val rawBytes: ByteArray? = when {
                    isHttp -> fetchRemoteSubtitleBytes(rawUri, httpHeaders)
                    rawUri.startsWith("content://", ignoreCase = true) -> {
                        context.contentResolver.openInputStream(Uri.parse(rawUri))?.use { it.readBytes() }
                    }
                    else -> {
                        val localPath = ExternalPlayerRouting.extractLocalFilePath(rawUri) ?: rawUri
                        val file = File(localPath)
                        if (file.exists() && file.canRead() && file.length() > 0L) {
                            file.readBytes()
                        } else {
                            null
                        }
                    }
                }
                if (rawBytes == null || rawBytes.isEmpty()) {
                    track
                } else {
                    val cachedFile = writeProcessedBytesToCache(
                        cacheKey = rawUri,
                        rawBytes = rawBytes,
                        cacheSubtitlesDir = subCacheDir,
                        ext = ext,
                        delayMs = delayMs,
                    )
                    track.copy(uri = ExternalPlayerRouting.toFileTripleSlashUri(cachedFile.absolutePath))
                }
            }.getOrElse { track }
        }
    }

    private fun fetchRemoteSubtitleBytes(url: String, headers: Map<String, String>): ByteArray? {
        val requestBuilder = Request.Builder().url(url).get()
        headers.forEach { (k, v) ->
            if (k.isNotBlank()) requestBuilder.addHeader(k, v)
        }
        return httpClient.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) return null
            val bytes = response.body?.bytes() ?: return null
            // Guard against misconfigured server returning huge binary blobs
            if (bytes.size > 10 * 1024 * 1024) return null
            bytes
        }
    }

    private fun writeProcessedBytesToCache(
        cacheKey: String,
        rawBytes: ByteArray,
        cacheSubtitlesDir: File,
        ext: String,
        delayMs: Long,
    ): File {
        cacheSubtitlesDir.mkdirs()
        val decoded = SubtitleEncodingDetector.decodeToUtf8(rawBytes)
        val shifted = SubtitleTimestampShifter.shiftSubtitleTimestamps(
            content = decoded.text,
            extensionHint = ext,
            offsetMs = delayMs,
        )
        val hash = sha256Short(cacheKey)
        val outFile = File(cacheSubtitlesDir, "sub_${hash}_${delayMs}.$ext")
        outFile.writeText(shifted, Charsets.UTF_8)
        return outFile
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    private fun pruneOldCacheFiles(dir: File) {
        runCatching {
            val files = dir.listFiles()?.filter { it.isFile } ?: return
            if (files.size <= 48) return
            files.sortedBy { it.lastModified() }
                .take(files.size - 32)
                .forEach { it.delete() }
        }
    }
}
