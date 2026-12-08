package com.flowbox.core.data

import com.flowbox.core.model.DownloadRequest
import com.flowbox.core.model.DownloadTask
import com.flowbox.core.model.MediaInfo
import com.flowbox.core.model.PlaybackItem
import com.flowbox.core.model.RemoteFileItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest

data class GoogleOAuthRedirectResult(
    val code: String? = null,
    val error: String? = null,
    val redirectUri: String? = null,
    val timestampMillis: Long = System.currentTimeMillis(),
)

object GoogleOAuthCallbackBus {
    private val _pendingResult = MutableStateFlow<GoogleOAuthRedirectResult?>(null)
    val pendingResult: StateFlow<GoogleOAuthRedirectResult?> = _pendingResult.asStateFlow()

    @Volatile
    private var activeCodeVerifier: String? = null

    @Volatile
    private var activeRedirectUri: String? = null

    @Volatile
    private var activeState: String? = null

    fun setCodeVerifier(
        verifier: String?,
        redirectUri: String? = null,
        state: String? = null,
    ) {
        activeCodeVerifier = verifier
        activeRedirectUri = redirectUri
        activeState = state
    }

    fun peekCodeVerifier(): String? = activeCodeVerifier

    fun peekRedirectUri(): String? = activeRedirectUri

    fun peekState(): String? = activeState

    fun publishRedirect(
        code: String?,
        error: String?,
        redirectUri: String? = null,
        state: String? = null,
    ) {
        if (code.isNullOrBlank() && error.isNullOrBlank()) return
        val expectedState = activeState
        val resolvedRedirectUri = redirectUri ?: activeRedirectUri
        if (!expectedState.isNullOrBlank()) {
            val stateMatches = state != null && MessageDigest.isEqual(
                expectedState.toByteArray(Charsets.UTF_8),
                state.toByteArray(Charsets.UTF_8),
            )
            if (!stateMatches) {
                _pendingResult.value = GoogleOAuthRedirectResult(
                    code = null,
                    error = if (code.isNullOrBlank() && !error.isNullOrBlank() && state == null) {
                        error
                    } else {
                        "OAuth state 驗證不符，請重新授權"
                    },
                    redirectUri = resolvedRedirectUri,
                )
                return
            }
        }
        _pendingResult.value = GoogleOAuthRedirectResult(
            code = code,
            error = error,
            redirectUri = resolvedRedirectUri,
        )
    }

    fun consume() {
        _pendingResult.value = null
    }
}

/**
 * Signal bus for coordinating background WebView audio/video pause across services and player screens.
 */
object BackgroundMediaBus {
    private val _pauseSignal = MutableStateFlow(0)
    val pauseSignal: StateFlow<Int> = _pauseSignal.asStateFlow()

    fun requestPauseAll() {
        _pauseSignal.value = _pauseSignal.value + 1
    }
}

data class PlayableStreamResolution(
    val streamUrl: String,
    val title: String,
    val thumbnailUrl: String? = null,
    val durationMs: Long = 0L,
    val httpHeaders: Map<String, String> = emptyMap(),
)

/**
 * Runtime cross-feature bridges registered by `:app` in [com.flowbox.core.data.di.FlowBoxAppContainer].
 * This allows feature modules to collaborate without circular Gradle dependencies.
 */
interface DownloadEngineBridge {
    suspend fun analyzeUrl(
        url: String,
        cookieHeader: String? = null,
        customHeaders: Map<String, String> = emptyMap(),
    ): Result<MediaInfo>
    suspend fun resolvePlayableStream(
        url: String,
        cookieHeader: String? = null,
    ): Result<PlayableStreamResolution> = Result.failure(UnsupportedOperationException("resolvePlayableStream not implemented"))
    suspend fun enqueueDownload(request: DownloadRequest): Result<DownloadTask>
    suspend fun pauseTask(taskId: String): Result<Unit>
    suspend fun resumeTask(taskId: String): Result<Unit>
    suspend fun cancelTask(taskId: String): Result<Unit>
    suspend fun updateYtDlp(): Result<String>
    suspend fun autoUpdateYtDlpIfEnabled(): Result<String> = Result.success("skipped")
}

interface RemoteStreamBridge {
    /**
     * Resolves a remote file (Google Drive, WebDAV, or SMB) into a seekable HTTP stream URL
     * served by the local proxy or authenticated endpoint, ready for Media3 ExoPlayer.
     */
    suspend fun resolveStreamUrl(accountId: String, remotePath: String): Result<String>

    suspend fun listSiblingVideos(accountId: String, remotePath: String): Result<List<PlaybackItem>> =
        Result.success(emptyList())
}

interface CloudSyncBridge {
    suspend fun enqueueUpload(
        localPaths: List<String>,
        accountId: String,
        remoteFolder: String,
        deleteLocalAfterUpload: Boolean = false,
    ): Result<List<String>>

    suspend fun triggerAutoArchive(taskId: String, localPath: String, ruleId: String): Result<Unit>

    suspend fun listRemoteFolders(
        accountId: String,
        remotePath: String,
    ): Result<List<RemoteFileItem>> =
        Result.failure(UnsupportedOperationException("listRemoteFolders not implemented"))

    suspend fun createRemoteFolder(
        accountId: String,
        parentPath: String,
        folderName: String,
    ): Result<Unit> =
        Result.failure(UnsupportedOperationException("createRemoteFolder not implemented"))

    suspend fun cancelTransfer(transferId: String): Result<Unit> = Result.success(Unit)
}

object NoOpDownloadEngineBridge : DownloadEngineBridge {
    override suspend fun analyzeUrl(
        url: String,
        cookieHeader: String?,
        customHeaders: Map<String, String>,
    ): Result<MediaInfo> =
        Result.failure(UnsupportedOperationException("DownloadEngineBridge not registered"))

    override suspend fun enqueueDownload(request: DownloadRequest): Result<DownloadTask> =
        Result.failure(UnsupportedOperationException("DownloadEngineBridge not registered"))

    override suspend fun pauseTask(taskId: String): Result<Unit> = Result.success(Unit)
    override suspend fun resumeTask(taskId: String): Result<Unit> = Result.success(Unit)
    override suspend fun cancelTask(taskId: String): Result<Unit> = Result.success(Unit)
    override suspend fun updateYtDlp(): Result<String> = Result.success("bundled")
}

object NoOpRemoteStreamBridge : RemoteStreamBridge {
    override suspend fun resolveStreamUrl(accountId: String, remotePath: String): Result<String> =
        Result.failure(UnsupportedOperationException("RemoteStreamBridge not registered"))
}

object NoOpCloudSyncBridge : CloudSyncBridge {
    override suspend fun enqueueUpload(
        localPaths: List<String>,
        accountId: String,
        remoteFolder: String,
        deleteLocalAfterUpload: Boolean,
    ): Result<List<String>> =
        Result.failure(UnsupportedOperationException("CloudSyncBridge not registered"))

    override suspend fun triggerAutoArchive(
        taskId: String,
        localPath: String,
        ruleId: String,
    ): Result<Unit> = Result.success(Unit)
}
