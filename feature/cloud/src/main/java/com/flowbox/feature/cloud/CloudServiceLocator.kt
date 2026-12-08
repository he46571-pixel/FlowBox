package com.flowbox.feature.cloud

import android.content.Context
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.core.model.CloudTransferDirection
import com.flowbox.core.model.CloudTransferStatus
import com.flowbox.core.model.CloudTransferTask
import kotlinx.coroutines.flow.first
import androidx.work.WorkManager
import com.flowbox.feature.cloud.provider.DefaultRemoteProviderRegistry
import com.flowbox.feature.cloud.provider.GoogleDriveProvider
import com.flowbox.feature.cloud.provider.RemoteProviderRegistry
import com.flowbox.feature.cloud.provider.SmbProvider
import com.flowbox.feature.cloud.provider.WebDavProvider
import com.flowbox.feature.cloud.proxy.LocalRemoteStreamProxy
import com.flowbox.feature.cloud.transfer.CloudTransferEngine
import com.flowbox.feature.cloud.transfer.CloudTransferWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.ConcurrentHashMap

internal object CloudServiceLocator {

    @Volatile
    private var appContainerRef: FlowBoxAppContainer? = null

    @Volatile
    private var providerRegistryRef: RemoteProviderRegistry? = null

    @Volatile
    private var transferEngineRef: CloudTransferEngine? = null

    @Volatile
    private var streamProxyRef: LocalRemoteStreamProxy? = null

    private val transferScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeTransferJobs = ConcurrentHashMap<String, Job>()
    private val transferConcurrency = Semaphore(3)

    fun registerAppContainer(container: FlowBoxAppContainer) {
        if (appContainerRef !== container) {
            synchronized(this) {
                if (appContainerRef !== container) {
                    appContainerRef = container
                    providerRegistryRef = createProviderRegistry(container)
                    transferEngineRef = CloudTransferEngine(
                        repositories = container.repositories,
                        credentialStore = container.credentialStore,
                        providerRegistry = providerRegistryRef!!,
                    )
                    runCatching { streamProxyRef?.stop() }
                    streamProxyRef = null
                }
            }
        }
    }

    fun appContainerOrNull(): FlowBoxAppContainer? = appContainerRef

    fun getOrCreateProviderRegistry(container: FlowBoxAppContainer): RemoteProviderRegistry {
        registerAppContainer(container)
        return providerRegistryRef ?: synchronized(this) {
            providerRegistryRef ?: createProviderRegistry(container).also { providerRegistryRef = it }
        }
    }

    fun getOrCreateTransferEngine(container: FlowBoxAppContainer): CloudTransferEngine {
        registerAppContainer(container)
        return transferEngineRef ?: synchronized(this) {
            transferEngineRef ?: CloudTransferEngine(
                repositories = container.repositories,
                credentialStore = container.credentialStore,
                providerRegistry = getOrCreateProviderRegistry(container),
            ).also { transferEngineRef = it }
        }
    }

    fun getOrStartStreamProxy(container: FlowBoxAppContainer): LocalRemoteStreamProxy {
        registerAppContainer(container)
        val existing = streamProxyRef
        if (existing != null && existing.isAlive) {
            return existing
        }
        return synchronized(this) {
            val current = streamProxyRef
            if (current != null && current.isAlive) {
                current
            } else {
                LocalRemoteStreamProxy(
                    accountRepository = container.repositories.remoteAccounts,
                    credentialStore = container.credentialStore,
                    providerRegistry = getOrCreateProviderRegistry(container),
                ).apply {
                    start(5_000, false)
                    streamProxyRef = this
                }
            }
        }
    }

    private fun createProviderRegistry(container: FlowBoxAppContainer): RemoteProviderRegistry =
        DefaultRemoteProviderRegistry(
            googleDriveProvider = GoogleDriveProvider(credentialStore = container.credentialStore),
            webDavProvider = WebDavProvider(credentialStore = container.credentialStore),
            smbProvider = SmbProvider(credentialStore = container.credentialStore),
        )

    fun startTransfer(
        context: Context,
        container: FlowBoxAppContainer,
        task: CloudTransferTask,
        wifiOnly: Boolean,
    ) {
        val appContext = context.applicationContext
        if (wifiOnly && isMeteredConnection(appContext)) {
            transferScope.launch {
                container.repositories.cloudTransfers.upsertTransfer(
                    task.copy(
                        status = CloudTransferStatus.QUEUED,
                        speedBytesPerSec = 0L,
                        errorMessage = "等待 Wi-Fi 連線後自動執行",
                    ),
                )
            }
            CloudTransferWorker.enqueueTransfer(appContext, task.id, wifiOnly = true)
            return
        }

        if (activeTransferJobs[task.id]?.isActive == true) return
        val engine = getOrCreateTransferEngine(container)
        engine.clearCancelledFlag(task.id)
        val job = transferScope.launch {
            transferConcurrency.withPermit {
                try {
                    val result = engine.executeTransfer(task)
                    val completedTask = result.getOrNull()
                    if (completedTask?.status == CloudTransferStatus.COMPLETED &&
                        completedTask.direction == CloudTransferDirection.DOWNLOAD
                    ) {
                        val file = File(completedTask.localPath)
                        if (file.exists()) {
                            runCatching {
                                MediaScannerConnection.scanFile(
                                    appContext,
                                    arrayOf(file.absolutePath),
                                    null,
                                    null,
                                )
                            }
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                }
            }
        }
        activeTransferJobs[task.id] = job
        job.invokeOnCompletion { activeTransferJobs.remove(task.id, job) }
    }

    fun cancelTransfer(transferId: String) {
        transferEngineRef?.cancelTransfer(transferId)
        activeTransferJobs.remove(transferId)?.cancel()
    }

    suspend fun cancelTransferAndUpdateState(
        context: Context,
        container: FlowBoxAppContainer,
        transferId: String,
    ) {
        cancelTransfer(transferId)
        runCatching {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork("cloud_transfer_$transferId")
        }
        val existing = runCatching {
            container.repositories.cloudTransfers.observeTransfers().first().firstOrNull { it.id == transferId }
        }.getOrNull()
        if (existing != null &&
            (existing.status == CloudTransferStatus.QUEUED || existing.status == CloudTransferStatus.RUNNING)
        ) {
            container.repositories.cloudTransfers.upsertTransfer(
                existing.copy(
                    status = CloudTransferStatus.CANCELLED,
                    speedBytesPerSec = 0L,
                    errorMessage = "使用者已取消",
                ),
            )
        }
    }

    private fun isMeteredConnection(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return true
        val caps = cm.getNetworkCapabilities(network) ?: return true
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return true
        return cm.isActiveNetworkMetered
    }
}
