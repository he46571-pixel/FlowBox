package com.flowbox.feature.cloud

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.flowbox.core.data.GoogleOAuthCallbackBus
import com.flowbox.core.data.RemoteCredentials
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.core.model.AppSettings
import com.flowbox.core.model.AutoArchiveRule
import com.flowbox.core.model.CloudSortField
import com.flowbox.core.model.CloudTransferDirection
import com.flowbox.core.model.CloudTransferStatus
import com.flowbox.core.model.CloudTransferTask
import com.flowbox.core.model.ContentViewMode
import com.flowbox.core.model.PlaybackItem
import com.flowbox.core.model.PlaybackSourceType
import com.flowbox.core.model.RemoteAccount
import com.flowbox.core.model.RemoteFileItem
import com.flowbox.core.model.RemoteProtocol
import com.flowbox.core.model.SortDirection
import com.flowbox.core.model.SubtitleTrack
import com.flowbox.feature.cloud.provider.CloudFileSorter
import com.flowbox.feature.cloud.provider.CloudPathUtils
import com.flowbox.feature.cloud.provider.DiscoveredSmbHost
import com.flowbox.feature.cloud.provider.GoogleDriveProvider
import com.flowbox.feature.cloud.provider.LanSmbDiscovery
import com.flowbox.feature.cloud.transfer.CloudTransferWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

data class CloudUiState(
    val accounts: List<RemoteAccount> = emptyList(),
    val selectedAccountId: String? = null,
    val currentPath: String = "/",
    val files: List<RemoteFileItem> = emptyList(),
    val isLoadingFiles: Boolean = false,
    val fileError: String? = null,
    val transfers: List<CloudTransferTask> = emptyList(),
    val autoArchiveRules: List<AutoArchiveRule> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val isTestingConnection: Boolean = false,
    val mountError: String? = null,
    val isScanningLan: Boolean = false,
    val discoveredHosts: List<DiscoveredSmbHost> = emptyList(),
    val statusMessage: String? = null,
    val trackedUploadIds: Set<String> = emptySet(),
    val isUploadPopupHidden: Boolean = false,
) {
    val selectedAccount: RemoteAccount?
        get() = accounts.firstOrNull { it.id == selectedAccountId } ?: accounts.firstOrNull()

    val uploadPopupTasks: List<CloudTransferTask>
        get() = if (trackedUploadIds.isEmpty()) emptyList() else transfers.filter { it.id in trackedUploadIds }
}

class CloudViewModel(
    private val appContext: Context,
    private val appContainer: FlowBoxAppContainer,
) : ViewModel() {

    private val providerRegistry = CloudServiceLocator.getOrCreateProviderRegistry(appContainer)
    private val transferEngine = CloudServiceLocator.getOrCreateTransferEngine(appContainer)
    private val lanDiscovery = LanSmbDiscovery(appContext)
    private val directoryLoadSeq = AtomicLong(0L)

    private data class BrowserState(
        val selectedAccountId: String? = null,
        val currentPath: String = "/",
        val files: List<RemoteFileItem> = emptyList(),
        val isLoadingFiles: Boolean = false,
        val fileError: String? = null,
        val isTestingConnection: Boolean = false,
        val mountError: String? = null,
        val isScanningLan: Boolean = false,
        val discoveredHosts: List<DiscoveredSmbHost> = emptyList(),
        val statusMessage: String? = null,
        val trackedUploadIds: Set<String> = emptySet(),
        val isUploadPopupHidden: Boolean = false,
    )

    private val browserState = MutableStateFlow(BrowserState())

    val uiState: StateFlow<CloudUiState> = combine(
        appContainer.repositories.remoteAccounts.observeAccounts(),
        appContainer.repositories.cloudTransfers.observeTransfers(),
        appContainer.repositories.autoArchive.observeRules(),
        appContainer.repositories.settings.observeSettings(),
        browserState,
    ) { accounts, transfers, rules, settings, browser ->
        val resolvedAccountId = browser.selectedAccountId?.takeIf { id -> accounts.any { it.id == id } }
            ?: accounts.firstOrNull()?.id
        CloudUiState(
            accounts = accounts,
            selectedAccountId = resolvedAccountId,
            currentPath = browser.currentPath,
            files = CloudFileSorter.sort(
                items = browser.files,
                field = settings.cloudSortField,
                direction = settings.cloudSortDirection,
            ),
            isLoadingFiles = browser.isLoadingFiles,
            fileError = browser.fileError,
            transfers = transfers,
            autoArchiveRules = rules,
            settings = settings,
            isTestingConnection = browser.isTestingConnection,
            mountError = browser.mountError,
            isScanningLan = browser.isScanningLan,
            discoveredHosts = browser.discoveredHosts,
            statusMessage = browser.statusMessage,
            trackedUploadIds = browser.trackedUploadIds,
            isUploadPopupHidden = browser.isUploadPopupHidden,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CloudUiState(),
    )

    init {
        CloudServiceLocator.registerAppContainer(appContainer)
        viewModelScope.launch {
            val completedSeen = mutableSetOf<String>()
            appContainer.repositories.cloudTransfers.observeTransfers().collect { transfers ->
                val state = browserState.value
                val newlyCompleted = transfers.filter {
                    it.direction == CloudTransferDirection.UPLOAD &&
                        it.status == CloudTransferStatus.COMPLETED &&
                        it.accountId == state.selectedAccountId &&
                        completedSeen.add(it.id)
                }
                if (newlyCompleted.isNotEmpty() && state.trackedUploadIds.any { id -> newlyCompleted.any { it.id == id } }) {
                    refreshCurrentDirectory()
                }
            }
        }
        viewModelScope.launch {
            appContainer.repositories.remoteAccounts.observeAccounts().collect { accounts ->
                val currentSelected = browserState.value.selectedAccountId
                val nextAccount = accounts.firstOrNull { it.id == currentSelected } ?: accounts.firstOrNull()
                if (nextAccount != null && currentSelected != nextAccount.id) {
                    // Only auto-select on initial load or when the previously selected account changed/was deleted.
                    // Never reset currentPath back to "/" when an empty directory emits files.isEmpty().
                    selectAccount(nextAccount.id)
                } else if (nextAccount == null) {
                    browserState.update {
                        it.copy(
                            selectedAccountId = null,
                            currentPath = "/",
                            files = emptyList(),
                            fileError = null,
                        )
                    }
                }
            }
        }
    }

    fun selectAccount(accountId: String) {
        browserState.update {
            it.copy(
                selectedAccountId = accountId,
                currentPath = "/",
                files = emptyList(),
                fileError = null,
            )
        }
        loadDirectory(accountId, "/")
    }

    fun navigateToPath(path: String) {
        val account = uiState.value.selectedAccount ?: return
        val normalized = CloudPathUtils.normalizeRemotePath(path)
        browserState.update { it.copy(currentPath = normalized, fileError = null) }
        loadDirectory(account.id, normalized)
    }

    fun refreshCurrentDirectory() {
        val state = uiState.value
        val account = state.selectedAccount ?: return
        loadDirectory(account.id, state.currentPath)
    }

    suspend fun getCredentialsForAccount(accountId: String): RemoteCredentials? =
        appContainer.repositories.remoteAccounts.getCredentials(accountId)

    private fun loadDirectory(accountId: String, remotePath: String) {
        val normalizedTarget = CloudPathUtils.normalizeRemotePath(remotePath)
        val seq = directoryLoadSeq.incrementAndGet()
        viewModelScope.launch {
            val account = appContainer.repositories.remoteAccounts.getAccountById(accountId) ?: return@launch
            browserState.update { it.copy(isLoadingFiles = true, fileError = null) }
            val credentials = appContainer.repositories.remoteAccounts.getCredentials(accountId)
            val provider = providerRegistry.providerFor(account.protocol)

            // Refresh quota quietly if missing or stale
            provider.fetchQuota(account, credentials).onSuccess { quota ->
                val isUnlimited = CloudPathUtils.isUnlimitedQuota(quota.totalBytes, quota.freeBytes)
                val nextTotal = when {
                    isUnlimited -> -1L
                    quota.totalBytes > 0L -> quota.totalBytes
                    CloudPathUtils.isUnlimitedQuota(account.totalSpaceBytes, account.freeSpaceBytes) -> null
                    else -> account.totalSpaceBytes
                }
                val nextFree = if (isUnlimited) -1L else quota.freeBytes
                appContainer.repositories.remoteAccounts.upsertAccount(
                    account.copy(
                        totalSpaceBytes = nextTotal,
                        freeSpaceBytes = nextFree,
                        isConnected = true,
                        lastSyncedAtMillis = System.currentTimeMillis(),
                    ),
                )
            }

            val result = provider.listFiles(account, credentials, normalizedTarget)
            if (directoryLoadSeq.get() != seq) {
                return@launch
            }
            result.fold(
                onSuccess = { items ->
                    browserState.update {
                        it.copy(
                            isLoadingFiles = false,
                            files = items,
                            fileError = null,
                        )
                    }
                },
                onFailure = { error ->
                    browserState.update {
                        it.copy(
                            isLoadingFiles = false,
                            fileError = error.message ?: "讀取遠端目錄失敗",
                        )
                    }
                },
            )
        }
    }

    fun scanLanSmbHosts() {
        viewModelScope.launch {
            browserState.update { it.copy(isScanningLan = true, mountError = null) }
            val hosts = runCatching { lanDiscovery.discoverHosts() }.getOrDefault(emptyList())
            browserState.update {
                it.copy(
                    isScanningLan = false,
                    discoveredHosts = hosts,
                    statusMessage = if (hosts.isEmpty()) "未掃描到區網 SMB 裝置，可手動輸入 IP" else "發現 ${hosts.size} 台區網主機",
                )
            }
        }
    }

    fun testAndSaveMount(
        protocol: RemoteProtocol,
        displayName: String,
        hostOrEndpoint: String,
        portText: String,
        shareName: String,
        rootPath: String,
        username: String,
        password: String,
        domain: String,
        useTls: Boolean,
        customClientId: String,
        accessToken: String,
        refreshToken: String,
        existingAccountId: String? = null,
        onSuccess: () -> Unit,
    ) {
        viewModelScope.launch {
            browserState.update { it.copy(isTestingConnection = true, mountError = null) }
            val accountId = existingAccountId ?: "acct_${UUID.randomUUID().toString().take(8)}"
            val parsedPort = portText.trim().toIntOrNull()
            val cleanedName = displayName.trim().ifEmpty {
                when (protocol) {
                    RemoteProtocol.GOOGLE_DRIVE -> "Google 雲端硬碟"
                    RemoteProtocol.WEBDAV -> hostOrEndpoint.trim().ifEmpty { "WebDAV" }
                    RemoteProtocol.SMB -> hostOrEndpoint.trim().ifEmpty { "SMB NAS" }
                }
            }
            val normalizedRootPath = normalizeAccountRootPath(protocol, rootPath)
            val account = RemoteAccount(
                id = accountId,
                displayName = cleanedName,
                protocol = protocol,
                hostOrEndpoint = when (protocol) {
                    RemoteProtocol.GOOGLE_DRIVE -> "https://www.googleapis.com/drive/v3"
                    else -> hostOrEndpoint.trim()
                },
                port = parsedPort,
                shareName = shareName.trim().takeIf { it.isNotEmpty() },
                rootPath = normalizedRootPath,
                username = username.trim().takeIf { it.isNotEmpty() },
                useTls = useTls,
                customClientId = customClientId.trim().takeIf { it.isNotEmpty() },
                isConnected = true,
                lastSyncedAtMillis = System.currentTimeMillis(),
            )
            // Preserve empty password "" for WebDAV/SMB accounts so Basic/SMB auth is not dropped
            val resolvedPassword = when (protocol) {
                RemoteProtocol.GOOGLE_DRIVE -> password.takeIf { it.isNotEmpty() }
                RemoteProtocol.WEBDAV, RemoteProtocol.SMB -> password
            }
            val credentials = RemoteCredentials(
                username = username.trim().takeIf { it.isNotEmpty() },
                password = resolvedPassword,
                accessToken = accessToken.trim().takeIf { it.isNotEmpty() },
                refreshToken = refreshToken.trim().takeIf { it.isNotEmpty() },
                domain = domain.trim().takeIf { it.isNotEmpty() },
            )

            val provider = providerRegistry.providerFor(protocol)
            val testResult = provider.testConnection(account, credentials)
            testResult.fold(
                onSuccess = { quota ->
                    val isUnlimited = quota != null && CloudPathUtils.isUnlimitedQuota(quota.totalBytes, quota.freeBytes)
                    val connectedAccount = account.copy(
                        totalSpaceBytes = when {
                            isUnlimited -> -1L
                            quota != null && quota.totalBytes > 0L -> quota.totalBytes
                            else -> null
                        },
                        freeSpaceBytes = if (isUnlimited) -1L else quota?.freeBytes,
                        isConnected = true,
                        lastSyncedAtMillis = System.currentTimeMillis(),
                    )
                    // Preserve any refreshed OAuth access/refresh tokens saved into credentialStore during testConnection
                    val storedAfterTest = appContainer.credentialStore.get(account.id)
                    val finalCredentials = if (storedAfterTest != null) {
                        credentials.copy(
                            accessToken = storedAfterTest.accessToken?.takeIf { it.isNotBlank() }
                                ?: credentials.accessToken,
                            refreshToken = storedAfterTest.refreshToken?.takeIf { it.isNotBlank() }
                                ?: credentials.refreshToken,
                            password = storedAfterTest.password ?: credentials.password,
                        )
                    } else {
                        credentials
                    }
                    appContainer.repositories.remoteAccounts.upsertAccount(connectedAccount, finalCredentials)
                    val actionMsg = if (existingAccountId != null) {
                        "已更新掛載「${connectedAccount.displayName}」"
                    } else {
                        "已掛載「${connectedAccount.displayName}」"
                    }
                    browserState.update {
                        it.copy(
                            isTestingConnection = false,
                            mountError = null,
                            selectedAccountId = connectedAccount.id,
                            currentPath = "/",
                            statusMessage = actionMsg,
                        )
                    }
                    loadDirectory(connectedAccount.id, "/")
                    onSuccess()
                },
                onFailure = { error ->
                    browserState.update {
                        it.copy(
                            isTestingConnection = false,
                            mountError = error.message ?: "連線測試失敗，請檢查主機與憑證",
                        )
                    }
                },
            )
        }
    }

    fun exchangeDriveAuthCode(
        clientId: String,
        clientSecret: String,
        authCode: String,
        onTokensReceived: (accessToken: String, refreshToken: String) -> Unit,
    ) {
        viewModelScope.launch {
            browserState.update { it.copy(isTestingConnection = true, mountError = null) }
            val driveProvider = providerRegistry.providerFor(RemoteProtocol.GOOGLE_DRIVE) as? GoogleDriveProvider
            if (driveProvider == null) {
                browserState.update { it.copy(isTestingConnection = false, mountError = "Drive provider unavailable") }
                return@launch
            }
            val tempId = "oauth_tmp_${UUID.randomUUID()}"
            val result = driveProvider.exchangeAuthorizationCode(
                accountId = tempId,
                clientId = clientId.trim(),
                clientSecret = clientSecret.trim().takeIf { it.isNotEmpty() },
                authorizationCode = authCode.trim(),
                redirectUri = GoogleOAuthCallbackBus.peekRedirectUri()
                    ?: "com.flowbox.app:/oauth2redirect",
                codeVerifier = GoogleOAuthCallbackBus.peekCodeVerifier(),
            )
            GoogleOAuthCallbackBus.setCodeVerifier(null, null, null)
            appContainer.credentialStore.delete(tempId)
            result.fold(
                onSuccess = { creds ->
                    browserState.update {
                        it.copy(
                            isTestingConnection = false,
                            statusMessage = "已取得 Google OAuth Access Token",
                        )
                    }
                    onTokensReceived(creds.accessToken.orEmpty(), creds.refreshToken.orEmpty())
                },
                onFailure = { err ->
                    browserState.update {
                        it.copy(
                            isTestingConnection = false,
                            mountError = err.message ?: "OAuth 授權碼交換失敗",
                        )
                    }
                },
            )
        }
    }

    fun deleteAccount(accountId: String) {
        viewModelScope.launch {
            appContainer.repositories.remoteAccounts.deleteAccount(accountId)
            browserState.update { it.copy(statusMessage = "已移除遠端掛載") }
        }
    }

    fun createRemoteFolder(folderName: String) {
        val state = uiState.value
        val account = state.selectedAccount ?: return
        val trimmed = folderName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val credentials = appContainer.repositories.remoteAccounts.getCredentials(account.id)
            val provider = providerRegistry.providerFor(account.protocol)
            val targetPath = CloudPathUtils.joinRemotePath(state.currentPath, trimmed)
            provider.createDirectory(account, credentials, targetPath).fold(
                onSuccess = {
                    browserState.update { it.copy(statusMessage = "已建立資料夾：$trimmed") }
                    loadDirectory(account.id, state.currentPath)
                },
                onFailure = { err ->
                    browserState.update { it.copy(statusMessage = "建立資料夾失敗：${err.message}") }
                },
            )
        }
    }

    fun renameRemoteItem(item: RemoteFileItem, newName: String) {
        val state = uiState.value
        val account = state.selectedAccount ?: return
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed == item.name) return
        viewModelScope.launch {
            val credentials = appContainer.repositories.remoteAccounts.getCredentials(account.id)
            val provider = providerRegistry.providerFor(account.protocol)
            provider.rename(account, credentials, item.remotePath, trimmed).fold(
                onSuccess = {
                    browserState.update { it.copy(statusMessage = "已重新命名為 $trimmed") }
                    loadDirectory(account.id, state.currentPath)
                },
                onFailure = { err ->
                    browserState.update { it.copy(statusMessage = "重新命名失敗：${err.message}") }
                },
            )
        }
    }

    fun deleteRemoteItem(item: RemoteFileItem) {
        val state = uiState.value
        val account = state.selectedAccount ?: return
        viewModelScope.launch {
            val credentials = appContainer.repositories.remoteAccounts.getCredentials(account.id)
            val provider = providerRegistry.providerFor(account.protocol)
            provider.delete(account, credentials, item.remotePath, item.isDirectory).fold(
                onSuccess = {
                    browserState.update { it.copy(statusMessage = "已刪除 ${item.name}") }
                    loadDirectory(account.id, state.currentPath)
                },
                onFailure = { err ->
                    browserState.update { it.copy(statusMessage = "刪除失敗：${err.message}") }
                },
            )
        }
    }

    fun downloadSelectedItems(items: List<RemoteFileItem>) {
        if (items.isEmpty()) return
        items.forEach { item ->
            if (item.isDirectory) {
                downloadRemoteFolder(item)
            } else {
                downloadRemoteFile(item)
            }
        }
    }

    fun deleteSelectedItems(items: List<RemoteFileItem>) {
        if (items.isEmpty()) return
        val state = uiState.value
        val account = state.selectedAccount ?: return
        viewModelScope.launch {
            val credentials = appContainer.repositories.remoteAccounts.getCredentials(account.id)
            val provider = providerRegistry.providerFor(account.protocol)
            var deletedCount = 0
            var failedCount = 0
            for (item in items) {
                val res = provider.delete(account, credentials, item.remotePath, item.isDirectory)
                if (res.isSuccess) deletedCount++ else failedCount++
            }
            val msg = if (failedCount == 0) {
                "已刪除 $deletedCount 個遠端項目"
            } else {
                "已刪除 $deletedCount 個項目，$failedCount 個刪除失敗"
            }
            browserState.update { it.copy(statusMessage = msg) }
            loadDirectory(account.id, state.currentPath)
        }
    }

    fun streamRemoteFile(item: RemoteFileItem, onOpenPlayer: (PlaybackItem) -> Unit) {
        val account = uiState.value.selectedAccount ?: return
        viewModelScope.launch {
            browserState.update { it.copy(statusMessage = "正在準備串流：${item.name}") }
            val streamUrlResult = resolveRemoteProxyUrl(account.id, item.remotePath)
            streamUrlResult.fold(
                onSuccess = { streamUrl ->
                    val siblingFiles = uiState.value.files.ifEmpty {
                        val credentials = appContainer.repositories.remoteAccounts.getCredentials(account.id)
                        val provider = providerRegistry.providerFor(account.protocol)
                        provider.listFiles(account, credentials, CloudPathUtils.parentRemotePath(item.remotePath))
                            .getOrDefault(emptyList())
                    }
                    val subtitleTracks = buildExternalSubtitleTracks(account.id, item, siblingFiles)
                    val lastPos = appContainer.repositories.playbackHistory.getLastPosition(item.id)
                    onOpenPlayer(
                        PlaybackItem(
                            id = item.id,
                            title = item.name,
                            uri = streamUrl,
                            sourceType = PlaybackSourceType.REMOTE_STREAM,
                            mimeType = item.mimeType ?: CloudPathUtils.inferMimeType(item.name),
                            lastPositionMillis = lastPos,
                            subtitleTracks = subtitleTracks,
                            remoteAccountId = account.id,
                            remotePath = item.remotePath,
                            thumbnailUrl = item.thumbnailUrl,
                        ),
                    )
                },
                onFailure = { err ->
                    browserState.update { it.copy(statusMessage = "無法啟動線上串流：${err.message}") }
                },
            )
        }
    }

    private suspend fun resolveRemoteProxyUrl(accountId: String, remotePath: String): Result<String> {
        val resolved = appContainer.remoteStreamBridge.resolveStreamUrl(accountId, remotePath)
        return if (resolved.isSuccess) {
            resolved
        } else {
            runCatching {
                val proxy = CloudServiceLocator.getOrStartStreamProxy(appContainer)
                proxy.buildStreamUrl(accountId, remotePath)
            }
        }
    }

    private suspend fun buildExternalSubtitleTracks(
        accountId: String,
        videoItem: RemoteFileItem,
        siblingFiles: List<RemoteFileItem>,
    ): List<SubtitleTrack> {
        val videoBaseName = videoItem.name.substringBeforeLast('.')
        val allSubtitles = siblingFiles.filter { !it.isDirectory && CloudPathUtils.isSubtitleFile(it.name) }
        if (allSubtitles.isEmpty()) return emptyList()

        val stemMatched = allSubtitles.filter {
            RemoteEpisodeHelper.isSubtitleStemMatch(videoBaseName, it.name.substringBeforeLast('.'))
        }
        val videoCount = siblingFiles.count { !it.isDirectory && CloudPathUtils.isVideoFile(it.name, it.mimeType) }
        val candidates = if (stemMatched.isNotEmpty() || videoCount > 1) {
            stemMatched
        } else {
            allSubtitles
        }.sortedWith { s1, s2 ->
            val lenCmp = s1.name.length.compareTo(s2.name.length)
            if (lenCmp != 0) lenCmp else RemoteEpisodeHelper.naturalCompare(s1.name, s2.name)
        }

        return candidates.mapNotNull { sub ->
            val subUrl = resolveRemoteProxyUrl(accountId, sub.remotePath).getOrNull() ?: return@mapNotNull null
            SubtitleTrack(
                id = "remote_sub_${sub.id}",
                label = sub.name,
                language = CloudPathUtils.inferSubtitleLanguage(sub.name),
                uri = subUrl,
                isEmbedded = false,
            )
        }
    }

    fun downloadRemoteFile(item: RemoteFileItem) {
        if (item.isDirectory) {
            downloadRemoteFolder(item)
            return
        }
        val account = uiState.value.selectedAccount ?: return
        viewModelScope.launch {
            val downloadDir = resolveLocalDownloadDirectory()
            val resolvedName = resolveDownloadLocalName(item)
            val safeName = CloudPathUtils.sanitizeLocalFileName(resolvedName, fallback = "remote_download")
            val targetFile = resolveContainedFile(downloadDir, safeName)
            val result = transferEngine.createDownloadTask(
                accountId = account.id,
                remotePath = item.remotePath,
                localTargetFile = targetFile,
                expectedSizeBytes = item.sizeBytes,
            )
            result.fold(
                onSuccess = { task ->
                    val wifiOnly = uiState.value.settings.wifiOnlyDownloads
                    CloudServiceLocator.startTransfer(appContext, appContainer, task, wifiOnly)
                    browserState.update { it.copy(statusMessage = "開始下載：${item.name}") }
                },
                onFailure = { err ->
                    browserState.update { it.copy(statusMessage = "加入下載失敗：${err.message}") }
                },
            )
        }
    }

    fun downloadRemoteFolder(folderItem: RemoteFileItem) {
        if (!folderItem.isDirectory) {
            downloadRemoteFile(folderItem)
            return
        }
        val account = uiState.value.selectedAccount ?: return
        viewModelScope.launch {
            browserState.update { it.copy(statusMessage = "正在掃描資料夾「${folderItem.name}」...") }
            val credentials = appContainer.repositories.remoteAccounts.getCredentials(account.id)
            val provider = providerRegistry.providerFor(account.protocol)
            val downloadRoot = resolveLocalDownloadDirectory()
            val safeFolderName = CloudPathUtils.sanitizeLocalFileName(folderItem.name, fallback = "remote_folder")
            val localFolderBase = resolveContainedFile(downloadRoot, safeFolderName).apply { mkdirs() }

            val collectedFiles = withContext(Dispatchers.IO) {
                val collected = mutableListOf<Pair<RemoteFileItem, File>>()
                val visited = mutableSetOf<String>()
                suspend fun walk(remoteDir: String, localDir: File, depth: Int) {
                    val normalizedDir = CloudPathUtils.normalizeRemotePath(remoteDir)
                    if (depth > 16 || !visited.add(normalizedDir)) return
                    val entries = provider.listFiles(account, credentials, normalizedDir).getOrElse { emptyList() }
                    for (entry in entries) {
                        val normalizedEntry = CloudPathUtils.normalizeRemotePath(entry.remotePath)
                        if (normalizedEntry == normalizedDir || normalizedDir.startsWith("$normalizedEntry/")) {
                            continue
                        }
                        val safeEntryName = CloudPathUtils.sanitizeLocalFileName(entry.name, fallback = "item")
                        if (entry.isDirectory) {
                            val childLocalDir = resolveContainedFile(localDir, safeEntryName).apply { mkdirs() }
                            walk(normalizedEntry, childLocalDir, depth + 1)
                        } else {
                            val localFileName = CloudPathUtils.sanitizeLocalFileName(
                                resolveDownloadLocalName(entry),
                                fallback = safeEntryName,
                            )
                            val targetFile = resolveContainedFile(localDir, localFileName)
                            collected += entry to targetFile
                        }
                    }
                }
                walk(folderItem.remotePath, localFolderBase, 0)
                collected
            }

            if (collectedFiles.isEmpty()) {
                browserState.update { it.copy(statusMessage = "資料夾「${folderItem.name}」內沒有可下載的檔案") }
                return@launch
            }

            val wifiOnly = uiState.value.settings.wifiOnlyDownloads
            var queuedCount = 0
            for ((remoteFile, targetFile) in collectedFiles) {
                transferEngine.createDownloadTask(
                    accountId = account.id,
                    remotePath = remoteFile.remotePath,
                    localTargetFile = targetFile,
                    expectedSizeBytes = remoteFile.sizeBytes,
                ).onSuccess { task ->
                    queuedCount++
                    CloudServiceLocator.startTransfer(appContext, appContainer, task, wifiOnly)
                }
            }
            browserState.update {
                it.copy(statusMessage = "已將資料夾「${folderItem.name}」共 $queuedCount 個檔案加入下載")
            }
        }
    }

    private fun resolveDownloadLocalName(item: RemoteFileItem): String {
        val exportExt = GoogleDriveProvider.workspaceExportMapping(item.mimeType)?.second
        return if (exportExt != null && !item.name.endsWith(".$exportExt", ignoreCase = true)) {
            "${item.name}.$exportExt"
        } else {
            item.name
        }
    }

    fun uploadLocalUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val state = uiState.value
        val account = state.selectedAccount ?: return
        viewModelScope.launch {
            val stagedPaths = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri -> stageUriToTempFile(uri) }
            }
            if (stagedPaths.isEmpty()) {
                browserState.update { it.copy(statusMessage = "無法讀取選擇的本機檔案") }
                return@launch
            }
            val result = transferEngine.createUploadTasks(
                localPaths = stagedPaths,
                accountId = account.id,
                remoteFolder = state.currentPath,
                deleteLocalAfterUpload = true, // Clean up staged cache copy after verified upload
            )
            result.fold(
                onSuccess = { tasks ->
                    val wifiOnly = uiState.value.settings.wifiOnlyDownloads
                    tasks.forEach { task ->
                        CloudServiceLocator.startTransfer(appContext, appContainer, task, wifiOnly)
                    }
                    browserState.update {
                        it.copy(
                            trackedUploadIds = tasks.map { t -> t.id }.toSet(),
                            isUploadPopupHidden = false,
                            statusMessage = "已開始上傳 ${tasks.size} 個檔案至 ${account.displayName}",
                        )
                    }
                },
                onFailure = { err ->
                    browserState.update { it.copy(statusMessage = "上傳排程失敗：${err.message}") }
                },
            )
        }
    }

    fun saveAutoArchiveRule(
        name: String,
        targetAccountId: String,
        targetRemoteFolder: String,
        deleteLocalAfterUpload: Boolean,
        enabled: Boolean,
    ) {
        viewModelScope.launch {
            val rule = AutoArchiveRule(
                id = "rule_${UUID.randomUUID().toString().take(8)}",
                name = name.trim().ifEmpty { "自動歸檔規則" },
                enabled = enabled,
                targetAccountId = targetAccountId,
                targetRemoteFolder = CloudPathUtils.normalizeRemotePath(targetRemoteFolder),
                deleteLocalAfterUpload = deleteLocalAfterUpload,
            )
            appContainer.repositories.autoArchive.upsertRule(rule)
            browserState.update { it.copy(statusMessage = "已儲存自動歸檔規則「${rule.name}」") }
        }
    }

    fun toggleAutoArchiveRule(rule: AutoArchiveRule) {
        viewModelScope.launch {
            appContainer.repositories.autoArchive.upsertRule(rule.copy(enabled = !rule.enabled))
        }
    }

    fun deleteAutoArchiveRule(ruleId: String) {
        viewModelScope.launch {
            appContainer.repositories.autoArchive.deleteRule(ruleId)
        }
    }

    fun clearCompletedTransfers() {
        viewModelScope.launch {
            appContainer.repositories.cloudTransfers.clearCompleted()
        }
    }

    fun hideUploadPopup() {
        browserState.update { state ->
            val currentTasks = uiState.value.uploadPopupTasks
            val hasActive = currentTasks.any {
                it.status == CloudTransferStatus.QUEUED || it.status == CloudTransferStatus.RUNNING
            }
            if (hasActive) {
                state.copy(isUploadPopupHidden = true)
            } else {
                state.copy(trackedUploadIds = emptySet(), isUploadPopupHidden = false)
            }
        }
    }

    fun showUploadPopup() {
        browserState.update { it.copy(isUploadPopupHidden = false) }
    }

    fun cancelTransfer(transferId: String) {
        viewModelScope.launch {
            CloudServiceLocator.cancelTransferAndUpdateState(appContext, appContainer, transferId)
        }
    }

    fun cancelAllActivePopupUploads() {
        val activeIds = uiState.value.uploadPopupTasks
            .filter { it.status == CloudTransferStatus.QUEUED || it.status == CloudTransferStatus.RUNNING }
            .map { it.id }
        viewModelScope.launch {
            activeIds.forEach { id ->
                CloudServiceLocator.cancelTransferAndUpdateState(appContext, appContainer, id)
            }
            browserState.update {
                it.copy(
                    trackedUploadIds = emptySet(),
                    isUploadPopupHidden = false,
                    statusMessage = "已取消上傳",
                )
            }
        }
    }

    fun deleteTransfer(transferId: String) {
        val targetTask = uiState.value.transfers.firstOrNull { it.id == transferId }
        viewModelScope.launch {
            CloudServiceLocator.cancelTransfer(transferId)
            runCatching {
                androidx.work.WorkManager.getInstance(appContext).cancelUniqueWork("cloud_transfer_$transferId")
            }
            appContainer.repositories.cloudTransfers.deleteTransfer(transferId)
            if (targetTask != null && targetTask.localPath.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val local = File(targetTask.localPath)
                        val partFile = File(local.parentFile, "${local.name}.part")
                        if (partFile.exists()) partFile.delete()
                    }
                }
            }
        }
    }

    fun setViewMode(mode: ContentViewMode) {
        viewModelScope.launch {
            appContainer.repositories.settings.updateContentViewMode(mode)
        }
    }

    fun setCloudSort(field: CloudSortField, direction: SortDirection) {
        viewModelScope.launch {
            appContainer.repositories.settings.updateSettings {
                it.copy(cloudSortField = field, cloudSortDirection = direction)
            }
        }
    }

    fun resetCloudSort() {
        setCloudSort(CloudSortField.NAME, SortDirection.ASCENDING)
    }

    fun dismissStatusMessage() {
        browserState.update { it.copy(statusMessage = null) }
    }

    fun clearMountError() {
        browserState.update { it.copy(mountError = null) }
    }

    private fun resolveLocalDownloadDirectory(): File {
        val publicDownloads = runCatching {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        }.getOrNull()
        val publicCandidate = publicDownloads?.let { File(it, "FlowBox") }
        if (publicCandidate != null && (publicCandidate.exists() || publicCandidate.mkdirs()) && publicCandidate.canWrite()) {
            return publicCandidate
        }
        val appExternal = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        val fallback = File(appExternal ?: appContext.filesDir, "FlowBox")
        fallback.mkdirs()
        return fallback
    }

    private fun stageUriToTempFile(uri: Uri): String? = runCatching {
        val rawName = queryDisplayName(uri) ?: "upload_${System.currentTimeMillis()}"
        val safeName = CloudPathUtils.sanitizeLocalFileName(rawName, fallback = "upload_${System.currentTimeMillis()}")
        val stageDir = File(appContext.cacheDir, "cloud_upload_${UUID.randomUUID()}").apply { mkdirs() }
        val target = resolveContainedFile(stageDir, safeName)
        appContext.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(target).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        } ?: return null
        target.absolutePath
    }.getOrNull()

    private fun resolveContainedFile(baseDir: File, safeName: String): File {
        val canonicalBase = baseDir.canonicalFile
        val candidate = File(canonicalBase, safeName).canonicalFile
        val expectedPrefix = canonicalBase.path.let {
            if (it.endsWith(File.separator)) it else it + File.separator
        }
        require(candidate.path.startsWith(expectedPrefix)) { "Unsafe local destination path" }
        return candidate
    }

    private fun queryDisplayName(uri: Uri): String? {
        if (uri.scheme == "file") return uri.lastPathSegment
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    companion object {
        internal fun normalizeAccountRootPath(protocol: RemoteProtocol, rawRootPath: String): String =
            when (protocol) {
                RemoteProtocol.GOOGLE_DRIVE -> GoogleDriveProvider.normalizeDriveRootPath(rawRootPath)
                else -> CloudPathUtils.normalizeRemotePath(rawRootPath.ifBlank { "/" })
            }
    }

    class Factory(
        private val context: Context,
        private val appContainer: FlowBoxAppContainer,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CloudViewModel(context.applicationContext, appContainer) as T
        }
    }
}
