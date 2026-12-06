package com.flowbox.feature.files

import com.flowbox.core.model.FileCategory
import com.flowbox.core.model.LocalFileItem
import com.flowbox.core.model.StorageStats
import java.util.Locale

enum class FileSortOption(val label: String) {
    DATE_DESC("最新優先"),
    DATE_ASC("最舊優先"),
    NAME_ASC("名稱 A-Z"),
    NAME_DESC("名稱 Z-A"),
    SIZE_DESC("容量由大到小"),
    SIZE_ASC("容量由小到大"),
}

data class StorageSegment(
    val category: FileCategory,
    val label: String,
    val bytes: Long,
    val fractionOfTotal: Float,
)

object FileCategorizer {

    private val videoExtensions = setOf(
        "mp4", "mkv", "webm", "mov", "avi", "flv", "m4v", "ts", "m2ts", "3gp", "wmv", "mpg", "mpeg",
    )

    private val imageExtensions = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "svg", "raw", "dng",
    )

    private val audioExtensions = setOf(
        "mp3", "m4a", "flac", "opus", "ogg", "wav", "aac", "wma", "alac", "aiff",
    )

    private val documentExtensions = setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "rtf", "epub",
        "json", "xml", "html", "srt", "vtt", "ass",
    )

    private val archiveExtensions = setOf(
        "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz", "iso",
    )

    private val apkExtensions = setOf(
        "apk", "apks", "xapk",
    )

    fun extensionOf(name: String): String {
        val dotIndex = name.lastIndexOf('.')
        if (dotIndex < 0 || dotIndex == name.lastIndex) return ""
        return name.substring(dotIndex + 1).lowercase(Locale.ROOT)
    }

    fun categorizeFile(
        name: String,
        mimeType: String? = null,
        isDirectory: Boolean = false,
    ): FileCategory {
        if (isDirectory) return FileCategory.OTHER
        val ext = extensionOf(name)
        when {
            ext in videoExtensions -> return FileCategory.VIDEO
            ext in imageExtensions -> return FileCategory.IMAGE
            ext in audioExtensions -> return FileCategory.AUDIO
            ext in apkExtensions -> return FileCategory.APK
            ext in archiveExtensions -> return FileCategory.ARCHIVE
            ext in documentExtensions -> return FileCategory.DOCUMENT
        }

        val mime = mimeType?.lowercase(Locale.ROOT).orEmpty()
        return when {
            mime.startsWith("video/") -> FileCategory.VIDEO
            mime.startsWith("image/") -> FileCategory.IMAGE
            mime.startsWith("audio/") -> FileCategory.AUDIO
            mime == "application/vnd.android.package-archive" -> FileCategory.APK
            mime == "application/zip" ||
                mime == "application/x-zip-compressed" ||
                mime == "application/x-rar-compressed" ||
                mime == "application/x-7z-compressed" ||
                mime == "application/gzip" -> FileCategory.ARCHIVE
            mime.startsWith("text/") ||
                mime == "application/pdf" ||
                mime.contains("document") ||
                mime.contains("spreadsheet") ||
                mime.contains("presentation") -> FileCategory.DOCUMENT
            else -> FileCategory.OTHER
        }
    }

    fun inferMimeType(name: String): String? {
        return when (extensionOf(name)) {
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "avi" -> "video/x-msvideo"
            "ts" -> "video/mp2t"
            "mp3" -> "audio/mpeg"
            "m4a", "aac" -> "audio/mp4"
            "flac" -> "audio/flac"
            "opus", "ogg" -> "audio/ogg"
            "wav" -> "audio/wav"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "heic", "heif" -> "image/heic"
            "zip" -> "application/zip"
            "pdf" -> "application/pdf"
            "txt", "md", "srt", "vtt" -> "text/plain"
            "json" -> "application/json"
            else -> null
        }
    }

    fun isZipFile(item: LocalFileItem): Boolean {
        return !item.isDirectory && extensionOf(item.name) == "zip"
    }

    fun isInDownloadsFolder(path: String): Boolean {
        val normalized = path.replace('\\', '/').lowercase(Locale.ROOT)
        return normalized.contains("/download/") ||
            normalized.endsWith("/download") ||
            normalized.contains("/downloads/") ||
            normalized.endsWith("/downloads")
    }

    fun sortFiles(
        items: List<LocalFileItem>,
        option: FileSortOption,
        directoriesFirst: Boolean = true,
    ): List<LocalFileItem> {
        val comparator = Comparator<LocalFileItem> { a, b ->
            if (directoriesFirst && a.isDirectory != b.isDirectory) {
                return@Comparator if (a.isDirectory) -1 else 1
            }
            val primary = when (option) {
                FileSortOption.DATE_DESC -> b.lastModifiedMillis.compareTo(a.lastModifiedMillis)
                FileSortOption.DATE_ASC -> a.lastModifiedMillis.compareTo(b.lastModifiedMillis)
                FileSortOption.NAME_ASC -> a.name.lowercase(Locale.ROOT).compareTo(b.name.lowercase(Locale.ROOT))
                FileSortOption.NAME_DESC -> b.name.lowercase(Locale.ROOT).compareTo(a.name.lowercase(Locale.ROOT))
                FileSortOption.SIZE_DESC -> b.sizeBytes.compareTo(a.sizeBytes)
                FileSortOption.SIZE_ASC -> a.sizeBytes.compareTo(b.sizeBytes)
            }
            if (primary != 0) primary else a.name.lowercase(Locale.ROOT).compareTo(b.name.lowercase(Locale.ROOT))
        }
        return items.sortedWith(comparator)
    }

    fun filterFiles(
        items: List<LocalFileItem>,
        query: String,
        category: FileCategory? = null,
    ): List<LocalFileItem> {
        val trimmedQuery = query.trim().lowercase(Locale.ROOT)
        return items.filter { item ->
            val matchesCategory = when (category) {
                null -> true
                FileCategory.RECENT -> !item.isDirectory
                FileCategory.DOWNLOADS -> !item.isDirectory &&
                    (item.category == FileCategory.DOWNLOADS || isInDownloadsFolder(item.path))
                else -> !item.isDirectory && item.category == category
            }
            if (!matchesCategory) return@filter false

            if (trimmedQuery.isEmpty()) return@filter true
            item.name.lowercase(Locale.ROOT).contains(trimmedQuery) ||
                extensionOf(item.name).contains(trimmedQuery) ||
                (item.mimeType?.lowercase(Locale.ROOT)?.contains(trimmedQuery) == true)
        }
    }

    fun computeStorageStats(
        totalBytes: Long,
        freeBytes: Long,
        categoryBytes: Map<FileCategory, Long>,
    ): StorageStats {
        val safeTotal = totalBytes.coerceAtLeast(0L)
        val safeFree = freeBytes.coerceIn(0L, safeTotal)
        val usedBytes = (safeTotal - safeFree).coerceAtLeast(0L)

        val rawVideo = (categoryBytes[FileCategory.VIDEO] ?: 0L).coerceAtLeast(0L)
        val rawImage = (categoryBytes[FileCategory.IMAGE] ?: 0L).coerceAtLeast(0L)
        val rawAudio = (categoryBytes[FileCategory.AUDIO] ?: 0L).coerceAtLeast(0L)
        val rawDownloads = (categoryBytes[FileCategory.DOWNLOADS] ?: 0L).coerceAtLeast(0L)
        val rawDocs = (categoryBytes[FileCategory.DOCUMENT] ?: 0L).coerceAtLeast(0L)

        val knownSum = rawVideo + rawImage + rawAudio + rawDownloads + rawDocs
        return if (knownSum <= usedBytes || knownSum == 0L) {
            val other = (usedBytes - knownSum).coerceAtLeast(0L)
            StorageStats(
                totalBytes = safeTotal,
                usedBytes = usedBytes,
                freeBytes = safeFree,
                videoBytes = rawVideo,
                imageBytes = rawImage,
                audioBytes = rawAudio,
                downloadsBytes = rawDownloads,
                documentBytes = rawDocs,
                otherBytes = other,
            )
        } else {
            // Proportional scale-down if MediaStore + folder scan slightly exceeded StatFs usedBytes.
            val scale = usedBytes.toDouble() / knownSum.toDouble()
            val v = (rawVideo * scale).toLong()
            val i = (rawImage * scale).toLong()
            val a = (rawAudio * scale).toLong()
            val d = (rawDownloads * scale).toLong()
            val doc = (rawDocs * scale).toLong()
            val other = (usedBytes - (v + i + a + d + doc)).coerceAtLeast(0L)
            StorageStats(
                totalBytes = safeTotal,
                usedBytes = usedBytes,
                freeBytes = safeFree,
                videoBytes = v,
                imageBytes = i,
                audioBytes = a,
                downloadsBytes = d,
                documentBytes = doc,
                otherBytes = other,
            )
        }
    }

    fun computeStorageSegments(stats: StorageStats): List<StorageSegment> {
        if (stats.totalBytes <= 0L) return emptyList()
        val total = stats.totalBytes.toFloat()
        val raw = listOf(
            StorageSegment(FileCategory.VIDEO, "影片", stats.videoBytes, (stats.videoBytes / total).coerceIn(0f, 1f)),
            StorageSegment(FileCategory.IMAGE, "相片", stats.imageBytes, (stats.imageBytes / total).coerceIn(0f, 1f)),
            StorageSegment(FileCategory.DOWNLOADS, "下載區", stats.downloadsBytes, (stats.downloadsBytes / total).coerceIn(0f, 1f)),
            StorageSegment(FileCategory.AUDIO, "音訊", stats.audioBytes, (stats.audioBytes / total).coerceIn(0f, 1f)),
            StorageSegment(FileCategory.DOCUMENT, "文件", stats.documentBytes, (stats.documentBytes / total).coerceIn(0f, 1f)),
            StorageSegment(FileCategory.OTHER, "其他", stats.otherBytes, (stats.otherBytes / total).coerceIn(0f, 1f)),
        )
        return raw.filter { it.bytes > 0L }
    }

    fun formatFileSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        if (safe < 1024L) return "$safe B"
        val kb = safe / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        if (gb < 1024.0) return String.format(Locale.US, "%.1f GB", gb)
        val tb = gb / 1024.0
        return String.format(Locale.US, "%.2f TB", tb)
    }

    fun formatDuration(durationMillis: Long): String {
        val totalSec = (durationMillis / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
