package com.flowbox.feature.downloads

import android.content.Context
import android.os.Process
import android.webkit.CookieManager
import com.flowbox.core.data.CookieRepository
import com.flowbox.core.data.PlayableStreamResolution
import com.flowbox.core.data.SettingsRepository
import com.flowbox.core.model.DownloadRequest
import com.flowbox.core.model.DownloadSourceType
import com.flowbox.core.model.MediaFormatOption
import com.flowbox.core.model.MediaInfo
import com.flowbox.core.model.PlaylistEntry
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.mapper.VideoFormat
import com.yausername.youtubedl_android.mapper.VideoInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class EngineProgressSnapshot(
    val progress: Float,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val etaSeconds: Long?,
    val outputPath: String? = null,
    val readyForStreaming: Boolean = false,
    val streamBufferPercent: Float = 0f,
    val isMerging: Boolean = false,
)

internal class DownloadSpeedSmoother(
    private val alpha: Double = 0.35,
) {
    private var smoothedBytesPerSec: Double = -1.0

    fun update(rawBytesPerSec: Long): Long {
        if (rawBytesPerSec <= 0L) {
            if (smoothedBytesPerSec > 0.0) {
                smoothedBytesPerSec *= 0.5
                return smoothedBytesPerSec.toLong().takeIf { it >= 1024L } ?: 0L
            }
            return 0L
        }
        smoothedBytesPerSec = if (smoothedBytesPerSec < 0.0) {
            rawBytesPerSec.toDouble()
        } else {
            alpha * rawBytesPerSec + (1.0 - alpha) * smoothedBytesPerSec
        }
        return smoothedBytesPerSec.toLong().coerceAtLeast(1L)
    }
}

internal data class YtDlpExtractionPlan(
    val playerClient: String? = null,
    val useCookies: Boolean = true,
    val useRemoteEjs: Boolean = false,
)

internal data class YtDlpUpdateOutcome(
    val version: String,
    val updated: Boolean,
)

/**
 * Coordinates single-flight yt-dlp core updates for startup checks, manual updates, and
 * one-shot retry after extraction/download failure while staying non-blocking when offline.
 */
internal class YtDlpAutoUpdateCoordinator(
    private val settingsRepository: SettingsRepository,
    private val isNetworkAvailable: () -> Boolean,
    private val performUpdate: suspend () -> YtDlpUpdateOutcome,
    private val shouldSkipErrorRetry: (Throwable) -> Boolean = { false },
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val cooldownMillis: Long = 5 * 60_000L,
    private val startupTimeoutMillis: Long = 20_000L,
    private val retryTimeoutMillis: Long = 15_000L,
    private val manualTimeoutMillis: Long = 45_000L,
) {
    private val updateScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlightLock = Any()

    @Volatile
    private var inFlightUpdate: CompletableDeferred<Result<YtDlpUpdateOutcome>>? = null

    @Volatile
    private var updateGeneration: Int = 0

    @Volatile
    private var lastUpdateCheckMillis: Long = 0L

    fun currentGeneration(): Int = updateGeneration

    suspend fun autoUpdateIfEnabled(): Result<String> = withContext(Dispatchers.IO) {
        val enabled = runCatching { settingsRepository.getSettings().autoUpdateYtDlp }.getOrDefault(true)
        if (!enabled) return@withContext Result.success("disabled")
        if (!isNetworkAvailable()) return@withContext Result.success("offline")
        val now = clockMillis()
        if (lastUpdateCheckMillis > 0L && (now - lastUpdateCheckMillis) < cooldownMillis) {
            return@withContext Result.success("cooldown")
        }
        val outcomeResult = withTimeoutOrNull(startupTimeoutMillis) {
            startOrJoinUpdate().await()
        } ?: return@withContext Result.failure(IllegalStateException("yt-dlp 背景更新逾時"))
        outcomeResult.map { it.version }
    }

    suspend fun updateManual(): Result<String> = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable()) {
            return@withContext Result.failure(IllegalStateException("目前無網路連線，暫用內建核心繼續運作"))
        }
        val outcomeResult = withTimeoutOrNull(manualTimeoutMillis) {
            startOrJoinUpdate().await()
        } ?: return@withContext Result.failure(IllegalStateException("更新連線逾時，請稍後再試"))
        outcomeResult.map { it.version }
    }

    suspend fun tryAutoUpdateBeforeRetry(
        generationBefore: Int,
        error: Throwable,
    ): Boolean {
        if (error is CancellationException || shouldSkipErrorRetry(error)) return false
        val enabled = runCatching { settingsRepository.getSettings().autoUpdateYtDlp }.getOrDefault(true)
        if (!enabled) return false
        if (!isNetworkAvailable()) return false
        if (updateGeneration > generationBefore) return true

        val existingInFlight = synchronized(inFlightLock) { inFlightUpdate }
        if (existingInFlight == null &&
            lastUpdateCheckMillis > 0L &&
            (clockMillis() - lastUpdateCheckMillis) < cooldownMillis
        ) {
            return false
        }

        val outcome = withTimeoutOrNull(retryTimeoutMillis) {
            startOrJoinUpdate().await()
        }?.getOrNull()
        return (outcome?.updated == true) || (updateGeneration > generationBefore)
    }

    suspend fun <T> runWithAutoUpdateRetry(block: suspend () -> Result<T>): Result<T> {
        val genBefore = currentGeneration()
        val firstResult = block()
        val firstErr = firstResult.exceptionOrNull() ?: return firstResult
        if (firstErr is CancellationException) throw firstErr
        if (!tryAutoUpdateBeforeRetry(genBefore, firstErr)) {
            return firstResult
        }
        return block()
    }

    private fun startOrJoinUpdate(): CompletableDeferred<Result<YtDlpUpdateOutcome>> {
        synchronized(inFlightLock) {
            val active = inFlightUpdate
            if (active != null && active.isActive) {
                return active
            }
            val created = CompletableDeferred<Result<YtDlpUpdateOutcome>>()
            inFlightUpdate = created
            updateScope.launch {
                val result = runCatching {
                    val outcome = performUpdate()
                    val now = clockMillis()
                    lastUpdateCheckMillis = now
                    if (outcome.updated) {
                        updateGeneration += 1
                    }
                    settingsRepository.updateYtDlpVersion(outcome.version, now)
                    outcome
                }
                synchronized(inFlightLock) {
                    if (inFlightUpdate === created) {
                        inFlightUpdate = null
                    }
                }
                created.complete(result)
            }
            return created
        }
    }
}

class YtDlpEngine internal constructor(
    private val context: Context,
    private val cookieRepository: CookieRepository,
    private val settingsRepository: SettingsRepository,
    private val webViewCookieReader: (String) -> String?,
    private val preferredClientReader: () -> String? = {
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_FASTEST_YOUTUBE_CLIENT, null)
        }.getOrNull()
    },
    private val preferredClientWriter: (String) -> Unit = { clientKey ->
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_FASTEST_YOUTUBE_CLIENT, clientKey)
                .apply()
        }
    },
    private val isNetworkAvailableProvider: () -> Boolean = {
        NetworkGuard.isNetworkAvailable(context.applicationContext)
    },
) {
    constructor(
        context: Context,
        cookieRepository: CookieRepository,
        settingsRepository: SettingsRepository,
    ) : this(
        context = context,
        cookieRepository = cookieRepository,
        settingsRepository = settingsRepository,
        webViewCookieReader = ::defaultWebViewCookieReader,
    )

    private data class ActiveProcessEntry(
        val processId: String,
        val workDirMarker: String,
    )

    private data class ResolvedCookieBundle(
        val cookieHeader: String?,
        val netscapeFile: File?,
    )

    private val appContext = context.applicationContext
    private val initMutex = Mutex()

    @Volatile
    private var initialized = false

    @Volatile
    private var aria2cInitialized = false

    private val activeProcesses = ConcurrentHashMap<String, ActiveProcessEntry>()

    private val autoUpdater = YtDlpAutoUpdateCoordinator(
        settingsRepository = settingsRepository,
        isNetworkAvailable = isNetworkAvailableProvider,
        performUpdate = {
            ensureInitialized().getOrThrow()
            val status = runCatching {
                YoutubeDL.getInstance().updateYoutubeDL(appContext, YoutubeDL.UpdateChannel._NIGHTLY)
            }.getOrElse {
                YoutubeDL.getInstance().updateYoutubeDL(appContext, YoutubeDL.UpdateChannel._STABLE)
            }
            val version = YoutubeDL.getInstance().version(appContext).orEmpty().ifBlank { "updated" }
            YtDlpUpdateOutcome(
                version = version,
                updated = status == YoutubeDL.UpdateStatus.DONE,
            )
        },
        shouldSkipErrorRetry = { err ->
            err is WifiOnlyPausedException || isExplicitRateLimit429(collectErrorMessages(err))
        },
    )

    suspend fun ensureInitialized(): Result<Unit> = withContext(Dispatchers.IO) {
        if (initialized) return@withContext Result.success(Unit)
        initMutex.withLock {
            if (initialized) return@withLock Result.success(Unit)
            runCatching {
                YoutubeDL.getInstance().init(appContext)
                FFmpeg.getInstance().init(appContext)
                aria2cInitialized = runCatching {
                    Aria2c.getInstance().init(appContext)
                    true
                }.getOrDefault(false)
                initialized = true
            }
        }
    }

    suspend fun analyzeUrl(
        url: String,
        cookieHeader: String? = null,
        customHeaders: Map<String, String> = emptyMap(),
    ): Result<MediaInfo> =
        withContext(Dispatchers.IO) {
            val rawSafeUrl = runCatching { DownloadSecuritySanitizer.validateHttpOrHttpsUrl(url) }
                .getOrElse { return@withContext Result.failure(it) }
            val safeUrl = normalizePlatformUrl(rawSafeUrl)
            ensureInitialized().getOrElse { return@withContext Result.failure(it) }

            val cookieBundle = prepareCookieBundle(safeUrl, cookieHeader)
            try {
                val hasCookies = cookieBundle.netscapeFile != null || !cookieBundle.cookieHeader.isNullOrBlank()
                val cachedClient = if (SourceClassifier.isYouTubeUrl(safeUrl)) {
                    runCatching { preferredClientReader() }.getOrNull()
                } else {
                    null
                }
                val plans = buildFallbackPlans(
                    url = safeUrl,
                    hasCookies = hasCookies,
                    preferredClient = cachedClient,
                )

                val primaryResult = autoUpdater.runWithAutoUpdateRetry {
                    executeAnalyzeOnce(safeUrl, cookieBundle, plans, customHeaders)
                }
                if (primaryResult.isSuccess) {
                    return@withContext primaryResult
                }
                val directFallback = tryDirectPlatformFallback(safeUrl, cookieBundle.cookieHeader)
                if (directFallback != null) {
                    return@withContext Result.success(
                        MediaInfo(
                            url = safeUrl,
                            title = directFallback.title,
                            uploader = directFallback.uploader,
                            durationSeconds = directFallback.durationSeconds,
                            thumbnailUrl = directFallback.thumbnailUrl,
                            sourceType = SourceClassifier.classifySourceType(safeUrl),
                            availableFormats = MediaFormatOption.DEFAULT_QUICK_PRESETS,
                            subtitleLanguages = emptyList(),
                        ),
                    )
                }
                primaryResult
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Result.failure(IllegalStateException(extractFriendlyYtDlpError(t), t))
            } finally {
                cookieBundle.netscapeFile?.delete()
            }
        }

    private fun executeAnalyzeOnce(
        safeUrl: String,
        cookieBundle: ResolvedCookieBundle,
        plans: List<YtDlpExtractionPlan>,
        customHeaders: Map<String, String>,
    ): Result<MediaInfo> {
        if (SourceClassifier.isPlaylistUrl(safeUrl)) {
            val playlistResult = analyzePlaylistWithFallback(safeUrl, cookieBundle, plans, customHeaders)
            val info = playlistResult.getOrNull()
            if (info != null && (info.isPlaylist || !SourceClassifier.hasVideoAndPlaylistParams(safeUrl))) {
                return playlistResult
            }
            // For watch?v=...&list=... that yielded <=1 playlist entry, fall back to single-video extraction.
            val singleUrl = if (SourceClassifier.hasVideoAndPlaylistParams(safeUrl)) {
                SourceClassifier.stripListParameter(safeUrl)
            } else {
                safeUrl
            }
            val singleResult = analyzeSingleVideoWithFallback(singleUrl, cookieBundle, plans, customHeaders)
            return if (singleResult.isSuccess) singleResult else playlistResult
        }

        return analyzeSingleVideoWithFallback(safeUrl, cookieBundle, plans, customHeaders)
    }

    suspend fun resolvePlayableStream(
        url: String,
        cookieHeader: String? = null,
    ): Result<PlayableStreamResolution> = withContext(Dispatchers.IO) {
        val rawUrl = url.trim()
        val targetUrl = if (SourceClassifier.hasVideoAndPlaylistParams(rawUrl)) {
            SourceClassifier.stripListParameter(rawUrl)
        } else {
            rawUrl
        }
        val rawSafeUrl = runCatching { DownloadSecuritySanitizer.validateHttpOrHttpsUrl(targetUrl) }
            .getOrElse { return@withContext Result.failure(it) }
        val safeUrl = normalizePlatformUrl(rawSafeUrl)
        ensureInitialized().getOrElse { return@withContext Result.failure(it) }

        val cookieBundle = prepareCookieBundle(safeUrl, cookieHeader)
        try {
            val hasCookies = cookieBundle.netscapeFile != null || !cookieBundle.cookieHeader.isNullOrBlank()
            val cachedClient = if (SourceClassifier.isYouTubeUrl(safeUrl)) {
                runCatching { preferredClientReader() }.getOrNull()
            } else {
                null
            }
            val plans = buildFallbackPlans(
                url = safeUrl,
                hasCookies = hasCookies,
                preferredClient = cachedClient,
            )
            val primary = autoUpdater.runWithAutoUpdateRetry {
                resolvePlayableStreamOnce(safeUrl, cookieBundle, plans)
            }
            if (primary.isSuccess) return@withContext primary
            val directFallback = tryDirectPlatformFallback(safeUrl, cookieBundle.cookieHeader)
            if (directFallback != null) {
                return@withContext Result.success(
                    PlayableStreamResolution(
                        streamUrl = directFallback.streamUrl,
                        title = directFallback.title,
                        thumbnailUrl = directFallback.thumbnailUrl,
                        durationMs = (directFallback.durationSeconds ?: 0L) * 1000L,
                        httpHeaders = directFallback.httpHeaders,
                    ),
                )
            }
            primary
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(IllegalStateException(extractFriendlyYtDlpError(t), t))
        } finally {
            cookieBundle.netscapeFile?.delete()
        }
    }

    private fun resolvePlayableStreamOnce(
        safeUrl: String,
        cookieBundle: ResolvedCookieBundle,
        plans: List<YtDlpExtractionPlan>,
    ): Result<PlayableStreamResolution> {
        var lastError: Throwable? = null
        for ((idx, plan) in plans.withIndex()) {
            val request = YoutubeDLRequest(listOf("--", safeUrl)).apply {
                addOption("--no-playlist")
                addOption("--format", "best[acodec!=none][vcodec!=none][ext=mp4]/best[acodec!=none][vcodec!=none]/best[acodec!=none]/best")
                applyCommonYtDlpOptions(this, plan, cookieBundle)
            }
            try {
                val info = YoutubeDL.getInstance().getInfo(request)
                val resolved = selectPlayableStreamResolution(
                    info = info,
                    sourceUrl = safeUrl,
                    cookieHeader = cookieBundle.cookieHeader,
                )
                if (resolved != null) {
                    if (SourceClassifier.isYouTubeUrl(safeUrl)) {
                        preferredClientWriter(plan.playerClient ?: DEFAULT_CLIENT_TOKEN)
                    }
                    return Result.success(resolved)
                }
                lastError = IllegalStateException("找不到可播放的串流位址")
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastError = t
                val rawMessages = collectErrorMessages(t)
                if (!shouldFallbackForError(rawMessages) || idx == plans.lastIndex) {
                    return Result.failure(IllegalStateException(extractFriendlyYtDlpError(t), t))
                }
            }
        }
        val err = lastError ?: IllegalStateException("無法解析播放串流")
        return Result.failure(IllegalStateException(extractFriendlyYtDlpError(err), err))
    }

    suspend fun download(
        taskId: String,
        request: DownloadRequest,
        outputDirectory: File,
        speedLimitKbps: Int,
        threadCount: Int = 4,
        onProgress: suspend (EngineProgressSnapshot) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        val rawSafeUrl = runCatching { DownloadSecuritySanitizer.validateHttpOrHttpsUrl(request.url) }
            .getOrElse { return@withContext Result.failure(it) }
        val normalizedInputUrl = normalizePlatformUrl(rawSafeUrl)
        val safeUrl = if (SourceClassifier.hasVideoAndPlaylistParams(normalizedInputUrl)) {
            SourceClassifier.stripListParameter(normalizedInputUrl)
        } else {
            normalizedInputUrl
        }
        ensureInitialized().getOrElse { return@withContext Result.failure(it) }
        outputDirectory.mkdirs()

        val workDir = resolveIsolatedWorkDir(appContext.cacheDir, taskId)
        val requestedThreads = (request.threadCount ?: threadCount).coerceIn(1, 32)
        val safeConcurrentFrags = safeConcurrentFragments(safeUrl, request.sourceType, requestedThreads)
        val cookieBundle = prepareCookieBundle(safeUrl, request.cookieHeader)
        val pausedForWifi = AtomicBoolean(false)

        try {
            val format = request.formatOption
            val container = format.container.lowercase(Locale.ROOT)
                .takeIf { it in ALLOWED_CONTAINERS }
                ?: "mp4"
            val safeFormatSelector = normalizeFormatSelector(format, request.sourceType)
            val safeSubLang = DownloadSecuritySanitizer.sanitizeSubtitleLanguage(request.subtitleLanguage)

            var allowSubtitles = !safeSubLang.isNullOrBlank() && !format.audioOnly
            var allowThumbnail = request.embedThumbnail && container != "webm" && container !in setOf("opus", "wav")
            var allowMetadata = request.embedMetadata
            var allowAria2c = aria2cInitialized &&
                request.sourceType == DownloadSourceType.YT_DLP &&
                requestedThreads > 1
            val aria2Threads = requestedThreads.coerceIn(2, 16)
            var mergeContainerOverride = if (!format.audioOnly && container in setOf("mp4", "mkv", "webm")) {
                container
            } else {
                null
            }

            val hasCookies = cookieBundle.netscapeFile != null || !cookieBundle.cookieHeader.isNullOrBlank()
            val cachedClient = if (SourceClassifier.isYouTubeUrl(safeUrl)) {
                runCatching { preferredClientReader() }.getOrNull()
            } else {
                null
            }
            val plans = buildFallbackPlans(
                url = safeUrl,
                hasCookies = hasCookies,
                preferredClient = cachedClient,
            )

            suspend fun runDownloadAttempt(): Result<File> {
                var attemptAllowSubtitles = allowSubtitles
                var attemptAllowThumbnail = allowThumbnail
                var attemptAllowMetadata = allowMetadata
                var attemptAllowAria2c = allowAria2c
                var attemptMergeContainerOverride = mergeContainerOverride
                var lastError: Throwable? = null
                var attemptCounter = 0

                for ((planIdx, plan) in plans.withIndex()) {
                    var innerRetries = 0
                    while (innerRetries < MAX_NON_FATAL_RETRIES_PER_PLAN) {
                        if (!currentCoroutineContext().isActive) {
                            throw CancellationException("Download cancelled")
                        }
                        if (pausedForWifi.get()) {
                            throw WifiOnlyPausedException()
                        }

                        attemptCounter++
                        val attemptProcessId = "ytdlp_${taskId}_${attemptCounter}_${UUID.randomUUID().toString().take(6)}"
                        activeProcesses[taskId] = ActiveProcessEntry(attemptProcessId, workDir.name)
                        workDir.mkdirs()

                        val markerFileSetBefore = workDir.listFiles()?.map { it.absolutePath }?.toSet().orEmpty()
                        val outputTemplate = buildOutputTemplate(workDir, request.title)
                        val ytRequest = buildDownloadYtRequest(
                            safeUrl = safeUrl,
                            outputTemplate = outputTemplate,
                            formatSelector = safeFormatSelector,
                            audioOnly = format.audioOnly,
                            container = container,
                            mergeContainer = attemptMergeContainerOverride,
                            safeConcurrentFragments = safeConcurrentFrags,
                            useAria2c = attemptAllowAria2c,
                            aria2Threads = aria2Threads,
                            speedLimitKbps = speedLimitKbps,
                            allowSubtitles = attemptAllowSubtitles,
                            safeSubLang = safeSubLang,
                            allowThumbnail = attemptAllowThumbnail,
                            allowMetadata = attemptAllowMetadata,
                            plan = plan,
                            cookieBundle = cookieBundle,
                            customHeaders = request.customHeaders,
                        )

                        var lastEmittedMs = 0L
                        var capturedDestPath: String? = null
                        var estimatedTotalBytes = format.estimatedBytes ?: 0L
                        var mergingEmitted = false
                        val speedSmoother = DownloadSpeedSmoother()

                        val attemptOutcome = try {
                            val response = YoutubeDL.getInstance().execute(ytRequest, attemptProcessId) { progress, etaSeconds, line ->
                                if (pausedForWifi.get()) return@execute
                                val lineText = line.orEmpty()
                                parseDestinationPath(lineText)?.let { path -> capturedDestPath = path }
                                val parsedTotal = parseTotalBytes(lineText)
                                if (parsedTotal > 0L) estimatedTotalBytes = parsedTotal
                                val parsedSpeed = parseSpeedBytesPerSec(lineText)
                                val lineIsMerging = isMergingLine(lineText)
                                val enteredMerging = lineIsMerging && !mergingEmitted
                                if (lineIsMerging) mergingEmitted = true

                                val parsedAria2Progress = parseAria2ProgressFraction(lineText)
                                val normalizedProgress = when {
                                    progress >= 0f -> (progress / 100f).coerceIn(0f, 1f)
                                    parsedAria2Progress != null -> parsedAria2Progress
                                    else -> 0f
                                }
                                val effectiveProgress = if (mergingEmitted) maxOf(normalizedProgress, 0.99f) else normalizedProgress
                                val progressBytes = if (estimatedTotalBytes > 0L) {
                                    (estimatedTotalBytes * effectiveProgress).toLong()
                                } else {
                                    0L
                                }
                                val downloaded = if (progressBytes > 0L) {
                                    progressBytes
                                } else {
                                    workDir.listFiles()?.sumOf { f -> if (f.isFile) f.length() else 0L } ?: 0L
                                }
                                val now = System.currentTimeMillis()
                                if (enteredMerging || now - lastEmittedMs >= 1_000L || progress >= 99.5f) {
                                    lastEmittedMs = now
                                    val smoothedSpeed = if (mergingEmitted) 0L else speedSmoother.update(parsedSpeed)
                                    val smoothedEta = if (mergingEmitted) {
                                        null
                                    } else if (smoothedSpeed > 0L && estimatedTotalBytes > downloaded) {
                                        (estimatedTotalBytes - downloaded) / smoothedSpeed
                                    } else {
                                        etaSeconds.takeIf { it >= 0L }
                                    }
                                    kotlinx.coroutines.runBlocking {
                                        val settings = settingsRepository.getSettings()
                                        if (NetworkGuard.shouldPauseForWifiOnly(appContext, settings)) {
                                            if (pausedForWifi.compareAndSet(false, true)) {
                                                cancelOrPause(taskId)
                                            }
                                            return@runBlocking
                                        }
                                        onProgress(
                                            EngineProgressSnapshot(
                                                progress = effectiveProgress,
                                                downloadedBytes = downloaded,
                                                totalBytes = estimatedTotalBytes,
                                                speedBytesPerSec = smoothedSpeed,
                                                etaSeconds = smoothedEta,
                                                outputPath = capturedDestPath,
                                                isMerging = mergingEmitted,
                                            ),
                                        )
                                    }
                                }
                            }

                            if (pausedForWifi.get()) {
                                throw WifiOnlyPausedException()
                            }

                            val producedFile = resolveFinalOutputFile(
                                outputDirectory = workDir,
                                capturedDestPath = capturedDestPath,
                                expectedExt = attemptMergeContainerOverride ?: container,
                                previousFiles = markerFileSetBefore,
                                stdout = response.out,
                            ) ?: throw IllegalStateException("yt-dlp 下載完成但找不到輸出檔案")

                            val finalFile = moveOutputToTargetDir(producedFile, outputDirectory)
                            workDir.deleteRecursively()
                            if (SourceClassifier.isYouTubeUrl(safeUrl)) {
                                preferredClientWriter(plan.playerClient ?: DEFAULT_CLIENT_TOKEN)
                            }
                            return Result.success(finalFile)
                        } catch (ce: CancellationException) {
                            cancelOrPause(taskId)
                            throw ce
                        } catch (wifi: WifiOnlyPausedException) {
                            throw wifi
                        } catch (canceled: YoutubeDL.CanceledException) {
                            if (pausedForWifi.get()) {
                                throw WifiOnlyPausedException()
                            }
                            throw CancellationException("yt-dlp task cancelled", canceled)
                        } catch (t: Throwable) {
                            if (pausedForWifi.get()) {
                                throw WifiOnlyPausedException()
                            }
                            t
                        }

                        lastError = attemptOutcome
                        val rawMessages = collectErrorMessages(attemptOutcome)

                        when {
                            attemptAllowAria2c && isAria2cError(rawMessages) -> {
                                attemptAllowAria2c = false
                                innerRetries++
                            }
                            attemptAllowSubtitles && isSubtitleError(rawMessages) -> {
                                attemptAllowSubtitles = false
                                innerRetries++
                            }
                            attemptAllowThumbnail && isThumbnailOrEmbedError(rawMessages) -> {
                                attemptAllowThumbnail = false
                                innerRetries++
                            }
                            attemptAllowMetadata && isThumbnailOrEmbedError(rawMessages) -> {
                                attemptAllowMetadata = false
                                innerRetries++
                            }
                            !format.audioOnly && attemptMergeContainerOverride == "mp4" && isContainerMuxError(rawMessages) -> {
                                attemptMergeContainerOverride = "mkv"
                                innerRetries++
                            }
                            attemptAllowSubtitles && isContainerMuxError(rawMessages) -> {
                                attemptAllowSubtitles = false
                                innerRetries++
                            }
                            attemptAllowThumbnail && isContainerMuxError(rawMessages) -> {
                                attemptAllowThumbnail = false
                                innerRetries++
                            }
                            shouldFallbackForError(rawMessages) && planIdx < plans.lastIndex -> {
                                break
                            }
                            else -> {
                                val friendly = extractFriendlyYtDlpError(attemptOutcome)
                                return Result.failure(IllegalStateException(friendly, attemptOutcome))
                            }
                        }
                    }
                }

                val finalErr = lastError ?: IllegalStateException("yt-dlp 下載失敗")
                return Result.failure(IllegalStateException(extractFriendlyYtDlpError(finalErr), finalErr))
            }

            val primaryResult = autoUpdater.runWithAutoUpdateRetry { runDownloadAttempt() }
            if (primaryResult.isSuccess) {
                return@withContext primaryResult
            }
            val directFallback = tryDirectPlatformFallback(safeUrl, cookieBundle.cookieHeader)
            if (directFallback != null) {
                val directDownload = downloadDirectFallbackStream(
                    taskId = taskId,
                    fallback = directFallback,
                    requestedTitle = request.title,
                    outputDirectory = outputDirectory,
                    pausedForWifi = pausedForWifi,
                    onProgress = onProgress,
                )
                if (directDownload.isSuccess) {
                    return@withContext directDownload
                }
            }
            primaryResult
        } catch (ce: CancellationException) {
            cancelOrPause(taskId)
            throw ce
        } catch (wifi: WifiOnlyPausedException) {
            Result.failure(wifi)
        } catch (t: Throwable) {
            val friendly = extractFriendlyYtDlpError(t)
            Result.failure(IllegalStateException(friendly, t))
        } finally {
            activeProcesses.remove(taskId)
            cookieBundle.netscapeFile?.delete()
        }
    }

    fun cancelOrPause(taskId: String): Boolean {
        val entry = activeProcesses.remove(taskId) ?: return false
        return terminateProcessTree(entry.processId, entry.workDirMarker)
    }

    fun cancelAndCleanup(taskId: String): Boolean {
        val stopped = cancelOrPause(taskId)
        val workDir = resolveIsolatedWorkDir(appContext.cacheDir, taskId, createIfMissing = false)
        if (workDir.exists()) {
            workDir.deleteRecursively()
        }
        return stopped
    }

    suspend fun updateYtDlp(): Result<String> = autoUpdater.updateManual()

    suspend fun autoUpdateIfEnabled(): Result<String> = autoUpdater.autoUpdateIfEnabled()

    private fun analyzeSingleVideoWithFallback(
        safeUrl: String,
        cookieBundle: ResolvedCookieBundle,
        plans: List<YtDlpExtractionPlan>,
        customHeaders: Map<String, String> = emptyMap(),
    ): Result<MediaInfo> {
        var lastError: Throwable? = null
        for ((idx, plan) in plans.withIndex()) {
            val request = YoutubeDLRequest(listOf("--", safeUrl)).apply {
                addOption("--no-playlist")
                applyCommonYtDlpOptions(this, plan, cookieBundle, safeUrl, customHeaders)
            }
            try {
                val info = YoutubeDL.getInstance().getInfo(request)
                if (SourceClassifier.isYouTubeUrl(safeUrl)) {
                    preferredClientWriter(plan.playerClient ?: DEFAULT_CLIENT_TOKEN)
                }
                return Result.success(mapVideoInfo(safeUrl, info))
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastError = t
                val rawMessages = collectErrorMessages(t)
                if (!shouldFallbackForError(rawMessages) || idx == plans.lastIndex) {
                    return Result.failure(IllegalStateException(extractFriendlyYtDlpError(t), t))
                }
            }
        }
        val err = lastError ?: IllegalStateException("無法解析影片資訊")
        return Result.failure(IllegalStateException(extractFriendlyYtDlpError(err), err))
    }

    private fun analyzePlaylistWithFallback(
        safeUrl: String,
        cookieBundle: ResolvedCookieBundle,
        plans: List<YtDlpExtractionPlan>,
        customHeaders: Map<String, String> = emptyMap(),
    ): Result<MediaInfo> {
        val listId = SourceClassifier.extractPlaylistId(safeUrl)
        val candidateUrls = buildList {
            add(safeUrl)
            val canonical = SourceClassifier.buildCanonicalPlaylistUrl(safeUrl)
            if (!canonical.isNullOrBlank() &&
                canonical != safeUrl &&
                (listId == null || !listId.startsWith("RD", ignoreCase = true))
            ) {
                add(canonical)
            }
        }

        var lastError: Throwable? = null
        for (targetUrl in candidateUrls) {
            for ((idx, plan) in plans.withIndex()) {
                val req = YoutubeDLRequest(listOf("--", targetUrl)).apply {
                    addOption("--flat-playlist")
                    addOption("--dump-single-json")
                    addOption("--playlist-end", PLAYLIST_ANALYSIS_LIMIT)
                    applyCommonYtDlpOptions(this, plan, cookieBundle, targetUrl, customHeaders)
                }
                try {
                    val resp = YoutubeDL.getInstance().execute(req)
                    val parsed = parsePlaylistResponse(safeUrl, resp.out)
                    if (parsed != null) {
                        if (SourceClassifier.isYouTubeUrl(safeUrl)) {
                            preferredClientWriter(plan.playerClient ?: DEFAULT_CLIENT_TOKEN)
                        }
                        return Result.success(parsed)
                    }
                    lastError = IllegalStateException("播放清單或頻道沒有可下載項目")
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    lastError = t
                    val rawMessages = collectErrorMessages(t)
                    if (!shouldFallbackForError(rawMessages) || idx == plans.lastIndex) {
                        break
                    }
                }
            }
        }
        val err = lastError ?: IllegalStateException("播放清單或頻道解析失敗")
        return Result.failure(IllegalStateException(extractFriendlyYtDlpError(err), err))
    }

    private fun parsePlaylistResponse(sourceUrl: String, stdout: String): MediaInfo? {
        val jsonText = extractJsonPayload(stdout) ?: return null
        val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
        val entriesJson = root.optJSONArray("entries")
        if (entriesJson == null) {
            val singleTitle = root.optNonNullString("title") ?: return null
            val singleUrl = root.optNonNullString("webpage_url") ?: sourceUrl
            return MediaInfo(
                url = singleUrl,
                title = singleTitle,
                uploader = root.optNonNullString("uploader"),
                durationSeconds = root.optDouble("duration").takeIf { !it.isNaN() && it > 0.0 }?.toLong(),
                thumbnailUrl = extractJsonThumbnail(root),
                sourceType = SourceClassifier.classifySourceType(singleUrl),
                availableFormats = MediaFormatOption.DEFAULT_QUICK_PRESETS,
                subtitleLanguages = listOf("zh-Hant", "zh-Hans", "en"),
                isPlaylist = false,
            )
        }

        val baseUri = runCatching { URI(sourceUrl) }.getOrNull()
        val entries = buildList {
            for (i in 0 until entriesJson.length()) {
                val obj = entriesJson.optJSONObject(i) ?: continue
                val entryId = obj.optNonNullString("id").orEmpty()
                val rawEntryUrl = obj.optNonNullString("webpage_url")
                    ?: obj.optNonNullString("url")
                    ?: ""
                val resolvedUrl = resolvePlaylistEntryUrl(
                    sourceUrl = sourceUrl,
                    baseUri = baseUri,
                    rawEntryUrl = rawEntryUrl,
                    entryId = entryId,
                ) ?: continue
                val validatedUrl = runCatching {
                    DownloadSecuritySanitizer.validateHttpOrHttpsUrl(resolvedUrl)
                }.getOrNull() ?: continue

                add(
                    PlaylistEntry(
                        id = entryId.ifBlank { "entry_$i" },
                        title = obj.optNonNullString("title") ?: "項目 ${i + 1}",
                        url = validatedUrl,
                        durationSeconds = obj.optDouble("duration").takeIf { !it.isNaN() && it > 0.0 }?.toLong(),
                        thumbnailUrl = extractJsonThumbnail(obj),
                        selected = true,
                    ),
                )
            }
        }
        if (entries.isEmpty()) return null
        return MediaInfo(
            url = sourceUrl,
            title = root.optNonNullString("title") ?: "播放清單 (${entries.size})",
            uploader = root.optNonNullString("uploader") ?: root.optNonNullString("channel"),
            thumbnailUrl = extractJsonThumbnail(root) ?: entries.firstOrNull()?.thumbnailUrl,
            sourceType = SourceClassifier.classifySourceType(sourceUrl),
            availableFormats = MediaFormatOption.DEFAULT_QUICK_PRESETS,
            subtitleLanguages = listOf("zh-Hant", "zh-Hans", "en"),
            isPlaylist = entries.size > 1,
            playlistEntries = entries,
        )
    }

    private fun extractJsonThumbnail(obj: JSONObject): String? {
        val direct = obj.optNonNullString("thumbnail")
        if (direct != null) return direct
        val thumbs = obj.optJSONArray("thumbnails") ?: return null
        for (i in thumbs.length() - 1 downTo 0) {
            val candidate = thumbs.optJSONObject(i)?.optNonNullString("url")
            if (candidate != null) return candidate
        }
        return null
    }

    private fun JSONObject.optNonNullString(key: String): String? {
        if (isNull(key)) return null
        return optString(key).trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    private fun applyCommonYtDlpOptions(
        request: YoutubeDLRequest,
        plan: YtDlpExtractionPlan,
        cookieBundle: ResolvedCookieBundle,
        safeUrl: String = "",
        customHeaders: Map<String, String> = emptyMap(),
    ) {
        val cacheDir = File(appContext.cacheDir, "ytdlp-cache").apply { mkdirs() }
        request.addOption("--cache-dir", cacheDir.absolutePath)
        request.addOption("--no-warnings")
        request.addOption("--geo-bypass")
        request.addOption("--socket-timeout", "15")
        request.addOption("--retries", "3")

        if (plan.useRemoteEjs) {
            request.addOption("--remote-components", "ejs:github")
        }
        if (!plan.playerClient.isNullOrBlank()) {
            request.addOption("--extractor-args", "youtube:player_client=${plan.playerClient}")
        } else if (SourceClassifier.isYouTubeUrl(safeUrl)) {
            request.addOption("--extractor-args", "youtube:player_client=default,-tv_downgraded,-tv")
        }
        if (plan.useCookies) {
            val cookieFile = cookieBundle.netscapeFile
            if (cookieFile != null && cookieFile.exists()) {
                request.addOption("--cookies", cookieFile.absolutePath)
            } else if (!cookieBundle.cookieHeader.isNullOrBlank()) {
                request.addOption("--add-header", "Cookie:${cookieBundle.cookieHeader}")
            }
        }
        if (SourceClassifier.isBilibiliUrl(safeUrl)) {
            request.addOption("--user-agent", DESKTOP_BROWSER_UA)
            request.addOption("--referer", "https://www.bilibili.com/")
            request.addOption("--add-header", "Accept-Language:zh-CN,zh;q=0.9,en;q=0.8")
        } else if (SourceClassifier.isFacebookUrl(safeUrl)) {
            request.addOption("--user-agent", DESKTOP_BROWSER_UA)
            request.addOption("--referer", "https://www.facebook.com/")
            request.addOption("--add-header", "Accept-Language:zh-TW,zh;q=0.9,en;q=0.8")
        }
        applyCustomHeadersToYtRequest(request, safeUrl, customHeaders)
    }

    private fun applyCustomHeadersToYtRequest(
        request: YoutubeDLRequest,
        safeUrl: String,
        customHeaders: Map<String, String>,
    ) {
        if (customHeaders.isEmpty()) return
        val overridePlatformUa = SourceClassifier.isYouTubeUrl(safeUrl) ||
            SourceClassifier.isBilibiliUrl(safeUrl) ||
            SourceClassifier.isFacebookUrl(safeUrl)
        val overridePlatformReferer = SourceClassifier.isBilibiliUrl(safeUrl) ||
            SourceClassifier.isFacebookUrl(safeUrl)
        customHeaders.forEach { (key, value) ->
            if (key.equals("Cookie", ignoreCase = true)) return@forEach
            if (key.equals("User-Agent", ignoreCase = true) && overridePlatformUa) {
                return@forEach
            }
            if (key.equals("Referer", ignoreCase = true) && overridePlatformReferer) {
                return@forEach
            }
            DownloadSecuritySanitizer.sanitizeHeaderPair(key, value)?.let { (k, v) ->
                if (k.equals("Referer", ignoreCase = true)) {
                    request.addOption("--referer", v)
                } else {
                    request.addOption("--add-header", "$k:$v")
                }
            }
        }
    }

    private fun buildDownloadYtRequest(
        safeUrl: String,
        outputTemplate: String,
        formatSelector: String,
        audioOnly: Boolean,
        container: String,
        mergeContainer: String?,
        safeConcurrentFragments: Int,
        useAria2c: Boolean = false,
        aria2Threads: Int = 8,
        speedLimitKbps: Int,
        allowSubtitles: Boolean,
        safeSubLang: String?,
        allowThumbnail: Boolean,
        allowMetadata: Boolean,
        plan: YtDlpExtractionPlan,
        cookieBundle: ResolvedCookieBundle,
        customHeaders: Map<String, String>,
    ): YoutubeDLRequest = YoutubeDLRequest(listOf("--", safeUrl)).apply {
        addOption("--no-playlist")
        applyCommonYtDlpOptions(this, plan, cookieBundle, safeUrl, customHeaders)
        addOption("-o", outputTemplate)
        addOption("--newline")
        addOption("--no-mtime")
        addOption("--skip-unavailable-fragments")
        addOption("--fragment-retries", "3")
        addOption("-f", formatSelector)
        addOption("--concurrent-fragments", safeConcurrentFragments)
        if (useAria2c) {
            val safeAria2 = aria2Threads.coerceIn(2, 16)
            addOption("--downloader", "libaria2c.so")
            addOption(
                "--downloader-args",
                "aria2c:-x $safeAria2 -s $safeAria2 -k 1M --file-allocation=none --max-connection-per-server=$safeAria2",
            )
        } else if (SourceClassifier.isYouTubeUrl(safeUrl)) {
            addOption("--http-chunk-size", "10M")
        }

        if (audioOnly || container in setOf("mp3", "m4a", "flac", "opus")) {
            // Skip unnecessary video codec/resolution sorting for fast audio extraction.
            addOption("-S", "abr,asr")
            addOption("-x")
            addOption("--audio-format", container)
        } else if (!mergeContainer.isNullOrBlank() && mergeContainer in setOf("mp4", "mkv", "webm")) {
            addOption("--merge-output-format", mergeContainer)
        }

        if (allowThumbnail) {
            addOption("--embed-thumbnail")
        }
        if (allowMetadata) {
            addOption("--embed-metadata")
        }
        if (allowSubtitles && !safeSubLang.isNullOrBlank()) {
            addOption("--write-subs")
            addOption("--write-auto-subs")
            addOption("--sub-langs", safeSubLang)
            if (mergeContainer != "webm") {
                addOption("--convert-subs", "srt")
                addOption("--embed-subs")
            }
        }
        if (speedLimitKbps > 0) {
            addOption("--limit-rate", "${speedLimitKbps}K")
        }
    }

    private fun mapVideoInfo(url: String, info: VideoInfo): MediaInfo {
        val formats = buildFormatOptions(info.formats.orEmpty(), info)
        return MediaInfo(
            url = url,
            title = info.title?.ifBlank { null } ?: SourceClassifier.inferTitleFromUrl(url),
            uploader = info.uploader?.ifBlank { null },
            durationSeconds = info.duration.takeIf { it > 0 }?.toLong(),
            thumbnailUrl = info.thumbnail?.ifBlank { null },
            sourceType = SourceClassifier.classifySourceType(url),
            availableFormats = formats,
            subtitleLanguages = listOf("zh-Hant", "en", "ja"),
            isPlaylist = false,
        )
    }

    internal fun buildFormatOptions(
        videoFormats: List<VideoFormat>,
        info: VideoInfo? = null,
    ): List<MediaFormatOption> {
        val result = mutableListOf<MediaFormatOption>()
        val bestVideoSize = videoFormats
            .filter { it.height > 0 }
            .maxByOrNull { it.height }
            ?.let { it.fileSize.takeIf { s -> s > 0 } ?: it.fileSizeApproximate.takeIf { s -> s > 0 } }
            ?: info?.fileSize?.takeIf { it > 0 }
            ?: info?.fileSizeApproximate?.takeIf { it > 0 }

        val p1080Size = videoFormats
            .filter { it.height in 900..1150 }
            .maxOfOrNull { it.fileSize.takeIf { s -> s > 0 } ?: it.fileSizeApproximate }
            ?.takeIf { it > 0 }
        val audioSize = videoFormats
            .filter { it.vcodec == "none" || it.height == 0 }
            .maxOfOrNull { it.fileSize.takeIf { s -> s > 0 } ?: it.fileSizeApproximate }
            ?.takeIf { it > 0 }
        val m4aSize = videoFormats
            .filter { (it.vcodec == "none" || it.height == 0) && it.ext.equals("m4a", ignoreCase = true) }
            .maxOfOrNull { it.fileSize.takeIf { s -> s > 0 } ?: it.fileSizeApproximate }
            ?.takeIf { it > 0 }
            ?: audioSize

        result += MediaFormatOption.PRESET_1080P_MP4.copy(estimatedBytes = p1080Size)
        result += MediaFormatOption.PRESET_AUDIO_M4A.copy(estimatedBytes = m4aSize)
        result += MediaFormatOption.PRESET_AUDIO_MP3.copy(estimatedBytes = audioSize)
        result += MediaFormatOption.PRESET_BEST_QUALITY.copy(estimatedBytes = bestVideoSize)

        val seenHeights = mutableSetOf<Int>()
        videoFormats
            .filter { it.height >= 480 }
            .sortedByDescending { it.height * 10 + it.fps }
            .forEach { fmt ->
                if (seenHeights.add(fmt.height)) {
                    val labelRes = when {
                        fmt.height >= 2160 -> "4K"
                        fmt.height >= 1440 -> "2K"
                        else -> "${fmt.height}p"
                    }
                    val fpsSuffix = if (fmt.fps >= 50) "60" else ""
                    val size = fmt.fileSize.takeIf { it > 0 } ?: fmt.fileSizeApproximate.takeIf { it > 0 }
                    result += SourceClassifier.buildCustomFormatOption(
                        resolution = "$labelRes$fpsSuffix",
                        container = fmt.ext?.ifBlank { "mp4" } ?: "mp4",
                        estimatedBytes = size,
                    )
                }
            }

        return result.distinctBy { it.id }
    }

    internal suspend fun resolveCookieHeader(url: String, explicitHeader: String?): String? =
        Companion.resolveCookieHeader(
            url = url,
            explicitHeader = explicitHeader,
            cookieRepository = cookieRepository,
            webViewCookieReader = webViewCookieReader,
        )

    private suspend fun prepareCookieBundle(url: String, explicitHeader: String?): ResolvedCookieBundle {
        val mergedHeader = resolveCookieHeader(url, explicitHeader)
        if (mergedHeader.isNullOrBlank()) {
            return ResolvedCookieBundle(cookieHeader = null, netscapeFile = null)
        }
        val canonicalDomain = SourceClassifier.normalizeCookieDomain(url)
            ?: SourceClassifier.extractHost(url)
            ?: return ResolvedCookieBundle(cookieHeader = mergedHeader, netscapeFile = null)

        val netscape = buildNetscapeCookieText(canonicalDomain, mergedHeader)
        if (netscape.isBlank()) {
            return ResolvedCookieBundle(cookieHeader = mergedHeader, netscapeFile = null)
        }
        val dir = File(appContext.cacheDir, "ytdlp_cookies").apply { mkdirs() }
        val file = File(dir, "cookies_${UUID.randomUUID()}.txt")
        file.writeText(netscape)
        return ResolvedCookieBundle(cookieHeader = mergedHeader, netscapeFile = file)
    }

    private fun terminateProcessTree(processId: String, workDirMarker: String): Boolean {
        val myPid = runCatching { Process.myPid() }.getOrDefault(-1)
        val rootPid = findYoutubeDlProcessPid(processId)
        val procSnapshot = scanProcEntries()
        val rootPids = LinkedHashSet<Int>()
        if (rootPid != null && rootPid > 1 && rootPid != myPid) {
            rootPids += rootPid
        }
        procSnapshot.entries.forEach { entry ->
            if (entry.pid > 1 && entry.pid != myPid && entry.cmdline.contains(workDirMarker)) {
                rootPids += entry.pid
            }
        }
        val targetPids = collectDescendantPids(rootPids, procSnapshot.ppidMap, excludePid = myPid)

        val destroyed = runCatching {
            YoutubeDL.getInstance().destroyProcessById(processId)
        }.getOrDefault(false)

        if (targetPids.isNotEmpty()) {
            targetPids.forEach { pid ->
                runCatching { Process.sendSignal(pid, 15) }
            }
            val stillAlive = targetPids.filter { File("/proc/$it").exists() }
            if (stillAlive.isNotEmpty()) {
                runCatching { Thread.sleep(50L) }
                stillAlive.forEach { pid ->
                    if (File("/proc/$pid").exists()) {
                        runCatching { Process.killProcess(pid) }
                    }
                }
            }
        }
        return destroyed || targetPids.isNotEmpty()
    }

    private fun findYoutubeDlProcessPid(processId: String): Int? = runCatching {
        val field = YoutubeDL::class.java.getDeclaredField("idProcessMap").apply { isAccessible = true }
        val map = field.get(YoutubeDL.getInstance()) as? Map<*, *>
        val process = map?.get(processId) as? java.lang.Process ?: return@runCatching null
        extractPidFromProcess(process)
    }.getOrNull()

    private fun extractPidFromProcess(process: java.lang.Process): Int? {
        runCatching {
            val pidMethod = java.lang.Process::class.java.getMethod("pid")
            val pidLong = pidMethod.invoke(process) as? Long
            if (pidLong != null && pidLong > 1L) return pidLong.toInt()
        }
        var cls: Class<*>? = process.javaClass
        while (cls != null) {
            val pid = runCatching {
                val f = cls.getDeclaredField("pid").apply { isAccessible = true }
                (f.get(process) as? Number)?.toInt()
            }.getOrNull()
            if (pid != null && pid > 1) return pid
            cls = cls.superclass
        }
        val match = Regex("""pid=(\d+)""").find(process.toString())
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it > 1 }
    }

    private data class ProcEntry(val pid: Int, val ppid: Int, val cmdline: String)
    private data class ProcSnapshot(val entries: List<ProcEntry>, val ppidMap: Map<Int, Int>)

    private fun scanProcEntries(): ProcSnapshot {
        val procRoot = File("/proc")
        val pidDirs = procRoot.listFiles { file ->
            file.isDirectory && file.name.isNotEmpty() && file.name.all { it.isDigit() }
        } ?: return ProcSnapshot(emptyList(), emptyMap())

        val entries = ArrayList<ProcEntry>(pidDirs.size)
        val ppidMap = HashMap<Int, Int>(pidDirs.size)
        for (dir in pidDirs) {
            val pid = dir.name.toIntOrNull() ?: continue
            val statText = runCatching { File(dir, "stat").readText() }.getOrNull() ?: continue
            val ppid = parseProcStatPpid(statText) ?: continue
            val cmdline = runCatching {
                File(dir, "cmdline").readBytes()
                    .toString(Charsets.UTF_8)
                    .replace('\u0000', ' ')
                    .trim()
            }.getOrDefault("")
            ppidMap[pid] = ppid
            entries += ProcEntry(pid = pid, ppid = ppid, cmdline = cmdline)
        }
        return ProcSnapshot(entries = entries, ppidMap = ppidMap)
    }

    private fun resolveFinalOutputFile(
        outputDirectory: File,
        capturedDestPath: String?,
        expectedExt: String,
        previousFiles: Set<String>,
        stdout: String,
    ): File? {
        val canonicalOutDir = outputDirectory.canonicalFile
        val expectedPrefix = canonicalOutDir.path.let {
            if (it.endsWith(File.separator)) it else it + File.separator
        }
        fun File.isInsideOutputDir(): Boolean =
            runCatching { canonicalFile.path.startsWith(expectedPrefix) }.getOrDefault(false)

        parseMergedPath(stdout)?.let { merged ->
            val file = File(merged)
            if (file.isInsideOutputDir() && file.exists() && file.length() > 0L) return file
        }
        if (!capturedDestPath.isNullOrBlank()) {
            val captured = File(capturedDestPath)
            if (captured.isInsideOutputDir() && captured.exists() && captured.length() > 0L &&
                !isIntermediateStreamFile(captured.name)
            ) {
                return captured
            }
            val withExpectedExt = File(captured.parentFile, "${captured.nameWithoutExtension}.$expectedExt")
            if (withExpectedExt.isInsideOutputDir() && withExpectedExt.exists() && withExpectedExt.length() > 0L) {
                return withExpectedExt
            }
        }
        val mediaExts = setOf("mp4", "mkv", "webm", "mov", "mp3", "m4a", "flac", "opus", "wav", "ogg")
        val candidates = outputDirectory.listFiles()
            ?.filter {
                it.isFile &&
                    it.length() > 0L &&
                    it.absolutePath !in previousFiles &&
                    !it.name.endsWith(".part") &&
                    !it.name.endsWith(".ytdl") &&
                    !it.name.endsWith(".temp")
            }.orEmpty()
        val mediaFiles = candidates.filter { it.extension.lowercase(Locale.ROOT) in mediaExts }
        val mergedMedia = mediaFiles.filterNot { isIntermediateStreamFile(it.name) }
        return mergedMedia.maxByOrNull { it.lastModified() }
            ?: mediaFiles.maxByOrNull { it.lastModified() }
            ?: candidates.maxByOrNull { it.lastModified() }
    }

    private fun moveOutputToTargetDir(sourceFile: File, targetDir: File): File {
        targetDir.mkdirs()
        val safeName = DownloadSecuritySanitizer.sanitizeFileName(sourceFile.name, fallbackExt = sourceFile.extension.ifBlank { "mp4" })
        val destination = resolveUniqueTargetFile(targetDir, safeName)
        if (sourceFile.canonicalFile == destination.canonicalFile) {
            return destination
        }
        if (sourceFile.renameTo(destination)) {
            return destination
        }
        val tempCopy = DownloadSecuritySanitizer.resolveSafeChildFile(targetDir, ".${safeName}.flowtmp")
        try {
            sourceFile.inputStream().use { input ->
                tempCopy.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            if (destination.exists()) destination.delete()
            if (!tempCopy.renameTo(destination)) {
                tempCopy.copyTo(destination, overwrite = true)
                tempCopy.delete()
            }
            sourceFile.delete()
            return destination
        } catch (t: Throwable) {
            tempCopy.delete()
            throw t
        }
    }

    internal companion object {
        private const val PREFS_NAME = "flowbox_ytdlp_prefs"
        private const val KEY_FASTEST_YOUTUBE_CLIENT = "fastest_youtube_client"
        internal const val DEFAULT_CLIENT_TOKEN = "default"
        private const val PLAYLIST_ANALYSIS_LIMIT = 100
        private const val MAX_NON_FATAL_RETRIES_PER_PLAN = 4
        private val ALLOWED_CONTAINERS = setOf("mp4", "mkv", "webm", "mp3", "m4a", "flac", "opus")
        private val destinationRegex = Regex("""\[(?:download|ExtractAudio|Merger)]\s+Destination:\s+(.+)""")
        private val mergerRegex = Regex("""\[Merger]\s+Merging formats into\s+"(.+)"""")
        private val mergingIndicatorRegex = Regex(
            """\[(?:Merger|ExtractAudio|VideoRemuxer|VideoConvertor|Fixup[^\]]+)]|^\s*size=\s*\d+""",
            RegexOption.IGNORE_CASE,
        )
        private val intermediateFormatRegex = Regex("""\.f\d{2,4}\.[a-z0-9]+$""", RegexOption.IGNORE_CASE)
        private val numberedTrackRegex = Regex("""^\d{2,3}\s*-\s*.+""")
        private val speedRegex = Regex("""at\s+([\d.]+)\s*(GiB|MiB|KiB|B|GB|MB|KB)/s""", RegexOption.IGNORE_CASE)
        private val aria2SpeedRegex = Regex("""DL:\s*([\d.]+)\s*(GiB|MiB|KiB|B|GB|MB|KB)""", RegexOption.IGNORE_CASE)
        private val totalRegex = Regex("""of\s+~?\s*([\d.]+)\s*(GiB|MiB|KiB|B|GB|MB|KB)""", RegexOption.IGNORE_CASE)
        private val aria2ProgressRegex = Regex("""[\d.]+\s*(?:GiB|MiB|KiB|B|GB|MB|KB)/([\d.]+)\s*(GiB|MiB|KiB|B|GB|MB|KB)\((\d{1,3})%\)""", RegexOption.IGNORE_CASE)
        private const val DESKTOP_BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private val controlCharsRegex = Regex("[\r\n\t\u0000]")

        private data class DirectFallbackResult(
            val title: String,
            val uploader: String?,
            val thumbnailUrl: String?,
            val durationSeconds: Long?,
            val streamUrl: String,
            val httpHeaders: Map<String, String>,
        )

        private fun normalizePlatformUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim()
            val host = SourceClassifier.extractHost(trimmed)?.lowercase(Locale.ROOT).orEmpty()
            return when {
                SourceClassifier.isBilibiliUrl(trimmed) -> normalizeBilibiliUrl(trimmed, host)
                SourceClassifier.isFacebookUrl(trimmed) -> normalizeFacebookUrl(trimmed, host)
                else -> trimmed
            }
        }

        private fun normalizeBilibiliUrl(url: String, host: String): String {
            var current = url
            if (host == "b23.tv") {
                current = followRedirectsWithDesktopUa(
                    startUrl = url,
                    acceptLanguage = "zh-CN,zh;q=0.9,en;q=0.8",
                    rejectPattern = "/en",
                )
            }
            val parsed = runCatching { URI(current) }.getOrNull() ?: return current
            val curHost = parsed.host?.lowercase(Locale.ROOT).orEmpty()
            val path = parsed.path.orEmpty()
            if (curHost == "m.bilibili.com" && (path.startsWith("/video/") || path.startsWith("/bangumi/"))) {
                val cleanQuery = parsed.rawQuery?.split('&')
                    ?.filter { it.startsWith("p=", ignoreCase = true) }
                    ?.takeIf { it.isNotEmpty() }
                    ?.joinToString("&")
                return URI(
                    parsed.scheme ?: "https",
                    parsed.userInfo,
                    "www.bilibili.com",
                    parsed.port,
                    path,
                    cleanQuery,
                    null,
                ).toString()
            }
            return current
        }

        private fun normalizeFacebookUrl(url: String, host: String): String {
            var current = url
            if (host == "fb.watch" || url.contains("/share/r/", true) || url.contains("/share/v/", true) || url.contains("/share/p/", true)) {
                current = followRedirectsWithDesktopUa(
                    startUrl = url,
                    acceptLanguage = "zh-TW,zh;q=0.9,en;q=0.8",
                    rejectPattern = "/login",
                )
            }
            val parsed = runCatching { URI(current) }.getOrNull() ?: return current
            val curHost = parsed.host?.lowercase(Locale.ROOT).orEmpty()
            if (curHost in setOf("m.facebook.com", "mbasic.facebook.com", "web.facebook.com", "l.facebook.com")) {
                return URI(
                    parsed.scheme ?: "https",
                    parsed.userInfo,
                    "www.facebook.com",
                    parsed.port,
                    parsed.path,
                    parsed.rawQuery,
                    null,
                ).toString()
            }
            return current
        }

        private fun followRedirectsWithDesktopUa(
            startUrl: String,
            acceptLanguage: String,
            rejectPattern: String,
        ): String {
            var current = startUrl
            repeat(5) {
                val next = runCatching {
                    val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = false
                        connectTimeout = 8_000
                        readTimeout = 8_000
                        requestMethod = "GET"
                        setRequestProperty("User-Agent", DESKTOP_BROWSER_UA)
                        setRequestProperty("Accept-Language", acceptLanguage)
                    }
                    try {
                        val code = conn.responseCode
                        if (code in 300..399) {
                            val loc = conn.getHeaderField("Location")?.trim()
                            if (!loc.isNullOrBlank()) {
                                URL(URL(current), loc).toString()
                            } else {
                                null
                            }
                        } else {
                            null
                        }
                    } finally {
                        conn.disconnect()
                    }
                }.getOrNull() ?: return current
                if (next.contains(rejectPattern, ignoreCase = true) && !current.contains(rejectPattern, ignoreCase = true)) {
                    return current
                }
                current = next
            }
            return current
        }

        private fun tryDirectPlatformFallback(url: String, cookieHeader: String?): DirectFallbackResult? {
            return when {
                SourceClassifier.isBilibiliUrl(url) -> tryBilibiliDirectFallback(url, cookieHeader)
                SourceClassifier.isFacebookUrl(url) -> tryFacebookDirectFallback(url, cookieHeader)
                else -> null
            }
        }

        private fun tryBilibiliDirectFallback(url: String, cookieHeader: String?): DirectFallbackResult? {
            val bvMatch = Regex("""(BV[0-9A-Za-z]{10})""").find(url)?.groupValues?.getOrNull(1)
            val avMatch = Regex("""av(\d+)""", RegexOption.IGNORE_CASE).find(url)?.groupValues?.getOrNull(1)
            if (bvMatch == null && avMatch == null) return null
            val pageNum = Regex("""[?&]p=(\d+)""", RegexOption.IGNORE_CASE).find(url)?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(1) ?: 1

            val viewQuery = if (bvMatch != null) "bvid=$bvMatch" else "aid=$avMatch"
            val headers = buildMap {
                put("User-Agent", DESKTOP_BROWSER_UA)
                put("Referer", "https://www.bilibili.com/")
                put("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                if (!cookieHeader.isNullOrBlank()) put("Cookie", cookieHeader)
            }
            val viewJsonText = httpGetText("https://api.bilibili.com/x/web-interface/view?$viewQuery", headers) ?: return null
            val viewData = runCatching { JSONObject(viewJsonText).optJSONObject("data") }.getOrNull() ?: return null
            val bvid = viewData.optString("bvid").ifBlank { bvMatch.orEmpty() }
            val title = viewData.optString("title").ifBlank { bvid.ifBlank { "Bilibili 影片" } }
            val uploader = viewData.optJSONObject("owner")?.optString("name")?.takeIf { it.isNotBlank() }
            val pic = viewData.optString("pic").takeIf { it.startsWith("http") }
            val duration = viewData.optLong("duration").takeIf { it > 0L }
            val pages = viewData.optJSONArray("pages")
            val cid = if (pages != null && pages.length() > 0) {
                val idx = (pageNum - 1).coerceIn(0, pages.length() - 1)
                pages.optJSONObject(idx)?.optLong("cid")?.takeIf { it > 0L } ?: viewData.optLong("cid")
            } else {
                viewData.optLong("cid")
            }
            if (cid <= 0L) return null

            val playUrlApi = "https://api.bilibili.com/x/player/playurl?bvid=$bvid&cid=$cid&qn=80&fnval=1&platform=html5&high_quality=1"
            val playJsonText = httpGetText(playUrlApi, headers) ?: return null
            val playData = runCatching { JSONObject(playJsonText).optJSONObject("data") }.getOrNull() ?: return null
            val durl = playData.optJSONArray("durl") ?: return null
            val streamUrl = durl.optJSONObject(0)?.optString("url")?.takeIf { it.startsWith("http") } ?: return null
            return DirectFallbackResult(
                title = title,
                uploader = uploader,
                thumbnailUrl = pic,
                durationSeconds = duration,
                streamUrl = streamUrl,
                httpHeaders = buildMap {
                    put("User-Agent", DESKTOP_BROWSER_UA)
                    put("Referer", "https://www.bilibili.com/")
                    if (!cookieHeader.isNullOrBlank()) put("Cookie", cookieHeader)
                },
            )
        }

        private fun tryFacebookDirectFallback(url: String, cookieHeader: String?): DirectFallbackResult? {
            val headers = buildMap {
                put("User-Agent", DESKTOP_BROWSER_UA)
                put("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                put("Accept-Language", "zh-TW,zh;q=0.9,en;q=0.8")
                put("Sec-Fetch-Mode", "navigate")
                put("Sec-Fetch-Site", "none")
                if (!cookieHeader.isNullOrBlank()) put("Cookie", cookieHeader)
            }
            val candidateUrls = buildList {
                add(url)
                val numericId = Regex("""(?:reel/|videos/|watch/\?v=|v=)(\d{8,})""").find(url)?.groupValues?.getOrNull(1)
                if (numericId != null) {
                    add("https://www.facebook.com/reel/$numericId")
                    add("https://www.facebook.com/watch/?v=$numericId")
                }
            }.distinct()

            val urlPatterns = listOf(
                Regex(""""browser_native_hd_url"\s*:\s*"([^"]+)""""),
                Regex(""""playable_url_quality_hd"\s*:\s*"([^"]+)""""),
                Regex(""""browser_native_sd_url"\s*:\s*"([^"]+)""""),
                Regex(""""playable_url"\s*:\s*"([^"]+)""""),
                Regex("""<meta\s+property="og:video(?::secure_url)?"\s+content="([^"]+)""""),
            )
            for (candidate in candidateUrls) {
                val html = httpGetText(candidate, headers) ?: continue
                val matchedRaw = urlPatterns.firstNotNullOfOrNull { regex ->
                    regex.find(html)?.groupValues?.getOrNull(1)
                } ?: continue
                val streamUrl = unescapeHtmlAndJsonUrl(matchedRaw)
                if (!streamUrl.startsWith("http", ignoreCase = true)) continue
                val title = Regex("""<meta\s+property="og:title"\s+content="([^"]+)"""").find(html)?.groupValues?.getOrNull(1)
                    ?: Regex("""<title>([^<]+)</title>""").find(html)?.groupValues?.getOrNull(1)
                    ?: "Facebook 影片"
                val thumb = Regex("""<meta\s+property="og:image"\s+content="([^"]+)"""").find(html)?.groupValues?.getOrNull(1)
                    ?.let(::unescapeHtmlAndJsonUrl)
                return DirectFallbackResult(
                    title = unescapeHtmlAndJsonUrl(title).take(120),
                    uploader = null,
                    thumbnailUrl = thumb,
                    durationSeconds = null,
                    streamUrl = streamUrl,
                    httpHeaders = mapOf(
                        "User-Agent" to DESKTOP_BROWSER_UA,
                        "Referer" to "https://www.facebook.com/",
                    ),
                )
            }
            return null
        }

        private fun unescapeHtmlAndJsonUrl(raw: String): String {
            return raw
                .replace("\\/", "/")
                .replace("\\u0025", "%")
                .replace("\\u0026", "&")
                .replace("\\u003C", "<")
                .replace("\\u003E", ">")
                .replace("\\u003D", "=")
                .replace("&amp;", "&")
                .trim()
        }

        private fun httpGetText(url: String, headers: Map<String, String>): String? = runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 12_000
                readTimeout = 15_000
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()

        private suspend fun downloadDirectFallbackStream(
            taskId: String,
            fallback: DirectFallbackResult,
            requestedTitle: String?,
            outputDirectory: File,
            pausedForWifi: AtomicBoolean,
            onProgress: suspend (EngineProgressSnapshot) -> Unit,
        ): Result<File> = runCatching {
            outputDirectory.mkdirs()
            val safeName = (requestedTitle?.takeIf { it.isNotBlank() } ?: fallback.title)
                .replace(controlCharsRegex, "")
                .replace(Regex("""[\\/:*?"<>|]"""), "_")
                .trim()
                .take(110)
                .ifBlank { "video_${taskId.take(8)}" }
            val destFile = resolveUniqueTargetFile(outputDirectory, "$safeName.mp4")
            val partFile = File(destFile.parentFile, "${destFile.name}.part")

            val conn = (URL(fallback.streamUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                fallback.httpHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    error("HTTP $code 下載失敗")
                }
                val totalBytes = conn.contentLengthLong.coerceAtLeast(0L)
                var downloaded = 0L
                var lastEmit = 0L
                val startedAt = System.currentTimeMillis()
                conn.inputStream.use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            if (!currentCoroutineContext().isActive) throw CancellationException("Download cancelled")
                            if (pausedForWifi.get()) throw WifiOnlyPausedException()
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 350L) {
                                lastEmit = now
                                val elapsedSec = ((now - startedAt) / 1000.0).coerceAtLeast(0.2)
                                val speed = (downloaded / elapsedSec).toLong()
                                val pct = if (totalBytes > 0L) (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
                                onProgress(
                                    EngineProgressSnapshot(
                                        progress = pct,
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        speedBytesPerSec = speed,
                                        etaSeconds = if (totalBytes > downloaded && speed > 0L) (totalBytes - downloaded) / speed else null,
                                        outputPath = destFile.absolutePath,
                                    ),
                                )
                            }
                        }
                    }
                }
                if (!partFile.renameTo(destFile)) {
                    partFile.copyTo(destFile, overwrite = true)
                    partFile.delete()
                }
                onProgress(
                    EngineProgressSnapshot(
                        progress = 1f,
                        downloadedBytes = destFile.length(),
                        totalBytes = destFile.length(),
                        speedBytesPerSec = 0L,
                        etaSeconds = 0L,
                        outputPath = destFile.absolutePath,
                    ),
                )
                destFile
            } finally {
                conn.disconnect()
            }
        }

        private fun defaultWebViewCookieReader(url: String): String? =
            runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()

        internal fun safeConcurrentFragments(
            url: String,
            sourceType: DownloadSourceType,
            requestedThreads: Int,
        ): Int = if (SourceClassifier.isYouTubeUrl(url) || sourceType == DownloadSourceType.YT_DLP) {
            requestedThreads.coerceIn(1, 4)
        } else {
            requestedThreads.coerceIn(1, 8)
        }

        internal fun buildOutputTemplate(workDir: File, requestedTitle: String?): String {
            val trimmed = requestedTitle?.trim().orEmpty()
            if (trimmed.isNotEmpty() && numberedTrackRegex.matches(trimmed)) {
                val safeStem = trimmed
                    .replace(controlCharsRegex, "")
                    .replace(Regex("""[\\/:*?"<>|]"""), "_")
                    .replace("..", "")
                    .trim()
                    .trimStart('.', '-')
                    .take(120)
                    .trim()
                if (safeStem.isNotEmpty()) {
                    return File(workDir, "$safeStem.%(ext)s").absolutePath
                }
            }
            return File(workDir, "%(title).120B [%(id)s].%(ext)s").absolutePath
        }

        internal fun resolveIsolatedWorkDir(
            cacheRoot: File,
            taskId: String,
            createIfMissing: Boolean = true,
        ): File {
            val downloadsCache = File(cacheRoot, "downloads").apply {
                if (createIfMissing) mkdirs()
            }
            val safeTaskDirName = taskId
                .replace(Regex("[^A-Za-z0-9_-]"), "_")
                .trim('_')
                .take(80)
                .ifBlank { UUID.randomUUID().toString() }
            val workDir = File(downloadsCache, safeTaskDirName)
            val canonicalBase = downloadsCache.canonicalFile
            val canonicalTarget = workDir.canonicalFile
            val prefix = canonicalBase.path.let { if (it.endsWith(File.separator)) it else it + File.separator }
            require(canonicalTarget.path.startsWith(prefix)) { "Invalid work directory path" }
            if (createIfMissing) canonicalTarget.mkdirs()
            return canonicalTarget
        }

        internal fun resolveUniqueTargetFile(targetDir: File, fileName: String): File {
            val baseTarget = DownloadSecuritySanitizer.resolveSafeChildFile(targetDir, fileName)
            if (!baseTarget.exists()) return baseTarget
            val dotIdx = fileName.lastIndexOf('.')
            val baseName = if (dotIdx > 0) fileName.substring(0, dotIdx) else fileName
            val extSuffix = if (dotIdx > 0) fileName.substring(dotIdx) else ""
            for (index in 1..99) {
                val candidate = DownloadSecuritySanitizer.resolveSafeChildFile(
                    targetDir,
                    "$baseName ($index)$extSuffix",
                )
                if (!candidate.exists()) return candidate
            }
            return baseTarget
        }

        internal fun normalizeFormatSelector(
            format: MediaFormatOption,
            sourceType: DownloadSourceType,
        ): String {
            val raw = DownloadSecuritySanitizer.sanitizeYtDlpOptionValue(format.formatSelector)
                ?: return "bestvideo+bestaudio/best"
            if (format.audioOnly || sourceType != DownloadSourceType.YT_DLP) return raw
            // Relax legacy strict [ext=mp4]/[ext=m4a] selectors so VP9/AV1 1080p+ streams remain selectable.
            return raw
                .replace("[ext=mp4]", "")
                .replace("[ext=m4a]", "")
        }

        internal fun buildFallbackPlans(
            url: String,
            hasCookies: Boolean,
            preferredClient: String? = null,
        ): List<YtDlpExtractionPlan> {
            if (!SourceClassifier.isYouTubeUrl(url)) {
                return if (hasCookies) {
                    listOf(
                        YtDlpExtractionPlan(playerClient = null, useCookies = true, useRemoteEjs = false),
                        YtDlpExtractionPlan(playerClient = null, useCookies = false, useRemoteEjs = false),
                    )
                } else {
                    listOf(YtDlpExtractionPlan(playerClient = null, useCookies = false, useRemoteEjs = false))
                }
            }

            val baseFallbackChain = if (hasCookies) {
                listOf(
                    YtDlpExtractionPlan(playerClient = "android_vr", useCookies = false, useRemoteEjs = false),
                    YtDlpExtractionPlan(playerClient = null, useCookies = false, useRemoteEjs = true),
                    YtDlpExtractionPlan(playerClient = null, useCookies = true, useRemoteEjs = true),
                    YtDlpExtractionPlan(playerClient = "mweb", useCookies = false, useRemoteEjs = true),
                    YtDlpExtractionPlan(playerClient = "web_embedded", useCookies = false, useRemoteEjs = true),
                    YtDlpExtractionPlan(playerClient = "web_safari", useCookies = true, useRemoteEjs = true),
                )
            } else {
                listOf(
                    YtDlpExtractionPlan(playerClient = "android_vr", useCookies = false, useRemoteEjs = false),
                    YtDlpExtractionPlan(playerClient = null, useCookies = false, useRemoteEjs = true),
                    YtDlpExtractionPlan(playerClient = "mweb", useCookies = false, useRemoteEjs = true),
                    YtDlpExtractionPlan(playerClient = "web_embedded", useCookies = false, useRemoteEjs = true),
                )
            }

            val normalizedPreferred = preferredClient?.trim()?.lowercase(Locale.ROOT)?.let {
                when (it) {
                    DEFAULT_CLIENT_TOKEN -> null
                    "android_vr", "mweb", "web_embedded", "web_safari" -> it
                    else -> null
                }
            }
            val effectivePrimaryClient = normalizedPreferred ?: "android_vr"
            val fastPrimaryUseCookies = hasCookies && effectivePrimaryClient == "web_safari"
            val fastPrimary = YtDlpExtractionPlan(
                playerClient = effectivePrimaryClient,
                useCookies = fastPrimaryUseCookies,
                useRemoteEjs = false,
            )
            val remoteEjsPrimary = fastPrimary.copy(useRemoteEjs = true)

            return buildList {
                add(fastPrimary)
                if (effectivePrimaryClient != "android_vr") {
                    add(remoteEjsPrimary)
                }
                baseFallbackChain.forEach { candidate ->
                    if (candidate !in this) {
                        add(candidate)
                    }
                }
            }
        }

        internal fun isExplicitRateLimit429(errorMessage: String): Boolean {
            val lower = errorMessage.lowercase(Locale.ROOT)
            return "http error 429" in lower ||
                "429: too many requests" in lower ||
                "too many requests" in lower
        }

        internal fun isRateLimitOrBotError(errorMessage: String): Boolean {
            val lower = errorMessage.lowercase(Locale.ROOT)
            return "http error 429" in lower ||
                "429: too many requests" in lower ||
                "too many requests" in lower ||
                "sign in to confirm" in lower ||
                "not a bot" in lower ||
                "rate limit" in lower ||
                "rate-limit" in lower ||
                "try again later" in lower ||
                "temporarily blocked" in lower
        }

        internal fun shouldFallbackForError(errorMessage: String): Boolean {
            val lower = errorMessage.lowercase(Locale.ROOT)
            val fallbackTriggers = listOf(
                "sign in",
                "not a bot",
                "confirm your age",
                "login",
                "cookie",
                "requested format",
                "format is not available",
                "no video formats",
                "only images are available",
                "signature",
                "nsig",
                "ejs",
                "cipher",
                "unable to extract",
                "player",
                "http error 403",
                "403: forbidden",
                "http error 401",
                "http error 429",
                "po token",
                "not available on this app",
                "video unavailable",
                "empty media",
                "needs to be reloaded",
                "page needs to be reloaded",
                "try again",
                "failed to extract",
                "http error 400",
                "400: bad request",
                "no video found",
                "unsupported url",
            )
            return fallbackTriggers.any { it in lower }
        }

        internal fun isSubtitleError(errorMessage: String): Boolean {
            val lower = errorMessage.lowercase(Locale.ROOT)
            return "subtitle" in lower ||
                "subtitles" in lower ||
                "timedtext" in lower ||
                "write-auto-subs" in lower ||
                "embedsub" in lower ||
                "convert-subs" in lower ||
                ("429" in lower && ("sub" in lower || "vtt" in lower || "srt" in lower))
        }

        internal fun isThumbnailOrEmbedError(errorMessage: String): Boolean {
            val lower = errorMessage.lowercase(Locale.ROOT)
            return "thumbnail" in lower ||
                "embedthumbnail" in lower ||
                "mutagen" in lower ||
                "atomicparsley" in lower ||
                "cover art" in lower ||
                "unable to embed" in lower ||
                "postprocessing" in lower
        }

        internal fun isAria2cError(errorMessage: String): Boolean {
            val lower = errorMessage.lowercase(Locale.ROOT)
            return "aria2" in lower ||
                "external downloader" in lower ||
                "libaria2c" in lower ||
                "exited with code" in lower
        }

        internal fun isContainerMuxError(errorMessage: String): Boolean {
            val lower = errorMessage.lowercase(Locale.ROOT)
            return "could not find tag for codec" in lower ||
                "does not support" in lower ||
                "ffmpeg exited" in lower ||
                "mux" in lower ||
                "conversion failed" in lower
        }

        internal fun isMergingLine(line: String): Boolean =
            mergingIndicatorRegex.containsMatchIn(line)

        internal fun isIntermediateStreamFile(fileName: String): Boolean =
            intermediateFormatRegex.containsMatchIn(fileName)

        internal suspend fun resolveCookieHeader(
            url: String,
            explicitHeader: String?,
            cookieRepository: CookieRepository,
            webViewCookieReader: (String) -> String?,
        ): String? {
            val candidateDomains = SourceClassifier.cookieLookupDomains(url)
            val storedRecords = candidateDomains
                .mapNotNull { domain -> cookieRepository.getCookieForDomain(domain) }
                .filter { it.cookieString.isNotBlank() }
                .distinctBy { it.domain }
                .sortedBy { it.updatedAtMillis }
                .map { it.cookieString }

            val webViewCookies = SourceClassifier.cookieProbeUrls(url)
                .mapNotNull { probeUrl ->
                    runCatching { webViewCookieReader(probeUrl) }.getOrNull()?.takeIf { it.isNotBlank() }
                }

            val orderedSources = buildList {
                addAll(storedRecords)
                if (!explicitHeader.isNullOrBlank()) add(explicitHeader)
                addAll(webViewCookies)
            }
            return DownloadSecuritySanitizer.sanitizeCookieHeader(mergeCookieHeaders(orderedSources))
        }

        internal fun mergeCookieHeaders(headersLowestToHighest: List<String?>): String? {
            val merged = LinkedHashMap<String, String>()
            for (header in headersLowestToHighest) {
                if (header.isNullOrBlank()) continue
                header.split(';').forEach { part ->
                    val trimmed = part.trim()
                    val eqIdx = trimmed.indexOf('=')
                    if (eqIdx > 0) {
                        val name = trimmed.substring(0, eqIdx).trim().replace(controlCharsRegex, "")
                        val value = trimmed.substring(eqIdx + 1).trim().replace(controlCharsRegex, "")
                        if (name.isNotEmpty()) {
                            merged[name] = value
                        }
                    }
                }
            }
            if (merged.isEmpty()) return null
            return merged.entries.joinToString("; ") { (k, v) -> "$k=$v" }
        }

        internal fun buildNetscapeCookieText(domain: String, cookieHeader: String): String {
            val cleanDomain = domain.trim().lowercase(Locale.ROOT)
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore('/')
                .removePrefix(".")
                .replace(controlCharsRegex, "")
            if (cleanDomain.isBlank()) return ""
            val sb = StringBuilder("# Netscape HTTP Cookie File\n")
            cookieHeader.split(';')
                .map { it.trim() }
                .filter { it.contains('=') }
                .forEach { pair ->
                    val idx = pair.indexOf('=')
                    val name = pair.substring(0, idx).trim().replace(controlCharsRegex, "")
                    val value = pair.substring(idx + 1).trim().replace(controlCharsRegex, "")
                    if (name.isNotEmpty()) {
                        sb.append('.').append(cleanDomain)
                            .append("\tTRUE\t/\tTRUE\t0\t")
                            .append(name).append('\t').append(value).append('\n')
                    }
                }
            return sb.toString()
        }

        internal fun parseProcStatPpid(statContent: String): Int? {
            val rparen = statContent.lastIndexOf(')')
            if (rparen < 0) return null
            val after = statContent.substring(rparen + 1).trim()
            val parts = after.split(Regex("\\s+"))
            return parts.getOrNull(1)?.toIntOrNull()
        }

        internal fun collectDescendantPids(
            rootPids: Collection<Int>,
            ppidMap: Map<Int, Int>,
            excludePid: Int = -1,
        ): List<Int> {
            val childrenByParent = HashMap<Int, MutableList<Int>>()
            ppidMap.forEach { (pid, ppid) ->
                if (pid > 1 && pid != excludePid) {
                    childrenByParent.getOrPut(ppid) { mutableListOf() }.add(pid)
                }
            }
            val orderedPostOrder = ArrayList<Int>()
            val visited = HashSet<Int>()
            fun dfs(pid: Int) {
                if (pid <= 1 || pid == excludePid || !visited.add(pid)) return
                childrenByParent[pid].orEmpty().forEach { child -> dfs(child) }
                orderedPostOrder += pid
            }
            rootPids.forEach { dfs(it) }
            return orderedPostOrder
        }

        private fun resolvePlaylistEntryUrl(
            sourceUrl: String,
            baseUri: URI?,
            rawEntryUrl: String,
            entryId: String,
        ): String? {
            val cleaned = rawEntryUrl.trim()
            if (cleaned.startsWith("http://", true) || cleaned.startsWith("https://", true)) {
                return cleaned
            }
            if (cleaned.startsWith("/") && baseUri != null) {
                return runCatching { baseUri.resolve(cleaned).toString() }.getOrNull()
            }
            if (SourceClassifier.isYouTubeUrl(sourceUrl) && entryId.isNotBlank()) {
                return "https://www.youtube.com/watch?v=$entryId"
            }
            return cleaned.takeIf { it.startsWith("http", true) }
        }

        private fun extractJsonPayload(stdout: String): String? {
            val trimmed = stdout.trim()
            if (trimmed.isBlank()) return null
            if (trimmed.startsWith("{") && trimmed.endsWith("}")) return trimmed
            val lines = trimmed.lineSequence().map { it.trim() }.filter { it.startsWith("{") && it.endsWith("}") }.toList()
            return lines.lastOrNull()
        }

        private fun collectErrorMessages(error: Throwable): String =
            generateSequence(error) { it.cause }
                .take(8)
                .mapNotNull { it.message?.trim()?.takeIf { m -> m.isNotEmpty() } }
                .joinToString("\n")

        fun extractFriendlyYtDlpError(error: Throwable): String {
            val rawMessages = generateSequence(error) { it.cause }
                .take(6)
                .mapNotNull { it.message?.trim()?.takeIf { m -> m.isNotEmpty() } }
                .toList()
            val raw = rawMessages.joinToString("\n")
            if (raw.isBlank()) {
                val abi = android.os.Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
                val causeName = error.cause?.javaClass?.simpleName?.let { " / $it" }.orEmpty()
                return "yt-dlp 解析或下載失敗 (${error::class.java.simpleName}$causeName, ABI: $abi)"
            }
            val lines = raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            val explicitError = lines.lastOrNull { it.startsWith("ERROR:", ignoreCase = true) }
            if (explicitError != null) {
                return explicitError.removePrefix("ERROR:").trim()
            }
            if (raw.contains("Traceback (most recent call last)", ignoreCase = true)) {
                val tail = lines.lastOrNull() ?: raw
                return "解析核心執行錯誤：$tail"
            }
            val deepest = rawMessages.lastOrNull() ?: raw
            return if (deepest.length <= 6 && rawMessages.size > 1) {
                "${error::class.java.simpleName}: $deepest"
            } else {
                rawMessages.firstOrNull() ?: raw
            }
        }

        fun parseDestinationPath(line: String): String? =
            mergerRegex.find(line)?.groupValues?.getOrNull(1)?.trim()
                ?: destinationRegex.find(line)?.groupValues?.getOrNull(1)?.trim()

        fun parseMergedPath(output: String): String? =
            mergerRegex.findAll(output).lastOrNull()?.groupValues?.getOrNull(1)?.trim()

        fun parseSpeedBytesPerSec(line: String): Long {
            val match = speedRegex.find(line) ?: aria2SpeedRegex.find(line) ?: return 0L
            val value = match.groupValues[1].toDoubleOrNull() ?: return 0L
            val unit = match.groupValues[2].lowercase(Locale.ROOT)
            return multiplyUnit(value, unit)
        }

        fun parseTotalBytes(line: String): Long {
            val match = totalRegex.find(line) ?: aria2ProgressRegex.find(line) ?: return 0L
            val value = match.groupValues[1].toDoubleOrNull() ?: return 0L
            val unit = match.groupValues[2].lowercase(Locale.ROOT)
            return multiplyUnit(value, unit)
        }

        fun parseAria2ProgressFraction(line: String): Float? {
            val pct = aria2ProgressRegex.find(line)?.groupValues?.getOrNull(3)?.toIntOrNull() ?: return null
            return (pct / 100f).coerceIn(0f, 1f)
        }

        private fun multiplyUnit(value: Double, unit: String): Long {
            val multiplier = when (unit) {
                "gib", "gb" -> 1024.0 * 1024.0 * 1024.0
                "mib", "mb" -> 1024.0 * 1024.0
                "kib", "kb" -> 1024.0
                else -> 1.0
            }
            return (value * multiplier).toLong()
        }

        internal fun selectPlayableStreamResolution(
            info: VideoInfo,
            sourceUrl: String,
            cookieHeader: String?,
        ): PlayableStreamResolution? {
            val allFormats = info.formats.orEmpty()
            val progressiveMp4 = allFormats
                .filter { fmt ->
                    val url = fmt.url?.trim().orEmpty()
                    val vcodec = fmt.vcodec?.trim().orEmpty()
                    val acodec = fmt.acodec?.trim().orEmpty()
                    url.isNotEmpty() &&
                        vcodec.isNotEmpty() && !vcodec.equals("none", ignoreCase = true) &&
                        acodec.isNotEmpty() && !acodec.equals("none", ignoreCase = true) &&
                        fmt.ext.equals("mp4", ignoreCase = true)
                }
                .maxByOrNull { fmt ->
                    val targetHeightScore = if (fmt.height in 360..720) 10_000 else 0
                    targetHeightScore + fmt.height * 10 + fmt.tbr
                }
            val anyProgressive = progressiveMp4 ?: allFormats
                .filter { fmt ->
                    val url = fmt.url?.trim().orEmpty()
                    val vcodec = fmt.vcodec?.trim().orEmpty()
                    val acodec = fmt.acodec?.trim().orEmpty()
                    url.isNotEmpty() &&
                        vcodec.isNotEmpty() && !vcodec.equals("none", ignoreCase = true) &&
                        acodec.isNotEmpty() && !acodec.equals("none", ignoreCase = true)
                }
                .maxByOrNull { fmt -> fmt.height * 10 + fmt.tbr }

            val audioOnly = allFormats
                .filter { fmt ->
                    val url = fmt.url?.trim().orEmpty()
                    val acodec = fmt.acodec?.trim().orEmpty()
                    url.isNotEmpty() && acodec.isNotEmpty() && !acodec.equals("none", ignoreCase = true)
                }
                .maxByOrNull { fmt -> fmt.abr * 10 + fmt.tbr }

            val chosen = anyProgressive
                ?: audioOnly
            val directInfoUrl = info.url?.trim()?.takeIf { it.isNotEmpty() }
            val manifestUrl = info.manifestUrl?.trim()?.takeIf { it.isNotEmpty() }
            val streamUrl = chosen?.url?.trim()?.takeIf { it.isNotEmpty() }
                ?: directInfoUrl
                ?: manifestUrl
                ?: return null

            val mergedHeaders = buildMap<String, String> {
                info.httpHeaders.orEmpty().forEach { (k, v) ->
                    DownloadSecuritySanitizer.sanitizeHeaderPair(k, v)?.let { (sk, sv) -> put(sk, sv) }
                }
                chosen?.httpHeaders.orEmpty().forEach { (k, v) ->
                    DownloadSecuritySanitizer.sanitizeHeaderPair(k, v)?.let { (sk, sv) -> put(sk, sv) }
                }
                if (!cookieHeader.isNullOrBlank()) {
                    DownloadSecuritySanitizer.sanitizeHeaderPair("Cookie", cookieHeader)?.let { (sk, sv) ->
                        putIfAbsent(sk, sv)
                    }
                }
            }

            return PlayableStreamResolution(
                streamUrl = streamUrl,
                title = info.title?.ifBlank { null } ?: SourceClassifier.inferTitleFromUrl(sourceUrl),
                thumbnailUrl = info.thumbnail?.ifBlank { null },
                durationMs = info.duration.takeIf { it > 0 }?.toLong()?.times(1000L) ?: 0L,
                httpHeaders = mergedHeaders,
            )
        }
    }
}
