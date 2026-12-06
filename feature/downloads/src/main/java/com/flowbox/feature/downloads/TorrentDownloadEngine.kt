package com.flowbox.feature.downloads

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import com.flowbox.core.data.SettingsRepository
import com.flowbox.core.model.DownloadRequest
import com.flowbox.core.model.DownloadSourceType
import com.flowbox.core.model.MediaFormatOption
import com.flowbox.core.model.MediaInfo
import com.flowbox.core.model.TorrentFileEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.libtorrent4j.AlertListener
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.TorrentFinishedAlert
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class TorrentDownloadEngine(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
) {
    private val appContext = context.applicationContext
    private val sessionMutex = Mutex()
    private val sessionManager: SessionManager by lazy { SessionManager() }

    @Volatile
    private var started = false

    private val activeHandles = ConcurrentHashMap<String, TorrentHandle>()
    private val finishedInfoHashes = ConcurrentHashMap.newKeySet<String>()

    private val alertListener = object : AlertListener {
        override fun types(): IntArray = intArrayOf(
            AlertType.TORRENT_FINISHED.swig(),
        )

        override fun alert(alert: Alert<*>) {
            if (alert is TorrentFinishedAlert) {
                val handle = alert.handle()
                if (handle.isValid) {
                    finishedInfoHashes += handle.infoHash().toHex()
                }
            }
        }
    }

    suspend fun ensureSessionStarted(): Result<Unit> = withContext(Dispatchers.IO) {
        if (started && sessionManager.isRunning) return@withContext Result.success(Unit)
        sessionMutex.withLock {
            if (started && sessionManager.isRunning) return@withLock Result.success(Unit)
            runCatching {
                sessionManager.addListener(alertListener)
                sessionManager.start()
                if (!sessionManager.isDhtRunning) {
                    sessionManager.startDht()
                }
                started = true
            }
        }
    }

    suspend fun fetchMetadata(sourceUrl: String, timeoutSeconds: Int = 25): Result<MediaInfo> =
        withContext(Dispatchers.IO) {
            ensureSessionStarted().getOrElse { return@withContext Result.failure(it) }
            runCatching {
                val torrentInfo = loadTorrentInfo(sourceUrl, timeoutSeconds)
                val files = extractFileEntries(torrentInfo)
                val sourceType = if (sourceUrl.startsWith("magnet:", ignoreCase = true)) {
                    DownloadSourceType.MAGNET
                } else {
                    DownloadSourceType.TORRENT_FILE
                }
                MediaInfo(
                    url = sourceUrl,
                    title = torrentInfo.name().ifBlank { SourceClassifier.inferTitleFromUrl(sourceUrl) },
                    sourceType = sourceType,
                    availableFormats = listOf(
                        MediaFormatOption(
                            id = "torrent_selected",
                            label = "BT 自選檔案 (${files.size} 個)",
                            container = "torrent",
                            resolutionLabel = "BT",
                            estimatedBytes = torrentInfo.totalSize(),
                            isQuickPreset = true,
                        ),
                    ),
                    torrentFiles = files,
                )
            }
        }

    suspend fun download(
        taskId: String,
        request: DownloadRequest,
        saveDirectory: File,
        onMetadataResolved: suspend (title: String, files: List<TorrentFileEntry>, totalBytes: Long) -> Unit,
        onProgress: suspend (EngineProgressSnapshot) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        ensureSessionStarted().getOrElse { return@withContext Result.failure(it) }
        saveDirectory.mkdirs()

        var handle: TorrentHandle? = null
        try {
            val torrentInfo = loadTorrentInfo(request.url, timeoutSeconds = 35)
            val allEntries = extractFileEntries(torrentInfo)
            val selectedIndices = if (request.selectedTorrentFileIndices.isEmpty()) {
                allEntries.map { it.index }.toSet()
            } else {
                request.selectedTorrentFileIndices
            }
            val selectedEntries = allEntries.map { entry ->
                entry.copy(selected = entry.index in selectedIndices)
            }
            val selectedTotalBytes = selectedEntries.filter { it.selected }.sumOf { it.sizeBytes }
                .takeIf { it > 0L } ?: torrentInfo.totalSize()

            onMetadataResolved(
                torrentInfo.name().ifBlank { SourceClassifier.inferTitleFromUrl(request.url) },
                selectedEntries,
                selectedTotalBytes,
            )

            val priorities = Array(torrentInfo.numFiles()) { idx ->
                if (idx in selectedIndices) Priority.DEFAULT else Priority.IGNORE
            }

            val flags = if (request.sequentialDownload) {
                TorrentFlags.SEQUENTIAL_DOWNLOAD
            } else {
                org.libtorrent4j.swig.torrent_flags_t()
            }

            sessionManager.download(torrentInfo, saveDirectory, null, priorities, null, flags)

            val infoHash = torrentInfo.infoHash()
            repeat(20) {
                val found = sessionManager.find(infoHash)
                if (found != null && found.isValid) {
                    handle = found
                    return@repeat
                }
                delay(150L)
            }

            val torrentHandle = handle
                ?: return@withContext Result.failure(IllegalStateException("Unable to acquire TorrentHandle"))
            activeHandles[taskId] = torrentHandle

            if (request.sequentialDownload) {
                prioritizeHeadAndTailForStreaming(torrentHandle, torrentInfo, selectedIndices)
            }

            val initialSettings = settingsRepository.getSettings()
            if (initialSettings.speedLimitKbps > 0) {
                torrentHandle.downloadLimit = initialSettings.speedLimitKbps * 1024
            }

            val primaryPlayableRelativePath = selectedEntries
                .filter { it.selected }
                .maxByOrNull { entry ->
                    val ext = entry.relativePath.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    val mediaWeight = if (ext in mediaExtensions) 10L else 1L
                    entry.sizeBytes * mediaWeight
                }?.relativePath

            var streamingReadyEmitted = false
            val hashHex = infoHash.toHex()
            val speedSmoother = DownloadSpeedSmoother()

            while (currentCoroutineContext().isActive) {
                val settings = settingsRepository.getSettings()
                if (NetworkGuard.shouldPauseForWifiOnly(context, settings)) {
                    torrentHandle.pause()
                    return@withContext Result.failure(WifiOnlyPausedException())
                }

                torrentHandle.downloadLimit = if (settings.speedLimitKbps > 0) {
                    settings.speedLimitKbps * 1024
                } else {
                    0
                }

                if (!torrentHandle.isValid) {
                    return@withContext Result.failure(CancellationException("Torrent handle removed"))
                }

                val status = torrentHandle.status()
                val progress = status.progress().coerceIn(0f, 1f)
                val totalWanted = status.totalWanted().takeIf { it > 0L } ?: selectedTotalBytes
                val totalWantedDone = status.totalWantedDone().coerceAtLeast(0L)
                val rawDownRate = status.downloadPayloadRate().coerceAtLeast(0).toLong()
                val downRate = speedSmoother.update(rawDownRate)
                val eta = if (downRate > 0L && totalWanted > totalWantedDone) {
                    (totalWanted - totalWantedDone) / downRate
                } else {
                    null
                }

                val primaryFile = DownloadSecuritySanitizer.resolveSafeRelativePath(
                    saveDirectory,
                    primaryPlayableRelativePath,
                )
                val streamPercent = (progress * 100f).coerceIn(0f, 100f)
                val readyForStreaming = request.sequentialDownload &&
                    (streamingReadyEmitted || (progress >= STREAM_READY_THRESHOLD && primaryFile?.exists() == true && primaryFile.length() > 0L))
                if (readyForStreaming) {
                    streamingReadyEmitted = true
                }

                onProgress(
                    EngineProgressSnapshot(
                        progress = progress,
                        downloadedBytes = totalWantedDone,
                        totalBytes = totalWanted,
                        speedBytesPerSec = downRate,
                        etaSeconds = eta,
                        outputPath = primaryFile?.takeIf { it.exists() }?.absolutePath,
                        readyForStreaming = readyForStreaming,
                        streamBufferPercent = streamPercent,
                    ),
                )

                val isCompleted = status.isFinished ||
                    status.isSeeding ||
                    hashHex in finishedInfoHashes ||
                    progress >= 0.9999f

                if (isCompleted) {
                    if (settings.autoStopSeedingOnComplete) {
                        stopSeeding(torrentHandle, hashHex)
                    }
                    val finalTarget = primaryFile?.takeIf { it.exists() }
                        ?: DownloadSecuritySanitizer.resolveSafeRelativePath(saveDirectory, torrentInfo.name())
                        ?: saveDirectory
                    return@withContext Result.success(finalTarget)
                }

                delay(1_000L)
            }

            Result.failure(CancellationException("Torrent task cancelled"))
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            activeHandles.remove(taskId)
        }
    }

    fun pause(taskId: String): Boolean {
        val handle = activeHandles.remove(taskId) ?: return false
        if (handle.isValid) {
            handle.pause()
        }
        return true
    }

    fun cancel(taskId: String): Boolean {
        val handle = activeHandles.remove(taskId) ?: return false
        if (handle.isValid) {
            handle.pause()
            sessionManager.remove(handle)
        }
        return true
    }

    private fun stopSeeding(handle: TorrentHandle, hashHex: String) {
        runCatching {
            if (handle.isValid) {
                handle.pause()
                sessionManager.remove(handle)
            }
            finishedInfoHashes.remove(hashHex)
        }
    }

    private fun loadTorrentInfo(sourceUrl: String, timeoutSeconds: Int): TorrentInfo {
        if (sourceUrl.startsWith("magnet:", ignoreCase = true)) {
            val cacheDir = File(appContext.cacheDir, "torrents").apply { mkdirs() }
            val bytes = sessionManager.fetchMagnet(sourceUrl, timeoutSeconds, cacheDir)
                ?: throw IllegalStateException("無法取得 Magnet 種子中繼資料（連線逾時或無節點）")
            return TorrentInfo.bdecode(bytes)
        }

        val maxTorrentBytes = 16 * 1024 * 1024 // 16 MiB cap for .torrent metadata
        val bytes = when {
            sourceUrl.startsWith("content://") -> {
                appContext.contentResolver.openInputStream(Uri.parse(sourceUrl))?.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        require(total <= maxTorrentBytes) { ".torrent 檔案過大（超過 16 MB 限制）" }
                        out.write(buf, 0, read)
                    }
                    out.toByteArray()
                } ?: throw IllegalStateException("無法讀取 .torrent 檔案")
            }
            sourceUrl.startsWith("file://") -> {
                val f = File(Uri.parse(sourceUrl).path.orEmpty())
                require(f.length() <= maxTorrentBytes) { ".torrent 檔案過大（超過 16 MB 限制）" }
                f.readBytes()
            }
            else -> {
                val f = File(sourceUrl)
                require(f.length() <= maxTorrentBytes) { ".torrent 檔案過大（超過 16 MB 限制）" }
                f.readBytes()
            }
        }
        return TorrentInfo.bdecode(bytes)
    }

    private fun extractFileEntries(torrentInfo: TorrentInfo): List<TorrentFileEntry> {
        val storage = torrentInfo.files()
        val count = storage.numFiles()
        return buildList(count) {
            for (i in 0 until count) {
                val path = storage.filePath(i)
                val ext = path.substringAfterLast('.', "").lowercase(Locale.ROOT)
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                    ?: MediaStoreExporter.inferMimeType(ext)
                add(
                    TorrentFileEntry(
                        index = i,
                        relativePath = path,
                        sizeBytes = storage.fileSize(i),
                        selected = !storage.padFileAt(i),
                        mimeType = mime,
                    ),
                )
            }
        }
    }

    private fun prioritizeHeadAndTailForStreaming(
        handle: TorrentHandle,
        info: TorrentInfo,
        selectedIndices: Set<Int>,
    ) {
        val storage = info.files()
        val totalPieces = info.numPieces()
        if (totalPieces <= 0) return

        for (fileIdx in selectedIndices) {
            if (fileIdx < 0 || fileIdx >= storage.numFiles()) continue
            val firstPiece = storage.pieceIndexAtFile(fileIdx).coerceIn(0, totalPieces - 1)
            val lastPiece = storage.lastPieceIndexAtFile(fileIdx).coerceIn(firstPiece, totalPieces - 1)
            val span = (lastPiece - firstPiece) + 1
            val headCount = (span * 0.05f).toInt().coerceIn(2, 8).coerceAtMost(span)

            for (offset in 0 until headCount) {
                val piece = firstPiece + offset
                handle.piecePriority(piece, Priority.TOP_PRIORITY)
                handle.setPieceDeadline(piece, (offset + 1) * 300)
            }
            // Tail pieces help ExoPlayer read MP4 moov atom or MKV cue tables quickly.
            for (tailOffset in 0 until minOf(2, span)) {
                val tailPiece = lastPiece - tailOffset
                handle.piecePriority(tailPiece, Priority.TOP_PRIORITY)
                handle.setPieceDeadline(tailPiece, 500 + tailOffset * 200)
            }
        }
    }

    companion object {
        const val STREAM_READY_THRESHOLD = 0.03f
        private val mediaExtensions = setOf("mp4", "mkv", "webm", "mov", "avi", "mp3", "m4a", "flac", "opus")
    }
}
