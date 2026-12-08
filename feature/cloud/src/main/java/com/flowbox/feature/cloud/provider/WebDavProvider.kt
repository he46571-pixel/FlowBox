package com.flowbox.feature.cloud.provider

import com.flowbox.core.data.RemoteCredentials
import com.flowbox.core.data.security.SecureCredentialStore
import com.flowbox.core.model.RemoteAccount
import com.flowbox.core.model.RemoteFileItem
import com.flowbox.core.model.RemoteProtocol
import com.thegrizzlylabs.sardineandroid.DavResource
import com.thegrizzlylabs.sardineandroid.impl.OkHttpSardine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.BufferedSink
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLongArray

class WebDavProvider(
    private val credentialStore: SecureCredentialStore,
    baseHttpClient: OkHttpClient = LanSecurityPolicy.createWebDavBaseHttpClient(),
) : RemoteStorageProvider {

    override val protocol: RemoteProtocol = RemoteProtocol.WEBDAV

    private val davHrefSanitizerInterceptor = Interceptor { chain ->
        val req = chain.request()
        val resp = chain.proceed(req)
        val shouldSanitize = resp.code == 207 ||
            req.method.equals("PROPFIND", ignoreCase = true)
        if (!shouldSanitize) return@Interceptor resp
        val body = resp.body ?: return@Interceptor resp
        val contentType = body.contentType()
        val subtype = contentType?.subtype?.lowercase(Locale.ROOT).orEmpty()
        if (contentType != null && !subtype.contains("xml") && contentType.type != "text") {
            return@Interceptor resp
        }
        val raw = body.string()
        val sanitized = sanitizeMultiStatusXmlHrefs(raw)
        resp.newBuilder()
            .removeHeader("Content-Length")
            .body(sanitized.toResponseBody(contentType))
            .build()
    }

    private val strictHttpClient: OkHttpClient =
        LanSecurityPolicy.createStrictScopedClient(baseHttpClient)
            .newBuilder()
            .apply { interceptors().add(0, davHrefSanitizerInterceptor) }
            .build()

    private val lanHttpClient: OkHttpClient =
        LanSecurityPolicy.createLanScopedClient(baseHttpClient)
            .newBuilder()
            .apply { interceptors().add(0, davHrefSanitizerInterceptor) }
            .build()

    private fun clientForUrl(url: String): OkHttpClient =
        if (LanSecurityPolicy.isPrivateLanUrl(url)) lanHttpClient else strictHttpClient

    override suspend fun testConnection(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
    ): Result<StorageQuota?> = withContext(Dispatchers.IO) {
        runCatching {
            val rootUrl = buildRemoteUrl(account, "/", isDirectory = true)
            val sardine = createClient(account, credentials, rootUrl)
            try {
                sardine.list(rootUrl, 1)
            } catch (err: Exception) {
                val msg = err.message.orEmpty()
                if (msg.contains("401")) throw err
                // Some WebDAV servers (e.g. fnOS/Nginx variations) disallow Depth:1 on root or redirect; retry Depth:0
                sardine.list(rootUrl, 0)
            }
            runCatching {
                val quota = sardine.getQuota(rootUrl)
                parseSafeQuota(quota.quotaUsedBytes, quota.quotaAvailableBytes, allowNullIfZero = true)
            }.getOrNull()
        }
    }

    override suspend fun fetchQuota(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
    ): Result<StorageQuota> = withContext(Dispatchers.IO) {
        runCatching {
            val rootUrl = buildRemoteUrl(account, "/", isDirectory = true)
            val sardine = createClient(account, credentials, rootUrl)
            val quota = sardine.getQuota(rootUrl)
            parseSafeQuota(quota.quotaUsedBytes, quota.quotaAvailableBytes, allowNullIfZero = false)
                ?: StorageQuota(totalBytes = 0L, freeBytes = 0L, usedBytes = 0L)
        }
    }

    override suspend fun listFiles(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
    ): Result<List<RemoteFileItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedDir = CloudPathUtils.normalizeRemotePath(remotePath)
            val targetUrl = buildRemoteUrl(account, normalizedDir, isDirectory = true)
            val sardine = createClient(account, credentials, targetUrl)
            val targetUriPath = normalizeUriPath(URI(targetUrl).path)
            val resources = sardine.list(targetUrl, 1)
            resources
                .filter { res ->
                    val rawName = res.name?.trim().orEmpty()
                    if (rawName == "." || rawName == "..") return@filter false
                    val resUriPath = normalizeUriPath(res.path)
                    if (resUriPath == targetUriPath || resUriPath == "/") return@filter false
                    if (targetUriPath != "/" && targetUriPath.startsWith("$resUriPath/")) return@filter false
                    true
                }
                .map { res ->
                    toRemoteFileItem(account, normalizedDir, res)
                }
                .filter { item ->
                    item.remotePath != normalizedDir &&
                        !(item.isDirectory && normalizedDir != "/" && normalizedDir.startsWith("${item.remotePath}/"))
                }
                .distinctBy { it.remotePath }
                .sortedWith(compareByDescending<RemoteFileItem> { it.isDirectory }.thenBy { it.name.lowercase(Locale.ROOT) })
        }
    }

    override suspend fun stat(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
    ): Result<RemoteFileItem> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = CloudPathUtils.normalizeRemotePath(remotePath)
            val looksLikeDirectory = normalized == "/" || remotePath.trimEnd().endsWith("/")
            val primaryUrl = buildRemoteUrl(account, normalized, isDirectory = looksLikeDirectory)
            val sardine = createClient(account, credentials, primaryUrl)
            var res = runCatching { sardine.list(primaryUrl, 0).firstOrNull() }.getOrNull()
            if (res == null && !looksLikeDirectory) {
                val dirUrl = buildRemoteUrl(account, normalized, isDirectory = true)
                res = runCatching { sardine.list(dirUrl, 0).firstOrNull() }.getOrNull()
            }
            val found = res ?: throw IOException("WebDAV resource not found: $normalized")
            val parent = CloudPathUtils.parentRemotePath(normalized)
            toRemoteFileItem(account, parent, found, explicitRemotePath = normalized)
        }
    }

    override suspend fun createDirectory(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = CloudPathUtils.normalizeRemotePath(remotePath)
            val rootUrl = buildRemoteUrl(account, "/", isDirectory = true)
            val sardine = createClient(account, credentials, rootUrl)
            ensureDirectories(sardine, account, normalized)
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
            val parent = CloudPathUtils.parentRemotePath(normalized)
            val targetPath = CloudPathUtils.joinRemotePath(parent, newName)
            val srcUrl = buildRemoteUrl(account, normalized, isDirectory = false)
            val dstUrl = buildRemoteUrl(account, targetPath, isDirectory = false)
            val sardine = createClient(account, credentials, srcUrl)
            runCatching {
                sardine.move(srcUrl, dstUrl)
            }.getOrElse { firstErr ->
                val srcDirUrl = buildRemoteUrl(account, normalized, isDirectory = true)
                val dstDirUrl = buildRemoteUrl(account, targetPath, isDirectory = true)
                runCatching { sardine.move(srcDirUrl, dstDirUrl) }.getOrElse { throw firstErr }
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
            val url = buildRemoteUrl(account, normalized, isDirectory = isDirectory)
            val sardine = createClient(account, credentials, url)
            sardine.delete(url)
        }
    }

    override suspend fun uploadFile(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        localFile: File,
        remotePath: String,
        onProgress: (uploadedBytes: Long, totalBytes: Long) -> Unit,
    ): Result<RemoteFileItem> = withContext(Dispatchers.IO) {
        val result = runCatching {
            currentCoroutineContext().ensureActive()
            require(localFile.exists() && localFile.isFile) { "找不到本機檔案：${localFile.absolutePath}" }
            val normalized = CloudPathUtils.normalizeRemotePath(remotePath)
            val fileUrl = buildRemoteUrl(account, normalized, isDirectory = false)
            val parentPath = CloudPathUtils.parentRemotePath(normalized)
            if (parentPath != "/") {
                val sardine = createClient(account, credentials, fileUrl)
                ensureDirectories(sardine, account, parentPath)
            }
            val totalBytes = localFile.length()
            val mimeType = CloudPathUtils.inferMimeType(localFile.name)
            val uploadCtx = currentCoroutineContext()
            val uploadClient = buildConfiguredHttpClient(
                account = account,
                fallbackCredentials = credentials,
                targetUrl = fileUrl,
                forLargeUpload = true,
            )
            onProgress(0L, totalBytes)

            val requestBody = object : RequestBody() {
                override fun contentType(): MediaType? = mimeType.toMediaTypeOrNull()

                override fun contentLength(): Long = totalBytes

                override fun isOneShot(): Boolean = false

                override fun writeTo(sink: BufferedSink) {
                    val buf = ByteArray(64 * 1024)
                    var uploaded = 0L
                    var lastReportedBytes = 0L
                    var lastReportedAt = 0L
                    FileInputStream(localFile).use { input ->
                        while (true) {
                            if (!uploadCtx.isActive) {
                                throw CancellationException("WebDAV upload cancelled")
                            }
                            val read = input.read(buf)
                            if (read <= 0) break
                            if (!uploadCtx.isActive) {
                                throw CancellationException("WebDAV upload cancelled")
                            }
                            sink.write(buf, 0, read)
                            uploaded += read
                            val now = System.currentTimeMillis()
                            if (uploaded >= totalBytes ||
                                uploaded - lastReportedBytes >= 128L * 1024L ||
                                now - lastReportedAt >= 150L
                            ) {
                                lastReportedBytes = uploaded
                                lastReportedAt = now
                                onProgress(uploaded, totalBytes)
                            }
                        }
                    }
                    sink.flush()
                }
            }

            val req = Request.Builder()
                .url(fileUrl)
                .put(requestBody)
                .build()
            val call = uploadClient.newCall(req)
            val cancelReg = uploadCtx[Job]?.invokeOnCompletion { call.cancel() }
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val snippet = runCatching {
                            resp.body?.string()?.replace(Regex("<[^>]+>"), " ")
                                ?.replace(Regex("\\s+"), " ")
                                ?.trim()
                                ?.take(160)
                                .orEmpty()
                        }.getOrDefault("")
                        throw IOException(
                            formatWebDavUploadError(
                                code = resp.code,
                                httpMessage = resp.message,
                                fileUrl = fileUrl,
                                remotePath = normalized,
                                bodySnippet = snippet,
                            ),
                        )
                    }
                }
            } finally {
                cancelReg?.dispose()
            }

            onProgress(totalBytes, totalBytes)
            val statItem = stat(account, credentials, normalized).getOrNull()
            if (statItem != null && (statItem.sizeBytes > 0L || totalBytes == 0L)) {
                statItem
            } else {
                val headLen = probeContentLengthViaHead(uploadClient, fileUrl)
                RemoteFileItem(
                    id = normalized,
                    accountId = account.id,
                    name = CloudPathUtils.fileNameFromPath(normalized),
                    remotePath = normalized,
                    isDirectory = false,
                    sizeBytes = if (headLen > 0L) headLen else totalBytes,
                    lastModifiedMillis = System.currentTimeMillis(),
                    mimeType = mimeType,
                    streamable = CloudPathUtils.isStreamableMedia(normalized, mimeType),
                )
            }
        }
        result.exceptionOrNull()?.let { err ->
            if (err is CancellationException) throw err
        }
        result
    }

    private fun probeContentLengthViaHead(client: OkHttpClient, url: String): Long = runCatching {
        client.newCall(Request.Builder().url(url).head().build()).execute().use { resp ->
            if (resp.isSuccessful) {
                resp.header("Content-Length")?.toLongOrNull() ?: -1L
            } else {
                -1L
            }
        }
    }.getOrDefault(-1L)

    private fun formatWebDavUploadError(
        code: Int,
        httpMessage: String,
        fileUrl: String,
        remotePath: String,
        bodySnippet: String,
    ): String {
        val hint = when (code) {
            401 -> "帳號密碼驗證失敗或逾時"
            403 -> "權限不足，若為 Synology/NAS 請勿直接上傳到根目錄 /，請先進入共用資料夾"
            405 -> "不允許在此路徑建立檔案，請選擇可寫入的子資料夾"
            404, 409 -> "目標遠端資料夾不存在或路徑無效（$remotePath）"
            413 -> if (bodySnippet.contains("cloudflare", ignoreCase = true)) {
                "Cloudflare 代理 100MB 限制：單筆請求被 Cloudflare 攔截，請改用區網 IP 或關閉代理的直連網域"
            } else {
                "檔案超過伺服器允許的上傳大小上限"
            }
            507 -> "遠端空間剩餘容量不足"
            else -> httpMessage.ifBlank { "遠端伺服器拒絕請求" }
        }
        val extra = bodySnippet.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
        return "HTTP $code：$hint$extra ($fileUrl)"
    }

    override suspend fun downloadFile(
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
        localFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        val result = runCatching {
            currentCoroutineContext().ensureActive()
            val normalized = CloudPathUtils.normalizeRemotePath(remotePath)
            val url = buildRemoteUrl(account, normalized, isDirectory = false)
            val authHeader = buildBasicAuthHeader(account, credentials)
            localFile.parentFile?.mkdirs()

            val probe = probeDownloadCapabilities(url, authHeader)
            currentCoroutineContext().ensureActive()
            val total = probe.contentLength
            if (probe.acceptsRanges && total >= WEBDAV_MULTIPART_MIN_BYTES) {
                val multiAttempt = runCatching {
                    downloadSegmented(url, authHeader, total, localFile, onProgress)
                }
                multiAttempt.exceptionOrNull()?.let { err ->
                    if (err is CancellationException || !currentCoroutineContext().isActive) {
                        throw (err as? CancellationException) ?: CancellationException("WebDAV download cancelled", err)
                    }
                }
                if (multiAttempt.isSuccess) {
                    return@runCatching localFile
                }
            }

            downloadSingleStream(url, authHeader, total, localFile, onProgress)
            localFile
        }
        result.exceptionOrNull()?.let { err ->
            if (err is CancellationException) throw err
        }
        result
    }

    private data class WebDavProbe(
        val contentLength: Long,
        val acceptsRanges: Boolean,
    )

    private fun probeDownloadCapabilities(url: String, authHeader: String?): WebDavProbe {
        val client = clientForUrl(url)
        val headReq = Request.Builder().url(url).head().apply {
            if (!authHeader.isNullOrBlank()) header("Authorization", authHeader)
        }.build()
        runCatching {
            client.newCall(headReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    val acceptsRanges = resp.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) == true
                    if (len > 0L) return WebDavProbe(len, acceptsRanges)
                }
            }
        }
        val rangeReq = Request.Builder().url(url).get().header("Range", "bytes=0-0").apply {
            if (!authHeader.isNullOrBlank()) header("Authorization", authHeader)
        }.build()
        runCatching {
            client.newCall(rangeReq).execute().use { resp ->
                val contentRange = resp.header("Content-Range")
                val totalFromRange = contentRange?.substringAfterLast('/')?.toLongOrNull() ?: -1L
                if (resp.code == 206 && totalFromRange > 0L) {
                    return WebDavProbe(totalFromRange, true)
                }
                val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                return WebDavProbe(len, false)
            }
        }
        return WebDavProbe(-1L, false)
    }

    private suspend fun downloadSegmented(
        url: String,
        authHeader: String?,
        totalBytes: Long,
        localFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ) = coroutineScope {
        val client = clientForUrl(url)
        val threads = WEBDAV_DOWNLOAD_THREADS
        val chunkSize = totalBytes / threads
        val segments = (0 until threads).map { i ->
            val start = i * chunkSize
            val end = if (i == threads - 1) totalBytes - 1L else ((i + 1) * chunkSize - 1L)
            start to end
        }
        RandomAccessFile(localFile, "rw").use { raf ->
            raf.setLength(totalBytes)
        }
        val donePerSeg = AtomicLongArray(segments.size)
        var lastEmitMs = 0L

        val jobs = segments.mapIndexed { idx, (start, end) ->
            async(Dispatchers.IO) {
                currentCoroutineContext().ensureActive()
                val req = Request.Builder().url(url).get()
                    .header("Range", "bytes=$start-$end")
                    .apply {
                        if (!authHeader.isNullOrBlank()) header("Authorization", authHeader)
                    }.build()
                val call = client.newCall(req)
                val cancelReg = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
                try {
                    call.execute().use { resp ->
                        if (resp.code != 206 && !resp.isSuccessful) {
                            throw IOException("WebDAV segment HTTP ${resp.code}")
                        }
                        val body = resp.body ?: throw IOException("Empty WebDAV segment body")
                        RandomAccessFile(localFile, "rw").use { raf ->
                            raf.seek(start)
                            body.byteStream().use { input ->
                                val buf = ByteArray(64 * 1024)
                                var segDone = 0L
                                val expectedSeg = end - start + 1L
                                while (segDone < expectedSeg) {
                                    currentCoroutineContext().ensureActive()
                                    val read = input.read(buf, 0, minOf(buf.size.toLong(), expectedSeg - segDone).toInt())
                                    if (read <= 0) break
                                    currentCoroutineContext().ensureActive()
                                    raf.write(buf, 0, read)
                                    segDone += read
                                    donePerSeg.set(idx, segDone)
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmitMs >= 300L) {
                                        lastEmitMs = now
                                        var totalDone = 0L
                                        for (j in 0 until donePerSeg.length()) totalDone += donePerSeg.get(j)
                                        onProgress(totalDone, totalBytes)
                                    }
                                }
                                if (segDone != expectedSeg) {
                                    currentCoroutineContext().ensureActive()
                                    throw IOException("WebDAV segment truncated ($segDone / $expectedSeg)")
                                }
                            }
                        }
                    }
                } finally {
                    cancelReg?.dispose()
                }
            }
        }
        jobs.awaitAll()
        onProgress(totalBytes, totalBytes)
    }

    private suspend fun downloadSingleStream(
        url: String,
        authHeader: String?,
        probedTotal: Long,
        localFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ) {
        currentCoroutineContext().ensureActive()
        val client = clientForUrl(url)
        val req = Request.Builder().url(url).get().apply {
            if (!authHeader.isNullOrBlank()) header("Authorization", authHeader)
        }.build()
        val call = client.newCall(req)
        val cancelReg = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("WebDAV download failed (HTTP ${resp.code}): ${resp.message}")
                }
                val body = resp.body ?: throw IOException("Empty WebDAV response body")
                val bodyLen = body.contentLength()
                val total = when {
                    bodyLen > 0L -> bodyLen
                    probedTotal > 0L -> probedTotal
                    else -> -1L
                }
                onProgress(0L, total)
                FileOutputStream(localFile).use { fos ->
                    body.byteStream().use { input ->
                        val buf = ByteArray(64 * 1024)
                        var copied = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buf)
                            if (read <= 0) break
                            currentCoroutineContext().ensureActive()
                            fos.write(buf, 0, read)
                            copied += read
                            onProgress(copied, total)
                        }
                        fos.flush()
                    }
                }
                onProgress(localFile.length(), if (total > 0L) total else localFile.length())
            }
        } finally {
            cancelReg?.dispose()
        }
    }

    private fun buildBasicAuthHeader(account: RemoteAccount, fallbackCredentials: RemoteCredentials?): String? {
        val creds = fallbackCredentials ?: credentialStore.get(account.id)
        val user = creds?.username ?: account.username ?: return null
        val pass = creds?.password ?: ""
        return if (user.isBlank()) null else Credentials.basic(user, pass, Charsets.UTF_8)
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
            val meta = stat(account, credentials, normalized).getOrThrow()
            val totalSize = meta.sizeBytes
            val url = buildRemoteUrl(account, normalized, isDirectory = false)
            val authHeader = buildBasicAuthHeader(account, credentials)
            val requestedEnd = if (totalSize > 0L) {
                (endByteInclusive ?: (totalSize - 1L)).coerceAtMost((totalSize - 1L).coerceAtLeast(0L))
            } else {
                endByteInclusive
            }

            val reqBuilder = Request.Builder().url(url).get()
            if (!authHeader.isNullOrBlank()) {
                reqBuilder.header("Authorization", authHeader)
            }
            if (totalSize > 0L) {
                reqBuilder.header("Range", "bytes=$startByte-$requestedEnd")
            } else if (startByte > 0L || requestedEnd != null) {
                val rangeHeader = if (requestedEnd != null) {
                    "bytes=$startByte-$requestedEnd"
                } else {
                    "bytes=$startByte-"
                }
                reqBuilder.header("Range", rangeHeader)
            }

            val resp = clientForUrl(url).newCall(reqBuilder.build()).execute()
            if (!resp.isSuccessful && resp.code != 206) {
                val code = resp.code
                val msg = resp.message
                resp.close()
                throw IOException("WebDAV stream failed (HTTP $code): $msg")
            }
            val body = resp.body ?: run {
                resp.close()
                throw IOException("Empty WebDAV stream response body")
            }
            val mime = meta.mimeType ?: CloudPathUtils.inferMimeType(meta.name)

            if (resp.code == 206) {
                val parsedContentRange = parseContentRangeHeader(resp.header("Content-Range"))
                val resolvedTotal = parsedContentRange?.totalSize?.takeIf { it > 0L }
                    ?: totalSize.takeIf { it > 0L }
                    ?: body.contentLength().takeIf { it > 0L }
                    ?: 0L
                val actualStart = parsedContentRange?.start ?: startByte
                val actualEnd = parsedContentRange?.end
                    ?: requestedEnd
                    ?: (resolvedTotal - 1L).coerceAtLeast(actualStart)
                RemoteRangeStream(
                    inputStream = body.byteStream(),
                    totalSize = resolvedTotal,
                    startByte = actualStart,
                    endByteInclusive = actualEnd,
                    contentType = mime,
                    onClose = { resp.close() },
                )
            } else {
                // Server returned 200 OK (ignored Range or full response from byte 0)
                val bodyLen = body.contentLength().takeIf { it > 0L } ?: 0L
                val resolvedTotal = if (totalSize > 0L) totalSize else bodyLen
                val actualEnd = if (resolvedTotal > 0L) resolvedTotal - 1L else 0L
                RemoteRangeStream(
                    inputStream = body.byteStream(),
                    totalSize = resolvedTotal,
                    startByte = 0L,
                    endByteInclusive = actualEnd,
                    contentType = mime,
                    onClose = { resp.close() },
                )
            }
        }
    }

    private fun createClient(
        account: RemoteAccount,
        fallbackCredentials: RemoteCredentials?,
        targetUrl: String,
    ): OkHttpSardine = OkHttpSardine(
        buildConfiguredHttpClient(
            account = account,
            fallbackCredentials = fallbackCredentials,
            targetUrl = targetUrl,
            forLargeUpload = false,
        ),
    )

    private fun buildConfiguredHttpClient(
        account: RemoteAccount,
        fallbackCredentials: RemoteCredentials?,
        targetUrl: String,
        forLargeUpload: Boolean,
    ): OkHttpClient {
        val creds = fallbackCredentials ?: credentialStore.get(account.id)
        val user = creds?.username ?: account.username
        val pass = creds?.password ?: ""
        val baseClient = clientForUrl(targetUrl)
        val builder = baseClient.newBuilder()
        if (forLargeUpload) {
            builder
                .protocols(listOf(Protocol.HTTP_1_1))
                .callTimeout(0, TimeUnit.SECONDS)
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(300, TimeUnit.SECONDS)
                .writeTimeout(300, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
        }
        if (!user.isNullOrBlank()) {
            val utf8Cred = Credentials.basic(user, pass, Charsets.UTF_8)
            val isoCred = Credentials.basic(user, pass, Charsets.ISO_8859_1)
            builder
                .addInterceptor { chain ->
                    val req = chain.request().newBuilder()
                        .header("User-Agent", "FlowBox-WebDAV/1.0")
                        .apply {
                            if (chain.request().header("Authorization").isNullOrBlank()) {
                                header("Authorization", utf8Cred)
                            }
                        }
                        .build()
                    chain.proceed(req)
                }
                .authenticator(
                    Authenticator { _, response ->
                        val priorAuth = response.request.header("Authorization")
                        if (priorAuth == null) {
                            return@Authenticator response.request.newBuilder()
                                .header("Authorization", utf8Cred)
                                .build()
                        }
                        if (priorAuth == utf8Cred && isoCred != utf8Cred) {
                            return@Authenticator response.request.newBuilder()
                                .header("Authorization", isoCred)
                                .build()
                        }
                        null
                    },
                )
        }
        return builder.build()
    }

    private fun directoryExistsViaPropfind(sardine: OkHttpSardine, url: String): Boolean =
        runCatching { sardine.list(url, 0).isNotEmpty() }.getOrDefault(false) ||
            runCatching { sardine.exists(url) }.getOrDefault(false)

    private fun ensureDirectories(sardine: OkHttpSardine, account: RemoteAccount, dirPath: String) {
        val fullDirUrl = buildRemoteUrl(account, dirPath, isDirectory = true)
        if (directoryExistsViaPropfind(sardine, fullDirUrl)) {
            return
        }
        val segments = CloudPathUtils.pathSegments(dirPath)
        var current = ""
        for (segment in segments) {
            current = "$current/$segment"
            val url = buildRemoteUrl(account, current, isDirectory = true)
            if (!directoryExistsViaPropfind(sardine, url)) {
                runCatching { sardine.createDirectory(url) }.onFailure { err ->
                    // Top-level NAS shares or existing folders often return 405/403 on MKCOL or fail HEAD
                    if (!directoryExistsViaPropfind(sardine, url)) {
                        throw err
                    }
                }
            }
        }
    }

    private fun toRemoteFileItem(
        account: RemoteAccount,
        parentRemotePath: String,
        resource: DavResource,
        explicitRemotePath: String? = null,
    ): RemoteFileItem {
        val rawName = resource.name?.takeIf { it.isNotBlank() }
            ?: resource.displayName?.takeIf { it.isNotBlank() }
        val name = if (explicitRemotePath == "/" && rawName == null) {
            "/"
        } else {
            rawName ?: "unnamed"
        }
        val itemPath = explicitRemotePath ?: CloudPathUtils.joinRemotePath(parentRemotePath, name)
        val isDir = resource.isDirectory || resource.href?.path?.endsWith("/") == true
        val size = if (isDir) 0L else (resource.contentLength?.coerceAtLeast(0L) ?: 0L)
        val mime = if (isDir) "httpd/unix-directory" else {
            resource.contentType?.takeIf { it.isNotBlank() && it != DavResource.DEFAULT_CONTENT_TYPE }
                ?: CloudPathUtils.inferMimeType(name)
        }
        return RemoteFileItem(
            id = itemPath,
            accountId = account.id,
            name = name,
            remotePath = itemPath,
            isDirectory = isDir,
            sizeBytes = size,
            lastModifiedMillis = resource.modified?.time ?: 0L,
            createdAtMillis = resource.creation?.time ?: 0L,
            mimeType = mime,
            streamable = !isDir && CloudPathUtils.isStreamableMedia(name, mime),
        )
    }

    internal fun buildRemoteUrl(account: RemoteAccount, remotePath: String, isDirectory: Boolean): String {
        val rawEndpoint = account.hostOrEndpoint.trim().removeSuffix("/")
        val normalizedWithScheme = if (
            rawEndpoint.startsWith("http://", ignoreCase = true) ||
            rawEndpoint.startsWith("https://", ignoreCase = true)
        ) {
            rawEndpoint
        } else {
            val scheme = if (account.useTls) "https" else "http"
            "$scheme://$rawEndpoint"
        }

        val match = ENDPOINT_URL_REGEX.matchEntire(normalizedWithScheme)
        val baseUrl: String
        val endpointBasePathSegments: List<String>
        if (match != null) {
            val scheme = match.groupValues[1].lowercase(Locale.ROOT)
            val host = match.groupValues[2]
            val endpointPort = match.groupValues[3].takeIf { it.isNotEmpty() }?.toIntOrNull()
            val endpointPathRaw = match.groupValues[4]
            val resolvedPort = endpointPort ?: account.port?.takeIf { it in 1..65535 }
            val portSuffix = if (
                resolvedPort == null ||
                (scheme == "https" && resolvedPort == 443) ||
                (scheme == "http" && resolvedPort == 80)
            ) {
                ""
            } else {
                ":$resolvedPort"
            }
            baseUrl = "$scheme://$host$portSuffix"
            val decodedEndpointPath = runCatching {
                URLDecoder.decode(endpointPathRaw.replace("+", "%2B"), "UTF-8")
            }.getOrDefault(endpointPathRaw)
            endpointBasePathSegments = CloudPathUtils.pathSegments(decodedEndpointPath)
        } else {
            val uri = runCatching { URI(normalizedWithScheme) }.getOrNull()
            val scheme = uri?.scheme?.lowercase(Locale.ROOT) ?: if (account.useTls) "https" else "http"
            val host = uri?.host ?: rawEndpoint
            val resolvedPort = uri?.port?.takeIf { it > 0 } ?: account.port?.takeIf { it in 1..65535 }
            val portSuffix = if (
                resolvedPort == null ||
                (scheme == "https" && resolvedPort == 443) ||
                (scheme == "http" && resolvedPort == 80)
            ) {
                ""
            } else {
                ":$resolvedPort"
            }
            baseUrl = "$scheme://$host$portSuffix"
            endpointBasePathSegments = CloudPathUtils.pathSegments(uri?.path.orEmpty())
        }

        val rootSegments = CloudPathUtils.pathSegments(account.rootPath)
        val pathSegments = CloudPathUtils.pathSegments(remotePath)
        val allSegments = endpointBasePathSegments + rootSegments + pathSegments
        val encodedPath = if (allSegments.isEmpty()) {
            "/"
        } else {
            "/" + allSegments.joinToString("/") { encodePathSegment(it) } + if (isDirectory) "/" else ""
        }
        return baseUrl + encodedPath
    }

    private fun encodePathSegment(segment: String): String =
        URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

    private fun normalizeUriPath(path: String?): String =
        (path ?: "/").trimEnd('/').ifEmpty { "/" }

    internal data class ParsedContentRange(
        val start: Long,
        val end: Long,
        val totalSize: Long?,
    )

    companion object {
        private const val WEBDAV_DOWNLOAD_THREADS = 4
        private const val WEBDAV_MULTIPART_MIN_BYTES = 1024L * 1024L

        private val ENDPOINT_URL_REGEX =
            Regex("""^(https?)://(\[[^\]]+\]|[^/:?#]+)(?::(\d+))?([^?#]*)?.*$""", RegexOption.IGNORE_CASE)

        private val CONTENT_RANGE_REGEX =
            Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)

        private val XML_HREF_REGEX =
            Regex("""<((?:[A-Za-z0-9_.-]+:)?href)\b([^>]*)>([\s\S]*?)</\1\s*>""", RegexOption.IGNORE_CASE)

        private val XML_ENTITY_REGEX =
            Regex("""^&(?:amp|lt|gt|quot|apos|#\d+|#x[0-9A-Fa-f]+);""")

        internal fun parseContentRangeHeader(header: String?): ParsedContentRange? {
            val match = header?.let { CONTENT_RANGE_REGEX.find(it.trim()) } ?: return null
            val start = match.groupValues[1].toLongOrNull() ?: return null
            val end = match.groupValues[2].toLongOrNull() ?: return null
            val total = match.groupValues[3].toLongOrNull()
            return ParsedContentRange(start = start, end = end, totalSize = total)
        }

        internal fun parseSafeQuota(
            usedRaw: Long,
            availRaw: Long,
            allowNullIfZero: Boolean,
        ): StorageQuota? {
            val used = usedRaw.coerceAtLeast(0L)
            val threshold = CloudPathUtils.UNLIMITED_QUOTA_THRESHOLD_BYTES
            val isUnlimited = availRaw < 0L ||
                availRaw >= threshold ||
                used >= threshold ||
                (availRaw > 0L && used > Long.MAX_VALUE - availRaw) ||
                (used + availRaw >= threshold)
            if (isUnlimited) {
                return StorageQuota(totalBytes = -1L, freeBytes = -1L, usedBytes = used)
            }
            val avail = availRaw.coerceAtLeast(0L)
            val total = used + avail
            if (total <= 0L) {
                return if (allowNullIfZero) null else StorageQuota(totalBytes = 0L, freeBytes = 0L, usedBytes = used)
            }
            return StorageQuota(totalBytes = total, freeBytes = avail, usedBytes = used)
        }

        internal fun sanitizeMultiStatusXmlHrefs(xml: String): String {
            if (!xml.contains("href", ignoreCase = true)) return xml
            return XML_HREF_REGEX.replace(xml) { match ->
                val tagName = match.groupValues[1]
                val attrs = match.groupValues[2]
                val inner = match.groupValues[3].trim()
                val sanitized = sanitizeDavHref(inner)
                "<$tagName$attrs>$sanitized</$tagName>"
            }
        }

        internal fun sanitizeDavHref(rawHref: String): String {
            val trimmed = rawHref.trim()
            if (trimmed.isEmpty()) return trimmed

            val authorityEnd = if (
                trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                val schemeEnd = trimmed.indexOf("://") + 3
                val slashIdx = trimmed.indexOf('/', schemeEnd)
                if (slashIdx >= 0) slashIdx else trimmed.length
            } else {
                0
            }

            val prefix = trimmed.substring(0, authorityEnd)
            val pathPart = trimmed.substring(authorityEnd)
            if (pathPart.isEmpty()) return prefix

            val out = StringBuilder(trimmed.length + 16).append(prefix)
            var i = 0
            while (i < pathPart.length) {
                val ch = pathPart[i]
                if (ch == '&') {
                    val entityMatch = XML_ENTITY_REGEX.find(pathPart.substring(i))
                    if (entityMatch != null) {
                        out.append(entityMatch.value)
                        i += entityMatch.value.length
                        continue
                    }
                }
                if (ch == '%') {
                    if (i + 2 < pathPart.length && isHexDigit(pathPart[i + 1]) && isHexDigit(pathPart[i + 2])) {
                        out.append(pathPart, i, i + 3)
                        i += 3
                        continue
                    } else {
                        out.append("%25")
                        i++
                        continue
                    }
                }
                when (ch) {
                    ' ' -> out.append("%20")
                    '#' -> out.append("%23")
                    '?' -> out.append("%3F")
                    '[' -> out.append("%5B")
                    ']' -> out.append("%5D")
                    '{' -> out.append("%7B")
                    '}' -> out.append("%7D")
                    '|' -> out.append("%7C")
                    '^' -> out.append("%5E")
                    '`' -> out.append("%60")
                    '\\' -> out.append("%5C")
                    '<' -> out.append("%3C")
                    '>' -> out.append("%3E")
                    '"' -> out.append("%22")
                    else -> {
                        if (ch.code < 0x20 || ch.code > 0x7E) {
                            val bytes = ch.toString().toByteArray(Charsets.UTF_8)
                            for (b in bytes) {
                                val v = b.toInt() and 0xFF
                                out.append('%')
                                out.append(HEX_CHARS[v ushr 4])
                                out.append(HEX_CHARS[v and 0x0F])
                            }
                        } else {
                            out.append(ch)
                        }
                    }
                }
                i++
            }
            return out.toString()
        }

        private fun isHexDigit(ch: Char): Boolean =
            ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F'

        private val HEX_CHARS = "0123456789ABCDEF".toCharArray()
    }
}
