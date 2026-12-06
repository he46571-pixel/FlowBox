package com.flowbox.feature.downloads

import android.content.Context
import com.flowbox.core.data.CookieRepository
import com.flowbox.core.data.SettingsRepository
import com.flowbox.core.model.DownloadRequest
import com.flowbox.core.model.DownloadSourceType
import com.flowbox.core.model.MediaFormatOption
import com.flowbox.core.model.MediaInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLongArray

class DirectHttpDownloader(
    private val context: Context,
    private val cookieRepository: CookieRepository,
    private val settingsRepository: SettingsRepository,
    private val client: OkHttpClient = defaultOkHttpClient(),
) {
    private val activeCalls = ConcurrentHashMap<String, MutableList<Call>>()

    suspend fun probeMetadata(
        url: String,
        cookieHeader: String? = null,
        customHeaders: Map<String, String> = emptyMap(),
    ): Result<MediaInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeUrl = DownloadSecuritySanitizer.validateHttpOrHttpsUrl(url)
                val resolvedCookie = DownloadSecuritySanitizer.sanitizeCookieHeader(
                    resolveCookieHeader(safeUrl, cookieHeader),
                )
                if (GoogleDriveLinkResolver.parseDriveLink(safeUrl) != null) {
                    return@runCatching GoogleDriveLinkResolver.probeAsMediaInfo(
                        client = client,
                        url = safeUrl,
                        cookieHeader = resolvedCookie,
                        customHeaders = customHeaders,
                    )
                }
                val probe = probeRangeSupport(safeUrl, resolvedCookie, customHeaders)
                val rawFileName = probe.fileName ?: SourceClassifier.inferTitleFromUrl(safeUrl)
                val fileName = DownloadSecuritySanitizer.sanitizeFileName(rawFileName, fallbackExt = "mp4")
                val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT).ifBlank { "mp4" }
                val format = MediaFormatOption(
                    id = "direct_$ext",
                    label = "原始檔案 ${ext.uppercase(Locale.ROOT)}",
                    container = ext,
                    resolutionLabel = "Direct",
                    estimatedBytes = probe.contentLength.takeIf { it > 0L },
                    isQuickPreset = true,
                )
                MediaInfo(
                    url = safeUrl,
                    title = fileName,
                    sourceType = DownloadSourceType.DIRECT_HTTP,
                    availableFormats = listOf(format),
                )
            }
        }

    suspend fun download(
        taskId: String,
        request: DownloadRequest,
        outputDirectory: File,
        onProgress: suspend (EngineProgressSnapshot) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        val safeUrl = runCatching { DownloadSecuritySanitizer.validateHttpOrHttpsUrl(request.url) }
            .getOrElse { return@withContext Result.failure(it) }
        outputDirectory.mkdirs()

        val ext = request.formatOption.container.lowercase(Locale.ROOT).ifBlank { "bin" }

        val taskCalls = Collections.synchronizedList(mutableListOf<Call>())
        activeCalls[taskId] = taskCalls

        try {
            val initialSettings = settingsRepository.getSettings()
            val requestedThreads = (request.threadCount ?: initialSettings.downloadThreads).coerceIn(1, 32)
            val resolvedCookie = DownloadSecuritySanitizer.sanitizeCookieHeader(
                resolveCookieHeader(safeUrl, request.cookieHeader),
            )

            val driveResolved = if (GoogleDriveLinkResolver.parseDriveLink(safeUrl) != null) {
                GoogleDriveLinkResolver.resolveDownloadTarget(
                    client = client,
                    rawUrl = safeUrl,
                    requestedContainer = ext,
                    cookieHeader = resolvedCookie,
                    customHeaders = request.customHeaders,
                )
            } else {
                null
            }
            val effectiveUrl = driveResolved?.downloadUrl ?: safeUrl
            val probe = if (driveResolved != null) {
                HttpProbeResult(
                    contentLength = driveResolved.contentLength,
                    acceptsRanges = driveResolved.acceptsRanges,
                    fileName = driveResolved.fileName,
                )
            } else {
                runCatching {
                    probeRangeSupport(effectiveUrl, resolvedCookie, request.customHeaders)
                }.getOrDefault(HttpProbeResult(contentLength = -1L, acceptsRanges = false, fileName = null))
            }

            val rawTitleName = driveResolved?.fileName?.takeIf { it.isNotBlank() }
                ?: request.title?.takeIf { it.isNotBlank() }
                ?: probe.fileName?.takeIf { it.isNotBlank() }
                ?: SourceClassifier.inferTitleFromUrl(safeUrl)
            val fileName = DownloadSecuritySanitizer.sanitizeFileName(
                rawName = rawTitleName,
                fallbackExt = ext,
            )
            val finalFile = DownloadSecuritySanitizer.resolveSafeChildFile(outputDirectory, fileName)
            val partFile = DownloadSecuritySanitizer.resolveSafeChildFile(outputDirectory, "$fileName.flowpart")
            val metaFile = DownloadSecuritySanitizer.resolveSafeChildFile(outputDirectory, "$fileName.flowseg")

            if (requestedThreads > 1 && probe.acceptsRanges && probe.contentLength >= MIN_MULTIPART_BYTES) {
                downloadMultiThread(
                    taskId = taskId,
                    safeUrl = effectiveUrl,
                    totalBytes = probe.contentLength,
                    threadCount = requestedThreads,
                    resolvedCookie = resolvedCookie,
                    customHeaders = request.customHeaders,
                    partFile = partFile,
                    metaFile = metaFile,
                    finalFile = finalFile,
                    taskCalls = taskCalls,
                    onProgress = onProgress,
                )
            } else {
                metaFile.delete()
                downloadSingleThread(
                    safeUrl = effectiveUrl,
                    resolvedCookie = resolvedCookie,
                    customHeaders = request.customHeaders,
                    partFile = partFile,
                    finalFile = finalFile,
                    taskCalls = taskCalls,
                    onProgress = onProgress,
                )
            }
        } catch (ce: CancellationException) {
            cancelOrPause(taskId)
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            activeCalls.remove(taskId)
        }
    }

    private suspend fun downloadMultiThread(
        taskId: String,
        safeUrl: String,
        totalBytes: Long,
        threadCount: Int,
        resolvedCookie: String?,
        customHeaders: Map<String, String>,
        partFile: File,
        metaFile: File,
        finalFile: File,
        taskCalls: MutableList<Call>,
        onProgress: suspend (EngineProgressSnapshot) -> Unit,
    ): Result<File> {
        val segments = loadOrCreateSegments(
            metaFile = metaFile,
            partFile = partFile,
            totalBytes = totalBytes,
            threadCount = threadCount,
        )
        RandomAccessFile(partFile, "rw").use { raf ->
            if (raf.length() != totalBytes) {
                raf.setLength(totalBytes)
            }
        }

        val segmentDone = AtomicLongArray(segments.size)
        segments.forEachIndexed { idx, seg -> segmentDone.set(idx, seg.done) }

        val progressLock = Any()
        var lastUiUpdateMs = 0L
        var windowBytes = 0L
        var windowStartNs = System.nanoTime()

        coroutineScope {
            val monitorJob = async {
                while (true) {
                    delay(250L)
                    val settings = settingsRepository.getSettings()
                    if (NetworkGuard.shouldPauseForWifiOnly(context, settings)) {
                        saveSegmentsState(metaFile, totalBytes, segments, segmentDone)
                        cancelOrPause(taskId)
                        throw WifiOnlyPausedException()
                    }
                    var totalDone = 0L
                    for (i in 0 until segmentDone.length()) {
                        totalDone += segmentDone.get(i)
                    }
                    val nowMs = System.currentTimeMillis()
                    val elapsedSec = ((System.nanoTime() - windowStartNs) / 1_000_000_000.0).coerceAtLeast(0.1)
                    val speed = synchronized(progressLock) {
                        val s = (windowBytes / elapsedSec).toLong()
                        if (elapsedSec >= 2.0) {
                            windowBytes = 0L
                            windowStartNs = System.nanoTime()
                        }
                        s
                    }
                    lastUiUpdateMs = nowMs
                    val progress = (totalDone.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                    val eta = if (speed > 0L && totalBytes > totalDone) {
                        (totalBytes - totalDone) / speed
                    } else {
                        null
                    }
                    onProgress(
                        EngineProgressSnapshot(
                            progress = progress,
                            downloadedBytes = totalDone,
                            totalBytes = totalBytes,
                            speedBytesPerSec = speed,
                            etaSeconds = eta,
                            outputPath = partFile.absolutePath,
                        ),
                    )
                    saveSegmentsState(metaFile, totalBytes, segments, segmentDone)
                    if (totalDone >= totalBytes) break
                }
            }

            try {
                val workerJobs = segments.mapIndexed { idx, seg ->
                    async(Dispatchers.IO) {
                        val remainingStart = seg.start + segmentDone.get(idx)
                        if (remainingStart > seg.end) return@async

                        val reqBuilder = Request.Builder()
                            .url(safeUrl)
                            .addHeader("Range", "bytes=$remainingStart-${seg.end}")
                        if (!resolvedCookie.isNullOrBlank()) {
                            reqBuilder.addHeader("Cookie", resolvedCookie)
                        }
                        customHeaders.forEach { (k, v) ->
                            DownloadSecuritySanitizer.sanitizeHeaderPair(k, v)?.let { (safeK, safeV) ->
                                reqBuilder.addHeader(safeK, safeV)
                            }
                        }

                        val call = client.newCall(reqBuilder.build())
                        taskCalls.add(call)
                        call.execute().use { response ->
                            if (!response.isSuccessful && response.code != 206) {
                                throw IllegalStateException("HTTP ${response.code}: ${response.message}")
                            }
                            if (response.code != 206 && remainingStart > 0L) {
                                throw IllegalStateException("伺服器未遵循分片 Range 請求")
                            }
                            val body = response.body ?: throw IllegalStateException("Empty HTTP body")
                            val expectedLen = seg.end - remainingStart + 1L
                            val buf = ByteArray(64 * 1024)
                            var segWritten = 0L

                            RandomAccessFile(partFile, "rw").use { raf ->
                                raf.seek(remainingStart)
                                body.byteStream().use { input ->
                                    while (segWritten < expectedLen) {
                                        val maxRead = minOf(buf.size.toLong(), expectedLen - segWritten).toInt()
                                        val read = input.read(buf, 0, maxRead)
                                        if (read == -1) break
                                        raf.write(buf, 0, read)
                                        segWritten += read
                                        segmentDone.addAndGet(idx, read.toLong())
                                        synchronized(progressLock) {
                                            windowBytes += read
                                        }

                                        val limitKbps = settingsRepository.getSettings().speedLimitKbps
                                        if (limitKbps > 0) {
                                            val perThreadKbps = (limitKbps / segments.size).coerceAtLeast(8)
                                            val targetNs = (segWritten * 1_000_000_000L) / (perThreadKbps * 1024L)
                                            val elapsedNs = System.nanoTime() - windowStartNs
                                            if (targetNs > elapsedNs) {
                                                delay(((targetNs - elapsedNs) / 1_000_000L).coerceAtMost(150L))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                workerJobs.awaitAll()
            } finally {
                saveSegmentsState(metaFile, totalBytes, segments, segmentDone)
                monitorJob.cancel()
            }
        }

        val allCompleted = (0 until segmentDone.length()).all { idx ->
            segments[idx].start + segmentDone.get(idx) > segments[idx].end
        }
        if (!allCompleted) {
            return Result.failure(IllegalStateException("部分線程分片尚未下載完成"))
        }

        metaFile.delete()
        movePartToFinal(partFile, finalFile)
        onProgress(
            EngineProgressSnapshot(
                progress = 1f,
                downloadedBytes = totalBytes,
                totalBytes = totalBytes,
                speedBytesPerSec = 0L,
                etaSeconds = 0L,
                outputPath = finalFile.absolutePath,
            ),
        )
        return Result.success(finalFile)
    }

    private suspend fun downloadSingleThread(
        safeUrl: String,
        resolvedCookie: String?,
        customHeaders: Map<String, String>,
        partFile: File,
        finalFile: File,
        taskCalls: MutableList<Call>,
        onProgress: suspend (EngineProgressSnapshot) -> Unit,
    ): Result<File> {
        var existingBytes = if (partFile.exists()) partFile.length() else 0L
        val httpRequestBuilder = Request.Builder().url(safeUrl)
        if (existingBytes > 0L) {
            httpRequestBuilder.addHeader("Range", "bytes=$existingBytes-")
        }
        if (!resolvedCookie.isNullOrBlank()) {
            httpRequestBuilder.addHeader("Cookie", resolvedCookie)
        }
        customHeaders.forEach { (k, v) ->
            DownloadSecuritySanitizer.sanitizeHeaderPair(k, v)?.let { (safeK, safeV) ->
                httpRequestBuilder.addHeader(safeK, safeV)
            }
        }

        val call = client.newCall(httpRequestBuilder.build())
        taskCalls.add(call)

        call.execute().use { response ->
            if (response.code == 416 && partFile.exists() && existingBytes > 0L) {
                movePartToFinal(partFile, finalFile)
                return Result.success(finalFile)
            }
            if (!response.isSuccessful && response.code != 206) {
                return Result.failure(
                    IllegalStateException("HTTP ${response.code}: ${response.message}"),
                )
            }

            val contentType = response.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
            val extLower = finalFile.extension.lowercase(Locale.ROOT)
            if (contentType.startsWith("text/html") && extLower !in setOf("html", "htm")) {
                return Result.failure(
                    IllegalStateException("目標連結回傳網頁 (HTML) 而非檔案，可能需要登入或權限（建議改由內建瀏覽器開啟登入後再抓）。"),
                )
            }

            val isResumed = response.code == 206
            if (!isResumed && existingBytes > 0L) {
                existingBytes = 0L
            }

            val body = response.body
                ?: return Result.failure(IllegalStateException("Empty HTTP body"))
            val bodyLength = body.contentLength().coerceAtLeast(0L)
            val totalBytes = if (isResumed && bodyLength > 0L) {
                existingBytes + bodyLength
            } else {
                bodyLength
            }

            var downloaded = existingBytes
            val buffer = ByteArray(64 * 1024)
            var windowBytes = 0L
            var windowStartNs = System.nanoTime()
            var lastUiUpdateMs = 0L
            var cachedSettings = settingsRepository.getSettings()
            var lastSettingsCheckMs = System.currentTimeMillis()
            val speedSmoother = DownloadSpeedSmoother()

            body.byteStream().use { input ->
                FileOutputStream(partFile, isResumed).use { output ->
                    while (true) {
                        val nowLoopMs = System.currentTimeMillis()
                        if (nowLoopMs - lastSettingsCheckMs >= 500L) {
                            cachedSettings = settingsRepository.getSettings()
                            lastSettingsCheckMs = nowLoopMs
                            if (NetworkGuard.shouldPauseForWifiOnly(context, cachedSettings)) {
                                return Result.failure(WifiOnlyPausedException())
                            }
                        }

                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        windowBytes += read

                        val limitKbps = cachedSettings.speedLimitKbps
                        if (limitKbps > 0) {
                            val targetNs = (windowBytes * 1_000_000_000L) / (limitKbps * 1024L)
                            val elapsedNs = System.nanoTime() - windowStartNs
                            if (targetNs > elapsedNs) {
                                delay(((targetNs - elapsedNs) / 1_000_000L).coerceAtMost(200L))
                            }
                        }

                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastUiUpdateMs >= 1_000L) {
                            val elapsedSec = ((System.nanoTime() - windowStartNs) / 1_000_000_000.0)
                                .coerceAtLeast(0.2)
                            val rawSpeed = (windowBytes / elapsedSec).toLong()
                            val speed = speedSmoother.update(rawSpeed)
                            val progress = if (totalBytes > 0L) {
                                (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            val eta = if (speed > 0L && totalBytes > downloaded) {
                                (totalBytes - downloaded) / speed
                            } else {
                                null
                            }
                            onProgress(
                                EngineProgressSnapshot(
                                    progress = progress,
                                    downloadedBytes = downloaded,
                                    totalBytes = totalBytes,
                                    speedBytesPerSec = speed,
                                    etaSeconds = eta,
                                    outputPath = partFile.absolutePath,
                                ),
                            )
                            lastUiUpdateMs = nowMs
                            windowBytes = 0L
                            windowStartNs = System.nanoTime()
                        }
                    }
                    output.flush()
                }
            }
        }

        movePartToFinal(partFile, finalFile)
        return Result.success(finalFile)
    }

    fun cancelOrPause(taskId: String): Boolean {
        val calls = activeCalls.remove(taskId) ?: return false
        synchronized(calls) {
            calls.forEach { it.cancel() }
            calls.clear()
        }
        return true
    }

    private fun movePartToFinal(partFile: File, finalFile: File) {
        if (finalFile.exists()) finalFile.delete()
        if (!partFile.renameTo(finalFile)) {
            partFile.copyTo(finalFile, overwrite = true)
            partFile.delete()
        }
    }

    private fun probeRangeSupport(
        safeUrl: String,
        resolvedCookie: String?,
        customHeaders: Map<String, String>,
    ): HttpProbeResult {
        val headReq = Request.Builder().url(safeUrl).head().apply {
            if (!resolvedCookie.isNullOrBlank()) addHeader("Cookie", resolvedCookie)
            customHeaders.forEach { (k, v) ->
                DownloadSecuritySanitizer.sanitizeHeaderPair(k, v)?.let { (safeK, safeV) ->
                    addHeader(safeK, safeV)
                }
            }
        }.build()

        client.newCall(headReq).execute().use { resp ->
            val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
            val acceptRanges = resp.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) == true
            val fileName = parseContentDispositionFilename(resp.header("Content-Disposition"))
            if (resp.isSuccessful && len > 0L && acceptRanges) {
                return HttpProbeResult(contentLength = len, acceptsRanges = true, fileName = fileName)
            }
        }

        // Some CDNs omit Accept-Ranges on HEAD or return 405; probe bytes=0-0.
        val rangeProbe = Request.Builder().url(safeUrl).get().addHeader("Range", "bytes=0-0").apply {
            if (!resolvedCookie.isNullOrBlank()) addHeader("Cookie", resolvedCookie)
            customHeaders.forEach { (k, v) ->
                DownloadSecuritySanitizer.sanitizeHeaderPair(k, v)?.let { (safeK, safeV) ->
                    addHeader(safeK, safeV)
                }
            }
        }.build()

        client.newCall(rangeProbe).execute().use { resp ->
            val contentRange = resp.header("Content-Range")
            val totalFromRange = contentRange?.substringAfterLast('/')?.toLongOrNull() ?: -1L
            val fileName = parseContentDispositionFilename(resp.header("Content-Disposition"))
            return if (resp.code == 206 && totalFromRange > 0L) {
                HttpProbeResult(contentLength = totalFromRange, acceptsRanges = true, fileName = fileName)
            } else {
                HttpProbeResult(
                    contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L,
                    acceptsRanges = false,
                    fileName = fileName,
                )
            }
        }
    }

    private suspend fun resolveCookieHeader(url: String, explicitHeader: String?): String? {
        if (!explicitHeader.isNullOrBlank()) return explicitHeader
        val host = SourceClassifier.extractHost(url) ?: return null
        return cookieRepository.getCookieForDomain(host)?.cookieString?.takeIf { it.isNotBlank() }
    }

    private fun parseContentDispositionFilename(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val match = Regex("""filename\*?=(?:UTF-8'')?"?([^";]+)"?""", RegexOption.IGNORE_CASE)
            .find(header)
        return match?.groupValues?.getOrNull(1)?.trim()
    }

    internal data class SegmentState(
        val start: Long,
        val end: Long,
        val done: Long,
    )

    private data class HttpProbeResult(
        val contentLength: Long,
        val acceptsRanges: Boolean,
        val fileName: String?,
    )

    companion object {
        private const val MIN_MULTIPART_BYTES = 512L * 1024L

        internal fun computeSegments(totalBytes: Long, threadCount: Int): List<SegmentState> {
            val count = threadCount.coerceIn(1, 32)
            val chunkSize = totalBytes / count
            return buildList(count) {
                var offset = 0L
                for (i in 0 until count) {
                    val end = if (i == count - 1) totalBytes - 1L else (offset + chunkSize - 1L)
                    add(SegmentState(start = offset, end = end, done = 0L))
                    offset = end + 1L
                }
            }
        }

        internal fun loadOrCreateSegments(
            metaFile: File,
            partFile: File,
            totalBytes: Long,
            threadCount: Int,
        ): List<SegmentState> {
            if (metaFile.exists() && partFile.exists() && partFile.length() == totalBytes) {
                val parsed = runCatching {
                    val lines = metaFile.readLines().filter { it.isNotBlank() }
                    val recordedTotal = lines.firstOrNull()?.toLongOrNull()
                    if (recordedTotal != totalBytes) return@runCatching null
                    lines.drop(1).map { line ->
                        val parts = line.split(',')
                        val start = parts[0].toLong()
                        val end = parts[1].toLong()
                        val done = parts[2].toLong().coerceIn(0L, end - start + 1L)
                        SegmentState(start, end, done)
                    }.takeIf { it.isNotEmpty() }
                }.getOrNull()
                if (parsed != null) return parsed
            }
            return computeSegments(totalBytes, threadCount)
        }

        internal fun saveSegmentsState(
            metaFile: File,
            totalBytes: Long,
            segments: List<SegmentState>,
            doneArray: AtomicLongArray,
        ) {
            runCatching {
                val content = buildString {
                    append(totalBytes).append('\n')
                    segments.forEachIndexed { idx, seg ->
                        val done = doneArray.get(idx).coerceIn(0L, seg.end - seg.start + 1L)
                        append(seg.start).append(',').append(seg.end).append(',').append(done).append('\n')
                    }
                }
                metaFile.writeText(content)
            }
        }

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .dispatcher(
                okhttp3.Dispatcher().apply {
                    maxRequests = 64
                    maxRequestsPerHost = 32
                },
            )
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}

class WifiOnlyPausedException : IllegalStateException("Paused: waiting for Wi-Fi")
