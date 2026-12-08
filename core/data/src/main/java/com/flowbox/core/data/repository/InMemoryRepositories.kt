package com.flowbox.core.data.repository

import com.flowbox.core.data.AutoArchiveRepository
import com.flowbox.core.data.BookmarkRepository
import com.flowbox.core.data.CloudTransferRepository
import com.flowbox.core.data.CookieRepository
import com.flowbox.core.data.DownloadRepository
import com.flowbox.core.data.PlaybackHistoryRepository
import com.flowbox.core.data.RemoteAccountRepository
import com.flowbox.core.data.RemoteCredentials
import com.flowbox.core.data.SettingsRepository
import com.flowbox.core.data.security.InMemoryCredentialStore
import com.flowbox.core.data.security.SecureCredentialStore
import com.flowbox.core.model.AppSettings
import com.flowbox.core.model.AppThemePreset
import com.flowbox.core.model.AutoArchiveRule
import com.flowbox.core.model.BrowserBookmark
import com.flowbox.core.model.CloudTransferStatus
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class InMemoryDownloadRepository(
    initialTasks: List<DownloadTask> = emptyList(),
) : DownloadRepository {
    private val state = MutableStateFlow(initialTasks.associateBy { it.id })

    override fun observeTasks(): Flow<List<DownloadTask>> =
        state.map { map -> map.values.sortedByDescending { it.createdAtMillis } }

    override fun observeTaskById(taskId: String): Flow<DownloadTask?> =
        state.map { it[taskId] }

    override suspend fun getTaskById(taskId: String): DownloadTask? = state.value[taskId]

    override suspend fun upsertTask(task: DownloadTask) {
        val now = System.currentTimeMillis()
        val stamped = task.copy(
            createdAtMillis = if (task.createdAtMillis == 0L) now else task.createdAtMillis,
            updatedAtMillis = now,
        )
        state.update { it + (stamped.id to stamped) }
    }

    override suspend fun updateProgress(
        taskId: String,
        progress: Float,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        etaSeconds: Long?,
        readyForStreaming: Boolean,
        streamBufferPercent: Float,
    ) {
        val current = state.value[taskId] ?: return
        upsertTask(
            current.copy(
                progress = progress.coerceIn(0f, 1f),
                downloadedBytes = downloadedBytes,
                totalBytes = totalBytes,
                speedBytesPerSec = speedBytesPerSec,
                etaSeconds = etaSeconds,
                readyForStreaming = readyForStreaming || current.readyForStreaming,
                streamBufferPercent = streamBufferPercent,
            ),
        )
    }

    override suspend fun updateStatus(
        taskId: String,
        status: DownloadStatus,
        outputPath: String?,
        errorMessage: String?,
    ) {
        val current = state.value[taskId] ?: return
        upsertTask(
            current.copy(
                status = status,
                progress = if (status == DownloadStatus.COMPLETED) 1f else current.progress,
                outputPath = outputPath ?: current.outputPath,
                errorMessage = errorMessage,
                speedBytesPerSec = if (status == DownloadStatus.DOWNLOADING) current.speedBytesPerSec else 0L,
            ),
        )
    }

    override suspend fun deleteTask(taskId: String) {
        state.update { it - taskId }
    }

    override suspend fun clearCompleted() {
        state.update { map ->
            map.filterValues { it.status != DownloadStatus.COMPLETED && it.status != DownloadStatus.CANCELLED }
        }
    }

    override suspend fun clearFailed() {
        state.update { map ->
            map.filterValues { it.status != DownloadStatus.FAILED }
        }
    }
}

class InMemorySettingsRepository(
    initial: AppSettings = AppSettings(),
) : SettingsRepository {
    private val state = MutableStateFlow(initial)

    override fun observeSettings(): Flow<AppSettings> = state

    override suspend fun getSettings(): AppSettings = state.value

    override suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        state.update(transform)
    }

    override suspend fun updateThemePreset(preset: AppThemePreset) =
        updateSettings { it.copy(themePreset = preset) }

    override suspend fun updateProgressBarStyle(style: ProgressBarStyle) =
        updateSettings { it.copy(progressBarStyle = style) }

    override suspend fun updateGlassBlurIntensity(intensity: Float) =
        updateSettings { it.copy(glassBlurIntensity = intensity.coerceIn(0f, 1f)) }

    override suspend fun updateDownloadThreads(threads: Int) =
        updateSettings { it.copy(downloadThreads = threads.coerceIn(1, 32)) }

    override suspend fun updateMaxConcurrentYtDownloads(count: Int) =
        updateSettings { it.copy(maxConcurrentYtDownloads = count.coerceIn(1, 5)) }

    override suspend fun updateContentViewMode(mode: ContentViewMode) =
        updateSettings { it.copy(contentViewMode = mode) }

    override suspend fun updateSchedulePolicy(policy: SchedulePolicy) =
        updateSettings { it.copy(schedulePolicy = policy) }

    override suspend fun updateYtDlpVersion(version: String, updatedAtMillis: Long) =
        updateSettings { it.copy(ytDlpVersion = version, ytDlpLastUpdatedMillis = updatedAtMillis) }
}

class InMemoryRemoteAccountRepository(
    initial: List<RemoteAccount> = emptyList(),
    private val credentialStore: SecureCredentialStore = InMemoryCredentialStore(),
) : RemoteAccountRepository {
    private val state = MutableStateFlow(initial.associateBy { it.id })

    override fun observeAccounts(): Flow<List<RemoteAccount>> =
        state.map { map -> map.values.sortedBy { it.displayName } }

    override suspend fun getAccountById(accountId: String): RemoteAccount? = state.value[accountId]

    override suspend fun upsertAccount(account: RemoteAccount, credentials: RemoteCredentials?) {
        state.update { it + (account.id to account) }
        if (credentials != null) credentialStore.save(account.id, credentials)
    }

    override suspend fun getCredentials(accountId: String): RemoteCredentials? =
        credentialStore.get(accountId)

    override suspend fun deleteAccount(accountId: String) {
        state.update { it - accountId }
        credentialStore.delete(accountId)
    }
}

class InMemoryAutoArchiveRepository(
    initial: List<AutoArchiveRule> = emptyList(),
) : AutoArchiveRepository {
    private val state = MutableStateFlow(initial.associateBy { it.id })

    override fun observeRules(): Flow<List<AutoArchiveRule>> =
        state.map { map -> map.values.sortedBy { it.name } }

    override suspend fun getRuleById(ruleId: String): AutoArchiveRule? = state.value[ruleId]

    override suspend fun upsertRule(rule: AutoArchiveRule) {
        state.update { it + (rule.id to rule) }
    }

    override suspend fun deleteRule(ruleId: String) {
        state.update { it - ruleId }
    }
}

class InMemoryCookieRepository : CookieRepository {
    private val state = MutableStateFlow<Map<String, SiteCookieRecord>>(emptyMap())

    override fun observeCookies(): Flow<List<SiteCookieRecord>> =
        state.map { map -> map.values.sortedByDescending { it.updatedAtMillis } }

    override suspend fun getCookieForDomain(domain: String): SiteCookieRecord? =
        domainLookupCandidates(domain).firstNotNullOfOrNull { state.value[it] }

    override suspend fun saveCookie(record: SiteCookieRecord) {
        val domain = normalizeDomain(record.domain)
        val stamped = record.copy(
            domain = domain,
            updatedAtMillis = if (record.updatedAtMillis == 0L) System.currentTimeMillis() else record.updatedAtMillis,
        )
        state.update { it + (domain to stamped) }
    }

    override suspend fun deleteCookie(domain: String) {
        state.update { it - normalizeDomain(domain) }
    }

    override suspend fun formatNetscapeCookies(domain: String): String {
        val record = getCookieForDomain(domain) ?: return ""
        return buildNetscapeCookieText(record.domain, record.cookieString)
    }
}

class InMemoryBookmarkRepository(
    initial: List<BrowserBookmark> = emptyList(),
) : BookmarkRepository {
    private val state = MutableStateFlow(initial.associateBy { it.id })

    override fun observeBookmarks(): Flow<List<BrowserBookmark>> =
        state.map { map -> map.values.sortedByDescending { it.createdAtMillis } }

    override suspend fun upsertBookmark(bookmark: BrowserBookmark) {
        state.update { it + (bookmark.id to bookmark) }
    }

    override suspend fun deleteBookmark(bookmarkId: String) {
        state.update { it - bookmarkId }
    }
}

class InMemoryPlaybackHistoryRepository : PlaybackHistoryRepository {
    private val state = MutableStateFlow<Map<String, Pair<Long, PlaybackItem>>>(emptyMap())

    override fun observeRecentItems(limit: Int): Flow<List<PlaybackItem>> =
        state.map { map ->
            map.values.sortedByDescending { it.first }.take(limit).map { it.second }
        }

    override suspend fun getLastPosition(itemId: String): Long =
        state.value[itemId]?.second?.lastPositionMillis ?: 0L

    override suspend fun savePlaybackState(item: PlaybackItem, positionMillis: Long) {
        val updated = item.copy(lastPositionMillis = positionMillis)
        state.update { it + (item.id to (System.currentTimeMillis() to updated)) }
    }
}

class InMemoryCloudTransferRepository : CloudTransferRepository {
    private val state = MutableStateFlow<Map<String, CloudTransferTask>>(emptyMap())

    override fun observeTransfers(): Flow<List<CloudTransferTask>> =
        state.map { map -> map.values.sortedByDescending { it.createdAtMillis } }

    override suspend fun upsertTransfer(task: CloudTransferTask) {
        val normalized = task.copy(
            speedBytesPerSec = if (task.status == CloudTransferStatus.RUNNING) task.speedBytesPerSec.coerceAtLeast(0L) else 0L,
        )
        state.update { it + (normalized.id to normalized) }
    }

    override suspend fun deleteTransfer(transferId: String) {
        state.update { it - transferId }
    }

    override suspend fun clearCompleted() {
        state.update { map ->
            map.filterValues {
                it.status != CloudTransferStatus.COMPLETED && it.status != CloudTransferStatus.CANCELLED
            }
        }
    }
}
