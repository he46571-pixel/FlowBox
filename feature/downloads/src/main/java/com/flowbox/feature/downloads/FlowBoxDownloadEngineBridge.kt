package com.flowbox.feature.downloads

import android.content.Context
import com.flowbox.core.data.DownloadEngineBridge
import com.flowbox.core.data.PlayableStreamResolution
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.core.model.AutoArchiveRule
import com.flowbox.core.model.DownloadRequest
import com.flowbox.core.model.DownloadSourceType
import com.flowbox.core.model.DownloadStatus
import com.flowbox.core.model.DownloadTask
import com.flowbox.core.model.MediaFormatOption
import com.flowbox.core.model.MediaInfo
import com.flowbox.core.model.SchedulePolicy
import com.flowbox.core.model.TorrentFileEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

internal interface DownloadTaskRunner {
    suspend fun analyze(
        url: String,
        sourceType: DownloadSourceType,
        cookieHeader: String?,
    ): Result<MediaInfo>

    suspend fun analyze(
        url: String,
        sourceType: DownloadSourceType,
        cookieHeader: String?,
        customHeaders: Map<String, String>,
    ): Result<MediaInfo> = analyze(url, sourceType, cookieHeader)

    suspend fun resolvePlayableStream(
        url: String,
        sourceType: DownloadSourceType,
        cookieHeader: String?,
    ): Result<PlayableStreamResolution> =
        Result.failure(UnsupportedOperationException("resolvePlayableStream not supported"))

    suspend fun execute(
        taskId: String,
        request: DownloadRequest,
        onMetadataResolved: suspend (title: String, files: List<TorrentFileEntry>, totalBytes: Long) -> Unit,
        onProgress: suspend (EngineProgressSnapshot) -> Unit,
    ): Result<File>

    fun pause(taskId: String, sourceType: DownloadSourceType)
    fun cancel(taskId: String, sourceType: DownloadSourceType)
    suspend fun updateYtDlp(): Result<String>
    suspend fun autoUpdateYtDlpIfEnabled(): Result<String> = Result.success("skipped")
    suspend fun postProcessCompletedFile(task: DownloadTask, file: File): String
}

/**
 * Persists non-secret [DownloadRequest] metadata in app-private files (`filesDir/download_requests`)
 * so pausing/retrying tasks after an app restart preserves targetDir, formatOption, threads,
 * subtitles/thumbnail flags, URL, and sourceType without writing plaintext cookies.
 */
internal class DownloadRequestStore(
    private val directory: File,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    },
) {
    fun save(taskId: String, request: DownloadRequest) {
        val sanitized = sanitizeForPersistence(request)
        runCatching {
            directory.mkdirs()
            val target = resolveSafeRequestFile(taskId) ?: return
            val temp = File(directory, "${target.name}.tmp")
            temp.writeText(json.encodeToString(DownloadRequest.serializer(), sanitized))
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        }
    }

    fun load(taskId: String): DownloadRequest? {
        val target = resolveSafeRequestFile(taskId) ?: return null
        if (!target.exists() || !target.isFile) return null
        return runCatching {
            json.decodeFromString(DownloadRequest.serializer(), target.readText())
        }.getOrNull()
    }

    fun delete(taskId: String) {
        val target = resolveSafeRequestFile(taskId) ?: return
        runCatching { target.delete() }
    }

    internal fun resolveSafeRequestFile(taskId: String): File? {
        val safeId = taskId
            .replace(Regex("[^A-Za-z0-9_-]"), "_")
            .trim('_')
            .take(96)
        if (safeId.isEmpty()) return null
        val canonicalRoot = directory.canonicalFile
        val candidate = File(canonicalRoot, "$safeId.json").canonicalFile
        val prefix = canonicalRoot.path.let {
            if (it.endsWith(File.separator)) it else it + File.separator
        }
        return candidate.takeIf { it.path.startsWith(prefix) }
    }

    companion object {
        private val SENSITIVE_HEADER_NAMES = setOf(
            "cookie",
            "set-cookie",
            "authorization",
            "proxy-authorization",
        )

        fun sanitizeForPersistence(request: DownloadRequest): DownloadRequest {
            val filteredHeaders = request.customHeaders.filterKeys { key ->
                key.trim().lowercase(Locale.ROOT) !in SENSITIVE_HEADER_NAMES
            }
            return request.copy(
                cookieHeader = null,
                customHeaders = filteredHeaders,
            )
        }
    }
}

internal class YtDlpSequentialPacer(
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val sleepFn: suspend (Long) -> Unit = { ms -> kotlinx.coroutines.delay(ms) },
    private val trackCooldownJitterMs: () -> Long = { Random.nextLong(2_500L, 6_001L) },
    private val batchRestJitterMs: () -> Long = { Random.nextLong(12_000L, 16_001L) },
    private val maxConcurrentProvider: suspend () -> Int = { 1 },
) {
    private val sequentialMutex = Mutex()
    private val slotMutex = Mutex()
    private val stateLock = Any()

    private var activeSlots = 0
    private var completedOrAttemptedTracks = 0
    private var lastFinishedAtMs = 0L
    private var lastStartedAtMs = 0L
    private var consecutiveRateLimits = 0
    private var backoffUntilMs = 0L

    suspend fun <T> runSequentially(
        onCooldown: suspend (Long) -> Unit,
        block: suspend () -> T,
    ): T {
        val targetConcurrency = maxConcurrentProvider().coerceIn(1, 5)
        if (targetConcurrency <= 1) {
            return sequentialMutex.withLock {
                val waitMs = synchronized(stateLock) {
                    computeCooldownDelayMs(
                        completedTrackCount = completedOrAttemptedTracks,
                        lastFinishedAtMs = lastFinishedAtMs,
                        backoffUntilMs = backoffUntilMs,
                        nowMs = clockMillis(),
                        trackJitterMs = trackCooldownJitterMs(),
                        batchRestMs = batchRestJitterMs(),
                    )
                }
                if (waitMs > 0L) {
                    onCooldown(waitMs)
                    sleepFn(waitMs)
                }
                synchronized(stateLock) {
                    activeSlots += 1
                    lastStartedAtMs = clockMillis()
                }
                try {
                    block()
                } finally {
                    synchronized(stateLock) {
                        activeSlots = (activeSlots - 1).coerceAtLeast(0)
                    }
                }
            }
        }

        // Concurrent mode (2..5 simultaneous tasks, e.g. music batch downloads)
        var lastNotifiedBackoffMs = -1L
        while (true) {
            if (!currentCoroutineContext().isActive) {
                throw CancellationException("Task cancelled while queued")
            }
            val currentLimit = maxConcurrentProvider().coerceIn(1, 5)
            val action = slotMutex.withLock {
                val now = clockMillis()
                val (backoffRemaining, staggerRemaining, hasSlot) = synchronized(stateLock) {
                    val backoff = (backoffUntilMs - now).coerceAtLeast(0L)
                    val stagger = if (lastStartedAtMs > 0L) {
                        (lastStartedAtMs + CONCURRENT_START_STAGGER_MS - now).coerceAtLeast(0L)
                    } else {
                        0L
                    }
                    val free = activeSlots < currentLimit
                    Triple(backoff, stagger, free)
                }
                when {
                    backoffRemaining > 0L -> SlotAction.Backoff(backoffRemaining)
                    !hasSlot -> SlotAction.WaitFull
                    staggerRemaining > 0L -> SlotAction.Stagger(staggerRemaining)
                    else -> {
                        synchronized(stateLock) {
                            activeSlots += 1
                            lastStartedAtMs = now
                        }
                        SlotAction.Acquired
                    }
                }
            }
            when (action) {
                is SlotAction.Acquired -> break
                is SlotAction.Backoff -> {
                    if (lastNotifiedBackoffMs != action.remainingMs) {
                        lastNotifiedBackoffMs = action.remainingMs
                        onCooldown(action.remainingMs)
                    }
                    sleepFn(minOf(action.remainingMs, 1_000L))
                }
                is SlotAction.Stagger -> sleepFn(action.waitMs)
                SlotAction.WaitFull -> kotlinx.coroutines.delay(200L)
            }
        }
        return try {
            block()
        } finally {
            synchronized(stateLock) {
                activeSlots = (activeSlots - 1).coerceAtLeast(0)
            }
        }
    }

    private sealed interface SlotAction {
        data object Acquired : SlotAction
        data object WaitFull : SlotAction
        data class Stagger(val waitMs: Long) : SlotAction
        data class Backoff(val remainingMs: Long) : SlotAction
    }

    fun recordSuccess() {
        synchronized(stateLock) {
            completedOrAttemptedTracks += 1
            lastFinishedAtMs = clockMillis()
            consecutiveRateLimits = 0
            backoffUntilMs = 0L
        }
    }

    fun recordNonRateLimitFinish() {
        synchronized(stateLock) {
            completedOrAttemptedTracks += 1
            lastFinishedAtMs = clockMillis()
        }
    }

    fun recordRateLimitHit(): Long {
        return synchronized(stateLock) {
            consecutiveRateLimits += 1
            val backoffMs = computeExponentialBackoffMs(consecutiveRateLimits)
            val now = clockMillis()
            backoffUntilMs = now + backoffMs
            lastFinishedAtMs = now
            backoffMs
        }
    }

    companion object {
        internal fun computeCooldownDelayMs(
            completedTrackCount: Int,
            lastFinishedAtMs: Long,
            backoffUntilMs: Long,
            nowMs: Long,
            trackJitterMs: Long,
            batchRestMs: Long,
        ): Long {
            val backoffRemaining = (backoffUntilMs - nowMs).coerceAtLeast(0L)
            if (lastFinishedAtMs <= 0L) return backoffRemaining
            val extraBatchBreak = if (completedTrackCount > 0 && completedTrackCount % 10 == 0) {
                batchRestMs.coerceAtLeast(0L)
            } else {
                0L
            }
            val targetReadyAt = lastFinishedAtMs + trackJitterMs.coerceAtLeast(0L) + extraBatchBreak
            val paceRemaining = (targetReadyAt - nowMs).coerceAtLeast(0L)
            return maxOf(backoffRemaining, paceRemaining)
        }

        internal fun computeExponentialBackoffMs(consecutiveHits: Int): Long {
            val clamped = consecutiveHits.coerceIn(1, 6)
            return minOf(30_000L * (1L shl (clamped - 1)), 600_000L)
        }

        private const val CONCURRENT_START_STAGGER_MS = 350L
    }
}

class FlowBoxDownloadEngineBridge internal constructor(
    private val context: Context?,
    private val appContainer: FlowBoxAppContainer,
    private val runner: DownloadTaskRunner,
    private val startForegroundService: () -> Unit,
    private val enqueueScheduleWorker: (SchedulePolicy) -> Unit,
    private val isWifiOnlyBlocked: suspend () -> Boolean,
    requestStoreDirectory: File? = context?.let { File(it.filesDir, "download_requests") },
    private val ytDlpPacer: YtDlpSequentialPacer = YtDlpSequentialPacer(
        maxConcurrentProvider = {
            appContainer.repositories.settings.getSettings().maxConcurrentYtDownloads.coerceIn(1, 5)
        },
    ),
) : DownloadEngineBridge {

    constructor(
        context: Context,
        appContainer: FlowBoxAppContainer,
    ) : this(
        context = context.applicationContext,
        appContainer = appContainer,
        runner = AndroidDownloadTaskRunner(context.applicationContext, appContainer),
        startForegroundService = { DownloadForegroundService.ensureStarted(context.applicationContext) },
        enqueueScheduleWorker = { policy -> ScheduledDownloadWorker.enqueue(context.applicationContext, policy) },
        isWifiOnlyBlocked = {
            val settings = appContainer.repositories.settings.getSettings()
            NetworkGuard.shouldPauseForWifiOnly(context.applicationContext, settings)
        },
        requestStoreDirectory = File(context.applicationContext.filesDir, "download_requests"),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val activeNonYtExecutions = ConcurrentHashMap.newKeySet<String>()
    private val requestStore = ConcurrentHashMap<String, DownloadRequest>()
    private val diskRequestStore = requestStoreDirectory?.let { DownloadRequestStore(it) }

    init {
        DownloadRuntimeRegistry.appContainer = appContainer
        DownloadRuntimeRegistry.bridge = this
    }

    override suspend fun analyzeUrl(
        url: String,
        cookieHeader: String?,
        customHeaders: Map<String, String>,
    ): Result<MediaInfo> {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("請輸入有效的網址或磁力連結"))
        }
        val sourceType = SourceClassifier.classifySourceType(trimmed)
        return runner.analyze(trimmed, sourceType, cookieHeader, customHeaders)
    }

    override suspend fun resolvePlayableStream(
        url: String,
        cookieHeader: String?,
    ): Result<PlayableStreamResolution> {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("請輸入有效的網址"))
        }
        val sourceType = SourceClassifier.classifySourceType(trimmed)
        return runner.resolvePlayableStream(trimmed, sourceType, cookieHeader)
    }

    override suspend fun enqueueDownload(request: DownloadRequest): Result<DownloadTask> {
        val normalizedUrl = request.url.trim()
        if (normalizedUrl.isEmpty()) {
            return Result.failure(IllegalArgumentException("下載網址不可為空"))
        }
        val resolvedType = if (request.sourceType == DownloadSourceType.YT_DLP) {
            SourceClassifier.classifySourceType(normalizedUrl)
        } else {
            request.sourceType
        }
        val settings = appContainer.repositories.settings.getSettings()
        val effectiveThreads = (request.threadCount ?: settings.downloadThreads).coerceIn(1, 32)
        val effectiveTargetDir = request.outputDirectory?.takeIf { it.isNotBlank() }
            ?: context?.let { MediaStoreExporter.resolveDownloadDirectory(it, settings.defaultDownloadDirectory).absolutePath }

        val normalizedRequest = request.copy(
            url = normalizedUrl,
            sourceType = resolvedType,
            outputDirectory = effectiveTargetDir,
            threadCount = effectiveThreads,
        )

        val policy = settings.schedulePolicy
        val shouldSchedule = normalizedRequest.scheduleForLater
        val wifiBlocked = !shouldSchedule && isWifiOnlyBlocked()

        val initialStatus = when {
            shouldSchedule -> DownloadStatus.SCHEDULED
            wifiBlocked -> DownloadStatus.PAUSED
            else -> DownloadStatus.QUEUED
        }

        val taskId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val initialTitle = normalizedRequest.title?.takeIf { it.isNotBlank() }
            ?: SourceClassifier.inferTitleFromUrl(normalizedUrl)

        val task = DownloadTask(
            id = taskId,
            title = initialTitle,
            sourceUrl = normalizedUrl,
            sourceType = resolvedType,
            status = initialStatus,
            totalBytes = normalizedRequest.formatOption.estimatedBytes ?: 0L,
            selectedFormat = normalizedRequest.formatOption,
            sequentialDownload = normalizedRequest.sequentialDownload,
            autoArchiveRuleId = normalizedRequest.autoArchiveRuleId ?: settings.defaultAutoArchiveRuleId,
            deleteLocalAfterArchive = normalizedRequest.deleteLocalAfterArchive,
            saveToGallery = normalizedRequest.saveToGallery,
            scheduledWindowLabel = if (shouldSchedule) {
                SourceClassifier.formatScheduleWindowLabel(policy)
            } else {
                null
            },
            errorMessage = if (wifiBlocked) "已開啟僅 Wi-Fi 下載，等待連線 Wi-Fi" else null,
            createdAtMillis = now,
            updatedAtMillis = now,
        )

        requestStore[taskId] = normalizedRequest
        diskRequestStore?.save(taskId, normalizedRequest)
        appContainer.repositories.downloads.upsertTask(task)

        if (shouldSchedule) {
            enqueueScheduleWorker(policy)
        } else if (!wifiBlocked) {
            launchTaskExecution(taskId, normalizedRequest)
        }

        return Result.success(task)
    }

    override suspend fun pauseTask(taskId: String): Result<Unit> = runCatching {
        val task = appContainer.repositories.downloads.getTaskById(taskId)
            ?: return Result.failure(NoSuchElementException("找不到下載任務：$taskId"))
        activeJobs.remove(taskId)?.cancel()
        activeNonYtExecutions.remove(taskId)
        runner.pause(taskId, task.sourceType)
        appContainer.repositories.downloads.updateStatus(
            taskId = taskId,
            status = DownloadStatus.PAUSED,
            errorMessage = null,
        )
    }

    override suspend fun resumeTask(taskId: String): Result<Unit> = runCatching {
        val task = appContainer.repositories.downloads.getTaskById(taskId)
            ?: return Result.failure(NoSuchElementException("找不到下載任務：$taskId"))

        if (isWifiOnlyBlocked()) {
            appContainer.repositories.downloads.updateStatus(
                taskId = taskId,
                status = DownloadStatus.PAUSED,
                errorMessage = "已開啟僅 Wi-Fi 下載，等待連線 Wi-Fi",
            )
            return@runCatching
        }

        val baseRequest = requestStore[taskId]
            ?: diskRequestStore?.load(taskId)
            ?: reconstructRequestFromTask(task)
        val hydratedRequest = rehydrateFreshCookies(baseRequest)
        requestStore[taskId] = hydratedRequest
        diskRequestStore?.save(taskId, hydratedRequest)

        appContainer.repositories.downloads.updateStatus(
            taskId = taskId,
            status = DownloadStatus.QUEUED,
            errorMessage = null,
        )
        launchTaskExecution(taskId, hydratedRequest)
    }

    override suspend fun cancelTask(taskId: String): Result<Unit> = runCatching {
        val task = appContainer.repositories.downloads.getTaskById(taskId)
            ?: return Result.failure(NoSuchElementException("找不到下載任務：$taskId"))
        activeJobs.remove(taskId)?.cancel()
        activeNonYtExecutions.remove(taskId)
        requestStore.remove(taskId)
        diskRequestStore?.delete(taskId)
        runner.cancel(taskId, task.sourceType)
        appContainer.repositories.downloads.updateStatus(
            taskId = taskId,
            status = DownloadStatus.CANCELLED,
            errorMessage = null,
        )
    }

    override suspend fun updateYtDlp(): Result<String> = runner.updateYtDlp()

    override suspend fun autoUpdateYtDlpIfEnabled(): Result<String> = runner.autoUpdateYtDlpIfEnabled()

    private fun launchTaskExecution(taskId: String, request: DownloadRequest) {
        activeJobs.remove(taskId)?.cancel()
        startForegroundService()

        val job = scope.launch {
            val downloadsRepo = appContainer.repositories.downloads
            try {
                if (request.sourceType == DownloadSourceType.YT_DLP) {
                    ytDlpPacer.runSequentially(
                        onCooldown = { waitMs ->
                            val current = downloadsRepo.getTaskById(taskId)
                            if (current != null && current.status == DownloadStatus.QUEUED) {
                                val secs = ((waitMs + 999L) / 1000L).coerceAtLeast(1L)
                                downloadsRepo.updateStatus(
                                    taskId = taskId,
                                    status = DownloadStatus.QUEUED,
                                    errorMessage = "防封鎖安全冷卻中（約 ${secs} 秒後開始）",
                                )
                            }
                        },
                    ) {
                        if (!currentCoroutineContext().isActive) {
                            throw CancellationException("Task cancelled while queued")
                        }
                        val latestStatus = downloadsRepo.getTaskById(taskId)?.status
                        if (latestStatus == DownloadStatus.PAUSED || latestStatus == DownloadStatus.CANCELLED) {
                            return@runSequentially
                        }
                        if (isWifiOnlyBlocked()) {
                            downloadsRepo.updateStatus(
                                taskId = taskId,
                                status = DownloadStatus.PAUSED,
                                errorMessage = "已開啟僅 Wi-Fi 下載，已暫停等待 Wi-Fi",
                            )
                            return@runSequentially
                        }
                        executeSingleTask(taskId, request, isSequentialYtDlp = true)
                    }
                } else {
                    val maxConcurrent = appContainer.repositories.settings.getSettings().maxConcurrentDownloads.coerceIn(1, 8)
                    while (activeNonYtExecutions.count { it != taskId } >= maxConcurrent) {
                        kotlinx.coroutines.delay(400L)
                    }
                    activeNonYtExecutions.add(taskId)
                    try {
                        executeSingleTask(taskId, request, isSequentialYtDlp = false)
                    } finally {
                        activeNonYtExecutions.remove(taskId)
                    }
                }
            } finally {
                activeJobs.remove(taskId)
                activeNonYtExecutions.remove(taskId)
            }
        }
        activeJobs[taskId] = job
    }

    private suspend fun executeSingleTask(
        taskId: String,
        request: DownloadRequest,
        isSequentialYtDlp: Boolean,
    ) {
        val downloadsRepo = appContainer.repositories.downloads
        downloadsRepo.updateStatus(
            taskId = taskId,
            status = DownloadStatus.DOWNLOADING,
            errorMessage = null,
        )

        val result = runner.execute(
            taskId = taskId,
            request = request,
            onMetadataResolved = { title, files, totalBytes ->
                val existing = downloadsRepo.getTaskById(taskId) ?: return@execute
                downloadsRepo.upsertTask(
                    existing.copy(
                        title = title,
                        torrentFiles = files,
                        totalBytes = totalBytes.takeIf { it > 0L } ?: existing.totalBytes,
                    ),
                )
            },
            onProgress = { snapshot ->
                val currentBefore = downloadsRepo.getTaskById(taskId)
                if (snapshot.isMerging) {
                    if (currentBefore != null && currentBefore.status != DownloadStatus.MERGING) {
                        downloadsRepo.updateStatus(
                            taskId = taskId,
                            status = DownloadStatus.MERGING,
                        )
                    }
                } else if (currentBefore != null &&
                    currentBefore.status == DownloadStatus.MERGING &&
                    snapshot.progress < 0.95f
                ) {
                    downloadsRepo.updateStatus(
                        taskId = taskId,
                        status = DownloadStatus.DOWNLOADING,
                    )
                }

                downloadsRepo.updateProgress(
                    taskId = taskId,
                    progress = snapshot.progress,
                    downloadedBytes = snapshot.downloadedBytes,
                    totalBytes = snapshot.totalBytes,
                    speedBytesPerSec = snapshot.speedBytesPerSec,
                    etaSeconds = snapshot.etaSeconds,
                    readyForStreaming = snapshot.readyForStreaming,
                    streamBufferPercent = snapshot.streamBufferPercent,
                )
                if (!snapshot.outputPath.isNullOrBlank()) {
                    val current = downloadsRepo.getTaskById(taskId)
                    if (current != null && current.outputPath != snapshot.outputPath) {
                        downloadsRepo.upsertTask(current.copy(outputPath = snapshot.outputPath))
                    }
                }
            },
        )

        val file = result.getOrElse { error ->
            when (error) {
                is WifiOnlyPausedException -> {
                    downloadsRepo.updateStatus(
                        taskId = taskId,
                        status = DownloadStatus.PAUSED,
                        errorMessage = "已開啟僅 Wi-Fi 下載，已暫停等待 Wi-Fi",
                    )
                }
                is CancellationException -> Unit
                else -> {
                    val errMsg = error.message ?: "下載失敗"
                    if (isSequentialYtDlp && YtDlpEngine.isRateLimitOrBotError(errMsg)) {
                        val backoffMs = ytDlpPacer.recordRateLimitHit()
                        val backoffSecs = (backoffMs / 1000L).coerceAtLeast(1L)
                        val latest = downloadsRepo.getTaskById(taskId)
                        if (latest != null && latest.status != DownloadStatus.PAUSED && latest.status != DownloadStatus.CANCELLED) {
                            downloadsRepo.updateStatus(
                                taskId = taskId,
                                status = DownloadStatus.PAUSED,
                                errorMessage = "觸發 YouTube 頻率限制/機器人保護，已自動冷卻暫停（建議 ${backoffSecs} 秒後重試）：$errMsg",
                            )
                        }
                        pauseRemainingQueuedYtTasks(failedTaskId = taskId, backoffSecs = backoffSecs)
                    } else {
                        if (isSequentialYtDlp) {
                            ytDlpPacer.recordNonRateLimitFinish()
                        }
                        val latest = downloadsRepo.getTaskById(taskId)
                        if (latest != null && latest.status != DownloadStatus.PAUSED && latest.status != DownloadStatus.CANCELLED) {
                            downloadsRepo.updateStatus(
                                taskId = taskId,
                                status = DownloadStatus.FAILED,
                                errorMessage = errMsg,
                            )
                        }
                    }
                }
            }
            return
        }

        if (isSequentialYtDlp) {
            ytDlpPacer.recordSuccess()
        }

        val latestTask = downloadsRepo.getTaskById(taskId)
        val finalOutputPath = if (latestTask != null) {
            runner.postProcessCompletedFile(latestTask, file)
        } else {
            file.absolutePath
        }

        downloadsRepo.updateStatus(
            taskId = taskId,
            status = DownloadStatus.COMPLETED,
            outputPath = finalOutputPath,
            errorMessage = null,
        )
        requestStore.remove(taskId)
        diskRequestStore?.delete(taskId)
    }

    private suspend fun pauseRemainingQueuedYtTasks(failedTaskId: String, backoffSecs: Long) {
        val downloadsRepo = appContainer.repositories.downloads
        val remainingQueued = downloadsRepo.observeTasks().first().filter {
            it.id != failedTaskId &&
                it.sourceType == DownloadSourceType.YT_DLP &&
                it.status == DownloadStatus.QUEUED
        }
        remainingQueued.forEach { queuedTask ->
            activeJobs.remove(queuedTask.id)?.cancel()
            downloadsRepo.updateStatus(
                taskId = queuedTask.id,
                status = DownloadStatus.PAUSED,
                errorMessage = "YouTube 頻率限制保護：已自動暫停剩餘佇列（冷卻約 ${backoffSecs} 秒）",
            )
        }
    }

    private suspend fun rehydrateFreshCookies(request: DownloadRequest): DownloadRequest {
        val cookieRepo = appContainer.repositories.cookies
        val candidateDomains = SourceClassifier.cookieLookupDomains(request.url)
        val freshestRecord = candidateDomains
            .mapNotNull { domain -> cookieRepo.getCookieForDomain(domain) }
            .filter { it.cookieString.isNotBlank() }
            .maxByOrNull { it.updatedAtMillis }
        val freshCookie = freshestRecord?.cookieString?.takeIf { it.isNotBlank() }
            ?: request.cookieHeader
        return request.copy(cookieHeader = freshCookie)
    }

    private fun reconstructRequestFromTask(task: DownloadTask): DownloadRequest =
        DownloadRequest(
            url = task.sourceUrl,
            title = task.title,
            sourceType = task.sourceType,
            formatOption = task.selectedFormat ?: MediaFormatOption.PRESET_1080P_MP4,
            saveToGallery = task.saveToGallery,
            autoArchiveRuleId = task.autoArchiveRuleId,
            deleteLocalAfterArchive = task.deleteLocalAfterArchive,
            selectedTorrentFileIndices = task.torrentFiles.filter { it.selected }.map { it.index }.toSet(),
            sequentialDownload = task.sequentialDownload,
        )
}

internal class AndroidDownloadTaskRunner(
    private val context: Context,
    private val appContainer: FlowBoxAppContainer,
) : DownloadTaskRunner {

    private val ytDlpEngine = YtDlpEngine(
        context = context,
        cookieRepository = appContainer.repositories.cookies,
        settingsRepository = appContainer.repositories.settings,
    )
    private val directHttpDownloader = DirectHttpDownloader(
        context = context,
        cookieRepository = appContainer.repositories.cookies,
        settingsRepository = appContainer.repositories.settings,
    )
    private val torrentEngine = TorrentDownloadEngine(
        context = context,
        settingsRepository = appContainer.repositories.settings,
    )

    override suspend fun analyze(
        url: String,
        sourceType: DownloadSourceType,
        cookieHeader: String?,
    ): Result<MediaInfo> = analyze(url, sourceType, cookieHeader, emptyMap())

    override suspend fun analyze(
        url: String,
        sourceType: DownloadSourceType,
        cookieHeader: String?,
        customHeaders: Map<String, String>,
    ): Result<MediaInfo> = when (sourceType) {
        DownloadSourceType.MAGNET,
        DownloadSourceType.TORRENT_FILE -> torrentEngine.fetchMetadata(url)
        DownloadSourceType.DIRECT_HTTP -> directHttpDownloader.probeMetadata(url, cookieHeader, customHeaders)
        DownloadSourceType.YT_DLP,
        DownloadSourceType.HLS_M3U8,
        DownloadSourceType.DASH_MPD -> ytDlpEngine.analyzeUrl(url, cookieHeader, customHeaders)
    }

    override suspend fun resolvePlayableStream(
        url: String,
        sourceType: DownloadSourceType,
        cookieHeader: String?,
    ): Result<PlayableStreamResolution> = when (sourceType) {
        DownloadSourceType.DIRECT_HTTP -> {
            val safeHeaders = buildMap {
                if (!cookieHeader.isNullOrBlank()) {
                    put("Cookie", cookieHeader)
                }
            }
            Result.success(
                PlayableStreamResolution(
                    streamUrl = url,
                    title = SourceClassifier.inferTitleFromUrl(url),
                    httpHeaders = safeHeaders,
                ),
            )
        }
        DownloadSourceType.YT_DLP,
        DownloadSourceType.HLS_M3U8,
        DownloadSourceType.DASH_MPD -> ytDlpEngine.resolvePlayableStream(url, cookieHeader)
        DownloadSourceType.MAGNET,
        DownloadSourceType.TORRENT_FILE -> Result.failure(IllegalArgumentException("磁力連結不支援迷你播放器直接串流"))
    }

    override suspend fun execute(
        taskId: String,
        request: DownloadRequest,
        onMetadataResolved: suspend (title: String, files: List<TorrentFileEntry>, totalBytes: Long) -> Unit,
        onProgress: suspend (EngineProgressSnapshot) -> Unit,
    ): Result<File> {
        val settings = appContainer.repositories.settings.getSettings()
        val outputDir = request.outputDirectory?.takeIf { it.isNotBlank() }?.let(::File)?.apply { mkdirs() }
            ?: MediaStoreExporter.resolveDownloadDirectory(context, settings.defaultDownloadDirectory)

        return when (request.sourceType) {
            DownloadSourceType.MAGNET,
            DownloadSourceType.TORRENT_FILE -> torrentEngine.download(
                taskId = taskId,
                request = request,
                saveDirectory = outputDir,
                onMetadataResolved = onMetadataResolved,
                onProgress = onProgress,
            )
            DownloadSourceType.DIRECT_HTTP -> directHttpDownloader.download(
                taskId = taskId,
                request = request,
                outputDirectory = outputDir,
                onProgress = onProgress,
            )
            DownloadSourceType.YT_DLP,
            DownloadSourceType.HLS_M3U8,
            DownloadSourceType.DASH_MPD -> ytDlpEngine.download(
                taskId = taskId,
                request = request,
                outputDirectory = outputDir,
                speedLimitKbps = settings.speedLimitKbps,
                threadCount = settings.downloadThreads,
                onProgress = onProgress,
            )
        }
    }

    override fun pause(taskId: String, sourceType: DownloadSourceType) {
        when (sourceType) {
            DownloadSourceType.MAGNET,
            DownloadSourceType.TORRENT_FILE -> torrentEngine.pause(taskId)
            DownloadSourceType.DIRECT_HTTP -> directHttpDownloader.cancelOrPause(taskId)
            DownloadSourceType.YT_DLP,
            DownloadSourceType.HLS_M3U8,
            DownloadSourceType.DASH_MPD -> ytDlpEngine.cancelOrPause(taskId)
        }
    }

    override fun cancel(taskId: String, sourceType: DownloadSourceType) {
        when (sourceType) {
            DownloadSourceType.MAGNET,
            DownloadSourceType.TORRENT_FILE -> torrentEngine.cancel(taskId)
            DownloadSourceType.DIRECT_HTTP -> directHttpDownloader.cancelOrPause(taskId)
            DownloadSourceType.YT_DLP,
            DownloadSourceType.HLS_M3U8,
            DownloadSourceType.DASH_MPD -> ytDlpEngine.cancelAndCleanup(taskId)
        }
    }

    override suspend fun updateYtDlp(): Result<String> = ytDlpEngine.updateYtDlp()

    override suspend fun autoUpdateYtDlpIfEnabled(): Result<String> = ytDlpEngine.autoUpdateIfEnabled()

    override suspend fun postProcessCompletedFile(task: DownloadTask, file: File): String {
        val matchingRule = resolveMatchingAutoArchiveRule(task)
        val shouldKeepLocal = matchingRule == null || !task.deleteLocalAfterArchive
        if ((task.saveToGallery || matchingRule?.syncToGalleryIfKept == true) && shouldKeepLocal) {
            MediaStoreExporter.exportToMediaStore(context, file)
        }
        if (matchingRule != null) {
            appContainer.repositories.downloads.updateStatus(
                taskId = task.id,
                status = DownloadStatus.ARCHIVING,
                outputPath = file.absolutePath,
            )
            appContainer.cloudSyncBridge.triggerAutoArchive(
                taskId = task.id,
                localPath = file.absolutePath,
                ruleId = matchingRule.id,
            )
        }
        return file.absolutePath
    }

    private suspend fun resolveMatchingAutoArchiveRule(task: DownloadTask): AutoArchiveRule? {
        val rules = appContainer.repositories.autoArchive.observeRules().first()
        task.autoArchiveRuleId?.let { explicitId ->
            rules.firstOrNull { it.id == explicitId }?.let { return it }
        }
        return rules.firstOrNull { rule ->
            rule.enabled && (rule.sourceFilterTypes.isEmpty() || task.sourceType in rule.sourceFilterTypes)
        }
    }
}
