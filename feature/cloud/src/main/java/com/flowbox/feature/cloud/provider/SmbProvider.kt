package com.flowbox.feature.cloud.provider

import com.flowbox.core.data.RemoteCredentials
import com.flowbox.core.data.security.SecureCredentialStore
import com.flowbox.core.model.RemoteAccount
import com.flowbox.core.model.RemoteFileItem
import com.flowbox.core.model.RemoteProtocol
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileAllInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ImpersonationLevel
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.common.SMBRuntimeException
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File as SmbFile
import com.hierynomus.smbj.share.PipeShare
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.EnumSet
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class SmbProvider(
    private val credentialStore: SecureCredentialStore,
) : RemoteStorageProvider {

    override val protocol: RemoteProtocol = RemoteProtocol.SMB

    private val smbConfig = SmbConfig.builder()
        .withTimeout(30, TimeUnit.SECONDS)
        .withSoTimeout(30, TimeUnit.SECONDS)
        .withReadBufferSize(1024 * 1024)
        .withWriteBufferSize(1024 * 1024)
        .withMultiProtocolNegotiate(true)
        .build()

    private data class PoolKey(
        val accountId: String,
        val host: String,
        val port: Int,
        val username: String,
        val passwordHash: Int,
        val domain: String,
    )

    private class PooledSmbSession(
        val key: PoolKey,
        val client: SMBClient,
        val connection: Connection,
        val session: Session,
    ) {
        val shares = ConcurrentHashMap<String, DiskShare>()
        val activeRefs = AtomicInteger(0)

        @Volatile
        var lastUsedAtMillis: Long = System.currentTimeMillis()

        @Volatile
        var retired: Boolean = false

        fun isHealthy(): Boolean =
            !retired && runCatching { connection.isConnected }.getOrDefault(false)

        fun closeQuietly() {
            shares.values.forEach { share -> runCatching { share.close() } }
            shares.clear()
            runCatching { session.close() }
            runCatching { connection.close() }
            runCatching { client.close() }
        }
    }

    private val poolLock = Any()
    private val sessionPool = ConcurrentHashMap<String, PooledSmbSession>()
    private val idleReaper = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "flowbox-smb-reaper").apply { isDaemon = true }
    }.apply {
        scheduleWithFixedDelay({ evictIdleSessions() }, 15, 15, TimeUnit.SECONDS)
    }

    override suspend fun testConnection(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
    ): Result<StorageQuota?> = withContext(Dispatchers.IO) {
        runCatching {
            val explicitShare = account.shareName?.trim()?.takeIf { it.isNotEmpty() }
            if (explicitShare == null) {
                enumerateShares(account, credentials)
                return@runCatching null
            }
            withDiskShare(account, credentials, explicitShare) { share ->
                share.list(toSmbRelativePath(account, "/"))
                runCatching {
                    val info = share.shareInformation
                    StorageQuota(
                        totalBytes = info.totalSpace,
                        freeBytes = info.callerFreeSpace,
                        usedBytes = (info.totalSpace - info.callerFreeSpace).coerceAtLeast(0L),
                    )
                }.getOrNull()
            }
        }
    }

    override suspend fun fetchQuota(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
    ): Result<StorageQuota> = withContext(Dispatchers.IO) {
        runCatching {
            val explicitShare = account.shareName?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw UnsupportedOperationException("未指定單一 SMB 共用資料夾")
            withDiskShare(account, credentials, explicitShare) { share ->
                val info = share.shareInformation
                StorageQuota(
                    totalBytes = info.totalSpace,
                    freeBytes = info.callerFreeSpace,
                    usedBytes = (info.totalSpace - info.callerFreeSpace).coerceAtLeast(0L),
                )
            }
        }
    }

    override suspend fun listFiles(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
    ): Result<List<RemoteFileItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedDir = CloudPathUtils.normalizeRemotePath(remotePath)
            if (account.shareName.isNullOrBlank() &&
                normalizedDir == "/" &&
                CloudPathUtils.pathSegments(account.rootPath).isEmpty()
            ) {
                return@runCatching enumerateShares(account, credentials)
                    .map { shareInfo ->
                        val sharePath = "/${shareInfo.name}"
                        RemoteFileItem(
                            id = sharePath,
                            accountId = account.id,
                            name = shareInfo.name,
                            remotePath = sharePath,
                            isDirectory = true,
                            sizeBytes = 0L,
                            lastModifiedMillis = 0L,
                            mimeType = "inode/directory",
                            streamable = false,
                        )
                    }
                    .sortedBy { it.name.lowercase(Locale.ROOT) }
            }

            val (targetShare, smbDir) = resolveShareAndPath(account, normalizedDir)
            withDiskShare(account, credentials, targetShare) { share ->
                share.list(smbDir)
                    .filter { it.fileName != "." && it.fileName != ".." }
                    .map { entry ->
                        val isDir = (entry.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
                        val itemPath = CloudPathUtils.joinRemotePath(normalizedDir, entry.fileName)
                        val mime = if (isDir) "inode/directory" else CloudPathUtils.inferMimeType(entry.fileName)
                        RemoteFileItem(
                            id = itemPath,
                            accountId = account.id,
                            name = entry.fileName,
                            remotePath = itemPath,
                            isDirectory = isDir,
                            sizeBytes = if (isDir) 0L else entry.endOfFile,
                            lastModifiedMillis = entry.lastWriteTime?.toEpochMillis() ?: 0L,
                            createdAtMillis = entry.creationTime?.toEpochMillis() ?: 0L,
                            mimeType = mime,
                            streamable = !isDir && CloudPathUtils.isStreamableMedia(entry.fileName, mime),
                        )
                    }
                    .sortedWith(compareByDescending<RemoteFileItem> { it.isDirectory }.thenBy { it.name.lowercase(Locale.ROOT) })
            }
        }
    }

    override suspend fun stat(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
    ): Result<RemoteFileItem> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = CloudPathUtils.normalizeRemotePath(remotePath)
            if (normalized == "/") {
                if (account.shareName.isNullOrBlank() && CloudPathUtils.pathSegments(account.rootPath).isEmpty()) {
                    // Verify session connectivity before returning virtual root
                    withPooledSession(account, credentials) { /* connected */ }
                    return@runCatching RemoteFileItem(
                        id = "/",
                        accountId = account.id,
                        name = "/",
                        remotePath = "/",
                        isDirectory = true,
                        sizeBytes = 0L,
                        lastModifiedMillis = 0L,
                        mimeType = "inode/directory",
                        streamable = false,
                    )
                }
                val (targetShare, rootRel) = resolveShareAndPath(account, "/")
                return@runCatching withDiskShare(account, credentials, targetShare) { share ->
                    if (rootRel.isEmpty()) {
                        runCatching { share.shareInformation }
                        RemoteFileItem(
                            id = "/",
                            accountId = account.id,
                            name = targetShare,
                            remotePath = "/",
                            isDirectory = true,
                            sizeBytes = 0L,
                            lastModifiedMillis = 0L,
                            mimeType = "inode/directory",
                            streamable = false,
                        )
                    } else {
                        val info: FileAllInformation = share.getFileInformation(rootRel)
                        val rootName = CloudPathUtils.fileNameFromPath(account.rootPath).ifEmpty { targetShare }
                        RemoteFileItem(
                            id = "/",
                            accountId = account.id,
                            name = rootName,
                            remotePath = "/",
                            isDirectory = true,
                            sizeBytes = 0L,
                            lastModifiedMillis = info.basicInformation.lastWriteTime?.toEpochMillis() ?: 0L,
                            createdAtMillis = info.basicInformation.creationTime?.toEpochMillis() ?: 0L,
                            mimeType = "inode/directory",
                            streamable = false,
                        )
                    }
                }
            }

            val (targetShare, smbPath) = resolveShareAndPath(account, normalized)
            withDiskShare(account, credentials, targetShare) { share ->
                if (smbPath.isEmpty()) {
                    runCatching { share.shareInformation }
                    RemoteFileItem(
                        id = normalized,
                        accountId = account.id,
                        name = targetShare,
                        remotePath = normalized,
                        isDirectory = true,
                        sizeBytes = 0L,
                        lastModifiedMillis = 0L,
                        mimeType = "inode/directory",
                        streamable = false,
                    )
                } else {
                    val info: FileAllInformation = share.getFileInformation(smbPath)
                    val isDir = info.standardInformation.isDirectory
                    val name = CloudPathUtils.fileNameFromPath(normalized)
                    val mime = if (isDir) "inode/directory" else CloudPathUtils.inferMimeType(name)
                    RemoteFileItem(
                        id = normalized,
                        accountId = account.id,
                        name = name,
                        remotePath = normalized,
                        isDirectory = isDir,
                        sizeBytes = if (isDir) 0L else info.standardInformation.endOfFile,
                        lastModifiedMillis = info.basicInformation.lastWriteTime?.toEpochMillis() ?: 0L,
                        createdAtMillis = info.basicInformation.creationTime?.toEpochMillis() ?: 0L,
                        mimeType = mime,
                        streamable = !isDir && CloudPathUtils.isStreamableMedia(name, mime),
                    )
                }
            }
        }
    }

    override suspend fun createDirectory(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = CloudPathUtils.normalizeRemotePath(remotePath)
            val (targetShare, smbPath) = resolveShareAndPath(account, normalized)
            withDiskShare(account, credentials, targetShare) { share ->
                ensureRelativeDirectory(share, smbPath)
            }
        }
    }

    override suspend fun rename(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
        newName: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = CloudPathUtils.normalizeRemotePath(remotePath)
            val (targetShare, smbSrc) = resolveShareAndPath(account, normalized)
            val parent = CloudPathUtils.parentRemotePath(normalized)
            val (_, smbDst) = resolveShareAndPath(account, CloudPathUtils.joinRemotePath(parent, newName))
            withDiskShare(account, credentials, targetShare) { share ->
                val isDir = share.folderExists(smbSrc)
                val entry = if (isDir) {
                    share.openDirectory(
                        smbSrc,
                        EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_WRITE),
                        null,
                        SMB2ShareAccess.ALL,
                        SMB2CreateDisposition.FILE_OPEN,
                        null,
                    )
                } else {
                    share.openFile(
                        smbSrc,
                        EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_WRITE),
                        null,
                        SMB2ShareAccess.ALL,
                        SMB2CreateDisposition.FILE_OPEN,
                        null,
                    )
                }
                entry.use {
                    it.rename(smbDst, true)
                }
            }
        }
    }

    override suspend fun delete(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
        isDirectory: Boolean,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = CloudPathUtils.normalizeRemotePath(remotePath)
            val (targetShare, smbPath) = resolveShareAndPath(account, normalized)
            withDiskShare(account, credentials, targetShare) { share ->
                if (isDirectory || share.folderExists(smbPath)) {
                    share.rmdir(smbPath, true)
                } else {
                    share.rm(smbPath)
                }
            }
        }
    }

    override suspend fun uploadFile(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        localFile: File,
        remotePath: String,
        onProgress: (uploadedBytes: Long, totalBytes: Long) -> Unit,
    ): Result<RemoteFileItem> = withContext(Dispatchers.IO) {
        val transferJob = currentCoroutineContext()[Job]
        val result = runCatching {
            if (transferJob?.isActive == false) throw CancellationException("SMB upload cancelled")
            require(localFile.exists() && localFile.isFile) { "Local file not found: ${localFile.absolutePath}" }
            val normalized = CloudPathUtils.normalizeRemotePath(remotePath)
            val parentPath = CloudPathUtils.parentRemotePath(normalized)
            val (targetShare, smbPath) = resolveShareAndPath(account, normalized)
            val totalBytes = localFile.length()
            withDiskShare(account, credentials, targetShare) { share ->
                if (parentPath != "/") {
                    val (parentShare, smbParent) = resolveShareAndPath(account, parentPath)
                    if (parentShare == targetShare && smbParent.isNotEmpty()) {
                        ensureRelativeDirectory(share, smbParent)
                    }
                }
                share.openFile(
                    smbPath,
                    EnumSet.of(AccessMask.GENERIC_WRITE),
                    EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OVERWRITE_IF,
                    null,
                ).use { smbFile ->
                    val cancelReg = transferJob?.invokeOnCompletion { runCatching { smbFile.close() } }
                    try {
                        FileInputStream(localFile).use { fis ->
                            val buffer = ByteArray(256 * 1024)
                            var offset = 0L
                            while (true) {
                                if (transferJob?.isActive == false) throw CancellationException("SMB upload cancelled")
                                val read = fis.read(buffer)
                                if (read <= 0) break
                                if (transferJob?.isActive == false) throw CancellationException("SMB upload cancelled")
                                smbFile.write(buffer, offset, 0, read)
                                offset += read
                                onProgress(offset, totalBytes)
                            }
                        }
                    } finally {
                        cancelReg?.dispose()
                    }
                }
                val info = share.getFileInformation(smbPath)
                val name = CloudPathUtils.fileNameFromPath(normalized)
                val mime = CloudPathUtils.inferMimeType(name)
                RemoteFileItem(
                    id = normalized,
                    accountId = account.id,
                    name = name,
                    remotePath = normalized,
                    isDirectory = false,
                    sizeBytes = info.standardInformation.endOfFile,
                    lastModifiedMillis = info.basicInformation.lastWriteTime?.toEpochMillis() ?: System.currentTimeMillis(),
                    createdAtMillis = info.basicInformation.creationTime?.toEpochMillis() ?: 0L,
                    mimeType = mime,
                    streamable = CloudPathUtils.isStreamableMedia(name, mime),
                )
            }
        }
        result.exceptionOrNull()?.let { err ->
            if (err is CancellationException) throw err
            if (transferJob?.isActive == false) throw CancellationException("SMB upload cancelled", err)
        }
        result
    }

    override suspend fun downloadFile(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
        localFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        val transferJob = currentCoroutineContext()[Job]
        val result = runCatching {
            if (transferJob?.isActive == false) throw CancellationException("SMB download cancelled")
            val normalized = CloudPathUtils.normalizeRemotePath(remotePath)
            val (targetShare, smbPath) = resolveShareAndPath(account, normalized)
            localFile.parentFile?.mkdirs()
            withDiskShare(account, credentials, targetShare) { share ->
                val total = share.getFileInformation(smbPath).standardInformation.endOfFile
                share.openFile(
                    smbPath,
                    EnumSet.of(AccessMask.GENERIC_READ),
                    null,
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN,
                    null,
                ).use { smbFile ->
                    val cancelReg = transferJob?.invokeOnCompletion { runCatching { smbFile.close() } }
                    try {
                        FileOutputStream(localFile).use { fos ->
                            val buffer = ByteArray(512 * 1024)
                            var offset = 0L
                            while (offset < total) {
                                if (transferJob?.isActive == false) throw CancellationException("SMB download cancelled")
                                val toRead = minOf(buffer.size.toLong(), total - offset).toInt()
                                val read = smbFile.read(buffer, offset, 0, toRead)
                                if (read <= 0) break
                                if (transferJob?.isActive == false) throw CancellationException("SMB download cancelled")
                                fos.write(buffer, 0, read)
                                offset += read
                                onProgress(offset, total)
                            }
                        }
                    } finally {
                        cancelReg?.dispose()
                    }
                }
            }
            localFile
        }
        result.exceptionOrNull()?.let { err ->
            if (err is CancellationException) throw err
            if (transferJob?.isActive == false) throw CancellationException("SMB download cancelled", err)
        }
        result
    }

    override suspend fun openRangeStream(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
        startByte: Long,
        endByteInclusive: Long?,
    ): Result<RemoteRangeStream> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = CloudPathUtils.normalizeRemotePath(remotePath)
            val (targetShare, smbPath) = resolveShareAndPath(account, normalized)
            openRangeWithPooledShare(account, credentials, normalized, targetShare, smbPath, startByte, endByteInclusive)
        }
    }

    private fun openRangeWithPooledShare(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        normalizedPath: String,
        shareName: String,
        smbPath: String,
        startByte: Long,
        endByteInclusive: Long?,
        allowRetry: Boolean = true,
    ): RemoteRangeStream {
        val pooled = acquirePooledSession(account, credentials)
        var smbFile: SmbFile? = null
        try {
            val diskShare = getOrConnectDiskShare(pooled, account, credentials, shareName)
            val totalSize = diskShare.getFileInformation(smbPath).standardInformation.endOfFile
            val end = (endByteInclusive ?: (totalSize - 1L)).coerceAtMost((totalSize - 1L).coerceAtLeast(0L))
            smbFile = diskShare.openFile(
                smbPath,
                EnumSet.of(AccessMask.GENERIC_READ),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                null,
            )
            val closedFlag = AtomicBoolean(false)
            val cleanup = {
                if (closedFlag.compareAndSet(false, true)) {
                    runCatching { smbFile.close() }
                    releasePooledSession(pooled)
                }
            }
            val stream = SeekableSmbInputStream(
                startOffset = startByte,
                endOffsetInclusive = end,
                totalFileSize = totalSize,
                readAheadBytes = READ_AHEAD_BUFFER_BYTES,
                reader = { pos, dest, destOff, readLen -> smbFile.read(dest, pos, destOff, readLen) },
                onClose = cleanup,
            )
            val name = CloudPathUtils.fileNameFromPath(normalizedPath)
            return RemoteRangeStream(
                inputStream = stream,
                totalSize = totalSize,
                startByte = startByte,
                endByteInclusive = end,
                contentType = CloudPathUtils.inferMimeType(name),
                onClose = cleanup,
            )
        } catch (t: Throwable) {
            runCatching { smbFile?.close() }
            val wasAnonymous = pooled.session.isAnonymous
            retireAndRelease(pooled)
            if (allowRetry && shouldRetryOnError(t, wasAnonymous, hasExplicitUsername(account, credentials))) {
                return openRangeWithPooledShare(
                    account = account,
                    credentials = credentials,
                    normalizedPath = normalizedPath,
                    shareName = shareName,
                    smbPath = smbPath,
                    startByte = startByte,
                    endByteInclusive = endByteInclusive,
                    allowRetry = false,
                )
            }
            throw t
        }
    }

    private fun <T> withPooledSession(
        account: RemoteAccount,
        fallbackCredentials: RemoteCredentials?,
        block: (Session) -> T,
    ): T {
        var attempt = 0
        while (true) {
            val pooled = acquirePooledSession(account, fallbackCredentials)
            try {
                return block(pooled.session).also {
                    releasePooledSession(pooled)
                }
            } catch (t: Throwable) {
                val wasAnonymous = pooled.session.isAnonymous
                retireAndRelease(pooled)
                if (attempt == 0 && shouldRetryOnError(t, wasAnonymous, hasExplicitUsername(account, fallbackCredentials))) {
                    attempt++
                    continue
                }
                throw t
            }
        }
    }

    private fun <T> withDiskShare(
        account: RemoteAccount,
        fallbackCredentials: RemoteCredentials?,
        shareName: String,
        block: (DiskShare) -> T,
    ): T {
        var attempt = 0
        while (true) {
            val pooled = acquirePooledSession(account, fallbackCredentials)
            try {
                val share = getOrConnectDiskShare(pooled, account, fallbackCredentials, shareName)
                return block(share).also {
                    releasePooledSession(pooled)
                }
            } catch (t: Throwable) {
                val wasAnonymous = pooled.session.isAnonymous
                retireAndRelease(pooled)
                if (attempt == 0 && shouldRetryOnError(t, wasAnonymous, hasExplicitUsername(account, fallbackCredentials))) {
                    attempt++
                    continue
                }
                throw t
            }
        }
    }

    private fun shouldRetryOnError(
        t: Throwable,
        wasAnonymous: Boolean,
        hasExplicitUser: Boolean,
    ): Boolean {
        if (t is SMBApiException) {
            // If anonymous session was denied by share ACL, retry once with guest() fallback
            return !hasExplicitUser && wasAnonymous
        }
        return t is IOException || t is SMBRuntimeException
    }

    private fun getOrConnectDiskShare(
        pooled: PooledSmbSession,
        account: RemoteAccount,
        fallbackCredentials: RemoteCredentials?,
        shareName: String,
    ): DiskShare {
        val existing = pooled.shares[shareName]
        if (existing != null && runCatching { existing.isConnected }.getOrDefault(false)) {
            return existing
        }
        existing?.let {
            pooled.shares.remove(shareName, it)
            runCatching { it.close() }
        }
        val connected = try {
            pooled.session.connectShare(shareName) as? DiskShare
                ?: throw IOException("SMB share '$shareName' is not a DiskShare")
        } catch (apiErr: SMBApiException) {
            if (!hasExplicitUsername(account, fallbackCredentials) && pooled.session.isAnonymous) {
                throw apiErr // Triggers guest() retry in outer caller
            }
            throw apiErr
        }
        val prev = pooled.shares.putIfAbsent(shareName, connected)
        return if (prev != null && runCatching { prev.isConnected }.getOrDefault(false)) {
            runCatching { connected.close() }
            prev
        } else {
            connected
        }
    }

    private fun acquirePooledSession(
        account: RemoteAccount,
        fallbackCredentials: RemoteCredentials?,
        preferGuestFallback: Boolean = false,
    ): PooledSmbSession {
        val key = buildPoolKey(account, fallbackCredentials)
        if (!preferGuestFallback) {
            synchronized(poolLock) {
                val existing = sessionPool[account.id]
                if (existing != null && existing.key == key && existing.isHealthy()) {
                    existing.activeRefs.incrementAndGet()
                    existing.lastUsedAtMillis = System.currentTimeMillis()
                    return existing
                }
                if (existing != null) {
                    sessionPool.remove(account.id, existing)
                    existing.retired = true
                    if (existing.activeRefs.get() == 0) {
                        existing.closeQuietly()
                    }
                }
            }
        }

        val created = createNewPooledSession(account, fallbackCredentials, key, preferGuestFallback)
        synchronized(poolLock) {
            val raced = sessionPool[account.id]
            if (!preferGuestFallback && raced != null && raced.key == key && raced.isHealthy()) {
                raced.activeRefs.incrementAndGet()
                raced.lastUsedAtMillis = System.currentTimeMillis()
                created.closeQuietly()
                return raced
            }
            if (raced != null) {
                raced.retired = true
                if (raced.activeRefs.get() == 0) {
                    raced.closeQuietly()
                }
            }
            created.activeRefs.incrementAndGet()
            created.lastUsedAtMillis = System.currentTimeMillis()
            sessionPool[account.id] = created
            return created
        }
    }

    private fun createNewPooledSession(
        account: RemoteAccount,
        fallbackCredentials: RemoteCredentials?,
        key: PoolKey,
        preferGuestFallback: Boolean,
    ): PooledSmbSession {
        val hasExplicitUser = key.username.isNotEmpty()
        val authOrder = if (hasExplicitUser) {
            val explicit = AuthenticationContext(key.username, resolvePassword(account, fallbackCredentials).toCharArray(), key.domain.ifEmpty { null })
            if (key.username.equals("guest", ignoreCase = true)) {
                listOf(explicit, AuthenticationContext.guest())
            } else {
                listOf(explicit)
            }
        } else if (preferGuestFallback) {
            listOf(AuthenticationContext.guest(), AuthenticationContext.anonymous())
        } else {
            listOf(AuthenticationContext.anonymous(), AuthenticationContext.guest())
        }

        var lastError: Throwable? = null
        for (authContext in authOrder) {
            val client = SMBClient(smbConfig)
            var connection: Connection? = null
            var session: Session? = null
            try {
                connection = connectClient(client, account)
                session = connection.authenticate(authContext)
                return PooledSmbSession(key, client, connection, session)
            } catch (t: Throwable) {
                lastError = t
                runCatching { session?.close() }
                runCatching { connection?.close() }
                runCatching { client.close() }
            }
        }
        throw lastError ?: IOException("Unable to authenticate SMB session")
    }

    private fun releasePooledSession(pooled: PooledSmbSession) {
        pooled.lastUsedAtMillis = System.currentTimeMillis()
        val remaining = pooled.activeRefs.decrementAndGet()
        if (pooled.retired && remaining <= 0) {
            pooled.closeQuietly()
        }
    }

    private fun retireAndRelease(pooled: PooledSmbSession) {
        synchronized(poolLock) {
            sessionPool.remove(pooled.key.accountId, pooled)
            pooled.retired = true
        }
        val remaining = pooled.activeRefs.decrementAndGet()
        if (remaining <= 0) {
            pooled.closeQuietly()
        }
    }

    private fun evictIdleSessions() {
        val now = System.currentTimeMillis()
        val toClose = mutableListOf<PooledSmbSession>()
        synchronized(poolLock) {
            val iterator = sessionPool.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                val sess = entry.value
                if (sess.activeRefs.get() <= 0 && (!sess.isHealthy() || now - sess.lastUsedAtMillis > SESSION_IDLE_TIMEOUT_MS)) {
                    iterator.remove()
                    sess.retired = true
                    toClose += sess
                }
            }
        }
        toClose.forEach { it.closeQuietly() }
    }

    private fun buildPoolKey(account: RemoteAccount, fallbackCredentials: RemoteCredentials?): PoolKey {
        val creds = credentialStore.get(account.id) ?: fallbackCredentials
        val username = creds?.username?.takeIf { it.isNotBlank() }
            ?: account.username?.takeIf { it.isNotBlank() }
            ?: ""
        val password = creds?.password ?: ""
        val domain = creds?.domain?.trim().orEmpty()
        return PoolKey(
            accountId = account.id,
            host = account.hostOrEndpoint.trim(),
            port = account.port ?: SMBClient.DEFAULT_PORT,
            username = username,
            passwordHash = password.hashCode(),
            domain = domain,
        )
    }

    private fun resolvePassword(account: RemoteAccount, fallbackCredentials: RemoteCredentials?): String {
        val creds = credentialStore.get(account.id) ?: fallbackCredentials
        return creds?.password ?: ""
    }

    private fun hasExplicitUsername(account: RemoteAccount, fallbackCredentials: RemoteCredentials?): Boolean {
        val creds = credentialStore.get(account.id) ?: fallbackCredentials
        val username = creds?.username?.takeIf { it.isNotBlank() } ?: account.username?.takeIf { it.isNotBlank() }
        return username != null
    }

    private fun enumerateShares(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
    ): List<EnumeratedSmbShare> {
        val host = account.hostOrEndpoint.trim()
        return withPooledSession(account, credentials) { session ->
            val pipeShare = session.connectShare("IPC$") as? PipeShare
                ?: throw IOException("SMB IPC$ share unavailable on $host")
            pipeShare.use { ipc ->
                val pipe = ipc.open(
                    "srvsvc",
                    SMB2ImpersonationLevel.Impersonation,
                    EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE),
                    null,
                    EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ, SMB2ShareAccess.FILE_SHARE_WRITE),
                    SMB2CreateDisposition.FILE_OPEN,
                    null,
                )
                pipe.use { namedPipe ->
                    val bindPdu = SmbShareRpcCodec.buildBindPdu()
                    val bindResp = namedPipe.transact(bindPdu)
                    SmbShareRpcCodec.verifyBindAck(bindResp)

                    val enumReq = SmbShareRpcCodec.buildNetShareEnumRequestPdu(host)
                    namedPipe.write(enumReq)

                    val rawResponses = ByteArrayOutputStream()
                    val readBuf = ByteArray(16 * 1024)
                    val stubOut = ByteArrayOutputStream()
                    var receivedLastFrag = false
                    var reads = 0
                    while (!receivedLastFrag && reads < 64) {
                        val readBytes = namedPipe.read(readBuf)
                        if (readBytes <= 0) break
                        rawResponses.write(readBuf, 0, readBytes)
                        val parsed = SmbShareRpcCodec.extractCompleteResponseStubs(rawResponses.toByteArray())
                        if (parsed != null) {
                            stubOut.write(parsed.stubBytes)
                            receivedLastFrag = parsed.isLastFrag
                            if (parsed.consumedBytes > 0) {
                                val remaining = rawResponses.toByteArray().drop(parsed.consumedBytes).toByteArray()
                                rawResponses.reset()
                                if (remaining.isNotEmpty()) rawResponses.write(remaining)
                            }
                        }
                        reads++
                    }
                    SmbShareRpcCodec.parseNetShareEnumLevel1Stub(stubOut.toByteArray())
                }
            }
        }
    }

    private fun connectClient(client: SMBClient, account: RemoteAccount): Connection {
        val host = account.hostOrEndpoint.trim()
        val port = account.port ?: SMBClient.DEFAULT_PORT
        return client.connect(host, port)
    }

    private fun ensureRelativeDirectory(share: DiskShare, smbRelativePath: String) {
        if (smbRelativePath.isBlank()) return
        val segments = smbRelativePath.split('\\').filter { it.isNotEmpty() }
        var built = ""
        for (segment in segments) {
            built = if (built.isEmpty()) segment else "$built\\$segment"
            if (!share.folderExists(built)) {
                share.mkdir(built)
            }
        }
    }

    internal fun resolveShareAndPath(account: RemoteAccount, remotePath: String): Pair<String, String> {
        val explicitShare = account.shareName?.trim()?.takeIf { it.isNotEmpty() }
        if (explicitShare != null) {
            return explicitShare to toSmbRelativePath(account, remotePath)
        }
        val combined = CloudPathUtils.pathSegments(account.rootPath) + CloudPathUtils.pathSegments(remotePath)
        if (combined.isEmpty()) {
            throw IOException("SMB shareName is required for path: $remotePath")
        }
        val targetShare = combined.first()
        val relPath = combined.drop(1).joinToString("\\")
        return targetShare to relPath
    }

    internal fun toSmbRelativePath(account: RemoteAccount, remotePath: String): String {
        val segments = CloudPathUtils.pathSegments(account.rootPath) + CloudPathUtils.pathSegments(remotePath)
        return segments.joinToString("\\")
    }

    internal data class EnumeratedSmbShare(
        val name: String,
        val type: Int,
        val remark: String = "",
    )

    internal object SmbShareRpcCodec {
        private const val PFC_FIRST_FRAG = 0x01
        private const val PFC_LAST_FRAG = 0x02
        private const val PTYPE_RESPONSE = 2
        private const val PTYPE_FAULT = 3
        private const val PTYPE_BIND = 11
        private const val PTYPE_BIND_ACK = 12
        private const val PTYPE_REQUEST = 0
        private const val OPNUM_NET_SHARE_ENUM = 15

        // SRVSVC UUID: 4b324fc8-1670-01d3-1278-5a47bf6ee188 v3.0
        private val SRVSVC_UUID_LE = byteArrayOf(
            0xc8.toByte(), 0x4f, 0x32, 0x4b,
            0x70, 0x16,
            0xd3.toByte(), 0x01,
            0x12, 0x78, 0x5a, 0x47, 0xbf.toByte(), 0x6e, 0xe1.toByte(), 0x88.toByte(),
        )

        // NDR Transfer Syntax UUID: 8a885d04-1ceb-11c9-9fe8-08002b104860 v2.0
        private val NDR_UUID_LE = byteArrayOf(
            0x04, 0x5d, 0x88.toByte(), 0x8a.toByte(),
            0xeb.toByte(), 0x1c,
            0xc9.toByte(), 0x11,
            0x9f.toByte(), 0xe8.toByte(), 0x08, 0x00, 0x2b, 0x10, 0x48, 0x60,
        )

        fun buildBindPdu(callId: Int = 1): ByteArray {
            val out = ByteArrayOutputStream(72)
            // Header (16 bytes)
            out.write(5) // rpc_vers
            out.write(0) // rpc_vers_minor
            out.write(PTYPE_BIND)
            out.write(PFC_FIRST_FRAG or PFC_LAST_FRAG)
            out.write(byteArrayOf(0x10, 0x00, 0x00, 0x00)) // NDR little-endian ASCII IEEE
            writeUInt16LE(out, 72) // frag_length
            writeUInt16LE(out, 0)  // auth_length
            writeUInt32LE(out, callId.toLong())
            // Bind body (56 bytes)
            writeUInt16LE(out, 4280) // max_xmit_frag
            writeUInt16LE(out, 4280) // max_recv_frag
            writeUInt32LE(out, 0)    // assoc_group_id
            out.write(1) // n_context_elem
            out.write(byteArrayOf(0, 0, 0)) // pad
            // Context item 0 (44 bytes)
            writeUInt16LE(out, 0) // p_cont_id
            out.write(1) // n_transfer_syn
            out.write(0) // reserved
            out.write(SRVSVC_UUID_LE)
            writeUInt32LE(out, 3) // version 3.0
            out.write(NDR_UUID_LE)
            writeUInt32LE(out, 2) // version 2.0
            return out.toByteArray()
        }

        fun verifyBindAck(bindAck: ByteArray) {
            if (bindAck.size < 20) {
                throw IOException("Invalid SMB SRVSVC bind response (${bindAck.size} bytes)")
            }
            val ptype = bindAck[2].toInt() and 0xFF
            if (ptype != PTYPE_BIND_ACK) {
                throw IOException("SMB SRVSVC bind rejected (PTYPE=$ptype)")
            }
        }

        fun buildNetShareEnumRequestPdu(serverHost: String, callId: Int = 2): ByteArray {
            val stub = ByteArrayOutputStream(128)
            // ServerName: [in, unique] SRVSVC_HANDLE (conformant varying UTF-16LE string "\\host\0")
            val serverUnc = "\\\\${serverHost.trim().trimStart('\\')}\u0000"
            val charCount = serverUnc.length
            writeUInt32LE(stub, 0x00020000L) // referent ID
            writeUInt32LE(stub, charCount.toLong()) // max_count
            writeUInt32LE(stub, 0L) // offset
            writeUInt32LE(stub, charCount.toLong()) // actual_count
            stub.write(serverUnc.toByteArray(Charsets.UTF_16LE))
            padTo4(stub)

            // InfoStruct (LPSHARE_ENUM_STRUCT) Level = 1
            writeUInt32LE(stub, 1L) // Level = 1
            writeUInt32LE(stub, 1L) // Union switch_is(Level) = 1
            writeUInt32LE(stub, 0x00020004L) // Container pointer referent ID
            writeUInt32LE(stub, 0L) // EntriesRead = 0
            writeUInt32LE(stub, 0L) // Buffer = NULL

            // PreferedMaximumLength = MAX_PREFERRED_LENGTH (0xFFFFFFFF)
            writeUInt32LE(stub, 0xFFFFFFFFL)
            // ResumeHandle = pointer to 0
            writeUInt32LE(stub, 0x00020008L)
            writeUInt32LE(stub, 0L)

            val stubBytes = stub.toByteArray()
            val fragLen = 24 + stubBytes.size
            val pdu = ByteArrayOutputStream(fragLen)
            pdu.write(5) // rpc_vers
            pdu.write(0) // rpc_vers_minor
            pdu.write(PTYPE_REQUEST)
            pdu.write(PFC_FIRST_FRAG or PFC_LAST_FRAG)
            pdu.write(byteArrayOf(0x10, 0x00, 0x00, 0x00))
            writeUInt16LE(pdu, fragLen)
            writeUInt16LE(pdu, 0) // auth_length
            writeUInt32LE(pdu, callId.toLong())
            writeUInt32LE(pdu, stubBytes.size.toLong()) // alloc_hint
            writeUInt16LE(pdu, 0) // p_cont_id
            writeUInt16LE(pdu, OPNUM_NET_SHARE_ENUM)
            pdu.write(stubBytes)
            return pdu.toByteArray()
        }

        internal data class ExtractedStubs(
            val stubBytes: ByteArray,
            val consumedBytes: Int,
            val isLastFrag: Boolean,
        )

        internal fun extractCompleteResponseStubs(buffer: ByteArray): ExtractedStubs? {
            var offset = 0
            val out = ByteArrayOutputStream()
            var sawLast = false
            while (offset + 24 <= buffer.size) {
                val ptype = buffer[offset + 2].toInt() and 0xFF
                val flags = buffer[offset + 3].toInt() and 0xFF
                val fragLen = readUInt16LE(buffer, offset + 8)
                val authLen = readUInt16LE(buffer, offset + 10)
                if (fragLen < 24 || offset + fragLen > buffer.size) break
                if (ptype == PTYPE_FAULT) {
                    throw IOException("SMB SRVSVC NetrShareEnum fault")
                }
                if (ptype != PTYPE_RESPONSE) {
                    throw IOException("Unexpected DCE/RPC response type: $ptype")
                }
                val stubEnd = (offset + fragLen - authLen).coerceAtLeast(offset + 24)
                out.write(buffer, offset + 24, stubEnd - (offset + 24))
                offset += fragLen
                if ((flags and PFC_LAST_FRAG) != 0) {
                    sawLast = true
                    break
                }
            }
            return if (offset > 0) ExtractedStubs(out.toByteArray(), offset, sawLast) else null
        }

        internal fun parseNetShareEnumLevel1Stub(stub: ByteArray): List<EnumeratedSmbShare> {
            if (stub.size < 24) return emptyList()
            var pos = 0
            val level = readUInt32LE(stub, pos); pos += 4
            val switchTag = readUInt32LE(stub, pos); pos += 4
            if (level != 1L || switchTag != 1L) return emptyList()

            val containerRef = readUInt32LE(stub, pos); pos += 4
            if (containerRef == 0L) return emptyList()
            if (pos + 8 > stub.size) return emptyList()
            val entriesRead = readUInt32LE(stub, pos).toInt(); pos += 4
            val bufferRef = readUInt32LE(stub, pos); pos += 4
            if (bufferRef == 0L || entriesRead <= 0) return emptyList()
            if (pos + 4 > stub.size) return emptyList()
            pos += 4 // max_count of conformant SHARE_INFO_1 array

            data class RawRow(val nameRef: Long, val type: Int, val remarkRef: Long)
            val rows = ArrayList<RawRow>(entriesRead.coerceAtMost(1024))
            repeat(entriesRead) {
                if (pos + 12 > stub.size) return@repeat
                val nameRef = readUInt32LE(stub, pos); pos += 4
                val shareType = readUInt32LE(stub, pos).toInt(); pos += 4
                val remarkRef = readUInt32LE(stub, pos); pos += 4
                rows += RawRow(nameRef, shareType, remarkRef)
            }

            val result = mutableListOf<EnumeratedSmbShare>()
            for (row in rows) {
                val name = if (row.nameRef != 0L) {
                    val (str, nextPos) = readNdrConformantVaryingString(stub, pos)
                    pos = nextPos
                    str
                } else {
                    ""
                }
                val remark = if (row.remarkRef != 0L) {
                    val (str, nextPos) = readNdrConformantVaryingString(stub, pos)
                    pos = nextPos
                    str
                } else {
                    ""
                }
                val baseType = row.type and 0x0FFFFFFF
                val isSpecial = (row.type and 0x80000000.toInt()) != 0
                if (baseType == 0 && !isSpecial && name.isNotBlank() && !name.endsWith("$")) {
                    result += EnumeratedSmbShare(name = name, type = row.type, remark = remark)
                }
            }
            return result
        }

        private fun readNdrConformantVaryingString(buf: ByteArray, startPos: Int): Pair<String, Int> {
            var pos = (startPos + 3) and 3.inv()
            if (pos + 12 > buf.size) return "" to buf.size
            pos += 4 // max_count
            pos += 4 // offset
            val actualCount = readUInt32LE(buf, pos).toInt().coerceAtLeast(0)
            pos += 4
            val byteLen = actualCount * 2
            if (pos + byteLen > buf.size) return "" to buf.size
            val raw = String(buf, pos, byteLen, Charsets.UTF_16LE).trimEnd('\u0000')
            pos += byteLen
            return raw to pos
        }

        private fun padTo4(out: ByteArrayOutputStream) {
            val rem = out.size() and 3
            if (rem != 0) {
                repeat(4 - rem) { out.write(0) }
            }
        }

        private fun writeUInt16LE(out: ByteArrayOutputStream, v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
        }

        private fun writeUInt32LE(out: ByteArrayOutputStream, v: Long) {
            out.write((v and 0xFF).toInt())
            out.write(((v ushr 8) and 0xFF).toInt())
            out.write(((v ushr 16) and 0xFF).toInt())
            out.write(((v ushr 24) and 0xFF).toInt())
        }

        private fun readUInt16LE(buf: ByteArray, offset: Int): Int =
            (buf[offset].toInt() and 0xFF) or ((buf[offset + 1].toInt() and 0xFF) shl 8)

        private fun readUInt32LE(buf: ByteArray, offset: Int): Long =
            (buf[offset].toLong() and 0xFF) or
                ((buf[offset + 1].toLong() and 0xFF) shl 8) or
                ((buf[offset + 2].toLong() and 0xFF) shl 16) or
                ((buf[offset + 3].toLong() and 0xFF) shl 24)
    }

    internal class SeekableSmbInputStream(
        startOffset: Long,
        endOffsetInclusive: Long,
        totalFileSize: Long,
        private val readAheadBytes: Int = READ_AHEAD_BUFFER_BYTES,
        private val reader: (position: Long, dest: ByteArray, destOffset: Int, length: Int) -> Int,
        private val onClose: () -> Unit,
    ) : InputStream() {

        private var position: Long = startOffset.coerceAtLeast(0L)
        private val effectiveEnd: Long = endOffsetInclusive.coerceAtMost((totalFileSize - 1L).coerceAtLeast(-1L))
        private val buffer = ByteArray(readAheadBytes.coerceAtLeast(64 * 1024))
        private var bufferPos: Int = 0
        private var bufferLimit: Int = 0
        private var closed = false

        override fun available(): Int = if (closed) 0 else (bufferLimit - bufferPos).coerceAtLeast(0)

        override fun read(): Int {
            val single = ByteArray(1)
            val count = read(single, 0, 1)
            return if (count <= 0) -1 else (single[0].toInt() and 0xFF)
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (off < 0 || len < 0 || off + len > b.size) {
                throw IndexOutOfBoundsException("Invalid offset/len: off=$off, len=$len, size=${b.size}")
            }
            if (len == 0) return 0
            if (closed || position > effectiveEnd) return -1

            if (bufferPos >= bufferLimit) {
                if (!fillReadAheadBuffer()) {
                    return -1
                }
            }

            val bufferedAvail = bufferLimit - bufferPos
            val maxRemaining = (effectiveEnd - position + 1L).coerceAtMost(len.toLong()).toInt()
            val toCopy = minOf(bufferedAvail, maxRemaining)
            if (toCopy <= 0) return -1

            System.arraycopy(buffer, bufferPos, b, off, toCopy)
            bufferPos += toCopy
            position += toCopy
            return toCopy
        }

        override fun skip(n: Long): Long {
            if (closed || n <= 0L || position > effectiveEnd) return 0L
            val maxSkip = (effectiveEnd - position + 1L).coerceAtLeast(0L)
            val toSkip = minOf(n, maxSkip)
            val bufferedAvail = (bufferLimit - bufferPos).toLong()
            if (toSkip <= bufferedAvail) {
                bufferPos += toSkip.toInt()
            } else {
                bufferPos = 0
                bufferLimit = 0
            }
            position += toSkip
            return toSkip
        }

        private fun fillReadAheadBuffer(): Boolean {
            bufferPos = 0
            bufferLimit = 0
            val remainingInRange = effectiveEnd - position + 1L
            if (remainingInRange <= 0L) return false
            val target = remainingInRange.coerceAtMost(buffer.size.toLong()).toInt()
            var filled = 0
            while (filled < target) {
                val read = reader(position + filled, buffer, filled, target - filled)
                if (read <= 0) break
                filled += read
            }
            bufferLimit = filled
            return filled > 0
        }

        override fun close() {
            if (!closed) {
                closed = true
                onClose()
            }
        }
    }

    companion object {
        const val READ_AHEAD_BUFFER_BYTES = 512 * 1024 // 512 KiB read-ahead buffer
        private const val SESSION_IDLE_TIMEOUT_MS = 30_000L
    }
}
