package com.flowbox.app

import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoDelete
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BlurOff
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.core.designsystem.FlowBoxDynamicProgressBar
import com.flowbox.core.designsystem.FlowBoxGlassCard
import com.flowbox.core.designsystem.FlowBoxGlassPillButton
import com.flowbox.core.designsystem.FlowBoxPalettes
import com.flowbox.core.designsystem.FlowBoxSectionHeader
import com.flowbox.core.designsystem.FlowBoxSegmentedControl
import com.flowbox.core.designsystem.LocalFlowBoxColors
import com.flowbox.core.designsystem.displayLabel
import com.flowbox.core.model.AppSettings
import com.flowbox.core.model.AppThemePreset
import com.flowbox.core.model.AutoArchiveRule
import com.flowbox.core.model.BrowserBookmark
import com.flowbox.core.model.ContentViewMode
import com.flowbox.core.model.DownloadSourceType
import com.flowbox.core.model.ProgressBarStyle
import com.flowbox.core.model.RemoteAccount
import com.flowbox.core.model.SchedulePolicy
import com.flowbox.core.model.SiteCookieRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    appContainer: FlowBoxAppContainer,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFlowBoxColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val settings by appContainer.repositories.settings
        .observeSettings()
        .collectAsStateWithLifecycle(initialValue = AppSettings())
    val remoteAccounts by appContainer.repositories.remoteAccounts
        .observeAccounts()
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val archiveRules by appContainer.repositories.autoArchive
        .observeRules()
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val cookies by appContainer.repositories.cookies
        .observeCookies()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val activeArchiveRule = remember(settings.defaultAutoArchiveRuleId, archiveRules) {
        archiveRules.firstOrNull { it.id == settings.defaultAutoArchiveRuleId }
            ?: archiveRules.firstOrNull()
    }
    val activeArchiveAccount = remember(activeArchiveRule, remoteAccounts) {
        activeArchiveRule?.let { rule ->
            remoteAccounts.firstOrNull { it.id == rule.targetAccountId }
        }
    }

    var isUpdatingYtDlp by remember { mutableStateOf(false) }
    var ytDlpMessage by remember { mutableStateOf<String?>(null) }
    var isProcessingBackup by remember { mutableStateOf(false) }
    var backupMessage by remember { mutableStateOf<String?>(null) }
    var showArchiveDialog by remember { mutableStateOf(false) }
    var showCookiesDialog by remember { mutableStateOf(false) }
    var showScheduleDialog by remember { mutableStateOf(false) }
    var sliderBlurDraft by remember(settings.glassBlurIntensity) {
        mutableFloatStateOf(settings.glassBlurIntensity)
    }
    var sliderThreadsDraft by remember(settings.downloadThreads) {
        mutableFloatStateOf(settings.downloadThreads.toFloat())
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        isProcessingBackup = true
        backupMessage = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val currentSettings = appContainer.repositories.settings.getSettings()
                    val currentBookmarks = appContainer.repositories.bookmarks.observeBookmarks().first()
                    val currentRules = appContainer.repositories.autoArchive.observeRules().first()
                    val currentAccounts = appContainer.repositories.remoteAccounts.observeAccounts().first()
                    val jsonPayload = SettingsBackupCodec.exportToJson(
                        settings = currentSettings,
                        bookmarks = currentBookmarks,
                        autoArchiveRules = currentRules,
                        remoteAccountsMetadata = currentAccounts,
                    )
                    writeUtf8ToUri(context, uri, jsonPayload)
                    currentBookmarks.size
                }
            }
            result.onSuccess { bookmarkCount ->
                backupMessage = "已匯出設定與 $bookmarkCount 筆書籤（不含密碼與 Token）"
            }.onFailure { err ->
                backupMessage = "匯出失敗：${err.message ?: "無法寫入檔案"}"
            }
            isProcessingBackup = false
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        isProcessingBackup = true
        backupMessage = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val rawJson = readUtf8WithLimit(context, uri)
                    val currentSettings = appContainer.repositories.settings.getSettings()
                    val parsed = SettingsBackupCodec.importFromJson(rawJson, currentSettings)
                    appContainer.repositories.settings.updateSettings { latest ->
                        parsed.settings.copy(
                            ytDlpVersion = latest.ytDlpVersion,
                            ytDlpLastUpdatedMillis = latest.ytDlpLastUpdatedMillis,
                        )
                    }
                    parsed.bookmarks.forEach { bookmark ->
                        appContainer.repositories.bookmarks.upsertBookmark(bookmark)
                    }
                    parsed.autoArchiveRules.forEach { rule ->
                        appContainer.repositories.autoArchive.upsertRule(rule)
                    }
                    parsed
                }
            }
            result.onSuccess { parsed ->
                backupMessage = "已還原設定與 ${parsed.bookmarks.size} 筆書籤"
            }.onFailure { err ->
                backupMessage = "還原失敗：${err.message ?: "備份格式無效"}"
            }
            isProcessingBackup = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        SettingsTopBar(onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            FlowBoxSectionHeader(
                title = "外觀主題與毛玻璃",
                trailingLabel = "Theme Studio",
            )

            FlowBoxGlassCard(cornerRadius = 24.dp) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ThemePresetGrid(
                        selectedPreset = settings.themePreset,
                        onSelectPreset = { preset ->
                            scope.launch {
                                appContainer.repositories.settings.updateThemePreset(preset)
                            }
                        },
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "預設版面呈現方式",
                            color = colors.onSurfaceMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        val viewModes = ContentViewMode.entries
                        FlowBoxSegmentedControl(
                            options = listOf("緊湊清單", "標準卡片", "雙欄網格"),
                            selectedIndex = viewModes.indexOf(settings.contentViewMode).coerceAtLeast(0),
                            onSelectedIndexChange = { index ->
                                val chosen = viewModes[index]
                                scope.launch {
                                    appContainer.repositories.settings.updateContentViewMode(chosen)
                                }
                            },
                            accentSelection = true,
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "動態進度條樣式",
                            color = colors.onSurfaceMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        val styleOptions = ProgressBarStyle.entries
                        FlowBoxSegmentedControl(
                            options = styleOptions.map { it.displayLabel() },
                            selectedIndex = styleOptions.indexOf(settings.progressBarStyle).coerceAtLeast(0),
                            onSelectedIndexChange = { index ->
                                val chosen = styleOptions[index]
                                scope.launch {
                                    appContainer.repositories.settings.updateProgressBarStyle(chosen)
                                }
                            },
                            accentSelection = true,
                        )
                    }

                    // Live animated preview card
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.background.copy(alpha = if (colors.isDark) 0.55f else 0.65f))
                            .border(0.5.dp, colors.glassBorder, RoundedCornerShape(16.dp))
                            .padding(14.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "即時預覽 · 4K_HDR_Demo.mp4",
                                    color = colors.onBackground,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "78.4%",
                                    color = colors.primary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            FlowBoxDynamicProgressBar(
                                progress = 0.784f,
                                style = settings.progressBarStyle,
                                isActive = true,
                            )
                        }
                    }

                    // Glass blur intensity slider
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "毛玻璃模糊強度",
                                color = colors.onSurfaceMuted,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "${(sliderBlurDraft * 100f).roundToInt()}%",
                                color = colors.primary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BlurOff,
                                contentDescription = null,
                                tint = colors.onSurfaceMuted,
                                modifier = Modifier.size(18.dp),
                            )
                            Slider(
                                value = sliderBlurDraft,
                                onValueChange = { sliderBlurDraft = it },
                                onValueChangeFinished = {
                                    scope.launch {
                                        appContainer.repositories.settings.updateGlassBlurIntensity(sliderBlurDraft)
                                    }
                                },
                                valueRange = 0f..1f,
                                colors = SliderDefaults.colors(
                                    thumbColor = colors.primary,
                                    activeTrackColor = colors.primary,
                                    inactiveTrackColor = colors.trackBackground,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = Icons.Rounded.BlurOn,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            FlowBoxSectionHeader(title = "下載與網路防護")

            FlowBoxGlassCard(cornerRadius = 22.dp) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "多線程下載數（HTTP 分片）",
                                color = colors.onBackground,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${sliderThreadsDraft.roundToInt().coerceIn(1, 32)} 線程",
                                color = colors.primary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                softWrap = false,
                            )
                        }
                        val threadPresets = listOf(1, 2, 4, 8, 16, 24, 32)
                        FlowBoxSegmentedControl(
                            options = threadPresets.map { "${it}x" },
                            selectedIndex = threadPresets.indexOf(settings.downloadThreads),
                            onSelectedIndexChange = { index ->
                                val chosen = threadPresets[index]
                                sliderThreadsDraft = chosen.toFloat()
                                scope.launch {
                                    appContainer.repositories.settings.updateDownloadThreads(chosen)
                                }
                            },
                            accentSelection = true,
                        )
                        Slider(
                            value = sliderThreadsDraft,
                            onValueChange = { sliderThreadsDraft = it.roundToInt().coerceIn(1, 32).toFloat() },
                            onValueChangeFinished = {
                                val chosen = sliderThreadsDraft.roundToInt().coerceIn(1, 32)
                                scope.launch {
                                    appContainer.repositories.settings.updateDownloadThreads(chosen)
                                }
                            },
                            valueRange = 1f..32f,
                            steps = 30,
                            colors = SliderDefaults.colors(
                                thumbColor = colors.primary,
                                activeTrackColor = colors.primary,
                                inactiveTrackColor = colors.trackBackground,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "YouTube / yt-dlp 自動安全限速為 3–4 分片，避免觸發 429 風控；直連 HTTP 最高可用 32 線程。",
                            color = colors.onSurfaceMuted,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        )
                    }
                    SettingsRowDivider()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "同時下載任務數（音樂 / 影音）",
                                color = colors.onBackground,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${settings.maxConcurrentYtDownloads.coerceIn(1, 5)} 首同步",
                                color = colors.primary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                softWrap = false,
                            )
                        }
                        val concurrentPresets = listOf(1, 2, 3, 4, 5)
                        FlowBoxSegmentedControl(
                            options = concurrentPresets.map { "${it}首" },
                            selectedIndex = concurrentPresets.indexOf(settings.maxConcurrentYtDownloads.coerceIn(1, 5)).coerceAtLeast(2),
                            onSelectedIndexChange = { index ->
                                val chosen = concurrentPresets[index]
                                scope.launch {
                                    appContainer.repositories.settings.updateMaxConcurrentYtDownloads(chosen)
                                }
                            },
                            accentSelection = true,
                        )
                        Text(
                            text = "可設定 2–3 首（最高 5 首）音樂同步下載；尚在排隊的任務會顯示於「排程中」分頁。",
                            color = colors.onSurfaceMuted,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        )
                    }
                    SettingsRowDivider()
                    PlaylistLimitsControl(
                        minTracks = settings.playlistMinTracks,
                        maxTracks = settings.playlistMaxTracks,
                        onUpdate = { nextMin, nextMax ->
                            scope.launch {
                                appContainer.repositories.settings.updateSettings {
                                    it.copy(
                                        playlistMinTracks = nextMin.coerceIn(1, 10),
                                        playlistMaxTracks = nextMax.coerceIn(5, 100).coerceAtLeast(nextMin.coerceIn(1, 10)),
                                    )
                                }
                            }
                        },
                    )
                    SettingsRowDivider()
                    SettingsSwitchRow(
                        icon = Icons.Rounded.Wifi,
                        iconTint = Color(0xFF38BDF8),
                        title = "僅在 Wi-Fi 下載（防爆流量）",
                        checked = settings.wifiOnlyDownloads,
                        onCheckedChange = { checked ->
                            scope.launch {
                                appContainer.repositories.settings.updateSettings {
                                    it.copy(wifiOnlyDownloads = checked)
                                }
                            }
                        },
                    )
                    SettingsRowDivider()
                    val scheduleWindow = "${formatHour(settings.schedulePolicy.startHour)}:00–${formatHour(settings.schedulePolicy.endHour)}:00"
                    SettingsSwitchRow(
                        icon = Icons.Rounded.Bolt,
                        iconTint = Color(0xFF818CF8),
                        title = "充電+Wi-Fi 智慧排程（$scheduleWindow）",
                        subtitle = "點按列文字可調整時段與電量條件",
                        checked = settings.schedulePolicy.enabled,
                        onCheckedChange = { checked ->
                            scope.launch {
                                appContainer.repositories.settings.updateSchedulePolicy(
                                    settings.schedulePolicy.copy(enabled = checked),
                                )
                            }
                        },
                        onRowClick = { showScheduleDialog = true },
                    )
                    SettingsRowDivider()
                    SettingsSwitchRow(
                        icon = Icons.Rounded.Eco,
                        iconTint = colors.success,
                        title = "BT 下載完成自動停止做種",
                        checked = settings.autoStopSeedingOnComplete,
                        onCheckedChange = { checked ->
                            scope.launch {
                                appContainer.repositories.settings.updateSettings {
                                    it.copy(autoStopSeedingOnComplete = checked)
                                }
                            }
                        },
                    )
                    SettingsRowDivider()
                    SettingsSwitchRow(
                        icon = Icons.Rounded.ContentPaste,
                        iconTint = colors.primary,
                        title = "剪貼簿自動偵測連結",
                        checked = settings.clipboardAutoDetect,
                        onCheckedChange = { checked ->
                            scope.launch {
                                appContainer.repositories.settings.updateSettings {
                                    it.copy(clipboardAutoDetect = checked)
                                }
                            }
                        },
                    )
                }
            }

            FlowBoxSectionHeader(title = "背景播放與電量權限")

            FlowBoxGlassCard(cornerRadius = 22.dp) {
                var isIgnoringBattery by remember {
                    mutableStateOf(BackgroundKeepAliveHelper.isIgnoringBatteryOptimizations(context))
                }
                var hasNotifPerm by remember {
                    mutableStateOf(BackgroundKeepAliveHelper.hasPostNotificationPermission(context))
                }
                val settingsNotifLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    hasNotifPerm = granted
                    BackgroundKeepAliveHelper.launchBatteryOptimizationPrompt(context)
                    isIgnoringBattery = BackgroundKeepAliveHelper.isIgnoringBatteryOptimizations(context)
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsNavigationRow(
                        icon = Icons.Rounded.Bolt,
                        iconTint = if (isIgnoringBattery) colors.success else colors.primary,
                        title = "背景不受電池最佳化限制",
                        valueText = if (isIgnoringBattery) "已允許 ✓" else "點此手動確認解除",
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPerm) {
                                settingsNotifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                BackgroundKeepAliveHelper.launchBatteryOptimizationPrompt(context)
                            }
                            isIgnoringBattery = BackgroundKeepAliveHelper.isIgnoringBatteryOptimizations(context)
                        },
                    )
                }
            }

            FlowBoxSectionHeader(title = "雲端自動歸檔")

            FlowBoxGlassCard(cornerRadius = 22.dp) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    val destinationLabel = when {
                        activeArchiveAccount != null && activeArchiveRule != null ->
                            "${activeArchiveAccount.displayName} · ${activeArchiveRule.targetRemoteFolder}"
                        remoteAccounts.isEmpty() -> "尚未連結雲端/NAS"
                        else -> "未指定"
                    }
                    SettingsNavigationRow(
                        icon = Icons.Rounded.CloudUpload,
                        iconTint = Color(0xFF38BDF8),
                        title = "預設自動上傳目的地",
                        valueText = destinationLabel,
                        onClick = { showArchiveDialog = true },
                    )
                    SettingsRowDivider()
                    SettingsSwitchRow(
                        icon = Icons.Rounded.AutoDelete,
                        iconTint = colors.error,
                        title = "上傳成功後自動刪除本機檔案",
                        subtitle = if (activeArchiveRule == null) "需先指定自動上傳目的地" else null,
                        checked = activeArchiveRule?.deleteLocalAfterUpload == true,
                        onCheckedChange = { checked ->
                            if (activeArchiveRule != null) {
                                scope.launch {
                                    appContainer.repositories.autoArchive.upsertRule(
                                        activeArchiveRule.copy(deleteLocalAfterUpload = checked),
                                    )
                                }
                            } else {
                                showArchiveDialog = true
                            }
                        },
                    )
                }
            }

            FlowBoxSectionHeader(title = "核心引擎與 COOKIE")

            FlowBoxGlassCard(cornerRadius = 22.dp) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SettingsBadgeIcon(
                            icon = Icons.Rounded.Terminal,
                            tint = colors.success,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "yt-dlp 解析核心",
                                color = colors.onBackground,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(colors.success),
                                )
                                val updatedText = if (settings.ytDlpLastUpdatedMillis > 0L) {
                                    val dateStr = remember(settings.ytDlpLastUpdatedMillis) {
                                        SimpleDateFormat("MM/dd HH:mm", Locale.getDefault())
                                            .format(Date(settings.ytDlpLastUpdatedMillis))
                                    }
                                    "${settings.ytDlpVersion} · $dateStr"
                                } else {
                                    "${settings.ytDlpVersion} · 內建核心"
                                }
                                Text(
                                    text = updatedText,
                                    color = colors.success,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            AnimatedVisibility(visible = !ytDlpMessage.isNullOrBlank()) {
                                Text(
                                    text = ytDlpMessage.orEmpty(),
                                    color = colors.onSurfaceMuted,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(top = 3.dp),
                                )
                            }
                        }

                        if (isUpdatingYtDlp) {
                            CircularProgressIndicator(
                                color = colors.primary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(24.dp),
                            )
                        } else {
                            FlowBoxGlassPillButton(
                                text = "一鍵更新",
                                icon = Icons.Rounded.SystemUpdateAlt,
                                isPrimary = true,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                onClick = {
                                    isUpdatingYtDlp = true
                                    ytDlpMessage = null
                                    scope.launch {
                                        val result = appContainer.downloadEngineBridge.updateYtDlp()
                                        result.onSuccess { version ->
                                            ytDlpMessage = "核心已就緒：$version"
                                        }.onFailure { err ->
                                            ytDlpMessage = err.message ?: "更新失敗，請稍後再試"
                                        }
                                        isUpdatingYtDlp = false
                                    }
                                },
                            )
                        }
                    }

                    SettingsRowDivider()

                    SettingsSwitchRow(
                        icon = Icons.Rounded.SystemUpdateAlt,
                        iconTint = colors.primary,
                        title = "自動更新 yt-dlp 核心",
                        subtitle = "開啟 App 時背景檢查新版，解析失敗自動更新一次並重試；無網路不卡住",
                        checked = settings.autoUpdateYtDlp,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                appContainer.repositories.settings.updateSettings {
                                    it.copy(autoUpdateYtDlp = enabled)
                                }
                            }
                        },
                    )

                    SettingsRowDivider()

                    SettingsNavigationRow(
                        icon = Icons.Rounded.Cookie,
                        iconTint = Color(0xFF818CF8),
                        title = "瀏覽器登入 Cookie 管理",
                        valueText = "已連結 ${cookies.size} 個網站",
                        onClick = { showCookiesDialog = true },
                    )
                }
            }

            FlowBoxSectionHeader(
                title = "備份與還原",
                trailingLabel = "JSON",
            )

            FlowBoxGlassCard(cornerRadius = 22.dp) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsNavigationRow(
                        icon = Icons.Rounded.Backup,
                        iconTint = colors.primary,
                        title = "匯出設定備份",
                        valueText = if (isProcessingBackup) "處理中..." else "不含密碼與 Token",
                        onClick = {
                            if (!isProcessingBackup) {
                                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
                                runCatching {
                                    exportBackupLauncher.launch("flowbox_backup_$stamp.json")
                                }.onFailure { err ->
                                    backupMessage = "無法開啟儲存位置：${err.message}"
                                }
                            }
                        },
                    )
                    SettingsRowDivider()
                    SettingsNavigationRow(
                        icon = Icons.Rounded.Restore,
                        iconTint = colors.success,
                        title = "匯入還原",
                        valueText = "偏好設定與書籤",
                        onClick = {
                            if (!isProcessingBackup) {
                                runCatching {
                                    importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                }.onFailure { err ->
                                    backupMessage = "無法開啟檔案選擇器：${err.message}"
                                }
                            }
                        },
                    )
                    AnimatedVisibility(visible = !backupMessage.isNullOrBlank()) {
                        Text(
                            text = backupMessage.orEmpty(),
                            color = colors.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(start = 62.dp, end = 16.dp, bottom = 12.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(28.dp))
        }
    }

    if (showScheduleDialog) {
        SchedulePolicyDialog(
            settings = settings,
            onDismiss = { showScheduleDialog = false },
            onSave = { startHour, endHour, requireWifi, requireCharging ->
                scope.launch {
                    appContainer.repositories.settings.updateSchedulePolicy(
                        settings.schedulePolicy.copy(
                            startHour = startHour,
                            endHour = endHour,
                            requireWifi = requireWifi,
                            requireCharging = requireCharging,
                        ),
                    )
                }
                showScheduleDialog = false
            },
        )
    }

    if (showArchiveDialog) {
        AutoArchiveDestinationDialog(
            accounts = remoteAccounts,
            currentRule = activeArchiveRule,
            onDismiss = { showArchiveDialog = false },
            onSave = { accountId, folder ->
                scope.launch {
                    val ruleId = activeArchiveRule?.id ?: "default_archive_rule"
                    val account = remoteAccounts.firstOrNull { it.id == accountId }
                    val rule = AutoArchiveRule(
                        id = ruleId,
                        name = account?.displayName ?: "預設歸檔規則",
                        enabled = true,
                        targetAccountId = accountId,
                        targetRemoteFolder = folder.ifBlank { "/FlowBox" },
                        deleteLocalAfterUpload = activeArchiveRule?.deleteLocalAfterUpload ?: false,
                    )
                    appContainer.repositories.autoArchive.upsertRule(rule)
                    appContainer.repositories.settings.updateSettings {
                        it.copy(defaultAutoArchiveRuleId = rule.id)
                    }
                }
                showArchiveDialog = false
            },
            onClear = {
                scope.launch {
                    appContainer.repositories.settings.updateSettings {
                        it.copy(defaultAutoArchiveRuleId = null)
                    }
                }
                showArchiveDialog = false
            },
        )
    }

    if (showCookiesDialog) {
        CookieManagerDialog(
            cookies = cookies,
            onDeleteCookie = { domain ->
                scope.launch {
                    appContainer.repositories.cookies.deleteCookie(domain)
                }
            },
            onDismiss = { showCookiesDialog = false },
        )
    }
}

@Composable
private fun SettingsTopBar(onBack: () -> Unit) {
    val colors = LocalFlowBoxColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(99.dp))
                .clickable(onClick = onBack)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.ChevronLeft,
                contentDescription = "返回",
                tint = colors.primary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = "返回",
                color = colors.primary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        Text(
            text = "設定與外觀",
            color = colors.onBackground,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
        )

        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(colors.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Palette,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ThemePresetGrid(
    selectedPreset: AppThemePreset,
    onSelectPreset: (AppThemePreset) -> Unit,
) {
    val presets = AppThemePreset.entries
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        presets.chunked(2).forEach { rowPresets ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rowPresets.forEach { preset ->
                    ThemeSwatchCard(
                        preset = preset,
                        selected = preset == selectedPreset,
                        onClick = { onSelectPreset(preset) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemeSwatchCard(
    preset: AppThemePreset,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeColors = LocalFlowBoxColors.current
    val previewPalette = FlowBoxPalettes.forPreset(preset)
    val shape = RoundedCornerShape(18.dp)
    val borderColor = if (selected) activeColors.primary else activeColors.glassBorder
    val borderWidth = if (selected) 1.5.dp else 0.5.dp

    Column(
        modifier = modifier
            .clip(shape)
            .background(
                if (selected) {
                    activeColors.primary.copy(alpha = if (activeColors.isDark) 0.14f else 0.08f)
                } else {
                    activeColors.background.copy(alpha = if (activeColors.isDark) 0.42f else 0.55f)
                },
            )
            .border(borderWidth, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = FlowBoxPalettes.displayNameFor(preset),
                color = activeColors.onBackground,
                fontSize = 12.sp,
                lineHeight = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "已選擇",
                    tint = activeColors.primary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        // Mini glass card swatch preview using the preset's exact tokens
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(previewPalette.background)
                .border(0.5.dp, previewPalette.glassBorder, RoundedCornerShape(12.dp))
                .padding(8.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(previewPalette.surfaceElevated)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(previewPalette.primary),
                    )
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(5.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(previewPalette.onSurfaceMuted.copy(alpha = 0.35f)),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(previewPalette.trackBackground),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.72f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(previewPalette.primary, previewPalette.secondary),
                                ),
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    onRowClick: (() -> Unit)? = null,
) {
    val colors = LocalFlowBoxColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onRowClick != null) Modifier.clickable(onClick = onRowClick) else Modifier,
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsBadgeIcon(icon = icon, tint = iconTint)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = colors.onBackground,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = colors.onSurfaceMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = colors.success,
                uncheckedThumbColor = colors.onSurfaceMuted,
                uncheckedTrackColor = colors.trackBackground,
                uncheckedBorderColor = colors.glassBorder,
            ),
        )
    }
}

@Composable
private fun SettingsNavigationRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    valueText: String,
    onClick: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsBadgeIcon(icon = icon, tint = iconTint)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                color = colors.onBackground,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (valueText.isNotBlank()) {
                Text(
                    text = valueText,
                    color = colors.onSurfaceMuted,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = colors.onSurfaceMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaylistLimitsControl(
    minTracks: Int,
    maxTracks: Int,
    onUpdate: (min: Int, max: Int) -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "YouTube 合輯 / 清單安全上限",
                color = colors.onBackground,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "$minTracks–$maxTracks 首",
                color = colors.primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                softWrap = false,
            )
        }
        Text(
            text = "限制合輯最小門檻（1–10 首）與單次最高批次上限（5–100 首），防止大量連續抓取觸發封鎖。",
            color = colors.onSurfaceMuted,
            fontSize = 11.sp,
            lineHeight = 15.sp,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "最少幾首（門檻）",
                color = colors.onBackground,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StepLimitChip(
                    label = "−",
                    enabled = minTracks > 1,
                    onClick = {
                        val nextMin = (minTracks - 1).coerceIn(1, 10)
                        onUpdate(nextMin, maxTracks.coerceAtLeast(nextMin))
                    },
                )
                Text(
                    text = "$minTracks 首",
                    color = colors.onBackground,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    softWrap = false,
                )
                StepLimitChip(
                    label = "+",
                    enabled = minTracks < 10,
                    onClick = {
                        val nextMin = (minTracks + 1).coerceIn(1, 10)
                        onUpdate(nextMin, maxTracks.coerceAtLeast(nextMin))
                    },
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "單次最高上限（最多）",
                color = colors.onBackground,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StepLimitChip(
                    label = "−5",
                    enabled = maxTracks > 5,
                    onClick = {
                        val nextMax = (maxTracks - 5).coerceIn(5, 100)
                        onUpdate(minTracks.coerceAtMost(nextMax), nextMax)
                    },
                )
                Text(
                    text = "$maxTracks 首",
                    color = colors.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    softWrap = false,
                )
                StepLimitChip(
                    label = "+5",
                    enabled = maxTracks < 100,
                    onClick = {
                        val nextMax = (maxTracks + 5).coerceIn(5, 100)
                        onUpdate(minTracks.coerceAtMost(nextMax), nextMax)
                    },
                )
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(10, 25, 50, 100).forEach { preset ->
                val selected = maxTracks == preset
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(if (selected) colors.primary else colors.trackBackground)
                        .border(
                            0.5.dp,
                            if (selected) colors.primary else colors.glassBorder,
                            RoundedCornerShape(99.dp),
                        )
                        .clickable {
                            onUpdate(minTracks.coerceAtMost(preset), preset)
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "上限 $preset 首",
                        color = if (selected) {
                            if (colors.isDark) Color(0xFF07111A) else Color.White
                        } else {
                            colors.onBackground
                        },
                        fontSize = 11.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun StepLimitChip(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(colors.trackBackground.copy(alpha = if (enabled) 1f else 0.45f))
            .border(0.5.dp, colors.glassBorder, RoundedCornerShape(99.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (enabled) colors.onBackground else colors.onSurfaceMuted.copy(alpha = 0.45f),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            softWrap = false,
        )
    }
}

@Composable
private fun SettingsBadgeIcon(
    icon: ImageVector,
    tint: Color,
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun SettingsRowDivider() {
    val colors = LocalFlowBoxColors.current
    HorizontalDivider(
        modifier = Modifier.padding(start = 62.dp, end = 16.dp),
        thickness = 0.5.dp,
        color = colors.glassBorder.copy(alpha = 0.55f),
    )
}

@Composable
private fun SchedulePolicyDialog(
    settings: AppSettings,
    onDismiss: () -> Unit,
    onSave: (startHour: Int, endHour: Int, requireWifi: Boolean, requireCharging: Boolean) -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    var startHour by remember { mutableIntStateOf(settings.schedulePolicy.startHour) }
    var endHour by remember { mutableIntStateOf(settings.schedulePolicy.endHour) }
    var requireWifi by remember { mutableStateOf(settings.schedulePolicy.requireWifi) }
    var requireCharging by remember { mutableStateOf(settings.schedulePolicy.requireCharging) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        titleContentColor = colors.onBackground,
        textContentColor = colors.onBackground,
        title = { Text("智慧排程時段與條件") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "執行時段：${formatHour(startHour)}:00 – ${formatHour(endHour)}:00",
                    color = colors.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("開始時間", fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { startHour = (startHour + 23) % 24 }) { Text("-1h") }
                        Text("${formatHour(startHour)}:00", modifier = Modifier.align(Alignment.CenterVertically))
                        TextButton(onClick = { startHour = (startHour + 1) % 24 }) { Text("+1h") }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("結束時間", fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { endHour = (endHour + 23) % 24 }) { Text("-1h") }
                        Text("${formatHour(endHour)}:00", modifier = Modifier.align(Alignment.CenterVertically))
                        TextButton(onClick = { endHour = (endHour + 1) % 24 }) { Text("+1h") }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("僅在連線 Wi-Fi 時啟動", fontSize = 13.sp)
                    Switch(checked = requireWifi, onCheckedChange = { requireWifi = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("僅在充電中啟動", fontSize = 13.sp)
                    Switch(checked = requireCharging, onCheckedChange = { requireCharging = it })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(startHour, endHour, requireWifi, requireCharging) }) {
                Text("儲存", color = colors.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.onSurfaceMuted)
            }
        },
    )
}

@Composable
private fun AutoArchiveDestinationDialog(
    accounts: List<RemoteAccount>,
    currentRule: AutoArchiveRule?,
    onDismiss: () -> Unit,
    onSave: (accountId: String, folder: String) -> Unit,
    onClear: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    var selectedAccountId by remember(currentRule, accounts) {
        mutableStateOf(currentRule?.targetAccountId ?: accounts.firstOrNull()?.id.orEmpty())
    }
    var remoteFolder by remember(currentRule) {
        mutableStateOf(currentRule?.targetRemoteFolder ?: "/FlowBox")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        titleContentColor = colors.onBackground,
        textContentColor = colors.onBackground,
        title = { Text("預設自動歸檔目的地") },
        text = {
            if (accounts.isEmpty()) {
                Text(
                    text = "目前尚未設定 Google Drive、WebDAV 或 SMB 帳號，請先至「雲端」分頁新增遠端空間。",
                    color = colors.onSurfaceMuted,
                    fontSize = 13.sp,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    accounts.forEach { account ->
                        val isSelected = account.id == selectedAccountId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isSelected) colors.primary.copy(alpha = 0.14f)
                                    else colors.trackBackground,
                                )
                                .clickable { selectedAccountId = account.id }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = account.displayName,
                                    color = colors.onBackground,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = "${account.protocol.name} · ${account.hostOrEndpoint}",
                                    color = colors.onSurfaceMuted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = remoteFolder,
                        onValueChange = { remoteFolder = it },
                        label = { Text("遠端歸檔資料夾") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            if (accounts.isNotEmpty()) {
                TextButton(
                    enabled = selectedAccountId.isNotBlank(),
                    onClick = { onSave(selectedAccountId, remoteFolder) },
                ) {
                    Text("套用", color = colors.primary)
                }
            }
        },
        dismissButton = {
            Row {
                if (currentRule != null) {
                    TextButton(onClick = onClear) {
                        Text("停用歸檔", color = colors.error)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("關閉", color = colors.onSurfaceMuted)
                }
            }
        },
    )
}

@Composable
private fun CookieManagerDialog(
    cookies: List<SiteCookieRecord>,
    onDeleteCookie: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        titleContentColor = colors.onBackground,
        textContentColor = colors.onBackground,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("已連結網站 Cookie")
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "關閉", tint = colors.onSurfaceMuted)
                }
            }
        },
        text = {
            if (cookies.isEmpty()) {
                Text(
                    text = "尚未同步任何網站 Cookie。可在「瀏覽器」分頁登入網站後一鍵匯入。",
                    color = colors.onSurfaceMuted,
                    fontSize = 13.sp,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(cookies, key = { it.domain }) { record ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.trackBackground)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = record.domain,
                                    color = colors.onBackground,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${record.cookieString.length} 字元",
                                    color = colors.onSurfaceMuted,
                                    fontSize = 11.sp,
                                )
                            }
                            IconButton(onClick = { onDeleteCookie(record.domain) }) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "移除 Cookie",
                                    tint = colors.error,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成", color = colors.primary)
            }
        },
    )
}

private fun formatHour(hour: Int): String = hour.coerceIn(0, 23).toString().padStart(2, '0')

private const val MAX_BACKUP_BYTES = 2 * 1024 * 1024

private fun writeUtf8ToUri(context: Context, uri: Uri, content: String) {
    val stream = context.contentResolver.openOutputStream(uri)
        ?: error("無法寫入所選檔案")
    stream.use { output ->
        output.write(content.toByteArray(Charsets.UTF_8))
        output.flush()
    }
}

private fun readUtf8WithLimit(context: Context, uri: Uri): String {
    val stream = context.contentResolver.openInputStream(uri)
        ?: error("無法讀取所選檔案")
    return stream.use { input ->
        val buffer = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > MAX_BACKUP_BYTES) {
                error("備份檔案超過 2 MB 上限")
            }
            out.write(buffer, 0, read)
        }
        out.toString(Charsets.UTF_8.name())
    }
}

internal data class ImportedSettingsBackup(
    val settings: AppSettings,
    val bookmarks: List<BrowserBookmark>,
    val autoArchiveRules: List<AutoArchiveRule>,
)

/**
 * Lightweight JSON backup codec for non-secret settings, UI/download/player defaults,
 * browser bookmarks, and non-secret metadata. Never exports NAS passwords or OAuth tokens.
 */
internal object SettingsBackupCodec {
    private const val SCHEMA_VERSION = 1

    fun exportToJson(
        settings: AppSettings,
        bookmarks: List<BrowserBookmark>,
        autoArchiveRules: List<AutoArchiveRule>,
        remoteAccountsMetadata: List<RemoteAccount>,
        exportedAtMillis: Long = System.currentTimeMillis(),
    ): String {
        val root = JSONObject()
        root.put("schemaVersion", SCHEMA_VERSION)
        root.put("app", "FlowBox")
        root.put("exportedAtMillis", exportedAtMillis)

        val settingsJson = JSONObject().apply {
            put("themePreset", settings.themePreset.name)
            put("progressBarStyle", settings.progressBarStyle.name)
            put("glassBlurIntensity", settings.glassBlurIntensity.toDouble())
            put("wifiOnlyDownloads", settings.wifiOnlyDownloads)
            put("warnOnCellular", settings.warnOnCellular)
            put("cellularWarnThresholdMb", settings.cellularWarnThresholdMb)
            put("maxConcurrentDownloads", settings.maxConcurrentDownloads)
            put("downloadThreads", settings.downloadThreads)
            put("contentViewMode", settings.contentViewMode.name)
            put("speedLimitKbps", settings.speedLimitKbps)
            put("autoStopSeedingOnComplete", settings.autoStopSeedingOnComplete)
            put("clipboardAutoDetect", settings.clipboardAutoDetect)
            put("autoUpdateYtDlp", settings.autoUpdateYtDlp)
            put("cloudSortField", settings.cloudSortField.name)
            put("cloudSortDirection", settings.cloudSortDirection.name)
            put("defaultDownloadDirectory", settings.defaultDownloadDirectory)
            put("defaultFormatId", settings.defaultFormatId)
            put("defaultAutoArchiveRuleId", settings.defaultAutoArchiveRuleId ?: JSONObject.NULL)
            put("playlistMinTracks", settings.playlistMinTracks)
            put("playlistMaxTracks", settings.playlistMaxTracks)
            put(
                "schedulePolicy",
                JSONObject().apply {
                    put("enabled", settings.schedulePolicy.enabled)
                    put("requireWifi", settings.schedulePolicy.requireWifi)
                    put("requireCharging", settings.schedulePolicy.requireCharging)
                    put("startHour", settings.schedulePolicy.startHour)
                    put("endHour", settings.schedulePolicy.endHour)
                    put("allowMeteredOverride", settings.schedulePolicy.allowMeteredOverride)
                },
            )
        }
        root.put("settings", settingsJson)

        val bookmarksArray = JSONArray()
        bookmarks.forEach { bm ->
            bookmarksArray.put(
                JSONObject().apply {
                    put("id", bm.id)
                    put("title", bm.title)
                    put("url", bm.url)
                    put("iconLabel", bm.iconLabel)
                    put("createdAtMillis", bm.createdAtMillis)
                },
            )
        }
        root.put("bookmarks", bookmarksArray)

        val rulesArray = JSONArray()
        autoArchiveRules.forEach { rule ->
            rulesArray.put(
                JSONObject().apply {
                    put("id", rule.id)
                    put("name", rule.name)
                    put("enabled", rule.enabled)
                    put("targetAccountId", rule.targetAccountId)
                    put("targetRemoteFolder", rule.targetRemoteFolder)
                    put("deleteLocalAfterUpload", rule.deleteLocalAfterUpload)
                    put("syncToGalleryIfKept", rule.syncToGalleryIfKept)
                    put(
                        "sourceFilterTypes",
                        JSONArray().apply {
                            rule.sourceFilterTypes.forEach { put(it.name) }
                        },
                    )
                },
            )
        }
        root.put("autoArchiveRules", rulesArray)

        // Non-secret metadata summary only — explicitly excludes passwords, usernames, and OAuth tokens.
        val metadataJson = JSONObject().apply {
            put(
                "remoteConnections",
                JSONArray().apply {
                    remoteAccountsMetadata.forEach { acc ->
                        put(
                            JSONObject().apply {
                                put("id", acc.id)
                                put("displayName", acc.displayName)
                                put("protocol", acc.protocol.name)
                                put("hostOrEndpoint", acc.hostOrEndpoint)
                                put("rootPath", acc.rootPath)
                            },
                        )
                    }
                },
            )
        }
        root.put("metadata", metadataJson)
        return root.toString(2)
    }

    fun importFromJson(rawJson: String, fallback: AppSettings): ImportedSettingsBackup {
        val root = JSONObject(rawJson)
        val settingsObj = root.optJSONObject("settings") ?: error("缺少 settings 欄位")

        val scheduleObj = settingsObj.optJSONObject("schedulePolicy")
        val schedulePolicy = if (scheduleObj != null) {
            SchedulePolicy(
                enabled = scheduleObj.optBoolean("enabled", fallback.schedulePolicy.enabled),
                requireWifi = scheduleObj.optBoolean("requireWifi", fallback.schedulePolicy.requireWifi),
                requireCharging = scheduleObj.optBoolean("requireCharging", fallback.schedulePolicy.requireCharging),
                startHour = scheduleObj.optInt("startHour", fallback.schedulePolicy.startHour).coerceIn(0, 23),
                endHour = scheduleObj.optInt("endHour", fallback.schedulePolicy.endHour).coerceIn(0, 23),
                allowMeteredOverride = scheduleObj.optBoolean(
                    "allowMeteredOverride",
                    fallback.schedulePolicy.allowMeteredOverride,
                ),
            )
        } else {
            fallback.schedulePolicy
        }

        val rawDir = settingsObj.optString("defaultDownloadDirectory", fallback.defaultDownloadDirectory)
            .trim()
            .takeIf { it.isNotEmpty() && !it.contains("..") }
            ?: fallback.defaultDownloadDirectory

        val rawArchiveRuleId = settingsObj.opt("defaultAutoArchiveRuleId")
            ?.takeUnless { it == JSONObject.NULL }
            ?.toString()
            ?.takeIf { it.isNotBlank() }

        val restoredMinTracks = settingsObj
            .optInt("playlistMinTracks", fallback.playlistMinTracks)
            .coerceIn(1, 10)
        val restoredMaxTracks = settingsObj
            .optInt("playlistMaxTracks", fallback.playlistMaxTracks)
            .coerceIn(5, 100)
            .coerceAtLeast(restoredMinTracks)

        val restoredSettings = fallback.copy(
            themePreset = parseEnum(
                settingsObj.optString("themePreset"),
                fallback.themePreset,
            ),
            progressBarStyle = parseEnum(
                settingsObj.optString("progressBarStyle"),
                fallback.progressBarStyle,
            ),
            glassBlurIntensity = settingsObj
                .optDouble("glassBlurIntensity", fallback.glassBlurIntensity.toDouble())
                .toFloat()
                .coerceIn(0f, 1f),
            wifiOnlyDownloads = settingsObj.optBoolean("wifiOnlyDownloads", fallback.wifiOnlyDownloads),
            warnOnCellular = settingsObj.optBoolean("warnOnCellular", fallback.warnOnCellular),
            cellularWarnThresholdMb = settingsObj
                .optInt("cellularWarnThresholdMb", fallback.cellularWarnThresholdMb)
                .coerceIn(1, 10_000),
            maxConcurrentDownloads = settingsObj
                .optInt("maxConcurrentDownloads", fallback.maxConcurrentDownloads)
                .coerceIn(1, 10),
            downloadThreads = settingsObj
                .optInt("downloadThreads", fallback.downloadThreads)
                .coerceIn(1, 32),
            contentViewMode = parseEnum(
                settingsObj.optString("contentViewMode"),
                fallback.contentViewMode,
            ),
            speedLimitKbps = settingsObj
                .optInt("speedLimitKbps", fallback.speedLimitKbps)
                .coerceAtLeast(0),
            autoStopSeedingOnComplete = settingsObj.optBoolean(
                "autoStopSeedingOnComplete",
                fallback.autoStopSeedingOnComplete,
            ),
            clipboardAutoDetect = settingsObj.optBoolean("clipboardAutoDetect", fallback.clipboardAutoDetect),
            autoUpdateYtDlp = settingsObj.optBoolean("autoUpdateYtDlp", fallback.autoUpdateYtDlp),
            cloudSortField = parseEnum(
                settingsObj.optString("cloudSortField"),
                fallback.cloudSortField,
            ),
            cloudSortDirection = parseEnum(
                settingsObj.optString("cloudSortDirection"),
                fallback.cloudSortDirection,
            ),
            defaultDownloadDirectory = rawDir,
            defaultFormatId = settingsObj
                .optString("defaultFormatId", fallback.defaultFormatId)
                .ifBlank { fallback.defaultFormatId },
            defaultAutoArchiveRuleId = rawArchiveRuleId,
            playlistMinTracks = restoredMinTracks,
            playlistMaxTracks = restoredMaxTracks,
            schedulePolicy = schedulePolicy,
        )

        val bookmarks = mutableListOf<BrowserBookmark>()
        val bookmarksArray = root.optJSONArray("bookmarks")
        if (bookmarksArray != null) {
            for (i in 0 until bookmarksArray.length()) {
                val item = bookmarksArray.optJSONObject(i) ?: continue
                val url = item.optString("url").trim()
                if (!isSafeHttpUrl(url)) continue
                val id = item.optString("id").trim().ifBlank { "bm_${url.hashCode().toUInt()}" }
                val title = item.optString("title").trim().ifBlank { url }.take(64)
                val iconLabel = item.optString("iconLabel").trim().ifBlank { title.take(2).uppercase(Locale.ROOT) }
                val createdAt = item.optLong("createdAtMillis", System.currentTimeMillis())
                bookmarks += BrowserBookmark(
                    id = id,
                    title = title,
                    url = url,
                    iconLabel = iconLabel,
                    createdAtMillis = createdAt,
                )
            }
        }

        val rules = mutableListOf<AutoArchiveRule>()
        val rulesArray = root.optJSONArray("autoArchiveRules")
        if (rulesArray != null) {
            for (i in 0 until rulesArray.length()) {
                val item = rulesArray.optJSONObject(i) ?: continue
                val id = item.optString("id").trim()
                val targetAccountId = item.optString("targetAccountId").trim()
                val targetFolder = item.optString("targetRemoteFolder").trim().ifBlank { "/FlowBox" }
                if (id.isEmpty() || targetAccountId.isEmpty()) continue
                val filterTypes = mutableSetOf<DownloadSourceType>()
                val filterArray = item.optJSONArray("sourceFilterTypes")
                if (filterArray != null) {
                    for (j in 0 until filterArray.length()) {
                        val parsedType = runCatching {
                            DownloadSourceType.valueOf(filterArray.optString(j))
                        }.getOrNull()
                        if (parsedType != null) filterTypes += parsedType
                    }
                }
                rules += AutoArchiveRule(
                    id = id,
                    name = item.optString("name").trim().ifBlank { "歸檔規則" },
                    enabled = item.optBoolean("enabled", true),
                    targetAccountId = targetAccountId,
                    targetRemoteFolder = targetFolder,
                    deleteLocalAfterUpload = item.optBoolean("deleteLocalAfterUpload", false),
                    syncToGalleryIfKept = item.optBoolean("syncToGalleryIfKept", true),
                    sourceFilterTypes = filterTypes,
                )
            }
        }

        return ImportedSettingsBackup(
            settings = restoredSettings,
            bookmarks = bookmarks,
            autoArchiveRules = rules,
        )
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String, fallback: T): T =
        runCatching { enumValueOf<T>(raw.trim()) }.getOrElse { fallback }

    private fun isSafeHttpUrl(raw: String): Boolean {
        if (raw.isBlank() || raw.any { it == '\r' || it == '\n' || it == '\u0000' }) return false
        val uri = runCatching { URI(raw) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        return (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
    }
}
