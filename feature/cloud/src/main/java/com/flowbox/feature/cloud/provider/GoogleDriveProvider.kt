package com.flowbox.feature.cloud.provider

import com.flowbox.core.data.RemoteCredentials
import com.flowbox.core.data.security.SecureCredentialStore
import com.flowbox.core.model.RemoteAccount
import com.flowbox.core.model.RemoteFileItem
import com.flowbox.core.model.RemoteProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

class GoogleDriveProvider(
    private val credentialStore: SecureCredentialStore,
    private val httpClient: OkHttpClient = LanSecurityPolicy.createDefaultStrictHttpClient(),
    private val apiBaseUrl: String = DEFAULT_API_BASE_URL,
    private val uploadBaseUrl: String = DEFAULT_UPLOAD_BASE_URL,
    private val oauthTokenUrl: String = DEFAULT_OAUTH_TOKEN_URL,
) : RemoteStorageProvider {

    override val protocol: RemoteProtocol = RemoteProtocol.GOOGLE_DRIVE

    private val json = Json { ignoreUnknownKeys = true }
    private val pathToIdCache = ConcurrentHashMap<String, String>()

    override suspend fun testConnection(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
    ): Result<StorageQuota?> = fetchQuota(account, credentials).map { it }

    override suspend fun fetchQuota(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
    ): Result<StorageQuota> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "$apiBaseUrl/about?fields=storageQuota(limit,usage),user(emailAddress,displayName)"
            val body = executeAuthorizedJsonGet(account, credentials, url)
            val about = json.decodeFromString<DriveAboutResponse>(body)
            val total = about.storageQuota?.limit?.toLongOrNull() ?: 0L
            val used = about.storageQuota?.usage?.toLongOrNull() ?: 0L
            val free = if (total > 0L) (total - used).coerceAtLeast(0L) else 0L
            StorageQuota(totalBytes = total, freeBytes = free, usedBytes = used)
        }
    }

    override suspend fun listFiles(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
    ): Result<List<RemoteFileItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = CloudPathUtils.normalizeRemotePath(remotePath)

            if (normalized == SHARED_DRIVES_PATH) {
                return@runCatching fetchSharedDrives(account, credentials).map { drive ->
                    val drivePath = "$SHARED_DRIVES_PATH/${drive.name}"
                    pathToIdCache[cacheKey(account.id, drivePath)] = drive.id
                    RemoteFileItem(
                        id = drive.id,
                        accountId = account.id,
                        name = drive.name,
                        remotePath = drivePath,
                        isDirectory = true,
                        sizeBytes = 0L,
                        lastModifiedMillis = 0L,
                        mimeType = DRIVE_FOLDER_MIME,
                        streamable = false,
                    )
                }
            }

            val isSharedWithMeView = normalized == SHARED_WITH_ME_PATH
            val query = if (isSharedWithMeView) {
                "sharedWithMe = true and trashed = false"
            } else {
                val folderId = resolveFileId(account, credentials, normalized, expectDirectory = true)
                "'${escapeDriveQuery(folderId)}' in parents and trashed = false"
            }
            val encodedQuery = urlEncode(query)
            val fields = urlEncode(
                "nextPageToken,files(id,name,mimeType,size,modifiedTime,createdTime,thumbnailLink,shortcutDetails(targetId,targetMimeType))",
            )
            val orderBy = urlEncode("folder,name")
            val corporaParam = if (isSharedWithMeView) "" else "&corpora=allDrives"
            val allFiles = mutableListOf<DriveFileDto>()
            var pageToken: String? = null
            var pages = 0
            do {
                val tokenParam = pageToken?.let { "&pageToken=${urlEncode(it)}" }.orEmpty()
                val url = "$apiBaseUrl/files?q=$encodedQuery&fields=$fields&orderBy=$orderBy&pageSize=200" +
                    "&supportsAllDrives=true&includeItemsFromAllDrives=true$corporaParam$tokenParam"
                val body = executeAuthorizedJsonGet(account, credentials, url)
                val listResp = json.decodeFromString<DriveFileListResponse>(body)
                allFiles += listResp.files
                pageToken = listResp.nextPageToken?.takeIf { it.isNotBlank() }
                pages++
            } while (pageToken != null && pages < 10)

            val mapped = allFiles.map { file ->
                val effectiveRawMime = if (file.mimeType == DRIVE_SHORTCUT_MIME) {
                    file.shortcutDetails?.targetMimeType ?: file.mimeType
                } else {
                    file.mimeType
                }
                val isDir = effectiveRawMime == DRIVE_FOLDER_MIME
                val childPath = CloudPathUtils.joinRemotePath(normalized, file.name)
                val targetId = if (file.mimeType == DRIVE_SHORTCUT_MIME && !file.shortcutDetails?.targetId.isNullOrBlank()) {
                    file.shortcutDetails!!.targetId!!
                } else {
                    file.id
                }
                pathToIdCache[cacheKey(account.id, childPath)] = targetId
                val size = if (isDir) 0L else (file.size?.toLongOrNull() ?: 0L)
                val modified = file.modifiedTime?.let {
                    runCatching { Instant.parse(it).toEpochMilli() }.getOrDefault(0L)
                } ?: 0L
                val created = file.createdTime?.let {
                    runCatching { Instant.parse(it).toEpochMilli() }.getOrDefault(0L)
                } ?: 0L
                val effectiveMime = if (isDir) DRIVE_FOLDER_MIME else (effectiveRawMime ?: CloudPathUtils.inferMimeType(file.name))
                RemoteFileItem(
                    id = targetId,
                    accountId = account.id,
                    name = file.name,
                    remotePath = childPath,
                    isDirectory = isDir,
                    sizeBytes = size,
                    lastModifiedMillis = modified,
                    createdAtMillis = created,
                    mimeType = effectiveMime,
                    thumbnailUrl = file.thumbnailLink,
                    streamable = !isDir && CloudPathUtils.isStreamableMedia(file.name, effectiveMime),
                )
            }

            if (normalized == "/" && isDefaultRoot(account)) {
                val virtualEntries = mutableListOf(
                    RemoteFileItem(
                        id = SHARED_WITH_ME_ID,
                        accountId = account.id,
                        name = "與我共用（Shared with me）",
                        remotePath = SHARED_WITH_ME_PATH,
                        isDirectory = true,
                        sizeBytes = 0L,
                        lastModifiedMillis = 0L,
                        mimeType = DRIVE_FOLDER_MIME,
                        streamable = false,
                    ),
                )
                val sharedDrives = runCatching { fetchSharedDrives(account, credentials) }.getOrDefault(emptyList())
                sharedDrives.forEach { drive ->
                    val drivePath = "$SHARED_DRIVES_PATH/${drive.name}"
                    pathToIdCache[cacheKey(account.id, drivePath)] = drive.id
                    virtualEntries += RemoteFileItem(
                        id = drive.id,
                        accountId = account.id,
                        name = "${drive.name}（共用雲端硬碟）",
                        remotePath = drivePath,
                        isDirectory = true,
                        sizeBytes = 0L,
                        lastModifiedMillis = 0L,
                        mimeType = DRIVE_FOLDER_MIME,
                        streamable = false,
                    )
                }
                virtualEntries + mapped
            } else {
                mapped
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
            if (normalized == SHARED_WITH_ME_PATH) {
                return@runCatching RemoteFileItem(
                    id = SHARED_WITH_ME_ID,
                    accountId = account.id,
                    name = "與我共用（Shared with me）",
                    remotePath = SHARED_WITH_ME_PATH,
                    isDirectory = true,
                    sizeBytes = 0L,
                    lastModifiedMillis = 0L,
                    mimeType = DRIVE_FOLDER_MIME,
                    streamable = false,
                )
            }
            if (normalized == SHARED_DRIVES_PATH) {
                return@runCatching RemoteFileItem(
                    id = SHARED_DRIVES_ID,
                    accountId = account.id,
                    name = "共用雲端硬碟",
                    remotePath = SHARED_DRIVES_PATH,
                    isDirectory = true,
                    sizeBytes = 0L,
                    lastModifiedMillis = 0L,
                    mimeType = DRIVE_FOLDER_MIME,
                    streamable = false,
                )
            }
            val fileId = resolveFileId(account, credentials, normalized, expectDirectory = false)
            val fields = urlEncode("id,name,mimeType,size,modifiedTime,createdTime,thumbnailLink,shortcutDetails(targetId,targetMimeType)")
            val url = "$apiBaseUrl/files/$fileId?fields=$fields&supportsAllDrives=true"
            val body = executeAuthorizedJsonGet(account, credentials, url)
            val file = json.decodeFromString<DriveFileDto>(body)
            val resolvedId = if (file.mimeType == DRIVE_SHORTCUT_MIME && !file.shortcutDetails?.targetId.isNullOrBlank()) {
                file.shortcutDetails!!.targetId!!
            } else {
                file.id
            }
            val resolvedRawMime = if (file.mimeType == DRIVE_SHORTCUT_MIME) {
                file.shortcutDetails?.targetMimeType ?: file.mimeType
            } else {
                file.mimeType
            }
            val isDir = resolvedRawMime == DRIVE_FOLDER_MIME
            val effectiveMime = if (isDir) DRIVE_FOLDER_MIME else (resolvedRawMime ?: CloudPathUtils.inferMimeType(file.name))
            val modified = file.modifiedTime?.let {
                runCatching { Instant.parse(it).toEpochMilli() }.getOrDefault(0L)
            } ?: 0L
            val created = file.createdTime?.let {
                runCatching { Instant.parse(it).toEpochMilli() }.getOrDefault(0L)
            } ?: 0L
            RemoteFileItem(
                id = resolvedId,
                accountId = account.id,
                name = file.name,
                remotePath = normalized,
                isDirectory = isDir,
                sizeBytes = if (isDir) 0L else (file.size?.toLongOrNull() ?: 0L),
                lastModifiedMillis = modified,
                createdAtMillis = created,
                mimeType = effectiveMime,
                thumbnailUrl = file.thumbnailLink,
                streamable = !isDir && CloudPathUtils.isStreamableMedia(file.name, effectiveMime),
            )
        }
    }

    override suspend fun createDirectory(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = CloudPathUtils.normalizeRemotePath(remotePath)
            val parentPath = CloudPathUtils.parentRemotePath(normalized)
            val folderName = CloudPathUtils.fileNameFromPath(normalized)
            val parentId = resolveFileId(account, credentials, parentPath, expectDirectory = true)
            val payload = """{"name":${jsonString(folderName)},"mimeType":"$DRIVE_FOLDER_MIME","parents":[${jsonString(parentId)}]}"""
            val responseBody = executeWithRefresh(account, credentials) { token ->
                val req = Request.Builder()
                    .url("$apiBaseUrl/files?fields=id&supportsAllDrives=true")
                    .header("Authorization", "Bearer $token")
                    .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                httpClient.newCall(req).execute()
            }.use { resp ->
                if (!resp.isSuccessful) throw IOException("Google Drive mkdir failed (${resp.code}): ${resp.body?.string().orEmpty()}")
                resp.body?.string().orEmpty()
            }
            val created = json.decodeFromString<DriveFileIdDto>(responseBody)
            pathToIdCache[cacheKey(account.id, normalized)] = created.id
            Unit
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
            val fileId = resolveFileId(account, credentials, normalized, expectDirectory = false)
            val payload = """{"name":${jsonString(newName)}}"""
            executeWithRefresh(account, credentials) { token ->
                val req = Request.Builder()
                    .url("$apiBaseUrl/files/$fileId?fields=id,name&supportsAllDrives=true")
                    .header("Authorization", "Bearer $token")
                    .patch(payload.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                httpClient.newCall(req).execute()
            }.use { resp ->
                if (!resp.isSuccessful) throw IOException("Google Drive rename failed (${resp.code}): ${resp.body?.string().orEmpty()}")
            }
            pathToIdCache.remove(cacheKey(account.id, normalized))
            val newPath = CloudPathUtils.joinRemotePath(CloudPathUtils.parentRemotePath(normalized), newName)
            pathToIdCache[cacheKey(account.id, newPath)] = fileId
            Unit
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
            val fileId = resolveFileId(account, credentials, normalized, expectDirectory = isDirectory)
            executeWithRefresh(account, credentials) { token ->
                val req = Request.Builder()
                    .url("$apiBaseUrl/files/$fileId?supportsAllDrives=true")
                    .header("Authorization", "Bearer $token")
                    .delete()
                    .build()
                httpClient.newCall(req).execute()
            }.use { resp ->
                if (!resp.isSuccessful && resp.code != 404) {
                    throw IOException("Google Drive delete failed (${resp.code}): ${resp.body?.string().orEmpty()}")
                }
            }
            pathToIdCache.remove(cacheKey(account.id, normalized))
            Unit
        }
    }

    override suspend fun uploadFile(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        localFile: File,
        remotePath: String,
        onProgress: (uploadedBytes: Long, totalBytes: Long) -> Unit,
    ): Result<RemoteFileItem> = withContext(Dispatchers.IO) {
        runCatching {
            require(localFile.exists() && localFile.isFile) { "Local file not found: ${localFile.absolutePath}" }
            val totalBytes = localFile.length()
            val normalized = CloudPathUtils.normalizeRemotePath(remotePath)
            val parentPath = CloudPathUtils.parentRemotePath(normalized)
            val fileName = CloudPathUtils.fileNameFromPath(normalized)
            val parentId = ensureFolderPath(account, credentials, parentPath)
            val mimeType = CloudPathUtils.inferMimeType(fileName)

            val metadataJson = """{"name":${jsonString(fileName)},"parents":[${jsonString(parentId)}]}"""
            val sessionUri = executeWithRefresh(account, credentials) { token ->
                val req = Request.Builder()
                    .url("$uploadBaseUrl/files?uploadType=resumable&supportsAllDrives=true&fields=id,name,mimeType,size,modifiedTime")
                    .header("Authorization", "Bearer $token")
                    .header("X-Upload-Content-Type", mimeType)
                    .header("X-Upload-Content-Length", totalBytes.toString())
                    .post(metadataJson.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                httpClient.newCall(req).execute()
            }.use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("Google Drive resumable init failed (${resp.code}): ${resp.body?.string().orEmpty()}")
                }
                resp.header("Location") ?: throw IOException("Google Drive missing resumable Location header")
            }

            val uploadedDto: DriveFileDto = if (totalBytes == 0L) {
                executeWithRefresh(account, credentials) { token ->
                    val req = Request.Builder()
                        .url(sessionUri)
                        .header("Authorization", "Bearer $token")
                        .put(ByteArray(0).toRequestBody(mimeType.toMediaType()))
                        .build()
                    httpClient.newCall(req).execute()
                }.use { resp ->
                    if (!resp.isSuccessful) throw IOException("Google Drive upload failed (${resp.code})")
                    json.decodeFromString(resp.body?.string().orEmpty())
                }
            } else {
                uploadInChunks(sessionUri, localFile, totalBytes, mimeType, account, credentials, onProgress)
            }

            pathToIdCache[cacheKey(account.id, normalized)] = uploadedDto.id
            val modified = uploadedDto.modifiedTime?.let {
                runCatching { Instant.parse(it).toEpochMilli() }.getOrDefault(0L)
            } ?: 0L
            val created = uploadedDto.createdTime?.let {
                runCatching { Instant.parse(it).toEpochMilli() }.getOrDefault(0L)
            } ?: 0L
            RemoteFileItem(
                id = uploadedDto.id,
                accountId = account.id,
                name = uploadedDto.name,
                remotePath = normalized,
                isDirectory = false,
                sizeBytes = uploadedDto.size?.toLongOrNull() ?: totalBytes,
                lastModifiedMillis = modified,
                createdAtMillis = created,
                mimeType = uploadedDto.mimeType ?: mimeType,
                streamable = CloudPathUtils.isStreamableMedia(uploadedDto.name, uploadedDto.mimeType ?: mimeType),
            )
        }
    }

    private fun uploadInChunks(
        sessionUri: String,
        localFile: File,
        totalBytes: Long,
        mimeType: String,
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        onProgress: (Long, Long) -> Unit,
    ): DriveFileDto {
        val chunkSize = 2 * 1024 * 1024 // 2 MiB (multiple of 256 KiB required by Drive resumable protocol)
        var offset = 0L
        FileInputStream(localFile).use { fis ->
            val buffer = ByteArray(chunkSize)
            while (offset < totalBytes) {
                var filled = 0
                while (filled < chunkSize && offset + filled < totalBytes) {
                    val read = fis.read(buffer, filled, (chunkSize - filled).coerceAtMost((totalBytes - offset - filled).toInt()))
                    if (read <= 0) break
                    filled += read
                }
                if (filled <= 0) break
                val start = offset
                val end = offset + filled - 1
                val chunkBytes = buffer.copyOf(filled)
                val body = object : RequestBody() {
                    override fun contentType() = mimeType.toMediaType()
                    override fun contentLength() = filled.toLong()
                    override fun writeTo(sink: BufferedSink) {
                        sink.write(chunkBytes, 0, filled)
                    }
                }
                val resp = executeWithRefresh(account, credentials) { token ->
                    val req = Request.Builder()
                        .url(sessionUri)
                        .header("Authorization", "Bearer $token")
                        .header("Content-Range", "bytes $start-$end/$totalBytes")
                        .put(body)
                        .build()
                    httpClient.newCall(req).execute()
                }
                resp.use { r ->
                    offset += filled
                    onProgress(offset, totalBytes)
                    if (r.code == 308) {
                        // Resume incomplete — continue next chunk
                    } else if (r.isSuccessful) {
                        val raw = r.body?.string().orEmpty()
                        return json.decodeFromString(raw)
                    } else {
                        throw IOException("Google Drive chunk upload failed (${r.code}): ${r.body?.string().orEmpty()}")
                    }
                }
            }
        }
        throw IOException("Google Drive resumable upload finished without completion metadata")
    }

    override suspend fun downloadFile(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
        localFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        val transferJob = currentCoroutineContext()[Job]
        var activeCall: okhttp3.Call? = null
        val cancelReg = transferJob?.invokeOnCompletion { runCatching { activeCall?.cancel() } }
        val result = try {
            runCatching {
                if (transferJob?.isActive == false) throw CancellationException("Google Drive download cancelled")
                val fileMeta = stat(account, credentials, remotePath).getOrThrow()
                val fileId = fileMeta.id
                val total = fileMeta.sizeBytes
                val exportTarget = workspaceExportMapping(fileMeta.mimeType)
                val requestUrl = if (exportTarget != null) {
                    "$apiBaseUrl/files/$fileId/export?mimeType=${urlEncode(exportTarget.first)}"
                } else {
                    "$apiBaseUrl/files/$fileId?alt=media&acknowledgeAbuse=true&supportsAllDrives=true"
                }
                localFile.parentFile?.mkdirs()
                executeWithRefresh(account, credentials) { token ->
                    val req = Request.Builder()
                        .url(requestUrl)
                        .header("Authorization", "Bearer $token")
                        .get()
                        .build()
                    httpClient.newCall(req).also { activeCall = it }.execute()
                }.use { resp ->
                    if (!resp.isSuccessful) {
                        val errBody = runCatching { resp.body?.string() }.getOrNull().orEmpty()
                        throw IOException("Google Drive download failed (${resp.code}): $errBody")
                    }
                    val body = resp.body ?: throw IOException("Empty response body")
                    val expected = if (total > 0L) total else body.contentLength()
                    FileOutputStream(localFile).use { fos ->
                        body.byteStream().use { input ->
                            val buf = ByteArray(64 * 1024)
                            var copied = 0L
                            while (true) {
                                if (transferJob?.isActive == false) throw CancellationException("Google Drive download cancelled")
                                val read = input.read(buf)
                                if (read <= 0) break
                                if (transferJob?.isActive == false) throw CancellationException("Google Drive download cancelled")
                                fos.write(buf, 0, read)
                                copied += read
                                onProgress(copied, expected)
                            }
                            fos.flush()
                        }
                    }
                }
                localFile
            }
        } finally {
            cancelReg?.dispose()
        }
        result.exceptionOrNull()?.let { err ->
            if (err is CancellationException) throw err
            if (transferJob?.isActive == false) throw CancellationException("Google Drive download cancelled", err)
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
            val meta = stat(account, credentials, remotePath).getOrThrow()
            val totalSize = meta.sizeBytes
            val end = (endByteInclusive ?: (totalSize - 1L)).coerceAtMost((totalSize - 1L).coerceAtLeast(0L))
            val mime = meta.mimeType ?: CloudPathUtils.inferMimeType(meta.name)
            val resp = executeWithRefresh(account, credentials) { token ->
                val reqBuilder = Request.Builder()
                    .url("$apiBaseUrl/files/${meta.id}?alt=media&acknowledgeAbuse=true&supportsAllDrives=true")
                    .header("Authorization", "Bearer $token")
                if (totalSize > 0L) {
                    reqBuilder.header("Range", "bytes=$startByte-$end")
                }
                httpClient.newCall(reqBuilder.get().build()).execute()
            }
            if (!resp.isSuccessful && resp.code != 206) {
                val err = resp.body?.string().orEmpty()
                resp.close()
                throw IOException("Google Drive range stream failed (${resp.code}): $err")
            }
            val body = resp.body ?: run {
                resp.close()
                throw IOException("Google Drive range stream returned empty body")
            }
            val actualEnd = if (resp.code == 206) end else (totalSize - 1L).coerceAtLeast(0L)
            RemoteRangeStream(
                inputStream = body.byteStream(),
                totalSize = totalSize,
                startByte = if (resp.code == 206) startByte else 0L,
                endByteInclusive = actualEnd,
                contentType = mime,
                onClose = { resp.close() },
            )
        }
    }

    suspend fun exchangeAuthorizationCode(
        accountId: String,
        clientId: String,
        clientSecret: String?,
        authorizationCode: String,
        redirectUri: String,
        codeVerifier: String? = null,
    ): Result<RemoteCredentials> = withContext(Dispatchers.IO) {
        runCatching {
            val formBuilder = FormBody.Builder()
                .add("code", authorizationCode)
                .add("client_id", clientId)
                .add("redirect_uri", redirectUri)
                .add("grant_type", "authorization_code")
            if (!clientSecret.isNullOrBlank()) {
                formBuilder.add("client_secret", clientSecret)
            }
            if (!codeVerifier.isNullOrBlank()) {
                formBuilder.add("code_verifier", codeVerifier)
            }
            val req = Request.Builder()
                .url(oauthTokenUrl)
                .post(formBuilder.build())
                .build()
            val tokenDto = httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IOException("OAuth token exchange failed (${resp.code}): $raw")
                json.decodeFromString<OAuthTokenResponse>(raw)
            }
            val creds = RemoteCredentials(
                accessToken = tokenDto.accessToken,
                refreshToken = tokenDto.refreshToken,
                password = clientSecret?.takeIf { it.isNotBlank() },
            )
            credentialStore.save(accountId, creds)
            creds
        }
    }

    private fun fetchSharedDrives(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
    ): List<DriveSharedDriveDto> {
        val drives = mutableListOf<DriveSharedDriveDto>()
        var pageToken: String? = null
        var pages = 0
        do {
            val tokenParam = pageToken?.let { "&pageToken=${urlEncode(it)}" }.orEmpty()
            val url = "$apiBaseUrl/drives?pageSize=100&fields=${urlEncode("nextPageToken,drives(id,name)")}$tokenParam"
            val body = executeAuthorizedJsonGet(account, credentials, url)
            val resp = json.decodeFromString<DriveSharedDriveListResponse>(body)
            drives += resp.drives
            pageToken = resp.nextPageToken?.takeIf { it.isNotBlank() }
            pages++
        } while (pageToken != null && pages < 5)
        return drives.sortedBy { it.name.lowercase() }
    }

    private fun executeAuthorizedJsonGet(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        url: String,
    ): String {
        return executeWithRefresh(account, credentials) { token ->
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            httpClient.newCall(req).execute()
        }.use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("Google Drive API error (${resp.code}): $raw")
            raw
        }
    }

    private fun executeWithRefresh(
        account: RemoteAccount,
        fallbackCredentials: RemoteCredentials?,
        callBlock: (accessToken: String) -> Response,
    ): Response {
        val storedCreds = credentialStore.get(account.id) ?: fallbackCredentials
        val currentToken = storedCreds?.accessToken?.takeIf { it.isNotBlank() }
        val refreshToken = storedCreds?.refreshToken?.takeIf { it.isNotBlank() }
        val clientId = account.customClientId?.takeIf { it.isNotBlank() }

        if (currentToken == null) {
            if (refreshToken != null && clientId != null) {
                val refreshed = refreshAccessToken(account.id, clientId, storedCreds.password, refreshToken, storedCreds)
                return callBlock(refreshed)
            }
            throw IOException("Google Drive OAuth access token missing for account ${account.displayName}")
        }

        val firstResponse = callBlock(currentToken)
        if (firstResponse.code != 401) return firstResponse

        if (refreshToken == null || clientId == null) {
            return firstResponse
        }

        firstResponse.close()
        val refreshed = refreshAccessToken(account.id, clientId, storedCreds.password, refreshToken, storedCreds)
        return callBlock(refreshed)
    }

    private fun refreshAccessToken(
        accountId: String,
        clientId: String,
        clientSecret: String?,
        refreshToken: String,
        fallbackCredentials: RemoteCredentials? = null,
    ): String {
        val formBuilder = FormBody.Builder()
            .add("client_id", clientId)
            .add("refresh_token", refreshToken)
            .add("grant_type", "refresh_token")
        if (!clientSecret.isNullOrBlank()) {
            formBuilder.add("client_secret", clientSecret)
        }
        val req = Request.Builder()
            .url(oauthTokenUrl)
            .post(formBuilder.build())
            .build()
        val dto = httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("OAuth token refresh failed (${resp.code}): $raw")
            json.decodeFromString<OAuthTokenResponse>(raw)
        }
        val existing = credentialStore.get(accountId) ?: fallbackCredentials ?: RemoteCredentials()
        credentialStore.save(
            accountId,
            existing.copy(
                accessToken = dto.accessToken,
                refreshToken = dto.refreshToken ?: existing.refreshToken ?: refreshToken,
                password = existing.password ?: clientSecret?.takeIf { it.isNotBlank() },
            ),
        )
        return dto.accessToken
    }

    private fun ensureFolderPath(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        folderPath: String,
    ): String {
        val normalized = CloudPathUtils.normalizeRemotePath(folderPath)
        if (normalized == "/") return resolveRootId(account, credentials)
        pathToIdCache[cacheKey(account.id, normalized)]?.let { return it }

        val segments = CloudPathUtils.pathSegments(normalized)
        val prefixResolved = resolveVirtualPrefix(account, credentials, segments, expectDirectory = true)
        var currentId = prefixResolved.parentId
        var builtPath = prefixResolved.builtPath
        for (index in prefixResolved.startIndex until segments.size) {
            val segment = segments[index]
            builtPath = "$builtPath/$segment"
            val cached = pathToIdCache[cacheKey(account.id, builtPath)]
            if (cached != null) {
                currentId = cached
                continue
            }
            val found = findChildByName(account, credentials, currentId, segment, onlyFolders = true)
            currentId = if (found != null) {
                found
            } else {
                val payload = """{"name":${jsonString(segment)},"mimeType":"$DRIVE_FOLDER_MIME","parents":[${jsonString(currentId)}]}"""
                val created = executeWithRefresh(account, credentials) { token ->
                    val req = Request.Builder()
                        .url("$apiBaseUrl/files?fields=id&supportsAllDrives=true")
                        .header("Authorization", "Bearer $token")
                        .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                        .build()
                    httpClient.newCall(req).execute()
                }.use { resp ->
                    if (!resp.isSuccessful) throw IOException("Failed creating Drive folder $segment (${resp.code})")
                    json.decodeFromString<DriveFileIdDto>(resp.body?.string().orEmpty())
                }
                created.id
            }
            pathToIdCache[cacheKey(account.id, builtPath)] = currentId
        }
        return currentId
    }

    internal fun resolveFileId(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
        expectDirectory: Boolean,
    ): String {
        val trimmedRaw = remotePath.trim()
        if (trimmedRaw.startsWith("driveId://", ignoreCase = true) ||
            trimmedRaw.startsWith("/driveId:/", ignoreCase = true)
        ) {
            val clean = extractDriveIdPrefix(trimmedRaw)
            val slashIdx = clean.indexOf('/')
            if (slashIdx < 0) return clean
            val baseId = clean.substring(0, slashIdx)
            val subSegments = CloudPathUtils.pathSegments(clean.substring(slashIdx))
            var cur = baseId
            for ((idx, seg) in subSegments.withIndex()) {
                val isLast = idx == subSegments.lastIndex
                cur = findChildByName(account, credentials, cur, seg, onlyFolders = if (isLast) expectDirectory else true)
                    ?: throw IOException("Google Drive path not found: $remotePath")
            }
            return cur
        }

        val normalized = CloudPathUtils.normalizeRemotePath(remotePath)
        if (normalized == "/") return resolveRootId(account, credentials)
        if (normalized == SHARED_WITH_ME_PATH) return SHARED_WITH_ME_ID
        if (normalized == SHARED_DRIVES_PATH) return SHARED_DRIVES_ID

        pathToIdCache[cacheKey(account.id, normalized)]?.let { return it }

        val segments = CloudPathUtils.pathSegments(normalized)
        val prefixResolved = resolveVirtualPrefix(account, credentials, segments, expectDirectory)
        var currentId = prefixResolved.parentId
        var builtPath = prefixResolved.builtPath

        for (index in prefixResolved.startIndex until segments.size) {
            val segment = segments[index]
            builtPath = "$builtPath/$segment"
            val isLast = index == segments.lastIndex
            val cached = pathToIdCache[cacheKey(account.id, builtPath)]
            if (cached != null) {
                currentId = cached
                continue
            }
            val childId = findChildByName(
                account = account,
                credentials = credentials,
                parentId = currentId,
                name = segment,
                onlyFolders = if (isLast) expectDirectory else true,
            ) ?: throw IOException("Google Drive path not found: $normalized")
            pathToIdCache[cacheKey(account.id, builtPath)] = childId
            currentId = childId
        }
        return currentId
    }

    private data class VirtualPrefixResolution(
        val parentId: String,
        val builtPath: String,
        val startIndex: Int,
    )

    private fun resolveVirtualPrefix(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        segments: List<String>,
        expectDirectory: Boolean,
    ): VirtualPrefixResolution {
        val first = segments.firstOrNull()
        if (first == SHARED_WITH_ME_SEGMENT) {
            return VirtualPrefixResolution(
                parentId = SHARED_WITH_ME_ID,
                builtPath = SHARED_WITH_ME_PATH,
                startIndex = 1,
            )
        }
        if (first == SHARED_DRIVES_SEGMENT) {
            if (segments.size < 2) {
                return VirtualPrefixResolution(
                    parentId = SHARED_DRIVES_ID,
                    builtPath = SHARED_DRIVES_PATH,
                    startIndex = 1,
                )
            }
            val driveName = segments[1]
            val drivePath = "$SHARED_DRIVES_PATH/$driveName"
            val cachedDriveId = pathToIdCache[cacheKey(account.id, drivePath)]
            val driveId = cachedDriveId ?: fetchSharedDrives(account, credentials)
                .firstOrNull { it.name == driveName }?.id
                ?.also { pathToIdCache[cacheKey(account.id, drivePath)] = it }
                ?: throw IOException("Google Shared Drive not found: $driveName")
            return VirtualPrefixResolution(
                parentId = driveId,
                builtPath = drivePath,
                startIndex = 2,
            )
        }
        return VirtualPrefixResolution(
            parentId = resolveRootId(account, credentials),
            builtPath = "",
            startIndex = 0,
        )
    }

    private fun findChildByName(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        parentId: String,
        name: String,
        onlyFolders: Boolean,
    ): String? {
        if (parentId == SHARED_DRIVES_ID) {
            return fetchSharedDrives(account, credentials).firstOrNull { it.name == name }?.id
        }
        val typeClause = if (onlyFolders) {
            " and (mimeType = '$DRIVE_FOLDER_MIME' or mimeType = '$DRIVE_SHORTCUT_MIME')"
        } else {
            ""
        }
        val q = if (parentId == SHARED_WITH_ME_ID) {
            "sharedWithMe = true and name = '${escapeDriveQuery(name)}' and trashed = false$typeClause"
        } else {
            "'${escapeDriveQuery(parentId)}' in parents and name = '${escapeDriveQuery(name)}' and trashed = false$typeClause"
        }
        val corporaParam = if (parentId == SHARED_WITH_ME_ID) "" else "&corpora=allDrives"
        val fields = urlEncode("files(id,name,mimeType,shortcutDetails(targetId,targetMimeType))")
        val url = "$apiBaseUrl/files?q=${urlEncode(q)}&fields=$fields&pageSize=10" +
            "&supportsAllDrives=true&includeItemsFromAllDrives=true$corporaParam"
        val body = executeAuthorizedJsonGet(account, credentials, url)
        val candidates = json.decodeFromString<DriveFileListResponse>(body).files
        val filtered = if (onlyFolders) {
            candidates.filter { file ->
                val effectiveMime = if (file.mimeType == DRIVE_SHORTCUT_MIME) {
                    file.shortcutDetails?.targetMimeType
                } else {
                    file.mimeType
                }
                effectiveMime == DRIVE_FOLDER_MIME
            }
        } else {
            candidates
        }
        val match = filtered.firstOrNull() ?: return null
        return if (match.mimeType == DRIVE_SHORTCUT_MIME && !match.shortcutDetails?.targetId.isNullOrBlank()) {
            match.shortcutDetails!!.targetId!!
        } else {
            match.id
        }
    }

    private fun isDefaultRoot(account: RemoteAccount): Boolean =
        extractDriveRootIdOrNull(account.rootPath) == "root"

    private fun resolveRootId(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
    ): String {
        val direct = extractDriveRootIdOrNull(account.rootPath)
        if (direct != null) return direct

        // User entered a My Drive folder path like "/Movies/4K"
        val normalizedRoot = CloudPathUtils.normalizeRemotePath(account.rootPath)
        val rootCacheKey = cacheKey(account.id, "__root__|$normalizedRoot")
        pathToIdCache[rootCacheKey]?.let { return it }

        var cur = "root"
        for (seg in CloudPathUtils.pathSegments(normalizedRoot)) {
            cur = findChildByName(account, credentials, cur, seg, onlyFolders = true)
                ?: throw IOException("Google Drive rootPath not found: $normalizedRoot")
        }
        pathToIdCache[rootCacheKey] = cur
        return cur
    }

    private fun cacheKey(accountId: String, path: String): String = "$accountId|$path"

    private fun escapeDriveQuery(value: String): String = value.replace("\\", "\\\\").replace("'", "\\'")

    private fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun jsonString(value: String): String =
        kotlinx.serialization.json.JsonPrimitive(value).toString()

    @Serializable
    private data class DriveAboutResponse(
        val storageQuota: DriveStorageQuotaDto? = null,
    )

    @Serializable
    private data class DriveStorageQuotaDto(
        val limit: String? = null,
        val usage: String? = null,
    )

    @Serializable
    private data class DriveFileListResponse(
        val files: List<DriveFileDto> = emptyList(),
        val nextPageToken: String? = null,
    )

    @Serializable
    private data class DriveSharedDriveListResponse(
        val drives: List<DriveSharedDriveDto> = emptyList(),
        val nextPageToken: String? = null,
    )

    @Serializable
    private data class DriveSharedDriveDto(
        val id: String,
        val name: String = "",
    )

    @Serializable
    private data class DriveFileIdDto(
        val id: String,
    )

    @Serializable
    private data class DriveShortcutDetailsDto(
        val targetId: String? = null,
        val targetMimeType: String? = null,
    )

    @Serializable
    private data class DriveFileDto(
        val id: String,
        val name: String = "",
        val mimeType: String? = null,
        val size: String? = null,
        val modifiedTime: String? = null,
        val createdTime: String? = null,
        val thumbnailLink: String? = null,
        val shortcutDetails: DriveShortcutDetailsDto? = null,
    )

    @Serializable
    private data class OAuthTokenResponse(
        @SerialName("access_token") val accessToken: String,
        @SerialName("refresh_token") val refreshToken: String? = null,
        @SerialName("expires_in") val expiresIn: Long? = null,
        @SerialName("token_type") val tokenType: String? = null,
    )

    companion object {
        const val DEFAULT_API_BASE_URL = "https://www.googleapis.com/drive/v3"
        const val DEFAULT_UPLOAD_BASE_URL = "https://www.googleapis.com/upload/drive/v3"
        const val DEFAULT_OAUTH_TOKEN_URL = "https://oauth2.googleapis.com/token"
        private const val DRIVE_FOLDER_MIME = "application/vnd.google-apps.folder"
        private const val DRIVE_SHORTCUT_MIME = "application/vnd.google-apps.shortcut"
        private const val SHARED_WITH_ME_SEGMENT = "與我共用"
        private const val SHARED_WITH_ME_PATH = "/與我共用"
        private const val SHARED_WITH_ME_ID = "__shared_with_me__"
        private const val SHARED_DRIVES_SEGMENT = "共用雲端硬碟"
        private const val SHARED_DRIVES_PATH = "/共用雲端硬碟"
        private const val SHARED_DRIVES_ID = "__shared_drives__"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun normalizeDriveRootPath(rawRootPath: String): String {
            val trimmed = rawRootPath.trim()
            if (trimmed.isEmpty() || trimmed == "/") return "/"
            if (trimmed.startsWith("driveId://", ignoreCase = true) ||
                trimmed.startsWith("/driveId:/", ignoreCase = true) ||
                trimmed.startsWith("driveId:/", ignoreCase = true)
            ) {
                val id = extractDriveIdPrefix(trimmed)
                return if (id.isEmpty()) "/" else "driveId://$id"
            }
            return CloudPathUtils.normalizeRemotePath(trimmed)
        }

        internal fun extractDriveRootIdOrNull(rawRootPath: String): String? {
            val trimmed = rawRootPath.trim()
            if (trimmed.isEmpty() || trimmed == "/") return "root"
            if (trimmed.startsWith("driveId://", ignoreCase = true) ||
                trimmed.startsWith("/driveId:/", ignoreCase = true) ||
                trimmed.startsWith("driveId:/", ignoreCase = true)
            ) {
                return extractDriveIdPrefix(trimmed).trim('/').ifEmpty { "root" }
            }
            if (!trimmed.startsWith("/")) {
                return trimmed.trim('/').ifEmpty { "root" }
            }
            return null
        }

        private fun extractDriveIdPrefix(raw: String): String = when {
            raw.startsWith("driveId://", ignoreCase = true) -> raw.substring("driveId://".length).trim('/')
            raw.startsWith("/driveId:/", ignoreCase = true) -> raw.substring("/driveId:/".length).trim('/')
            raw.startsWith("driveId:/", ignoreCase = true) -> raw.substring("driveId:/".length).trim('/')
            else -> raw.trim('/')
        }

        fun workspaceExportMapping(mimeType: String?): Pair<String, String>? = when (mimeType) {
            "application/vnd.google-apps.document" ->
                "application/pdf" to "pdf"
            "application/vnd.google-apps.spreadsheet" ->
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx"
            "application/vnd.google-apps.presentation" ->
                "application/pdf" to "pdf"
            "application/vnd.google-apps.drawing" ->
                "image/png" to "png"
            else -> null
        }

        fun generatePkceCodeVerifier(): String {
            val bytes = ByteArray(32)
            SecureRandom().nextBytes(bytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }

        fun generateOAuthState(): String {
            val bytes = ByteArray(24)
            SecureRandom().nextBytes(bytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }

        fun computePkceCodeChallenge(verifier: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        }

        fun buildOAuthAuthorizeUrl(
            clientId: String,
            redirectUri: String = "com.flowbox.app:/oauth2redirect",
            codeChallenge: String? = null,
            state: String? = null,
        ): String {
            val encodedScope = URLEncoder.encode("https://www.googleapis.com/auth/drive", "UTF-8")
            val encodedRedirect = URLEncoder.encode(redirectUri, "UTF-8")
            val encodedClientId = URLEncoder.encode(clientId.trim(), "UTF-8")
            val pkceParam = codeChallenge?.let {
                "&code_challenge=${URLEncoder.encode(it, "UTF-8")}&code_challenge_method=S256"
            }.orEmpty()
            val stateParam = state?.let {
                "&state=${URLEncoder.encode(it, "UTF-8")}"
            }.orEmpty()
            return "https://accounts.google.com/o/oauth2/v2/auth" +
                "?client_id=$encodedClientId" +
                "&redirect_uri=$encodedRedirect" +
                "&response_type=code" +
                "&scope=$encodedScope" +
                "&access_type=offline" +
                "&prompt=consent" +
                pkceParam +
                stateParam
        }
    }
}
