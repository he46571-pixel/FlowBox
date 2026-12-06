package com.flowbox.feature.cloud

import android.content.Context
import com.flowbox.core.data.CloudSyncBridge
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.core.model.RemoteFileItem
import com.flowbox.feature.cloud.provider.CloudPathUtils
import com.flowbox.feature.cloud.transfer.CloudTransferWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class FlowBoxCloudSyncBridge(
    private val context: Context,
    private val appContainer: FlowBoxAppContainer,
) : CloudSyncBridge {

    init {
        CloudServiceLocator.registerAppContainer(appContainer)
    }

    override suspend fun enqueueUpload(
        localPaths: List<String>,
        accountId: String,
        remoteFolder: String,
        deleteLocalAfterUpload: Boolean,
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val engine = CloudServiceLocator.getOrCreateTransferEngine(appContainer)
            val tasks = engine.createUploadTasks(
                localPaths = localPaths,
                accountId = accountId,
                remoteFolder = remoteFolder,
                deleteLocalAfterUpload = deleteLocalAfterUpload,
            ).getOrThrow()
            val wifiOnly = appContainer.repositories.settings.getSettings().wifiOnlyDownloads
            tasks.forEach { task ->
                CloudServiceLocator.startTransfer(
                    context = context.applicationContext,
                    container = appContainer,
                    task = task,
                    wifiOnly = wifiOnly,
                )
            }
            tasks.map { it.id }
        }
    }

    override suspend fun triggerAutoArchive(
        taskId: String,
        localPath: String,
        ruleId: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val rule = appContainer.repositories.autoArchive.getRuleById(ruleId)
                ?: throw IllegalArgumentException("AutoArchiveRule not found: $ruleId")
            if (!rule.enabled) {
                return@runCatching
            }
            val wifiOnly = appContainer.repositories.settings.getSettings().wifiOnlyDownloads
            CloudTransferWorker.enqueueAutoArchive(
                context = context.applicationContext,
                sourceTaskId = taskId,
                localPath = localPath,
                ruleId = ruleId,
                wifiOnly = wifiOnly,
            )
        }
    }

    override suspend fun listRemoteFolders(
        accountId: String,
        remotePath: String,
    ): Result<List<RemoteFileItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val account = appContainer.repositories.remoteAccounts.getAccountById(accountId)
                ?: throw IllegalArgumentException("找不到雲端帳號：$accountId")
            val credentials = appContainer.repositories.remoteAccounts.getCredentials(account.id)
            val provider = CloudServiceLocator.getOrCreateProviderRegistry(appContainer)
                .providerFor(account.protocol)
            val normalized = CloudPathUtils.normalizeRemotePath(remotePath)
            val entries = provider.listFiles(account, credentials, normalized).getOrThrow()
            entries
                .filter { it.isDirectory }
                .sortedBy { it.name.lowercase() }
        }
    }

    override suspend fun createRemoteFolder(
        accountId: String,
        parentPath: String,
        folderName: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = folderName.trim()
            require(trimmed.isNotEmpty()) { "資料夾名稱不可空白" }
            val account = appContainer.repositories.remoteAccounts.getAccountById(accountId)
                ?: throw IllegalArgumentException("找不到雲端帳號：$accountId")
            val credentials = appContainer.repositories.remoteAccounts.getCredentials(account.id)
            val provider = CloudServiceLocator.getOrCreateProviderRegistry(appContainer)
                .providerFor(account.protocol)
            val targetPath = CloudPathUtils.joinRemotePath(parentPath, trimmed)
            provider.createDirectory(account, credentials, targetPath).getOrThrow()
        }
    }

    override suspend fun cancelTransfer(transferId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            CloudServiceLocator.cancelTransferAndUpdateState(context, appContainer, transferId)
        }
    }
}
