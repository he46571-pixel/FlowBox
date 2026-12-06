package com.flowbox.feature.files

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.core.model.CloudTransferTask
import com.flowbox.core.model.ContentViewMode
import com.flowbox.core.model.DownloadStatus
import com.flowbox.core.model.FileCategory
import com.flowbox.core.model.LocalFileItem
import com.flowbox.core.model.MediaProcessOperation
import com.flowbox.core.model.MediaProcessProgress
import com.flowbox.core.model.MediaProcessRequest
import com.flowbox.core.model.PlaybackItem
import com.flowbox.core.model.ProgressBarStyle
import com.flowbox.core.model.RemoteAccount
import com.flowbox.core.model.RemoteFileItem
import com.flowbox.core.model.StorageStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class FilesBrowserMode {
    OVERVIEW,
    CATEGORY,
    DIRECTORY,
    SEARCH,
}

enum class FolderPickerMode {
    COPY,
    MOVE,
}

data class ZipViewerState(
    val zipItem: LocalFileItem,
    val entries: List<ZipEntryInfo> = emptyList(),
    val targetDirPath: String,
    val password: String = "",
    val isEncrypted: Boolean = false,
    val isLoading: Boolean = true,
    val isExtracting: Boolean = false,
    val extractProgress: Float = 0f,
    val errorMessage: String? = null,
    val result: ZipExtractionResult? = null,
)

data class TrimSheetState(
    val item: LocalFileItem,
    val durationMs: Long,
    val startMs: Long,
    val endMs: Long,
)

data class CompressSheetState(
    val item: LocalFileItem,
    val selectedOperation: MediaProcessOperation = MediaProcessOperation.COMPRESS_SOCIAL_720P,
    val shareAfterComplete: Boolean = true,
)

data class ExtractAudioSheetState(
    val item: LocalFileItem,
    val selectedOperation: MediaProcessOperation = MediaProcessOperation.EXTRACT_MP3,
)

data class UploadSheetState(
    val paths: List<String>,
    val selectedAccountId: String? = null,
    val remoteFolder: String = "/",
    val remoteSubFolders: List<RemoteFileItem> = emptyList(),
    val isLoadingFolders: Boolean = false,
    val folderError: String? = null,
    val deleteLocalAfterUpload: Boolean = false,
)

data class FolderPickerState(
    val sourcePaths: List<String>,
    val mode: FolderPickerMode,
    val currentDirPath: String,
    val subDirectories: List<LocalFileItem> = emptyList(),
)

data class FilesUiState(
    val mode: FilesBrowserMode = FilesBrowserMode.OVERVIEW,
    val activeCategory: FileCategory? = null,
    val currentDirectoryPath: String = "",
    val rootStoragePath: String = "",
    val downloadsPath: String = "",
    val searchQuery: String = "",
    val sortOption: FileSortOption = FileSortOption.DATE_DESC,
    val viewMode: ContentViewMode = ContentViewMode.COMPACT,
    val isGridView: Boolean = false,
    val isLoading: Boolean = true,
    val storageStats: StorageStats = StorageStats(totalBytes = 0L, usedBytes = 0L, freeBytes = 0L),
    val categoryCounts: Map<FileCategory, Int> = emptyMap(),
    val categoryBytes: Map<FileCategory, Long> = emptyMap(),
    val activeTransferProgress: LocalTransferProgress? = null,
    val isTransferCardHidden: Boolean = false,
    val cloudUploadPopupTasks: List<CloudTransferTask> = emptyList(),
    val isCloudUploadPopupHidden: Boolean = false,
    val trackedUploadTaskIds: Set<String> = emptySet(),
    val permissionState: StoragePermissionState = StoragePermissionState(
        hasAllFilesAccess = false,
        hasMediaStoreFallback = false,
        isAndroid11Plus = true,
    ),
    val displayedItems: List<LocalFileItem> = emptyList(),
    val selectedPaths: Set<String> = emptySet(),
    val isSelectionMode: Boolean = false,
    val activeDownloadSpeedBytesPerSec: Long = 0L,
    val wifiOnlyDownloads: Boolean = false,
    val progressBarStyle: ProgressBarStyle = ProgressBarStyle.SHIMMER_FLOW,
    val remoteAccounts: List<RemoteAccount> = emptyList(),
    val mediaProgress: MediaProcessProgress? = null,
    val lastCompletedMediaSharePending: Boolean = false,
    val zipViewerState: ZipViewerState? = null,
    val trimSheetState: TrimSheetState? = null,
    val compressSheetState: CompressSheetState? = null,
    val extractAudioSheetState: ExtractAudioSheetState? = null,
    val uploadSheetState: UploadSheetState? = null,
    val folderPickerState: FolderPickerState? = null,
    val renameTarget: LocalFileItem? = null,
    val showNewFolderDialog: Boolean = false,
    val deleteConfirmPaths: List<String>? = null,
    val statusMessage: String? = null,
)

class FilesViewModel(
    appContext: Context,
    private val appContainer: FlowBoxAppContainer,
) : ViewModel() {

    private val context = appContext.applicationContext
    private val scanner = LocalStorageScanner(context)
    private val fileOps = FileOperationsManager(context)
    private val zipExtractor = SafeZipExtractor()
    private val mediaTools = MediaLightTools(context)

    private val _uiState = MutableStateFlow(
        FilesUiState(
            currentDirectoryPath = scanner.getDownloadsPath(),
            rootStoragePath = scanner.getRootStoragePath(),
            downloadsPath = scanner.getDownloadsPath(),
            permissionState = StoragePermissionHelper.checkPermissionState(context),
        ),
    )
    val uiState: StateFlow<FilesUiState> = _uiState.asStateFlow()

    private var rawItemsCache: List<LocalFileItem> = emptyList()
    private var cachedOverviewSnapshot: StorageOverviewSnapshot? = null
    private var mediaJob: Job? = null
    private var searchJob: Job? = null
    private var directoryLoadJob: Job? = null
    private var overviewRefreshJob: Job? = null
    private var activeTransferJob: Job? = null
    private var uploadFolderJob: Job? = null

    init {
        observeAppContainer()
        refresh()
    }

    private fun observeAppContainer() {
        viewModelScope.launch {
            appContainer.repositories.settings.observeSettings().collectLatest { settings ->
                _uiState.update {
                    it.copy(
                        wifiOnlyDownloads = settings.wifiOnlyDownloads,
                        progressBarStyle = settings.progressBarStyle,
                        viewMode = settings.contentViewMode,
                        isGridView = settings.contentViewMode == ContentViewMode.GRID,
                    )
                }
            }
        }
        viewModelScope.launch {
            appContainer.repositories.downloads.observeTasks().collectLatest { tasks ->
                val totalSpeed = tasks
                    .filter { it.status == DownloadStatus.DOWNLOADING }
                    .sumOf { it.speedBytesPerSec }
                _uiState.update { it.copy(activeDownloadSpeedBytesPerSec = totalSpeed) }
            }
        }
        viewModelScope.launch {
            appContainer.repositories.remoteAccounts.observeAccounts().collectLatest { accounts ->
                _uiState.update { it.copy(remoteAccounts = accounts) }
            }
        }
        viewModelScope.launch {
            appContainer.repositories.cloudTransfers.observeTransfers().collectLatest { transfers ->
                _uiState.update { state ->
                    val tracked = state.trackedUploadTaskIds
                    if (tracked.isEmpty()) {
                        state.copy(cloudUploadPopupTasks = emptyList())
                    } else {
                        val batch = transfers.filter { it.id in tracked }
                        state.copy(cloudUploadPopupTasks = batch)
                    }
                }
            }
        }
    }

    fun refresh(forceOverview: Boolean = true) {
        val currentMode = _uiState.value.mode
        if (forceOverview || cachedOverviewSnapshot == null) {
            overviewRefreshJob?.cancel()
            overviewRefreshJob = viewModelScope.launch {
                val overview = scanner.scanOverview()
                cachedOverviewSnapshot = overview
                _uiState.update {
                    it.copy(
                        storageStats = overview.stats,
                        categoryCounts = overview.categoryCounts,
                        categoryBytes = overview.categoryBytes,
                        permissionState = overview.permissionState,
                    )
                }
                if (_uiState.value.mode == FilesBrowserMode.OVERVIEW) {
                    rawItemsCache = overview.recentFiles
                    applySortAndFilter()
                    _uiState.update { it.copy(isLoading = false) }
                }
            }
        }

        if (currentMode != FilesBrowserMode.OVERVIEW) {
            loadCurrentModeList()
        } else if (cachedOverviewSnapshot != null) {
            rawItemsCache = cachedOverviewSnapshot!!.recentFiles
            applySortAndFilter()
            _uiState.update { it.copy(isLoading = false) }
        } else {
            _uiState.update { it.copy(isLoading = true) }
        }
    }

    private fun loadCurrentModeList() {
        directoryLoadJob?.cancel()
        directoryLoadJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val stateSnapshot = _uiState.value
            val loaded = when (stateSnapshot.mode) {
                FilesBrowserMode.OVERVIEW -> cachedOverviewSnapshot?.recentFiles ?: emptyList()
                FilesBrowserMode.CATEGORY -> scanner.listByCategory(stateSnapshot.activeCategory ?: FileCategory.RECENT)
                FilesBrowserMode.DIRECTORY -> scanner.listDirectory(stateSnapshot.currentDirectoryPath)
                FilesBrowserMode.SEARCH -> {
                    val query = stateSnapshot.searchQuery
                    if (query.isBlank()) cachedOverviewSnapshot?.recentFiles ?: emptyList()
                    else scanner.searchAll(query, stateSnapshot.currentDirectoryPath)
                }
            }
            rawItemsCache = loaded
            applySortAndFilter()
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    fun onPermissionChanged() {
        val permState = StoragePermissionHelper.checkPermissionState(context)
        _uiState.update { it.copy(permissionState = permState) }
        refresh(forceOverview = true)
    }

    fun openOverview() {
        _uiState.update {
            it.copy(
                mode = FilesBrowserMode.OVERVIEW,
                activeCategory = null,
                searchQuery = "",
                isSelectionMode = false,
                selectedPaths = emptySet(),
            )
        }
        val cached = cachedOverviewSnapshot
        if (cached != null) {
            rawItemsCache = cached.recentFiles
            applySortAndFilter()
            refresh(forceOverview = true)
        } else {
            refresh(forceOverview = true)
        }
    }

    fun openCategory(category: FileCategory) {
        _uiState.update {
            it.copy(
                mode = FilesBrowserMode.CATEGORY,
                activeCategory = category,
                searchQuery = "",
                isSelectionMode = false,
                selectedPaths = emptySet(),
            )
        }
        loadCurrentModeList()
    }

    fun openDirectory(path: String) {
        _uiState.update {
            it.copy(
                mode = FilesBrowserMode.DIRECTORY,
                activeCategory = null,
                currentDirectoryPath = path,
                searchQuery = "",
                isSelectionMode = false,
                selectedPaths = emptySet(),
            )
        }
        loadCurrentModeList()
    }

    fun navigateUpDirectory(): Boolean {
        val state = _uiState.value
        if (state.mode == FilesBrowserMode.CATEGORY || state.mode == FilesBrowserMode.SEARCH) {
            openOverview()
            return true
        }
        if (state.mode == FilesBrowserMode.DIRECTORY) {
            val current = File(state.currentDirectoryPath)
            val root = File(state.rootStoragePath)
            if (current.absolutePath == root.absolutePath || current.parentFile == null) {
                openOverview()
                return true
            }
            val parent = current.parentFile ?: return false
            if (!parent.absolutePath.startsWith(root.absolutePath)) {
                openOverview()
                return true
            }
            openDirectory(parent.absolutePath)
            return true
        }
        return false
    }

    fun updateSearchQuery(query: String) {
        val current = _uiState.value
        val nextMode = when {
            query.isNotBlank() && current.mode == FilesBrowserMode.OVERVIEW -> FilesBrowserMode.SEARCH
            query.isBlank() && current.mode == FilesBrowserMode.SEARCH -> FilesBrowserMode.OVERVIEW
            else -> current.mode
        }
        _uiState.update { it.copy(searchQuery = query, mode = nextMode) }
        if (nextMode == FilesBrowserMode.SEARCH && query.isNotBlank()) {
            searchJob?.cancel()
            searchJob = viewModelScope.launch {
                rawItemsCache = scanner.searchAll(query, current.currentDirectoryPath)
                applySortAndFilter()
            }
        } else if (nextMode == FilesBrowserMode.OVERVIEW && query.isBlank()) {
            searchJob?.cancel()
            refresh()
        } else {
            applySortAndFilter()
        }
    }

    fun setSortOption(option: FileSortOption) {
        _uiState.update { it.copy(sortOption = option) }
        applySortAndFilter()
    }

    fun toggleGridView() {
        val next = when (_uiState.value.viewMode) {
            ContentViewMode.COMPACT -> ContentViewMode.CARD
            ContentViewMode.CARD -> ContentViewMode.GRID
            ContentViewMode.GRID -> ContentViewMode.COMPACT
        }
        setViewMode(next)
    }

    fun setViewMode(mode: ContentViewMode) {
        _uiState.update {
            it.copy(
                viewMode = mode,
                isGridView = mode == ContentViewMode.GRID,
            )
        }
        viewModelScope.launch {
            appContainer.repositories.settings.updateContentViewMode(mode)
        }
    }

    fun toggleSelectionMode(initialPath: String? = null) {
        val currentlyInSelection = _uiState.value.isSelectionMode
        if (currentlyInSelection && initialPath == null) {
            _uiState.update { it.copy(isSelectionMode = false, selectedPaths = emptySet()) }
        } else {
            val nextSet = if (initialPath != null) setOf(initialPath) else emptySet()
            _uiState.update { it.copy(isSelectionMode = true, selectedPaths = nextSet) }
        }
    }

    fun toggleSelectItem(path: String) {
        _uiState.update { state ->
            val next = if (path in state.selectedPaths) {
                state.selectedPaths - path
            } else {
                state.selectedPaths + path
            }
            state.copy(
                selectedPaths = next,
                isSelectionMode = next.isNotEmpty() || state.isSelectionMode,
            )
        }
    }

    fun selectAllDisplayed() {
        _uiState.update { state ->
            val all = state.displayedItems.map { it.path }.toSet()
            state.copy(isSelectionMode = true, selectedPaths = all)
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(isSelectionMode = false, selectedPaths = emptySet()) }
    }

    fun toPlaybackItem(item: LocalFileItem): PlaybackItem = fileOps.toPlaybackItem(item)

    fun sharePaths(paths: List<String>) {
        fileOps.shareFiles(paths).onFailure { err ->
            showMessage(err.message ?: "無法開啟系統分享")
        }
    }

    // Rename & New Folder & Delete
    fun showNewFolderDialog(show: Boolean) {
        _uiState.update { it.copy(showNewFolderDialog = show) }
    }

    fun createNewFolder(name: String) {
        val parent = _uiState.value.currentDirectoryPath.ifBlank { _uiState.value.downloadsPath }
        viewModelScope.launch {
            fileOps.createDirectory(parent, name).fold(
                onSuccess = {
                    _uiState.update { it.copy(showNewFolderDialog = false) }
                    showMessage("已建立資料夾：$name")
                    refresh()
                },
                onFailure = { err ->
                    showMessage(err.message ?: "建立資料夾失敗")
                },
            )
        }
    }

    fun openRenameDialog(item: LocalFileItem?) {
        _uiState.update { it.copy(renameTarget = item) }
    }

    fun renameItem(item: LocalFileItem, newName: String) {
        viewModelScope.launch {
            fileOps.renameItem(item.path, newName).fold(
                onSuccess = {
                    _uiState.update { it.copy(renameTarget = null, isSelectionMode = false, selectedPaths = emptySet()) }
                    showMessage("已重新命名為 $newName")
                    refresh()
                },
                onFailure = { err ->
                    showMessage(err.message ?: "重新命名失敗")
                },
            )
        }
    }

    fun requestDelete(paths: List<String>) {
        if (paths.isEmpty()) return
        _uiState.update { it.copy(deleteConfirmPaths = paths) }
    }

    fun dismissDeleteConfirm() {
        _uiState.update { it.copy(deleteConfirmPaths = null) }
    }

    fun confirmDelete() {
        val paths = _uiState.value.deleteConfirmPaths ?: return
        viewModelScope.launch {
            val report = fileOps.deleteItems(paths)
            _uiState.update {
                it.copy(
                    deleteConfirmPaths = null,
                    isSelectionMode = false,
                    selectedPaths = emptySet(),
                )
            }
            if (report.failedPaths.isEmpty()) {
                showMessage("已刪除 ${report.succeededCount} 個項目")
            } else {
                showMessage("已刪除 ${report.succeededCount} 個項目，${report.failedPaths.size} 個失敗")
            }
            refresh()
        }
    }

    // Copy / Move Folder Picker
    fun openFolderPicker(paths: List<String>, mode: FolderPickerMode) {
        if (paths.isEmpty()) return
        val startDir = _uiState.value.currentDirectoryPath.ifBlank { _uiState.value.downloadsPath }
        viewModelScope.launch {
            val dirs = scanner.listDirectory(startDir).filter { it.isDirectory }
            _uiState.update {
                it.copy(
                    folderPickerState = FolderPickerState(
                        sourcePaths = paths,
                        mode = mode,
                        currentDirPath = startDir,
                        subDirectories = dirs,
                    ),
                )
            }
        }
    }

    fun browseFolderPicker(dirPath: String) {
        val current = _uiState.value.folderPickerState ?: return
        viewModelScope.launch {
            val dirs = scanner.listDirectory(dirPath).filter { it.isDirectory }
            _uiState.update {
                it.copy(
                    folderPickerState = current.copy(
                        currentDirPath = dirPath,
                        subDirectories = dirs,
                    ),
                )
            }
        }
    }

    fun dismissFolderPicker() {
        _uiState.update { it.copy(folderPickerState = null) }
    }

    fun confirmCopyOrMove() {
        val picker = _uiState.value.folderPickerState ?: return
        activeTransferJob?.cancel()
        _uiState.update {
            it.copy(
                folderPickerState = null,
                isSelectionMode = false,
                selectedPaths = emptySet(),
                isTransferCardHidden = false,
                activeTransferProgress = LocalTransferProgress(
                    mode = picker.mode,
                    currentFileName = picker.sourcePaths.firstOrNull()?.let { p -> File(p).name }.orEmpty(),
                    completedItems = 0,
                    totalItems = picker.sourcePaths.size,
                    transferredBytes = 0L,
                    totalBytes = 0L,
                    speedBytesPerSec = 0L,
                ),
            )
        }
        val verb = if (picker.mode == FolderPickerMode.COPY) "複製" else "移動"
        activeTransferJob = viewModelScope.launch {
            try {
                val report = when (picker.mode) {
                    FolderPickerMode.COPY -> fileOps.copyItems(picker.sourcePaths, picker.currentDirPath) { p ->
                        _uiState.update { state -> state.copy(activeTransferProgress = p) }
                    }
                    FolderPickerMode.MOVE -> fileOps.moveItems(picker.sourcePaths, picker.currentDirPath) { p ->
                        _uiState.update { state -> state.copy(activeTransferProgress = p) }
                    }
                }
                _uiState.update { it.copy(activeTransferProgress = null) }
                if (report.failedPaths.isEmpty()) {
                    showMessage("已$verb ${report.succeededCount} 個項目")
                } else {
                    showMessage(report.errorMessage ?: "部分項目${verb}失敗")
                }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(activeTransferProgress = null) }
                showMessage("已取消${verb}作業")
            } finally {
                refresh()
            }
        }
    }

    fun setTransferCardHidden(hidden: Boolean) {
        _uiState.update { it.copy(isTransferCardHidden = hidden) }
    }

    fun cancelActiveTransfer() {
        activeTransferJob?.cancel()
        activeTransferJob = null
        _uiState.update { it.copy(activeTransferProgress = null) }
    }

    // Cloud / NAS Upload
    fun openUploadSheet(paths: List<String>) {
        if (paths.isEmpty()) return
        val defaultAccount = _uiState.value.remoteAccounts.firstOrNull()?.id
        _uiState.update {
            it.copy(
                uploadSheetState = UploadSheetState(
                    paths = paths,
                    selectedAccountId = defaultAccount,
                    remoteFolder = "/",
                ),
            )
        }
        if (defaultAccount != null) {
            browseUploadRemoteFolder("/")
        }
    }

    fun selectUploadAccount(accountId: String) {
        val current = _uiState.value.uploadSheetState ?: return
        _uiState.update {
            it.copy(
                uploadSheetState = current.copy(
                    selectedAccountId = accountId,
                    remoteFolder = "/",
                    remoteSubFolders = emptyList(),
                    folderError = null,
                ),
            )
        }
        browseUploadRemoteFolder("/")
    }

    fun browseUploadRemoteFolder(targetPath: String) {
        val current = _uiState.value.uploadSheetState ?: return
        val accountId = current.selectedAccountId ?: return
        val normalized = normalizeRemoteFolder(targetPath)
        uploadFolderJob?.cancel()
        _uiState.update {
            it.copy(
                uploadSheetState = it.uploadSheetState?.copy(
                    remoteFolder = normalized,
                    isLoadingFolders = true,
                    folderError = null,
                ),
            )
        }
        uploadFolderJob = viewModelScope.launch {
            appContainer.cloudSyncBridge.listRemoteFolders(accountId, normalized).fold(
                onSuccess = { dirs ->
                    _uiState.update { state ->
                        val active = state.uploadSheetState
                        if (active?.selectedAccountId == accountId) {
                            state.copy(
                                uploadSheetState = active.copy(
                                    remoteFolder = normalized,
                                    remoteSubFolders = dirs,
                                    isLoadingFolders = false,
                                    folderError = null,
                                ),
                            )
                        } else {
                            state
                        }
                    }
                },
                onFailure = { err ->
                    _uiState.update { state ->
                        val active = state.uploadSheetState
                        if (active?.selectedAccountId == accountId) {
                            state.copy(
                                uploadSheetState = active.copy(
                                    remoteFolder = normalized,
                                    remoteSubFolders = emptyList(),
                                    isLoadingFolders = false,
                                    folderError = err.message ?: "無法讀取遠端資料夾",
                                ),
                            )
                        } else {
                            state
                        }
                    }
                },
            )
        }
    }

    fun createUploadRemoteFolder(folderName: String) {
        val current = _uiState.value.uploadSheetState ?: return
        val accountId = current.selectedAccountId ?: return
        val trimmed = folderName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            appContainer.cloudSyncBridge.createRemoteFolder(accountId, current.remoteFolder, trimmed).fold(
                onSuccess = {
                    val base = current.remoteFolder.trimEnd('/')
                    val nextPath = if (base.isEmpty()) "/$trimmed" else "$base/$trimmed"
                    browseUploadRemoteFolder(nextPath)
                },
                onFailure = { err ->
                    showMessage(err.message ?: "建立遠端資料夾失敗")
                },
            )
        }
    }

    private fun normalizeRemoteFolder(path: String): String {
        val trimmed = path.trim().replace('\\', '/').replace(Regex("/+"), "/")
        return if (trimmed.isEmpty() || trimmed == "/") "/" else "/" + trimmed.trim('/')
    }

    fun updateUploadSheet(transform: (UploadSheetState) -> UploadSheetState) {
        val current = _uiState.value.uploadSheetState ?: return
        _uiState.update { it.copy(uploadSheetState = transform(current)) }
    }

    fun dismissUploadSheet() {
        uploadFolderJob?.cancel()
        _uiState.update { it.copy(uploadSheetState = null) }
    }

    fun hideCloudUploadPopup() {
        _uiState.update { state ->
            val hasStillActive = state.cloudUploadPopupTasks.any {
                it.status == com.flowbox.core.model.CloudTransferStatus.QUEUED ||
                    it.status == com.flowbox.core.model.CloudTransferStatus.RUNNING
            }
            if (hasStillActive) {
                state.copy(isCloudUploadPopupHidden = true)
            } else {
                state.copy(trackedUploadTaskIds = emptySet(), cloudUploadPopupTasks = emptyList(), isCloudUploadPopupHidden = false)
            }
        }
    }

    fun showCloudUploadPopup() {
        _uiState.update { it.copy(isCloudUploadPopupHidden = false) }
    }

    fun cancelCloudUploadTask(taskId: String) {
        viewModelScope.launch {
            appContainer.cloudSyncBridge.cancelTransfer(taskId)
        }
    }

    fun cancelAllActiveCloudUploads() {
        val activeIds = _uiState.value.cloudUploadPopupTasks
            .filter {
                it.status == com.flowbox.core.model.CloudTransferStatus.QUEUED ||
                    it.status == com.flowbox.core.model.CloudTransferStatus.RUNNING
            }
            .map { it.id }
        viewModelScope.launch {
            activeIds.forEach { appContainer.cloudSyncBridge.cancelTransfer(it) }
            _uiState.update {
                it.copy(
                    trackedUploadTaskIds = emptySet(),
                    cloudUploadPopupTasks = emptyList(),
                    isCloudUploadPopupHidden = false,
                )
            }
            showMessage("已取消雲端上傳")
        }
    }

    fun confirmUploadToCloud() {
        val sheet = _uiState.value.uploadSheetState ?: return
        val accountId = sheet.selectedAccountId
        if (accountId.isNullOrBlank()) {
            showMessage("請先至「雲端」分頁新增或選擇遠端空間帳號")
            return
        }
        viewModelScope.launch {
            fileOps.uploadToCloud(
                bridge = appContainer.cloudSyncBridge,
                paths = sheet.paths,
                accountId = accountId,
                remoteFolder = sheet.remoteFolder.ifBlank { "/" },
                deleteLocalAfterUpload = sheet.deleteLocalAfterUpload,
            ).fold(
                onSuccess = { taskIds ->
                    _uiState.update {
                        it.copy(
                            uploadSheetState = null,
                            isSelectionMode = false,
                            selectedPaths = emptySet(),
                            trackedUploadTaskIds = taskIds.toSet(),
                            isCloudUploadPopupHidden = false,
                        )
                    }
                },
                onFailure = { err ->
                    showMessage(err.message ?: "上傳排程失敗")
                },
            )
        }
    }

    // Safe ZIP Viewer & Extractor
    fun openZipViewer(item: LocalFileItem) {
        val zipFile = File(item.path)
        val defaultTarget = File(
            zipFile.parentFile ?: File(_uiState.value.downloadsPath),
            zipFile.nameWithoutExtension.ifBlank { "extracted" },
        ).absolutePath

        _uiState.update {
            it.copy(
                zipViewerState = ZipViewerState(
                    zipItem = item,
                    targetDirPath = defaultTarget,
                    isLoading = true,
                ),
            )
        }
        loadZipEntries()
    }

    fun updateZipPassword(password: String) {
        val state = _uiState.value.zipViewerState ?: return
        _uiState.update { it.copy(zipViewerState = state.copy(password = password)) }
    }

    fun updateZipTargetDir(targetDir: String) {
        val state = _uiState.value.zipViewerState ?: return
        _uiState.update { it.copy(zipViewerState = state.copy(targetDirPath = targetDir)) }
    }

    fun loadZipEntries() {
        val state = _uiState.value.zipViewerState ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(zipViewerState = state.copy(isLoading = true, errorMessage = null)) }
            val pwd = state.password.takeIf { it.isNotEmpty() }?.toCharArray()
            zipExtractor.listEntries(state.zipItem.path, pwd).fold(
                onSuccess = { entries ->
                    val encrypted = entries.any { it.isEncrypted }
                    _uiState.update { current ->
                        current.copy(
                            zipViewerState = current.zipViewerState?.copy(
                                entries = entries,
                                isEncrypted = encrypted,
                                isLoading = false,
                                errorMessage = null,
                            ),
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update { current ->
                        current.copy(
                            zipViewerState = current.zipViewerState?.copy(
                                isLoading = false,
                                errorMessage = err.message ?: "無法讀取 ZIP 內容",
                            ),
                        )
                    }
                },
            )
        }
    }

    fun extractZipArchive() {
        val state = _uiState.value.zipViewerState ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    zipViewerState = state.copy(
                        isExtracting = true,
                        extractProgress = 0.05f,
                        errorMessage = null,
                    ),
                )
            }
            val pwd = state.password.takeIf { it.isNotEmpty() }?.toCharArray()
            zipExtractor.extractAllSafely(
                zipPath = state.zipItem.path,
                targetDirPath = state.targetDirPath,
                password = pwd,
                onProgress = { pct ->
                    _uiState.update { current ->
                        current.copy(
                            zipViewerState = current.zipViewerState?.copy(extractProgress = pct),
                        )
                    }
                },
            ).fold(
                onSuccess = { res ->
                    _uiState.update { current ->
                        current.copy(
                            zipViewerState = current.zipViewerState?.copy(
                                isExtracting = false,
                                extractProgress = 1f,
                                result = res,
                                errorMessage = null,
                            ),
                        )
                    }
                    refresh()
                },
                onFailure = { err ->
                    _uiState.update { current ->
                        current.copy(
                            zipViewerState = current.zipViewerState?.copy(
                                isExtracting = false,
                                extractProgress = 0f,
                                errorMessage = err.message ?: "解壓縮失敗",
                            ),
                        )
                    }
                },
            )
        }
    }

    fun dismissZipViewer() {
        _uiState.update { it.copy(zipViewerState = null) }
    }

    // Media Light-Tools
    fun openExtractAudioSheet(item: LocalFileItem, defaultOp: MediaProcessOperation = MediaProcessOperation.EXTRACT_MP3) {
        _uiState.update {
            it.copy(extractAudioSheetState = ExtractAudioSheetState(item = item, selectedOperation = defaultOp))
        }
    }

    fun updateExtractAudioOperation(op: MediaProcessOperation) {
        val current = _uiState.value.extractAudioSheetState ?: return
        _uiState.update { it.copy(extractAudioSheetState = current.copy(selectedOperation = op)) }
    }

    fun dismissExtractAudioSheet() {
        _uiState.update { it.copy(extractAudioSheetState = null) }
    }

    fun startExtractAudio() {
        val sheet = _uiState.value.extractAudioSheetState ?: return
        _uiState.update { it.copy(extractAudioSheetState = null) }
        val outputPath = mediaTools.buildDefaultOutputPath(sheet.item.path, sheet.selectedOperation)
        launchMediaProcess(
            MediaProcessRequest(
                sourcePath = sheet.item.path,
                outputPath = outputPath,
                operation = sheet.selectedOperation,
            ),
            shareAfterComplete = false,
        )
    }

    fun openTrimSheet(item: LocalFileItem) {
        viewModelScope.launch {
            val probed = item.durationMillis?.takeIf { it > 0L }
                ?: mediaTools.probeMediaDurationMs(item.path)
            val safeDuration = probed.coerceAtLeast(1000L)
            _uiState.update {
                it.copy(
                    trimSheetState = TrimSheetState(
                        item = item,
                        durationMs = safeDuration,
                        startMs = 0L,
                        endMs = safeDuration,
                    ),
                )
            }
        }
    }

    fun updateTrimRange(startMs: Long, endMs: Long) {
        val current = _uiState.value.trimSheetState ?: return
        val clampedStart = startMs.coerceIn(0L, (current.durationMs - 500L).coerceAtLeast(0L))
        val clampedEnd = endMs.coerceIn(clampedStart + 500L, current.durationMs)
        _uiState.update {
            it.copy(trimSheetState = current.copy(startMs = clampedStart, endMs = clampedEnd))
        }
    }

    fun dismissTrimSheet() {
        _uiState.update { it.copy(trimSheetState = null) }
    }

    fun startTrim() {
        val sheet = _uiState.value.trimSheetState ?: return
        _uiState.update { it.copy(trimSheetState = null) }
        val outputPath = mediaTools.buildDefaultOutputPath(sheet.item.path, MediaProcessOperation.TRIM_LOSSLESS)
        launchMediaProcess(
            MediaProcessRequest(
                sourcePath = sheet.item.path,
                outputPath = outputPath,
                operation = MediaProcessOperation.TRIM_LOSSLESS,
                startMs = sheet.startMs,
                endMs = sheet.endMs,
            ),
            shareAfterComplete = false,
        )
    }

    fun openCompressSheet(item: LocalFileItem) {
        _uiState.update {
            it.copy(compressSheetState = CompressSheetState(item = item))
        }
    }

    fun updateCompressSheet(transform: (CompressSheetState) -> CompressSheetState) {
        val current = _uiState.value.compressSheetState ?: return
        _uiState.update { it.copy(compressSheetState = transform(current)) }
    }

    fun dismissCompressSheet() {
        _uiState.update { it.copy(compressSheetState = null) }
    }

    fun startCompress() {
        val sheet = _uiState.value.compressSheetState ?: return
        _uiState.update { it.copy(compressSheetState = null) }
        val outputPath = mediaTools.buildDefaultOutputPath(sheet.item.path, sheet.selectedOperation)
        launchMediaProcess(
            MediaProcessRequest(
                sourcePath = sheet.item.path,
                outputPath = outputPath,
                operation = sheet.selectedOperation,
                shareAfterComplete = sheet.shareAfterComplete,
            ),
            shareAfterComplete = sheet.shareAfterComplete,
        )
    }

    fun cancelMediaProcessing() {
        mediaJob?.cancel()
        mediaJob = null
        _uiState.update { it.copy(mediaProgress = null, lastCompletedMediaSharePending = false) }
    }

    fun dismissMediaProgress() {
        _uiState.update { it.copy(mediaProgress = null, lastCompletedMediaSharePending = false) }
    }

    private fun launchMediaProcess(
        request: MediaProcessRequest,
        shareAfterComplete: Boolean,
    ) {
        mediaJob?.cancel()
        mediaJob = viewModelScope.launch {
            mediaTools.process(request).collectLatest { progress ->
                _uiState.update {
                    it.copy(
                        mediaProgress = progress,
                        lastCompletedMediaSharePending = shareAfterComplete && !progress.isRunning && progress.outputPath != null,
                    )
                }
                if (!progress.isRunning) {
                    val out = progress.outputPath
                    if (out != null) {
                        refresh()
                        if (shareAfterComplete) {
                            fileOps.shareFiles(listOf(out))
                        }
                    }
                }
            }
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun showMessage(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    private fun applySortAndFilter() {
        val state = _uiState.value
        val filtered = if (state.mode == FilesBrowserMode.SEARCH) {
            FileCategorizer.filterFiles(rawItemsCache, query = state.searchQuery)
        } else if (state.searchQuery.isNotBlank()) {
            FileCategorizer.filterFiles(rawItemsCache, query = state.searchQuery)
        } else {
            rawItemsCache
        }
        val sorted = FileCategorizer.sortFiles(
            items = filtered,
            option = state.sortOption,
            directoriesFirst = state.mode == FilesBrowserMode.DIRECTORY,
        )
        _uiState.update { it.copy(displayedItems = sorted) }
    }

    class Factory(
        private val context: Context,
        private val appContainer: FlowBoxAppContainer,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return FilesViewModel(context.applicationContext, appContainer) as T
        }
    }
}
