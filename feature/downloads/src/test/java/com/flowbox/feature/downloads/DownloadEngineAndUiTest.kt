package com.flowbox.feature.downloads

import com.flowbox.core.data.CloudSyncBridge
import com.flowbox.core.data.DownloadEngineBridge
import com.flowbox.core.data.NoOpRemoteStreamBridge
import com.flowbox.core.data.RemoteStreamBridge
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.core.data.di.FlowBoxRepositories
import com.flowbox.core.data.di.InMemoryFlowBoxRepositories
import com.flowbox.core.data.repository.InMemoryCookieRepository
import com.flowbox.core.data.repository.InMemorySettingsRepository
import com.flowbox.core.data.security.InMemoryCredentialStore
import com.flowbox.core.data.security.SecureCredentialStore
import com.flowbox.core.model.AutoArchiveRule
import com.flowbox.core.model.DownloadRequest
import com.flowbox.core.model.DownloadSourceType
import com.flowbox.core.model.DownloadStatus
import com.flowbox.core.model.DownloadTask
import com.flowbox.core.model.MediaFormatOption
import com.flowbox.core.model.MediaInfo
import com.flowbox.core.model.PlaybackSourceType
import com.flowbox.core.model.SchedulePolicy
import com.flowbox.core.model.SiteCookieRecord
import com.flowbox.core.model.SniffedMediaItem
import com.flowbox.core.model.SniffedMediaType
import com.flowbox.core.model.TorrentFileEntry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class DownloadEngineAndUiTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class TestAppContainer(
        override val repositories: FlowBoxRepositories = InMemoryFlowBoxRepositories(),
        override val credentialStore: SecureCredentialStore = InMemoryCredentialStore(),
        override var downloadEngineBridge: DownloadEngineBridge = com.flowbox.core.data.NoOpDownloadEngineBridge,
        override var remoteStreamBridge: RemoteStreamBridge = NoOpRemoteStreamBridge,
        override var cloudSyncBridge: CloudSyncBridge = com.flowbox.core.data.NoOpCloudSyncBridge,
    ) : FlowBoxAppContainer

    private class FakeDownloadTaskRunner(
        private val tempDir: File,
        private val holdExecution: CompletableDeferred<Unit>? = null,
        private val onAutoArchive: ((String, String, String) -> Unit)? = null,
    ) : DownloadTaskRunner {
        var pausedIds = mutableListOf<String>()
        var cancelledIds = mutableListOf<String>()
        var executedRequests = mutableListOf<DownloadRequest>()

        override suspend fun analyze(
            url: String,
            sourceType: DownloadSourceType,
            cookieHeader: String?,
        ): Result<MediaInfo> = Result.success(
            MediaInfo(
                url = url,
                title = "Analyzed: $url",
                sourceType = sourceType,
                availableFormats = MediaFormatOption.DEFAULT_QUICK_PRESETS,
            ),
        )

        override suspend fun execute(
            taskId: String,
            request: DownloadRequest,
            onMetadataResolved: suspend (title: String, files: List<TorrentFileEntry>, totalBytes: Long) -> Unit,
            onProgress: suspend (EngineProgressSnapshot) -> Unit,
        ): Result<File> {
            executedRequests += request
            val outFile = File(tempDir, "output_$taskId.mp4").apply { writeText("video-bytes") }
            if (request.sourceType == DownloadSourceType.MAGNET) {
                onMetadataResolved(
                    "Sample Torrent",
                    listOf(TorrentFileEntry(index = 0, relativePath = "movie.mp4", sizeBytes = 1024L)),
                    1024L,
                )
            }
            onProgress(
                EngineProgressSnapshot(
                    progress = 0.5f,
                    downloadedBytes = 512L,
                    totalBytes = 1024L,
                    speedBytesPerSec = 256L,
                    etaSeconds = 2L,
                    outputPath = outFile.absolutePath,
                    readyForStreaming = request.sequentialDownload,
                    streamBufferPercent = 50f,
                ),
            )
            holdExecution?.await()
            return Result.success(outFile)
        }

        override fun pause(taskId: String, sourceType: DownloadSourceType) {
            pausedIds += taskId
        }

        override fun cancel(taskId: String, sourceType: DownloadSourceType) {
            cancelledIds += taskId
        }

        override suspend fun updateYtDlp(): Result<String> = Result.success("2026.12.01")

        override suspend fun postProcessCompletedFile(task: DownloadTask, file: File): String {
            task.autoArchiveRuleId?.let { ruleId ->
                onAutoArchive?.invoke(task.id, file.absolutePath, ruleId)
            }
            return file.absolutePath
        }
    }

    @Test
    fun sourceClassificationDetectsAllSupportedTypes() {
        assertEquals(
            DownloadSourceType.MAGNET,
            SourceClassifier.classifySourceType("magnet:?xt=urn:btih:0123456789ABCDEF&dn=Ubuntu"),
        )
        assertEquals(
            DownloadSourceType.TORRENT_FILE,
            SourceClassifier.classifySourceType("https://example.com/files/linux.torrent?token=1"),
        )
        assertEquals(
            DownloadSourceType.HLS_M3U8,
            SourceClassifier.classifySourceType("https://cdn.example.com/live/stream.m3u8?hd=1"),
        )
        assertEquals(
            DownloadSourceType.DASH_MPD,
            SourceClassifier.classifySourceType("https://cdn.example.com/vod/manifest.mpd"),
        )
        assertEquals(
            DownloadSourceType.DIRECT_HTTP,
            SourceClassifier.classifySourceType("https://files.example.com/releases/demo.mp4"),
        )
        assertEquals(
            DownloadSourceType.YT_DLP,
            SourceClassifier.classifySourceType("https://www.youtube.com/watch?v=dQw4w9WgXcQ"),
        )
        assertEquals(
            DownloadSourceType.YT_DLP,
            SourceClassifier.classifySourceType("https://x.com/user/status/123456"),
        )
    }

    @Test
    fun clipboardAndBatchExtractionFiltersInvalidText() {
        val raw = """
            Check out these links:
            https://youtu.be/abc123
            not a url
            magnet:?xt=urn:btih:ABCDEF123456
            ftp://unsupported.example.com/file.mp4
            https://youtu.be/abc123
        """.trimIndent()

        val extracted = SourceClassifier.extractUrlsFromBatch(raw)
        assertEquals(
            listOf("https://youtu.be/abc123", "magnet:?xt=urn:btih:ABCDEF123456"),
            extracted,
        )
        assertEquals("https://youtu.be/abc123", DownloadsUiMapper.extractFirstDownloadableUrl(raw))
        assertNull(DownloadsUiMapper.extractFirstDownloadableUrl("just plain text without links"))
        assertTrue(SourceClassifier.isDownloadableUrlOrMagnet("content://downloads/my.torrent"))
        assertFalse(SourceClassifier.isDownloadableUrlOrMagnet("hello world"))
    }

    @Test
    fun formatPresetAndCustomFormatMapping() {
        val video4k = SourceClassifier.buildCustomFormatOption("4K 60fps", "MKV", estimatedBytes = 500_000_000L)
        assertFalse(video4k.audioOnly)
        assertEquals("mkv", video4k.container)
        assertTrue(video4k.formatSelector.contains("height<=2160"))
        assertTrue(video4k.formatSelector.contains("fps<=60"))

        val flac = SourceClassifier.buildCustomFormatOption("1080p", "FLAC")
        assertTrue(flac.audioOnly)
        assertEquals("flac", flac.container)
        assertEquals("bestaudio/best", flac.formatSelector)

        assertEquals(4, MediaFormatOption.DEFAULT_QUICK_PRESETS.size)
        assertEquals("1080p MP4", MediaFormatOption.PRESET_1080P_MP4.label)
        assertEquals("極速原生 M4A", MediaFormatOption.PRESET_AUDIO_M4A.label)
        assertEquals("純音訊 MP3", MediaFormatOption.PRESET_AUDIO_MP3.label)
        assertEquals("最高畫質", MediaFormatOption.PRESET_BEST_QUALITY.label)
    }

    @Test
    fun ytdlpProgressLineParsingAndScheduleWindowWrapAround() {
        val line = "[download]  45.2% of ~ 186.50MiB at 12.50MiB/s ETA 00:10"
        assertTrue(YtDlpEngine.parseSpeedBytesPerSec(line) > 12_000_000L)
        assertTrue(YtDlpEngine.parseTotalBytes(line) > 180_000_000L)
        assertEquals(
            "/sdcard/Download/FlowBox/video.mp4",
            YtDlpEngine.parseDestinationPath("[Merger] Merging formats into \"/sdcard/Download/FlowBox/video.mp4\""),
        )

        val overnight = SchedulePolicy(enabled = true, startHour = 23, endHour = 6)
        assertTrue(SourceClassifier.isHourInScheduleWindow(23, overnight))
        assertTrue(SourceClassifier.isHourInScheduleWindow(2, overnight))
        assertFalse(SourceClassifier.isHourInScheduleWindow(12, overnight))
        assertEquals(
            120L,
            ScheduledDownloadWorker.computeInitialDelayMinutes(
                SchedulePolicy(enabled = true, startHour = 1, endHour = 7),
                currentHour = 23,
                currentMinute = 0,
            ),
        )
    }

    @Test
    fun uiMapperPlayabilityAndQueueFilters() {
        val btStreaming = DownloadTask(
            id = "bt1",
            title = "Movie",
            sourceUrl = "magnet:?xt=urn:btih:123",
            sourceType = DownloadSourceType.MAGNET,
            status = DownloadStatus.DOWNLOADING,
            sequentialDownload = true,
            readyForStreaming = true,
            outputPath = "/tmp/movie.mp4",
        )
        assertTrue(DownloadsUiMapper.canPlayTask(btStreaming))
        val playback = DownloadsUiMapper.toPlaybackItem(btStreaming)
        assertNotNull(playback)
        assertEquals(PlaybackSourceType.TORRENT_SEQUENTIAL, playback?.sourceType)

        val scheduled = DownloadTask(
            id = "sch1",
            title = "Later",
            sourceUrl = "https://example.com/a.mp4",
            sourceType = DownloadSourceType.DIRECT_HTTP,
            status = DownloadStatus.SCHEDULED,
        )
        val completed = DownloadTask(
            id = "done1",
            title = "Done",
            sourceUrl = "https://example.com/b.mp4",
            sourceType = DownloadSourceType.DIRECT_HTTP,
            status = DownloadStatus.COMPLETED,
            outputPath = "/tmp/done.mp4",
        )
        val all = listOf(btStreaming, scheduled, completed)
        assertEquals(1, DownloadsUiMapper.filterTasks(all, DownloadQueueFilter.ACTIVE).size)
        assertEquals(1, DownloadsUiMapper.filterTasks(all, DownloadQueueFilter.SCHEDULED).size)
        assertEquals(1, DownloadsUiMapper.filterTasks(all, DownloadQueueFilter.COMPLETED).size)
    }

    @Test
    fun bridgeEnqueuePauseResumeCancelWithInMemoryRepositories() = runBlocking {
        val container = TestAppContainer()
        val gate = CompletableDeferred<Unit>()
        val archivedCalls = mutableListOf<Triple<String, String, String>>()
        val runner = FakeDownloadTaskRunner(
            tempDir = tempFolder.newFolder("downloads"),
            holdExecution = gate,
            onAutoArchive = { taskId, path, ruleId ->
                archivedCalls += Triple(taskId, path, ruleId)
            },
        )
        container.repositories.autoArchive.upsertRule(
            AutoArchiveRule(
                id = "rule_nas",
                name = "NAS",
                targetAccountId = "acc_1",
                targetRemoteFolder = "/Videos",
            ),
        )

        var foregroundStarted = false
        val scheduledPolicies = mutableListOf<SchedulePolicy>()
        var wifiBlocked = false

        val bridge = FlowBoxDownloadEngineBridge(
            context = null,
            appContainer = container,
            runner = runner,
            startForegroundService = { foregroundStarted = true },
            enqueueScheduleWorker = { policy -> scheduledPolicies += policy },
            isWifiOnlyBlocked = { wifiBlocked },
        )

        val analyzed = bridge.analyzeUrl("https://www.youtube.com/watch?v=test123").getOrThrow()
        assertEquals(DownloadSourceType.YT_DLP, analyzed.sourceType)
        assertEquals("2026.12.01", bridge.updateYtDlp().getOrThrow())

        // 1. Enqueue active task (waits on gate after emitting initial progress)
        val created = bridge.enqueueDownload(
            DownloadRequest(
                url = "https://www.youtube.com/watch?v=test123",
                autoArchiveRuleId = "rule_nas",
            ),
        ).getOrThrow()
        assertTrue(foregroundStarted)

        withTimeout(3_000L) {
            container.repositories.downloads.observeTaskById(created.id).first {
                it != null && it.progress >= 0.5f
            }
        }
        bridge.pauseTask(created.id).getOrThrow()
        val paused = container.repositories.downloads.getTaskById(created.id)
        assertEquals(DownloadStatus.PAUSED, paused?.status)
        assertTrue(created.id in runner.pausedIds)

        // 2. Resume and let execution finish deterministically
        gate.complete(Unit)
        bridge.resumeTask(created.id).getOrThrow()
        val completed = withTimeout(3_000L) {
            container.repositories.downloads.observeTaskById(created.id).first {
                it?.status == DownloadStatus.COMPLETED
            }
        }
        assertEquals(DownloadStatus.COMPLETED, completed?.status)
        assertNotNull(completed?.outputPath)
        assertEquals(1, archivedCalls.size)
        assertEquals("rule_nas", archivedCalls.first().third)

        // 3. Scheduled task goes into SCHEDULED and triggers worker
        val scheduledTask = bridge.enqueueDownload(
            DownloadRequest(
                url = "magnet:?xt=urn:btih:AABBCCDD&dn=Sample",
                scheduleForLater = true,
                sequentialDownload = true,
            ),
        ).getOrThrow()
        assertEquals(DownloadStatus.SCHEDULED, scheduledTask.status)
        assertEquals(1, scheduledPolicies.size)

        // Cancel scheduled task
        bridge.cancelTask(scheduledTask.id).getOrThrow()
        val cancelled = container.repositories.downloads.getTaskById(scheduledTask.id)
        assertEquals(DownloadStatus.CANCELLED, cancelled?.status)
        assertTrue(scheduledTask.id in runner.cancelledIds)

        // 4. Wi-Fi only guard pauses immediate download cleanly
        wifiBlocked = true
        val blockedTask = bridge.enqueueDownload(
            DownloadRequest(url = "https://example.com/movie.mp4"),
        ).getOrThrow()
        assertEquals(DownloadStatus.PAUSED, blockedTask.status)
        assertEquals(
            3,
            container.repositories.downloads.observeTasks().first().size,
        )
    }

    @Test
    fun `direct http computeSegments partitions byte ranges without gaps or overlaps`() {
        val total = 10_000_003L
        val segments = DirectHttpDownloader.computeSegments(total, 8)
        assertEquals(8, segments.size)
        assertEquals(0L, segments.first().start)
        assertEquals(total - 1L, segments.last().end)
        for (i in 1 until segments.size) {
            assertEquals(segments[i - 1].end + 1L, segments[i].start)
        }
        val summed = segments.sumOf { it.end - it.start + 1L }
        assertEquals(total, summed)

        // Thread bounds clamp cleanly to [1, 32] for Direct HTTP
        assertEquals(1, DirectHttpDownloader.computeSegments(total, 0).size)
        assertEquals(32, DirectHttpDownloader.computeSegments(total, 32).size)
        assertEquals(32, DirectHttpDownloader.computeSegments(total, 64).size)

        val client = DirectHttpDownloader.defaultOkHttpClient()
        assertEquals(64, client.dispatcher.maxRequests)
        assertEquals(32, client.dispatcher.maxRequestsPerHost)

        // YouTube/YT_DLP fragments stay strictly capped at 3-4 for safety
        assertEquals(4, YtDlpEngine.safeConcurrentFragments("https://www.youtube.com/watch?v=abc", DownloadSourceType.YT_DLP, 32))
        assertEquals(4, YtDlpEngine.safeConcurrentFragments("https://www.bilibili.com/video/BV123", DownloadSourceType.YT_DLP, 16))
        assertEquals(2, YtDlpEngine.safeConcurrentFragments("https://www.youtube.com/watch?v=abc", DownloadSourceType.YT_DLP, 2))
        assertEquals(8, YtDlpEngine.safeConcurrentFragments("https://cdn.example.com/live.m3u8", DownloadSourceType.HLS_M3U8, 16))
    }

    @Test
    fun `ytdlp extractFriendlyYtDlpError prioritizes ERROR line over raw traceback`() {
        val tracebackWithError = IllegalStateException(
            """
            Traceback (most recent call last):
              File "yt_dlp/__main__.py", line 17, in <module>
            ERROR: [youtube] 6oQHuJujqQY: Sign in to confirm you're not a bot.
            """.trimIndent(),
        )
        assertEquals(
            "[youtube] 6oQHuJujqQY: Sign in to confirm you're not a bot.",
            YtDlpEngine.extractFriendlyYtDlpError(tracebackWithError),
        )

        val tracebackOnly = IllegalStateException(
            "Traceback (most recent call last):\n  File \"main.py\", line 1\nSyntaxError: invalid syntax",
        )
        assertEquals(
            "解析核心執行錯誤：SyntaxError: invalid syntax",
            YtDlpEngine.extractFriendlyYtDlpError(tracebackOnly),
        )
    }

    @Test
    fun `google drive link resolver parses files docs folders and extracts confirmation form`() {
        val fileParsed = GoogleDriveLinkResolver.parseDriveLink(
            "https://drive.google.com/file/d/1AbCdEfGhIjKlMnOpQrStUvWxYz/view?usp=sharing",
        )
        assertEquals("1AbCdEfGhIjKlMnOpQrStUvWxYz", fileParsed?.id)
        assertEquals(GoogleDriveLinkResolver.DriveResourceKind.FILE, fileParsed?.kind)
        assertEquals(
            DownloadSourceType.DIRECT_HTTP,
            SourceClassifier.classifySourceType("https://drive.google.com/file/d/1AbCdEfGhIjKlMnOpQrStUvWxYz/view"),
        )

        val sheetParsed = GoogleDriveLinkResolver.parseDriveLink(
            "https://docs.google.com/spreadsheets/d/1SheetIdAbCdEfGhIj/edit?usp=sharing",
        )!!
        assertEquals(GoogleDriveLinkResolver.DriveResourceKind.GOOGLE_SHEET, sheetParsed.kind)
        val (exportUrl, ext) = GoogleDriveLinkResolver.buildExportUrl(sheetParsed, "xlsx")
        assertTrue(exportUrl.endsWith("/export?format=xlsx"))
        assertEquals("xlsx", ext)

        val folderParsed = GoogleDriveLinkResolver.parseDriveLink(
            "https://drive.google.com/drive/folders/1FolderIdAbCdEfGh",
        )
        assertEquals(GoogleDriveLinkResolver.DriveResourceKind.FOLDER, folderParsed?.kind)

        val html = """
            <form id="download-form" action="https://drive.usercontent.google.com/download" method="get">
              <input type="hidden" name="id" value="1AbCdEfGhIjKlMnOpQrStUvWxYz">
              <input type="hidden" name="export" value="download">
              <input type="hidden" name="confirm" value="t">
              <input type="hidden" name="uuid" value="abcd-1234">
            </form>
        """.trimIndent()
        val confirmed = GoogleDriveLinkResolver.extractConfirmedDownloadUrl(html, "1AbCdEfGhIjKlMnOpQrStUvWxYz")
        assertNotNull(confirmed)
        assertTrue(confirmed!!.contains("uuid=abcd-1234"))
        assertTrue(confirmed.contains("confirm=t"))

        assertEquals(
            "YouTube (OVnmqpRsrQQ)",
            SourceClassifier.inferTitleFromUrl("https://www.youtube.com/watch?v=OVnmqpRsrQQ"),
        )
        val wrappedInitErr = ExceptionInInitializerError(IllegalStateException("Root cause unpacking failed"))
        assertTrue(YtDlpEngine.extractFriendlyYtDlpError(wrappedInitErr).contains("Root cause unpacking failed"))
    }

    @Test
    fun `url classification detects mix list params, strips list for single mode, and builds canonical playlist url`() {
        // Single videos without list=
        assertFalse(SourceClassifier.isPlaylistUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(SourceClassifier.isPlaylistUrl("https://www.youtube.com/shorts/abcDEF123"))
        assertFalse(SourceClassifier.isPlaylistUrl("https://www.youtube.com/live/abcDEF123"))
        assertFalse(SourceClassifier.isPlaylistUrl("https://www.bilibili.com/video/BV1xx411c7mD?p=2"))

        // Mix / compilation watch?v=...&list=RD... and PL... URLs are detected for fast flat-playlist + single/batch toggle
        val mixUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RDdQw4w9WgXcQ&start_radio=1&index=2"
        assertTrue(SourceClassifier.isPlaylistUrl(mixUrl))
        assertTrue(SourceClassifier.hasVideoAndPlaylistParams(mixUrl))
        assertEquals("RDdQw4w9WgXcQ", SourceClassifier.extractPlaylistId(mixUrl))
        assertEquals(
            "https://www.youtube.com/playlist?list=RDdQw4w9WgXcQ",
            SourceClassifier.buildCanonicalPlaylistUrl(mixUrl),
        )
        val singleStripped = SourceClassifier.stripListParameter(mixUrl)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", singleStripped)
        assertFalse(SourceClassifier.isPlaylistUrl(singleStripped))
        assertFalse(SourceClassifier.hasVideoAndPlaylistParams(singleStripped))

        val shortWithList = "https://youtu.be/dQw4w9WgXcQ?list=PL12345&t=42"
        assertTrue(SourceClassifier.hasVideoAndPlaylistParams(shortWithList))
        assertEquals("PL12345", SourceClassifier.extractPlaylistId(shortWithList))
        assertEquals("https://youtu.be/dQw4w9WgXcQ?t=42", SourceClassifier.stripListParameter(shortWithList))

        // Pure playlists & channels
        assertTrue(SourceClassifier.isPlaylistUrl("https://www.youtube.com/playlist?list=PL12345"))
        assertFalse(SourceClassifier.hasVideoAndPlaylistParams("https://www.youtube.com/playlist?list=PL12345"))
        assertTrue(SourceClassifier.isPlaylistUrl("https://music.youtube.com/playlist?list=OLAK5uy_abc"))
        assertTrue(SourceClassifier.isPlaylistUrl("https://www.youtube.com/watch?list=PL12345"))
        assertTrue(SourceClassifier.isPlaylistUrl("https://www.youtube.com/@FlowBoxCreator"))
        assertTrue(SourceClassifier.isPlaylistUrl("https://www.youtube.com/@FlowBoxCreator/videos"))
        assertTrue(SourceClassifier.isPlaylistUrl("https://www.youtube.com/channel/UC1234567890"))
        assertTrue(SourceClassifier.isPlaylistUrl("https://www.youtube.com/c/SomeChannel"))
        assertTrue(SourceClassifier.isPlaylistUrl("https://www.youtube.com/user/SomeUser"))
        assertTrue(SourceClassifier.isPlaylistUrl("https://space.bilibili.com/123456"))
        assertTrue(SourceClassifier.isPlaylistUrl("https://soundcloud.com/artist/sets/album"))

        assertTrue(SourceClassifier.isYouTubeUrl("https://youtu.be/abc"))
        assertTrue(SourceClassifier.isYouTubeUrl("https://music.youtube.com/watch?v=abc"))
        assertFalse(SourceClassifier.isYouTubeUrl("https://b23.tv/abc"))

        // Subfolder & numbered track naming helpers
        assertEquals("Lo-Fi _ Chill_ Mix", SourceClassifier.sanitizeDirectoryName("Lo-Fi / Chill: Mix"))
        assertEquals("01 - Song Title", SourceClassifier.buildNumberedTrackTitle(1, 25, "Song Title"))
        assertEquals("012 - Song Title", SourceClassifier.buildNumberedTrackTitle(12, 100, "Song Title"))
        val tempWorkDir = tempFolder.newFolder("tpl")
        assertTrue(
            YtDlpEngine.buildOutputTemplate(tempWorkDir, "01 - Song Title").endsWith("01 - Song Title.%(ext)s"),
        )
        assertTrue(
            YtDlpEngine.buildOutputTemplate(tempWorkDir, "YouTube (abc)").endsWith("%(title).120B [%(id)s].%(ext)s"),
        )
        assertTrue(SourceClassifier.estimateSafePlaylistDurationLabel(12, isAudioOnly = true).contains("安全間隔"))
    }

    @Test
    fun `format selectors allow vp9 and av1 without strict ext=mp4 gating`() {
        val custom1080 = SourceClassifier.buildCustomFormatOption("1080p", "MP4")
        assertFalse(custom1080.formatSelector.contains("[ext=mp4]"))
        assertFalse(custom1080.formatSelector.contains("[ext=m4a]"))
        assertTrue(custom1080.formatSelector.contains("bestvideo[height<=1080]+bestaudio"))

        val legacyOption = MediaFormatOption(
            id = "legacy",
            label = "Legacy",
            container = "mp4",
            formatSelector = "bestvideo[height<=1080][ext=mp4]+bestaudio[ext=m4a]/best[height<=1080][ext=mp4]/best[height<=1080]",
        )
        val normalized = YtDlpEngine.normalizeFormatSelector(legacyOption, DownloadSourceType.YT_DLP)
        assertFalse(normalized.contains("[ext=mp4]"))
        assertFalse(normalized.contains("[ext=m4a]"))
        assertEquals("bestvideo[height<=1080]+bestaudio/best[height<=1080]/best[height<=1080]", normalized)
    }

    @Test
    fun `short domain cookie resolution normalizes youtube and bilibili domains and prefers webview cookies`() = runBlocking {
        assertEquals("youtube.com", SourceClassifier.normalizeCookieDomain("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("youtube.com", SourceClassifier.normalizeCookieDomain("https://music.youtube.com/watch?v=123"))
        assertEquals("youtube.com", SourceClassifier.normalizeCookieDomain("https://m.youtube.com/watch?v=123"))
        assertEquals("bilibili.com", SourceClassifier.normalizeCookieDomain("https://b23.tv/abc123"))

        val cookieRepo = InMemoryCookieRepository()
        cookieRepo.saveCookie(
            SiteCookieRecord(
                domain = "youtube.com",
                cookieString = "SID=stale_sid; SAPISID=stored_sapisid",
                updatedAtMillis = 1000L,
            ),
        )
        cookieRepo.saveCookie(
            SiteCookieRecord(
                domain = "bilibili.com",
                cookieString = "SESSDATA=bili_stored",
                updatedAtMillis = 1000L,
            ),
        )

        // Short domains resolve stored parent cookies when WebView has none
        val youtuBeStored = YtDlpEngine.resolveCookieHeader(
            url = "https://youtu.be/dQw4w9WgXcQ",
            explicitHeader = null,
            cookieRepository = cookieRepo,
            webViewCookieReader = { null },
        )
        assertNotNull(youtuBeStored)
        assertTrue(youtuBeStored!!.contains("SID=stale_sid"))
        assertTrue(youtuBeStored.contains("SAPISID=stored_sapisid"))

        val b23Cookie = YtDlpEngine.resolveCookieHeader(
            url = "https://b23.tv/BV1xx411c7mD",
            explicitHeader = null,
            cookieRepository = cookieRepo,
            webViewCookieReader = { null },
        )
        assertEquals("SESSDATA=bili_stored", b23Cookie)

        // Fresher WebView cookies override stale stored cookies
        val mergedWithWebView = YtDlpEngine.resolveCookieHeader(
            url = "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
            explicitHeader = "SID=explicit_older",
            cookieRepository = cookieRepo,
            webViewCookieReader = { probeUrl ->
                if (probeUrl.contains("youtube.com")) "SID=fresh_webview_sid; __Secure-1PSIDTS=fresh_ts" else null
            },
        )
        assertNotNull(mergedWithWebView)
        assertTrue(mergedWithWebView!!.contains("SID=fresh_webview_sid"))
        assertTrue(mergedWithWebView.contains("__Secure-1PSIDTS=fresh_ts"))
        assertTrue(mergedWithWebView.contains("SAPISID=stored_sapisid"))
        assertFalse(mergedWithWebView.contains("SID=stale_sid"))

        val netscape = YtDlpEngine.buildNetscapeCookieText("youtube.com", mergedWithWebView)
        assertTrue(netscape.contains(".youtube.com\tTRUE\t/\tTRUE\t0\tSID\tfresh_webview_sid"))
    }

    @Test
    fun `youtube fallback plan generation builds client chain, remote ejs fallback, and preferred client priority`() {
        val noCookiePlans = YtDlpEngine.buildFallbackPlans(
            url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            hasCookies = false,
        )
        assertEquals(
            listOf(
                YtDlpExtractionPlan("android_vr", false, false),
                YtDlpExtractionPlan(null, false, true),
                YtDlpExtractionPlan("mweb", false, true),
                YtDlpExtractionPlan("web_embedded", false, true),
            ),
            noCookiePlans,
        )

        val cookiePlans = YtDlpEngine.buildFallbackPlans(
            url = "https://youtu.be/dQw4w9WgXcQ",
            hasCookies = true,
        )
        assertEquals(
            listOf(
                YtDlpExtractionPlan("android_vr", false, false),
                YtDlpExtractionPlan(null, false, true),
                YtDlpExtractionPlan(null, true, true),
                YtDlpExtractionPlan("mweb", false, true),
                YtDlpExtractionPlan("web_embedded", false, true),
                YtDlpExtractionPlan("web_safari", true, true),
            ),
            cookiePlans,
        )

        val cachedLegacyTvPlans = YtDlpEngine.buildFallbackPlans(
            url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            hasCookies = true,
            preferredClient = "tv",
        )
        assertEquals(YtDlpExtractionPlan("android_vr", false, false), cachedLegacyTvPlans.first())

        val cachedMwebPlans = YtDlpEngine.buildFallbackPlans(
            url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            hasCookies = true,
            preferredClient = "mweb",
        )
        assertEquals(YtDlpExtractionPlan("mweb", false, false), cachedMwebPlans.first())
        assertEquals(YtDlpExtractionPlan("mweb", false, true), cachedMwebPlans[1])

        val biliPlans = YtDlpEngine.buildFallbackPlans(
            url = "https://www.bilibili.com/video/BV1xx411c7mD",
            hasCookies = true,
        )
        assertEquals(
            listOf(
                YtDlpExtractionPlan(null, true, false),
                YtDlpExtractionPlan(null, false, false),
            ),
            biliPlans,
        )

        assertTrue(YtDlpEngine.isSubtitleError("ERROR: Unable to download video subtitles for 'en': HTTP Error 429: Too Many Requests"))
        assertTrue(YtDlpEngine.isThumbnailOrEmbedError("ERROR: Thumbnail embedding is not supported for webm"))
        assertTrue(YtDlpEngine.shouldFallbackForError("ERROR: [youtube] Sign in to confirm you're not a bot"))
        assertTrue(YtDlpEngine.shouldFallbackForError("ERROR: [youtube] Rhz7mh_e4PE: The page needs to be reloaded."))
        val aria2Line = "[#2089b0 45MiB/150MiB(30%) CN:16 DL:18.5MiB ETA:5s]"
        assertTrue(YtDlpEngine.parseSpeedBytesPerSec(aria2Line) > 18L * 1024L * 1024L)
        assertTrue(YtDlpEngine.parseTotalBytes(aria2Line) >= 150L * 1024L * 1024L)
        assertEquals(0.30f, YtDlpEngine.parseAria2ProgressFraction(aria2Line) ?: 0f, 0.001f)
        assertTrue(YtDlpEngine.isAria2cError("ERROR: aria2c exited with code 1"))
        assertTrue(YtDlpEngine.isRateLimitOrBotError("ERROR: [youtube] Sign in to confirm you're not a bot"))
        assertTrue(YtDlpEngine.isRateLimitOrBotError("HTTP Error 429: Too Many Requests"))
        assertTrue(YtDlpEngine.isMergingLine("[Merger] Merging formats into \"/tmp/out.mp4\""))
        assertTrue(YtDlpEngine.isMergingLine("size=   10240kB time=00:00:12.34 bitrate=6794.0kbits/s speed=12.4x"))
    }

    @Test
    fun `proc stat parsing and descendant pid tree collection target children before parent`() {
        val statLine = "4512 (libqjs.so (v1)) S 4500 4500 100 0 -1 4194304 10 0 0 0 0 0 0 0 20 0 1 0 12345 0 0"
        assertEquals(4500, YtDlpEngine.parseProcStatPpid(statLine))

        val ppidMap = mapOf(
            100 to 1,    // app process
            4500 to 100, // yt-dlp python
            4512 to 4500, // qjs child
            4515 to 4500, // ffmpeg child
            4520 to 4515, // ffmpeg grandchild
            4600 to 100, // unrelated concurrent task
        )
        val targets = YtDlpEngine.collectDescendantPids(listOf(4500), ppidMap, excludePid = 100)
        assertTrue(targets.containsAll(listOf(4512, 4515, 4520, 4500)))
        assertFalse(targets.contains(100))
        assertFalse(targets.contains(4600))
        assertTrue(targets.indexOf(4520) < targets.indexOf(4515))
        assertTrue(targets.indexOf(4515) < targets.indexOf(4500))
    }

    @Test
    fun `request store persists non-secret metadata and bridge rehydrates fresh cookies after restart`() = runBlocking {
        val storeDir = tempFolder.newFolder("download_requests")
        val store = DownloadRequestStore(storeDir)
        val customFormat = SourceClassifier.buildCustomFormatOption("4K 60fps", "MKV", estimatedBytes = 999_000L)
        val original = DownloadRequest(
            url = "https://youtu.be/dQw4w9WgXcQ",
            title = "Rick Astley",
            sourceType = DownloadSourceType.YT_DLP,
            formatOption = customFormat,
            outputDirectory = "/storage/emulated/0/Download/CustomFlowBox",
            saveToGallery = true,
            embedThumbnail = false,
            embedMetadata = true,
            subtitleLanguage = "zh-Hant,en",
            threadCount = 12,
            cookieHeader = "SID=plaintext_secret_do_not_write",
            customHeaders = mapOf(
                "Referer" to "https://www.youtube.com/",
                "Authorization" to "Bearer secret_token",
                "Cookie" to "secret=1",
            ),
        )

        store.save("task-abc", original)
        val rawDiskJson = File(storeDir, "task-abc.json").readText()
        assertFalse(rawDiskJson.contains("plaintext_secret_do_not_write"))
        assertFalse(rawDiskJson.contains("secret_token"))
        assertTrue(rawDiskJson.contains("https://www.youtube.com/"))

        val reloaded = store.load("task-abc")
        assertNotNull(reloaded)
        assertNull(reloaded!!.cookieHeader)
        assertFalse(reloaded.customHeaders.containsKey("Authorization"))
        assertFalse(reloaded.customHeaders.containsKey("Cookie"))
        assertEquals("/storage/emulated/0/Download/CustomFlowBox", reloaded.outputDirectory)
        assertEquals(customFormat, reloaded.formatOption)
        assertEquals(12, reloaded.threadCount)
        assertEquals("zh-Hant,en", reloaded.subtitleLanguage)
        assertFalse(reloaded.embedThumbnail)
        assertEquals("https://youtu.be/dQw4w9WgXcQ", reloaded.url)
        assertEquals(DownloadSourceType.YT_DLP, reloaded.sourceType)

        // Full bridge restart simulation with fresh CookieRepository re-hydration + MERGING status emission
        val container = TestAppContainer()
        container.repositories.cookies.saveCookie(
            SiteCookieRecord(domain = "youtube.com", cookieString = "SID=initial_cookie", updatedAtMillis = 100L),
        )

        val gate1 = CompletableDeferred<Unit>()
        val runner1 = FakeDownloadTaskRunner(
            tempDir = tempFolder.newFolder("dl1"),
            holdExecution = gate1,
        )
        val bridge1 = FlowBoxDownloadEngineBridge(
            context = null,
            appContainer = container,
            runner = runner1,
            startForegroundService = {},
            enqueueScheduleWorker = {},
            isWifiOnlyBlocked = { false },
            requestStoreDirectory = storeDir,
        )
        val task = bridge1.enqueueDownload(original).getOrThrow()
        withTimeout(3_000L) {
            container.repositories.downloads.observeTaskById(task.id).first { it != null && it.progress >= 0.5f }
        }
        bridge1.pauseTask(task.id).getOrThrow()
        gate1.complete(Unit)

        // Update cookies in repository before simulated restart
        container.repositories.cookies.saveCookie(
            SiteCookieRecord(domain = "youtube.com", cookieString = "SID=fresh_after_restart", updatedAtMillis = 500L),
        )

        var sawMerging = false
        val runner2 = object : DownloadTaskRunner {
            val capturedRequests = mutableListOf<DownloadRequest>()
            override suspend fun analyze(url: String, sourceType: DownloadSourceType, cookieHeader: String?) =
                runner1.analyze(url, sourceType, cookieHeader)

            override suspend fun execute(
                taskId: String,
                request: DownloadRequest,
                onMetadataResolved: suspend (String, List<TorrentFileEntry>, Long) -> Unit,
                onProgress: suspend (EngineProgressSnapshot) -> Unit,
            ): Result<File> {
                capturedRequests += request
                onProgress(
                    EngineProgressSnapshot(
                        progress = 0.99f,
                        downloadedBytes = 990L,
                        totalBytes = 1000L,
                        speedBytesPerSec = 0L,
                        etaSeconds = null,
                        isMerging = true,
                    ),
                )
                val statusSnapshot = container.repositories.downloads.getTaskById(taskId)?.status
                if (statusSnapshot == DownloadStatus.MERGING) {
                    sawMerging = true
                }
                val f = File(tempFolder.newFolder("dl2"), "final.mkv").apply { writeText("ok") }
                return Result.success(f)
            }

            override fun pause(taskId: String, sourceType: DownloadSourceType) = Unit
            override fun cancel(taskId: String, sourceType: DownloadSourceType) = Unit
            override suspend fun updateYtDlp(): Result<String> = Result.success("ok")
            override suspend fun postProcessCompletedFile(task: DownloadTask, file: File): String = file.absolutePath
        }

        val bridge2 = FlowBoxDownloadEngineBridge(
            context = null,
            appContainer = container,
            runner = runner2,
            startForegroundService = {},
            enqueueScheduleWorker = {},
            isWifiOnlyBlocked = { false },
            requestStoreDirectory = storeDir,
        )
        bridge2.resumeTask(task.id).getOrThrow()

        val finished = withTimeout(3_000L) {
            container.repositories.downloads.observeTaskById(task.id).first { it?.status == DownloadStatus.COMPLETED }
        }
        assertEquals(DownloadStatus.COMPLETED, finished?.status)
        assertTrue(sawMerging)
        assertEquals(1, runner2.capturedRequests.size)
        val resumedReq = runner2.capturedRequests.single()
        assertEquals("SID=fresh_after_restart", resumedReq.cookieHeader)
        assertEquals("/storage/emulated/0/Download/CustomFlowBox", resumedReq.outputDirectory)
        assertEquals(12, resumedReq.threadCount)
        assertEquals("zh-Hant,en", resumedReq.subtitleLanguage)
        assertEquals(customFormat, resumedReq.formatOption)

        // Format and source pill helpers
        assertEquals("4K 60fps MKV", DownloadsUiMapper.buildFormatPillLabel(finished!!))
        assertEquals("YouTube", DownloadsUiMapper.buildSourcePillLabel(finished))
    }

    @Test
    fun `ytdlp sequential pacer enforces 1-at-a-time yt queue, cooldown jitter, batch break, and rate-limit auto-pause`() = runBlocking {
        // Cooldown math: first track starts immediately; 2..10 add jitter; 11th adds 12-16s batch rest
        assertEquals(
            0L,
            YtDlpSequentialPacer.computeCooldownDelayMs(
                completedTrackCount = 0,
                lastFinishedAtMs = 0L,
                backoffUntilMs = 0L,
                nowMs = 1_000L,
                trackJitterMs = 4_000L,
                batchRestMs = 14_000L,
            ),
        )
        assertEquals(
            4_000L,
            YtDlpSequentialPacer.computeCooldownDelayMs(
                completedTrackCount = 1,
                lastFinishedAtMs = 10_000L,
                backoffUntilMs = 0L,
                nowMs = 10_000L,
                trackJitterMs = 4_000L,
                batchRestMs = 14_000L,
            ),
        )
        assertEquals(
            18_000L,
            YtDlpSequentialPacer.computeCooldownDelayMs(
                completedTrackCount = 10,
                lastFinishedAtMs = 50_000L,
                backoffUntilMs = 0L,
                nowMs = 50_000L,
                trackJitterMs = 4_000L,
                batchRestMs = 14_000L,
            ),
        )
        assertEquals(30_000L, YtDlpSequentialPacer.computeExponentialBackoffMs(1))
        assertEquals(60_000L, YtDlpSequentialPacer.computeExponentialBackoffMs(2))
        assertEquals(120_000L, YtDlpSequentialPacer.computeExponentialBackoffMs(3))

        // Integration: 2 YT_DLP tasks run strictly 1-at-a-time while DIRECT_HTTP runs concurrently
        val container = TestAppContainer()
        val recordedCooldowns = mutableListOf<Long>()
        val pacer = YtDlpSequentialPacer(
            clockMillis = { 10_000L },
            sleepFn = { ms -> recordedCooldowns += ms },
            trackCooldownJitterMs = { 3_200L },
            batchRestJitterMs = { 14_000L },
        )

        val ytActiveCount = AtomicInteger(0)
        val maxConcurrentYt = AtomicInteger(0)
        val httpGate = CompletableDeferred<Unit>()
        val httpStarted = CompletableDeferred<Unit>()
        val yt1Gate = CompletableDeferred<Unit>()
        val yt1Started = CompletableDeferred<Unit>()
        val outDir = tempFolder.newFolder("seq_out")

        val runner = object : DownloadTaskRunner {
            override suspend fun analyze(url: String, sourceType: DownloadSourceType, cookieHeader: String?) =
                Result.failure<MediaInfo>(UnsupportedOperationException())

            override suspend fun execute(
                taskId: String,
                request: DownloadRequest,
                onMetadataResolved: suspend (String, List<TorrentFileEntry>, Long) -> Unit,
                onProgress: suspend (EngineProgressSnapshot) -> Unit,
            ): Result<File> {
                if (request.sourceType == DownloadSourceType.YT_DLP) {
                    val active = ytActiveCount.incrementAndGet()
                    maxConcurrentYt.updateAndGet { prev -> maxOf(prev, active) }
                    try {
                        if (request.url.contains("v=1")) {
                            yt1Started.complete(Unit)
                            yt1Gate.await()
                        }
                        val f = File(outDir, "$taskId.m4a").apply { writeText("ok") }
                        return Result.success(f)
                    } finally {
                        ytActiveCount.decrementAndGet()
                    }
                } else {
                    httpStarted.complete(Unit)
                    httpGate.await()
                    val f = File(outDir, "$taskId.bin").apply { writeText("ok") }
                    return Result.success(f)
                }
            }

            override fun pause(taskId: String, sourceType: DownloadSourceType) = Unit
            override fun cancel(taskId: String, sourceType: DownloadSourceType) = Unit
            override suspend fun updateYtDlp(): Result<String> = Result.success("ok")
            override suspend fun postProcessCompletedFile(task: DownloadTask, file: File): String = file.absolutePath
        }

        val bridge = FlowBoxDownloadEngineBridge(
            context = null,
            appContainer = container,
            runner = runner,
            startForegroundService = {},
            enqueueScheduleWorker = {},
            isWifiOnlyBlocked = { false },
            ytDlpPacer = pacer,
        )

        val yt1 = bridge.enqueueDownload(DownloadRequest(url = "https://www.youtube.com/watch?v=1", sourceType = DownloadSourceType.YT_DLP)).getOrThrow()
        withTimeout(3_000L) { yt1Started.await() }
        val yt2 = bridge.enqueueDownload(DownloadRequest(url = "https://www.youtube.com/watch?v=2", sourceType = DownloadSourceType.YT_DLP)).getOrThrow()
        val httpTask = bridge.enqueueDownload(DownloadRequest(url = "https://files.example.com/demo.mp4", sourceType = DownloadSourceType.DIRECT_HTTP)).getOrThrow()

        // HTTP task starts concurrently even while YT_DLP task 1 holds the sequential YouTube queue
        withTimeout(3_000L) { httpStarted.await() }
        assertEquals(DownloadStatus.QUEUED, container.repositories.downloads.getTaskById(yt2.id)?.status)

        yt1Gate.complete(Unit)
        httpGate.complete(Unit)

        withTimeout(3_000L) {
            container.repositories.downloads.observeTaskById(yt2.id).first { it?.status == DownloadStatus.COMPLETED }
            container.repositories.downloads.observeTaskById(httpTask.id).first { it?.status == DownloadStatus.COMPLETED }
        }
        assertEquals(1, maxConcurrentYt.get())
        assertEquals(listOf(3_200L), recordedCooldowns)

        // Rate-limit / bot rejection auto-pauses current and remaining queued YT tasks without hammering
        val rateLimitContainer = TestAppContainer()
        val rateLimitGate = CompletableDeferred<Unit>()
        val rateLimitStarted = CompletableDeferred<Unit>()
        val executedUrls = mutableListOf<String>()
        val rateLimitRunner = object : DownloadTaskRunner {
            override suspend fun analyze(url: String, sourceType: DownloadSourceType, cookieHeader: String?) =
                Result.failure<MediaInfo>(UnsupportedOperationException())

            override suspend fun execute(
                taskId: String,
                request: DownloadRequest,
                onMetadataResolved: suspend (String, List<TorrentFileEntry>, Long) -> Unit,
                onProgress: suspend (EngineProgressSnapshot) -> Unit,
            ): Result<File> {
                executedUrls += request.url
                rateLimitStarted.complete(Unit)
                rateLimitGate.await()
                return Result.failure(IllegalStateException("[youtube] Sign in to confirm you're not a bot"))
            }

            override fun pause(taskId: String, sourceType: DownloadSourceType) = Unit
            override fun cancel(taskId: String, sourceType: DownloadSourceType) = Unit
            override suspend fun updateYtDlp(): Result<String> = Result.success("ok")
            override suspend fun postProcessCompletedFile(task: DownloadTask, file: File): String = file.absolutePath
        }
        val rlBridge = FlowBoxDownloadEngineBridge(
            context = null,
            appContainer = rateLimitContainer,
            runner = rateLimitRunner,
            startForegroundService = {},
            enqueueScheduleWorker = {},
            isWifiOnlyBlocked = { false },
            ytDlpPacer = YtDlpSequentialPacer(
                clockMillis = { 10_000L },
                sleepFn = {},
                trackCooldownJitterMs = { 0L },
                batchRestJitterMs = { 0L },
            ),
        )
        val rl1 = rlBridge.enqueueDownload(DownloadRequest(url = "https://www.youtube.com/watch?v=rl1", sourceType = DownloadSourceType.YT_DLP)).getOrThrow()
        withTimeout(3_000L) { rateLimitStarted.await() }
        val rl2 = rlBridge.enqueueDownload(DownloadRequest(url = "https://www.youtube.com/watch?v=rl2", sourceType = DownloadSourceType.YT_DLP)).getOrThrow()
        rateLimitGate.complete(Unit)

        val rl1Done = withTimeout(3_000L) {
            rateLimitContainer.repositories.downloads.observeTaskById(rl1.id).first { it?.status == DownloadStatus.PAUSED }
        }
        val rl2Done = withTimeout(3_000L) {
            rateLimitContainer.repositories.downloads.observeTaskById(rl2.id).first { it?.status == DownloadStatus.PAUSED }
        }
        assertTrue(rl1Done!!.errorMessage.orEmpty().contains("保護"))
        assertTrue(rl2Done!!.errorMessage.orEmpty().contains("保護"))
        assertEquals(listOf("https://www.youtube.com/watch?v=rl1"), executedUrls)
    }

    @Test
    fun `queued tasks belong to scheduled tab, failed tasks clear in batch, and concurrent yt downloads run 3 at once`() = runBlocking {
        val downloading = DownloadTask(
            id = "dl_active",
            title = "Active Song",
            sourceUrl = "https://www.youtube.com/watch?v=a1",
            sourceType = DownloadSourceType.YT_DLP,
            status = DownloadStatus.DOWNLOADING,
        )
        val queued = DownloadTask(
            id = "dl_queued",
            title = "Waiting Song",
            sourceUrl = "https://www.youtube.com/watch?v=q1",
            sourceType = DownloadSourceType.YT_DLP,
            status = DownloadStatus.QUEUED,
        )
        val failed1 = DownloadTask(
            id = "dl_fail1",
            title = "Failed 1",
            sourceUrl = "https://www.youtube.com/watch?v=f1",
            sourceType = DownloadSourceType.YT_DLP,
            status = DownloadStatus.FAILED,
        )
        val failed2 = DownloadTask(
            id = "dl_fail2",
            title = "Failed 2",
            sourceUrl = "https://www.youtube.com/watch?v=f2",
            sourceType = DownloadSourceType.YT_DLP,
            status = DownloadStatus.FAILED,
        )

        val all = listOf(downloading, queued, failed1, failed2)
        val activeTab = DownloadsUiMapper.filterTasks(all, DownloadQueueFilter.ACTIVE)
        val scheduledTab = DownloadsUiMapper.filterTasks(all, DownloadQueueFilter.SCHEDULED)
        assertFalse(activeTab.any { it.id == "dl_queued" })
        assertTrue(scheduledTab.any { it.id == "dl_queued" })
        assertEquals(3, activeTab.size)

        // Batch delete failed tasks
        val container = TestAppContainer()
        all.forEach { container.repositories.downloads.upsertTask(it) }
        container.repositories.downloads.clearFailed()
        val remaining = container.repositories.downloads.observeTasks().first()
        assertEquals(2, remaining.size)
        assertFalse(remaining.any { it.status == DownloadStatus.FAILED })

        // Concurrent 3-at-a-time music downloads
        val concContainer = TestAppContainer()
        concContainer.repositories.settings.updateMaxConcurrentYtDownloads(3)
        val activeNow = AtomicInteger(0)
        val peakActive = AtomicInteger(0)
        val threeRunning = CompletableDeferred<Unit>()
        val releaseGate = CompletableDeferred<Unit>()
        val outDir = tempFolder.newFolder("conc_music")

        val concRunner = object : DownloadTaskRunner {
            override suspend fun analyze(url: String, sourceType: DownloadSourceType, cookieHeader: String?) =
                Result.failure<MediaInfo>(UnsupportedOperationException())

            override suspend fun execute(
                taskId: String,
                request: DownloadRequest,
                onMetadataResolved: suspend (String, List<TorrentFileEntry>, Long) -> Unit,
                onProgress: suspend (EngineProgressSnapshot) -> Unit,
            ): Result<File> {
                val cur = activeNow.incrementAndGet()
                peakActive.updateAndGet { prev -> maxOf(prev, cur) }
                if (cur >= 3) threeRunning.complete(Unit)
                try {
                    releaseGate.await()
                    return Result.success(File(outDir, "$taskId.mp3").apply { writeText("mp3") })
                } finally {
                    activeNow.decrementAndGet()
                }
            }

            override fun pause(taskId: String, sourceType: DownloadSourceType) = Unit
            override fun cancel(taskId: String, sourceType: DownloadSourceType) = Unit
            override suspend fun updateYtDlp(): Result<String> = Result.success("ok")
            override suspend fun postProcessCompletedFile(task: DownloadTask, file: File): String = file.absolutePath
        }

        val concBridge = FlowBoxDownloadEngineBridge(
            context = null,
            appContainer = concContainer,
            runner = concRunner,
            startForegroundService = {},
            enqueueScheduleWorker = {},
            isWifiOnlyBlocked = { false },
        )

        val t1 = concBridge.enqueueDownload(DownloadRequest(url = "https://www.youtube.com/watch?v=s1", sourceType = DownloadSourceType.YT_DLP)).getOrThrow()
        val t2 = concBridge.enqueueDownload(DownloadRequest(url = "https://www.youtube.com/watch?v=s2", sourceType = DownloadSourceType.YT_DLP)).getOrThrow()
        val t3 = concBridge.enqueueDownload(DownloadRequest(url = "https://www.youtube.com/watch?v=s3", sourceType = DownloadSourceType.YT_DLP)).getOrThrow()
        val t4 = concBridge.enqueueDownload(DownloadRequest(url = "https://www.youtube.com/watch?v=s4", sourceType = DownloadSourceType.YT_DLP)).getOrThrow()

        withTimeout(3_000L) { threeRunning.await() }
        assertEquals(3, peakActive.get())
        val tasksSnapshot = withTimeout(3_000L) {
            concContainer.repositories.downloads.observeTasks().first { list ->
                list.size == 4 && list.count { it.status == DownloadStatus.DOWNLOADING } == 3
            }
        }
        assertEquals(1, tasksSnapshot.count { it.status == DownloadStatus.QUEUED })

        releaseGate.complete(Unit)
        withTimeout(3_000L) {
            concContainer.repositories.downloads.observeTasks().first { list ->
                list.size == 4 && list.all { it.status == DownloadStatus.COMPLETED }
            }
        }
        assertEquals(3, peakActive.get())
    }

    @Test
    fun downloadsQueueFilterIncludesTransfersTab() {
        assertEquals("傳輸紀錄", DownloadQueueFilter.TRANSFERS.label)
        val tasks = listOf(
            DownloadTask(
                id = "d_active",
                sourceUrl = "https://example.com/a.mp4",
                title = "a.mp4",
                sourceType = DownloadSourceType.DIRECT_HTTP,
                status = DownloadStatus.DOWNLOADING,
            ),
            DownloadTask(
                id = "d_done",
                sourceUrl = "https://example.com/b.mp4",
                title = "b.mp4",
                sourceType = DownloadSourceType.DIRECT_HTTP,
                status = DownloadStatus.COMPLETED,
            ),
        )
        assertEquals(1, DownloadsUiMapper.filterTasks(tasks, DownloadQueueFilter.ACTIVE).size)
        assertEquals(1, DownloadsUiMapper.filterTasks(tasks, DownloadQueueFilter.COMPLETED).size)
        assertTrue(DownloadsUiMapper.filterTasks(tasks, DownloadQueueFilter.TRANSFERS).isEmpty())
    }

    @Test
    fun sniffedStreamDownloadHelperRanksAndSanitizesSafely() {
        val audio = SniffedMediaItem(
            id = "s1",
            url = "https://cdn.example.com/audio.m4a",
            title = "audio.m4a",
            mediaType = SniffedMediaType.AUDIO,
            sizeBytes = 2_000_000L,
        )
        val mp4 = SniffedMediaItem(
            id = "s2",
            url = "https://cdn.example.com/video.mp4",
            title = "video.mp4",
            mediaType = SniffedMediaType.MP4,
            sizeBytes = 50_000_000L,
            headers = mapOf(
                "User-Agent" to "Mozilla/5.0 Custom",
                "Cookie" to "secret=1",
                "Authorization" to "Bearer abc",
            ),
            pageUrl = "https://site.example.com/watch/123",
        )
        val hls = SniffedMediaItem(
            id = "s3",
            url = "https://cdn.example.com/playlist.m3u8",
            title = "playlist.m3u8",
            mediaType = SniffedMediaType.HLS_M3U8,
        )

        val ranked = SniffedStreamDownloadHelper.rankStreamsForDownload(listOf(audio, mp4, hls, mp4))
        assertEquals(listOf("s3", "s2", "s1"), ranked.map { it.id })

        val headers = SniffedStreamDownloadHelper.buildStreamHeaders(
            item = mp4,
            pageUrl = "https://site.example.com/fallback",
            baseHeaders = mapOf("User-Agent" to "BaseUA", "Cookie" to "bad=1"),
        )
        assertEquals("Mozilla/5.0 Custom", headers["User-Agent"])
        assertEquals("https://site.example.com/watch/123", headers["Referer"])
        assertFalse(headers.keys.any { it.equals("Cookie", ignoreCase = true) })
        assertFalse(headers.keys.any { it.equals("Authorization", ignoreCase = true) })

        val sanitizedWithFallback = SniffedStreamDownloadHelper.sanitizeAnalyzeError(
            "[generic] Got HTTP Error 403 caused by Cloudflare anti-bot challenge; try again with --extractor-args \"generic:impersonate\"",
            hasSniffedFallback = true,
        )
        assertNotNull(sanitizedWithFallback)
        assertFalse(sanitizedWithFallback!!.contains("impersonate"))
        assertFalse(sanitizedWithFallback.contains("--extractor-args"))
        assertTrue(sanitizedWithFallback.contains("偵測"))

        assertTrue(SniffedStreamDownloadHelper.isGenericStreamTitle("playlist.m3u8", hls.url))
        assertFalse(SniffedStreamDownloadHelper.isGenericStreamTitle("CUS-2470 Full Video", hls.url))
    }

    @Test
    fun ytDlpAutoUpdateCoordinatorHandlesStartupRetryOfflineAndToggle() = runBlocking {
        val settingsRepo = InMemorySettingsRepository()
        var online = true
        var updateCalls = 0
        var shouldUpdateVersion = true
        var fakeClock = 1_000L

        val coordinator = YtDlpAutoUpdateCoordinator(
            settingsRepository = settingsRepo,
            isNetworkAvailable = { online },
            performUpdate = {
                updateCalls += 1
                YtDlpUpdateOutcome(version = "2026.12.07", updated = shouldUpdateVersion)
            },
            shouldSkipErrorRetry = { err -> YtDlpEngine.isExplicitRateLimit429(err.message.orEmpty()) },
            clockMillis = { fakeClock },
            cooldownMillis = 60_000L,
        )

        // Offline skips immediately without running update
        online = false
        assertEquals("offline", coordinator.autoUpdateIfEnabled().getOrThrow())
        assertEquals(0, updateCalls)

        // Disabled toggle skips startup update
        online = true
        settingsRepo.updateSettings { it.copy(autoUpdateYtDlp = false) }
        assertEquals("disabled", coordinator.autoUpdateIfEnabled().getOrThrow())
        assertEquals(0, updateCalls)

        // Enabled + online updates and persists version
        settingsRepo.updateSettings { it.copy(autoUpdateYtDlp = true) }
        assertEquals("2026.12.07", coordinator.autoUpdateIfEnabled().getOrThrow())
        assertEquals(1, updateCalls)
        assertEquals("2026.12.07", settingsRepo.getSettings().ytDlpVersion)

        // Advance past cooldown: failure triggers exactly one update + retry
        fakeClock += 120_000L
        var attemptCount = 0
        val retryOutcome = coordinator.runWithAutoUpdateRetry {
            attemptCount += 1
            if (attemptCount == 1) {
                Result.failure(IllegalStateException("ERROR: [youtube] rmPzvUfh6-Q: This video is unavailable"))
            } else {
                Result.success("recovered")
            }
        }
        assertEquals("recovered", retryOutcome.getOrThrow())
        assertEquals(2, attemptCount)
        assertEquals(2, updateCalls)

        // Explicit 429 rate-limit does NOT trigger update+retry
        fakeClock += 120_000L
        var rateLimitAttempts = 0
        val rateLimitOutcome = coordinator.runWithAutoUpdateRetry<String> {
            rateLimitAttempts += 1
            Result.failure(IllegalStateException("HTTP Error 429: Too Many Requests"))
        }
        assertTrue(rateLimitOutcome.isFailure)
        assertEquals(1, rateLimitAttempts)
        assertEquals(2, updateCalls)

        // Toggle off prevents retry on failure
        settingsRepo.updateSettings { it.copy(autoUpdateYtDlp = false) }
        var disabledAttempts = 0
        val disabledOutcome = coordinator.runWithAutoUpdateRetry<String> {
            disabledAttempts += 1
            Result.failure(IllegalStateException("Video unavailable"))
        }
        assertTrue(disabledOutcome.isFailure)
        assertEquals(1, disabledAttempts)
        assertEquals(2, updateCalls)
    }
}
