package com.flowbox.feature.cloud.proxy

import com.flowbox.core.data.RemoteAccountRepository
import com.flowbox.core.data.RemoteCredentials
import com.flowbox.core.data.security.SecureCredentialStore
import com.flowbox.core.model.RemoteAccount
import com.flowbox.core.model.RemoteFileItem
import com.flowbox.feature.cloud.provider.CloudPathUtils
import com.flowbox.feature.cloud.provider.RemoteProviderRegistry
import com.flowbox.feature.cloud.provider.RemoteRangeStream
import com.flowbox.feature.cloud.provider.RemoteStorageProvider
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.PrintWriter
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale

class LocalRemoteStreamProxy(
    private val accountRepository: RemoteAccountRepository,
    private val credentialStore: SecureCredentialStore,
    private val providerRegistry: RemoteProviderRegistry,
    port: Int = 0,
    private val sessionToken: String = generateSessionToken(),
) : NanoHTTPD(BIND_HOST, port) {

    val boundHost: String = BIND_HOST

    private val subtitleCacheLock = Any()
    private val subtitleUtf8Cache = object : LinkedHashMap<String, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean =
            size > MAX_CACHED_SUBTITLES
    }

    fun currentPort(): Int = listeningPort

    fun currentToken(): String = sessionToken

    fun buildStreamUrl(accountId: String, remotePath: String): String {
        val port = listeningPort
        check(port > 0) { "LocalRemoteStreamProxy is not started" }
        val encodedAccount = URLEncoder.encode(accountId, "UTF-8")
        val encodedPath = URLEncoder.encode(CloudPathUtils.normalizeRemotePath(remotePath), "UTF-8")
        val encodedToken = URLEncoder.encode(sessionToken, "UTF-8")
        return "http://$BIND_HOST:$port/stream?accountId=$encodedAccount&path=$encodedPath&token=$encodedToken"
    }

    override fun useGzipWhenAccepted(r: Response): Boolean = false

    override fun serve(session: IHTTPSession): Response {
        if (!isAuthorized(session)) {
            return plainTextResponse(Response.Status.FORBIDDEN, "Forbidden: missing or invalid session token")
        }

        if (session.method != Method.GET && session.method != Method.HEAD) {
            return plainTextResponse(Response.Status.METHOD_NOT_ALLOWED, "Method not allowed")
        }

        val uriPath = session.uri
        if (uriPath != "/stream") {
            return plainTextResponse(Response.Status.NOT_FOUND, "Not found")
        }

        val accountId = session.parameters["accountId"]?.firstOrNull()?.takeIf { it.isNotBlank() }
            ?: return plainTextResponse(Response.Status.BAD_REQUEST, "Missing accountId")
        val rawRemotePath = session.parameters["path"]?.firstOrNull()?.takeIf { it.isNotBlank() }
            ?: return plainTextResponse(Response.Status.BAD_REQUEST, "Missing path")
        if (rawRemotePath.indexOf('\u0000') >= 0 ||
            rawRemotePath.replace('\\', '/').split('/').any { it == ".." }
        ) {
            return plainTextResponse(Response.Status.BAD_REQUEST, "Invalid remote path")
        }
        val remotePath = CloudPathUtils.normalizeRemotePath(rawRemotePath)

        return try {
            runBlocking {
                handleStreamRequest(session, accountId, remotePath)
            }
        } catch (t: Throwable) {
            plainTextResponse(Response.Status.INTERNAL_ERROR, "Stream error: ${t.message ?: "unknown"}")
        }
    }

    private suspend fun handleStreamRequest(
        session: IHTTPSession,
        accountId: String,
        remotePath: String,
    ): Response {
        val account = accountRepository.getAccountById(accountId)
            ?: return plainTextResponse(Response.Status.NOT_FOUND, "Remote account not found")
        val credentials = credentialStore.get(accountId)
        val provider = providerRegistry.providerFor(account.protocol)

        val statResult = provider.stat(account, credentials, remotePath)
        val meta = statResult.getOrElse {
            return plainTextResponse(Response.Status.NOT_FOUND, "Remote file not found: ${it.message}")
        }
        if (meta.isDirectory) {
            return plainTextResponse(Response.Status.BAD_REQUEST, "Cannot stream a directory")
        }

        val mimeType = resolveEffectiveMimeType(remotePath, meta.mimeType)
        val rangeHeader = session.headers["range"]

        // Transparently detect & transcode Big5/GBK/UTF-16 external subtitles to UTF-8
        if (CloudPathUtils.isSubtitleFile(remotePath) && meta.sizeBytes <= MAX_TRANSCODED_SUBTITLE_BYTES) {
            val utf8Bytes = loadOrTranscodeSubtitleUtf8(provider, account, credentials, remotePath, meta)
            if (utf8Bytes != null) {
                return serveByteArrayResponse(
                    session = session,
                    bytes = utf8Bytes,
                    mimeType = mimeType,
                    rangeHeader = rangeHeader,
                )
            }
        }

        val totalSize = meta.sizeBytes.coerceAtLeast(0L)

        if (rangeHeader != null) {
            val parsedRange = parseByteRange(rangeHeader, totalSize)
                ?: return plainTextResponse(Response.Status.RANGE_NOT_SATISFIABLE, "Range Not Satisfiable").apply {
                    addHeader("Content-Range", "bytes */$totalSize")
                }

            val (start, end) = parsedRange
            val contentLength = (end - start + 1L).coerceAtLeast(0L)

            if (session.method == Method.HEAD) {
                return HeadOnlyResponse(
                    status = Response.Status.PARTIAL_CONTENT,
                    mimeType = mimeType,
                    declaredLength = contentLength,
                ).apply {
                    addHeader("Accept-Ranges", "bytes")
                    addHeader("Content-Range", "bytes $start-$end/$totalSize")
                }
            }

            val stream = provider.openRangeStream(account, credentials, remotePath, start, end)
                .getOrElse {
                    return plainTextResponse(Response.Status.INTERNAL_ERROR, "Failed opening range stream: ${it.message}")
                }
            val effectiveMime = resolveEffectiveMimeType(remotePath, stream.contentType)
            if (stream.startByte == 0L && start > 0L) {
                // Upstream ignored Range and returned full 200 OK stream from byte 0
                val fullTotal = stream.totalSize.takeIf { it > 0L } ?: totalSize
                return if (fullTotal > 0L) {
                    newFixedLengthResponse(
                        Response.Status.OK,
                        effectiveMime,
                        wrapClosableStream(stream),
                        fullTotal,
                    ).apply {
                        addHeader("Accept-Ranges", "none")
                    }
                } else {
                    newChunkedResponse(
                        Response.Status.OK,
                        effectiveMime,
                        wrapClosableStream(stream),
                    )
                }
            }

            val actualEnd = stream.endByteInclusive.coerceAtLeast(start)
            val actualLength = (actualEnd - start + 1L).coerceAtLeast(0L)
            val resolvedTotal = stream.totalSize.coerceAtLeast(actualEnd + 1L)
            return newFixedLengthResponse(
                Response.Status.PARTIAL_CONTENT,
                effectiveMime,
                wrapClosableStream(stream),
                actualLength,
            ).apply {
                addHeader("Accept-Ranges", "bytes")
                addHeader("Content-Range", "bytes $start-$actualEnd/$resolvedTotal")
            }
        }

        if (session.method == Method.HEAD) {
            return HeadOnlyResponse(
                status = Response.Status.OK,
                mimeType = mimeType,
                declaredLength = totalSize,
            ).apply {
                addHeader("Accept-Ranges", "bytes")
            }
        }

        val end = if (totalSize > 0L) (totalSize - 1L) else null
        val stream = provider.openRangeStream(account, credentials, remotePath, 0L, end)
            .getOrElse {
                return plainTextResponse(Response.Status.INTERNAL_ERROR, "Failed opening stream: ${it.message}")
            }
        val effectiveMime = resolveEffectiveMimeType(remotePath, stream.contentType)
        return if (totalSize > 0L) {
            newFixedLengthResponse(
                Response.Status.OK,
                effectiveMime,
                wrapClosableStream(stream),
                totalSize,
            ).apply {
                addHeader("Accept-Ranges", "bytes")
            }
        } else {
            newChunkedResponse(
                Response.Status.OK,
                effectiveMime,
                wrapClosableStream(stream),
            )
        }
    }

    private fun serveByteArrayResponse(
        session: IHTTPSession,
        bytes: ByteArray,
        mimeType: String,
        rangeHeader: String?,
    ): Response {
        val totalSize = bytes.size.toLong()
        if (rangeHeader != null) {
            val parsedRange = parseByteRange(rangeHeader, totalSize)
                ?: return plainTextResponse(Response.Status.RANGE_NOT_SATISFIABLE, "Range Not Satisfiable").apply {
                    addHeader("Content-Range", "bytes */$totalSize")
                }
            val (start, end) = parsedRange
            val length = (end - start + 1L).coerceAtLeast(0L)
            if (session.method == Method.HEAD) {
                return HeadOnlyResponse(
                    status = Response.Status.PARTIAL_CONTENT,
                    mimeType = mimeType,
                    declaredLength = length,
                ).apply {
                    addHeader("Accept-Ranges", "bytes")
                    addHeader("Content-Range", "bytes $start-$end/$totalSize")
                }
            }
            return newFixedLengthResponse(
                Response.Status.PARTIAL_CONTENT,
                mimeType,
                ByteArrayInputStream(bytes, start.toInt(), length.toInt()),
                length,
            ).apply {
                addHeader("Accept-Ranges", "bytes")
                addHeader("Content-Range", "bytes $start-$end/$totalSize")
            }
        }

        if (session.method == Method.HEAD) {
            return HeadOnlyResponse(
                status = Response.Status.OK,
                mimeType = mimeType,
                declaredLength = totalSize,
            ).apply {
                addHeader("Accept-Ranges", "bytes")
            }
        }

        return newFixedLengthResponse(
            Response.Status.OK,
            mimeType,
            ByteArrayInputStream(bytes),
            totalSize,
        ).apply {
            addHeader("Accept-Ranges", "bytes")
        }
    }

    private suspend fun loadOrTranscodeSubtitleUtf8(
        provider: RemoteStorageProvider,
        account: RemoteAccount,
        credentials: RemoteCredentials?,
        remotePath: String,
        meta: RemoteFileItem,
    ): ByteArray? {
        val cacheKey = "${account.id}|$remotePath|${meta.sizeBytes}|${meta.lastModifiedMillis}"
        synchronized(subtitleCacheLock) {
            subtitleUtf8Cache[cacheKey]?.let { return it }
        }
        val end = if (meta.sizeBytes > 0L) meta.sizeBytes - 1L else null
        val stream = provider.openRangeStream(account, credentials, remotePath, 0L, end).getOrNull()
            ?: return null
        val rawBytes = stream.use { s ->
            val out = ByteArrayOutputStream(meta.sizeBytes.toInt().coerceIn(256, 256 * 1024))
            val buf = ByteArray(16 * 1024)
            while (out.size() < MAX_TRANSCODED_SUBTITLE_BYTES) {
                val read = s.inputStream.read(buf)
                if (read <= 0) break
                val allowed = minOf(read, (MAX_TRANSCODED_SUBTITLE_BYTES - out.size()).toInt())
                out.write(buf, 0, allowed)
            }
            out.toByteArray()
        }
        val utf8Bytes = SubtitleEncodingTranscoder.transcodeToUtf8IfNeeded(rawBytes, meta.name).bytes
        if (utf8Bytes.size <= MAX_CACHED_SUBTITLE_ENTRY_BYTES) {
            synchronized(subtitleCacheLock) {
                subtitleUtf8Cache[cacheKey] = utf8Bytes
            }
        }
        return utf8Bytes
    }

    private fun isAuthorized(session: IHTTPSession): Boolean {
        val authHeader = session.headers["authorization"]
        val bearerToken = if (authHeader != null && authHeader.startsWith("Bearer ", ignoreCase = true)) {
            authHeader.substring(7).trim()
        } else {
            null
        }
        val queryToken = session.parameters["token"]?.firstOrNull()?.trim()
        val candidate = bearerToken ?: queryToken
        return verifyTokenConstantTime(sessionToken, candidate)
    }

    private fun wrapClosableStream(rangeStream: RemoteRangeStream): FilterInputStream =
        object : FilterInputStream(rangeStream.inputStream) {
            override fun close() {
                rangeStream.close()
            }
        }

    private fun plainTextResponse(status: Response.Status, message: String): Response =
        newFixedLengthResponse(status, MIME_PLAINTEXT, message)

    private class HeadOnlyResponse(
        status: IStatus,
        mimeType: String,
        private val declaredLength: Long,
    ) : Response(status, mimeType, ByteArrayInputStream(ByteArray(0)), 0L) {
        override fun sendContentLengthHeaderIfNotAlreadyPresent(pw: PrintWriter, pending: Long): Long {
            pw.print("Content-Length: ${declaredLength.coerceAtLeast(0L)}\r\n")
            return 0L
        }
    }

    companion object {
        const val BIND_HOST = "127.0.0.1"
        private const val MAX_TRANSCODED_SUBTITLE_BYTES = 16L * 1024 * 1024
        private const val MAX_CACHED_SUBTITLE_ENTRY_BYTES = 4 * 1024 * 1024
        private const val MAX_CACHED_SUBTITLES = 12

        internal fun resolveEffectiveMimeType(remotePath: String, reportedMime: String?): String {
            if (CloudPathUtils.isSubtitleFile(remotePath)) {
                return CloudPathUtils.inferMimeType(remotePath)
            }
            val cleaned = reportedMime?.trim()?.lowercase(Locale.ROOT)
            if (cleaned.isNullOrBlank() || cleaned == "application/octet-stream") {
                return CloudPathUtils.inferMimeType(remotePath)
            }
            return reportedMime.trim()
        }

        fun generateSessionToken(): String {
            val bytes = ByteArray(32)
            SecureRandom().nextBytes(bytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }

        fun verifyTokenConstantTime(expected: String, candidate: String?): Boolean {
            if (expected.isEmpty() || candidate.isNullOrEmpty()) return false
            return MessageDigest.isEqual(
                candidate.toByteArray(Charsets.UTF_8),
                expected.toByteArray(Charsets.UTF_8),
            )
        }

        internal fun parseByteRange(rangeHeader: String, totalSize: Long): Pair<Long, Long>? {
            if (totalSize <= 0L) return null
            val trimmed = rangeHeader.trim()
            if (!trimmed.startsWith("bytes=", ignoreCase = true)) return null
            val spec = trimmed.substring(6).substringBefore(',').trim()
            val dashIndex = spec.indexOf('-')
            if (dashIndex < 0) return null

            val startPart = spec.substring(0, dashIndex).trim()
            val endPart = spec.substring(dashIndex + 1).trim()

            return if (startPart.isEmpty()) {
                val suffixLength = endPart.toLongOrNull() ?: return null
                if (suffixLength <= 0L) return null
                val start = (totalSize - suffixLength).coerceAtLeast(0L)
                start to (totalSize - 1L)
            } else {
                val start = startPart.toLongOrNull() ?: return null
                if (start < 0L || start >= totalSize) return null
                val end = if (endPart.isEmpty()) {
                    totalSize - 1L
                } else {
                    val requestedEnd = endPart.toLongOrNull() ?: return null
                    if (requestedEnd < start) return null
                    requestedEnd.coerceAtMost(totalSize - 1L)
                }
                start to end
            }
        }
    }
}
