package com.flowbox.feature.downloads

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.core.designsystem.FlowBoxColors
import com.flowbox.core.designsystem.FlowBoxDynamicProgressBar
import com.flowbox.core.designsystem.FlowBoxGlassCard
import com.flowbox.core.designsystem.FlowBoxTransferProgressBarWithTelemetry
import com.flowbox.core.designsystem.LocalFlowBoxColors
import com.flowbox.core.model.AppSettings
import com.flowbox.core.model.CloudTransferDirection
import com.flowbox.core.model.CloudTransferStatus
import com.flowbox.core.model.CloudTransferTask
import com.flowbox.core.model.ContentViewMode
import com.flowbox.core.model.DownloadRequest
import com.flowbox.core.model.DownloadStatus
import com.flowbox.core.model.DownloadTask
import com.flowbox.core.model.MediaFormatOption
import com.flowbox.core.model.PlaybackItem
import com.flowbox.core.model.ProgressBarStyle
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun DownloadsRoute(
    appContainer: FlowBoxAppContainer,
    onOpenPlayer: (PlaybackItem) -> Unit,
    onOpenFormatSheet: (String) -> Unit,
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = LocalFlowBoxColors.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val tasks by appContainer.repositories.downloads.observeTasks()
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val cloudTransfers by appContainer.repositories.cloudTransfers.observeTransfers()
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val remoteAccounts by appContainer.repositories.remoteAccounts.observeAccounts()
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by appContainer.repositories.settings.observeSettings()
        .collectAsStateWithLifecycle(initialValue = AppSettings())

    var urlInput by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf(DownloadQueueFilter.ACTIVE) }
    var showBatchDialog by rememberSaveable { mutableStateOf(false) }
    var batchInputText by rememberSaveable { mutableStateOf("") }
    var showThreadsDialog by rememberSaveable { mutableStateOf(false) }
    var errorDetailTask by remember { mutableStateOf<DownloadTask?>(null) }
    var transferDetailTask by remember { mutableStateOf<CloudTransferTask?>(null) }
    var detectedClipboardUrl by remember { mutableStateOf<String?>(null) }
    var dismissedClipboardUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedTaskIds by remember { mutableStateOf(emptySet<String>()) }

    LaunchedEffect(selectedFilter) {
        isSelectionMode = false
        selectedTaskIds = emptySet()
    }

    BackHandler(enabled = isSelectionMode) {
        isSelectionMode = false
        selectedTaskIds = emptySet()
    }

    fun refreshClipboardBanner() {
        if (!settings.clipboardAutoDetect) {
            detectedClipboardUrl = null
            return
        }
        val found = DownloadsUiMapper.detectClipboardDownloadUrl(context)
        detectedClipboardUrl = if (found != null && found != dismissedClipboardUrl && found != urlInput.trim()) {
            found
        } else {
            null
        }
    }

    LaunchedEffect(settings.clipboardAutoDetect) {
        refreshClipboardBanner()
    }

    DisposableEffect(lifecycleOwner, settings.clipboardAutoDetect) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshClipboardBanner()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val activeTasks = remember(tasks) { DownloadsUiMapper.filterTasks(tasks, DownloadQueueFilter.ACTIVE) }
    val scheduledTasks = remember(tasks) { DownloadsUiMapper.filterTasks(tasks, DownloadQueueFilter.SCHEDULED) }
    val completedTasks = remember(tasks) { DownloadsUiMapper.filterTasks(tasks, DownloadQueueFilter.COMPLETED) }
    val sortedTransfers = remember(cloudTransfers) {
        cloudTransfers.sortedByDescending { it.createdAtMillis }
    }
    val accountNameMap = remember(remoteAccounts) {
        remoteAccounts.associate { it.id to it.displayName }
    }
    val failedTasks = remember(activeTasks) { activeTasks.filter { it.status == DownloadStatus.FAILED } }
    val visibleTasks = when (selectedFilter) {
        DownloadQueueFilter.ACTIVE -> activeTasks
        DownloadQueueFilter.SCHEDULED -> scheduledTasks
        DownloadQueueFilter.COMPLETED -> completedTasks
        DownloadQueueFilter.TRANSFERS -> emptyList()
    }
    val totalSpeed = remember(activeTasks) { activeTasks.sumOf { it.speedBytesPerSec } }
    val viewMode = settings.contentViewMode

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            item(key = "header") {
                DownloadsHeaderBar(
                    totalSpeedBytesPerSec = totalSpeed,
                    threadCount = settings.downloadThreads,
                    concurrentYtCount = settings.maxConcurrentYtDownloads.coerceIn(1, 5),
                    wifiOnlyEnabled = settings.wifiOnlyDownloads,
                    onOpenThreadsDialog = { showThreadsDialog = true },
                    onToggleWifiOnly = {
                        scope.launch {
                            appContainer.repositories.settings.updateSettings {
                                it.copy(wifiOnlyDownloads = !it.wifiOnlyDownloads)
                            }
                        }
                    },
                    colors = colors,
                )
            }

            item(key = "paste_capsule") {
                QuickPasteCapsule(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    onPasteOrBatch = {
                        val clipText = DownloadsUiMapper.detectClipboardDownloadUrl(context)
                        if (urlInput.isBlank() && clipText != null) {
                            urlInput = clipText
                        } else {
                            batchInputText = urlInput
                            showBatchDialog = true
                        }
                    },
                    onSubmit = {
                        val urls = SourceClassifier.extractUrlsFromBatch(urlInput)
                        when {
                            urls.size > 1 -> {
                                batchInputText = urlInput
                                showBatchDialog = true
                            }
                            urls.size == 1 -> {
                                val target = urls.first()
                                urlInput = ""
                                onOpenFormatSheet(target)
                            }
                            urlInput.trim().isNotEmpty() -> {
                                val target = urlInput.trim()
                                urlInput = ""
                                onOpenFormatSheet(target)
                            }
                            else -> {
                                batchInputText = ""
                                showBatchDialog = true
                            }
                        }
                    },
                    colors = colors,
                )
            }

            item(key = "clipboard_banner") {
                AnimatedVisibility(
                    visible = detectedClipboardUrl != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    detectedClipboardUrl?.let { clipUrl ->
                        ClipboardDetectBanner(
                            url = clipUrl,
                            onAnalyze = {
                                dismissedClipboardUrl = clipUrl
                                detectedClipboardUrl = null
                                onOpenFormatSheet(clipUrl)
                            },
                            onDismiss = {
                                dismissedClipboardUrl = clipUrl
                                detectedClipboardUrl = null
                            },
                            colors = colors,
                        )
                    }
                }
            }

            item(key = "segmented_filter") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QueueSegmentedControl(
                        selected = selectedFilter,
                        activeCount = activeTasks.size,
                        scheduledCount = scheduledTasks.size,
                        completedCount = completedTasks.size,
                        transfersCount = sortedTransfers.size,
                        onSelect = { selectedFilter = it },
                        colors = colors,
                        modifier = Modifier.weight(1f),
                    )
                    ViewModeCycleButton(
                        mode = viewMode,
                        onCycle = {
                            val next = when (viewMode) {
                                ContentViewMode.COMPACT -> ContentViewMode.CARD
                                ContentViewMode.CARD -> ContentViewMode.GRID
                                ContentViewMode.GRID -> ContentViewMode.COMPACT
                            }
                            scope.launch {
                                appContainer.repositories.settings.updateContentViewMode(next)
                            }
                        },
                        colors = colors,
                    )
                }
            }

            if (selectedFilter == DownloadQueueFilter.ACTIVE && failedTasks.isNotEmpty()) {
                item(key = "clear_failed_row") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(colors.error.copy(alpha = 0.14f))
                                .border(0.5.dp, colors.error.copy(alpha = 0.38f), RoundedCornerShape(99.dp))
                                .clickable {
                                    scope.launch { appContainer.repositories.downloads.clearFailed() }
                                }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "一鍵刪除失敗項目",
                                tint = colors.error,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "一鍵刪除失敗 (${failedTasks.size})",
                                color = colors.error,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            if (selectedFilter == DownloadQueueFilter.COMPLETED && completedTasks.isNotEmpty()) {
                item(key = "clear_completed_row") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Text(
                            text = "清除已完成項目",
                            color = colors.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    scope.launch { appContainer.repositories.downloads.clearCompleted() }
                                }
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            if (isSelectionMode && visibleTasks.isNotEmpty()) {
                item(key = "downloads_selection_bar") {
                    FlowBoxGlassCard(cornerRadius = 14.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "已選 ${selectedTaskIds.size}",
                                color = colors.primary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = if (selectedTaskIds.size == visibleTasks.size) "全不選" else "全選",
                                color = colors.onBackground,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        selectedTaskIds = if (selectedTaskIds.size == visibleTasks.size) {
                                            emptySet()
                                        } else {
                                            visibleTasks.map { it.id }.toSet()
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 3.dp),
                            )
                            if (selectedFilter != DownloadQueueFilter.COMPLETED) {
                                Text(
                                    text = "繼續",
                                    color = if (selectedTaskIds.isNotEmpty()) colors.primary else colors.onSurfaceMuted,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(enabled = selectedTaskIds.isNotEmpty()) {
                                            val chosen = visibleTasks.filter { it.id in selectedTaskIds }
                                            scope.launch {
                                                chosen.forEach { appContainer.downloadEngineBridge.resumeTask(it.id) }
                                            }
                                            isSelectionMode = false
                                            selectedTaskIds = emptySet()
                                        }
                                        .padding(horizontal = 6.dp, vertical = 3.dp),
                                )
                                Text(
                                    text = "暫停",
                                    color = if (selectedTaskIds.isNotEmpty()) colors.onBackground else colors.onSurfaceMuted,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(enabled = selectedTaskIds.isNotEmpty()) {
                                            val chosen = visibleTasks.filter { it.id in selectedTaskIds }
                                            scope.launch {
                                                chosen.forEach { appContainer.downloadEngineBridge.pauseTask(it.id) }
                                            }
                                            isSelectionMode = false
                                            selectedTaskIds = emptySet()
                                        }
                                        .padding(horizontal = 6.dp, vertical = 3.dp),
                                )
                            }
                            Text(
                                text = "移除",
                                color = if (selectedTaskIds.isNotEmpty()) colors.error else colors.onSurfaceMuted,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = selectedTaskIds.isNotEmpty()) {
                                        val chosen = visibleTasks.filter { it.id in selectedTaskIds }
                                        scope.launch {
                                            chosen.forEach { task ->
                                                if (task.isActive || task.status == DownloadStatus.PAUSED || task.status == DownloadStatus.SCHEDULED) {
                                                    appContainer.downloadEngineBridge.cancelTask(task.id)
                                                } else {
                                                    appContainer.repositories.downloads.deleteTask(task.id)
                                                }
                                            }
                                        }
                                        isSelectionMode = false
                                        selectedTaskIds = emptySet()
                                    }
                                    .padding(horizontal = 6.dp, vertical = 3.dp),
                            )
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        isSelectionMode = false
                                        selectedTaskIds = emptySet()
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "結束多選", tint = colors.onSurfaceMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }

            if (selectedFilter == DownloadQueueFilter.TRANSFERS) {
                val clearableTransfers = sortedTransfers.filter {
                    it.status == CloudTransferStatus.COMPLETED || it.status == CloudTransferStatus.CANCELLED
                }
                if (clearableTransfers.isNotEmpty()) {
                    item(key = "clear_transfer_history_row") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Text(
                                text = "清除已完成紀錄",
                                color = colors.primary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        scope.launch { appContainer.repositories.cloudTransfers.clearCompleted() }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                if (sortedTransfers.isEmpty()) {
                    item(key = "empty_transfer_history") {
                        EmptyQueueCard(
                            filter = selectedFilter,
                            onOpenBatchPaste = { showBatchDialog = true },
                            colors = colors,
                        )
                    }
                } else {
                    items(items = sortedTransfers, key = { "xfer_${it.id}" }) { transfer ->
                        CloudTransferHistoryCard(
                            task = transfer,
                            accountName = accountNameMap[transfer.accountId] ?: "遠端空間",
                            progressBarStyle = settings.progressBarStyle,
                            onCancel = {
                                scope.launch { appContainer.cloudSyncBridge.cancelTransfer(transfer.id) }
                            },
                            onDelete = {
                                scope.launch { appContainer.repositories.cloudTransfers.deleteTransfer(transfer.id) }
                            },
                            onClickDetail = { transferDetailTask = transfer },
                            colors = colors,
                        )
                    }
                }
            } else if (visibleTasks.isEmpty()) {
                item(key = "empty_state") {
                    EmptyQueueCard(
                        filter = selectedFilter,
                        onOpenBatchPaste = { showBatchDialog = true },
                        colors = colors,
                    )
                }
            } else {
                when (viewMode) {
                    ContentViewMode.COMPACT -> {
                        items(items = visibleTasks, key = { it.id }) { task ->
                            val isSelected = task.id in selectedTaskIds
                            val toggleSelect = {
                                isSelectionMode = true
                                selectedTaskIds = if (isSelected) selectedTaskIds - task.id else selectedTaskIds + task.id
                            }
                            CompactDownloadTaskRow(
                                task = task,
                                isSelectionMode = isSelectionMode,
                                isSelected = isSelected,
                                onToggleSelect = toggleSelect,
                                progressBarStyle = settings.progressBarStyle,
                                onPause = {
                                    scope.launch { appContainer.downloadEngineBridge.pauseTask(task.id) }
                                },
                                onResume = {
                                    scope.launch { appContainer.downloadEngineBridge.resumeTask(task.id) }
                                },
                                onCancelOrDelete = {
                                    scope.launch {
                                        if (task.isActive || task.status == DownloadStatus.PAUSED || task.status == DownloadStatus.SCHEDULED) {
                                            appContainer.downloadEngineBridge.cancelTask(task.id)
                                        } else {
                                            appContainer.repositories.downloads.deleteTask(task.id)
                                        }
                                    }
                                },
                                onPlayNow = {
                                    DownloadsUiMapper.toPlaybackItem(task)?.let(onOpenPlayer)
                                },
                                onShowErrorDetail = { errorDetailTask = task },
                                colors = colors,
                            )
                        }
                    }

                    ContentViewMode.CARD -> {
                        items(items = visibleTasks, key = { it.id }) { task ->
                            val isSelected = task.id in selectedTaskIds
                            val toggleSelect = {
                                isSelectionMode = true
                                selectedTaskIds = if (isSelected) selectedTaskIds - task.id else selectedTaskIds + task.id
                            }
                            DownloadTaskCard(
                                task = task,
                                isSelectionMode = isSelectionMode,
                                isSelected = isSelected,
                                onToggleSelect = toggleSelect,
                                progressBarStyle = settings.progressBarStyle,
                                onPause = {
                                    scope.launch { appContainer.downloadEngineBridge.pauseTask(task.id) }
                                },
                                onResume = {
                                    scope.launch { appContainer.downloadEngineBridge.resumeTask(task.id) }
                                },
                                onCancelOrDelete = {
                                    scope.launch {
                                        if (task.isActive || task.status == DownloadStatus.PAUSED || task.status == DownloadStatus.SCHEDULED) {
                                            appContainer.downloadEngineBridge.cancelTask(task.id)
                                        } else {
                                            appContainer.repositories.downloads.deleteTask(task.id)
                                        }
                                    }
                                },
                                onPlayNow = {
                                    DownloadsUiMapper.toPlaybackItem(task)?.let(onOpenPlayer)
                                },
                                onShowErrorDetail = { errorDetailTask = task },
                                colors = colors,
                            )
                        }
                    }

                    ContentViewMode.GRID -> {
                        val rows = visibleTasks.chunked(2)
                        items(items = rows, key = { row -> row.joinToString("_") { it.id } }) { rowTasks ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowTasks.forEach { task ->
                                    val isSelected = task.id in selectedTaskIds
                                    val toggleSelect = {
                                        isSelectionMode = true
                                        selectedTaskIds = if (isSelected) selectedTaskIds - task.id else selectedTaskIds + task.id
                                    }
                                    GridDownloadTaskTile(
                                        task = task,
                                        isSelectionMode = isSelectionMode,
                                        isSelected = isSelected,
                                        onToggleSelect = toggleSelect,
                                        progressBarStyle = settings.progressBarStyle,
                                        onPause = {
                                            scope.launch { appContainer.downloadEngineBridge.pauseTask(task.id) }
                                        },
                                        onResume = {
                                            scope.launch { appContainer.downloadEngineBridge.resumeTask(task.id) }
                                        },
                                        onCancelOrDelete = {
                                            scope.launch {
                                                if (task.isActive || task.status == DownloadStatus.PAUSED || task.status == DownloadStatus.SCHEDULED) {
                                                    appContainer.downloadEngineBridge.cancelTask(task.id)
                                                } else {
                                                    appContainer.repositories.downloads.deleteTask(task.id)
                                                }
                                            }
                                        },
                                        onPlayNow = {
                                            DownloadsUiMapper.toPlaybackItem(task)?.let(onOpenPlayer)
                                        },
                                        onShowErrorDetail = { errorDetailTask = task },
                                        colors = colors,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (rowTasks.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showBatchDialog) {
        BatchPasteDialog(
            text = batchInputText,
            onTextChange = { batchInputText = it },
            onDismiss = { showBatchDialog = false },
            onEnqueueAll = { scheduleForLater ->
                val urls = SourceClassifier.extractUrlsFromBatch(batchInputText)
                showBatchDialog = false
                urlInput = ""
                scope.launch {
                    urls.forEach { targetUrl ->
                        appContainer.downloadEngineBridge.enqueueDownload(
                            DownloadRequest(
                                url = targetUrl,
                                sourceType = SourceClassifier.classifySourceType(targetUrl),
                                formatOption = MediaFormatOption.PRESET_1080P_MP4,
                                scheduleForLater = scheduleForLater,
                                threadCount = settings.downloadThreads,
                            ),
                        )
                    }
                }
            },
            colors = colors,
        )
    }

    if (showThreadsDialog) {
        ThreadCountPickerDialog(
            currentThreads = settings.downloadThreads,
            currentConcurrentYt = settings.maxConcurrentYtDownloads.coerceIn(1, 5),
            onDismiss = { showThreadsDialog = false },
            onSave = { threads, concurrentYt ->
                showThreadsDialog = false
                scope.launch {
                    appContainer.repositories.settings.updateDownloadThreads(threads)
                    appContainer.repositories.settings.updateMaxConcurrentYtDownloads(concurrentYt)
                }
            },
            colors = colors,
        )
    }

    errorDetailTask?.let { failedTask ->
        AlertDialog(
            onDismissRequest = { errorDetailTask = null },
            containerColor = colors.surfaceElevated,
            titleContentColor = colors.onBackground,
            textContentColor = colors.onBackground,
            title = {
                Text(
                    text = failedTask.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 280.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = failedTask.errorMessage ?: "未知下載錯誤",
                        color = colors.error,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                    Text(
                        text = failedTask.sourceUrl,
                        color = colors.onSurfaceMuted,
                        fontSize = 11.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        errorDetailTask = null
                        scope.launch { appContainer.downloadEngineBridge.resumeTask(failedTask.id) }
                    },
                ) {
                    Text("重試下載", color = colors.primary, maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                TextButton(onClick = { errorDetailTask = null }) {
                    Text("關閉", color = colors.onSurfaceMuted, maxLines = 1, softWrap = false)
                }
            },
        )
    }

    transferDetailTask?.let { detail ->
        AlertDialog(
            onDismissRequest = { transferDetailTask = null },
            containerColor = colors.surfaceElevated,
            titleContentColor = colors.onBackground,
            textContentColor = colors.onBackground,
            title = {
                Text(
                    text = detail.fileName,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 300.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val dirLabel = if (detail.direction == CloudTransferDirection.UPLOAD) "本機 → 雲端上傳" else "雲端 → 本機下載"
                    val accName = accountNameMap[detail.accountId] ?: detail.accountId
                    Text("類型：$dirLabel（$accName）", fontSize = 12.sp, color = colors.primary, fontWeight = FontWeight.SemiBold)
                    Text("遠端路徑：${detail.remotePath}", fontSize = 11.5.sp, color = colors.onSurfaceMuted)
                    Text("本機路徑：${detail.localPath}", fontSize = 11.5.sp, color = colors.onSurfaceMuted)
                    val progressBytes = "${SourceClassifier.formatBytes(detail.transferredBytes)} / ${SourceClassifier.formatBytes(detail.totalBytes)}"
                    Text("傳輸量：$progressBytes", fontSize = 11.5.sp, color = colors.onBackground)
                    if (!detail.errorMessage.isNullOrBlank()) {
                        Text(
                            text = "訊息：${detail.errorMessage}",
                            fontSize = 12.sp,
                            color = if (detail.status == CloudTransferStatus.FAILED) colors.error else colors.onSurfaceMuted,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { transferDetailTask = null }) {
                    Text("關閉", color = colors.primary)
                }
            },
        )
    }
}

@Composable
private fun DownloadsHeaderBar(
    totalSpeedBytesPerSec: Long,
    threadCount: Int,
    concurrentYtCount: Int,
    wifiOnlyEnabled: Boolean,
    onOpenThreadsDialog: () -> Unit,
    onToggleWifiOnly: () -> Unit,
    colors: FlowBoxColors,
) {
    val fontScale = LocalDensity.current.fontScale
    val chipFontSize = if (fontScale > 1.25f) 10.sp else 10.5.sp
    val chipHorizontalPadding = if (fontScale > 1.25f) 6.dp else 7.dp

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "下載",
            color = colors.onBackground,
            fontSize = if (fontScale > 1.25f) 19.sp else 21.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )

        BoxWithConstraints(modifier = Modifier.weight(1f)) {
            val shieldColor = if (wifiOnlyEnabled) Color(0xFF34D399) else colors.onSurfaceMuted
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .widthIn(min = maxWidth),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(colors.primary.copy(alpha = 0.14f))
                        .border(0.5.dp, colors.primary.copy(alpha = 0.35f), RoundedCornerShape(99.dp))
                        .padding(horizontal = chipHorizontalPadding, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "↓ ${SourceClassifier.formatSpeed(totalSpeedBytesPerSec)}",
                        color = colors.primary,
                        fontSize = chipFontSize,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(colors.secondary.copy(alpha = 0.14f))
                        .border(0.5.dp, colors.secondary.copy(alpha = 0.35f), RoundedCornerShape(99.dp))
                        .clickable(onClick = onOpenThreadsDialog)
                        .padding(horizontal = chipHorizontalPadding, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = "設定線程數",
                        tint = colors.primary,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = "${threadCount}線·${concurrentYtCount}首",
                        color = colors.onBackground,
                        fontSize = chipFontSize,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(shieldColor.copy(alpha = 0.14f))
                        .border(0.5.dp, shieldColor.copy(alpha = 0.35f), RoundedCornerShape(99.dp))
                        .clickable(onClick = onToggleWifiOnly)
                        .padding(horizontal = chipHorizontalPadding, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = "僅 Wi-Fi 下載",
                        tint = shieldColor,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = if (wifiOnlyEnabled) "僅Wi-Fi" else "不限",
                        color = shieldColor,
                        fontSize = chipFontSize,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun ViewModeCycleButton(
    mode: ContentViewMode,
    onCycle: () -> Unit,
    colors: FlowBoxColors,
) {
    val (icon, desc) = when (mode) {
        ContentViewMode.COMPACT -> Icons.AutoMirrored.Rounded.FormatListBulleted to "緊湊清單"
        ContentViewMode.CARD -> Icons.Rounded.ViewAgenda to "標準卡片"
        ContentViewMode.GRID -> Icons.Rounded.GridView to "雙欄網格"
    }
    FlowBoxGlassCard(
        modifier = Modifier
            .height(34.dp)
            .clickable(onClick = onCycle),
        cornerRadius = 99.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = desc,
                tint = colors.primary,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = when (mode) {
                    ContentViewMode.COMPACT -> "緊湊"
                    ContentViewMode.CARD -> "卡片"
                    ContentViewMode.GRID -> "網格"
                },
                color = colors.onBackground,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun QuickPasteCapsule(
    value: String,
    onValueChange: (String) -> Unit,
    onPasteOrBatch: () -> Unit,
    onSubmit: () -> Unit,
    colors: FlowBoxColors,
) {
    FlowBoxGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 22.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Link,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(18.dp),
            )

            Box(modifier = Modifier.weight(1f)) {
                if (value.isEmpty()) {
                    Text(
                        text = "貼上網址 / Magnet...",
                        color = colors.onSurfaceMuted,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = colors.onBackground,
                        fontSize = 13.sp,
                    ),
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { onSubmit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(colors.glassBorder.copy(alpha = 0.45f))
                    .clickable(onClick = onPasteOrBatch),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentPaste,
                    contentDescription = "貼上或批次匯入",
                    tint = colors.onSurfaceMuted,
                    modifier = Modifier.size(15.dp),
                )
            }

            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(colors.primary.copy(alpha = 0.22f))
                    .border(0.5.dp, colors.primary.copy(alpha = 0.45f), CircleShape)
                    .clickable(onClick = onSubmit),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "解析或新增下載",
                    tint = colors.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun ClipboardDetectBanner(
    url: String,
    onAnalyze: () -> Unit,
    onDismiss: () -> Unit,
    colors: FlowBoxColors,
) {
    val badge = SourceClassifier.detectPlatformBadge(url, SourceClassifier.classifySourceType(url))
    val fontScale = LocalDensity.current.fontScale
    val useStackedLayout = fontScale >= 1.2f

    FlowBoxGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            colors.primary.copy(alpha = 0.14f),
                            colors.secondary.copy(alpha = 0.08f),
                        ),
                    ),
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Movie,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(16.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "偵測到 $badge 連結",
                        color = colors.onBackground,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = url,
                        color = colors.onSurfaceMuted,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!useStackedLayout) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(colors.primary)
                            .clickable(onClick = onAnalyze)
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = "解析",
                            color = if (colors.isDark) Color(0xFF06131F) else Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(22.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "關閉提示",
                        tint = colors.onSurfaceMuted,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            if (useStackedLayout) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(colors.primary)
                            .clickable(onClick = onAnalyze)
                            .padding(horizontal = 14.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = "解析",
                            color = if (colors.isDark) Color(0xFF06131F) else Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueSegmentedControl(
    selected: DownloadQueueFilter,
    activeCount: Int,
    scheduledCount: Int,
    completedCount: Int,
    transfersCount: Int,
    onSelect: (DownloadQueueFilter) -> Unit,
    colors: FlowBoxColors,
    modifier: Modifier = Modifier,
) {
    val fontScale = LocalDensity.current.fontScale
    val tabFontSize = if (fontScale > 1.25f) 10.5.sp else 11.sp
    val tabHorizontalPadding = if (fontScale > 1.25f) 7.dp else 6.dp

    FlowBoxGlassCard(
        modifier = modifier,
        cornerRadius = 99.dp,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val minTabWidth = ((maxWidth - 12.dp) / DownloadQueueFilter.entries.size).coerceAtLeast(56.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DownloadQueueFilter.entries.forEach { tab ->
                    val count = when (tab) {
                        DownloadQueueFilter.ACTIVE -> activeCount
                        DownloadQueueFilter.SCHEDULED -> scheduledCount
                        DownloadQueueFilter.COMPLETED -> completedCount
                        DownloadQueueFilter.TRANSFERS -> transfersCount
                    }
                    val isSelected = selected == tab
                    val label = if (count > 0) "${tab.label} $count" else tab.label
                    Box(
                        modifier = Modifier
                            .widthIn(min = minTabWidth)
                            .clip(RoundedCornerShape(99.dp))
                            .background(
                                if (isSelected) colors.primary.copy(alpha = 0.2f) else Color.Transparent,
                            )
                            .clickable { onSelect(tab) }
                            .padding(vertical = 6.dp, horizontal = tabHorizontalPadding),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = if (isSelected) colors.onBackground else colors.onSurfaceMuted,
                            fontSize = tabFontSize,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CloudTransferHistoryCard(
    task: CloudTransferTask,
    accountName: String,
    progressBarStyle: ProgressBarStyle,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onClickDetail: () -> Unit,
    colors: FlowBoxColors,
) {
    val isUpload = task.direction == CloudTransferDirection.UPLOAD
    val isActive = task.status == CloudTransferStatus.QUEUED || task.status == CloudTransferStatus.RUNNING
    val statusColor = when (task.status) {
        CloudTransferStatus.RUNNING -> colors.primary
        CloudTransferStatus.QUEUED -> colors.secondary
        CloudTransferStatus.COMPLETED -> Color(0xFF34D399)
        CloudTransferStatus.FAILED -> colors.error
        CloudTransferStatus.CANCELLED -> colors.onSurfaceMuted
    }
    val statusText = when (task.status) {
        CloudTransferStatus.QUEUED -> if (task.errorMessage?.contains("Wi-Fi") == true) "等待 Wi-Fi" else "排隊中"
        CloudTransferStatus.RUNNING -> if (isUpload) "上傳中" else "下載中"
        CloudTransferStatus.COMPLETED -> if (task.totalBytes > 0L) {
            "已完成 · ${SourceClassifier.formatBytes(task.totalBytes)}"
        } else {
            "已完成"
        }
        CloudTransferStatus.FAILED -> "失敗 · 點擊詳情"
        CloudTransferStatus.CANCELLED -> "已取消"
    }
    val timeText = remember(task.createdAtMillis) {
        if (task.createdAtMillis > 0L) {
            SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date(task.createdAtMillis))
        } else {
            ""
        }
    }

    FlowBoxGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClickDetail),
        cornerRadius = 14.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background((if (isUpload) colors.primary else colors.secondary).copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isUpload) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                        contentDescription = if (isUpload) "上傳" else "下載",
                        tint = if (isUpload) colors.primary else colors.secondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = task.fileName,
                        fontSize = 12.5.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val dirBadge = if (isUpload) "上傳 → $accountName" else "下載 ← $accountName"
                    val timeSuffix = if (timeText.isNotEmpty()) " · $timeText" else ""
                    Text(
                        text = "$dirBadge$timeSuffix",
                        fontSize = 10.5.sp,
                        lineHeight = 13.sp,
                        color = colors.onSurfaceMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = statusText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                    maxLines = 1,
                    softWrap = false,
                )
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(colors.glassBorder.copy(alpha = 0.35f))
                        .clickable { if (isActive) onCancel() else onDelete() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isActive) Icons.Rounded.Close else Icons.Rounded.DeleteOutline,
                        contentDescription = if (isActive) "取消傳輸" else "移除紀錄",
                        tint = if (isActive) colors.error else colors.onSurfaceMuted,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
            if (isActive) {
                FlowBoxTransferProgressBarWithTelemetry(
                    progress = task.progress,
                    style = progressBarStyle,
                    isActive = task.status == CloudTransferStatus.RUNNING,
                    transferredBytes = task.transferredBytes,
                    totalBytes = task.totalBytes,
                    speedBytesPerSec = task.speedBytesPerSec,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (!task.errorMessage.isNullOrBlank() && task.status == CloudTransferStatus.FAILED) {
                Text(
                    text = task.errorMessage.orEmpty(),
                    fontSize = 10.5.sp,
                    lineHeight = 13.5.sp,
                    color = colors.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactDownloadTaskRow(
    task: DownloadTask,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    progressBarStyle: ProgressBarStyle,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancelOrDelete: () -> Unit,
    onPlayNow: () -> Unit,
    onShowErrorDetail: () -> Unit,
    colors: FlowBoxColors,
) {
    val canPlay = DownloadsUiMapper.canPlayTask(task)
    val badgeText = remember(task.id, task.sourceType, task.selectedFormat, task.autoArchiveRuleId, task.sequentialDownload) {
        DownloadsUiMapper.buildBadgeLabel(task)
    }
    val telemetryText = remember(task.status, task.speedBytesPerSec, task.etaSeconds, task.downloadedBytes, task.totalBytes, task.readyForStreaming, task.errorMessage) {
        DownloadsUiMapper.buildTelemetryLabel(task)
    }
    val percentText = "${(task.progress.coerceIn(0f, 1f) * 100).toInt()}%"

    FlowBoxGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.border(1.dp, colors.primary, RoundedCornerShape(13.dp)) else Modifier,
            )
            .combinedClickable(
                onClick = {
                    when {
                        isSelectionMode -> onToggleSelect()
                        task.status == DownloadStatus.FAILED -> onShowErrorDetail()
                        canPlay -> onPlayNow()
                    }
                },
                onLongClick = onToggleSelect,
            ),
        cornerRadius = 13.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isSelectionMode) {
                    Icon(
                        imageVector = if (isSelected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                        contentDescription = null,
                        tint = if (isSelected) colors.primary else colors.onSurfaceMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
                TaskThumbnailBox(
                    thumbnailUrl = task.thumbnailUrl,
                    status = task.status,
                    colors = colors,
                    sizeDp = 34,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = task.title,
                        color = colors.onBackground,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 15.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = badgeText,
                        color = colors.primary,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                TaskActionButton(
                    task = task,
                    onPause = onPause,
                    onResume = onResume,
                    onCancelOrDelete = onCancelOrDelete,
                    colors = colors,
                    buttonSizeDp = 30,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = telemetryText,
                    color = if (task.status == DownloadStatus.FAILED) Color(0xFFF87171) else colors.onSurfaceMuted,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = percentText,
                    color = if (task.status == DownloadStatus.COMPLETED) Color(0xFF34D399) else colors.primary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
                if (canPlay) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(colors.primary)
                            .clickable(onClick = onPlayNow)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "播放",
                            color = if (colors.isDark) Color(0xFF06131F) else Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                } else if (task.status in setOf(
                        DownloadStatus.QUEUED,
                        DownloadStatus.DOWNLOADING,
                        DownloadStatus.MERGING,
                        DownloadStatus.PAUSED,
                        DownloadStatus.SCHEDULED,
                        DownloadStatus.FAILED,
                    )
                ) {
                    Text(
                        text = if (task.status == DownloadStatus.FAILED) "詳情" else "取消",
                        color = if (task.status == DownloadStatus.FAILED) colors.primary else colors.onSurfaceMuted,
                        fontSize = 10.sp,
                        fontWeight = if (task.status == DownloadStatus.FAILED) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                if (task.status == DownloadStatus.FAILED) onShowErrorDetail() else onCancelOrDelete()
                            }
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
            }

            FlowBoxDynamicProgressBar(
                progress = task.progress,
                style = progressBarStyle,
                isActive = task.isActive,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridDownloadTaskTile(
    task: DownloadTask,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    progressBarStyle: ProgressBarStyle,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancelOrDelete: () -> Unit,
    onPlayNow: () -> Unit,
    onShowErrorDetail: () -> Unit,
    colors: FlowBoxColors,
    modifier: Modifier = Modifier,
) {
    val canPlay = DownloadsUiMapper.canPlayTask(task)
    val badgeText = remember(task.id, task.sourceType, task.selectedFormat, task.autoArchiveRuleId, task.sequentialDownload) {
        DownloadsUiMapper.buildBadgeLabel(task)
    }
    val percentText = "${(task.progress.coerceIn(0f, 1f) * 100).toInt()}%"

    FlowBoxGlassCard(
        modifier = modifier
            .then(
                if (isSelected) Modifier.border(1.dp, colors.primary, RoundedCornerShape(16.dp)) else Modifier,
            )
            .combinedClickable(
                onClick = {
                    when {
                        isSelectionMode -> onToggleSelect()
                        task.status == DownloadStatus.FAILED -> onShowErrorDetail()
                        canPlay -> onPlayNow()
                    }
                },
                onLongClick = onToggleSelect,
            ),
        cornerRadius = 16.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TaskThumbnailBox(
                    thumbnailUrl = task.thumbnailUrl,
                    status = task.status,
                    colors = colors,
                    sizeDp = 40,
                )
                TaskActionButton(
                    task = task,
                    onPause = onPause,
                    onResume = onResume,
                    onCancelOrDelete = onCancelOrDelete,
                    colors = colors,
                    buttonSizeDp = 30,
                )
            }
            Text(
                text = task.title,
                color = colors.onBackground,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = badgeText,
                color = colors.primary,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            FlowBoxDynamicProgressBar(
                progress = task.progress,
                style = progressBarStyle,
                isActive = task.isActive,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (task.status == DownloadStatus.FAILED) "失敗 · 點看" else percentText,
                    color = if (task.status == DownloadStatus.FAILED) colors.error else colors.onSurfaceMuted,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (canPlay) {
                    Text(
                        text = "播放",
                        color = colors.primary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.clickable(onClick = onPlayNow),
                    )
                } else if (task.status == DownloadStatus.FAILED) {
                    Text(
                        text = "刪除",
                        color = colors.onSurfaceMuted,
                        fontSize = 10.sp,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.clickable(onClick = onCancelOrDelete),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun DownloadTaskCard(
    task: DownloadTask,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    progressBarStyle: ProgressBarStyle,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancelOrDelete: () -> Unit,
    onPlayNow: () -> Unit,
    onShowErrorDetail: () -> Unit,
    colors: FlowBoxColors,
) {
    val canPlay = DownloadsUiMapper.canPlayTask(task)
    val formatPillText = remember(task.id, task.sourceType, task.selectedFormat, task.sequentialDownload) {
        DownloadsUiMapper.buildFormatPillLabel(task)
    }
    val sourcePillText = remember(task.id, task.sourceUrl, task.sourceType, task.autoArchiveRuleId) {
        DownloadsUiMapper.buildSourcePillLabel(task)
    }
    val telemetryText = remember(task.status, task.speedBytesPerSec, task.etaSeconds, task.downloadedBytes, task.totalBytes, task.readyForStreaming, task.errorMessage) {
        DownloadsUiMapper.buildTelemetryLabel(task)
    }
    val percentText = "${(task.progress.coerceIn(0f, 1f) * 100).toInt()}%"

    FlowBoxGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.border(1.dp, colors.primary, RoundedCornerShape(16.dp)) else Modifier,
            )
            .combinedClickable(
                onClick = {
                    when {
                        isSelectionMode -> onToggleSelect()
                        task.status == DownloadStatus.FAILED -> onShowErrorDetail()
                    }
                },
                onLongClick = onToggleSelect,
            ),
        cornerRadius = 16.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isSelectionMode) {
                    Icon(
                        imageVector = if (isSelected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                        contentDescription = null,
                        tint = if (isSelected) colors.primary else colors.onSurfaceMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
                TaskThumbnailBox(
                    thumbnailUrl = task.thumbnailUrl,
                    status = task.status,
                    colors = colors,
                    sizeDp = 46,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = task.title,
                        color = colors.onBackground,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 19.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    val badgeColor = when (task.status) {
                        DownloadStatus.ARCHIVING -> Color(0xFF34D399)
                        DownloadStatus.FAILED -> Color(0xFFF87171)
                        else -> colors.primary
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(badgeColor.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = formatPillText,
                                color = badgeColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(colors.glassBorder.copy(alpha = 0.45f))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = sourcePillText,
                                color = if (task.autoArchiveRuleId != null) Color(0xFF34D399) else colors.onSurfaceMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                TaskActionButton(
                    task = task,
                    onPause = onPause,
                    onResume = onResume,
                    onCancelOrDelete = onCancelOrDelete,
                    colors = colors,
                    buttonSizeDp = 34,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (task.status == DownloadStatus.FAILED) Modifier.clickable(onClick = onShowErrorDetail) else Modifier,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = telemetryText,
                    color = if (task.status == DownloadStatus.FAILED) Color(0xFFF87171) else colors.onSurfaceMuted,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = percentText,
                    color = if (task.status == DownloadStatus.COMPLETED) Color(0xFF34D399) else colors.primary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            FlowBoxDynamicProgressBar(
                progress = task.progress,
                style = progressBarStyle,
                isActive = task.isActive,
                modifier = Modifier.fillMaxWidth(),
            )

            val showCancelOrDelete = task.status in setOf(
                DownloadStatus.QUEUED,
                DownloadStatus.DOWNLOADING,
                DownloadStatus.MERGING,
                DownloadStatus.PAUSED,
                DownloadStatus.SCHEDULED,
                DownloadStatus.FAILED,
            )
            if (canPlay || showCancelOrDelete) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (canPlay) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(colors.primary)
                                .clickable(onClick = onPlayNow)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "立即播放",
                                tint = if (colors.isDark) Color(0xFF06131F) else Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "立即播放",
                                color = if (colors.isDark) Color(0xFF06131F) else Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    if (task.status == DownloadStatus.FAILED) {
                        Text(
                            text = "查看完整錯誤",
                            color = colors.primary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onShowErrorDetail)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    if (showCancelOrDelete) {
                        Text(
                            text = if (task.status == DownloadStatus.FAILED) "刪除任務" else "取消",
                            color = colors.onSurfaceMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onCancelOrDelete)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskThumbnailBox(
    thumbnailUrl: String?,
    status: DownloadStatus,
    colors: FlowBoxColors,
    sizeDp: Int = 46,
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(12.dp))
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
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            val icon = when (status) {
                DownloadStatus.ARCHIVING -> Icons.Rounded.CloudUpload
                DownloadStatus.SCHEDULED -> Icons.Rounded.Schedule
                else -> Icons.Rounded.Download
            }
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size((sizeDp * 0.45f).dp),
            )
        }
    }
}

@Composable
private fun TaskActionButton(
    task: DownloadTask,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancelOrDelete: () -> Unit,
    colors: FlowBoxColors,
    buttonSizeDp: Int = 34,
) {
    val (icon, desc, action) = when (task.status) {
        DownloadStatus.DOWNLOADING,
        DownloadStatus.QUEUED,
        DownloadStatus.ANALYZING,
        DownloadStatus.MERGING -> Triple(Icons.Rounded.Pause, "暫停", onPause)
        DownloadStatus.PAUSED,
        DownloadStatus.SCHEDULED -> Triple(Icons.Rounded.PlayArrow, "立即下載", onResume)
        DownloadStatus.FAILED -> Triple(Icons.Rounded.Refresh, "重試", onResume)
        DownloadStatus.ARCHIVING -> Triple(Icons.Rounded.CloudUpload, "歸檔中", {})
        DownloadStatus.COMPLETED,
        DownloadStatus.CANCELLED -> Triple(Icons.Rounded.DeleteOutline, "移除", onCancelOrDelete)
    }

    Box(
        modifier = Modifier
            .size(buttonSizeDp.dp)
            .clip(CircleShape)
            .background(colors.glassBorder.copy(alpha = 0.35f))
            .border(0.5.dp, colors.glassBorder, CircleShape)
            .clickable(onClick = action),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = desc,
            tint = colors.onBackground,
            modifier = Modifier.size((buttonSizeDp * 0.52f).dp),
        )
    }
}

@Composable
private fun EmptyQueueCard(
    filter: DownloadQueueFilter,
    onOpenBatchPaste: () -> Unit,
    colors: FlowBoxColors,
) {
    FlowBoxGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(28.dp),
            )
            Text(
                text = when (filter) {
                    DownloadQueueFilter.ACTIVE -> "目前沒有進行中的下載"
                    DownloadQueueFilter.SCHEDULED -> "排程佇列是空的"
                    DownloadQueueFilter.COMPLETED -> "尚未有已完成的項目"
                    DownloadQueueFilter.TRANSFERS -> "尚未有檔案傳輸紀錄"
                },
                color = colors.onBackground,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = if (filter == DownloadQueueFilter.TRANSFERS) {
                    "本機上傳至雲端 NAS，或從遠端下載的傳輸進度、取消與歷史紀錄都會集中於此"
                } else {
                    "貼上影片網址、Magnet 連結或使用批次匯入開始下載"
                },
                color = colors.onSurfaceMuted,
                fontSize = 12.sp,
            )
            if (filter != DownloadQueueFilter.TRANSFERS) {
                Spacer(modifier = Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(colors.primary.copy(alpha = 0.18f))
                        .border(0.5.dp, colors.primary.copy(alpha = 0.4f), RoundedCornerShape(99.dp))
                        .clickable(onClick = onOpenBatchPaste)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = "批次貼上多行連結",
                        color = colors.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun BatchPasteDialog(
    text: String,
    onTextChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onEnqueueAll: (scheduleForLater: Boolean) -> Unit,
    colors: FlowBoxColors,
) {
    val parsedUrls = remember(text) { SourceClassifier.extractUrlsFromBatch(text) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        titleContentColor = colors.onBackground,
        textContentColor = colors.onBackground,
        title = {
            Text(
                text = "批次匯入連結",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "每行貼上一個網址或 magnet: 連結（已偵測 ${parsedUrls.size} 個）",
                    color = colors.onSurfaceMuted,
                    fontSize = 12.sp,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = onTextChange,
                    placeholder = { Text("https://...\nmagnet:?xt=urn:btih:...", fontSize = 12.sp) },
                    textStyle = TextStyle(fontSize = 12.sp, color = colors.onBackground),
                    minLines = 4,
                    maxLines = 7,
                    modifier = Modifier.fillMaxWidth(),
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        enabled = parsedUrls.isNotEmpty(),
                        onClick = { onEnqueueAll(false) },
                        shape = RoundedCornerShape(99.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "立即全部下載 (${parsedUrls.size})",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(
                            enabled = parsedUrls.isNotEmpty(),
                            onClick = { onEnqueueAll(true) },
                        ) {
                            Text("加入排程", fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                        TextButton(onClick = onDismiss) {
                            Text("取消", color = colors.onSurfaceMuted, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
            }
        },
        confirmButton = {},
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThreadCountPickerDialog(
    currentThreads: Int,
    currentConcurrentYt: Int,
    onDismiss: () -> Unit,
    onSave: (threads: Int, concurrentYt: Int) -> Unit,
    colors: FlowBoxColors,
) {
    var selected by remember { mutableIntStateOf(currentThreads.coerceIn(1, 32)) }
    var selectedConcurrent by remember { mutableIntStateOf(currentConcurrentYt.coerceIn(1, 5)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        titleContentColor = colors.onBackground,
        textContentColor = colors.onBackground,
        title = {
            Text(
                text = "下載線程與同步數設定",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "音樂 / 影音同時下載任務數（$selectedConcurrent 首同步）",
                    color = colors.onBackground,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(1, 2, 3, 4, 5).forEach { count ->
                        val active = selectedConcurrent == count
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (active) colors.primary else colors.trackBackground)
                                .clickable { selectedConcurrent = count }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = "${count}首",
                                color = if (active) (if (colors.isDark) Color(0xFF07111A) else Color.White) else colors.onBackground,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                Text(
                    text = "HTTP 多線程加速（目前 $selected 線程；YouTube 自動限制 3–4 分片防封鎖）",
                    color = colors.onSurfaceMuted,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
                Slider(
                    value = selected.toFloat(),
                    onValueChange = { selected = it.roundToInt().coerceIn(1, 32) },
                    valueRange = 1f..32f,
                    steps = 30,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.primary,
                        activeTrackColor = colors.primary,
                        inactiveTrackColor = colors.trackBackground,
                    ),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(1, 2, 4, 8, 16, 24, 32).forEach { count ->
                        val active = selected == count
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (active) colors.primary else colors.trackBackground)
                                .clickable { selected = count }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = "${count}x",
                                color = if (active) (if (colors.isDark) Color(0xFF07111A) else Color.White) else colors.onBackground,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(selected, selectedConcurrent) }) {
                Text(
                    text = "套用 (${selected}線·${selectedConcurrent}首)",
                    color = colors.primary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.onSurfaceMuted, maxLines = 1, softWrap = false)
            }
        },
    )
}
