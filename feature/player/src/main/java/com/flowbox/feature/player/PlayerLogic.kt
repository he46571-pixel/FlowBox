package com.flowbox.feature.player

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.flowbox.core.model.PlaybackItem
import com.flowbox.core.model.PlaybackSourceType
import com.flowbox.core.model.SubtitleTrack
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

object PlayerSpeedCycle {
    val SPEED_PRESETS: List<Float> = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f)

    fun nextSpeed(currentSpeed: Float): Float {
        val currentIdx = SPEED_PRESETS.indexOfFirst { abs(it - currentSpeed) < 0.05f }
        if (currentIdx == -1) return 1.0f
        return SPEED_PRESETS[(currentIdx + 1) % SPEED_PRESETS.size]
    }

    fun formatSpeedLabel(speed: Float): String {
        val rounded = (speed * 100f).roundToLong() / 100f
        return if (rounded % 1.0f == 0f) {
            "${rounded.toInt()}.0x"
        } else if ((rounded * 10f) % 1.0f == 0f) {
            String.format(Locale.US, "%.1fx", rounded)
        } else {
            String.format(Locale.US, "%.2fx", rounded)
        }
    }
}

object SeekMath {
    const val SKIP_INTRO_MS: Long = 85_000L

    fun clampSeekPosition(positionMs: Long, durationMs: Long): Long {
        if (durationMs <= 0L) return positionMs.coerceAtLeast(0L)
        return positionMs.coerceIn(0L, durationMs)
    }

    fun computeSkipIntroTarget(
        positionMs: Long,
        durationMs: Long,
        skipMs: Long = SKIP_INTRO_MS,
    ): Long = clampSeekPosition(positionMs.coerceAtLeast(0L) + skipMs, durationMs)

    fun computeHorizontalDragSeekTarget(
        startPositionMs: Long,
        dragDeltaPx: Float,
        containerWidthPx: Float,
        durationMs: Long,
    ): Long {
        if (containerWidthPx <= 0f || durationMs <= 0L) return startPositionMs.coerceAtLeast(0L)
        // Full-width swipe scrubs 90s for long videos, or full duration for short clips.
        val scrubWindowMs = minOf(durationMs, 90_000L).coerceAtLeast(15_000L)
        val deltaMs = ((dragDeltaPx / containerWidthPx) * scrubWindowMs).roundToLong()
        return clampSeekPosition(startPositionMs + deltaMs, durationMs)
    }

    fun formatTimestamp(millis: Long): String {
        val totalSeconds = (millis.coerceAtLeast(0L) / 1000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}

object ResumePolicy {
    const val MIN_RESUME_MS: Long = 3_000L
    const val END_GUARD_MS: Long = 5_000L

    fun resolveResumePosition(
        savedPositionMs: Long,
        fallbackItemPositionMs: Long,
        durationMs: Long,
    ): Long? {
        val candidate = if (savedPositionMs > 0L) savedPositionMs else fallbackItemPositionMs
        if (candidate < MIN_RESUME_MS) return null
        if (durationMs > 0L && candidate >= (durationMs - END_GUARD_MS).coerceAtLeast(MIN_RESUME_MS)) {
            return null
        }
        return candidate
    }
}

enum class PlayerAspectMode(val label: String) {
    FIT("適應螢幕"),
    ZOOM("填滿裁切"),
    FILL("全螢幕拉伸");

    fun next(): PlayerAspectMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

sealed interface ExternalPlayerTarget {
    data class LocalFileProviderTarget(val filePath: String) : ExternalPlayerTarget
    data class DirectStreamTarget(val uri: String) : ExternalPlayerTarget
}

sealed interface ExternalSubtitleTarget {
    data class LocalFileProviderTarget(val filePath: String) : ExternalSubtitleTarget
    data class DirectUriTarget(val uri: String) : ExternalSubtitleTarget
}

object ExternalPlayerRouting {
    private const val VLC_PACKAGE = "org.videolan.vlc"

    fun extractLocalFilePath(rawUri: String): String? {
        var cur = rawUri.trim()
        if (cur.isEmpty()) return null
        if (cur.startsWith("http://", ignoreCase = true) ||
            cur.startsWith("https://", ignoreCase = true) ||
            cur.startsWith("content://", ignoreCase = true)
        ) {
            return null
        }
        while (cur.startsWith("file:", ignoreCase = true) || cur.startsWith("/file:", ignoreCase = true)) {
            val withoutLeadingSlash = cur.trimStart('/')
            if (!withoutLeadingSlash.startsWith("file:", ignoreCase = true)) break
            val parsedPath = runCatching { java.net.URI(withoutLeadingSlash).path }.getOrNull()
            cur = if (!parsedPath.isNullOrBlank() &&
                !parsedPath.startsWith("/file:", ignoreCase = true) &&
                !parsedPath.startsWith("file:", ignoreCase = true)
            ) {
                parsedPath
            } else {
                val stripped = withoutLeadingSlash.substring(5).trimStart('/')
                if (stripped.startsWith("file:", ignoreCase = true) ||
                    stripped.startsWith("/file:", ignoreCase = true)
                ) {
                    stripped
                } else {
                    "/${decodePercentEncodedUtf8(stripped)}"
                }
            }
        }
        val cleaned = if (cur.startsWith("/")) decodePercentEncodedUtf8(cur) else cur
        return cleaned.takeIf { it.isNotBlank() }
    }

    private fun decodePercentEncodedUtf8(input: String): String {
        if (!input.contains('%')) return input
        val out = ArrayList<Byte>(input.length)
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '%' && i + 2 < input.length) {
                val hex = input.substring(i + 1, i + 3)
                val byteVal = hex.toIntOrNull(16)
                if (byteVal != null) {
                    out.add(byteVal.toByte())
                    i += 3
                    continue
                }
            }
            if (out.isNotEmpty()) {
                sb.append(String(out.toByteArray(), Charsets.UTF_8))
                out.clear()
            }
            sb.append(ch)
            i++
        }
        if (out.isNotEmpty()) {
            sb.append(String(out.toByteArray(), Charsets.UTF_8))
        }
        return sb.toString()
    }

    fun normalizePlayableUri(rawUri: String): String {
        val trimmed = rawUri.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("content://", ignoreCase = true)
        ) {
            return trimmed
        }
        val localPath = extractLocalFilePath(trimmed) ?: return trimmed
        return toFileTripleSlashUri(localPath)
    }

    fun toFileTripleSlashUri(filePath: String): String {
        val file = File(filePath)
        val abs = file.absolutePath
        return runCatching {
            java.net.URI("file", "", abs, null).toASCIIString()
        }.getOrElse {
            "file://$abs"
        }
    }

    fun resolveExternalTarget(
        item: PlaybackItem,
        resolvedRemoteUrl: String?,
    ): ExternalPlayerTarget {
        val candidate = resolvedRemoteUrl?.takeIf { it.isNotBlank() } ?: item.uri.trim()
        val isHttp = candidate.startsWith("http://", ignoreCase = true) ||
            candidate.startsWith("https://", ignoreCase = true)
        val isContent = candidate.startsWith("content://", ignoreCase = true)
        if (isHttp || isContent) {
            return ExternalPlayerTarget.DirectStreamTarget(candidate)
        }
        val isLocalSource = item.sourceType == PlaybackSourceType.LOCAL_FILE ||
            item.sourceType == PlaybackSourceType.TORRENT_SEQUENTIAL ||
            candidate.startsWith("file:", ignoreCase = true) ||
            candidate.startsWith("/file:", ignoreCase = true) ||
            candidate.startsWith("/")
        if (isLocalSource) {
            val filePath = extractLocalFilePath(candidate) ?: candidate
            return ExternalPlayerTarget.LocalFileProviderTarget(filePath)
        }
        return ExternalPlayerTarget.DirectStreamTarget(candidate)
    }

    fun resolveExternalSubtitleTarget(
        subtitles: List<SubtitleTrack>,
        preferredSubtitleId: String? = null,
    ): ExternalSubtitleTarget? {
        val externalTracks = subtitles.filter { !it.isEmbedded && it.uri.isNotBlank() }
        if (externalTracks.isEmpty()) return null
        val chosen = preferredSubtitleId?.let { id -> externalTracks.firstOrNull { it.id == id } }
            ?: externalTracks.first()
        val raw = chosen.uri.trim()
        if (raw.startsWith("http://", ignoreCase = true) ||
            raw.startsWith("https://", ignoreCase = true) ||
            raw.startsWith("content://", ignoreCase = true)
        ) {
            return ExternalSubtitleTarget.DirectUriTarget(raw)
        }
        val localPath = extractLocalFilePath(raw) ?: return null
        return ExternalSubtitleTarget.LocalFileProviderTarget(localPath)
    }

    fun launchExternalVlcOrChooser(
        context: Context,
        item: PlaybackItem,
        resolvedRemoteUrl: String?,
        subtitles: List<SubtitleTrack> = item.subtitleTracks,
        preferredSubtitleId: String? = null,
    ): Result<Unit> = runCatching {
        val target = resolveExternalTarget(item, resolvedRemoteUrl)
        val mime = item.mimeType?.takeIf { it.isNotBlank() } ?: "video/*"
        val contentUri: Uri = when (target) {
            is ExternalPlayerTarget.LocalFileProviderTarget -> {
                val file = File(target.filePath)
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file,
                )
            }
            is ExternalPlayerTarget.DirectStreamTarget -> Uri.parse(target.uri)
        }

        val subtitleUri: Uri? = when (
            val subTarget = resolveExternalSubtitleTarget(subtitles, preferredSubtitleId)
        ) {
            is ExternalSubtitleTarget.LocalFileProviderTarget -> {
                val subFile = File(subTarget.filePath)
                if (subFile.exists() && subFile.isFile) {
                    runCatching {
                        FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            subFile,
                        )
                    }.getOrNull()
                } else {
                    null
                }
            }
            is ExternalSubtitleTarget.DirectUriTarget -> Uri.parse(subTarget.uri)
            null -> null
        }

        val sharedClipData = ClipData.newRawUri(item.title, contentUri).apply {
            if (subtitleUri != null) {
                addItem(ClipData.Item(subtitleUri))
            }
        }

        val vlcIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, mime)
            putExtra("title", item.title)
            if (subtitleUri != null) {
                putExtra("subtitles_location", subtitleUri)
            }
            clipData = sharedClipData
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            setPackage(VLC_PACKAGE)
        }
        val canOpenVlcDirectly = vlcIntent.resolveActivity(context.packageManager) != null
        if (canOpenVlcDirectly) {
            if (subtitleUri != null && subtitleUri.scheme == "content") {
                runCatching {
                    context.grantUriPermission(
                        VLC_PACKAGE,
                        subtitleUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
            }
            context.startActivity(vlcIntent)
            return@runCatching
        }

        val genericIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, mime)
            putExtra("title", item.title)
            if (subtitleUri != null) {
                putExtra("subtitles_location", subtitleUri)
            }
            clipData = sharedClipData
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(genericIntent, "選擇外部播放器").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(chooser)
        } catch (_: ActivityNotFoundException) {
            error("找不到可用的外部播放器（如 VLC 或 MX Player）")
        }
    }
}

data class EpisodeNeighbors(
    val previous: PlaybackItem? = null,
    val next: PlaybackItem? = null,
    val currentIndex: Int = -1,
    val totalCount: Int = 0,
)

enum class PlayQueueLoopMode(val label: String) {
    SEQUENTIAL("順序連播"),
    LIST_LOOP("列表循環"),
    SINGLE_LOOP("單曲循環"),
    SHUFFLE("隨機播放");

    fun next(): PlayQueueLoopMode = when (this) {
        SEQUENTIAL -> LIST_LOOP
        LIST_LOOP -> SINGLE_LOOP
        SINGLE_LOOP -> SHUFFLE
        SHUFFLE -> SEQUENTIAL
    }
}

object EpisodeNavigator {
    val VIDEO_EXTENSIONS: Set<String> = setOf(
        "mp4", "mkv", "webm", "mov", "avi", "m4v", "ts", "m2ts", "flv", "wmv", "3gp",
    )
    val AUDIO_EXTENSIONS: Set<String> = setOf(
        "mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma", "alac",
    )
    val SUBTITLE_EXTENSIONS: Set<String> = setOf("srt", "vtt", "ass", "ssa")

    fun naturalCompare(a: String, b: String): Int {
        var ia = 0
        var ib = 0
        val lenA = a.length
        val lenB = b.length

        while (ia < lenA && ib < lenB) {
            val ca = a[ia]
            val cb = b[ib]
            val isDigitA = ca in '0'..'9'
            val isDigitB = cb in '0'..'9'

            if (isDigitA && isDigitB) {
                val startA = ia
                val startB = ib
                while (ia < lenA && a[ia] in '0'..'9') ia++
                while (ib < lenB && b[ib] in '0'..'9') ib++

                val numA = a.substring(startA, ia)
                val numB = b.substring(startB, ib)
                val trimmedA = numA.trimStart('0')
                val trimmedB = numB.trimStart('0')

                if (trimmedA.length != trimmedB.length) {
                    return trimmedA.length.compareTo(trimmedB.length)
                }
                val valCmp = trimmedA.compareTo(trimmedB)
                if (valCmp != 0) return valCmp
                if (numA.length != numB.length) {
                    return numA.length.compareTo(numB.length)
                }
            } else if (isDigitA != isDigitB) {
                return if (isDigitA) -1 else 1
            } else {
                val lowerCmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (lowerCmp != 0) return lowerCmp
                ia++
                ib++
            }
        }
        return (lenA - ia).compareTo(lenB - ib)
    }

    fun isSubtitleStemMatch(videoStem: String, subtitleStem: String): Boolean {
        if (videoStem.isEmpty() || subtitleStem.isEmpty()) return false
        if (subtitleStem.equals(videoStem, ignoreCase = true)) return true
        if (!subtitleStem.startsWith(videoStem, ignoreCase = true)) return false
        val boundary = subtitleStem[videoStem.length]
        return boundary == '.' || boundary == '_' || boundary == '-' ||
            boundary == ' ' || boundary == '[' || boundary == '('
    }

    fun discoverLocalSiblingSubtitles(targetUri: String, originalUri: String = targetUri): List<SubtitleTrack> {
        val localPath = ExternalPlayerRouting.extractLocalFilePath(originalUri)
            ?: ExternalPlayerRouting.extractLocalFilePath(targetUri)
            ?: return emptyList()
        val videoFile = File(localPath)
        val parent = videoFile.parentFile ?: return emptyList()
        if (!parent.exists() || !parent.isDirectory) return emptyList()
        val baseName = videoFile.nameWithoutExtension
        return parent.listFiles()
            ?.filter { f ->
                f.isFile &&
                    f.extension.lowercase(Locale.ROOT) in SUBTITLE_EXTENSIONS &&
                    isSubtitleStemMatch(baseName, f.nameWithoutExtension)
            }
            ?.sortedWith { f1, f2 ->
                val lenCmp = f1.name.length.compareTo(f2.name.length)
                if (lenCmp != 0) lenCmp else naturalCompare(f1.name, f2.name)
            }
            ?.map { sub ->
                SubtitleTrack(
                    id = "local_sub_${sub.name}",
                    label = sub.name,
                    uri = ExternalPlayerRouting.toFileTripleSlashUri(sub.absolutePath),
                    isEmbedded = false,
                )
            }
            .orEmpty()
    }

    fun discoverLocalSiblingVideos(currentItem: PlaybackItem): List<PlaybackItem> {
        val localPath = ExternalPlayerRouting.extractLocalFilePath(currentItem.uri) ?: return emptyList()
        val currentFile = File(localPath)
        val parent = currentFile.parentFile ?: return emptyList()
        if (!parent.exists() || !parent.isDirectory) return emptyList()

        val isAudioItem = currentFile.extension.lowercase(Locale.ROOT) in AUDIO_EXTENSIONS ||
            currentItem.mimeType?.startsWith("audio/") == true
        val allowedExts = if (isAudioItem) AUDIO_EXTENSIONS else VIDEO_EXTENSIONS

        val siblingFiles = parent.listFiles()
            ?.filter { f ->
                f.isFile &&
                    f.extension.lowercase(Locale.ROOT) in allowedExts &&
                    (!f.name.startsWith(".") || f.absolutePath == currentFile.absolutePath)
            }
            ?.sortedWith { a, b -> naturalCompare(a.name, b.name) }
            .orEmpty()

        if (siblingFiles.isEmpty()) return emptyList()

        return siblingFiles.map { file ->
            val fileUri = ExternalPlayerRouting.toFileTripleSlashUri(file.absolutePath)
            val sidecarSubs = if (isAudioItem) emptyList() else discoverLocalSiblingSubtitles(fileUri, fileUri)
            if (file.absolutePath == currentFile.absolutePath) {
                val mergedSubs = (currentItem.subtitleTracks + sidecarSubs).distinctBy { it.uri }
                currentItem.copy(subtitleTracks = mergedSubs)
            } else {
                PlaybackItem(
                    id = file.absolutePath,
                    title = file.name,
                    uri = fileUri,
                    sourceType = PlaybackSourceType.LOCAL_FILE,
                    mimeType = if (isAudioItem) inferAudioMime(file.extension) else inferVideoMime(file.extension),
                    subtitleTracks = sidecarSubs,
                )
            }
        }
    }

    fun pickNextTrack(
        episodes: List<PlaybackItem>,
        currentItem: PlaybackItem,
        mode: PlayQueueLoopMode,
        playedIds: Set<String> = emptySet(),
        randomIndexProvider: (Int) -> Int = { bound -> kotlin.random.Random.nextInt(bound) },
    ): PlaybackItem? {
        if (episodes.isEmpty()) return if (mode == PlayQueueLoopMode.SINGLE_LOOP || mode == PlayQueueLoopMode.LIST_LOOP) currentItem else null
        val neighbors = resolveNeighbors(episodes, currentItem)
        val currentIdx = neighbors.currentIndex
        return when (mode) {
            PlayQueueLoopMode.SINGLE_LOOP -> episodes.getOrNull(currentIdx) ?: currentItem
            PlayQueueLoopMode.SEQUENTIAL -> neighbors.next
            PlayQueueLoopMode.LIST_LOOP -> {
                if (neighbors.next != null) {
                    neighbors.next
                } else {
                    episodes.firstOrNull() ?: currentItem
                }
            }
            PlayQueueLoopMode.SHUFFLE -> {
                if (episodes.size == 1) return episodes.first()
                val currentId = episodes.getOrNull(currentIdx)?.id ?: currentItem.id
                val unplayedPool = episodes.filter { it.id != currentId && it.id !in playedIds }
                val candidates = unplayedPool.ifEmpty { episodes.filter { it.id != currentId } }
                if (candidates.isEmpty()) episodes.first() else candidates[randomIndexProvider(candidates.size).coerceIn(0, candidates.lastIndex)]
            }
        }
    }

    private fun inferAudioMime(ext: String): String = when (ext.lowercase(Locale.ROOT)) {
        "mp3" -> "audio/mpeg"
        "m4a", "aac" -> "audio/mp4"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "ogg" -> "audio/ogg"
        "opus" -> "audio/opus"
        else -> "audio/*"
    }

    fun resolveNeighbors(
        episodes: List<PlaybackItem>,
        currentItem: PlaybackItem,
    ): EpisodeNeighbors {
        if (episodes.isEmpty()) return EpisodeNeighbors()
        val currentPath = ExternalPlayerRouting.extractLocalFilePath(currentItem.uri)
        val idx = episodes.indexOfFirst { candidate ->
            candidate.id == currentItem.id ||
                (currentPath != null &&
                    ExternalPlayerRouting.extractLocalFilePath(candidate.uri) == currentPath) ||
                (currentItem.remoteAccountId != null &&
                    currentItem.remotePath != null &&
                    candidate.remoteAccountId == currentItem.remoteAccountId &&
                    candidate.remotePath == currentItem.remotePath)
        }
        if (idx < 0) return EpisodeNeighbors(totalCount = episodes.size)
        return EpisodeNeighbors(
            previous = episodes.getOrNull(idx - 1),
            next = episodes.getOrNull(idx + 1),
            currentIndex = idx,
            totalCount = episodes.size,
        )
    }

    private fun inferVideoMime(ext: String): String = when (ext.lowercase(Locale.ROOT)) {
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "avi" -> "video/x-msvideo"
        "ts", "m2ts" -> "video/mp2t"
        else -> "video/*"
    }
}

data class AbLoopState(
    val pointAMs: Long? = null,
    val pointBMs: Long? = null,
) {
    val isActive: Boolean
        get() = pointAMs != null && pointBMs != null && pointBMs > pointAMs
}

sealed interface AbPointResult {
    data class Updated(val state: AbLoopState) : AbPointResult
    data class Invalid(val reason: String) : AbPointResult
}

object AbRepeatMath {
    const val MIN_LOOP_SPAN_MS: Long = 500L

    fun setPointA(positionMs: Long, durationMs: Long): AbPointResult {
        val clamped = SeekMath.clampSeekPosition(positionMs, durationMs)
        if (durationMs > MIN_LOOP_SPAN_MS && clamped >= durationMs - MIN_LOOP_SPAN_MS) {
            return AbPointResult.Invalid("影片結尾附近無法設定 A 點")
        }
        return AbPointResult.Updated(AbLoopState(pointAMs = clamped, pointBMs = null))
    }

    fun setPointB(pointAMs: Long, positionMs: Long, durationMs: Long): AbPointResult {
        val clampedB = SeekMath.clampSeekPosition(positionMs, durationMs)
        if (clampedB - pointAMs < MIN_LOOP_SPAN_MS) {
            return AbPointResult.Invalid("B 點需晚於 A 點至少 0.5 秒")
        }
        return AbPointResult.Updated(AbLoopState(pointAMs = pointAMs, pointBMs = clampedB))
    }

    fun shouldLoopBack(
        positionMs: Long,
        state: AbLoopState,
        isEnded: Boolean = false,
    ): Boolean {
        val b = state.pointBMs ?: return false
        if (!state.isActive) return false
        return isEnded || positionMs >= b
    }
}

enum class SleepTimerOption(
    val label: String,
    val durationMs: Long?,
) {
    OFF("關閉", null),
    MIN_15("15 分", 15 * 60_000L),
    MIN_30("30 分", 30 * 60_000L),
    MIN_60("60 分", 60 * 60_000L),
    END_OF_EPISODE("播完本集", null),
}

object SleepTimerFormatter {
    fun formatBadge(option: SleepTimerOption, remainingMs: Long): String = when (option) {
        SleepTimerOption.OFF -> ""
        SleepTimerOption.END_OF_EPISODE -> "播完本集"
        SleepTimerOption.MIN_15,
        SleepTimerOption.MIN_30,
        SleepTimerOption.MIN_60 -> SeekMath.formatTimestamp(remainingMs.coerceAtLeast(0L))
    }
}

object LoudnessBoostMath {
    const val MIN_PERCENT: Int = 100
    const val MAX_PERCENT: Int = 200
    const val MAX_GAIN_MB: Int = 1000

    fun percentToGainMb(percent: Int): Int {
        val clamped = percent.coerceIn(MIN_PERCENT, MAX_PERCENT)
        return (((clamped - MIN_PERCENT) / 100f) * MAX_GAIN_MB).roundToInt()
    }
}

object PipMath {
    private const val MIN_RATIO = 0.42f
    private const val MAX_RATIO = 2.38f

    fun clampAspectRatio(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 16 to 9
        val ratio = width.toFloat() / height.toFloat()
        return when {
            ratio > MAX_RATIO -> 238 to 100
            ratio < MIN_RATIO -> 42 to 100
            else -> width to height
        }
    }
}

data class ConcisePlaybackError(
    val title: String,
    val detail: String,
)

object PlaybackErrorFormatter {
    private val URL_WITH_QUERY_REGEX = Regex("""https?://[^\s]+|file://[^\s]+|/file:[^\s]+""")

    fun format(rawMessage: String?, errorCodeName: String? = null): ConcisePlaybackError {
        val sanitized = sanitizeRawErrorText(rawMessage)
        val codeSuffix = errorCodeName?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        val combined = listOfNotNull(sanitized.takeIf { it.isNotBlank() }, errorCodeName).joinToString(" ")
        val lower = combined.lowercase(Locale.ROOT)

        val friendlyTitle = when {
            lower.contains("decoder") || lower.contains("codec") || lower.contains("format") ->
                "影片編碼或格式不支援"
            lower.contains("io_network") || lower.contains("timeout") || lower.contains("connect") ||
                lower.contains("http") ->
                "串流連線中斷或逾時"
            lower.contains("file_not_found") || lower.contains("enoent") || lower.contains("permission") ->
                "找不到檔案或無讀取權限"
            else -> "無法播放此影音"
        }

        val detailBody = when {
            sanitized.isNotBlank() -> sanitized
            lower.contains("decoder") || lower.contains("codec") ->
                "裝置硬體解碼失敗，可嘗試重試或改用「外開 VLC」播放。"
            lower.contains("network") || lower.contains("timeout") ->
                "請確認網路或 NAS 伺服器連線後再試一次。"
            else -> "請點擊「重試」或使用「外開 VLC」開啟。"
        }

        val fullDetail = if (codeSuffix.isNotEmpty() && !detailBody.contains(errorCodeName.orEmpty())) {
            "$detailBody$codeSuffix"
        } else {
            detailBody
        }.take(140)

        return ConcisePlaybackError(title = friendlyTitle, detail = fullDetail)
    }

    internal fun sanitizeRawErrorText(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val redacted = URL_WITH_QUERY_REGEX.replace(raw.trim()) { match ->
            val token = match.value
            val beforeQuery = token.substringBefore('?')
            val hostOrFile = beforeQuery.substringAfterLast('/').ifBlank {
                beforeQuery.substringAfter("://").substringBefore('/')
            }
            if (hostOrFile.isNotBlank()) "[${hostOrFile.take(36)}]" else "[串流路徑]"
        }
        return redacted.replace(Regex("""\s+"""), " ").trim().take(120)
    }
}

object SubtitleDelayFormatter {
    fun formatDelaySeconds(delayMs: Long): String {
        if (delayMs == 0L) return "0.0s"
        val delaySec = delayMs / 1000.0
        return if (delayMs > 0L) {
            String.format(Locale.US, "+%.1fs", delaySec)
        } else {
            String.format(Locale.US, "%.1fs", delaySec)
        }
    }
}
