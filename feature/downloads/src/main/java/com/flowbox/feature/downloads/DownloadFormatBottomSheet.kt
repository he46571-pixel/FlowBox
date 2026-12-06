package com.flowbox.feature.downloads

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Hd
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.core.designsystem.FlowBoxColors
import com.flowbox.core.designsystem.FlowBoxGlassCard
import com.flowbox.core.designsystem.LocalFlowBoxColors
import com.flowbox.core.model.AppSettings
import com.flowbox.core.model.AutoArchiveRule
import com.flowbox.core.model.DownloadRequest
import com.flowbox.core.model.DownloadSourceType
import com.flowbox.core.model.MediaFormatOption
import com.flowbox.core.model.MediaInfo
import com.flowbox.core.model.SniffedMediaItem
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadFormatBottomSheet(
    initialUrl: String,
    appContainer: FlowBoxAppContainer,
    onDismiss: () -> Unit,
    onStarted: () -> Unit,
    modifier: Modifier = Modifier,
    initialCookieHeader: String? = null,
    initialSniffedStreams: List<SniffedMediaItem> = emptyList(),
    initialPageTitle: String? = null,
    initialCustomHeaders: Map<String, String> = emptyMap(),
) {
    val colors = LocalFlowBoxColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val settings by appContainer.repositories.settings.observeSettings()
        .collectAsStateWithLifecycle(initialValue = AppSettings())
    val archiveRules by appContainer.repositories.autoArchive.observeRules()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val cleanUrl = remember(initialUrl) { initialUrl.trim() }
    val rankedStreams = remember(cleanUrl, initialSniffedStreams) {
        SniffedStreamDownloadHelper.rankStreamsForDownload(initialSniffedStreams)
    }
    val initiallyMatchedStream = remember(cleanUrl, rankedStreams) {
        rankedStreams.firstOrNull { it.url == cleanUrl }
    }
    var selectedStreamUrl by remember(cleanUrl) {
        mutableStateOf(initiallyMatchedStream?.url)
    }
    var userChoseSourceManually by remember(cleanUrl) {
        mutableStateOf(initiallyMatchedStream != null)
    }
    val effectiveTargetUrl = selectedStreamUrl ?: cleanUrl
    val activeStreamItem = remember(selectedStreamUrl, rankedStreams) {
        selectedStreamUrl?.let { target -> rankedStreams.firstOrNull { it.url == target } }
    }
    val effectiveCustomHeaders = remember(activeStreamItem, cleanUrl, initialCustomHeaders) {
        SniffedStreamDownloadHelper.buildStreamHeaders(
            item = activeStreamItem,
            pageUrl = cleanUrl,
            baseHeaders = initialCustomHeaders,
        )
    }

    val inferredType = remember(effectiveTargetUrl) { SourceClassifier.classifySourceType(effectiveTargetUrl) }
    val isTorrent = inferredType == DownloadSourceType.MAGNET || inferredType == DownloadSourceType.TORRENT_FILE
    val hasMixedVideoAndPlaylist = remember(cleanUrl, selectedStreamUrl) {
        selectedStreamUrl == null && SourceClassifier.hasVideoAndPlaylistParams(cleanUrl)
    }

    var isAnalyzing by remember(cleanUrl) { mutableStateOf(cleanUrl.isNotBlank()) }
    var analyzeError by remember(cleanUrl) { mutableStateOf<String?>(null) }
    var fallbackNotice by remember(cleanUrl) { mutableStateOf<String?>(null) }
    var mediaInfo by remember(cleanUrl) { mutableStateOf<MediaInfo?>(null) }
    var singleMediaInfo by remember(cleanUrl) { mutableStateOf<MediaInfo?>(null) }
    var batchPlaylistMode by rememberSaveable(cleanUrl) { mutableStateOf(true) }

    var selectedPresetId by rememberSaveable(cleanUrl) { mutableStateOf(settings.defaultFormatId) }
    var presetUserChanged by remember(cleanUrl) { mutableStateOf(false) }
    var selectedThreads by rememberSaveable(cleanUrl) { mutableIntStateOf(settings.downloadThreads.coerceIn(1, 32)) }
    var threadsUserChanged by remember(cleanUrl) { mutableStateOf(false) }
    var advancedExpanded by rememberSaveable(cleanUrl) { mutableStateOf(false) }
    var selectedResolution by rememberSaveable(cleanUrl) { mutableStateOf("1080p") }
    var selectedContainer by rememberSaveable(cleanUrl) { mutableStateOf("MP4") }
    var useCustomFormat by rememberSaveable(cleanUrl) { mutableStateOf(false) }

    var minTracksLimit by rememberSaveable(cleanUrl) { mutableIntStateOf(settings.playlistMinTracks.coerceIn(1, 10)) }
    var maxTracksLimit by rememberSaveable(cleanUrl) { mutableIntStateOf(settings.playlistMaxTracks.coerceIn(5, 100)) }
    var limitsUserChanged by remember(cleanUrl) { mutableStateOf(false) }
    var rangeStartInput by rememberSaveable(cleanUrl) { mutableIntStateOf(1) }
    var rangeEndInput by rememberSaveable(cleanUrl) { mutableIntStateOf(settings.playlistMaxTracks.coerceIn(5, 100)) }
    var trackListExpanded by rememberSaveable(cleanUrl) { mutableStateOf(false) }

    var embedSubtitles by rememberSaveable(cleanUrl) { mutableStateOf(true) }
    var embedThumbnail by rememberSaveable(cleanUrl) { mutableStateOf(true) }
    var saveToGallery by rememberSaveable(cleanUrl) { mutableStateOf(false) }
    var scheduleForLater by rememberSaveable(cleanUrl) { mutableStateOf(false) }
    var sequentialDownload by rememberSaveable(cleanUrl) { mutableStateOf(isTorrent) }

    var selectedArchiveRuleId by rememberSaveable(cleanUrl) { mutableStateOf(settings.defaultAutoArchiveRuleId) }
    var archiveUserChanged by remember(cleanUrl) { mutableStateOf(false) }
    var deleteLocalAfterArchive by rememberSaveable(cleanUrl) { mutableStateOf(false) }

    LaunchedEffect(
        settings.defaultFormatId,
        settings.downloadThreads,
        settings.defaultAutoArchiveRuleId,
        settings.playlistMinTracks,
        settings.playlistMaxTracks,
    ) {
        if (!presetUserChanged) selectedPresetId = settings.defaultFormatId
        if (!threadsUserChanged) selectedThreads = settings.downloadThreads.coerceIn(1, 32)
        if (!archiveUserChanged) selectedArchiveRuleId = settings.defaultAutoArchiveRuleId
        if (!limitsUserChanged) {
            minTracksLimit = settings.playlistMinTracks.coerceIn(1, 10)
            maxTracksLimit = settings.playlistMaxTracks.coerceIn(5, 100)
        }
    }

    val selectedTorrentIndices = remember(cleanUrl) { mutableStateListOf<Int>() }
    val selectedPlaylistIndices = remember(cleanUrl) { mutableStateListOf<Int>() }

    var showCellularConfirm by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }

    fun applyPlaylistRange(start: Int, end: Int, totalCount: Int) {
        if (totalCount <= 0) return
        val clampedStart = start.coerceIn(1, totalCount)
        val clampedEnd = end.coerceIn(clampedStart, totalCount)
        rangeStartInput = clampedStart
        rangeEndInput = clampedEnd
        selectedPlaylistIndices.clear()
        for (idx in (clampedStart - 1) until clampedEnd) {
            selectedPlaylistIndices.add(idx)
        }
    }

    LaunchedEffect(effectiveTargetUrl) {
        if (effectiveTargetUrl.isBlank()) {
            isAnalyzing = false
            return@LaunchedEffect
        }
        isAnalyzing = true
        analyzeError = null
        val result = appContainer.downloadEngineBridge.analyzeUrl(
            url = effectiveTargetUrl,
            cookieHeader = initialCookieHeader,
            customHeaders = effectiveCustomHeaders,
        )
        isAnalyzing = false
        result.onSuccess { info ->
            mediaInfo = info
            val discoveredPresets = info.availableFormats.filter { it.isQuickPreset }
            if (discoveredPresets.isNotEmpty() && !presetUserChanged && discoveredPresets.none { it.id == selectedPresetId }) {
                selectedPresetId = discoveredPresets.first().id
            }
            if (info.torrentFiles.isNotEmpty()) {
                selectedTorrentIndices.clear()
                selectedTorrentIndices.addAll(info.torrentFiles.filter { it.selected }.map { it.index })
                advancedExpanded = true
            }
            if (info.isPlaylist && info.playlistEntries.isNotEmpty()) {
                val initialEnd = minOf(info.playlistEntries.size, maxTracksLimit.coerceIn(5, 100))
                applyPlaylistRange(1, initialEnd, info.playlistEntries.size)
            }
        }.onFailure { err ->
            val canAutoSwitch = !userChoseSourceManually &&
                selectedStreamUrl == null &&
                rankedStreams.isNotEmpty()
            if (canAutoSwitch) {
                fallbackNotice = SniffedStreamDownloadHelper.sanitizeAnalyzeError(
                    rawError = err.message,
                    hasSniffedFallback = true,
                )
                selectedStreamUrl = rankedStreams.first().url
            } else {
                analyzeError = SniffedStreamDownloadHelper.sanitizeAnalyzeError(
                    rawError = err.message,
                    hasSniffedFallback = rankedStreams.isNotEmpty(),
                )
            }
        }
    }

    LaunchedEffect(batchPlaylistMode, mediaInfo) {
        if (hasMixedVideoAndPlaylist && !batchPlaylistMode && singleMediaInfo == null && mediaInfo?.isPlaylist == true) {
            val singleUrl = SourceClassifier.stripListParameter(cleanUrl)
            appContainer.downloadEngineBridge.analyzeUrl(singleUrl, initialCookieHeader, effectiveCustomHeaders)
                .onSuccess { info -> singleMediaInfo = info }
        }
    }

    val activeHeaderInfo = if (!batchPlaylistMode && hasMixedVideoAndPlaylist) {
        singleMediaInfo ?: mediaInfo
    } else {
        mediaInfo
    }
    val resolvedHeaderTitle = remember(activeHeaderInfo, initialPageTitle, effectiveTargetUrl) {
        val infoTitle = activeHeaderInfo?.title?.trim()
        when {
            !infoTitle.isNullOrBlank() &&
                !SniffedStreamDownloadHelper.isGenericStreamTitle(infoTitle, effectiveTargetUrl) -> infoTitle
            !initialPageTitle.isNullOrBlank() -> initialPageTitle.trim()
            !infoTitle.isNullOrBlank() -> infoTitle
            else -> SourceClassifier.inferTitleFromUrl(effectiveTargetUrl)
        }
    }

    val quickPresets = remember(activeHeaderInfo) {
        val discovered = activeHeaderInfo?.availableFormats?.filter { it.isQuickPreset }.orEmpty()
        if (discovered.isNotEmpty()) discovered.take(4) else MediaFormatOption.DEFAULT_QUICK_PRESETS
    }

    val activeFormatOption = remember(
        useCustomFormat,
        selectedPresetId,
        quickPresets,
        selectedResolution,
        selectedContainer,
    ) {
        if (useCustomFormat) {
            SourceClassifier.buildCustomFormatOption(selectedResolution, selectedContainer)
        } else {
            quickPresets.firstOrNull { it.id == selectedPresetId } ?: quickPresets.first()
        }
    }

    val isActivePlaylistBatch = batchPlaylistMode &&
        mediaInfo?.isPlaylist == true &&
        mediaInfo?.playlistEntries?.isNotEmpty() == true

    val playlistGuardrailError = if (isActivePlaylistBatch) {
        val count = selectedPlaylistIndices.size
        when {
            count < minTracksLimit -> "目前選取 $count 首，未達最低門檻 ($minTracksLimit 首)"
            count > maxTracksLimit -> "目前選取 $count 首，超過單次最高上限 ($maxTracksLimit 首)"
            else -> null
        }
    } else {
        null
    }

    val selectedRule = archiveRules.firstOrNull { it.id == selectedArchiveRuleId }
    val estimatedSizeLabel = activeFormatOption.estimatedBytes?.let { SourceClassifier.formatBytes(it) }

    fun submitDownload() {
        if (isSubmitting || cleanUrl.isBlank() || playlistGuardrailError != null) return
        isSubmitting = true
        scope.launch {
            appContainer.repositories.settings.updateSettings {
                it.copy(defaultFormatId = activeFormatOption.id)
            }
            val playlist = mediaInfo?.playlistEntries.orEmpty()
            if (batchPlaylistMode && mediaInfo?.isPlaylist == true && playlist.isNotEmpty()) {
                val baseDir = MediaStoreExporter.resolveDownloadDirectory(context, settings.defaultDownloadDirectory)
                val playlistFolderName = SourceClassifier.sanitizeDirectoryName(
                    mediaInfo?.title.orEmpty(),
                    fallback = "Playlist",
                )
                val targetSubdir = File(baseDir, playlistFolderName).apply { mkdirs() }.absolutePath
                val chosenIndices = selectedPlaylistIndices.distinct().filter { it in playlist.indices }.sorted()
                chosenIndices.forEach { idx ->
                    val entry = playlist.getOrNull(idx) ?: return@forEach
                    val numberedTitle = SourceClassifier.buildNumberedTrackTitle(
                        trackNumber1Based = idx + 1,
                        totalTracks = playlist.size,
                        rawTitle = entry.title,
                    )
                    appContainer.downloadEngineBridge.enqueueDownload(
                        DownloadRequest(
                            url = entry.url,
                            title = numberedTitle,
                            sourceType = SourceClassifier.classifySourceType(entry.url),
                            formatOption = activeFormatOption,
                            outputDirectory = targetSubdir,
                            saveToGallery = saveToGallery,
                            autoArchiveRuleId = selectedArchiveRuleId,
                            deleteLocalAfterArchive = deleteLocalAfterArchive,
                            scheduleForLater = scheduleForLater,
                            embedThumbnail = embedThumbnail,
                            embedMetadata = true,
                            subtitleLanguage = if (embedSubtitles) "zh-Hant,en" else null,
                            cookieHeader = initialCookieHeader,
                            customHeaders = effectiveCustomHeaders,
                            threadCount = selectedThreads,
                        ),
                    )
                }
            } else {
                val singleTargetUrl = if (hasMixedVideoAndPlaylist) {
                    SourceClassifier.stripListParameter(effectiveTargetUrl)
                } else {
                    effectiveTargetUrl
                }
                appContainer.downloadEngineBridge.enqueueDownload(
                    DownloadRequest(
                        url = singleTargetUrl,
                        title = resolvedHeaderTitle,
                        sourceType = SourceClassifier.classifySourceType(singleTargetUrl),
                        formatOption = activeFormatOption,
                        saveToGallery = saveToGallery,
                        autoArchiveRuleId = selectedArchiveRuleId,
                        deleteLocalAfterArchive = deleteLocalAfterArchive,
                        scheduleForLater = scheduleForLater,
                        selectedTorrentFileIndices = selectedTorrentIndices.toSet(),
                        sequentialDownload = sequentialDownload,
                        cookieHeader = initialCookieHeader,
                        customHeaders = effectiveCustomHeaders,
                        embedThumbnail = embedThumbnail,
                        embedMetadata = true,
                        subtitleLanguage = if (embedSubtitles) "zh-Hant,en" else null,
                        threadCount = selectedThreads,
                    ),
                )
            }
            isSubmitting = false
            onStarted()
        }
    }

    FlowBoxGlassCard(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .pointerInput(Unit) { detectTapGestures { } },
        cornerRadius = 26.dp,
        tintColor = colors.background.copy(alpha = 0.99f),
        useHazeBackdrop = false,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(colors.onSurfaceMuted.copy(alpha = 0.45f)),
            )

            SheetHeader(
                title = resolvedHeaderTitle,
                platform = SourceClassifier.detectPlatformBadge(effectiveTargetUrl, activeHeaderInfo?.sourceType ?: inferredType),
                durationSeconds = activeHeaderInfo?.durationSeconds,
                thumbnailUrl = activeHeaderInfo?.thumbnailUrl,
                isAnalyzing = isAnalyzing,
                onDismiss = onDismiss,
                colors = colors,
            )

            if (hasMixedVideoAndPlaylist) {
                PlaylistModeToggleBar(
                    batchPlaylistMode = batchPlaylistMode,
                    onSelectBatch = { batchPlaylistMode = it },
                    colors = colors,
                )
            }

            val noticeBannerText = fallbackNotice ?: analyzeError
            if (!noticeBannerText.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.surfaceElevated.copy(alpha = 0.96f))
                        .border(0.5.dp, colors.warning.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = colors.warning,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = noticeBannerText,
                        color = colors.onBackground,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (rankedStreams.isNotEmpty()) {
                FlowBoxGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 18.dp,
                    tintColor = colors.surfaceElevated.copy(alpha = 0.96f),
                    useHazeBackdrop = false,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Radar,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "瀏覽器已捕捉影音串流（${rankedStreams.size}）",
                                color = colors.onBackground,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (initiallyMatchedStream == null) {
                                SelectableChip(
                                    label = "原網頁連結",
                                    selected = selectedStreamUrl == null,
                                    onClick = {
                                        userChoseSourceManually = true
                                        fallbackNotice = null
                                        selectedStreamUrl = null
                                    },
                                    colors = colors,
                                )
                            }
                            rankedStreams.take(6).forEachIndexed { idx, stream ->
                                SelectableChip(
                                    label = SniffedStreamDownloadHelper.formatStreamChipLabel(idx, stream),
                                    selected = selectedStreamUrl == stream.url,
                                    onClick = {
                                        userChoseSourceManually = true
                                        fallbackNotice = null
                                        selectedStreamUrl = stream.url
                                    },
                                    colors = colors,
                                )
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                quickPresets.chunked(2).forEach { rowPresets ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        rowPresets.forEach { preset ->
                            val selected = !useCustomFormat && preset.id == activeFormatOption.id
                            QuickPresetCard(
                                preset = preset,
                                subtitleHint = when {
                                    preset.id == MediaFormatOption.PRESET_AUDIO_M4A.id -> "極速原生"
                                    preset.audioOnly -> "相容音訊"
                                    preset.id == MediaFormatOption.PRESET_BEST_QUALITY.id -> "高畫質"
                                    else -> "常用"
                                },
                                icon = when {
                                    preset.id == MediaFormatOption.PRESET_AUDIO_M4A.id -> Icons.Rounded.Bolt
                                    preset.audioOnly -> Icons.Rounded.AudioFile
                                    preset.id == MediaFormatOption.PRESET_BEST_QUALITY.id -> Icons.Rounded.HighQuality
                                    else -> Icons.Rounded.Hd
                                },
                                selected = selected,
                                onClick = {
                                    presetUserChanged = true
                                    useCustomFormat = false
                                    selectedPresetId = preset.id
                                },
                                modifier = Modifier.weight(1f),
                                colors = colors,
                            )
                        }
                        if (rowPresets.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            if (isActivePlaylistBatch) {
                val entries = mediaInfo!!.playlistEntries
                PlaylistRangeAndGuardrailCard(
                    entriesCount = entries.size,
                    selectedCount = selectedPlaylistIndices.size,
                    rangeStart = rangeStartInput,
                    rangeEnd = rangeEndInput,
                    minTracks = minTracksLimit,
                    maxTracks = maxTracksLimit,
                    maxConcurrent = settings.maxConcurrentYtDownloads.coerceIn(1, 5),
                    isAudioOnly = activeFormatOption.audioOnly,
                    guardrailError = playlistGuardrailError,
                    trackListExpanded = trackListExpanded,
                    onRangeStartChange = { next ->
                        applyPlaylistRange(next, maxOf(next, rangeEndInput), entries.size)
                    },
                    onRangeEndChange = { next ->
                        applyPlaylistRange(minOf(rangeStartInput, next), next, entries.size)
                    },
                    onApplyRange = {
                        applyPlaylistRange(rangeStartInput, rangeEndInput, entries.size)
                    },
                    onMinTracksChange = { next ->
                        limitsUserChanged = true
                        minTracksLimit = next.coerceIn(1, 10)
                    },
                    onMaxTracksChange = { next ->
                        limitsUserChanged = true
                        maxTracksLimit = next.coerceIn(5, 100)
                    },
                    onMaxConcurrentChange = { next ->
                        scope.launch {
                            appContainer.repositories.settings.updateMaxConcurrentYtDownloads(next.coerceIn(1, 5))
                        }
                    },
                    onToggleTrackList = { trackListExpanded = !trackListExpanded },
                    onQuickSelectCapped = {
                        val cap = minOf(entries.size, maxTracksLimit)
                        applyPlaylistRange(1, cap, entries.size)
                    },
                    onClearSelection = { selectedPlaylistIndices.clear() },
                    colors = colors,
                    trackListContent = {
                        entries.forEachIndexed { idx, entry ->
                            val checked = idx in selectedPlaylistIndices
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        if (checked) selectedPlaylistIndices.remove(idx)
                                        else selectedPlaylistIndices.add(idx)
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { isChecked ->
                                        if (isChecked) {
                                            if (idx !in selectedPlaylistIndices) selectedPlaylistIndices.add(idx)
                                        } else {
                                            selectedPlaylistIndices.remove(idx)
                                        }
                                    },
                                )
                                Text(
                                    text = "${(idx + 1).toString().padStart(2, '0')}. ${entry.title}",
                                    color = colors.onBackground,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                val dur = SourceClassifier.formatDuration(entry.durationSeconds)
                                if (dur.isNotBlank()) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = dur,
                                        color = colors.onSurfaceMuted,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    },
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { advancedExpanded = !advancedExpanded }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "進階格式與自訂",
                    color = colors.onBackground,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Icon(
                    imageVector = if (advancedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = "展開或收合進階設定",
                    tint = colors.onSurfaceMuted,
                )
            }

            AnimatedVisibility(visible = advancedExpanded) {
                FlowBoxGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    tintColor = colors.surfaceElevated.copy(alpha = 0.96f),
                    useHazeBackdrop = false,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (!isTorrent) {
                            Text(
                                text = "畫質解析度",
                                color = colors.onSurfaceMuted,
                                fontSize = 12.sp,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf("4K 60fps", "2K", "1080p60", "1080p", "720p", "480p").forEach { res ->
                                    SelectableChip(
                                        label = res,
                                        selected = useCustomFormat && selectedResolution == res,
                                        onClick = {
                                            useCustomFormat = true
                                            selectedResolution = res
                                        },
                                        colors = colors,
                                    )
                                }
                            }

                            Text(
                                text = "封裝格式",
                                color = colors.onSurfaceMuted,
                                fontSize = 12.sp,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf("MP4", "MKV", "WEBM", "MP3", "M4A", "FLAC", "OPUS").forEach { fmt ->
                                    SelectableChip(
                                        label = fmt,
                                        selected = useCustomFormat && selectedContainer == fmt,
                                        onClick = {
                                            useCustomFormat = true
                                            selectedContainer = fmt
                                        },
                                        colors = colors,
                                    )
                                }
                            }

                            SheetToggleRow(
                                icon = Icons.Rounded.Subtitles,
                                label = "內嵌繁體中文字幕 (SRT)",
                                checked = embedSubtitles,
                                onCheckedChange = { embedSubtitles = it },
                                colors = colors,
                            )
                            SheetToggleRow(
                                icon = Icons.Rounded.Image,
                                label = "內嵌影片封面與資訊",
                                checked = embedThumbnail,
                                onCheckedChange = { embedThumbnail = it },
                                colors = colors,
                            )
                        } else {
                            SheetToggleRow(
                                icon = Icons.Rounded.Movie,
                                label = "順序下載（邊下邊播・頭尾優先）",
                                checked = sequentialDownload,
                                onCheckedChange = { sequentialDownload = it },
                                colors = colors,
                            )

                            val files = mediaInfo?.torrentFiles.orEmpty()
                            if (files.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "種子內檔案挑選 (${selectedTorrentIndices.size}/${files.size})",
                                        color = colors.onBackground,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        text = if (selectedTorrentIndices.size == files.size) "取消全選" else "全選",
                                        color = colors.primary,
                                        fontSize = 12.sp,
                                        modifier = Modifier.clickable {
                                            if (selectedTorrentIndices.size == files.size) {
                                                selectedTorrentIndices.clear()
                                            } else {
                                                selectedTorrentIndices.clear()
                                                selectedTorrentIndices.addAll(files.map { it.index })
                                            }
                                        },
                                    )
                                }

                                files.take(25).forEach { entry ->
                                    val checked = entry.index in selectedTorrentIndices
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                if (checked) selectedTorrentIndices.remove(entry.index)
                                                else selectedTorrentIndices.add(entry.index)
                                            }
                                            .padding(vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = { isChecked ->
                                                if (isChecked) {
                                                    if (entry.index !in selectedTorrentIndices) selectedTorrentIndices.add(entry.index)
                                                } else {
                                                    selectedTorrentIndices.remove(entry.index)
                                                }
                                            },
                                        )
                                        Text(
                                            text = entry.relativePath,
                                            color = colors.onBackground,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = SourceClassifier.formatBytes(entry.sizeBytes),
                                            color = colors.onSurfaceMuted,
                                            fontSize = 11.sp,
                                        )
                                    }
                                }
                            }
                        }

                        SheetToggleRow(
                            icon = Icons.Rounded.Image,
                            label = "下載後匯入系統相簿 / 音樂庫",
                            checked = saveToGallery,
                            onCheckedChange = { saveToGallery = it },
                            colors = colors,
                        )
                        SheetToggleRow(
                            icon = Icons.Rounded.Download,
                            label = "加入智慧排程（充電 + Wi-Fi 時段）",
                            checked = scheduleForLater,
                            onCheckedChange = { scheduleForLater = it },
                            colors = colors,
                        )

                        Text(
                            text = "下載線程數（HTTP 多線程加速）",
                            color = colors.onSurfaceMuted,
                            fontSize = 12.sp,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(1, 2, 4, 8, 16, 24, 32).forEach { count ->
                                SelectableChip(
                                    label = "${count}x",
                                    selected = selectedThreads == count,
                                    onClick = {
                                        threadsUserChanged = true
                                        selectedThreads = count
                                    },
                                    colors = colors,
                                )
                            }
                        }
                        Text(
                            text = "HTTP 支援最高 32 線程；YouTube 單檔自動安全限制 3–4 分片防封鎖",
                            color = colors.onSurfaceMuted,
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                        )

                        Text(
                            text = "同時下載數（音樂 / 清單多首同步）",
                            color = colors.onSurfaceMuted,
                            fontSize = 12.sp,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(1, 2, 3, 4, 5).forEach { count ->
                                SelectableChip(
                                    label = "${count}首同步",
                                    selected = settings.maxConcurrentYtDownloads.coerceIn(1, 5) == count,
                                    onClick = {
                                        scope.launch {
                                            appContainer.repositories.settings.updateMaxConcurrentYtDownloads(count)
                                        }
                                    },
                                    colors = colors,
                                )
                            }
                        }

                        ArchiveRuleSelector(
                            rules = archiveRules,
                            selectedRuleId = selectedArchiveRuleId,
                            deleteLocal = deleteLocalAfterArchive,
                            onSelectRule = {
                                archiveUserChanged = true
                                selectedArchiveRuleId = it
                            },
                            onToggleDeleteLocal = { deleteLocalAfterArchive = it },
                            colors = colors,
                        )
                    }
                }
            }

            FlowBoxGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                tintColor = colors.surfaceElevated.copy(alpha = 0.96f),
                useHazeBackdrop = false,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val destSummary = buildString {
                        append("儲存至：下載區")
                        if (isActivePlaylistBatch) {
                            val folderLabel = SourceClassifier.sanitizeDirectoryName(
                                mediaInfo?.title.orEmpty(),
                                fallback = "Playlist",
                            )
                            append("/$folderLabel")
                        }
                        if (selectedRule != null) {
                            append(" + 自動歸檔 (${selectedRule.name})")
                        }
                    }
                    Text(
                        text = destSummary,
                        color = colors.onSurfaceMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )

                    val ctaText = buildString {
                        if (isActivePlaylistBatch) {
                            append(if (scheduleForLater) "加入排程佇列" else "開始批次下載")
                            append(" (${selectedPlaylistIndices.size} 首)")
                        } else {
                            append(if (scheduleForLater) "加入排程佇列" else "開始下載")
                            if (!estimatedSizeLabel.isNullOrBlank()) {
                                append(" ($estimatedSizeLabel)")
                            }
                        }
                    }
                    val ctaEnabled = !isSubmitting && playlistGuardrailError == null
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(99.dp))
                            .background(if (ctaEnabled) colors.primary else colors.glassBorder)
                            .clickable(enabled = ctaEnabled) {
                                if (!scheduleForLater && settings.warnOnCellular && NetworkGuard.isCellularConnected(context)) {
                                    showCellularConfirm = true
                                } else {
                                    submitDownload()
                                }
                            }
                            .padding(vertical = 14.dp, horizontal = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isSubmitting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = if (colors.isDark) Color(0xFF06131F) else Color.White,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                tint = if (ctaEnabled) (if (colors.isDark) Color(0xFF06131F) else Color.White) else colors.onSurfaceMuted,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = ctaText,
                                color = if (ctaEnabled) (if (colors.isDark) Color(0xFF06131F) else Color.White) else colors.onSurfaceMuted,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCellularConfirm) {
        AlertDialog(
            onDismissRequest = { showCellularConfirm = false },
            containerColor = colors.background,
            title = {
                Text("目前使用行動網路", color = colors.onBackground, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "您尚未連線 Wi-Fi，是否仍要立即下載，或先加入排程等待 Wi-Fi？",
                    color = colors.onSurfaceMuted,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showCellularConfirm = false
                        submitDownload()
                    },
                ) {
                    Text("繼續下載")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showCellularConfirm = false
                        scheduleForLater = true
                        submitDownload()
                    },
                ) {
                    Text("改為排程")
                }
            },
        )
    }
}

@Composable
private fun SheetHeader(
    title: String,
    platform: String,
    durationSeconds: Long?,
    thumbnailUrl: String?,
    isAnalyzing: Boolean,
    onDismiss: () -> Unit,
    colors: FlowBoxColors,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            colors.primary.copy(alpha = 0.25f),
                            colors.secondary.copy(alpha = 0.25f),
                        ),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (!thumbnailUrl.isNullOrBlank()) {
                AsyncImage(
                    model = thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            } else if (isAnalyzing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = colors.primary,
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Movie,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(26.dp),
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                color = colors.onBackground,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(colors.glassBorder.copy(alpha = 0.5f))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = platform,
                        color = colors.onBackground,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val duration = SourceClassifier.formatDuration(durationSeconds)
                if (duration.isNotBlank()) {
                    Text(
                        text = "· $duration",
                        color = colors.onSurfaceMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else if (isAnalyzing) {
                    Text(
                        text = "解析中...",
                        color = colors.primary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(colors.glassBorder.copy(alpha = 0.4f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "關閉",
                tint = colors.onSurfaceMuted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun QuickPresetCard(
    preset: MediaFormatOption,
    subtitleHint: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    colors: FlowBoxColors,
) {
    val borderColor = if (selected) colors.primary.copy(alpha = 0.75f) else colors.glassBorder
    val bgColor = if (selected) {
        colors.primary.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
    } else {
        colors.surfaceElevated.copy(alpha = 0.96f)
    }
    val sizeText = preset.estimatedBytes?.let { SourceClassifier.formatBytes(it) } ?: preset.resolutionLabel

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(bgColor)
            .border(if (selected) 1.dp else 0.5.dp, borderColor, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) colors.primary else colors.secondary,
                modifier = Modifier.size(18.dp),
            )
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(colors.primary),
                )
            }
        }
        Text(
            text = preset.label,
            color = colors.onBackground,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "$subtitleHint · $sizeText",
            color = if (selected) colors.primary else colors.onSurfaceMuted,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SelectableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    colors: FlowBoxColors,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(if (selected) colors.primary else colors.glassBorder.copy(alpha = 0.35f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            color = if (selected) (if (colors.isDark) Color(0xFF06131F) else Color.White) else colors.onBackground,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PlaylistModeToggleBar(
    batchPlaylistMode: Boolean,
    onSelectBatch: (Boolean) -> Unit,
    colors: FlowBoxColors,
) {
    FlowBoxGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 99.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(
                false to "僅載目前單首",
                true to "整張合輯 / 清單批次",
            ).forEach { (isBatch, label) ->
                val selected = batchPlaylistMode == isBatch
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(99.dp))
                        .background(if (selected) colors.primary.copy(alpha = 0.22f) else Color.Transparent)
                        .clickable { onSelectBatch(isBatch) }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        color = if (selected) colors.onBackground else colors.onSurfaceMuted,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaylistRangeAndGuardrailCard(
    entriesCount: Int,
    selectedCount: Int,
    rangeStart: Int,
    rangeEnd: Int,
    minTracks: Int,
    maxTracks: Int,
    maxConcurrent: Int,
    isAudioOnly: Boolean,
    guardrailError: String?,
    trackListExpanded: Boolean,
    onRangeStartChange: (Int) -> Unit,
    onRangeEndChange: (Int) -> Unit,
    onApplyRange: () -> Unit,
    onMinTracksChange: (Int) -> Unit,
    onMaxTracksChange: (Int) -> Unit,
    onMaxConcurrentChange: (Int) -> Unit,
    onToggleTrackList: () -> Unit,
    onQuickSelectCapped: () -> Unit,
    onClearSelection: () -> Unit,
    colors: FlowBoxColors,
    trackListContent: @Composable () -> Unit,
) {
    val durationBadge = SourceClassifier.estimateSafePlaylistDurationLabel(selectedCount, isAudioOnly)
    FlowBoxGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "合輯 / 清單區間 ($selectedCount/$entriesCount 首)",
                    color = colors.onBackground,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(colors.primary.copy(alpha = 0.2f))
                        .border(0.5.dp, colors.primary.copy(alpha = 0.45f), RoundedCornerShape(99.dp))
                        .clickable(onClick = onApplyRange)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "套用區間",
                        color = colors.primary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CompactStepperPill(
                    label = "起始第",
                    valueText = "$rangeStart 首",
                    onDecrement = { onRangeStartChange((rangeStart - 1).coerceAtLeast(1)) },
                    onIncrement = { onRangeStartChange((rangeStart + 1).coerceAtMost(entriesCount)) },
                    colors = colors,
                )
                CompactStepperPill(
                    label = "結束第",
                    valueText = "$rangeEnd 首",
                    onDecrement = { onRangeEndChange((rangeEnd - 1).coerceAtLeast(rangeStart)) },
                    onIncrement = { onRangeEndChange((rangeEnd + 1).coerceAtMost(entriesCount)) },
                    colors = colors,
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CompactStepperPill(
                    label = "最低門檻",
                    valueText = "$minTracks 首",
                    onDecrement = { onMinTracksChange((minTracks - 1).coerceAtLeast(1)) },
                    onIncrement = { onMinTracksChange((minTracks + 1).coerceAtMost(10)) },
                    colors = colors,
                )
                CompactStepperPill(
                    label = "最高上限",
                    valueText = "$maxTracks 首",
                    onDecrement = { onMaxTracksChange((maxTracks - 5).coerceAtLeast(5)) },
                    onIncrement = { onMaxTracksChange((maxTracks + 5).coerceAtMost(100)) },
                    colors = colors,
                )
                CompactStepperPill(
                    label = "同步下載",
                    valueText = "$maxConcurrent 首",
                    onDecrement = { onMaxConcurrentChange((maxConcurrent - 1).coerceAtLeast(1)) },
                    onIncrement = { onMaxConcurrentChange((maxConcurrent + 1).coerceAtMost(5)) },
                    colors = colors,
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(colors.primary.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = durationBadge,
                        color = colors.primary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "預設前 ${minOf(entriesCount, maxTracks)} 首",
                    color = colors.primary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onQuickSelectCapped)
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                )
                Text(
                    text = "清空",
                    color = colors.onSurfaceMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onClearSelection)
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }

            if (!guardrailError.isNullOrBlank()) {
                Text(
                    text = guardrailError,
                    color = colors.error,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onToggleTrackList)
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (trackListExpanded) "收合曲目清單" else "查看 / 微調曲目 ($selectedCount/$entriesCount)",
                    color = colors.onSurfaceMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (trackListExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = colors.onSurfaceMuted,
                    modifier = Modifier.size(18.dp),
                )
            }

            AnimatedVisibility(visible = trackListExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    trackListContent()
                }
            }
        }
    }
}

@Composable
private fun CompactStepperPill(
    label: String,
    valueText: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    colors: FlowBoxColors,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(colors.glassBorder.copy(alpha = 0.35f))
            .border(0.5.dp, colors.glassBorder, RoundedCornerShape(99.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            color = colors.onSurfaceMuted,
            fontSize = 11.sp,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text = "−",
            color = colors.primary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onDecrement)
                .padding(horizontal = 4.dp),
        )
        Text(
            text = valueText,
            color = colors.onBackground,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text = "+",
            color = colors.primary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onIncrement)
                .padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun SheetToggleRow(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    colors: FlowBoxColors,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            color = colors.onBackground,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArchiveRuleSelector(
    rules: List<AutoArchiveRule>,
    selectedRuleId: String?,
    deleteLocal: Boolean,
    onSelectRule: (String?) -> Unit,
    onToggleDeleteLocal: (Boolean) -> Unit,
    colors: FlowBoxColors,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "自動歸檔目的地",
            color = colors.onSurfaceMuted,
            fontSize = 12.sp,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SelectableChip(
                label = "僅存本機",
                selected = selectedRuleId == null,
                onClick = { onSelectRule(null) },
                colors = colors,
            )
            rules.forEach { rule ->
                SelectableChip(
                    label = rule.name,
                    selected = selectedRuleId == rule.id,
                    onClick = { onSelectRule(rule.id) },
                    colors = colors,
                )
            }
        }
        if (selectedRuleId != null) {
            SheetToggleRow(
                icon = Icons.Rounded.CloudDone,
                label = "歸檔校驗成功後刪除本機檔案",
                checked = deleteLocal,
                onCheckedChange = onToggleDeleteLocal,
                colors = colors,
            )
        }
    }
}
