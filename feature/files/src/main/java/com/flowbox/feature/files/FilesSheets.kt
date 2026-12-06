package com.flowbox.feature.files

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowbox.core.designsystem.FlowBoxDynamicProgressBar
import com.flowbox.core.designsystem.FlowBoxGlassCard
import com.flowbox.core.designsystem.LocalFlowBoxColors
import com.flowbox.core.model.LocalFileItem
import com.flowbox.core.model.MediaProcessOperation
import com.flowbox.core.model.MediaProcessProgress
import com.flowbox.core.model.ProgressBarStyle
import com.flowbox.core.model.RemoteAccount
import com.flowbox.core.model.RemoteProtocol
import java.io.File
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ZipViewerBottomSheet(
    state: ZipViewerState,
    progressBarStyle: ProgressBarStyle,
    onPasswordChange: (String) -> Unit,
    onTargetDirChange: (String) -> Unit,
    onReloadEntries: () -> Unit,
    onExtract: () -> Unit,
    onOpenExtractedDir: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.background,
        contentColor = colors.onBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Archive, contentDescription = null, tint = colors.primary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.zipItem.name,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${FileCategorizer.formatFileSize(state.zipItem.sizeBytes)} · ${state.entries.size} 個壓縮項目（已啟用 Zip Slip 安全檢查）",
                        fontSize = 12.sp,
                        color = colors.onSurfaceMuted,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "關閉", tint = colors.onSurfaceMuted)
                }
            }

            OutlinedTextField(
                value = state.targetDirPath,
                onValueChange = onTargetDirChange,
                label = { Text("解壓縮目標資料夾") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (state.isEncrypted || state.password.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = state.password,
                        onValueChange = onPasswordChange,
                        label = { Text("ZIP 密碼（選填）") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(onClick = onReloadEntries) {
                        Text("套用")
                    }
                }
            }

            if (state.errorMessage != null) {
                FlowBoxGlassCard(cornerRadius = 14.dp) {
                    Text(
                        text = state.errorMessage,
                        color = Color(0xFFF87171),
                        fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            if (state.isExtracting) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "正在安全驗證並解壓縮… ${(state.extractProgress * 100).toInt()}%",
                        fontSize = 13.sp,
                        color = colors.primary,
                    )
                    FlowBoxDynamicProgressBar(
                        progress = state.extractProgress,
                        style = progressBarStyle,
                        isActive = true,
                    )
                }
            }

            val result = state.result
            if (result != null) {
                FlowBoxGlassCard(cornerRadius = 16.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Color(0xFF4ADE80))
                            Column {
                                Text("已解壓 ${result.extractedCount} 個檔案", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(result.targetDirectory, fontSize = 11.sp, color = colors.onSurfaceMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        TextButton(onClick = { onOpenExtractedDir(result.targetDirectory) }) {
                            Text("開啟資料夾")
                        }
                    }
                }
            }

            Text("壓縮檔內容預覽", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.onSurfaceMuted)
            FlowBoxGlassCard(cornerRadius = 16.dp) {
                if (state.isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("讀取壓縮檔清單中…", color = colors.onSurfaceMuted)
                    }
                } else if (state.entries.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(100.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("此壓縮檔沒有可顯示的項目", color = colors.onSurfaceMuted)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp)
                            .padding(vertical = 6.dp),
                    ) {
                        itemsIndexed(state.entries, key = { idx, item -> "${idx}_${item.entryPath}" }) { _, entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = if (entry.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Archive,
                                    contentDescription = null,
                                    tint = if (entry.isDirectory) colors.secondary else colors.onSurfaceMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.entryPath,
                                        fontSize = 13.sp,
                                        color = colors.onBackground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (!entry.isDirectory) {
                                        Text(
                                            text = FileCategorizer.formatFileSize(entry.uncompressedSize),
                                            fontSize = 11.sp,
                                            color = colors.onSurfaceMuted,
                                        )
                                    }
                                }
                                if (entry.isEncrypted) {
                                    Icon(Icons.Rounded.Lock, contentDescription = "已加密", tint = colors.primary, modifier = Modifier.size(15.dp))
                                }
                            }
                            HorizontalDivider(color = colors.glassBorder.copy(alpha = 0.4f))
                        }
                    }
                }
            }

            Button(
                onClick = onExtract,
                enabled = !state.isLoading && !state.isExtracting,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
            ) {
                Text("安全解壓縮到此資料夾", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrimVideoBottomSheet(
    state: TrimSheetState,
    onRangeChange: (Long, Long) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val durationFloat = state.durationMs.coerceAtLeast(1000L).toFloat()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.background,
        contentColor = colors.onBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.ContentCut, contentDescription = null, tint = colors.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text("快速片段裁剪", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(state.item.name, fontSize = 13.sp, color = colors.onSurfaceMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            FlowBoxGlassCard(cornerRadius = 16.dp) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("起點 ${FileCategorizer.formatDuration(state.startMs)}", color = colors.primary, fontWeight = FontWeight.SemiBold)
                        Text("片段長度 ${FileCategorizer.formatDuration(state.endMs - state.startMs)}", color = colors.onSurfaceMuted, fontSize = 12.sp)
                        Text("終點 ${FileCategorizer.formatDuration(state.endMs)}", color = colors.secondary, fontWeight = FontWeight.SemiBold)
                    }
                    RangeSlider(
                        value = state.startMs.toFloat()..state.endMs.toFloat(),
                        onValueChange = { range ->
                            onRangeChange(range.start.roundToLong(), range.endInclusive.roundToLong())
                        },
                        valueRange = 0f..durationFloat,
                        colors = SliderDefaults.colors(
                            thumbColor = colors.primary,
                            activeTrackColor = colors.primary,
                            inactiveTrackColor = colors.glassBorder,
                        ),
                    )
                    Text(
                        text = "優先使用 Media3 Keyframe Trim 優化快速輸出 MP4。",
                        fontSize = 12.sp,
                        color = colors.onSurfaceMuted,
                    )
                }
            }

            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text("開始裁剪影片", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CompressVideoBottomSheet(
    state: CompressSheetState,
    onUpdate: ((CompressSheetState) -> CompressSheetState) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.background,
        contentColor = colors.onBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.Compress, contentDescription = null, tint = colors.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text("體積壓縮分享", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "${state.item.name} · 原始 ${FileCategorizer.formatFileSize(state.item.sizeBytes)}",
                        fontSize = 13.sp,
                        color = colors.onSurfaceMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            PresetOptionCard(
                title = "720p 輕量分享（推薦）",
                subtitle = "適合 LINE / IG / 社群快速傳送，大幅縮小檔案體積",
                selected = state.selectedOperation == MediaProcessOperation.COMPRESS_SOCIAL_720P,
                onClick = { onUpdate { it.copy(selectedOperation = MediaProcessOperation.COMPRESS_SOCIAL_720P) } },
            )
            PresetOptionCard(
                title = "1080p 中畫質均衡",
                subtitle = "保留 Full HD 清晰度同時降低位元率，兼顧畫質與空間",
                selected = state.selectedOperation == MediaProcessOperation.COMPRESS_BALANCED_1080P,
                onClick = { onUpdate { it.copy(selectedOperation = MediaProcessOperation.COMPRESS_BALANCED_1080P) } },
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onUpdate { it.copy(shareAfterComplete = !it.shareAfterComplete) } }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = state.shareAfterComplete,
                    onCheckedChange = { checked -> onUpdate { it.copy(shareAfterComplete = checked) } },
                )
                Text("壓縮完成後自動開啟系統分享面板", fontSize = 14.sp)
            }

            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text("開始壓縮", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExtractAudioBottomSheet(
    state: ExtractAudioSheetState,
    onSelectOperation: (MediaProcessOperation) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.background,
        contentColor = colors.onBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.AudioFile, contentDescription = null, tint = colors.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text("提取純音訊", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("輸出將儲存至 Music/FlowBox/ 資料夾", fontSize = 13.sp, color = colors.onSurfaceMuted)
                }
            }

            PresetOptionCard(
                title = "MP3 音訊（通用相容）",
                subtitle = "使用內建 FFmpeg 轉為高音質 MP3（若環境不支援則自動轉為 M4A）",
                selected = state.selectedOperation == MediaProcessOperation.EXTRACT_MP3,
                onClick = { onSelectOperation(MediaProcessOperation.EXTRACT_MP3) },
            )
            PresetOptionCard(
                title = "M4A / AAC（原音封裝）",
                subtitle = "使用 Media3 Transformer 快速抽取音軌，高效率低耗電",
                selected = state.selectedOperation == MediaProcessOperation.EXTRACT_M4A,
                onClick = { onSelectOperation(MediaProcessOperation.EXTRACT_M4A) },
            )

            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text("開始提取音訊", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UploadToCloudBottomSheet(
    state: UploadSheetState,
    accounts: List<RemoteAccount>,
    onSelectAccount: (String) -> Unit,
    onBrowseFolder: (String) -> Unit,
    onCreateRemoteFolder: (String) -> Unit,
    onUpdate: ((UploadSheetState) -> UploadSheetState) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showManualPathInput by remember { mutableStateOf(false) }
    var showCreateRemoteFolderDialog by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.background,
        contentColor = colors.onBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.78f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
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
                    Icon(Icons.Rounded.CloudUpload, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                    Text("上傳至雲端 / NAS", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                Text("已選 ${state.paths.size} 項", fontSize = 12.sp, color = colors.primary, fontWeight = FontWeight.SemiBold)
            }

            if (accounts.isEmpty()) {
                FlowBoxGlassCard(cornerRadius = 16.dp) {
                    Text(
                        text = "尚未綁定任何 Google 雲端硬碟、WebDAV 或 SMB 帳號，請先至「雲端」分頁連線後即可一鍵上傳。",
                        fontSize = 13.sp,
                        color = colors.onSurfaceMuted,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                // Slim 1-row horizontal account selector chips so folder list owns the vertical hero space
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    accounts.forEach { account ->
                        val selected = account.id == state.selectedAccountId
                        val accIcon = when (account.protocol) {
                            RemoteProtocol.SMB -> Icons.Rounded.Dns
                            RemoteProtocol.GOOGLE_DRIVE -> Icons.Rounded.CloudQueue
                            RemoteProtocol.WEBDAV -> Icons.Rounded.CloudSync
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (selected) colors.primary.copy(alpha = 0.16f) else colors.glassSurface)
                                .border(
                                    width = if (selected) 1.dp else 0.5.dp,
                                    color = if (selected) colors.primary else colors.glassBorder,
                                    shape = RoundedCornerShape(99.dp),
                                )
                                .clickable { onSelectAccount(account.id) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = accIcon,
                                contentDescription = null,
                                tint = if (selected) colors.primary else colors.onSurfaceMuted,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = account.displayName,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) colors.primary else colors.onBackground,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                // Hero interactive remote folder picker card
                FlowBoxGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    cornerRadius = 16.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            val normalizedFolder = state.remoteFolder.ifBlank { "/" }
                            val canGoUp = normalizedFolder != "/"
                            if (canGoUp) {
                                IconButton(
                                    onClick = {
                                        val parent = normalizedFolder.trimEnd('/').substringBeforeLast('/', "")
                                        onBrowseFolder(if (parent.isEmpty()) "/" else parent)
                                    },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(Icons.Rounded.ArrowUpward, contentDescription = "上一層", tint = colors.primary, modifier = Modifier.size(16.dp))
                                }
                            }
                            ClickableBreadcrumbPath(
                                segments = remember(normalizedFolder) {
                                    buildList {
                                        add("雲端根目錄" to "/")
                                        var acc = ""
                                        normalizedFolder.trim('/').split('/').filter { it.isNotEmpty() }.forEach { part ->
                                            acc = "$acc/$part"
                                            add(part to acc)
                                        }
                                    }
                                },
                                onNavigate = onBrowseFolder,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { showCreateRemoteFolderDialog = true },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(Icons.Rounded.CreateNewFolder, contentDescription = "新增遠端資料夾", tint = colors.primary, modifier = Modifier.size(17.dp))
                            }
                            IconButton(
                                onClick = { onBrowseFolder(normalizedFolder) },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "重新整理資料夾", tint = colors.onSurfaceMuted, modifier = Modifier.size(17.dp))
                            }
                            IconButton(
                                onClick = { showManualPathInput = !showManualPathInput },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = "手動輸入路徑", tint = colors.onSurfaceMuted, modifier = Modifier.size(16.dp))
                            }
                        }

                        if (showManualPathInput) {
                            OutlinedTextField(
                                value = state.remoteFolder,
                                onValueChange = { folder -> onUpdate { it.copy(remoteFolder = folder) } },
                                label = { Text("手動輸入目標路徑") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        HorizontalDivider(color = colors.glassBorder)

                        when {
                            state.isLoadingFolders -> {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = colors.primary)
                                    Spacer(Modifier.width(8.dp))
                                    Text("正在讀取雲端資料夾...", fontSize = 12.5.sp, color = colors.onSurfaceMuted)
                                }
                            }
                            state.folderError != null -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = state.folderError,
                                        fontSize = 11.5.sp,
                                        color = Color(0xFFEF4444),
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { onBrowseFolder(state.remoteFolder) }) {
                                        Text("重試", fontSize = 12.sp)
                                    }
                                }
                            }
                            state.remoteSubFolders.isEmpty() -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "此目錄無子資料夾，將上傳至 ${state.remoteFolder}",
                                        fontSize = 12.5.sp,
                                        color = colors.onSurfaceMuted,
                                    )
                                }
                            }
                            else -> {
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    items(state.remoteSubFolders, key = { it.id }) { dir ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { onBrowseFolder(dir.remotePath) }
                                                .padding(horizontal = 8.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Icon(Icons.Rounded.Folder, contentDescription = null, tint = colors.secondary, modifier = Modifier.size(20.dp))
                                            Text(
                                                text = dir.name,
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = colors.onBackground,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Icon(Icons.Rounded.ChevronRight, contentDescription = "進入資料夾", tint = colors.onSurfaceMuted, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onUpdate { it.copy(deleteLocalAfterUpload = !it.deleteLocalAfterUpload) } },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = state.deleteLocalAfterUpload,
                        onCheckedChange = { checked -> onUpdate { it.copy(deleteLocalAfterUpload = checked) } },
                    )
                    Text("上傳校驗成功後自動刪除手機本機副本", fontSize = 12.sp)
                }
            }

            Button(
                onClick = onConfirm,
                enabled = accounts.isNotEmpty() && !state.selectedAccountId.isNullOrBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(
                    text = "上傳到此資料夾（${state.remoteFolder.ifBlank { "/" }}）",
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    if (showCreateRemoteFolderDialog) {
        TextInputDialog(
            title = "在雲端新增資料夾",
            label = "資料夾名稱",
            initialValue = "",
            confirmLabel = "建立並進入",
            onConfirm = { name ->
                showCreateRemoteFolderDialog = false
                onCreateRemoteFolder(name)
            },
            onDismiss = { showCreateRemoteFolderDialog = false },
        )
    }
}

@Composable
internal fun MediaProcessProgressDialog(
    progress: MediaProcessProgress,
    progressBarStyle: ProgressBarStyle,
    onShareFile: (String) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val opLabel = when (progress.operation) {
        MediaProcessOperation.EXTRACT_MP3 -> "提取 MP3 音訊"
        MediaProcessOperation.EXTRACT_M4A -> "提取 M4A 音訊"
        MediaProcessOperation.TRIM_LOSSLESS -> "快速裁剪片段"
        MediaProcessOperation.COMPRESS_SOCIAL_720P -> "720p 輕量壓縮"
        MediaProcessOperation.COMPRESS_BALANCED_1080P -> "1080p 均衡壓縮"
    }

    AlertDialog(
        onDismissRequest = { if (!progress.isRunning) onDismiss() },
        title = { Text(opLabel, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (progress.isRunning) {
                    Text("處理進度 ${(progress.progress * 100).toInt()}%", color = colors.primary)
                    FlowBoxDynamicProgressBar(
                        progress = progress.progress,
                        style = progressBarStyle,
                        isActive = true,
                    )
                } else if (progress.errorMessage != null) {
                    Text(progress.errorMessage ?: "處理失敗", color = Color(0xFFF87171))
                } else if (progress.outputPath != null) {
                    Text("處理完成！已儲存至：", fontWeight = FontWeight.Medium)
                    Text(progress.outputPath ?: "", fontSize = 12.sp, color = colors.onSurfaceMuted)
                }
            }
        },
        confirmButton = {
            val out = progress.outputPath
            if (!progress.isRunning && out != null) {
                Button(onClick = {
                    onShareFile(out)
                    onDismiss()
                }) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("立即分享")
                }
            }
        },
        dismissButton = {
            if (progress.isRunning) {
                TextButton(onClick = onCancel) { Text("取消") }
            } else {
                TextButton(onClick = onDismiss) { Text("關閉") }
            }
        },
    )
}

@Composable
internal fun FolderPickerDialog(
    state: FolderPickerState,
    rootStoragePath: String,
    onNavigateDir: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val title = if (state.mode == FolderPickerMode.COPY) "複製 ${state.sourcePaths.size} 個項目到..." else "移動 ${state.sourcePaths.size} 個項目到..."
    val currentFile = File(state.currentDirPath)
    val canGoUp = state.currentDirPath != rootStoragePath && currentFile.parentFile != null
    val segments = remember(state.currentDirPath, rootStoragePath) {
        buildList {
            add("內部儲存" to rootStoragePath)
            val relative = if (state.currentDirPath.startsWith(rootStoragePath)) {
                state.currentDirPath.removePrefix(rootStoragePath).trimStart('/')
            } else {
                state.currentDirPath.trimStart('/')
            }
            var acc = rootStoragePath
            if (relative.isNotEmpty()) {
                relative.split('/').filter { it.isNotEmpty() }.forEach { part ->
                    acc = "$acc/$part"
                    add(part to acc)
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (canGoUp) {
                        IconButton(
                            onClick = {
                                currentFile.parentFile?.let { onNavigateDir(it.absolutePath) }
                            },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(Icons.Rounded.ArrowUpward, contentDescription = "上一層", modifier = Modifier.size(18.dp))
                        }
                    }
                    ClickableBreadcrumbPath(
                        segments = segments,
                        onNavigate = onNavigateDir,
                        modifier = Modifier.weight(1f),
                    )
                }
                HorizontalDivider(color = colors.glassBorder)
                if (state.subDirectories.isEmpty()) {
                    Text("此資料夾內無子資料夾，可直接貼上於此處。", fontSize = 13.sp, color = colors.onSurfaceMuted)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(min = 220.dp, max = 360.dp)) {
                        items(state.subDirectories, key = { it.path }) { dir ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onNavigateDir(dir.path) }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = colors.secondary, modifier = Modifier.size(20.dp))
                                Text(dir.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text(if (state.mode == FolderPickerMode.COPY) "複製到此處" else "移動到此處")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun ClickableBreadcrumbPath(
    segments: List<Pair<String, String>>,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFlowBoxColors.current
    val scrollState = rememberScrollState()
    LaunchedEffect(segments.size) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }
    Row(
        modifier = modifier.horizontalScroll(scrollState),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        segments.forEachIndexed { index, (label, path) ->
            if (index > 0) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = colors.onSurfaceMuted,
                    modifier = Modifier.size(14.dp),
                )
            }
            val isLast = index == segments.lastIndex
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (isLast) FontWeight.Bold else FontWeight.Medium,
                color = if (isLast) colors.primary else colors.onBackground,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = !isLast) { onNavigate(path) }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
internal fun TextInputDialog(
    title: String,
    label: String,
    initialValue: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember(initialValue) { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(text) },
                enabled = text.isNotBlank(),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun PresetOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) colors.primary.copy(alpha = 0.14f) else colors.glassSurface)
            .border(
                width = if (selected) 1.dp else 0.5.dp,
                color = if (selected) colors.primary else colors.glassBorder,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = colors.onBackground)
            Text(subtitle, fontSize = 12.sp, color = colors.onSurfaceMuted)
        }
    }
}
