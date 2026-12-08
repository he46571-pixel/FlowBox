package com.flowbox.feature.cloud.provider

import com.flowbox.core.data.RemoteCredentials
import com.flowbox.core.model.CloudSortField
import com.flowbox.core.model.RemoteAccount
import com.flowbox.core.model.RemoteFileItem
import com.flowbox.core.model.RemoteProtocol
import com.flowbox.core.model.SortDirection
import com.flowbox.feature.cloud.RemoteEpisodeHelper
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.util.Locale

data class StorageQuota(
    val totalBytes: Long,
    val freeBytes: Long,
    val usedBytes: Long = (totalBytes - freeBytes).coerceAtLeast(0L),
)

class RemoteRangeStream(
    val inputStream: InputStream,
    val totalSize: Long,
    val startByte: Long,
    val endByteInclusive: Long,
    val contentType: String,
    private val onClose: () -> Unit = {},
) : Closeable {
    override fun close() {
        runCatching { inputStream.close() }
        runCatching { onClose() }
    }
}

interface RemoteStorageProvider {
    val protocol: RemoteProtocol

    suspend fun testConnection(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
    ): Result<StorageQuota?>

    suspend fun fetchQuota(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
    ): Result<StorageQuota>

    suspend fun listFiles(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
    ): Result<List<RemoteFileItem>>

    suspend fun stat(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
    ): Result<RemoteFileItem>

    suspend fun createDirectory(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
    ): Result<Unit>

    suspend fun rename(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
        newName: String,
    ): Result<Unit>

    suspend fun delete(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
        isDirectory: Boolean = false,
    ): Result<Unit>

    suspend fun uploadFile(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        localFile: File,
        remotePath: String,
        onProgress: (uploadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): Result<RemoteFileItem>

    suspend fun downloadFile(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
        localFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): Result<File>

    suspend fun openRangeStream(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
        startByte: Long,
        endByteInclusive: Long?,
    ): Result<RemoteRangeStream>
}

interface RemoteProviderRegistry {
    fun providerFor(protocol: RemoteProtocol): RemoteStorageProvider
}

class DefaultRemoteProviderRegistry(
    private val googleDriveProvider: RemoteStorageProvider,
    private val webDavProvider: RemoteStorageProvider,
    private val smbProvider: RemoteStorageProvider,
) : RemoteProviderRegistry {
    override fun providerFor(protocol: RemoteProtocol): RemoteStorageProvider = when (protocol) {
        RemoteProtocol.GOOGLE_DRIVE -> googleDriveProvider
        RemoteProtocol.WEBDAV -> webDavProvider
        RemoteProtocol.SMB -> smbProvider
    }
}

object CloudPathUtils {
    private val CONTROL_CHARS = Regex("[\\u0000-\\u001F\\u007F]")
    private val UNSAFE_LOCAL_NAME_CHARS = Regex("""[\\/:*?"<>|]""")

    fun normalizeRemotePath(path: String): String {
        val cleaned = path.trim()
            .replace(CONTROL_CHARS, "")
            .replace('\\', '/')
            .replace(Regex("/+"), "/")
        if (cleaned.isEmpty() || cleaned == "/") return "/"
        val resolved = ArrayDeque<String>()
        for (segment in cleaned.trim('/').split('/')) {
            when (segment) {
                "", "." -> continue
                ".." -> if (resolved.isNotEmpty()) resolved.removeLast()
                else -> resolved.addLast(segment)
            }
        }
        return if (resolved.isEmpty()) "/" else "/" + resolved.joinToString("/")
    }

    fun sanitizeLocalFileName(rawName: String?, fallback: String = "download"): String {
        val rawLast = rawName.orEmpty()
            .replace(CONTROL_CHARS, "")
            .replace('\\', '/')
            .substringAfterLast('/')
            .trim()
        if (rawLast.isEmpty() || rawLast == "." || rawLast == "..") return fallback
        val candidate = rawLast
            .replace("..", "")
            .replace(UNSAFE_LOCAL_NAME_CHARS, "_")
            .trim()
            .trimStart('.', '-')
            .trim()
        return if (candidate.isEmpty() || candidate == "." || candidate == "..") fallback else candidate.take(180)
    }

    fun joinRemotePath(base: String, child: String): String {
        val normalizedBase = normalizeRemotePath(base)
        val cleanChild = child.trim().replace('\\', '/').trim('/')
        if (cleanChild.isEmpty()) return normalizedBase
        return if (normalizedBase == "/") "/$cleanChild" else "$normalizedBase/$cleanChild"
    }

    fun parentRemotePath(path: String): String {
        val normalized = normalizeRemotePath(path)
        if (normalized == "/") return "/"
        val idx = normalized.lastIndexOf('/')
        return if (idx <= 0) "/" else normalized.substring(0, idx)
    }

    fun fileNameFromPath(path: String): String {
        val normalized = normalizeRemotePath(path)
        if (normalized == "/") return "/"
        return normalized.substringAfterLast('/')
    }

    fun pathSegments(path: String): List<String> =
        normalizeRemotePath(path).trim('/').split('/').filter { it.isNotEmpty() }

    fun inferMimeType(nameOrPath: String): String {
        val ext = nameOrPath.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "avi" -> "video/x-msvideo"
            "ts", "m2ts" -> "video/mp2t"
            "wmv" -> "video/x-ms-wmv"
            "3gp" -> "video/3gpp"
            "mp3" -> "audio/mpeg"
            "flac" -> "audio/flac"
            "m4a", "aac" -> "audio/mp4"
            "opus" -> "audio/opus"
            "ogg" -> "audio/ogg"
            "wav" -> "audio/wav"
            "srt" -> "application/x-subrip"
            "vtt" -> "text/vtt"
            "ass", "ssa" -> "text/x-ssa"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "zip" -> "application/zip"
            "pdf" -> "application/pdf"
            else -> "application/octet-stream"
        }
    }

    fun isStreamableMedia(nameOrPath: String, mimeType: String? = null): Boolean {
        val mime = mimeType?.lowercase().orEmpty()
        if (mime.startsWith("video/") || mime.startsWith("audio/")) return true
        val ext = nameOrPath.substringAfterLast('.', "").lowercase()
        return ext in STREAMABLE_EXTENSIONS
    }

    fun isAudioFile(nameOrPath: String, mimeType: String? = null): Boolean {
        val mime = mimeType?.lowercase().orEmpty()
        if (mime.startsWith("audio/")) return true
        val ext = nameOrPath.substringAfterLast('.', "").lowercase()
        return ext in AUDIO_EXTENSIONS
    }

    fun isVideoFile(nameOrPath: String, mimeType: String? = null): Boolean {
        val mime = mimeType?.lowercase().orEmpty()
        if (mime.startsWith("video/")) return true
        val ext = nameOrPath.substringAfterLast('.', "").lowercase()
        return ext in VIDEO_EXTENSIONS
    }

    fun isSubtitleFile(nameOrPath: String): Boolean {
        val ext = nameOrPath.substringAfterLast('.', "").lowercase()
        return ext in SUBTITLE_EXTENSIONS
    }

    fun isUnlimitedQuota(totalBytes: Long?, freeBytes: Long? = null): Boolean {
        if (totalBytes != null && (totalBytes < 0L || totalBytes >= UNLIMITED_QUOTA_THRESHOLD_BYTES)) {
            return true
        }
        if (freeBytes != null && (freeBytes < 0L || freeBytes >= UNLIMITED_QUOTA_THRESHOLD_BYTES)) {
            return true
        }
        return false
    }

    fun inferSubtitleLanguage(name: String): String? {
        val lower = name.lowercase()
        return when {
            lower.contains(".cht.") || lower.contains(".tc.") || lower.contains("繁") || lower.contains("zh-tw") || lower.contains("zh-hant") -> "zh-Hant"
            lower.contains(".chs.") || lower.contains(".sc.") || lower.contains("簡") || lower.contains("zh-cn") || lower.contains("zh-hans") -> "zh-Hans"
            lower.contains(".en.") || lower.contains(".eng.") -> "en"
            lower.contains(".ja.") || lower.contains(".jp.") || lower.contains(".jpn.") -> "ja"
            lower.contains(".ko.") || lower.contains(".kor.") -> "ko"
            else -> null
        }
    }

    const val UNLIMITED_QUOTA_THRESHOLD_BYTES = 1L shl 50
    private val AUDIO_EXTENSIONS = setOf("mp3", "flac", "m4a", "aac", "opus", "ogg", "wav", "alac")
    private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "ts", "m2ts", "flv", "wmv", "3gp")
    private val SUBTITLE_EXTENSIONS = setOf("srt", "vtt", "ass", "ssa")
    private val STREAMABLE_EXTENSIONS = AUDIO_EXTENSIONS + VIDEO_EXTENSIONS
}

object CloudFileSorter {
    fun sort(
        items: List<RemoteFileItem>,
        field: CloudSortField,
        direction: SortDirection,
    ): List<RemoteFileItem> {
        if (items.size <= 1) return items
        val comparator = Comparator<RemoteFileItem> { a, b ->
            if (a.isDirectory != b.isDirectory) {
                return@Comparator if (a.isDirectory) -1 else 1
            }
            val rawComparison = when (field) {
                CloudSortField.NAME -> RemoteEpisodeHelper.naturalCompare(a.name, b.name)
                CloudSortField.MODIFIED_DATE -> a.lastModifiedMillis.compareTo(b.lastModifiedMillis)
                CloudSortField.SIZE -> a.sizeBytes.compareTo(b.sizeBytes)
                CloudSortField.CREATED_DATE -> {
                    val aCreated = a.createdAtMillis.takeIf { it > 0L } ?: a.lastModifiedMillis
                    val bCreated = b.createdAtMillis.takeIf { it > 0L } ?: b.lastModifiedMillis
                    aCreated.compareTo(bCreated)
                }
                CloudSortField.TYPE -> {
                    val aType = if (a.isDirectory) "" else fileTypeKey(a)
                    val bType = if (b.isDirectory) "" else fileTypeKey(b)
                    RemoteEpisodeHelper.naturalCompare(aType, bType)
                }
            }
            val directed = if (direction == SortDirection.DESCENDING) -rawComparison else rawComparison
            if (directed != 0) directed else RemoteEpisodeHelper.naturalCompare(a.name, b.name)
        }
        return items.sortedWith(comparator)
    }

    private fun fileTypeKey(item: RemoteFileItem): String {
        val ext = item.name.substringAfterLast('.', "").trim().lowercase(Locale.ROOT)
        return ext.ifEmpty { item.mimeType.orEmpty().lowercase(Locale.ROOT) }
    }
}
