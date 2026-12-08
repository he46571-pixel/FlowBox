package com.flowbox.feature.cloud

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.flowbox.core.data.RemoteCredentials
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.core.designsystem.CloudUploadProgressModal
import com.flowbox.core.designsystem.FlowBoxDynamicProgressBar
import com.flowbox.core.designsystem.FlowBoxGlassCard
import com.flowbox.core.designsystem.FlowBoxTransferProgressBarWithTelemetry
import com.flowbox.core.designsystem.LocalFlowBoxColors
import com.flowbox.core.designsystem.formatTransferSpeed
import com.flowbox.core.model.CloudSortField
import com.flowbox.core.model.CloudTransferDirection
import com.flowbox.core.model.CloudTransferStatus
import com.flowbox.core.model.CloudTransferTask
import com.flowbox.core.model.ContentViewMode
import com.flowbox.core.model.PlaybackItem
import com.flowbox.core.model.ProgressBarStyle
import com.flowbox.core.model.RemoteAccount
import com.flowbox.core.model.RemoteFileItem
import com.flowbox.core.model.RemoteProtocol
import com.flowbox.core.model.SortDirection
import com.flowbox.feature.cloud.provider.CloudPathUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun CloudRoute(
    appContainer: FlowBoxAppContainer,
    onOpenPlayer: (PlaybackItem) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val viewModel: CloudViewModel = viewModel(
        factory = remember(context, appContainer) {
            CloudViewModel.Factory(context, appContainer)
        },
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalFlowBoxColors.current
    val coroutineScope = rememberCoroutineScope()

    var showAddMountSheet by remember { mutableStateOf(false) }
    var editingAccount by remember { mutableStateOf<RemoteAccount?>(null) }
    var editingCredentials by remember { mutableStateOf<RemoteCredentials?>(null) }
    var showAutoArchiveSheet by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var itemPendingRename by remember { mutableStateOf<RemoteFileItem?>(null) }
    var itemPendingDelete by remember { mutableStateOf<RemoteFileItem?>(null) }
    var accountPendingDelete by remember { mutableStateOf<RemoteAccount?>(null) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedItemIds by remember { mutableStateOf(emptySet<String>()) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var hideTransferPanel by rememberSaveable { mutableStateOf(false) }
    var errorDetailTransfer by remember { mutableStateOf<CloudTransferTask?>(null) }

    LaunchedEffect(uiState.selectedAccount?.id, uiState.currentPath) {
        isSelectionMode = false
        selectedItemIds = emptySet()
    }

    val hasAnyModalOpen = showAddMountSheet ||
        showAutoArchiveSheet ||
        showCreateFolderDialog ||
        itemPendingRename != null ||
        itemPendingDelete != null ||
        accountPendingDelete != null ||
        showBatchDeleteConfirm

    BackHandler(enabled = isSelectionMode && !hasAnyModalOpen) {
        isSelectionMode = false
        selectedItemIds = emptySet()
    }

    val canNavigateUp = uiState.selectedAccount != null &&
        CloudPathUtils.normalizeRemotePath(uiState.currentPath) != "/"
    BackHandler(enabled = canNavigateUp && !isSelectionMode && !hasAnyModalOpen) {
        viewModel.navigateToPath(CloudPathUtils.parentRemotePath(uiState.currentPath))
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.uploadLocalUris(uris)
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        if (uiState.statusMessage != null) {
            delay(2_600L)
            viewModel.dismissStatusMessage()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        // Subtle ambient orbs matching stitch_cloud-streaming.png
        Box(
            modifier = Modifier
                .size(260.dp)
                .background(
                    Brush.radialGradient(
                        listOf(colors.primary.copy(alpha = 0.12f), Color.Transparent),
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            CloudTopHeader(
                activeTransferCount = uiState.transfers.count {
                    it.status == CloudTransferStatus.RUNNING || it.status == CloudTransferStatus.QUEUED
                },
                totalTransferSpeedBytesPerSec = uiState.transfers
                    .filter { it.status == CloudTransferStatus.RUNNING }
                    .sumOf { it.speedBytesPerSec },
                viewMode = uiState.settings.contentViewMode,
                onCycleViewMode = {
                    val next = when (uiState.settings.contentViewMode) {
                        ContentViewMode.COMPACT -> ContentViewMode.CARD
                        ContentViewMode.CARD -> ContentViewMode.GRID
                        ContentViewMode.GRID -> ContentViewMode.COMPACT
                    }
                    viewModel.setViewMode(next)
                },
                onRefresh = viewModel::refreshCurrentDirectory,
                onOpenSettings = onOpenSettings,
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                // Auto-archive status pill + Wi-Fi policy badge + Add mount button
                item(key = "sub_header") {
                    CloudSubHeaderActions(
                        enabledRulesCount = uiState.autoArchiveRules.count { it.enabled },
                        wifiOnly = uiState.settings.wifiOnlyDownloads,
                        onOpenAutoArchive = { showAutoArchiveSheet = true },
                        onAddMount = {
                            viewModel.clearMountError()
                            editingAccount = null
                            editingCredentials = null
                            showAddMountSheet = true
                        },
                    )
                }

                // Connected mount cards carousel
                item(key = "mounts_strip") {
                    if (uiState.accounts.isEmpty()) {
                        EmptyMountsCard(
                            onAddMount = {
                                viewModel.clearMountError()
                                editingAccount = null
                                editingCredentials = null
                                showAddMountSheet = true
                            },
                        )
                    } else {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(uiState.accounts, key = { it.id }) { account ->
                                MountGlassCard(
                                    account = account,
                                    isSelected = account.id == uiState.selectedAccount?.id,
                                    progressBarStyle = uiState.settings.progressBarStyle,
                                    onSelect = { viewModel.selectAccount(account.id) },
                                    onEdit = {
                                        coroutineScope.launch {
                                            viewModel.clearMountError()
                                            editingAccount = account
                                            editingCredentials = viewModel.getCredentialsForAccount(account.id)
                                            showAddMountSheet = true
                                        }
                                    },
                                    onDelete = { accountPendingDelete = account },
                                )
                            }
                        }
                    }
                }

                // Breadcrumb bar + Sort, Upload & New folder controls
                if (uiState.selectedAccount != null) {
                    item(key = "breadcrumb_bar") {
                        BreadcrumbAndActionsBar(
                            accountName = uiState.selectedAccount!!.displayName,
                            currentPath = uiState.currentPath,
                            sortField = uiState.settings.cloudSortField,
                            sortDirection = uiState.settings.cloudSortDirection,
                            onSelectSort = viewModel::setCloudSort,
                            onResetSort = viewModel::resetCloudSort,
                            onNavigateToPath = viewModel::navigateToPath,
                            onCreateFolder = { showCreateFolderDialog = true },
                            onUploadClick = { filePickerLauncher.launch(arrayOf("*/*")) },
                        )
                    }
                }

                // Active / recent transfers card (hideable to top slim pill or cancellable)
                if (uiState.transfers.isNotEmpty()) {
                    item(key = "transfer_panel") {
                        val activeTransfers = uiState.transfers.filter {
                            it.status == CloudTransferStatus.RUNNING || it.status == CloudTransferStatus.QUEUED
                        }
                        val activeTotalSpeed = activeTransfers
                            .filter { it.status == CloudTransferStatus.RUNNING }
                            .sumOf { it.speedBytesPerSec }
                        if (hideTransferPanel) {
                            FlowBoxGlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { hideTransferPanel = false },
                                cornerRadius = 12.dp,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudSync,
                                        contentDescription = null,
                                        tint = colors.primary,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = if (activeTransfers.isNotEmpty()) {
                                            val speedSuffix = if (activeTotalSpeed > 0L) " · ${formatTransferSpeed(activeTotalSpeed)}" else ""
                                            "背景傳輸中（${activeTransfers.size} 項$speedSuffix）· 點擊展開"
                                        } else {
                                            "最近傳輸（${uiState.transfers.size} 項）· 點擊展開"
                                        },
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.onBackground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (activeTransfers.isNotEmpty()) {
                                        Text(
                                            text = "取消",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color(0xFFFF453A),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    activeTransfers.forEach { t -> viewModel.deleteTransfer(t.id) }
                                                }
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                    Text(
                                        text = "展開",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.primary,
                                    )
                                }
                            }
                        } else {
                            CloudTransfersSection(
                                transfers = uiState.transfers.take(4),
                                progressBarStyle = uiState.settings.progressBarStyle,
                                onHide = { hideTransferPanel = true },
                                onClearCompleted = viewModel::clearCompletedTransfers,
                                onCancelTransfer = viewModel::cancelTransfer,
                                onDeleteTransfer = viewModel::deleteTransfer,
                                onShowErrorDetail = { errorDetailTransfer = it },
                            )
                        }
                    }
                }

                if (isSelectionMode && uiState.files.isNotEmpty()) {
                    item(key = "cloud_selection_bar") {
                        FlowBoxGlassCard(cornerRadius = 14.dp) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "已選 ${selectedItemIds.size}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.primary,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = if (selectedItemIds.size == uiState.files.size) "全不選" else "全選",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.onBackground,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            selectedItemIds = if (selectedItemIds.size == uiState.files.size) {
                                                emptySet()
                                            } else {
                                                uiState.files.map { it.id }.toSet()
                                            }
                                        }
                                        .padding(horizontal = 6.dp, vertical = 3.dp),
                                )
                                Text(
                                    text = "下載",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selectedItemIds.isNotEmpty()) colors.primary else colors.onSurfaceMuted,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(enabled = selectedItemIds.isNotEmpty()) {
                                            val chosen = uiState.files.filter { it.id in selectedItemIds }
                                            viewModel.downloadSelectedItems(chosen)
                                            isSelectionMode = false
                                            selectedItemIds = emptySet()
                                        }
                                        .padding(horizontal = 6.dp, vertical = 3.dp),
                                )
                                Text(
                                    text = "刪除",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selectedItemIds.isNotEmpty()) Color(0xFFFF453A) else colors.onSurfaceMuted,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(enabled = selectedItemIds.isNotEmpty()) {
                                            showBatchDeleteConfirm = true
                                        }
                                        .padding(horizontal = 6.dp, vertical = 3.dp),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            isSelectionMode = false
                                            selectedItemIds = emptySet()
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "結束多選", tint = colors.onSurfaceMuted, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }

                // Loading / Error / Empty / File list
                if (uiState.selectedAccount != null) {
                    if (uiState.isLoadingFiles) {
                        item(key = "loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(color = colors.primary)
                            }
                        }
                    } else if (uiState.fileError != null) {
                        item(key = "error") {
                            FlowBoxGlassCard(cornerRadius = 20.dp) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "無法讀取遠端目錄",
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFFFF453A),
                                    )
                                    Text(
                                        text = uiState.fileError.orEmpty(),
                                        fontSize = 12.sp,
                                        color = colors.onSurfaceMuted,
                                    )
                                    TextButton(onClick = viewModel::refreshCurrentDirectory) {
                                        Text("重新嘗試", color = colors.primary)
                                    }
                                }
                            }
                        }
                    } else if (uiState.files.isEmpty()) {
                        item(key = "empty_dir") {
                            FlowBoxGlassCard(cornerRadius = 20.dp) {
                                Text(
                                    text = "此遠端資料夾目前沒有檔案，可點擊「上傳本機檔案」或建立資料夾。",
                                    fontSize = 13.sp,
                                    color = colors.onSurfaceMuted,
                                    modifier = Modifier.padding(18.dp),
                                )
                            }
                        }
                    } else {
                        when (uiState.settings.contentViewMode) {
                            ContentViewMode.COMPACT -> {
                                items(uiState.files, key = { it.id }) { item ->
                                    val isSelected = item.id in selectedItemIds
                                    val toggleSelect = {
                                        isSelectionMode = true
                                        selectedItemIds = if (isSelected) selectedItemIds - item.id else selectedItemIds + item.id
                                    }
                                    if (item.isDirectory) {
                                        CompactRemoteFolderRow(
                                            item = item,
                                            isSelectionMode = isSelectionMode,
                                            isSelected = isSelected,
                                            onOpen = {
                                                if (isSelectionMode) toggleSelect() else viewModel.navigateToPath(item.remotePath)
                                            },
                                            onLongClick = { toggleSelect() },
                                            onDownloadFolder = { viewModel.downloadRemoteFolder(item) },
                                            onRename = { itemPendingRename = item },
                                            onDelete = { itemPendingDelete = item },
                                        )
                                    } else {
                                        CompactRemoteFileRow(
                                            item = item,
                                            isSelectionMode = isSelectionMode,
                                            isSelected = isSelected,
                                            onClick = {
                                                if (isSelectionMode) {
                                                    toggleSelect()
                                                } else if (item.streamable) {
                                                    viewModel.streamRemoteFile(item, onOpenPlayer)
                                                } else {
                                                    viewModel.downloadRemoteFile(item)
                                                }
                                            },
                                            onLongClick = { toggleSelect() },
                                            onStream = { viewModel.streamRemoteFile(item, onOpenPlayer) },
                                            onDownload = { viewModel.downloadRemoteFile(item) },
                                            onRename = { itemPendingRename = item },
                                            onDelete = { itemPendingDelete = item },
                                        )
                                    }
                                }
                            }
                            ContentViewMode.CARD -> {
                                items(uiState.files, key = { it.id }) { item ->
                                    val isSelected = item.id in selectedItemIds
                                    val toggleSelect = {
                                        isSelectionMode = true
                                        selectedItemIds = if (isSelected) selectedItemIds - item.id else selectedItemIds + item.id
                                    }
                                    if (item.isDirectory) {
                                        RemoteFolderRow(
                                            item = item,
                                            isSelectionMode = isSelectionMode,
                                            isSelected = isSelected,
                                            onOpen = {
                                                if (isSelectionMode) toggleSelect() else viewModel.navigateToPath(item.remotePath)
                                            },
                                            onLongClick = { toggleSelect() },
                                            onDownloadFolder = { viewModel.downloadRemoteFolder(item) },
                                            onRename = { itemPendingRename = item },
                                            onDelete = { itemPendingDelete = item },
                                        )
                                    } else {
                                        RemoteMediaFileCard(
                                            item = item,
                                            isSelectionMode = isSelectionMode,
                                            isSelected = isSelected,
                                            onToggleSelect = { toggleSelect() },
                                            onStream = { viewModel.streamRemoteFile(item, onOpenPlayer) },
                                            onDownload = { viewModel.downloadRemoteFile(item) },
                                            onRename = { itemPendingRename = item },
                                            onDelete = { itemPendingDelete = item },
                                        )
                                    }
                                }
                            }
                            ContentViewMode.GRID -> {
                                val rows = uiState.files.chunked(2)
                                items(rows, key = { pair -> pair.joinToString("|") { it.id } }) { pair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        pair.forEach { item ->
                                            val isSelected = item.id in selectedItemIds
                                            val toggleSelect = {
                                                isSelectionMode = true
                                                selectedItemIds = if (isSelected) selectedItemIds - item.id else selectedItemIds + item.id
                                            }
                                            GridRemoteItemTile(
                                                item = item,
                                                isSelectionMode = isSelectionMode,
                                                isSelected = isSelected,
                                                modifier = Modifier.weight(1f),
                                                onOpenFolder = {
                                                    if (isSelectionMode) toggleSelect() else viewModel.navigateToPath(item.remotePath)
                                                },
                                                onLongClick = { toggleSelect() },
                                                onStream = {
                                                    if (isSelectionMode) toggleSelect() else viewModel.streamRemoteFile(item, onOpenPlayer)
                                                },
                                                onDownload = {
                                                    if (isSelectionMode) {
                                                        toggleSelect()
                                                    } else if (item.isDirectory) {
                                                        viewModel.downloadRemoteFolder(item)
                                                    } else {
                                                        viewModel.downloadRemoteFile(item)
                                                    }
                                                },
                                                onRename = { itemPendingRename = item },
                                                onDelete = { itemPendingDelete = item },
                                            )
                                        }
                                        if (pair.size == 1) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Floating toast banner
        AnimatedVisibility(
            visible = uiState.statusMessage != null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 96.dp, start = 20.dp, end = 20.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = if (colors.isDark) Color(0xEB252A38) else colors.glassSurface,
                border = BorderStroke(0.5.dp, colors.glassBorder),
                shadowElevation = 8.dp,
            ) {
                Text(
                    text = uiState.statusMessage.orEmpty(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
    }

    if (showAddMountSheet) {
        AddMountBottomSheet(
            uiState = uiState,
            editingAccount = editingAccount,
            editingCredentials = editingCredentials,
            onDismiss = {
                showAddMountSheet = false
                editingAccount = null
                editingCredentials = null
            },
            onScanLanSmb = viewModel::scanLanSmbHosts,
            onExchangeDriveCode = viewModel::exchangeDriveAuthCode,
            onTestAndSave = { protocol, name, host, port, share, root, user, pass, domain, tls, clientId, access, refresh, existingId ->
                viewModel.testAndSaveMount(
                    protocol = protocol,
                    displayName = name,
                    hostOrEndpoint = host,
                    portText = port,
                    shareName = share,
                    rootPath = root,
                    username = user,
                    password = pass,
                    domain = domain,
                    useTls = tls,
                    customClientId = clientId,
                    accessToken = access,
                    refreshToken = refresh,
                    existingAccountId = existingId,
                    onSuccess = {
                        showAddMountSheet = false
                        editingAccount = null
                        editingCredentials = null
                    },
                )
            },
        )
    }

    if (showAutoArchiveSheet) {
        AutoArchiveBottomSheet(
            rules = uiState.autoArchiveRules,
            accounts = uiState.accounts,
            onDismiss = { showAutoArchiveSheet = false },
            onCreateRule = { name, accountId, folder, deleteLocal ->
                viewModel.saveAutoArchiveRule(
                    name = name,
                    targetAccountId = accountId,
                    targetRemoteFolder = folder,
                    deleteLocalAfterUpload = deleteLocal,
                    enabled = true,
                )
            },
            onToggleRule = viewModel::toggleAutoArchiveRule,
            onDeleteRule = viewModel::deleteAutoArchiveRule,
        )
    }

    if (showBatchDeleteConfirm && selectedItemIds.isNotEmpty()) {
        val chosen = uiState.files.filter { it.id in selectedItemIds }
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            title = { Text("刪除遠端項目", fontWeight = FontWeight.Bold) },
            text = { Text("確定從雲端永久刪除已選的 ${chosen.size} 個項目嗎？") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteSelectedItems(chosen)
                        showBatchDeleteConfirm = false
                        isSelectionMode = false
                        selectedItemIds = emptySet()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                ) {
                    Text("刪除")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) { Text("取消") }
            },
        )
    }

    if (showCreateFolderDialog) {
        TextInputDialog(
            title = "建立遠端資料夾",
            initialValue = "",
            confirmLabel = "建立",
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { name ->
                showCreateFolderDialog = false
                viewModel.createRemoteFolder(name)
            },
        )
    }

    itemPendingRename?.let { target ->
        TextInputDialog(
            title = "重新命名",
            initialValue = target.name,
            confirmLabel = "儲存",
            onDismiss = { itemPendingRename = null },
            onConfirm = { newName ->
                itemPendingRename = null
                viewModel.renameRemoteItem(target, newName)
            },
        )
    }

    itemPendingDelete?.let { target ->
        ConfirmDeleteDialog(
            title = if (target.isDirectory) "刪除遠端資料夾" else "刪除遠端檔案",
            message = "確定要從遠端空間刪除「${target.name}」嗎？此操作無法復原。",
            confirmLabel = "刪除",
            onDismiss = { itemPendingDelete = null },
            onConfirm = {
                itemPendingDelete = null
                viewModel.deleteRemoteItem(target)
            },
        )
    }

    accountPendingDelete?.let { account ->
        ConfirmDeleteDialog(
            title = "移除遠端掛載",
            message = "確定要移除「${account.displayName}」的掛載設定嗎？（不會刪除雲端或 NAS 上的檔案）",
            confirmLabel = "移除",
            onDismiss = { accountPendingDelete = null },
            onConfirm = {
                accountPendingDelete = null
                viewModel.deleteAccount(account.id)
            },
        )
    }

    if (!uiState.isUploadPopupHidden && uiState.uploadPopupTasks.isNotEmpty()) {
        CloudUploadProgressModal(
            tasks = uiState.uploadPopupTasks,
            progressBarStyle = uiState.settings.progressBarStyle,
            onCancelTask = viewModel::cancelTransfer,
            onCancelAllActive = viewModel::cancelAllActivePopupUploads,
            onHide = viewModel::hideUploadPopup,
        )
    }

    errorDetailTransfer?.let { failedTask ->
        AlertDialog(
            onDismissRequest = { errorDetailTransfer = null },
            title = { Text("傳輸失敗詳情", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(failedTask.fileName, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text("遠端路徑：${failedTask.remotePath}", fontSize = 12.sp, color = colors.onSurfaceMuted)
                    Text(
                        text = failedTask.errorMessage.orEmpty().ifBlank { "未知錯誤" },
                        fontSize = 12.5.sp,
                        color = Color(0xFFFF453A),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { errorDetailTransfer = null }) {
                    Text("關閉")
                }
            },
        )
    }
}

@Composable
private fun CloudTopHeader(
    activeTransferCount: Int,
    totalTransferSpeedBytesPerSec: Long,
    viewMode: ContentViewMode,
    onCycleViewMode: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            Text(
                text = "雲端空間",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = colors.onBackground,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (activeTransferCount > 0) {
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = colors.glassSurface,
                    border = BorderStroke(0.5.dp, colors.glassBorder),
                ) {
                    Text(
                        text = if (totalTransferSpeedBytesPerSec > 0L) {
                            "同步中 ($activeTransferCount) · ${formatTransferSpeed(totalTransferSpeedBytesPerSec)}"
                        } else {
                            "同步中 ($activeTransferCount)"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(99.dp),
                color = colors.glassSurface,
                border = BorderStroke(0.5.dp, colors.glassBorder),
                modifier = Modifier.clickable(onClick = onCycleViewMode),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = when (viewMode) {
                            ContentViewMode.COMPACT -> Icons.AutoMirrored.Rounded.ViewList
                            ContentViewMode.CARD -> Icons.Rounded.ViewAgenda
                            ContentViewMode.GRID -> Icons.Rounded.GridView
                        },
                        contentDescription = "切換檢視模式",
                        tint = colors.primary,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = when (viewMode) {
                            ContentViewMode.COMPACT -> "緊湊"
                            ContentViewMode.CARD -> "卡片"
                            ContentViewMode.GRID -> "網格"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.onBackground,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(colors.glassSurface)
                    .border(0.5.dp, colors.glassBorder, CircleShape)
                    .clickable(onClick = onRefresh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "重新整理", tint = colors.onSurfaceMuted, modifier = Modifier.size(18.dp))
            }

            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(colors.glassSurface)
                    .border(0.5.dp, colors.glassBorder, CircleShape)
                    .clickable(onClick = onOpenSettings),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Settings, contentDescription = "設定", tint = colors.onSurfaceMuted, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CloudSubHeaderActions(
    enabledRulesCount: Int,
    wifiOnly: Boolean,
    onOpenAutoArchive: () -> Unit,
    onAddMount: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val active = enabledRulesCount > 0
    val accent = if (active) Color(0xFF30D158) else colors.onSurfaceMuted
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(99.dp),
                color = colors.glassSurface,
                border = BorderStroke(0.5.dp, colors.glassBorder),
                modifier = Modifier
                    .align(Alignment.CenterVertically)
                    .clickable(onClick = onOpenAutoArchive),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(accent),
                    )
                    Text(
                        text = if (active) "自動歸檔已啟用 ($enabledRulesCount)" else "設定自動歸檔",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = accent,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (wifiOnly) {
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = colors.glassSurface,
                    border = BorderStroke(0.5.dp, colors.glassBorder),
                    modifier = Modifier.align(Alignment.CenterVertically),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = Color(0xFF30D158),
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = "僅 Wi-Fi",
                            fontSize = 11.sp,
                            maxLines = 1,
                            softWrap = false,
                            color = Color(0xFF30D158),
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(99.dp),
            color = colors.glassSurface,
            border = BorderStroke(0.5.dp, colors.glassBorder),
            modifier = Modifier.clickable(onClick = onAddMount),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp))
                Text(
                    text = "掛載雲端",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onBackground,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun EmptyMountsCard(onAddMount: () -> Unit) {
    val colors = LocalFlowBoxColors.current
    FlowBoxGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onAddMount),
        cornerRadius = 22.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "尚未掛載雲端或區網 NAS",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onBackground,
            )
            Text(
                text = "支援 Google Drive（可自訂 Client ID）、WebDAV（Alist / Nextcloud / Synology）與 SMB2/SMB3 區網掃描。",
                fontSize = 12.sp,
                color = colors.onSurfaceMuted,
            )
            Text(
                text = "+ 立即掛載遠端空間",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.primary,
            )
        }
    }
}

@Composable
private fun MountGlassCard(
    account: RemoteAccount,
    isSelected: Boolean,
    progressBarStyle: ProgressBarStyle,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val borderColor = if (isSelected) colors.primary.copy(alpha = 0.8f) else colors.glassBorder
    val icon = when (account.protocol) {
        RemoteProtocol.SMB -> Icons.Rounded.Dns
        RemoteProtocol.GOOGLE_DRIVE -> Icons.Rounded.CloudQueue
        RemoteProtocol.WEBDAV -> Icons.Rounded.CloudSync
    }
    val protocolBadge = when (account.protocol) {
        RemoteProtocol.SMB -> if (account.isConnected) "SMB 已連" else "SMB 待連"
        RemoteProtocol.GOOGLE_DRIVE -> "Google Drive"
        RemoteProtocol.WEBDAV -> if (account.useTls) "WebDAV HTTPS" else "WebDAV HTTP"
    }
    val isUnlimitedQuota = CloudPathUtils.isUnlimitedQuota(account.totalSpaceBytes, account.freeSpaceBytes)
    val total = if (isUnlimitedQuota) 0L else (account.totalSpaceBytes ?: 0L)
    val free = if (isUnlimitedQuota) 0L else (account.freeSpaceBytes ?: 0L)
    val used = if (total > 0L) (total - free).coerceAtLeast(0L) else 0L
    val usedRatio = if (total > 0L) (used.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f

    FlowBoxGlassCard(
        modifier = Modifier
            .widthIn(min = 174.dp, max = 208.dp)
            .border(if (isSelected) 1.2.dp else 0.5.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable(onClick = onSelect),
        cornerRadius = 14.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(colors.primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(14.dp))
                }
                Text(
                    text = account.displayName,
                    fontSize = 13.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onEdit),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Edit,
                        contentDescription = "編輯掛載",
                        tint = colors.onSurfaceMuted,
                        modifier = Modifier.size(13.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onDelete),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "移除掛載",
                        tint = colors.onSurfaceMuted,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = Color(0xFF30D158).copy(alpha = 0.14f),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    Text(
                        text = protocolBadge,
                        fontSize = 9.5.sp,
                        lineHeight = 12.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF30D158),
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = when {
                        isUnlimitedQuota -> "無上限"
                        total > 0L -> "${formatByteSize(used)}/${formatByteSize(total)}"
                        else -> "已掛載"
                    },
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isUnlimitedQuota) Color(0xFF30D158) else colors.onSurfaceMuted,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            if (!isUnlimitedQuota && total > 0L) {
                FlowBoxDynamicProgressBar(
                    progress = usedRatio,
                    style = progressBarStyle,
                    isActive = isSelected,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BreadcrumbAndActionsBar(
    accountName: String,
    currentPath: String,
    sortField: CloudSortField,
    sortDirection: SortDirection,
    onSelectSort: (CloudSortField, SortDirection) -> Unit,
    onResetSort: () -> Unit,
    onNavigateToPath: (String) -> Unit,
    onCreateFolder: () -> Unit,
    onUploadClick: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val segments = CloudPathUtils.pathSegments(currentPath)
    val scrollState = rememberScrollState()
    var showSortMenu by remember { mutableStateOf(false) }

    LaunchedEffect(currentPath, segments.size) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (segments.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(colors.glassSurface)
                        .border(0.5.dp, colors.glassBorder, CircleShape)
                        .clickable { onNavigateToPath(CloudPathUtils.parentRemotePath(currentPath)) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回上一層",
                        tint = colors.onBackground,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(99.dp),
                color = colors.glassSurface,
                border = BorderStroke(0.5.dp, colors.glassBorder),
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(99.dp)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(scrollState)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = colors.primary, modifier = Modifier.size(15.dp))
                    Text(
                        text = accountName,
                        fontSize = 12.sp,
                        maxLines = 1,
                        softWrap = false,
                        fontWeight = if (segments.isEmpty()) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (segments.isEmpty()) colors.onBackground else colors.onSurfaceMuted,
                        modifier = Modifier.clickable { onNavigateToPath("/") },
                    )
                    var built = ""
                    segments.forEachIndexed { index, segment ->
                        built = "$built/$segment"
                        val targetPath = built
                        val isLast = index == segments.lastIndex
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = colors.onSurfaceMuted, modifier = Modifier.size(14.dp))
                        Text(
                            text = segment,
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false,
                            fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isLast) colors.onBackground else colors.onSurfaceMuted,
                            modifier = Modifier.clickable { onNavigateToPath(targetPath) },
                        )
                    }
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box {
                val isDefaultSort = sortField == CloudSortField.NAME && sortDirection == SortDirection.ASCENDING
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = if (isDefaultSort) colors.glassSurface else colors.primary.copy(alpha = if (colors.isDark) 0.18f else 0.12f),
                    border = BorderStroke(
                        0.5.dp,
                        if (isDefaultSort) colors.glassBorder else colors.primary.copy(alpha = 0.45f),
                    ),
                    modifier = Modifier.clickable { showSortMenu = true },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.Sort,
                            contentDescription = "排序方式",
                            tint = colors.primary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "排序 · ${sortField.label}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.onBackground,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Icon(
                            imageVector = if (sortDirection == SortDirection.ASCENDING) {
                                Icons.Rounded.ArrowUpward
                            } else {
                                Icons.Rounded.ArrowDownward
                            },
                            contentDescription = sortDirection.label,
                            tint = colors.primary,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false },
                    containerColor = colors.surfaceElevated,
                ) {
                    Text(
                        text = "排序依據",
                        color = colors.onSurfaceMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                    )
                    CloudSortField.entries.forEach { field ->
                        val selected = field == sortField
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = if (selected) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.Sort,
                                    contentDescription = null,
                                    tint = if (selected) colors.primary else colors.onSurfaceMuted,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            text = {
                                Text(
                                    text = field.label,
                                    color = if (selected) colors.primary else colors.onBackground,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            onClick = {
                                showSortMenu = false
                                val nextDirection = if (selected) {
                                    if (sortDirection == SortDirection.ASCENDING) {
                                        SortDirection.DESCENDING
                                    } else {
                                        SortDirection.ASCENDING
                                    }
                                } else {
                                    sortDirection
                                }
                                onSelectSort(field, nextDirection)
                            },
                        )
                    }
                    HorizontalDivider(color = colors.glassBorder, modifier = Modifier.padding(vertical = 2.dp))
                    Text(
                        text = "排序方向",
                        color = colors.onSurfaceMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                    )
                    SortDirection.entries.forEach { dir ->
                        val selected = dir == sortDirection
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = if (dir == SortDirection.ASCENDING) {
                                        Icons.Rounded.ArrowUpward
                                    } else {
                                        Icons.Rounded.ArrowDownward
                                    },
                                    contentDescription = null,
                                    tint = if (selected) colors.primary else colors.onSurfaceMuted,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            trailingIcon = if (selected) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = colors.primary,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            } else {
                                null
                            },
                            text = {
                                Text(
                                    text = dir.label,
                                    color = if (selected) colors.primary else colors.onBackground,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            onClick = {
                                showSortMenu = false
                                onSelectSort(sortField, dir)
                            },
                        )
                    }
                    HorizontalDivider(color = colors.glassBorder, modifier = Modifier.padding(vertical = 2.dp))
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = null,
                                tint = colors.onSurfaceMuted,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        text = {
                            Text(
                                text = "重設預設排序",
                                color = colors.onBackground,
                                fontSize = 13.sp,
                            )
                        },
                        onClick = {
                            showSortMenu = false
                            onResetSort()
                        },
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(99.dp),
                color = colors.glassSurface,
                border = BorderStroke(0.5.dp, colors.glassBorder),
                modifier = Modifier.clickable(onClick = onCreateFolder),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, tint = colors.onBackground, modifier = Modifier.size(14.dp))
                    Text("新建資料夾", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = colors.onBackground, maxLines = 1, softWrap = false)
                }
            }
            Surface(
                shape = RoundedCornerShape(99.dp),
                color = colors.glassSurface,
                border = BorderStroke(0.5.dp, colors.glassBorder),
                modifier = Modifier.clickable(onClick = onUploadClick),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = null, tint = colors.primary, modifier = Modifier.size(14.dp))
                    Text("上傳本機檔案", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = colors.onBackground, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun CloudTransfersSection(
    transfers: List<CloudTransferTask>,
    progressBarStyle: ProgressBarStyle,
    onHide: () -> Unit,
    onClearCompleted: () -> Unit,
    onCancelTransfer: (String) -> Unit,
    onDeleteTransfer: (String) -> Unit,
    onShowErrorDetail: (CloudTransferTask) -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val activeCount = transfers.count {
        it.status == CloudTransferStatus.RUNNING || it.status == CloudTransferStatus.QUEUED
    }
    val totalSpeedBytesPerSec = transfers
        .filter { it.status == CloudTransferStatus.RUNNING }
        .sumOf { it.speedBytesPerSec }
    FlowBoxGlassCard(cornerRadius = 16.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "雙向傳輸佇列",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onBackground,
                        maxLines = 1,
                        softWrap = false,
                    )
                    if (activeCount > 0) {
                        val badgeText = if (totalSpeedBytesPerSec > 0L) {
                            "同步中 ($activeCount) · ${formatTransferSpeed(totalSpeedBytesPerSec)}"
                        } else {
                            "同步中 ($activeCount)"
                        }
                        Surface(
                            shape = RoundedCornerShape(99.dp),
                            color = colors.primary.copy(alpha = if (colors.isDark) 0.18f else 0.12f),
                            border = BorderStroke(0.5.dp, colors.primary.copy(alpha = 0.4f)),
                        ) {
                            Text(
                                text = badgeText,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "隱藏",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurfaceMuted,
                        modifier = Modifier.clickable(onClick = onHide),
                    )
                    Text(
                        text = "清除已完成",
                        fontSize = 11.5.sp,
                        color = colors.primary,
                        modifier = Modifier.clickable(onClick = onClearCompleted),
                    )
                }
            }

            transfers.forEach { task ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (task.direction == CloudTransferDirection.UPLOAD) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = task.fileName,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = when (task.status) {
                                CloudTransferStatus.QUEUED -> if (task.errorMessage?.contains("Wi-Fi") == true) "等待 Wi-Fi" else "排隊中"
                                CloudTransferStatus.RUNNING -> if (task.direction == CloudTransferDirection.UPLOAD) "上傳中" else "下載中"
                                CloudTransferStatus.COMPLETED -> "已完成"
                                CloudTransferStatus.FAILED -> "失敗"
                                CloudTransferStatus.CANCELLED -> "已取消"
                            },
                            fontSize = 11.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            color = if (task.status == CloudTransferStatus.FAILED) Color(0xFFFF453A) else colors.onSurfaceMuted,
                            modifier = Modifier.widthIn(max = 140.dp),
                        )
                        val isActive = task.status == CloudTransferStatus.RUNNING || task.status == CloudTransferStatus.QUEUED
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable {
                                    if (isActive) onCancelTransfer(task.id) else onDeleteTransfer(task.id)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (isActive) Icons.Rounded.Close else Icons.Rounded.DeleteOutline,
                                contentDescription = if (isActive) "取消任務" else "移除任務",
                                tint = if (isActive) Color(0xFFFF453A) else colors.onSurfaceMuted,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                    if (task.status == CloudTransferStatus.RUNNING || task.status == CloudTransferStatus.QUEUED) {
                        FlowBoxTransferProgressBarWithTelemetry(
                            progress = task.progress,
                            style = progressBarStyle,
                            isActive = task.status == CloudTransferStatus.RUNNING,
                            transferredBytes = task.transferredBytes,
                            totalBytes = task.totalBytes,
                            speedBytesPerSec = task.speedBytesPerSec,
                        )
                    }
                    if (task.errorMessage != null) {
                        Text(
                            text = task.errorMessage.orEmpty(),
                            fontSize = 11.sp,
                            color = Color(0xFFFF453A),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { onShowErrorDetail(task) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RemoteFolderRow(
    item: RemoteFileItem,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onOpen: () -> Unit,
    onLongClick: () -> Unit,
    onDownloadFolder: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    var menuExpanded by remember { mutableStateOf(false) }

    FlowBoxGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.border(1.dp, colors.primary, RoundedCornerShape(16.dp)) else Modifier,
            )
            .combinedClickable(onClick = onOpen, onLongClick = onLongClick),
        cornerRadius = 16.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (isSelectionMode) {
                Icon(
                    imageVector = if (isSelected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                    contentDescription = null,
                    tint = if (isSelected) colors.primary else colors.onSurfaceMuted,
                    modifier = Modifier.size(19.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Folder, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = item.name,
                    fontSize = 13.5.sp,
                    lineHeight = 16.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text("資料夾 · 長按可多選", fontSize = 11.sp, lineHeight = 13.sp, color = colors.onSurfaceMuted)
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(colors.glassSurface)
                    .border(0.5.dp, colors.glassBorder, CircleShape)
                    .clickable(onClick = onDownloadFolder),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Download,
                    contentDescription = "下載整個資料夾",
                    tint = colors.primary,
                    modifier = Modifier.size(16.dp),
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "更多", tint = colors.onSurfaceMuted)
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("下載整個資料夾") },
                        onClick = {
                            menuExpanded = false
                            onDownloadFolder()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("重新命名") },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("刪除", color = Color(0xFFFF453A)) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun RemoteMediaFileCard(
    item: RemoteFileItem,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onStream: () -> Unit,
    onDownload: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val isAudio = CloudPathUtils.isAudioFile(item.name, item.mimeType)
    val badgeLabel = item.name.substringAfterLast('.', "FILE").uppercase(Locale.ROOT).take(5)
    var menuExpanded by remember { mutableStateOf(false) }

    FlowBoxGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.border(1.dp, colors.primary, RoundedCornerShape(18.dp)) else Modifier,
            )
            .combinedClickable(
                onClick = {
                    if (isSelectionMode) {
                        onToggleSelect()
                    } else if (item.streamable) {
                        onStream()
                    } else {
                        onDownload()
                    }
                },
                onLongClick = onToggleSelect,
            ),
        cornerRadius = 18.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isSelectionMode) {
                Icon(
                    imageVector = if (isSelected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                    contentDescription = null,
                    tint = if (isSelected) colors.primary else colors.onSurfaceMuted,
                    modifier = Modifier.size(19.dp),
                )
            }
            // Left media thumbnail / stylized gradient badge card matching stitch_cloud-streaming.png
            Box(
                modifier = Modifier
                    .width(76.dp)
                    .height(92.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                colors.primary.copy(alpha = 0.28f),
                                colors.secondary.copy(alpha = 0.24f),
                            ),
                        ),
                    ),
            ) {
                if (item.thumbnailUrl != null) {
                    AsyncImage(
                        model = item.thumbnailUrl,
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = when {
                            isAudio -> Icons.Rounded.Headphones
                            item.streamable -> Icons.Rounded.PlayArrow
                            else -> Icons.AutoMirrored.Rounded.InsertDriveFile
                        },
                        contentDescription = null,
                        tint = colors.onBackground.copy(alpha = 0.72f),
                        modifier = Modifier
                            .size(30.dp)
                            .align(Alignment.Center),
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.58f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badgeLabel,
                        fontSize = 10.sp,
                        maxLines = 1,
                        softWrap = false,
                        fontWeight = FontWeight.Bold,
                        color = colors.primary,
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.name,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onBackground,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val subtitle = buildString {
                            append(formatByteSize(item.sizeBytes))
                            if (isAudio) {
                                append(" · 支援背景聽歌")
                            } else if (item.streamable) {
                                append(" · 支援線上串流")
                            }
                        }
                        Text(
                            text = subtitle,
                            fontSize = 12.sp,
                            color = colors.onSurfaceMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "更多", tint = colors.onSurfaceMuted, modifier = Modifier.size(18.dp))
                        }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            DropdownMenuItem(
                                text = { Text("重新命名") },
                                onClick = {
                                    menuExpanded = false
                                    onRename()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("刪除", color = Color(0xFFFF453A)) },
                                onClick = {
                                    menuExpanded = false
                                    onDelete()
                                },
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (item.streamable) {
                        Surface(
                            shape = RoundedCornerShape(99.dp),
                            color = if (isAudio) colors.glassSurface else colors.primary,
                            border = if (isAudio) BorderStroke(0.5.dp, colors.glassBorder) else null,
                            modifier = Modifier
                                .align(Alignment.CenterVertically)
                                .clickable(onClick = onStream),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = if (isAudio) Icons.Rounded.Headphones else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = if (isAudio) colors.onBackground else if (colors.isDark) Color(0xFF0B0D12) else Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = if (isAudio) "播放" else "線上串流",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    color = if (isAudio) colors.onBackground else if (colors.isDark) Color(0xFF0B0D12) else Color.White,
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(colors.glassSurface)
                            .border(0.5.dp, colors.glassBorder, CircleShape)
                            .clickable(onClick = onDownload),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.Download,
                            contentDescription = "下載到手機",
                            tint = colors.onBackground,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactRemoteFolderRow(
    item: RemoteFileItem,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onOpen: () -> Unit,
    onLongClick: () -> Unit,
    onDownloadFolder: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    var menuExpanded by remember { mutableStateOf(false) }

    FlowBoxGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.border(1.dp, colors.primary, RoundedCornerShape(12.dp)) else Modifier,
            )
            .combinedClickable(onClick = onOpen, onLongClick = onLongClick),
        cornerRadius = 12.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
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
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Folder, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp))
            }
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
                Text("資料夾", fontSize = 10.5.sp, lineHeight = 12.sp, color = colors.onSurfaceMuted)
            }
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(colors.glassSurface)
                    .border(0.5.dp, colors.glassBorder, CircleShape)
                    .clickable(onClick = onDownloadFolder),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Download, contentDescription = "下載整個資料夾", tint = colors.primary, modifier = Modifier.size(15.dp))
            }
            Box {
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "更多", tint = colors.onSurfaceMuted, modifier = Modifier.size(17.dp))
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(text = { Text("下載整個資料夾") }, onClick = { menuExpanded = false; onDownloadFolder() })
                    DropdownMenuItem(text = { Text("重新命名") }, onClick = { menuExpanded = false; onRename() })
                    DropdownMenuItem(text = { Text("刪除", color = Color(0xFFFF453A)) }, onClick = { menuExpanded = false; onDelete() })
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactRemoteFileRow(
    item: RemoteFileItem,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onStream: () -> Unit,
    onDownload: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val isAudio = CloudPathUtils.isAudioFile(item.name, item.mimeType)
    val badgeLabel = item.name.substringAfterLast('.', "FILE").uppercase(Locale.ROOT).take(4)
    var menuExpanded by remember { mutableStateOf(false) }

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
                .padding(horizontal = 10.dp, vertical = 6.dp),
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
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                if (item.thumbnailUrl != null) {
                    AsyncImage(
                        model = item.thumbnailUrl,
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = when {
                            isAudio -> Icons.Rounded.Headphones
                            item.streamable -> Icons.Rounded.PlayArrow
                            else -> Icons.AutoMirrored.Rounded.InsertDriveFile
                        },
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = item.name,
                    fontSize = 12.5.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$badgeLabel · ${formatByteSize(item.sizeBytes)}",
                    fontSize = 10.5.sp,
                    lineHeight = 12.sp,
                    color = colors.onSurfaceMuted,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (item.streamable) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(colors.primary)
                        .clickable(onClick = onStream),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isAudio) Icons.Rounded.Headphones else Icons.Rounded.PlayArrow,
                        contentDescription = "串流",
                        tint = if (colors.isDark) Color(0xFF0B0D12) else Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(colors.glassSurface)
                    .border(0.5.dp, colors.glassBorder, CircleShape)
                    .clickable(onClick = onDownload),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Download, contentDescription = "下載", tint = colors.onBackground, modifier = Modifier.size(15.dp))
            }
            Box {
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "更多", tint = colors.onSurfaceMuted, modifier = Modifier.size(16.dp))
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(text = { Text("重新命名") }, onClick = { menuExpanded = false; onRename() })
                    DropdownMenuItem(text = { Text("刪除", color = Color(0xFFFF453A)) }, onClick = { menuExpanded = false; onDelete() })
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridRemoteItemTile(
    item: RemoteFileItem,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    onOpenFolder: () -> Unit,
    onLongClick: () -> Unit,
    onStream: () -> Unit,
    onDownload: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val isAudio = !item.isDirectory && CloudPathUtils.isAudioFile(item.name, item.mimeType)
    val badgeLabel = item.name.substringAfterLast('.', "FILE").uppercase(Locale.ROOT).take(4)
    var menuExpanded by remember { mutableStateOf(false) }

    FlowBoxGlassCard(
        modifier = modifier
            .then(
                if (isSelected) Modifier.border(1.dp, colors.primary, RoundedCornerShape(16.dp)) else Modifier,
            )
            .combinedClickable(
                onClick = {
                    when {
                        item.isDirectory -> onOpenFolder()
                        item.streamable -> onStream()
                        else -> onDownload()
                    }
                },
                onLongClick = onLongClick,
            ),
        cornerRadius = 16.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                if (!item.isDirectory && item.thumbnailUrl != null) {
                    AsyncImage(
                        model = item.thumbnailUrl,
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = when {
                            item.isDirectory -> Icons.Rounded.Folder
                            isAudio -> Icons.Rounded.Headphones
                            item.streamable -> Icons.Rounded.PlayArrow
                            else -> Icons.AutoMirrored.Rounded.InsertDriveFile
                        },
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Box(modifier = Modifier.align(Alignment.TopEnd)) {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "更多", tint = colors.onSurfaceMuted, modifier = Modifier.size(16.dp))
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text(if (item.isDirectory) "下載整個資料夾" else "下載檔案") },
                            onClick = { menuExpanded = false; onDownload() },
                        )
                        DropdownMenuItem(text = { Text("重新命名") }, onClick = { menuExpanded = false; onRename() })
                        DropdownMenuItem(text = { Text("刪除", color = Color(0xFFFF453A)) }, onClick = { menuExpanded = false; onDelete() })
                    }
                }
            }

            Text(
                text = item.name,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 16.sp,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (item.isDirectory) "資料夾" else "$badgeLabel · ${formatByteSize(item.sizeBytes)}",
                    fontSize = 10.sp,
                    color = colors.onSurfaceMuted,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onDownload),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Download,
                        contentDescription = if (item.isDirectory) "下載整個資料夾" else "下載",
                        tint = colors.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

internal fun formatQuotaSummary(usedBytes: Long, totalBytes: Long): String {
    if (CloudPathUtils.isUnlimitedQuota(totalBytes)) {
        return "無容量上限"
    }
    return "${formatByteSize(usedBytes)} / ${formatByteSize(totalBytes)}"
}

internal fun formatByteSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB", "PB")
    var value = bytes.toDouble()
    var unitIdx = 0
    while (value >= 1024.0 && unitIdx < units.lastIndex) {
        value /= 1024.0
        unitIdx++
    }
    return if (unitIdx <= 1) {
        "${value.toLong()} ${units[unitIdx]}"
    } else {
        String.format(Locale.US, "%.1f %s", value, units[unitIdx])
    }
}
