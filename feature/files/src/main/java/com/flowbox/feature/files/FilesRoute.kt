package com.flowbox.feature.files

import android.content.Intent
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.core.designsystem.CloudUploadProgressModal
import com.flowbox.core.designsystem.FlowBoxColors
import com.flowbox.core.designsystem.FlowBoxDynamicProgressBar
import com.flowbox.core.designsystem.FlowBoxGlassCard
import com.flowbox.core.designsystem.LocalFlowBoxColors
import com.flowbox.core.model.ContentViewMode
import com.flowbox.core.model.FileCategory
import com.flowbox.core.model.LocalFileItem
import com.flowbox.core.model.MediaProcessOperation
import com.flowbox.core.model.PlaybackItem
import com.flowbox.core.model.ProgressBarStyle
import com.flowbox.core.model.StorageStats
import java.io.File

@Composable
fun FilesRoute(
    appContainer: FlowBoxAppContainer,
    onOpenPlayer: (PlaybackItem) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenCloudTab: () -> Unit = {},
    onOpenDownloadsTab: () -> Unit = {},
) {
    val context = LocalContext.current
    val viewModel: FilesViewModel = viewModel(
        factory = FilesViewModel.Factory(context, appContainer),
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalFlowBoxColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showStorageAnalysisDialog by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onPermissionChanged()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val mediaPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.onPermissionChanged()
    }

    val allFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.onPermissionChanged()
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    BackHandler(enabled = state.isSelectionMode || state.mode != FilesBrowserMode.OVERVIEW) {
        if (state.isSelectionMode) {
            viewModel.clearSelection()
        } else {
            viewModel.navigateUpDirectory()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = if (state.isSelectionMode) 76.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item(key = "top_chrome") {
                    FilesTopChrome(
                        state = state,
                        onOpenSettings = onOpenSettings,
                        onSearchChange = viewModel::updateSearchQuery,
                        onSelectSort = viewModel::setSortOption,
                        onToggleGrid = viewModel::toggleGridView,
                        onSetViewMode = viewModel::setViewMode,
                        onRefresh = viewModel::refresh,
                    )
                }

                state.activeTransferProgress?.let { transferProgress ->
                    item(key = "local_transfer_card") {
                        LocalTransferProgressBanner(
                            progress = transferProgress,
                            progressBarStyle = state.progressBarStyle,
                            isHidden = state.isTransferCardHidden,
                            onSetHidden = viewModel::setTransferCardHidden,
                            onCancel = viewModel::cancelActiveTransfer,
                        )
                    }
                }

                if (state.isCloudUploadPopupHidden && state.cloudUploadPopupTasks.isNotEmpty()) {
                    item(key = "hidden_cloud_upload_pill") {
                        val activeCount = state.cloudUploadPopupTasks.count {
                            it.status == com.flowbox.core.model.CloudTransferStatus.QUEUED ||
                                it.status == com.flowbox.core.model.CloudTransferStatus.RUNNING
                        }
                        FlowBoxGlassCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.showCloudUploadPopup() },
                            cornerRadius = 12.dp,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.CloudUpload, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp))
                                Text(
                                    text = if (activeCount > 0) "雲端背景上傳中（$activeCount 項）· 點擊檢視進度" else "雲端上傳已完成 · 點擊檢視結果",
                                    fontSize = 12.sp,
                                    color = colors.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (activeCount > 0) {
                                    Text(
                                        text = "取消",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFFFF453A),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { viewModel.cancelAllActiveCloudUploads() }
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (state.permissionState.needsPermissionBanner) {
                    item(key = "perm_banner") {
                        StoragePermissionBanner(
                            permissionState = state.permissionState,
                            onGrantAllFiles = {
                                val intent: Intent = StoragePermissionHelper.createAllFilesAccessIntent(context)
                                allFilesLauncher.launch(intent)
                            },
                            onGrantMediaFallback = {
                                mediaPermLauncher.launch(StoragePermissionHelper.runtimeFallbackPermissions())
                            },
                        )
                    }
                }

                if (state.mode == FilesBrowserMode.OVERVIEW) {
                    item(key = "files_dashboard_grid") {
                        FilesDashboardGrid(
                            stats = state.storageStats,
                            categoryCounts = state.categoryCounts,
                            categoryBytes = state.categoryBytes,
                            remoteAccountsCount = state.remoteAccounts.size,
                            onOpenInternalStorage = { viewModel.openDirectory(state.rootStoragePath) },
                            onOpenCategory = viewModel::openCategory,
                            onOpenStorageAnalysis = { showStorageAnalysisDialog = true },
                            onOpenCloudTab = onOpenCloudTab,
                            onOpenDownloadsTab = onOpenDownloadsTab,
                        )
                    }
                    item(key = "overview_section_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "最近檔案",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.onBackground,
                            )
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { viewModel.openDirectory(state.rootStoragePath) }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "瀏覽內部儲存",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.primary,
                                )
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                } else {
                    item(key = "browser_controls") {
                        BrowserControlsBar(
                            state = state,
                            onBackOverview = viewModel::openOverview,
                            onNavigateUp = { viewModel.navigateUpDirectory() },
                            onNavigateDir = viewModel::openDirectory,
                            onNewFolder = { viewModel.showNewFolderDialog(true) },
                            onToggleSelection = { viewModel.toggleSelectionMode() },
                            onSelectAll = viewModel::selectAllDisplayed,
                        )
                    }
                }

                if (state.displayedItems.isEmpty()) {
                    item(key = "empty_files") {
                        EmptyFilesState(isLoading = state.isLoading)
                    }
                } else {
                    when (state.viewMode) {
                        ContentViewMode.COMPACT -> {
                            items(state.displayedItems, key = { it.path }) { item ->
                                CompactFileRow(
                                    item = item,
                                    isSelectionMode = state.isSelectionMode,
                                    isSelected = item.path in state.selectedPaths,
                                    onClick = {
                                        handleItemPrimaryClick(
                                            item = item,
                                            isSelectionMode = state.isSelectionMode,
                                            onToggleSelect = { viewModel.toggleSelectItem(item.path) },
                                            onOpenDir = viewModel::openDirectory,
                                            onOpenZip = viewModel::openZipViewer,
                                            onPlay = { onOpenPlayer(viewModel.toPlaybackItem(item)) },
                                            onShare = { viewModel.sharePaths(listOf(item.path)) },
                                        )
                                    },
                                    onLongClick = { viewModel.toggleSelectItem(item.path) },
                                    onQuickUnzip = { viewModel.openZipViewer(item) },
                                    onPlay = { onOpenPlayer(viewModel.toPlaybackItem(item)) },
                                    onMoreAction = { action ->
                                        handleItemMenuAction(action, item, viewModel, onOpenPlayer)
                                    },
                                )
                            }
                        }

                        ContentViewMode.CARD -> {
                            items(state.displayedItems, key = { it.path }) { item ->
                                RichFileCard(
                                    item = item,
                                    isSelectionMode = state.isSelectionMode,
                                    isSelected = item.path in state.selectedPaths,
                                    onClick = {
                                        handleItemPrimaryClick(
                                            item = item,
                                            isSelectionMode = state.isSelectionMode,
                                            onToggleSelect = { viewModel.toggleSelectItem(item.path) },
                                            onOpenDir = viewModel::openDirectory,
                                            onOpenZip = viewModel::openZipViewer,
                                            onPlay = { onOpenPlayer(viewModel.toPlaybackItem(item)) },
                                            onShare = { viewModel.sharePaths(listOf(item.path)) },
                                        )
                                    },
                                    onLongClick = { viewModel.toggleSelectItem(item.path) },
                                    onQuickExtractAudio = { viewModel.openExtractAudioSheet(item) },
                                    onQuickTrim = { viewModel.openTrimSheet(item) },
                                    onQuickCompress = { viewModel.openCompressSheet(item) },
                                    onQuickUpload = { viewModel.openUploadSheet(listOf(item.path)) },
                                    onQuickUnzip = { viewModel.openZipViewer(item) },
                                    onPlay = { onOpenPlayer(viewModel.toPlaybackItem(item)) },
                                    onShare = { viewModel.sharePaths(listOf(item.path)) },
                                    onMoreAction = { action ->
                                        handleItemMenuAction(action, item, viewModel, onOpenPlayer)
                                    },
                                )
                            }
                        }

                        ContentViewMode.GRID -> {
                            val rows = state.displayedItems.chunked(2)
                            items(rows, key = { row -> row.joinToString("|") { it.path } }) { rowItems ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    rowItems.forEach { item ->
                                        Box(modifier = Modifier.weight(1f)) {
                                            FileGridTile(
                                                item = item,
                                                isSelectionMode = state.isSelectionMode,
                                                isSelected = item.path in state.selectedPaths,
                                                onClick = {
                                                    handleItemPrimaryClick(
                                                        item = item,
                                                        isSelectionMode = state.isSelectionMode,
                                                        onToggleSelect = { viewModel.toggleSelectItem(item.path) },
                                                        onOpenDir = viewModel::openDirectory,
                                                        onOpenZip = viewModel::openZipViewer,
                                                        onPlay = { onOpenPlayer(viewModel.toPlaybackItem(item)) },
                                                        onShare = { viewModel.sharePaths(listOf(item.path)) },
                                                    )
                                                },
                                                onLongClick = { viewModel.toggleSelectItem(item.path) },
                                                onMoreAction = { action ->
                                                    handleItemMenuAction(action, item, viewModel, onOpenPlayer)
                                                },
                                            )
                                        }
                                    }
                                    if (rowItems.size == 1) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Floating batch multi-select toolbar
            AnimatedVisibility(
                visible = state.isSelectionMode,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
            ) {
                BatchSelectionToolbar(
                    selectedCount = state.selectedPaths.size,
                    allSelected = state.displayedItems.isNotEmpty() && state.selectedPaths.size == state.displayedItems.size,
                    onToggleSelectAll = {
                        if (state.selectedPaths.size == state.displayedItems.size) {
                            viewModel.clearSelection()
                        } else {
                            viewModel.selectAllDisplayed()
                        }
                    },
                    onCopy = { viewModel.openFolderPicker(state.selectedPaths.toList(), FolderPickerMode.COPY) },
                    onMove = { viewModel.openFolderPicker(state.selectedPaths.toList(), FolderPickerMode.MOVE) },
                    onUpload = { viewModel.openUploadSheet(state.selectedPaths.toList()) },
                    onShare = { viewModel.sharePaths(state.selectedPaths.toList()) },
                    onDelete = { viewModel.requestDelete(state.selectedPaths.toList()) },
                    onCancel = viewModel::clearSelection,
                )
            }
        }
    }

    // Modal Bottom Sheets & Dialogs
    state.zipViewerState?.let { zipState ->
        ZipViewerBottomSheet(
            state = zipState,
            progressBarStyle = state.progressBarStyle,
            onPasswordChange = viewModel::updateZipPassword,
            onTargetDirChange = viewModel::updateZipTargetDir,
            onReloadEntries = viewModel::loadZipEntries,
            onExtract = viewModel::extractZipArchive,
            onOpenExtractedDir = { dir ->
                viewModel.dismissZipViewer()
                viewModel.openDirectory(dir)
            },
            onDismiss = viewModel::dismissZipViewer,
        )
    }

    state.trimSheetState?.let { trimState ->
        TrimVideoBottomSheet(
            state = trimState,
            onRangeChange = viewModel::updateTrimRange,
            onConfirm = viewModel::startTrim,
            onDismiss = viewModel::dismissTrimSheet,
        )
    }

    state.compressSheetState?.let { compressState ->
        CompressVideoBottomSheet(
            state = compressState,
            onUpdate = viewModel::updateCompressSheet,
            onConfirm = viewModel::startCompress,
            onDismiss = viewModel::dismissCompressSheet,
        )
    }

    state.extractAudioSheetState?.let { audioState ->
        ExtractAudioBottomSheet(
            state = audioState,
            onSelectOperation = viewModel::updateExtractAudioOperation,
            onConfirm = viewModel::startExtractAudio,
            onDismiss = viewModel::dismissExtractAudioSheet,
        )
    }

    state.uploadSheetState?.let { uploadState ->
        UploadToCloudBottomSheet(
            state = uploadState,
            accounts = state.remoteAccounts,
            onSelectAccount = viewModel::selectUploadAccount,
            onBrowseFolder = viewModel::browseUploadRemoteFolder,
            onCreateRemoteFolder = viewModel::createUploadRemoteFolder,
            onUpdate = viewModel::updateUploadSheet,
            onConfirm = viewModel::confirmUploadToCloud,
            onDismiss = viewModel::dismissUploadSheet,
        )
    }

    if (showStorageAnalysisDialog) {
        AlertDialog(
            onDismissRequest = { showStorageAnalysisDialog = false },
            title = { Text("儲存空間詳細分析", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    StorageAnalyticsGlassCard(stats = state.storageStats)
                    val apkBytes = state.categoryBytes[FileCategory.APK] ?: 0L
                    val archiveBytes = state.categoryBytes[FileCategory.ARCHIVE] ?: 0L
                    Text(
                        text = "應用程式 APK：${FileCategorizer.formatFileSize(apkBytes)}（${state.categoryCounts[FileCategory.APK] ?: 0} 個）\n壓縮檔：${FileCategorizer.formatFileSize(archiveBytes)}（${state.categoryCounts[FileCategory.ARCHIVE] ?: 0} 個）",
                        fontSize = 12.sp,
                        color = colors.onSurfaceMuted,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showStorageAnalysisDialog = false }) {
                    Text("關閉")
                }
            },
        )
    }

    state.mediaProgress?.let { progress ->
        MediaProcessProgressDialog(
            progress = progress,
            progressBarStyle = state.progressBarStyle,
            onShareFile = { outPath -> viewModel.sharePaths(listOf(outPath)) },
            onCancel = viewModel::cancelMediaProcessing,
            onDismiss = viewModel::dismissMediaProgress,
        )
    }

    if (!state.isCloudUploadPopupHidden && state.cloudUploadPopupTasks.isNotEmpty()) {
        CloudUploadProgressModal(
            tasks = state.cloudUploadPopupTasks,
            progressBarStyle = state.progressBarStyle,
            onCancelTask = viewModel::cancelCloudUploadTask,
            onCancelAllActive = viewModel::cancelAllActiveCloudUploads,
            onHide = viewModel::hideCloudUploadPopup,
        )
    }

    state.folderPickerState?.let { picker ->
        FolderPickerDialog(
            state = picker,
            rootStoragePath = state.rootStoragePath,
            onNavigateDir = viewModel::browseFolderPicker,
            onConfirm = viewModel::confirmCopyOrMove,
            onDismiss = viewModel::dismissFolderPicker,
        )
    }

    state.renameTarget?.let { target ->
        TextInputDialog(
            title = "重新命名",
            label = "新名稱",
            initialValue = target.name,
            confirmLabel = "儲存",
            onConfirm = { newName -> viewModel.renameItem(target, newName) },
            onDismiss = { viewModel.openRenameDialog(null) },
        )
    }

    if (state.showNewFolderDialog) {
        TextInputDialog(
            title = "新增資料夾",
            label = "資料夾名稱",
            initialValue = "新增資料夾",
            confirmLabel = "建立",
            onConfirm = viewModel::createNewFolder,
            onDismiss = { viewModel.showNewFolderDialog(false) },
        )
    }

    state.deleteConfirmPaths?.let { paths ->
        AlertDialog(
            onDismissRequest = viewModel::dismissDeleteConfirm,
            title = { Text("確認刪除", fontWeight = FontWeight.Bold) },
            text = { Text("確定要永久刪除這 ${paths.size} 個項目嗎？此操作無法復原。") },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmDelete,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                ) {
                    Text("刪除")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDeleteConfirm) { Text("取消") }
            },
        )
    }
}

@Composable
private fun FilesTopChrome(
    state: FilesUiState,
    onOpenSettings: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectSort: (FileSortOption) -> Unit,
    onToggleGrid: () -> Unit,
    onSetViewMode: (ContentViewMode) -> Unit,
    onRefresh: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    var showSortMenu by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "檔案",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = colors.onBackground,
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (state.activeDownloadSpeedBytesPerSec > 0L) {
                    StatusPillBadge(
                        icon = Icons.Rounded.ArrowDownward,
                        text = "${FileCategorizer.formatFileSize(state.activeDownloadSpeedBytesPerSec)}/s",
                        tint = colors.primary,
                    )
                }
                if (state.wifiOnlyDownloads) {
                    StatusPillBadge(
                        icon = Icons.Rounded.Shield,
                        text = "僅Wi-Fi",
                        tint = Color(0xFF4ADE80),
                    )
                }
                val (modeIcon, modeLabel) = when (state.viewMode) {
                    ContentViewMode.COMPACT -> Icons.AutoMirrored.Rounded.FormatListBulleted to "緊湊"
                    ContentViewMode.CARD -> Icons.Rounded.ViewAgenda to "卡片"
                    ContentViewMode.GRID -> Icons.Rounded.GridView to "網格"
                }
                FlowBoxGlassCard(
                    modifier = Modifier
                        .height(32.dp)
                        .clickable(onClick = onToggleGrid),
                    cornerRadius = 99.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(modeIcon, contentDescription = modeLabel, tint = colors.primary, modifier = Modifier.size(14.dp))
                        Text(modeLabel, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.onBackground)
                    }
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(colors.glassSurface)
                        .border(0.5.dp, colors.glassBorder, CircleShape)
                        .clickable(onClick = onOpenSettings),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "設定",
                        tint = colors.onBackground,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        // Compact Search pill + sort/view menu button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FlowBoxGlassCard(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp),
                cornerRadius = 14.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = colors.onSurfaceMuted,
                        modifier = Modifier.size(17.dp),
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (state.searchQuery.isEmpty()) {
                            Text(
                                text = "搜尋檔案、資料夾或格式...",
                                fontSize = 13.sp,
                                color = colors.onSurfaceMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = state.searchQuery,
                            onValueChange = onSearchChange,
                            singleLine = true,
                            textStyle = TextStyle(color = colors.onBackground, fontSize = 13.sp),
                            cursorBrush = SolidColor(colors.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (state.searchQuery.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "清除搜尋",
                            tint = colors.onSurfaceMuted,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { onSearchChange("") },
                        )
                    }
                }
            }

            Box {
                FlowBoxGlassCard(
                    modifier = Modifier
                        .size(38.dp)
                        .clickable { showSortMenu = true },
                    cornerRadius = 14.dp,
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "排序與檢視",
                            tint = colors.onBackground,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("${if (state.viewMode == ContentViewMode.COMPACT) "✓ " else ""}緊湊清單檢視") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, contentDescription = null) },
                        onClick = { showSortMenu = false; onSetViewMode(ContentViewMode.COMPACT) },
                    )
                    DropdownMenuItem(
                        text = { Text("${if (state.viewMode == ContentViewMode.CARD) "✓ " else ""}標準卡片檢視") },
                        leadingIcon = { Icon(Icons.Rounded.ViewAgenda, contentDescription = null) },
                        onClick = { showSortMenu = false; onSetViewMode(ContentViewMode.CARD) },
                    )
                    DropdownMenuItem(
                        text = { Text("${if (state.viewMode == ContentViewMode.GRID) "✓ " else ""}雙欄網格檢視") },
                        leadingIcon = { Icon(Icons.Rounded.GridView, contentDescription = null) },
                        onClick = { showSortMenu = false; onSetViewMode(ContentViewMode.GRID) },
                    )
                    DropdownMenuItem(
                        text = { Text("重新掃描儲存空間") },
                        leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                        onClick = {
                            showSortMenu = false
                            onRefresh()
                        },
                    )
                    FileSortOption.entries.forEach { option ->
                        DropdownMenuItem(
                            text = {
                                val prefix = if (option == state.sortOption) "✓ " else ""
                                Text("$prefix${option.label}")
                            },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null) },
                            onClick = {
                                showSortMenu = false
                                onSelectSort(option)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPillBadge(
    icon: ImageVector,
    text: String,
    tint: Color,
) {
    val colors = LocalFlowBoxColors.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(colors.glassSurface)
            .border(0.5.dp, tint.copy(alpha = 0.45f), RoundedCornerShape(99.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
        Text(text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = tint)
    }
}

@Composable
private fun StoragePermissionBanner(
    permissionState: StoragePermissionState,
    onGrantAllFiles: () -> Unit,
    onGrantMediaFallback: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    FlowBoxGlassCard(cornerRadius = 18.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (permissionState.hasMediaStoreFallback) {
                    "目前為 MediaStore 媒體相容模式（僅顯示影音與相簿）"
                } else {
                    "需要儲存空間存取權限以掃描與管理本機檔案"
                },
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onBackground,
            )
            Text(
                text = "開啟「所有檔案存取權」即可完整瀏覽本機資料夾樹、解壓 ZIP 與進行檔案搬移。",
                fontSize = 12.sp,
                color = colors.onSurfaceMuted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onGrantAllFiles,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("前往授權", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                if (!permissionState.hasMediaStoreFallback) {
                    TextButton(onClick = onGrantMediaFallback) {
                        Text("僅允許讀取影音", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageAnalyticsGlassCard(stats: StorageStats) {
    val colors = LocalFlowBoxColors.current
    val segments = remember(stats) { FileCategorizer.computeStorageSegments(stats) }

    FlowBoxGlassCard(cornerRadius = 18.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.primary.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhoneAndroid,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    Text(
                        text = "手機儲存空間",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onBackground,
                    )
                }

                Text(
                    text = "${FileCategorizer.formatFileSize(stats.usedBytes)} / ${FileCategorizer.formatFileSize(stats.totalBytes)} · 剩 ${FileCategorizer.formatFileSize(stats.freeBytes)}",
                    fontSize = 11.sp,
                    color = colors.onSurfaceMuted,
                    maxLines = 1,
                )
            }

            // Multi-segment bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(colors.glassBorder.copy(alpha = 0.35f)),
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    segments.forEach { seg ->
                        val w = seg.fractionOfTotal.coerceAtLeast(0.015f)
                        Box(
                            modifier = Modifier
                                .weight(w, fill = true)
                                .fillMaxHeight()
                                .background(segmentColor(seg.category, colors)),
                        )
                    }
                    val freeFrac = (1f - stats.usedFraction).coerceAtLeast(0f)
                    if (freeFrac > 0.01f) {
                        Spacer(modifier = Modifier.weight(freeFrac, fill = true))
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val legendItems = listOf(
                    Triple(FileCategory.VIDEO, "影片", stats.videoBytes),
                    Triple(FileCategory.IMAGE, "相片", stats.imageBytes),
                    Triple(FileCategory.DOWNLOADS, "下載區", stats.downloadsBytes),
                    Triple(FileCategory.AUDIO, "音訊", stats.audioBytes),
                    Triple(FileCategory.DOCUMENT, "文件", stats.documentBytes),
                )
                legendItems.forEach { (cat, label, bytes) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(segmentColor(cat, colors)),
                        )
                        Text(
                            text = "$label ${FileCategorizer.formatFileSize(bytes)}",
                            fontSize = 10.sp,
                            color = colors.onSurfaceMuted,
                        )
                    }
                }
            }
        }
    }
}

private fun segmentColor(category: FileCategory, colors: FlowBoxColors): Color = when (category) {
    FileCategory.VIDEO -> colors.primary
    FileCategory.IMAGE -> colors.secondary
    FileCategory.DOWNLOADS -> Color(0xFF2DD4BF)
    FileCategory.AUDIO -> Color(0xFF4ADE80)
    FileCategory.DOCUMENT -> Color(0xFFFBBF24)
    FileCategory.ARCHIVE -> Color(0xFFFB7185)
    else -> colors.onSurfaceMuted.copy(alpha = 0.6f)
}

@Composable
private fun LocalTransferProgressBanner(
    progress: LocalTransferProgress,
    progressBarStyle: ProgressBarStyle,
    isHidden: Boolean,
    onSetHidden: (Boolean) -> Unit,
    onCancel: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val modeVerb = if (progress.mode == FolderPickerMode.COPY) "複製" else "移動"
    val pct = (progress.fraction * 100).toInt()
    val speedLabel = if (progress.speedBytesPerSec > 0L) {
        "${FileCategorizer.formatFileSize(progress.speedBytesPerSec)}/s"
    } else {
        "準備中"
    }

    if (isHidden) {
        FlowBoxGlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onSetHidden(false) },
            cornerRadius = 12.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = colors.primary, modifier = Modifier.size(15.dp))
                Text(
                    text = "背景${modeVerb}中 $pct% · $speedLabel",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "取消",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFEF4444),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onCancel)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
                Text(
                    text = "展開",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary,
                )
            }
        }
    } else {
        FlowBoxGlassCard(cornerRadius = 14.dp) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "正在${modeVerb}：${progress.currentFileName.ifBlank { "${progress.totalItems} 個項目" }}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "$pct% · $speedLabel",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                FlowBoxDynamicProgressBar(
                    progress = progress.fraction,
                    style = progressBarStyle,
                    isActive = true,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${progress.completedItems}/${progress.totalItems} 項 · ${FileCategorizer.formatFileSize(progress.transferredBytes)}",
                        fontSize = 10.5.sp,
                        color = colors.onSurfaceMuted,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "隱藏",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurfaceMuted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onSetHidden(true) }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        Text(
                            text = "取消",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFEF4444),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onCancel)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

private data class DashboardTileSpec(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val tint: Color,
    val onClick: () -> Unit,
)

@Composable
private fun FilesDashboardGrid(
    stats: StorageStats,
    categoryCounts: Map<FileCategory, Int>,
    categoryBytes: Map<FileCategory, Long>,
    remoteAccountsCount: Int,
    onOpenInternalStorage: () -> Unit,
    onOpenCategory: (FileCategory) -> Unit,
    onOpenStorageAnalysis: () -> Unit,
    onOpenCloudTab: () -> Unit,
    onOpenDownloadsTab: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current

    fun catSummary(cat: FileCategory): String {
        val count = categoryCounts[cat] ?: 0
        val bytes = categoryBytes[cat] ?: 0L
        return if (bytes > 0L) {
            "${FileCategorizer.formatFileSize(bytes)} ($count)"
        } else {
            "$count 個項目"
        }
    }

    val usedPct = (stats.usedFraction * 100f).toInt().coerceIn(0, 100)
    val tiles = listOf(
        DashboardTileSpec(
            title = "內建儲存",
            subtitle = "${FileCategorizer.formatFileSize(stats.usedBytes)} / ${FileCategorizer.formatFileSize(stats.totalBytes)}",
            icon = Icons.Rounded.PhoneAndroid,
            tint = colors.primary,
            onClick = onOpenInternalStorage,
        ),
        DashboardTileSpec(
            title = "下載資料夾",
            subtitle = catSummary(FileCategory.DOWNLOADS),
            icon = Icons.Rounded.Download,
            tint = Color(0xFFF59E0B),
            onClick = { onOpenCategory(FileCategory.DOWNLOADS) },
        ),
        DashboardTileSpec(
            title = "儲存分析",
            subtitle = "${usedPct}% 已使用",
            icon = Icons.Rounded.PieChart,
            tint = Color(0xFF94A3B8),
            onClick = onOpenStorageAnalysis,
        ),
        DashboardTileSpec(
            title = "圖片",
            subtitle = catSummary(FileCategory.IMAGE),
            icon = Icons.Rounded.Image,
            tint = Color(0xFFA855F7),
            onClick = { onOpenCategory(FileCategory.IMAGE) },
        ),
        DashboardTileSpec(
            title = "音訊",
            subtitle = catSummary(FileCategory.AUDIO),
            icon = Icons.Rounded.MusicNote,
            tint = Color(0xFF2DD4BF),
            onClick = { onOpenCategory(FileCategory.AUDIO) },
        ),
        DashboardTileSpec(
            title = "影片",
            subtitle = catSummary(FileCategory.VIDEO),
            icon = Icons.Rounded.Movie,
            tint = Color(0xFFEF4444),
            onClick = { onOpenCategory(FileCategory.VIDEO) },
        ),
        DashboardTileSpec(
            title = "文件",
            subtitle = catSummary(FileCategory.DOCUMENT),
            icon = Icons.Rounded.Description,
            tint = Color(0xFF3B82F6),
            onClick = { onOpenCategory(FileCategory.DOCUMENT) },
        ),
        DashboardTileSpec(
            title = "應用程式",
            subtitle = catSummary(FileCategory.APK),
            icon = Icons.Rounded.Android,
            tint = Color(0xFF4ADE80),
            onClick = { onOpenCategory(FileCategory.APK) },
        ),
        DashboardTileSpec(
            title = "最近新增",
            subtitle = catSummary(FileCategory.RECENT),
            icon = Icons.Rounded.Schedule,
            tint = Color(0xFF38BDF8),
            onClick = { onOpenCategory(FileCategory.RECENT) },
        ),
        DashboardTileSpec(
            title = "壓縮檔",
            subtitle = catSummary(FileCategory.ARCHIVE),
            icon = Icons.Rounded.Archive,
            tint = colors.secondary,
            onClick = { onOpenCategory(FileCategory.ARCHIVE) },
        ),
        DashboardTileSpec(
            title = "雲端服務",
            subtitle = "$remoteAccountsCount 個空間",
            icon = Icons.Rounded.Cloud,
            tint = Color(0xFF60A5FA),
            onClick = onOpenCloudTab,
        ),
        DashboardTileSpec(
            title = "下載佇列",
            subtitle = "前往背景任務",
            icon = Icons.Rounded.ArrowDownward,
            tint = colors.primary,
            onClick = onOpenDownloadsTab,
        ),
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        tiles.chunked(3).forEach { rowTiles ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                rowTiles.forEach { tile ->
                    FlowBoxGlassCard(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = tile.onClick),
                        cornerRadius = 14.dp,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 9.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(tile.tint.copy(alpha = 0.14f))
                                    .border(0.5.dp, tile.tint.copy(alpha = 0.25f), RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = tile.icon,
                                    contentDescription = tile.title,
                                    tint = tile.tint,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                            Text(
                                text = tile.title,
                                fontSize = 12.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = tile.subtitle,
                                fontSize = 9.5.sp,
                                lineHeight = 11.5.sp,
                                color = colors.onSurfaceMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserControlsBar(
    state: FilesUiState,
    onBackOverview: () -> Unit,
    onNavigateUp: () -> Unit,
    onNavigateDir: (String) -> Unit,
    onNewFolder: () -> Unit,
    onToggleSelection: () -> Unit,
    onSelectAll: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconButton(onClick = onNavigateUp, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = colors.onBackground)
                }
                val title = when (state.mode) {
                    FilesBrowserMode.CATEGORY -> categoryTitle(state.activeCategory)
                    FilesBrowserMode.DIRECTORY -> File(state.currentDirectoryPath).name.ifBlank { "內部儲存空間" }
                    FilesBrowserMode.SEARCH -> "搜尋結果（${state.displayedItems.size}）"
                    FilesBrowserMode.OVERVIEW -> "檔案"
                }
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colors.onBackground)
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (state.mode == FilesBrowserMode.DIRECTORY) {
                    IconButton(onClick = onNewFolder, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = "新增資料夾", tint = colors.primary)
                    }
                }
                TextButton(onClick = if (state.isSelectionMode) onSelectAll else onToggleSelection) {
                    Text(if (state.isSelectionMode) "全選" else "多選", fontSize = 13.sp)
                }
                TextButton(onClick = onBackOverview) {
                    Text("總覽", fontSize = 13.sp)
                }
            }
        }

        if (state.mode == FilesBrowserMode.DIRECTORY) {
            BreadcrumbBar(
                currentPath = state.currentDirectoryPath,
                rootPath = state.rootStoragePath,
                onNavigateDir = onNavigateDir,
            )
        }
    }
}

@Composable
private fun BreadcrumbBar(
    currentPath: String,
    rootPath: String,
    onNavigateDir: (String) -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val crumbs = remember(currentPath, rootPath) {
        buildList {
            add("內部儲存" to rootPath)
            val relative = if (currentPath.startsWith(rootPath)) {
                currentPath.removePrefix(rootPath).trimStart('/')
            } else {
                currentPath.trimStart('/')
            }
            var acc = rootPath
            if (relative.isNotEmpty()) {
                relative.split('/').filter { it.isNotEmpty() }.forEach { part ->
                    acc = "$acc/$part"
                    add(part to acc)
                }
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        crumbs.forEachIndexed { index, (label, path) ->
            if (index > 0) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = colors.onSurfaceMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
            val isLast = index == crumbs.lastIndex
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isLast) colors.primary else colors.onSurfaceMuted,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onNavigateDir(path) }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
    }
}

private enum class FileCardMenuAction {
    OPEN,
    MULTI_SELECT,
    RENAME,
    COPY,
    MOVE,
    SHARE,
    UPLOAD,
    DELETE,
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactFileRow(
    item: LocalFileItem,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onQuickUnzip: () -> Unit,
    onPlay: () -> Unit,
    onMoreAction: (FileCardMenuAction) -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    var showMenu by remember { mutableStateOf(false) }

    FlowBoxGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.border(1.dp, colors.primary, RoundedCornerShape(12.dp)) else Modifier,
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        cornerRadius = 12.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 5.dp),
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

            FileThumbnailBox(item = item, sizeDp = 34)

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = item.name,
                    fontSize = 12.5.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = if (item.isDirectory) {
                    "${item.childCount} 個項目"
                } else {
                    "${FileCategorizer.formatFileSize(item.sizeBytes)} · ${formatRelativeTimestamp(item.lastModifiedMillis)}"
                }
                Text(
                    text = meta,
                    fontSize = 10.5.sp,
                    lineHeight = 12.sp,
                    color = colors.onSurfaceMuted,
                    maxLines = 1,
                )
            }

            if (!isSelectionMode && FileCategorizer.isZipFile(item)) {
                Text(
                    text = "解壓",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(colors.primary.copy(alpha = 0.14f))
                        .clickable(onClick = onQuickUnzip)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                )
            } else if (!isSelectionMode && (item.category == FileCategory.VIDEO || item.category == FileCategory.AUDIO)) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(colors.primary.copy(alpha = 0.14f))
                        .clickable(onClick = onPlay),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "播放", tint = colors.primary, modifier = Modifier.size(16.dp))
                }
            }

            Box {
                IconButton(onClick = { showMenu = true }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.MoreHoriz, contentDescription = "更多操作", tint = colors.onSurfaceMuted, modifier = Modifier.size(18.dp))
                }
                FileContextDropdownMenu(
                    expanded = showMenu,
                    item = item,
                    onDismiss = { showMenu = false },
                    onAction = { act ->
                        showMenu = false
                        onMoreAction(act)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun RichFileCard(
    item: LocalFileItem,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onQuickExtractAudio: () -> Unit,
    onQuickTrim: () -> Unit,
    onQuickCompress: () -> Unit,
    onQuickUpload: () -> Unit,
    onQuickUnzip: () -> Unit,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onMoreAction: (FileCardMenuAction) -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    var showMenu by remember { mutableStateOf(false) }

    FlowBoxGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.border(1.dp, colors.primary, RoundedCornerShape(16.dp)) else Modifier,
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        cornerRadius = 16.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isSelectionMode) {
                    Icon(
                        imageVector = if (isSelected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                        contentDescription = null,
                        tint = if (isSelected) colors.primary else colors.onSurfaceMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }

                FileThumbnailBox(item = item, sizeDp = 42)

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = item.name,
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = if (item.isDirectory) {
                        "${item.childCount} 個項目"
                    } else {
                        val sizeStr = FileCategorizer.formatFileSize(item.sizeBytes)
                        val timeStr = formatRelativeTimestamp(item.lastModifiedMillis)
                        "$sizeStr · $timeStr"
                    }
                    Text(
                        text = meta,
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        color = colors.onSurfaceMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Inline right-side CTA for ZIP & Audio like stitch_files-manager.png
                if (!isSelectionMode && FileCategorizer.isZipFile(item)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(colors.primary)
                            .clickable(onClick = onQuickUnzip)
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = "解壓縮",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (colors.isDark) Color(0xFF04101B) else Color.White,
                        )
                    }
                } else if (!isSelectionMode && item.category == FileCategory.AUDIO) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(colors.primary.copy(alpha = 0.16f))
                                .clickable(onClick = onPlay),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "播放", tint = colors.primary, modifier = Modifier.size(18.dp))
                        }
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(colors.glassBorder.copy(alpha = 0.25f))
                                .clickable(onClick = onQuickUpload),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.CloudUpload, contentDescription = "上傳雲端", tint = colors.onBackground, modifier = Modifier.size(17.dp))
                        }
                    }
                }

                Box {
                    IconButton(onClick = { showMenu = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.MoreHoriz, contentDescription = "更多操作", tint = colors.onSurfaceMuted)
                    }
                    FileContextDropdownMenu(
                        expanded = showMenu,
                        item = item,
                        onDismiss = { showMenu = false },
                        onAction = { act ->
                            showMenu = false
                            onMoreAction(act)
                        },
                    )
                }
            }

            // Video quick-action pills matching stitch_files-manager.png
            if (!isSelectionMode && !item.isDirectory && item.category == FileCategory.VIDEO) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuickActionPill(Icons.Rounded.MusicNote, "提取 MP3", onQuickExtractAudio)
                    QuickActionPill(Icons.Rounded.ContentCut, "裁剪", onQuickTrim)
                    QuickActionPill(Icons.Rounded.Compress, "壓縮分享", onQuickCompress)
                    QuickActionPill(Icons.Rounded.CloudUpload, "上傳雲端", onQuickUpload)
                }
            } else if (!isSelectionMode && !item.isDirectory &&
                item.category != FileCategory.AUDIO &&
                !FileCategorizer.isZipFile(item)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuickActionPill(Icons.Rounded.Share, "分享", onShare)
                    QuickActionPill(Icons.Rounded.CloudUpload, "上傳雲端", onQuickUpload)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileGridTile(
    item: LocalFileItem,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreAction: (FileCardMenuAction) -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    var showMenu by remember { mutableStateOf(false) }

    FlowBoxGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.border(1.dp, colors.primary, RoundedCornerShape(16.dp)) else Modifier,
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FileThumbnailBox(item = item)
                if (isSelectionMode) {
                    Icon(
                        imageVector = if (isSelected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                        contentDescription = null,
                        tint = if (isSelected) colors.primary else colors.onSurfaceMuted,
                    )
                } else {
                    Box {
                        IconButton(onClick = { showMenu = true }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.MoreHoriz, contentDescription = "更多", tint = colors.onSurfaceMuted)
                        }
                        FileContextDropdownMenu(
                            expanded = showMenu,
                            item = item,
                            onDismiss = { showMenu = false },
                            onAction = {
                                showMenu = false
                                onMoreAction(it)
                            },
                        )
                    }
                }
            }
            Text(
                text = item.name,
                fontSize = 12.5.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (item.isDirectory) "${item.childCount} 個項目" else FileCategorizer.formatFileSize(item.sizeBytes),
                fontSize = 10.5.sp,
                lineHeight = 12.sp,
                color = colors.onSurfaceMuted,
            )
        }
    }
}

@Composable
private fun FileThumbnailBox(item: LocalFileItem, sizeDp: Int = 50) {
    val colors = LocalFlowBoxColors.current
    val shape = RoundedCornerShape(14.dp)
    val (icon, tint) = when {
        item.isDirectory -> Icons.Rounded.Folder to colors.secondary
        item.category == FileCategory.VIDEO -> Icons.Rounded.Movie to colors.primary
        item.category == FileCategory.AUDIO -> Icons.Rounded.MusicNote to Color(0xFF38BDF8)
        item.category == FileCategory.IMAGE -> Icons.Rounded.Image to Color(0xFF4ADE80)
        item.category == FileCategory.APK -> Icons.Rounded.Android to Color(0xFF4ADE80)
        item.category == FileCategory.ARCHIVE -> Icons.Rounded.Archive to colors.secondary
        item.category == FileCategory.DOCUMENT -> Icons.Rounded.Description to Color(0xFFFBBF24)
        else -> Icons.AutoMirrored.Rounded.InsertDriveFile to colors.onSurfaceMuted
    }

    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(shape)
            .background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        if (item.thumbnailUri != null && (item.category == FileCategory.IMAGE || item.category == FileCategory.VIDEO)) {
            AsyncImage(
                model = item.thumbnailUri,
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(26.dp))
        }

        if (item.category == FileCategory.VIDEO) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
            val dur = item.durationMillis
            if (dur != null && dur > 0L) {
                Text(
                    text = FileCategorizer.formatDuration(dur),
                    fontSize = 9.sp,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(3.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.68f))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
    }
}

@Composable
private fun QuickActionPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(colors.background.copy(alpha = 0.55f))
            .border(0.5.dp, colors.glassBorder, RoundedCornerShape(99.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.onBackground, modifier = Modifier.size(14.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = colors.onBackground)
    }
}

@Composable
private fun FileContextDropdownMenu(
    expanded: Boolean,
    item: LocalFileItem,
    onDismiss: () -> Unit,
    onAction: (FileCardMenuAction) -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(if (item.isDirectory) "開啟資料夾" else "開啟 / 播放") },
            onClick = { onAction(FileCardMenuAction.OPEN) },
        )
        DropdownMenuItem(
            text = { Text("多選") },
            onClick = { onAction(FileCardMenuAction.MULTI_SELECT) },
        )
        DropdownMenuItem(
            text = { Text("重新命名") },
            onClick = { onAction(FileCardMenuAction.RENAME) },
        )
        DropdownMenuItem(
            text = { Text("複製到...") },
            leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
            onClick = { onAction(FileCardMenuAction.COPY) },
        )
        DropdownMenuItem(
            text = { Text("移動到...") },
            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = null) },
            onClick = { onAction(FileCardMenuAction.MOVE) },
        )
        if (!item.isDirectory) {
            DropdownMenuItem(
                text = { Text("系統分享") },
                leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                onClick = { onAction(FileCardMenuAction.SHARE) },
            )
            DropdownMenuItem(
                text = { Text("上傳至雲端 / NAS") },
                leadingIcon = { Icon(Icons.Rounded.CloudUpload, contentDescription = null) },
                onClick = { onAction(FileCardMenuAction.UPLOAD) },
            )
        }
        DropdownMenuItem(
            text = { Text("刪除", color = Color(0xFFEF4444)) },
            leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = Color(0xFFEF4444)) },
            onClick = { onAction(FileCardMenuAction.DELETE) },
        )
    }
}

@Composable
private fun BatchSelectionToolbar(
    selectedCount: Int,
    allSelected: Boolean,
    onToggleSelectAll: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onUpload: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    FlowBoxGlassCard(cornerRadius = 18.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "已選 $selectedCount",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.primary,
                )
                Text(
                    text = if (allSelected) "全不選" else "全選",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.onBackground,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.primary.copy(alpha = 0.12f))
                        .clickable(onClick = onToggleSelectAll)
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                IconButton(onClick = onCopy, enabled = selectedCount > 0, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "複製", tint = colors.onBackground, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onMove, enabled = selectedCount > 0, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = "移動", tint = colors.onBackground, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onUpload, enabled = selectedCount > 0, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.CloudUpload, contentDescription = "上傳雲端", tint = colors.primary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onShare, enabled = selectedCount > 0, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Share, contentDescription = "分享", tint = colors.onBackground, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete, enabled = selectedCount > 0, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Delete, contentDescription = "刪除", tint = Color(0xFFEF4444), modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onCancel, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "取消", tint = colors.onSurfaceMuted, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun EmptyFilesState(isLoading: Boolean) {
    val colors = LocalFlowBoxColors.current
    FlowBoxGlassCard(cornerRadius = 20.dp) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 36.dp, horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (isLoading) "掃描本機檔案中…" else "目前沒有符合條件的檔案或資料夾",
                fontSize = 14.sp,
                color = colors.onSurfaceMuted,
            )
        }
    }
}

private fun handleItemPrimaryClick(
    item: LocalFileItem,
    isSelectionMode: Boolean,
    onToggleSelect: () -> Unit,
    onOpenDir: (String) -> Unit,
    onOpenZip: (LocalFileItem) -> Unit,
    onPlay: () -> Unit,
    onShare: () -> Unit,
) {
    if (isSelectionMode) {
        onToggleSelect()
        return
    }
    when {
        item.isDirectory -> onOpenDir(item.path)
        FileCategorizer.isZipFile(item) -> onOpenZip(item)
        item.category == FileCategory.VIDEO || item.category == FileCategory.AUDIO -> onPlay()
        else -> onShare()
    }
}

private fun handleItemMenuAction(
    action: FileCardMenuAction,
    item: LocalFileItem,
    viewModel: FilesViewModel,
    onOpenPlayer: (PlaybackItem) -> Unit,
) {
    when (action) {
        FileCardMenuAction.OPEN -> handleItemPrimaryClick(
            item = item,
            isSelectionMode = false,
            onToggleSelect = {},
            onOpenDir = viewModel::openDirectory,
            onOpenZip = viewModel::openZipViewer,
            onPlay = { onOpenPlayer(viewModel.toPlaybackItem(item)) },
            onShare = { viewModel.sharePaths(listOf(item.path)) },
        )
        FileCardMenuAction.MULTI_SELECT -> viewModel.toggleSelectionMode(item.path)
        FileCardMenuAction.RENAME -> viewModel.openRenameDialog(item)
        FileCardMenuAction.COPY -> viewModel.openFolderPicker(listOf(item.path), FolderPickerMode.COPY)
        FileCardMenuAction.MOVE -> viewModel.openFolderPicker(listOf(item.path), FolderPickerMode.MOVE)
        FileCardMenuAction.SHARE -> viewModel.sharePaths(listOf(item.path))
        FileCardMenuAction.UPLOAD -> viewModel.openUploadSheet(listOf(item.path))
        FileCardMenuAction.DELETE -> viewModel.requestDelete(listOf(item.path))
    }
}

private fun categoryTitle(category: FileCategory?): String = when (category) {
    FileCategory.DOWNLOADS -> "下載區"
    FileCategory.VIDEO -> "影片"
    FileCategory.IMAGE -> "相片"
    FileCategory.AUDIO -> "音訊"
    FileCategory.DOCUMENT -> "文件"
    FileCategory.APK -> "應用程式 APK"
    FileCategory.ARCHIVE -> "壓縮檔 ZIP"
    FileCategory.RECENT -> "最近項目"
    FileCategory.OTHER, null -> "其他檔案"
}

private fun formatRelativeTimestamp(millis: Long): String {
    if (millis <= 0L) return "本機檔案"
    return DateUtils.getRelativeTimeSpanString(
        millis,
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE,
    ).toString()
}
