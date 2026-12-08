package com.flowbox.feature.cloud.transfer

import com.flowbox.core.data.di.FlowBoxRepositories
import com.flowbox.core.data.security.SecureCredentialStore
import com.flowbox.core.model.CloudTransferDirection
import com.flowbox.core.model.CloudTransferStatus
import com.flowbox.core.model.CloudTransferTask
import com.flowbox.feature.cloud.provider.CloudPathUtils
import com.flowbox.feature.cloud.provider.RemoteProviderRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal class TransferSpeedTracker(
    private val alpha: Double = 0.4,
    private val minSampleIntervalMs: Long = 400L,
) {
    private var lastSampleMs: Long = -1L
    private var lastSampleBytes: Long = 0L
    private var smoothedBytesPerSec: Double = -1.0

    fun sample(totalTransferred: Long, nowMs: Long): Long {
        val safeTransferred = totalTransferred.coerceAtLeast(0L)
        if (lastSampleMs < 0L) {
            lastSampleMs = nowMs
            lastSampleBytes = safeTransferred
            return 0L
        }
        val elapsedMs = nowMs - lastSampleMs
        if (elapsedMs >= minSampleIntervalMs) {
            val deltaBytes = (safeTransferred - lastSampleBytes).coerceAtLeast(0L)
            val instantRate = (deltaBytes * 1000.0) / elapsedMs.toDouble()
            smoothedBytesPerSec = if (smoothedBytesPerSec < 0.0) {
                instantRate
            } else {
                alpha * instantRate + (1.0 - alpha) * smoothedBytesPerSec
            }
            if (smoothedBytesPerSec < 512.0 && instantRate <= 0.0) {
                smoothedBytesPerSec = 0.0
            }
            lastSampleMs = nowMs
            lastSampleBytes = safeTransferred
        }
        return smoothedBytesPerSec.takeIf { it >= 0.0 }?.toLong() ?: 0L
    }
}

class CloudTransferEngine(
    private val repositories: FlowBoxRepositories,
    private val credentialStore: SecureCredentialStore,
    private val providerRegistry: RemoteProviderRegistry,
) {
    private val cancelledTransferIds = ConcurrentHashMap.newKeySet<String>()
    private val activeTransferJobs = ConcurrentHashMap<String, Job>()

    fun cancelTransfer(transferId: String) {
        cancelledTransferIds.add(transferId)
        activeTransferJobs.remove(transferId)?.cancel()
    }

    fun clearCancelledFlag(transferId: String) {
        cancelledTransferIds.remove(transferId)
    }

    fun isTransferCancelled(transferId: String): Boolean = transferId in cancelledTransferIds

    suspend fun createUploadTasks(
        localPaths: List<String>,
        accountId: String,
        remoteFolder: String,
        deleteLocalAfterUpload: Boolean,
    ): Result<List<CloudTransferTask>> = runCatching {
        val account = repositories.remoteAccounts.getAccountById(accountId)
            ?: throw IllegalArgumentException("Remote account not found: $accountId")
        val normalizedFolder = CloudPathUtils.normalizeRemotePath(remoteFolder)
        val created = mutableListOf<CloudTransferTask>()
        val now = System.currentTimeMillis()
        for (path in localPaths) {
            val file = File(path)
            val task = CloudTransferTask(
                id = "xfer_${UUID.randomUUID()}",
                accountId = account.id,
                direction = CloudTransferDirection.UPLOAD,
                localPath = file.absolutePath,
                remotePath = CloudPathUtils.joinRemotePath(normalizedFolder, file.name),
                fileName = file.name,
                totalBytes = if (file.exists()) file.length() else 0L,
                transferredBytes = 0L,
                status = CloudTransferStatus.QUEUED,
                deleteLocalAfterUpload = deleteLocalAfterUpload,
                createdAtMillis = now,
            )
            repositories.cloudTransfers.upsertTransfer(task)
            created += task
        }
        created
    }

    suspend fun createDownloadTask(
        accountId: String,
        remotePath: String,
        localTargetFile: File,
        expectedSizeBytes: Long = 0L,
    ): Result<CloudTransferTask> = runCatching {
        repositories.remoteAccounts.getAccountById(accountId)
            ?: throw IllegalArgumentException("Remote account not found: $accountId")
        val normalizedPath = CloudPathUtils.normalizeRemotePath(remotePath)
        val task = CloudTransferTask(
            id = "xfer_${UUID.randomUUID()}",
            accountId = accountId,
            direction = CloudTransferDirection.DOWNLOAD,
            localPath = localTargetFile.absolutePath,
            remotePath = normalizedPath,
            fileName = CloudPathUtils.fileNameFromPath(normalizedPath),
            totalBytes = expectedSizeBytes.coerceAtLeast(0L),
            transferredBytes = 0L,
            status = CloudTransferStatus.QUEUED,
            deleteLocalAfterUpload = false,
            createdAtMillis = System.currentTimeMillis(),
        )
        repositories.cloudTransfers.upsertTransfer(task)
        task
    }

    suspend fun executeTransfer(task: CloudTransferTask): Result<CloudTransferTask> = withContext(Dispatchers.IO) {
        if (task.id in cancelledTransferIds) {
            throw CancellationException("Transfer cancelled: ${task.id}")
        }
        val transferJob = currentCoroutineContext()[Job]
        if (transferJob != null) {
            activeTransferJobs[task.id] = transferJob
        }
        try {
            val account = repositories.remoteAccounts.getAccountById(task.accountId)
            if (account == null) {
                val failed = task.copy(
                    status = CloudTransferStatus.FAILED,
                    errorMessage = "Remote account not found: ${task.accountId}",
                )
                repositories.cloudTransfers.upsertTransfer(failed)
                return@withContext Result.failure(IllegalStateException(failed.errorMessage))
            }

            val credentials = credentialStore.get(account.id)
            val provider = providerRegistry.providerFor(account.protocol)

            if (task.id in cancelledTransferIds) {
                throw CancellationException("Transfer cancelled: ${task.id}")
            }
            val running = task.copy(status = CloudTransferStatus.RUNNING, speedBytesPerSec = 0L, errorMessage = null)
            repositories.cloudTransfers.upsertTransfer(running)

            return@withContext when (task.direction) {
                CloudTransferDirection.UPLOAD -> executeUpload(running, account, credentials, provider, transferJob)
                CloudTransferDirection.DOWNLOAD -> executeDownload(running, account, credentials, provider, transferJob)
            }
        } finally {
            if (transferJob != null) {
                activeTransferJobs.remove(task.id, transferJob)
            } else {
                activeTransferJobs.remove(task.id)
            }
        }
    }

    private suspend fun executeUpload(
        task: CloudTransferTask,
        account: com.flowbox.core.model.RemoteAccount,
        credentials: com.flowbox.core.data.RemoteCredentials?,
        provider: com.flowbox.feature.cloud.provider.RemoteStorageProvider,
        transferJob: Job?,
    ): Result<CloudTransferTask> {
        val localFile = File(task.localPath)
        if (!localFile.exists() || !localFile.isFile) {
            val failed = task.copy(
                status = CloudTransferStatus.FAILED,
                errorMessage = "Local file does not exist: ${task.localPath}",
            )
            if (task.id !in cancelledTransferIds) {
                repositories.cloudTransfers.upsertTransfer(failed)
            }
            return Result.failure(IOException(failed.errorMessage))
        }

        val expectedSize = localFile.length()
        var currentTask = task.copy(totalBytes = expectedSize)
        if (task.id in cancelledTransferIds || transferJob?.isActive == false) {
            throw CancellationException("Upload cancelled: ${task.id}")
        }
        repositories.cloudTransfers.upsertTransfer(currentTask)

        var lastPersistedMs = 0L
        val speedTracker = TransferSpeedTracker()
        val uploadResult = provider.uploadFile(
            account = account,
            credentials = credentials,
            localFile = localFile,
            remotePath = task.remotePath,
        ) { uploaded, total ->
            if (task.id in cancelledTransferIds || transferJob?.isActive == false) {
                throw CancellationException("Upload cancelled: ${task.id}")
            }
            val nowMs = System.currentTimeMillis()
            val effectiveTotal = if (total > 0L) total else expectedSize
            val speed = speedTracker.sample(uploaded, nowMs)
            if ((effectiveTotal > 0L && uploaded >= effectiveTotal) || nowMs - lastPersistedMs >= 500L) {
                lastPersistedMs = nowMs
                currentTask = currentTask.copy(
                    transferredBytes = uploaded,
                    totalBytes = effectiveTotal,
                    speedBytesPerSec = speed,
                )
                kotlinx.coroutines.runBlocking {
                    if (task.id !in cancelledTransferIds && transferJob?.isActive != false) {
                        repositories.cloudTransfers.upsertTransfer(currentTask)
                    }
                }
            }
        }

        if (task.id in cancelledTransferIds || transferJob?.isActive == false) {
            throw CancellationException("Upload cancelled: ${task.id}")
        }

        if (uploadResult.isFailure) {
            val err = uploadResult.exceptionOrNull()
            if (err is CancellationException) throw err
            val failed = currentTask.copy(
                status = CloudTransferStatus.FAILED,
                speedBytesPerSec = 0L,
                errorMessage = err?.message ?: "Upload failed",
            )
            repositories.cloudTransfers.upsertTransfer(failed)
            return Result.failure(err ?: IOException(failed.errorMessage))
        }

        val uploadedItem = uploadResult.getOrThrow()
        if (uploadedItem.sizeBytes != expectedSize) {
            val failed = currentTask.copy(
                status = CloudTransferStatus.FAILED,
                errorMessage = "Upload size verification failed: expected $expectedSize bytes, uploaded ${uploadedItem.sizeBytes} bytes",
            )
            repositories.cloudTransfers.upsertTransfer(failed)
            return Result.failure(IOException(failed.errorMessage))
        }

        val statResult = provider.stat(account, credentials, task.remotePath)
        if (statResult.isFailure) {
            val err = statResult.exceptionOrNull()
            val failed = currentTask.copy(
                status = CloudTransferStatus.FAILED,
                errorMessage = "Remote verification stat failed: ${err?.message ?: "not found"}",
            )
            repositories.cloudTransfers.upsertTransfer(failed)
            return Result.failure(err ?: IOException(failed.errorMessage))
        }

        val verifiedItem = statResult.getOrThrow()
        if (verifiedItem.sizeBytes != expectedSize) {
            val failed = currentTask.copy(
                status = CloudTransferStatus.FAILED,
                errorMessage = "Remote file size mismatch: expected $expectedSize bytes, remote has ${verifiedItem.sizeBytes} bytes",
            )
            repositories.cloudTransfers.upsertTransfer(failed)
            return Result.failure(IOException(failed.errorMessage))
        }

        // Only delete the local file after verified upload + remote existence/size check
        if (task.deleteLocalAfterUpload) {
            val deleted = localFile.delete()
            if (!deleted && localFile.exists()) {
                val completedWithWarning = currentTask.copy(
                    transferredBytes = expectedSize,
                    totalBytes = expectedSize,
                    speedBytesPerSec = 0L,
                    status = CloudTransferStatus.COMPLETED,
                    errorMessage = "Uploaded and verified, but failed deleting local file",
                )
                if (task.id !in cancelledTransferIds) {
                    repositories.cloudTransfers.upsertTransfer(completedWithWarning)
                }
                return Result.success(completedWithWarning)
            }
        }

        val completed = currentTask.copy(
            transferredBytes = expectedSize,
            totalBytes = expectedSize,
            speedBytesPerSec = 0L,
            status = CloudTransferStatus.COMPLETED,
            errorMessage = null,
        )
        if (task.id !in cancelledTransferIds) {
            repositories.cloudTransfers.upsertTransfer(completed)
        }
        return Result.success(completed)
    }

    private suspend fun executeDownload(
        task: CloudTransferTask,
        account: com.flowbox.core.model.RemoteAccount,
        credentials: com.flowbox.core.data.RemoteCredentials?,
        provider: com.flowbox.feature.cloud.provider.RemoteStorageProvider,
        transferJob: Job?,
    ): Result<CloudTransferTask> {
        val targetFile = File(task.localPath)
        targetFile.parentFile?.mkdirs()
        val partFile = File(targetFile.parentFile, "${targetFile.name}.part")
        var currentTask = task
        var lastPersistedMs = 0L
        val speedTracker = TransferSpeedTracker()
        val downloadResult = try {
            provider.downloadFile(
                account = account,
                credentials = credentials,
                remotePath = task.remotePath,
                localFile = partFile,
            ) { downloaded, total ->
                if (task.id in cancelledTransferIds || transferJob?.isActive == false) {
                    throw CancellationException("Download cancelled: ${task.id}")
                }
                val nowMs = System.currentTimeMillis()
                val effectiveTotal = if (total > 0L) total else currentTask.totalBytes
                val speed = speedTracker.sample(downloaded, nowMs)
                if ((effectiveTotal > 0L && downloaded >= effectiveTotal) || nowMs - lastPersistedMs >= 500L) {
                    lastPersistedMs = nowMs
                    currentTask = currentTask.copy(
                        transferredBytes = downloaded,
                        totalBytes = effectiveTotal,
                        speedBytesPerSec = speed,
                    )
                    kotlinx.coroutines.runBlocking {
                        if (task.id !in cancelledTransferIds && transferJob?.isActive != false) {
                            repositories.cloudTransfers.upsertTransfer(currentTask)
                        }
                    }
                }
            }
        } catch (ce: CancellationException) {
            partFile.delete()
            throw ce
        }

        if (task.id in cancelledTransferIds || transferJob?.isActive == false) {
            partFile.delete()
            throw CancellationException("Download cancelled: ${task.id}")
        }

        if (downloadResult.isFailure) {
            val err = downloadResult.exceptionOrNull()
            if (err is CancellationException) {
                partFile.delete()
                throw err
            }
            partFile.delete()
            val failed = currentTask.copy(
                status = CloudTransferStatus.FAILED,
                speedBytesPerSec = 0L,
                errorMessage = err?.message ?: "Download failed",
            )
            repositories.cloudTransfers.upsertTransfer(failed)
            return Result.failure(err ?: IOException(failed.errorMessage))
        }

        val finalSize = partFile.length()
        if (targetFile.exists()) targetFile.delete()
        val renamed = partFile.renameTo(targetFile)
        if (!renamed) {
            partFile.copyTo(targetFile, overwrite = true)
            partFile.delete()
        }

        val completed = currentTask.copy(
            transferredBytes = finalSize,
            totalBytes = if (currentTask.totalBytes > 0L) currentTask.totalBytes else finalSize,
            speedBytesPerSec = 0L,
            status = CloudTransferStatus.COMPLETED,
            errorMessage = null,
        )
        repositories.cloudTransfers.upsertTransfer(completed)
        return Result.success(completed)
    }

    suspend fun triggerAutoArchive(
        sourceTaskId: String,
        localPath: String,
        ruleId: String,
    ): Result<CloudTransferTask?> = runCatching {
        val rule = repositories.autoArchive.getRuleById(ruleId)
            ?: throw IllegalArgumentException("AutoArchiveRule not found: $ruleId")
        if (!rule.enabled) {
            return@runCatching null
        }
        val tasks = createUploadTasks(
            localPaths = listOf(localPath),
            accountId = rule.targetAccountId,
            remoteFolder = rule.targetRemoteFolder,
            deleteLocalAfterUpload = rule.deleteLocalAfterUpload,
        ).getOrThrow()
        val task = tasks.first()
        executeTransfer(task).getOrThrow()
    }
}
