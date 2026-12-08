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
import com.flowbox.core.data.db.AppSettingsDao
import com.flowbox.core.data.db.AppSettingsEntity
import com.flowbox.core.data.db.AutoArchiveRuleDao
import com.flowbox.core.data.db.AutoArchiveRuleEntity
import com.flowbox.core.data.db.BrowserBookmarkDao
import com.flowbox.core.data.db.BrowserBookmarkEntity
import com.flowbox.core.data.db.CloudTransferDao
import com.flowbox.core.data.db.CloudTransferEntity
import com.flowbox.core.data.db.DownloadTaskDao
import com.flowbox.core.data.db.DownloadTaskEntity
import com.flowbox.core.data.db.PlaybackHistoryDao
import com.flowbox.core.data.db.PlaybackHistoryEntity
import com.flowbox.core.data.db.RemoteAccountDao
import com.flowbox.core.data.db.RemoteAccountEntity
import com.flowbox.core.data.db.SiteCookieDao
import com.flowbox.core.data.db.SiteCookieEntity
import com.flowbox.core.data.security.SecureCredentialStore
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
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal val FlowBoxJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

class RoomDownloadRepository(
    private val dao: DownloadTaskDao,
    private val json: Json = FlowBoxJson,
) : DownloadRepository {
    override fun observeTasks(): Flow<List<DownloadTask>> =
        dao.observeAll().map { entities ->
            entities.mapNotNull { runCatching { json.decodeFromString<DownloadTask>(it.payloadJson) }.getOrNull() }
        }

    override fun observeTaskById(taskId: String): Flow<DownloadTask?> =
        dao.observeById(taskId).map { entity ->
            entity?.let { runCatching { json.decodeFromString<DownloadTask>(it.payloadJson) }.getOrNull() }
        }

    override suspend fun getTaskById(taskId: String): DownloadTask? =
        dao.getById(taskId)?.let { runCatching { json.decodeFromString<DownloadTask>(it.payloadJson) }.getOrNull() }

    override suspend fun upsertTask(task: DownloadTask) {
        val now = System.currentTimeMillis()
        val stamped = task.copy(
            createdAtMillis = if (task.createdAtMillis == 0L) now else task.createdAtMillis,
            updatedAtMillis = now,
        )
        dao.upsert(
            DownloadTaskEntity(
                id = stamped.id,
                status = stamped.status.name,
                createdAtMillis = stamped.createdAtMillis,
                updatedAtMillis = stamped.updatedAtMillis,
                payloadJson = json.encodeToString(stamped),
            ),
        )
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
        val current = getTaskById(taskId) ?: return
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
        val current = getTaskById(taskId) ?: return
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

    override suspend fun deleteTask(taskId: String) = dao.deleteById(taskId)

    override suspend fun clearCompleted() = dao.clearCompleted()

    override suspend fun clearFailed() = dao.clearFailed()
}

class RoomSettingsRepository(
    private val dao: AppSettingsDao,
    private val json: Json = FlowBoxJson,
) : SettingsRepository {
    override fun observeSettings(): Flow<AppSettings> =
        dao.observe().map { entity ->
            entity?.let { runCatching { json.decodeFromString<AppSettings>(it.payloadJson) }.getOrNull() }
                ?: AppSettings()
        }

    override suspend fun getSettings(): AppSettings =
        dao.get()?.let { runCatching { json.decodeFromString<AppSettings>(it.payloadJson) }.getOrNull() }
            ?: AppSettings()

    override suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(getSettings())
        dao.upsert(AppSettingsEntity(id = 1, payloadJson = json.encodeToString(updated)))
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

class RoomRemoteAccountRepository(
    private val dao: RemoteAccountDao,
    private val credentialStore: SecureCredentialStore,
    private val json: Json = FlowBoxJson,
) : RemoteAccountRepository {
    override fun observeAccounts(): Flow<List<RemoteAccount>> =
        dao.observeAll().map { entities ->
            entities.mapNotNull { runCatching { json.decodeFromString<RemoteAccount>(it.payloadJson) }.getOrNull() }
        }

    override suspend fun getAccountById(accountId: String): RemoteAccount? =
        dao.getById(accountId)?.let { runCatching { json.decodeFromString<RemoteAccount>(it.payloadJson) }.getOrNull() }

    override suspend fun upsertAccount(account: RemoteAccount, credentials: RemoteCredentials?) {
        dao.upsert(
            RemoteAccountEntity(
                id = account.id,
                displayName = account.displayName,
                protocol = account.protocol.name,
                payloadJson = json.encodeToString(account),
            ),
        )
        if (credentials != null) {
            credentialStore.save(account.id, credentials)
        }
    }

    override suspend fun getCredentials(accountId: String): RemoteCredentials? =
        credentialStore.get(accountId)

    override suspend fun deleteAccount(accountId: String) {
        dao.deleteById(accountId)
        credentialStore.delete(accountId)
    }
}

class RoomAutoArchiveRepository(
    private val dao: AutoArchiveRuleDao,
    private val json: Json = FlowBoxJson,
) : AutoArchiveRepository {
    override fun observeRules(): Flow<List<AutoArchiveRule>> =
        dao.observeAll().map { entities ->
            entities.mapNotNull { runCatching { json.decodeFromString<AutoArchiveRule>(it.payloadJson) }.getOrNull() }
        }

    override suspend fun getRuleById(ruleId: String): AutoArchiveRule? =
        dao.getById(ruleId)?.let { runCatching { json.decodeFromString<AutoArchiveRule>(it.payloadJson) }.getOrNull() }

    override suspend fun upsertRule(rule: AutoArchiveRule) {
        dao.upsert(
            AutoArchiveRuleEntity(
                id = rule.id,
                name = rule.name,
                payloadJson = json.encodeToString(rule),
            ),
        )
    }

    override suspend fun deleteRule(ruleId: String) = dao.deleteById(ruleId)
}

class RoomCookieRepository(
    private val dao: SiteCookieDao,
    private val credentialStore: SecureCredentialStore? = null,
) : CookieRepository {
    override fun observeCookies(): Flow<List<SiteCookieRecord>> =
        dao.observeAll().map { entities ->
            entities.map { entity ->
                SiteCookieRecord(
                    domain = entity.domain,
                    cookieString = resolveCookieValue(entity),
                    updatedAtMillis = entity.updatedAtMillis,
                )
            }
        }

    override suspend fun getCookieForDomain(domain: String): SiteCookieRecord? {
        for (candidate in domainLookupCandidates(domain)) {
            val entity = dao.getByDomain(candidate)
            if (entity != null) {
                return SiteCookieRecord(
                    domain = entity.domain,
                    cookieString = resolveCookieValue(entity),
                    updatedAtMillis = entity.updatedAtMillis,
                )
            }
        }
        return null
    }

    override suspend fun saveCookie(record: SiteCookieRecord) {
        val domain = normalizeDomain(record.domain)
        val storedInRoom = if (credentialStore != null) {
            credentialStore.save(
                accountId = cookieStoreKey(domain),
                credentials = RemoteCredentials(
                    accessToken = record.cookieString,
                    domain = domain,
                ),
            )
            // Never persist plaintext cookie values in Room SQLite when encrypted store is active.
            ""
        } else {
            record.cookieString
        }
        dao.upsert(
            SiteCookieEntity(
                domain = domain,
                cookieString = storedInRoom,
                updatedAtMillis = if (record.updatedAtMillis == 0L) System.currentTimeMillis() else record.updatedAtMillis,
            ),
        )
    }

    override suspend fun deleteCookie(domain: String) {
        val normalized = normalizeDomain(domain)
        dao.deleteByDomain(normalized)
        credentialStore?.delete(cookieStoreKey(normalized))
        credentialStore?.delete("cookie_$normalized")
    }

    override suspend fun formatNetscapeCookies(domain: String): String {
        val record = getCookieForDomain(domain) ?: return ""
        return buildNetscapeCookieText(record.domain, record.cookieString)
    }

    private fun resolveCookieValue(entity: SiteCookieEntity): String {
        val encrypted = credentialStore?.get(cookieStoreKey(entity.domain))?.accessToken
        if (!encrypted.isNullOrBlank()) return encrypted
        return entity.cookieString
    }

    companion object {
        internal fun cookieStoreKey(normalizedDomain: String): String = "site_cookie::$normalizedDomain"
    }
}

class RoomBookmarkRepository(
    private val dao: BrowserBookmarkDao,
) : BookmarkRepository {
    override fun observeBookmarks(): Flow<List<BrowserBookmark>> =
        dao.observeAll().map { entities ->
            entities.map { BrowserBookmark(it.id, it.title, it.url, it.iconLabel, it.createdAtMillis) }
        }

    override suspend fun upsertBookmark(bookmark: BrowserBookmark) {
        dao.upsert(
            BrowserBookmarkEntity(
                id = bookmark.id,
                title = bookmark.title,
                url = bookmark.url,
                iconLabel = bookmark.iconLabel,
                createdAtMillis = if (bookmark.createdAtMillis == 0L) System.currentTimeMillis() else bookmark.createdAtMillis,
            ),
        )
    }

    override suspend fun deleteBookmark(bookmarkId: String) = dao.deleteById(bookmarkId)
}

class RoomPlaybackHistoryRepository(
    private val dao: PlaybackHistoryDao,
    private val json: Json = FlowBoxJson,
) : PlaybackHistoryRepository {
    override fun observeRecentItems(limit: Int): Flow<List<PlaybackItem>> =
        dao.observeRecent(limit).map { entities ->
            entities.mapNotNull { runCatching { json.decodeFromString<PlaybackItem>(it.payloadJson) }.getOrNull() }
        }

    override suspend fun getLastPosition(itemId: String): Long =
        dao.getById(itemId)?.lastPositionMillis ?: 0L

    override suspend fun savePlaybackState(item: PlaybackItem, positionMillis: Long) {
        val updated = item.copy(lastPositionMillis = positionMillis)
        dao.upsert(
            PlaybackHistoryEntity(
                id = updated.id,
                lastPositionMillis = positionMillis,
                updatedAtMillis = System.currentTimeMillis(),
                payloadJson = json.encodeToString(updated),
            ),
        )
    }
}

class RoomCloudTransferRepository(
    private val dao: CloudTransferDao,
    private val json: Json = FlowBoxJson,
) : CloudTransferRepository {
    override fun observeTransfers(): Flow<List<CloudTransferTask>> =
        dao.observeAll().map { entities ->
            entities.mapNotNull { runCatching { json.decodeFromString<CloudTransferTask>(it.payloadJson) }.getOrNull() }
        }

    override suspend fun upsertTransfer(task: CloudTransferTask) {
        val stamped = task.copy(
            speedBytesPerSec = if (task.status == CloudTransferStatus.RUNNING) task.speedBytesPerSec.coerceAtLeast(0L) else 0L,
            createdAtMillis = if (task.createdAtMillis == 0L) System.currentTimeMillis() else task.createdAtMillis,
        )
        dao.upsert(
            CloudTransferEntity(
                id = stamped.id,
                status = stamped.status.name,
                createdAtMillis = stamped.createdAtMillis,
                payloadJson = json.encodeToString(stamped),
            ),
        )
    }

    override suspend fun deleteTransfer(transferId: String) = dao.deleteById(transferId)

    override suspend fun clearCompleted() = dao.clearCompleted()
}

internal fun normalizeDomain(domain: String): String =
    domain.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore("/").removePrefix(".")

internal fun domainLookupCandidates(domain: String): List<String> {
    val normalized = normalizeDomain(domain)
    if (normalized.isEmpty()) return emptyList()
    val candidates = mutableListOf(normalized)
    var current = normalized
    while (current.contains('.')) {
        val next = current.substringAfter('.')
        if (!next.contains('.')) break
        candidates += next
        current = next
    }
    return candidates.distinct()
}

internal fun buildNetscapeCookieText(domain: String, cookieHeader: String): String {
    val normalized = normalizeDomain(domain)
        .replace(Regex("[\r\n\t\u0000]"), "")
    val sb = StringBuilder("# Netscape HTTP Cookie File\n")
    cookieHeader.split(";")
        .map { it.trim() }
        .filter { it.contains("=") }
        .forEach { pair ->
            val idx = pair.indexOf('=')
            val name = pair.substring(0, idx).trim().replace(Regex("[\r\n\t\u0000]"), "")
            val value = pair.substring(idx + 1).trim().replace(Regex("[\r\n\t\u0000]"), "")
            if (name.isNotEmpty() && normalized.isNotEmpty()) {
                sb.append(".").append(normalized).append("\tTRUE\t/\tTRUE\t0\t")
                    .append(name).append("\t").append(value).append("\n")
            }
        }
    return sb.toString()
}
