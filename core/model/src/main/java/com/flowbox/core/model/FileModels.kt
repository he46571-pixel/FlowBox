package com.flowbox.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class FileCategory {
    DOWNLOADS,
    VIDEO,
    IMAGE,
    AUDIO,
    DOCUMENT,
    ARCHIVE,
    APK,
    RECENT,
    OTHER,
}

@Serializable
data class LocalFileItem(
    val path: String,
    val name: String,
    val parentPath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val mimeType: String? = null,
    val category: FileCategory = FileCategory.OTHER,
    val childCount: Int = 0,
    val durationMillis: Long? = null,
    val thumbnailUri: String? = null,
)

@Serializable
data class StorageStats(
    val totalBytes: Long,
    val usedBytes: Long,
    val freeBytes: Long,
    val videoBytes: Long = 0L,
    val imageBytes: Long = 0L,
    val audioBytes: Long = 0L,
    val downloadsBytes: Long = 0L,
    val documentBytes: Long = 0L,
    val otherBytes: Long = 0L,
) {
    val usedFraction: Float
        get() = if (totalBytes <= 0L) 0f else (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
}

@Serializable
enum class MediaProcessOperation {
    EXTRACT_MP3,
    EXTRACT_M4A,
    TRIM_LOSSLESS,
    COMPRESS_SOCIAL_720P,
    COMPRESS_BALANCED_1080P,
}

@Serializable
data class MediaProcessRequest(
    val sourcePath: String,
    val outputPath: String,
    val operation: MediaProcessOperation,
    val startMs: Long = 0L,
    val endMs: Long? = null,
    val shareAfterComplete: Boolean = false,
)

@Serializable
data class MediaProcessProgress(
    val taskId: String,
    val operation: MediaProcessOperation,
    val progress: Float,
    val isRunning: Boolean,
    val outputPath: String? = null,
    val errorMessage: String? = null,
)
