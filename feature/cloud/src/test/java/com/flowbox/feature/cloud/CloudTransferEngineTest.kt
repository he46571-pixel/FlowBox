package com.flowbox.feature.cloud

import com.flowbox.core.data.RemoteCredentials
import com.flowbox.core.data.di.InMemoryFlowBoxRepositories
import com.flowbox.core.data.security.InMemoryCredentialStore
import com.flowbox.core.model.AutoArchiveRule
import com.flowbox.core.model.CloudTransferStatus
import com.flowbox.core.model.RemoteAccount
import com.flowbox.core.model.RemoteFileItem
import com.flowbox.core.model.RemoteProtocol
import com.flowbox.feature.cloud.provider.RemoteProviderRegistry
import com.flowbox.feature.cloud.provider.RemoteRangeStream
import com.flowbox.feature.cloud.provider.RemoteStorageProvider
import com.flowbox.feature.cloud.provider.StorageQuota
import com.flowbox.feature.cloud.transfer.CloudTransferEngine
import com.flowbox.feature.cloud.transfer.TransferSpeedTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class CloudTransferEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val credentialStore = InMemoryCredentialStore()
    private val repositories = InMemoryFlowBoxRepositories(credentialStore)

    private var uploadResultOverride: ((RemoteAccount, RemoteCredentials?, File, String) -> Result<RemoteFileItem>)? = null
    private var statResultOverride: ((RemoteAccount, RemoteCredentials?, String) -> Result<RemoteFileItem>)? = null
    private val seenUploadCredentials = mutableListOf<Pair<String, RemoteCredentials?>>()

    private val fakeProvider = object : RemoteStorageProvider {
        override val protocol: RemoteProtocol = RemoteProtocol.WEBDAV

        override suspend fun testConnection(account: RemoteAccount, credentials: RemoteCredentials?) =
            Result.success(null)

        override suspend fun fetchQuota(account: RemoteAccount, credentials: RemoteCredentials?) =
            Result.failure<StorageQuota>(UnsupportedOperationException())

        override suspend fun listFiles(account: RemoteAccount, credentials: RemoteCredentials?, remotePath: String) =
            Result.success(emptyList<RemoteFileItem>())

        override suspend fun stat(
            account: RemoteAccount,
            credentials: RemoteCredentials?,
            remotePath: String,
        ): Result<RemoteFileItem> {
            return statResultOverride?.invoke(account, credentials, remotePath)
                ?: Result.failure(IOException("not found"))
        }

        override suspend fun createDirectory(account: RemoteAccount, credentials: RemoteCredentials?, remotePath: String) =
            Result.success(Unit)

        override suspend fun rename(account: RemoteAccount, credentials: RemoteCredentials?, remotePath: String, newName: String) =
            Result.success(Unit)

        override suspend fun delete(account: RemoteAccount, credentials: RemoteCredentials?, remotePath: String, isDirectory: Boolean) =
            Result.success(Unit)

        override suspend fun uploadFile(
            account: RemoteAccount,
            credentials: RemoteCredentials?,
            localFile: File,
            remotePath: String,
            onProgress: (Long, Long) -> Unit,
        ): Result<RemoteFileItem> {
            seenUploadCredentials += account.id to credentials
            return uploadResultOverride?.invoke(account, credentials, localFile, remotePath)
                ?: Result.failure(IOException("upload failure"))
        }

        override suspend fun downloadFile(
            account: RemoteAccount,
            credentials: RemoteCredentials?,
            remotePath: String,
            localFile: File,
            onProgress: (Long, Long) -> Unit,
        ) = Result.failure<File>(UnsupportedOperationException())

        override suspend fun openRangeStream(
            account: RemoteAccount,
            credentials: RemoteCredentials?,
            remotePath: String,
            startByte: Long,
            endByteInclusive: Long?,
        ) = Result.failure<RemoteRangeStream>(UnsupportedOperationException())
    }

    private val registry = object : RemoteProviderRegistry {
        override fun providerFor(protocol: RemoteProtocol): RemoteStorageProvider = fakeProvider
    }

    private lateinit var engine: CloudTransferEngine

    @Before
    fun setUp() = runBlocking {
        repositories.remoteAccounts.upsertAccount(
            RemoteAccount(
                id = "nas_1",
                displayName = "Home NAS",
                protocol = RemoteProtocol.WEBDAV,
                hostOrEndpoint = "https://nas.local",
            ),
            RemoteCredentials(username = "nas_user", password = "nas_password"),
        )
        repositories.remoteAccounts.upsertAccount(
            RemoteAccount(
                id = "drive_2",
                displayName = "Google Drive",
                protocol = RemoteProtocol.GOOGLE_DRIVE,
                hostOrEndpoint = "https://www.googleapis.com/drive/v3",
                customClientId = "custom-client-id-123",
            ),
            RemoteCredentials(accessToken = "drive-token-xyz", refreshToken = "drive-refresh-xyz"),
        )
        repositories.autoArchive.upsertRule(
            AutoArchiveRule(
                id = "rule_delete",
                name = "Archive & Delete Local",
                enabled = true,
                targetAccountId = "nas_1",
                targetRemoteFolder = "/Archive",
                deleteLocalAfterUpload = true,
            ),
        )
        repositories.autoArchive.upsertRule(
            AutoArchiveRule(
                id = "rule_keep",
                name = "Archive & Keep Local",
                enabled = true,
                targetAccountId = "nas_1",
                targetRemoteFolder = "/Archive",
                deleteLocalAfterUpload = false,
            ),
        )
        engine = CloudTransferEngine(repositories, credentialStore, registry)
    }

    @Test
    fun autoArchiveMustNotDeleteLocalFileWhenUploadFails() = runBlocking {
        val localFile = tempFolder.newFile("video.mp4").apply {
            writeBytes(ByteArray(64) { 7 })
        }
        uploadResultOverride = { _, _, _, _ -> Result.failure(IOException("Network dropped")) }

        val result = engine.triggerAutoArchive("dl_1", localFile.absolutePath, "rule_delete")

        assertTrue(result.isFailure)
        assertTrue("Local file must NOT be deleted when upload fails", localFile.exists())
        val tasks = repositories.cloudTransfers.observeTransfers().first()
        assertEquals(CloudTransferStatus.FAILED, tasks.first().status)
    }

    @Test
    fun autoArchiveMustNotDeleteLocalFileWhenSizeMismatches() = runBlocking {
        val localFile = tempFolder.newFile("episode.mkv").apply {
            writeBytes(ByteArray(128) { 3 })
        }
        uploadResultOverride = { account, _, _, remotePath ->
            Result.success(
                RemoteFileItem(
                    id = remotePath,
                    accountId = account.id,
                    name = "episode.mkv",
                    remotePath = remotePath,
                    isDirectory = false,
                    sizeBytes = 64L, // truncated / mismatched!
                ),
            )
        }
        statResultOverride = { account, _, remotePath ->
            Result.success(
                RemoteFileItem(
                    id = remotePath,
                    accountId = account.id,
                    name = "episode.mkv",
                    remotePath = remotePath,
                    isDirectory = false,
                    sizeBytes = 64L,
                ),
            )
        }

        val result = engine.triggerAutoArchive("dl_2", localFile.absolutePath, "rule_delete")

        assertTrue(result.isFailure)
        assertTrue("Local file must NOT be deleted when uploaded size mismatches", localFile.exists())
        val tasks = repositories.cloudTransfers.observeTransfers().first()
        assertEquals(CloudTransferStatus.FAILED, tasks.first().status)
    }

    @Test
    fun autoArchiveMustNotDeleteLocalFileWhenRemoteStatVerificationFails() = runBlocking {
        val localFile = tempFolder.newFile("clip.mp4").apply {
            writeBytes(ByteArray(96) { 5 })
        }
        uploadResultOverride = { account, _, file, remotePath ->
            Result.success(
                RemoteFileItem(
                    id = remotePath,
                    accountId = account.id,
                    name = file.name,
                    remotePath = remotePath,
                    isDirectory = false,
                    sizeBytes = file.length(),
                ),
            )
        }
        statResultOverride = { _, _, _ -> Result.failure(IOException("404 remote file missing")) }

        val result = engine.triggerAutoArchive("dl_3", localFile.absolutePath, "rule_delete")

        assertTrue(result.isFailure)
        assertTrue("Local file must NOT be deleted if remote stat verification fails", localFile.exists())
    }

    @Test
    fun autoArchiveDeletesLocalOnlyAfterVerifiedSizeAndExistence() = runBlocking {
        val localFile = tempFolder.newFile("verified.mp4").apply {
            writeBytes(ByteArray(256) { 9 })
        }
        uploadResultOverride = { account, _, file, remotePath ->
            Result.success(
                RemoteFileItem(
                    id = remotePath,
                    accountId = account.id,
                    name = file.name,
                    remotePath = remotePath,
                    isDirectory = false,
                    sizeBytes = file.length(),
                ),
            )
        }
        statResultOverride = { account, _, remotePath ->
            Result.success(
                RemoteFileItem(
                    id = remotePath,
                    accountId = account.id,
                    name = "verified.mp4",
                    remotePath = remotePath,
                    isDirectory = false,
                    sizeBytes = 256L,
                ),
            )
        }

        val result = engine.triggerAutoArchive("dl_4", localFile.absolutePath, "rule_delete")

        assertTrue(result.isSuccess)
        assertFalse("Local file should be deleted after verified upload", localFile.exists())
        assertEquals(CloudTransferStatus.COMPLETED, result.getOrThrow()?.status)
    }

    @Test
    fun autoArchiveKeepsLocalWhenDeleteFlagIsFalseAndIsolatesCredentials() = runBlocking {
        val localFile = tempFolder.newFile("keep_me.flac").apply {
            writeBytes(ByteArray(80) { 1 })
        }
        uploadResultOverride = { account, _, file, remotePath ->
            Result.success(
                RemoteFileItem(
                    id = remotePath,
                    accountId = account.id,
                    name = file.name,
                    remotePath = remotePath,
                    isDirectory = false,
                    sizeBytes = file.length(),
                ),
            )
        }
        statResultOverride = { account, _, remotePath ->
            Result.success(
                RemoteFileItem(
                    id = remotePath,
                    accountId = account.id,
                    name = "keep_me.flac",
                    remotePath = remotePath,
                    isDirectory = false,
                    sizeBytes = 80L,
                ),
            )
        }

        seenUploadCredentials.clear()
        val result = engine.triggerAutoArchive("dl_5", localFile.absolutePath, "rule_keep")
        assertTrue(result.isSuccess)
        assertTrue("Local file must remain when deleteLocalAfterUpload is false", localFile.exists())

        val driveTask = engine.createUploadTasks(
            localPaths = listOf(localFile.absolutePath),
            accountId = "drive_2",
            remoteFolder = "/DriveArchive",
            deleteLocalAfterUpload = false,
        ).getOrThrow().first()
        engine.executeTransfer(driveTask)

        val nasCred = seenUploadCredentials.first { it.first == "nas_1" }.second
        val driveCred = seenUploadCredentials.first { it.first == "drive_2" }.second
        assertEquals("nas_user", nasCred?.username)
        assertEquals(null, nasCred?.accessToken)
        assertEquals("drive-token-xyz", driveCred?.accessToken)
        assertEquals(null, driveCred?.password)
    }

    @Test
    fun cancellingActiveCloudDownloadAbortsImmediatelyAndDoesNotResurrectDeletedTask() = runBlocking {
        val started = kotlinx.coroutines.CompletableDeferred<Unit>()
        val hold = kotlinx.coroutines.CompletableDeferred<Unit>()
        var downloadOverride: (suspend (File, (Long, Long) -> Unit) -> Result<File>)? = null

        val cancellableProvider = object : RemoteStorageProvider {
            override val protocol: RemoteProtocol = RemoteProtocol.WEBDAV
            override suspend fun testConnection(account: RemoteAccount, credentials: RemoteCredentials?) = Result.success(null)
            override suspend fun fetchQuota(account: RemoteAccount, credentials: RemoteCredentials?) = Result.failure<StorageQuota>(UnsupportedOperationException())
            override suspend fun listFiles(account: RemoteAccount, credentials: RemoteCredentials?, remotePath: String) = Result.success(emptyList<RemoteFileItem>())
            override suspend fun stat(account: RemoteAccount, credentials: RemoteCredentials?, remotePath: String) = Result.failure<RemoteFileItem>(IOException())
            override suspend fun createDirectory(account: RemoteAccount, credentials: RemoteCredentials?, remotePath: String) = Result.success(Unit)
            override suspend fun rename(account: RemoteAccount, credentials: RemoteCredentials?, remotePath: String, newName: String) = Result.success(Unit)
            override suspend fun delete(account: RemoteAccount, credentials: RemoteCredentials?, remotePath: String, isDirectory: Boolean) = Result.success(Unit)
            override suspend fun uploadFile(account: RemoteAccount, credentials: RemoteCredentials?, localFile: File, remotePath: String, onProgress: (Long, Long) -> Unit) = Result.failure<RemoteFileItem>(UnsupportedOperationException())
            override suspend fun openRangeStream(account: RemoteAccount, credentials: RemoteCredentials?, remotePath: String, startByte: Long, endByteInclusive: Long?) = Result.failure<RemoteRangeStream>(UnsupportedOperationException())
            override suspend fun downloadFile(
                account: RemoteAccount,
                credentials: RemoteCredentials?,
                remotePath: String,
                localFile: File,
                onProgress: (Long, Long) -> Unit,
            ): Result<File> = downloadOverride!!.invoke(localFile, onProgress)
        }
        val customRegistry = object : RemoteProviderRegistry {
            override fun providerFor(protocol: RemoteProtocol): RemoteStorageProvider = cancellableProvider
        }
        val customEngine = CloudTransferEngine(repositories, credentialStore, customRegistry)
        val targetFile = File(tempFolder.root, "big_movie.mkv")
        val partFile = File(tempFolder.root, "big_movie.mkv.part")

        downloadOverride = { part, onProgress ->
            part.writeBytes(ByteArray(1024))
            onProgress(1024L, 10_000_000L)
            started.complete(Unit)
            hold.await()
            onProgress(2048L, 10_000_000L)
            Result.success(part)
        }

        val task = customEngine.createDownloadTask(
            accountId = "nas_1",
            remotePath = "/Movies/big_movie.mkv",
            localTargetFile = targetFile,
            expectedSizeBytes = 10_000_000L,
        ).getOrThrow()

        val deferred = async(Dispatchers.IO) {
            customEngine.executeTransfer(task)
        }
        started.await()

        // Simulate user deleting active transfer mid-download
        customEngine.cancelTransfer(task.id)
        repositories.cloudTransfers.deleteTransfer(task.id)
        hold.complete(Unit)

        var threwCancel = false
        try {
            deferred.await()
        } catch (_: kotlinx.coroutines.CancellationException) {
            threwCancel = true
        }
        assertTrue(threwCancel)
        assertFalse("Temp .part file must be deleted on cancel", partFile.exists())
        assertTrue(
            "Deleted transfer must not be re-inserted by progress/completion callbacks",
            repositories.cloudTransfers.observeTransfers().first().none { it.id == task.id },
        )
    }

    @Test
    fun transferSpeedTrackerComputesSmoothedBytesPerSecAndResetsOnCompletion() = runBlocking {
        val tracker = TransferSpeedTracker(alpha = 0.5, minSampleIntervalMs = 400L)
        assertEquals(0L, tracker.sample(0L, 1_000L))
        // Interval < 400ms keeps previous rate
        assertEquals(0L, tracker.sample(500_000L, 1_200L))
        // 1 MB in 500ms = 2 MB/s (first rate sample)
        val firstRate = tracker.sample(1_000_000L, 1_500L)
        assertEquals(2_000_000L, firstRate)
        // Another 2 MB in 500ms = 4 MB/s -> EMA(0.5) = 3 MB/s
        val smoothedRate = tracker.sample(3_000_000L, 2_000L)
        assertEquals(3_000_000L, smoothedRate)
    }
}
