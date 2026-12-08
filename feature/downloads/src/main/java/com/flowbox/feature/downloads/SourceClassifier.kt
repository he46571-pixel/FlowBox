package com.flowbox.feature.downloads

import com.flowbox.core.model.DownloadSourceType
import com.flowbox.core.model.MediaFormatOption
import com.flowbox.core.model.SchedulePolicy
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

object SourceClassifier {

    private val directFileExtensions = setOf(
        "mp4", "mkv", "webm", "mov", "avi", "flv", "ts", "m4v", "3gp", "wmv", "mpg", "mpeg",
        "mp3", "m4a", "flac", "opus", "wav", "aac", "ogg",
        "zip", "rar", "7z", "tar", "gz", "apk", "pdf", "iso", "dmg",
        "epub", "mobi", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "txt",
        "srt", "ass", "vtt", "png", "jpg", "jpeg", "webp", "gif",
    )

    private val ytDlpHostHints = setOf(
        "youtube.com", "youtu.be", "music.youtube.com",
        "instagram.com", "tiktok.com", "vm.tiktok.com",
        "twitter.com", "x.com", "t.co",
        "bilibili.com", "b23.tv",
        "facebook.com", "fb.watch",
        "vimeo.com", "twitch.tv", "clips.twitch.tv",
        "dailymotion.com", "soundcloud.com", "reddit.com", "v.redd.it",
        "threads.net", "threads.com", "nicovideo.jp",
        "xiaohongshu.com", "xhslink.com", "douyin.com", "iesdouyin.com",
        "weibo.com", "kuaishou.com", "vk.com", "ok.ru", "rutube.ru",
        "streamable.com", "rumble.com", "odysee.com", "kick.com",
        "bandcamp.com", "mixcloud.com", "ani.gamer.com.tw",
        "pornhub.com", "xvideos.com", "xnxx.com", "spankbang.com",
    )

    private val cookieAliasDomainMap = mapOf(
        "youtu.be" to "youtube.com",
        "youtube-nocookie.com" to "youtube.com",
        "m.youtube.com" to "youtube.com",
        "music.youtube.com" to "youtube.com",
        "b23.tv" to "bilibili.com",
        "m.bilibili.com" to "bilibili.com",
        "space.bilibili.com" to "bilibili.com",
        "live.bilibili.com" to "bilibili.com",
        "fb.watch" to "facebook.com",
        "m.facebook.com" to "facebook.com",
        "mbasic.facebook.com" to "facebook.com",
        "web.facebook.com" to "facebook.com",
        "l.facebook.com" to "facebook.com",
        "xhslink.com" to "xiaohongshu.com",
        "iesdouyin.com" to "douyin.com",
    )

    fun classifySourceType(rawUrl: String): DownloadSourceType {
        val trimmed = rawUrl.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower.startsWith("magnet:?")) return DownloadSourceType.MAGNET
        if (lower.startsWith("magnet:")) return DownloadSourceType.MAGNET

        val pathWithoutQuery = lower.substringBefore('?').substringBefore('#')
        if (pathWithoutQuery.endsWith(".torrent") ||
            (lower.startsWith("content://") && lower.contains("torrent"))
        ) {
            return DownloadSourceType.TORRENT_FILE
        }
        if (pathWithoutQuery.endsWith(".m3u8") || lower.contains(".m3u8?")) {
            return DownloadSourceType.HLS_M3U8
        }
        if (pathWithoutQuery.endsWith(".mpd") || lower.contains(".mpd?")) {
            return DownloadSourceType.DASH_MPD
        }

        val host = extractHost(trimmed)?.lowercase(Locale.ROOT).orEmpty()
        if (GoogleDriveLinkResolver.parseDriveLink(trimmed) != null) {
            return DownloadSourceType.DIRECT_HTTP
        }
        val isKnownPlatform = ytDlpHostHints.any { hint ->
            host == hint || host.endsWith(".$hint")
        }
        if (isKnownPlatform) {
            return DownloadSourceType.YT_DLP
        }

        val extension = pathWithoutQuery.substringAfterLast('/', "")
            .substringAfterLast('.', "")
        if (extension in directFileExtensions && (lower.startsWith("http://") || lower.startsWith("https://"))) {
            return DownloadSourceType.DIRECT_HTTP
        }

        return DownloadSourceType.YT_DLP
    }

    fun isDownloadableUrlOrMagnet(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower.startsWith("magnet:?xt=urn:") || lower.startsWith("magnet:?")) return true
        if (lower.startsWith("content://") && lower.contains("torrent")) return true
        if (lower.startsWith("file://") && lower.substringBefore('?').endsWith(".torrent")) return true
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        return extractHost(trimmed)?.isNotBlank() == true
    }

    fun extractUrlsFromBatch(rawText: String): List<String> {
        if (rawText.isBlank()) return emptyList()
        return rawText
            .lineSequence()
            .flatMap { line -> line.trim().split(Regex("\\s+")).asSequence() }
            .map { it.trim().trimEnd(',', ';') }
            .filter { isDownloadableUrlOrMagnet(it) }
            .distinct()
            .toList()
    }

    fun extractHost(url: String): String? = runCatching {
        URI(url.trim()).host?.removePrefix("www.")
    }.getOrNull()

    fun isYouTubeUrl(url: String): Boolean {
        val host = extractHost(url)?.lowercase(Locale.ROOT) ?: return false
        return host == "youtube.com" ||
            host.endsWith(".youtube.com") ||
            host == "youtu.be" ||
            host == "youtube-nocookie.com"
    }

    fun isBilibiliUrl(url: String): Boolean {
        val host = extractHost(url)?.lowercase(Locale.ROOT) ?: return false
        return host == "bilibili.com" ||
            host.endsWith(".bilibili.com") ||
            host == "b23.tv"
    }

    fun isFacebookUrl(url: String): Boolean {
        val host = extractHost(url)?.lowercase(Locale.ROOT) ?: return false
        return host == "facebook.com" ||
            host.endsWith(".facebook.com") ||
            host == "fb.watch"
    }

    fun normalizeCookieDomain(hostOrUrl: String): String? {
        val raw = hostOrUrl.trim()
        if (raw.isBlank()) return null
        val rawHost = if (raw.contains("://")) {
            extractHost(raw)
        } else {
            raw.substringBefore('/').substringBefore('?').substringBefore(':')
        }?.trim()?.lowercase(Locale.ROOT)?.removePrefix(".")?.removePrefix("www.")?.takeIf { it.isNotBlank() }
            ?: return null
        cookieAliasDomainMap[rawHost]?.let { return it }
        if (rawHost.endsWith(".youtube.com")) return "youtube.com"
        if (rawHost.endsWith(".bilibili.com")) return "bilibili.com"
        return rawHost.removePrefix("m.").takeIf { it.isNotBlank() } ?: rawHost
    }

    fun cookieLookupDomains(urlOrHost: String): List<String> {
        val raw = urlOrHost.trim()
        if (raw.isBlank()) return emptyList()
        val rawHost = if (raw.contains("://")) {
            extractHost(raw)
        } else {
            raw.substringBefore('/').substringBefore('?').substringBefore(':')
        }?.trim()?.lowercase(Locale.ROOT)?.removePrefix(".")?.removePrefix("www.")?.takeIf { it.isNotBlank() }
            ?: return emptyList()

        val canonical = normalizeCookieDomain(rawHost)
        val candidates = LinkedHashSet<String>()
        if (!canonical.isNullOrBlank()) candidates += canonical
        candidates += rawHost
        var current = rawHost
        while (current.contains('.')) {
            val next = current.substringAfter('.')
            if (!next.contains('.')) break
            candidates += next
            current = next
        }
        when (canonical) {
            "youtube.com" -> candidates += listOf("youtube.com", "music.youtube.com", "m.youtube.com", "youtu.be")
            "bilibili.com" -> candidates += listOf("bilibili.com", "m.bilibili.com", "b23.tv")
            "facebook.com" -> candidates += listOf("facebook.com", "m.facebook.com", "web.facebook.com", "mbasic.facebook.com", "fb.watch")
        }
        return candidates.toList()
    }

    fun cookieProbeUrls(url: String): List<String> {
        val trimmed = url.trim()
        val canonical = normalizeCookieDomain(trimmed) ?: return listOfNotNull(
            trimmed.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) },
        )
        return buildList {
            add("https://$canonical/")
            add("https://www.$canonical/")
            if (canonical == "youtube.com") {
                add("https://m.youtube.com/")
                add("https://music.youtube.com/")
            } else if (canonical == "bilibili.com") {
                add("https://m.bilibili.com/")
            } else if (canonical == "facebook.com") {
                add("https://m.facebook.com/")
                add("https://mbasic.facebook.com/")
            }
            if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
                add(trimmed)
            }
        }.distinct()
    }

    fun isChannelUrl(url: String): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.ROOT)?.removePrefix("www.") ?: return false
        val path = uri.path?.lowercase(Locale.ROOT).orEmpty()
        if (host == "youtube.com" || host.endsWith(".youtube.com")) {
            return path.startsWith("/@") ||
                path.startsWith("/channel/") ||
                path.startsWith("/c/") ||
                path.startsWith("/user/")
        }
        return host == "space.bilibili.com"
    }

    fun extractPlaylistId(url: String): String? {
        val trimmed = url.trim()
        val rawQuery = runCatching { URI(trimmed).rawQuery }.getOrNull()
        if (!rawQuery.isNullOrBlank()) {
            val found = rawQuery.split('&').firstNotNullOfOrNull { param ->
                val eqIdx = param.indexOf('=')
                if (eqIdx <= 0) return@firstNotNullOfOrNull null
                val key = param.substring(0, eqIdx)
                if (key.equals("list", ignoreCase = true)) {
                    val value = param.substring(eqIdx + 1)
                    runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value).trim()
                } else {
                    null
                }
            }
            if (!found.isNullOrBlank()) return found
        }
        val match = Regex("""[?&]list=([^&#]+)""", RegexOption.IGNORE_CASE).find(trimmed)
        val raw = match?.groupValues?.getOrNull(1) ?: return null
        return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw).trim().takeIf { it.isNotBlank() }
    }

    fun hasVideoAndPlaylistParams(url: String): Boolean {
        if (extractPlaylistId(url).isNullOrBlank()) return false
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.ROOT)?.removePrefix("www.").orEmpty()
        val path = uri.path?.lowercase(Locale.ROOT).orEmpty()
        if (host == "youtu.be" && path.trim('/').isNotEmpty()) return true
        if (host == "youtube.com" || host.endsWith(".youtube.com")) {
            if (path.startsWith("/shorts/") || path.startsWith("/live/") || path.startsWith("/embed/")) {
                return true
            }
            val hasVideoParam = uri.rawQuery?.split('&').orEmpty().any {
                it.startsWith("v=", ignoreCase = true) && it.substringAfter('=').isNotBlank()
            }
            if (path == "/watch" && hasVideoParam) return true
        }
        return false
    }

    fun buildCanonicalPlaylistUrl(url: String): String? {
        val listId = extractPlaylistId(url) ?: return null
        val encoded = runCatching { URLEncoder.encode(listId, "UTF-8") }.getOrDefault(listId)
        return "https://www.youtube.com/playlist?list=$encoded"
    }

    fun stripListParameter(url: String): String {
        val trimmed = url.trim()
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return trimmed
        val rawQuery = uri.rawQuery ?: return trimmed
        val filtered = rawQuery.split('&').filter { param ->
            val key = param.substringBefore('=').lowercase(Locale.ROOT)
            key !in setOf("list", "index", "start_radio", "pp")
        }
        val newQuery = filtered.takeIf { it.isNotEmpty() }?.joinToString("&")
        return runCatching {
            URI(
                uri.scheme,
                uri.rawUserInfo,
                uri.host,
                uri.port,
                uri.rawPath,
                newQuery,
                uri.rawFragment,
            ).toString()
        }.getOrElse {
            val base = trimmed.substringBefore('?')
            if (newQuery.isNullOrBlank()) base else "$base?$newQuery"
        }
    }

    fun isPlaylistUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (isChannelUrl(trimmed)) return true
        if (!extractPlaylistId(trimmed).isNullOrBlank()) return true
        val uri = runCatching { URI(trimmed) }.getOrNull()
        if (uri != null) {
            val path = uri.path?.lowercase(Locale.ROOT).orEmpty()
            if (path.contains("/playlist") || path.contains("/sets/")) {
                return true
            }
        }
        val lower = trimmed.lowercase(Locale.ROOT)
        return lower.contains("/playlist") || lower.contains("/sets/")
    }

    fun sanitizeDirectoryName(rawName: String, fallback: String = "Playlist"): String {
        val cleaned = rawName
            .replace(Regex("[\\u0000-\\u001F\\u007F]"), "")
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .replace("..", "")
            .trim()
            .trimStart('.', '-')
            .trim()
            .take(60)
            .trim()
        return cleaned.ifBlank { fallback }
    }

    fun buildNumberedTrackTitle(trackNumber1Based: Int, totalTracks: Int, rawTitle: String): String {
        val width = if (totalTracks >= 100) 3 else 2
        val safeTitle = rawTitle
            .replace(Regex("[\\u0000-\\u001F\\u007F]"), "")
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .trim()
            .ifBlank { "Track $trackNumber1Based" }
            .take(90)
            .trim()
        val padded = trackNumber1Based.coerceAtLeast(1).toString().padStart(width, '0')
        return "$padded - $safeTitle"
    }

    fun estimateSafePlaylistDurationLabel(trackCount: Int, isAudioOnly: Boolean): String {
        if (trackCount <= 0) return "約 0 分"
        val perTrackDownloadSecs = if (isAudioOnly) 8L else 22L
        val cooldownBetweenTracksSecs = (trackCount - 1).coerceAtLeast(0) * 4L
        val batchBreaksSecs = (trackCount / 10) * 14L
        val totalSecs = (trackCount * perTrackDownloadSecs) + cooldownBetweenTracksSecs + batchBreaksSecs
        val mins = ((totalSecs + 59L) / 60L).coerceAtLeast(1L)
        return if (mins >= 60L) {
            val h = mins / 60L
            val m = mins % 60L
            if (m > 0L) "約 ${h} 小時 ${m} 分（含安全間隔）" else "約 ${h} 小時（含安全間隔）"
        } else {
            "約 ${mins} 分鐘（含安全間隔）"
        }
    }

    fun detectPlatformBadge(url: String, sourceType: DownloadSourceType): String {
        val host = extractHost(url)?.lowercase(Locale.ROOT).orEmpty()
        return when {
            sourceType == DownloadSourceType.MAGNET || sourceType == DownloadSourceType.TORRENT_FILE -> "BT"
            sourceType == DownloadSourceType.HLS_M3U8 -> "HLS"
            sourceType == DownloadSourceType.DASH_MPD -> "DASH"
            host.contains("youtube") || host.contains("youtu.be") -> "YouTube"
            host.contains("instagram") -> "Instagram"
            host.contains("tiktok") -> "TikTok"
            host.contains("bilibili") || host.contains("b23.tv") -> "Bilibili"
            host.equals("x.com") || host.contains("twitter") -> "X"
            host.contains("facebook") || host.contains("fb.watch") -> "Facebook"
            host.contains("vimeo") -> "Vimeo"
            host == "docs.google.com" -> "Google Docs"
            host == "drive.google.com" || host == "drive.usercontent.google.com" -> "Google Drive"
            host.contains("threads") -> "Threads"
            host.contains("xiaohongshu") || host.contains("xhslink") -> "小紅書"
            host.contains("douyin") -> "抖音"
            host.contains("twitch") -> "Twitch"
            sourceType == DownloadSourceType.DIRECT_HTTP -> "HTTP"
            else -> host.ifBlank { "Web" }
        }
    }

    fun inferTitleFromUrl(url: String): String {
        val trimmed = url.trim()
        if (trimmed.startsWith("magnet:", ignoreCase = true)) {
            val dn = Regex("[?&]dn=([^&]+)").find(trimmed)?.groupValues?.getOrNull(1)
            if (!dn.isNullOrBlank()) {
                return runCatching { java.net.URLDecoder.decode(dn, "UTF-8") }.getOrDefault(dn)
            }
            val btih = Regex("urn:btih:([A-Za-z0-9]+)", RegexOption.IGNORE_CASE)
                .find(trimmed)?.groupValues?.getOrNull(1)?.take(10)
            return if (btih != null) "Magnet ($btih)" else "Magnet 種子任務"
        }
        val lastSegment = trimmed.substringBefore('?').substringBefore('#')
            .trimEnd('/')
            .substringAfterLast('/')
        if (lastSegment.equals("watch", ignoreCase = true)) {
            val videoId = Regex("[?&]v=([A-Za-z0-9_-]{6,})").find(trimmed)?.groupValues?.getOrNull(1)
            if (!videoId.isNullOrBlank()) {
                return "YouTube ($videoId)"
            }
        }
        return if (lastSegment.isNotBlank() && lastSegment.length <= 80 && !lastSegment.contains("://")) {
            runCatching { java.net.URLDecoder.decode(lastSegment, "UTF-8") }.getOrDefault(lastSegment)
        } else {
            extractHost(trimmed) ?: "影音下載任務"
        }
    }

    fun buildCustomFormatOption(
        resolution: String,
        container: String,
        estimatedBytes: Long? = null,
    ): MediaFormatOption {
        val normalizedContainer = container.lowercase(Locale.ROOT)
        val audioOnly = normalizedContainer in setOf("mp3", "m4a", "flac", "opus")
        if (audioOnly) {
            return MediaFormatOption(
                id = "custom_audio_$normalizedContainer",
                label = "純音訊 ${normalizedContainer.uppercase(Locale.ROOT)}",
                container = normalizedContainer,
                resolutionLabel = "Audio",
                audioCodec = normalizedContainer,
                audioOnly = true,
                estimatedBytes = estimatedBytes,
                formatSelector = "bestaudio/best",
                isQuickPreset = false,
            )
        }
        val heightLimit = when {
            resolution.contains("4K", ignoreCase = true) || resolution.contains("2160") -> 2160
            resolution.contains("2K", ignoreCase = true) || resolution.contains("1440") -> 1440
            resolution.contains("1080") -> 1080
            resolution.contains("720") -> 720
            resolution.contains("480") -> 480
            else -> null
        }
        val fps = if (resolution.contains("60")) 60 else null
        val selector = buildString {
            append("bestvideo")
            if (heightLimit != null) append("[height<=$heightLimit]")
            if (fps != null) append("[fps<=$fps]")
            append("+bestaudio")
            append("/best")
            if (heightLimit != null) append("[height<=$heightLimit]")
            append("/best")
        }
        return MediaFormatOption(
            id = "custom_${resolution.lowercase(Locale.ROOT).replace(" ", "_")}_$normalizedContainer",
            label = "$resolution ${normalizedContainer.uppercase(Locale.ROOT)}",
            container = normalizedContainer,
            resolutionLabel = resolution,
            fps = fps,
            audioOnly = false,
            estimatedBytes = estimatedBytes,
            formatSelector = selector,
            isQuickPreset = false,
        )
    }

    fun isHourInScheduleWindow(hour24: Int, policy: SchedulePolicy): Boolean {
        val h = ((hour24 % 24) + 24) % 24
        val start = ((policy.startHour % 24) + 24) % 24
        val end = ((policy.endHour % 24) + 24) % 24
        return if (start == end) {
            true
        } else if (start < end) {
            h in start until end
        } else {
            h >= start || h < end
        }
    }

    fun formatScheduleWindowLabel(policy: SchedulePolicy): String =
        String.format(Locale.ROOT, "%02d:00–%02d:00", policy.startHour.coerceIn(0, 23), policy.endHour.coerceIn(0, 23))

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.ROOT, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.ROOT, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.ROOT, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 B/s"
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun formatEta(etaSeconds: Long?): String {
        if (etaSeconds == null || etaSeconds <= 0L) return ""
        val hours = etaSeconds / 3600
        val mins = (etaSeconds % 3600) / 60
        val secs = etaSeconds % 60
        return when {
            hours > 0 -> "剩餘 ${hours} 小時 ${mins} 分"
            mins > 0 -> "剩餘 ${mins} 分 ${secs} 秒"
            else -> "剩餘 ${secs} 秒"
        }
    }

    fun formatDuration(durationSeconds: Long?): String {
        if (durationSeconds == null || durationSeconds <= 0L) return ""
        val hours = durationSeconds / 3600
        val mins = (durationSeconds % 3600) / 60
        val secs = durationSeconds % 60
        return if (hours > 0) {
            String.format(Locale.ROOT, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.ROOT, "%02d:%02d", mins, secs)
        }
    }
}
