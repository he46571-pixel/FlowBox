package com.flowbox.core.data

import com.flowbox.core.model.AppSettings
import com.flowbox.core.model.AppThemePreset
import com.flowbox.core.model.AutoArchiveRule
import com.flowbox.core.model.BrowserBookmark
import com.flowbox.core.model.CloudTransferTask
import com.flowbox.core.model.ContentViewMode
import com.flowbox.core.model.DownloadStatus
import com.flowbox.core.model.DownloadTask
import com.flowbox.core.model.PlaybackItem
import com.flowbox.core.model.ProgressBarStyle
import com.flowbox.core.model.RemoteAccount
import com.flowbox.core.model.SchedulePolicy
import com.flowbox.core.model.SiteCookieRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@Serializable
data class RemoteCredentials(
    val username: String? = null,
    val password: String? = null,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val domain: String? = null,
)

interface DownloadRepository {
    fun observeTasks(): Flow<List<DownloadTask>>
    fun observeTaskById(taskId: String): Flow<DownloadTask?>
    suspend fun getTaskById(taskId: String): DownloadTask?
    suspend fun upsertTask(task: DownloadTask)
    suspend fun updateProgress(
        taskId: String,
        progress: Float,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        etaSeconds: Long?,
        readyForStreaming: Boolean = false,
        streamBufferPercent: Float = 0f,
    )
    suspend fun updateStatus(
        taskId: String,
        status: DownloadStatus,
        outputPath: String? = null,
        errorMessage: String? = null,
    )
    suspend fun deleteTask(taskId: String)
    suspend fun clearCompleted()
    suspend fun clearFailed()
}

interface SettingsRepository {
    fun observeSettings(): Flow<AppSettings>
    suspend fun getSettings(): AppSettings
    suspend fun updateSettings(transform: (AppSettings) -> AppSettings)
    suspend fun updateThemePreset(preset: AppThemePreset)
    suspend fun updateProgressBarStyle(style: ProgressBarStyle)
    suspend fun updateGlassBlurIntensity(intensity: Float)
    suspend fun updateDownloadThreads(threads: Int)
    suspend fun updateMaxConcurrentYtDownloads(count: Int)
    suspend fun updateContentViewMode(mode: ContentViewMode)
    suspend fun updateSchedulePolicy(policy: SchedulePolicy)
    suspend fun updateYtDlpVersion(version: String, updatedAtMillis: Long)
}

interface RemoteAccountRepository {
    fun observeAccounts(): Flow<List<RemoteAccount>>
    suspend fun getAccountById(accountId: String): RemoteAccount?
    suspend fun upsertAccount(account: RemoteAccount, credentials: RemoteCredentials? = null)
    suspend fun getCredentials(accountId: String): RemoteCredentials?
    suspend fun deleteAccount(accountId: String)
}

interface AutoArchiveRepository {
    fun observeRules(): Flow<List<AutoArchiveRule>>
    suspend fun getRuleById(ruleId: String): AutoArchiveRule?
    suspend fun upsertRule(rule: AutoArchiveRule)
    suspend fun deleteRule(ruleId: String)
}

interface CookieRepository {
    fun observeCookies(): Flow<List<SiteCookieRecord>>
    suspend fun getCookieForDomain(domain: String): SiteCookieRecord?
    suspend fun saveCookie(record: SiteCookieRecord)
    suspend fun deleteCookie(domain: String)
    suspend fun formatNetscapeCookies(domain: String): String
}

interface BookmarkRepository {
    fun observeBookmarks(): Flow<List<BrowserBookmark>>
    suspend fun upsertBookmark(bookmark: BrowserBookmark)
    suspend fun deleteBookmark(bookmarkId: String)
}

interface PlaybackHistoryRepository {
    fun observeRecentItems(limit: Int = 20): Flow<List<PlaybackItem>>
    suspend fun getLastPosition(itemId: String): Long
    suspend fun savePlaybackState(item: PlaybackItem, positionMillis: Long)
}

interface CloudTransferRepository {
    fun observeTransfers(): Flow<List<CloudTransferTask>>
    suspend fun upsertTransfer(task: CloudTransferTask)
    suspend fun deleteTransfer(transferId: String)
    suspend fun clearCompleted()
}
