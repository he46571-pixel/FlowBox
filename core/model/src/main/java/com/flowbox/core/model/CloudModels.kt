package com.flowbox.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class RemoteProtocol {
    GOOGLE_DRIVE,
    WEBDAV,
    SMB,
}

@Serializable
data class RemoteAccount(
    val id: String,
    val displayName: String,
    val protocol: RemoteProtocol,
    val hostOrEndpoint: String,
    val port: Int? = null,
    val shareName: String? = null,
    val rootPath: String = "/",
    val username: String? = null,
    val useTls: Boolean = true,
    val customClientId: String? = null,
    val totalSpaceBytes: Long? = null,
    val freeSpaceBytes: Long? = null,
    val isConnected: Boolean = false,
    val lastSyncedAtMillis: Long? = null,
)

@Serializable
data class RemoteFileItem(
    val id: String,
    val accountId: String,
    val name: String,
    val remotePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMillis: Long = 0L,
    val createdAtMillis: Long = 0L,
    val mimeType: String? = null,
    val thumbnailUrl: String? = null,
    val streamable: Boolean = false,
)

@Serializable
enum class CloudTransferDirection {
    UPLOAD,
    DOWNLOAD,
}

@Serializable
enum class CloudTransferStatus {
    QUEUED,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

@Serializable
data class CloudTransferTask(
    val id: String,
    val accountId: String,
    val direction: CloudTransferDirection,
    val localPath: String,
    val remotePath: String,
    val fileName: String,
    val totalBytes: Long = 0L,
    val transferredBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val status: CloudTransferStatus = CloudTransferStatus.QUEUED,
    val deleteLocalAfterUpload: Boolean = false,
    val errorMessage: String? = null,
    val createdAtMillis: Long = 0L,
) {
    val progress: Float
        get() = if (totalBytes <= 0L) 0f else (transferredBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
}
