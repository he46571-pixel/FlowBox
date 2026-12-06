package com.flowbox.feature.downloads

import java.io.File
import java.net.URI
import java.util.Locale

/**
 * Pure Kotlin security sanitization helpers for download URLs, filenames,
 * yt-dlp/CLI options, HTTP headers, and filesystem path containment.
 */
object DownloadSecuritySanitizer {
    private val CONTROL_CHARS = Regex("[\\u0000-\\u001F\\u007F]")
    private val UNSAFE_FILENAME_CHARS = Regex("""[\\/:*?"<>|]""")
    private val SAFE_EXTENSION_REGEX = Regex("^[a-z0-9]{1,12}$")
    private val SAFE_SUBTITLE_LANG_REGEX = Regex("^[A-Za-z0-9_.*,-]{1,64}$")
    private val SAFE_HEADER_NAME_REGEX = Regex("^[A-Za-z0-9!#$%&'*+.^_`|~-]{1,64}$")

    /**
     * Validates that a download URL uses strictly `http` or `https`, contains no whitespace
     * or control characters, does not start with `-` (preventing yt-dlp option/flag injection),
     * and parses with a non-blank host.
     */
    fun validateHttpOrHttpsUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        require(trimmed.isNotEmpty()) { "網址不可為空" }
        require(!trimmed.startsWith("-")) { "不允許以破折號開頭的網址參數" }
        require(!CONTROL_CHARS.containsMatchIn(trimmed) && !trimmed.any { it.isWhitespace() }) {
            "網址包含無效的控制或空白字元"
        }
        val parsed = runCatching { URI(trimmed) }.getOrNull()
            ?: throw IllegalArgumentException("網址格式無效")
        val scheme = parsed.scheme?.lowercase(Locale.ROOT)
        require(scheme == "http" || scheme == "https") {
            "僅允許 http:// 或 https:// 網址協定"
        }
        require(!parsed.host.isNullOrBlank()) { "網址缺少有效主機名稱" }
        return trimmed
    }

    /**
     * Sanitizes an untrusted filename (from URL path, Content-Disposition, or remote server)
     * by stripping NUL/control bytes, path separators, traversal sequences (`..`), leading dots
     * and dashes, and Windows reserved characters.
     */
    fun sanitizeFileName(rawName: String?, fallbackExt: String = "bin"): String {
        val cleanExt = fallbackExt
            .trim()
            .lowercase(Locale.ROOT)
            .removePrefix(".")
            .takeIf { SAFE_EXTENSION_REGEX.matches(it) }
            ?: "bin"

        val rawLast = rawName.orEmpty()
            .replace(CONTROL_CHARS, "")
            .replace('\\', '/')
            .substringAfterLast('/')
            .trim()
        if (rawLast.isEmpty() || rawLast == "." || rawLast == "..") {
            return "download.$cleanExt"
        }

        val baseCandidate = rawLast
            .replace("..", "")
            .replace(UNSAFE_FILENAME_CHARS, "_")
            .trim()
            .trimStart('.', '-')
            .trim()

        if (baseCandidate.isEmpty() || baseCandidate == "." || baseCandidate == "..") {
            return "download.$cleanExt"
        }

        val capped = if (baseCandidate.length > 180) {
            val dotIdx = baseCandidate.lastIndexOf('.')
            if (dotIdx in 1 until baseCandidate.length - 1 && baseCandidate.length - dotIdx <= 12) {
                val extPart = baseCandidate.substring(dotIdx)
                baseCandidate.substring(0, 180 - extPart.length) + extPart
            } else {
                baseCandidate.take(180)
            }
        } else {
            baseCandidate
        }

        val hasSafeExtension = capped.contains('.') &&
            capped.substringAfterLast('.').lowercase(Locale.ROOT).let { SAFE_EXTENSION_REGEX.matches(it) }

        return if (hasSafeExtension) capped else "$capped.$cleanExt"
    }

    /**
     * Ensures a single filename resolves strictly inside [baseDir] using canonical path checks.
     */
    fun resolveSafeChildFile(baseDir: File, fileName: String): File {
        val canonicalBase = baseDir.canonicalFile
        val sanitized = sanitizeFileName(fileName)
        val candidate = File(canonicalBase, sanitized).canonicalFile
        val expectedPrefix = canonicalBase.path.let {
            if (it.endsWith(File.separator)) it else it + File.separator
        }
        if (!candidate.path.startsWith(expectedPrefix)) {
            throw SecurityException("路徑穿越防護已攔截不安全的檔案路徑")
        }
        return candidate
    }

    /**
     * Ensures a relative multi-segment path (e.g. from a `.torrent` file list) stays strictly
     * inside [baseDir]. Returns null if the path attempts traversal or escapes [baseDir].
     */
    fun resolveSafeRelativePath(baseDir: File, relativePath: String?): File? {
        val raw = relativePath?.trim().orEmpty()
        if (raw.isEmpty() || CONTROL_CHARS.containsMatchIn(raw)) return null
        val normalized = raw.replace('\\', '/')
        if (normalized.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(normalized)) {
            return null
        }
        val segments = normalized.split('/')
        if (segments.any { it == ".." || it.isEmpty() }) return null
        val canonicalBase = baseDir.canonicalFile
        val candidate = File(canonicalBase, normalized).canonicalFile
        val expectedPrefix = canonicalBase.path.let {
            if (it.endsWith(File.separator)) it else it + File.separator
        }
        return if (candidate.path.startsWith(expectedPrefix)) candidate else null
    }

    /**
     * Sanitizes a yt-dlp option argument value (e.g. format selector) to prevent
     * option/flag injection via leading `-` or control characters.
     */
    fun sanitizeYtDlpOptionValue(value: String?): String? {
        val trimmed = value?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("-")) return null
        if (CONTROL_CHARS.containsMatchIn(trimmed)) return null
        return trimmed
    }

    /**
     * Validates a yt-dlp `--sub-langs` argument against a strict allowlist pattern.
     */
    fun sanitizeSubtitleLanguage(value: String?): String? {
        val trimmed = value?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.startsWith("-")) return null
        return trimmed.takeIf { SAFE_SUBTITLE_LANG_REGEX.matches(it) }
    }

    /**
     * Validates a single HTTP header name/value pair and strips CR/LF/NUL injection attempts.
     */
    fun sanitizeHeaderPair(key: String, value: String): Pair<String, String>? {
        val cleanKey = key.trim()
        if (!SAFE_HEADER_NAME_REGEX.matches(cleanKey)) return null
        val cleanValue = value.replace(CONTROL_CHARS, "").trim()
        if (cleanValue.isEmpty()) return null
        return cleanKey to cleanValue
    }

    /**
     * Sanitizes a Cookie header string by removing CR/LF/NUL control bytes.
     */
    fun sanitizeCookieHeader(cookieHeader: String?): String? {
        val cleaned = cookieHeader?.replace(CONTROL_CHARS, "")?.trim().orEmpty()
        return cleaned.takeIf { it.isNotEmpty() }
    }
}
