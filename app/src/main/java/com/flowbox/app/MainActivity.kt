package com.flowbox.app

import android.Manifest
import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.core.content.IntentCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.flowbox.core.data.BackgroundMediaBus
import com.flowbox.core.data.GoogleOAuthCallbackBus
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.core.designsystem.FlowBoxAmbientBackground
import com.flowbox.core.designsystem.FlowBoxGlassCard
import com.flowbox.core.designsystem.FlowBoxTheme
import com.flowbox.core.designsystem.LocalFlowBoxColors
import com.flowbox.core.designsystem.LocalHazeState
import com.flowbox.core.designsystem.tabSwipeDetector
import com.flowbox.core.model.AppSettings
import com.flowbox.core.model.PlaybackItem
import com.flowbox.core.model.SniffedMediaItem
import com.flowbox.feature.browser.BrowserRoute
import com.flowbox.feature.browser.YouTubeMenuState
import com.flowbox.feature.browser.YouTubeRoute
import com.flowbox.feature.cloud.CloudRoute
import com.flowbox.feature.downloads.DownloadFormatBottomSheet
import com.flowbox.feature.downloads.DownloadsRoute
import com.flowbox.feature.files.FilesRoute
import com.flowbox.feature.player.PlayerRoute
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.URI
import java.util.Locale
import kotlin.math.roundToInt

enum class FlowBoxTab(val label: String, val icon: ImageVector) {
    YOUTUBE("YT影音", Icons.Rounded.PlayCircle),
    DOWNLOADS("下載", Icons.Rounded.Download),
    BROWSER("瀏覽器", Icons.Rounded.Public),
    FILES("檔案", Icons.Rounded.Folder),
    CLOUD("雲端", Icons.Rounded.Cloud),
}

/**
 * 左右滑切換分頁的過場動畫：from 是滑出的分頁，to 是滑入的分頁，
 * direction 為 +1 表示新頁面從右邊滑入（向左滑）、-1 表示從左邊滑入（向右滑）。
 */
private data class TabSlide(val from: FlowBoxTab, val to: FlowBoxTab, val direction: Int)

class MainActivity : ComponentActivity() {
    private val windowFocusSignal = MutableStateFlow(0)
    private val pendingExternalPlaybackItem = MutableStateFlow<PlaybackItem?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)
        enableEdgeToEdge()
        val container = (application as FlowBoxApplication).appContainer
        setContent {
            FlowBoxAppShell(
                appContainer = container,
                windowFocusSignal = windowFocusSignal.asStateFlow(),
                externalPlaybackSignal = pendingExternalPlaybackItem.asStateFlow(),
                onExternalPlaybackConsumed = { pendingExternalPlaybackItem.value = null },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        if (hasWindowFocus()) {
            windowFocusSignal.value += 1
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            windowFocusSignal.value += 1
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val data = intent.data
        if (data?.scheme == "com.flowbox.app") {
            val code = data.getQueryParameter("code")
            val error = data.getQueryParameter("error")
            val state = data.getQueryParameter("state")
            GoogleOAuthCallbackBus.publishRedirect(
                code = code,
                error = error,
                redirectUri = "com.flowbox.app:/oauth2redirect",
                state = state,
            )
            return
        }

        val streamUri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        val candidateUri = data ?: streamUri
        if (candidateUri?.scheme.equals("content", ignoreCase = true)) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    candidateUri!!,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        val displayName = candidateUri?.let { resolveDisplayName(it) }
            ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { it.isNotBlank() }
        val payload = ShareIntentParser.resolveIncomingPlaybackPayload(
            action = intent.action,
            dataUriString = data?.toString(),
            streamUriString = streamUri?.toString(),
            sharedText = intent.getStringExtra(Intent.EXTRA_TEXT),
            mimeType = intent.type,
            resolvedDisplayName = displayName,
        ) ?: return

        pendingExternalPlaybackItem.value = PlaybackItem(
            id = "ext_${System.nanoTime()}",
            title = payload.title,
            uri = payload.uri,
            sourceType = payload.sourceType,
            mimeType = payload.mimeType,
        )
    }

    private fun resolveDisplayName(uri: Uri): String? {
        if (!uri.scheme.equals("content", ignoreCase = true)) {
            return uri.lastPathSegment?.substringAfterLast('/')
        }
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else {
                        null
                    }
                }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/')
    }
}

@Composable
fun FlowBoxAppShell(
    appContainer: FlowBoxAppContainer,
    windowFocusSignal: StateFlow<Int>? = null,
    externalPlaybackSignal: StateFlow<PlaybackItem?>? = null,
    onExternalPlaybackConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val settings by appContainer.repositories.settings
        .observeSettings()
        .collectAsStateWithLifecycle(initialValue = AppSettings())
    val resolvedFocusSignal = remember(windowFocusSignal) {
        windowFocusSignal ?: MutableStateFlow(0).asStateFlow()
    }
    val windowFocusEpoch by resolvedFocusSignal.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(FlowBoxTab.DOWNLOADS) }
    // v6 懸浮選單：點開 3×3 快捷選單；膠囊可拖到任意位置（App 開著時記住位置）。
    var isFloatingMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var floatingMenuOffset by remember { mutableStateOf(Offset.Zero) }
    var floatingMenuContainerSize by remember { mutableStateOf(IntSize.Zero) }
    // 懸浮選單膠囊在主畫面內的實測位置（boundsInParent）：分類選單要從膠囊的
    // 另一側展開（膠囊在上半部往下開、在下半部往上開），位置由它決定。
    var floatingMenuCapsuleBounds by remember { mutableStateOf(Rect.Zero) }
    var quickMenuMeasuredSize by remember { mutableStateOf(IntSize.Zero) }
    // 左右滑的即時手指進度：0f..1f，跟著手指位移走；放開取消時用 150ms 淡回 0。
    // 只有手指還在滑、還沒真的換頁時才非 0，換頁成功瞬間歸 0（改由過場提示接手）。
    val shellScope = rememberCoroutineScope()
    val swipeDragProgress = remember { Animatable(0f) }
    var swipeDragTarget by remember { mutableStateOf<FlowBoxTab?>(null) }
    var swipeDragDirection by remember { mutableIntStateOf(0) }
    // 懸浮選單發給瀏覽器分頁的訊號（遞增計數）：書籤、工具、無痕模式、解析影片。
    var quickSitesSignal by remember { mutableIntStateOf(0) }
    var toolsDrawerSignal by remember { mutableIntStateOf(0) }
    var incognitoSignal by remember { mutableIntStateOf(0) }
    var videoParserSignal by remember { mutableIntStateOf(0) }
    // 左右滑切換分頁的過場動畫狀態（進行中才非 null），進度由 tabSlideProgress 驅動。
    var tabSlide by remember { mutableStateOf<TabSlide?>(null) }
    // 過場提示用的最後一個切換目標：tabSlide 在動畫跑完後會被清掉，提示的淡出動畫需要留著它。
    var lastTabSlide by remember { mutableStateOf<TabSlide?>(null) }
    val tabSlideProgress = remember { Animatable(0f) }
    var contentWidthPx by remember { mutableIntStateOf(0) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var activePlaybackItem by remember { mutableStateOf<PlaybackItem?>(null) }
    var formatSheetUrl by remember { mutableStateOf<String?>(null) }
    var formatSheetCookie by remember { mutableStateOf<String?>(null) }
    var formatSheetSniffedStreams by remember { mutableStateOf<List<SniffedMediaItem>>(emptyList()) }
    var formatSheetPageTitle by remember { mutableStateOf<String?>(null) }
    var formatSheetCustomHeaders by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var isBrowserFullscreen by rememberSaveable { mutableStateOf(false) }
    var isYouTubeCustomFullscreen by remember { mutableStateOf(false) }
    var isBrowserCustomFullscreen by remember { mutableStateOf(false) }
    var hasOpenedYouTube by rememberSaveable { mutableStateOf(false) }
    var hasOpenedBrowser by rememberSaveable { mutableStateOf(false) }
    var youtubeBackgroundPlayEnabled by rememberSaveable { mutableStateOf(true) }
    var browserBackgroundPlayEnabled by rememberSaveable { mutableStateOf(true) }
    var youtubeMenuState by remember { mutableStateOf<YouTubeMenuState?>(null) }

    fun openFormatSheet(
        url: String,
        cookieHeader: String? = null,
        sniffedStreams: List<SniffedMediaItem> = emptyList(),
        pageTitle: String? = null,
        customHeaders: Map<String, String> = emptyMap(),
    ) {
        formatSheetCookie = cookieHeader
        formatSheetSniffedStreams = sniffedStreams
        formatSheetPageTitle = pageTitle
        formatSheetCustomHeaders = customHeaders
        formatSheetUrl = url
    }

    fun dismissFormatSheet() {
        formatSheetUrl = null
        formatSheetCookie = null
        formatSheetSniffedStreams = emptyList()
        formatSheetPageTitle = null
        formatSheetCustomHeaders = emptyMap()
    }

    /**
     * 滑動切換分頁：以 320ms 的滑動過場呈現：舊頁面往反方向滑出並變暗，新頁面從邊緣滑入、
     * 帶陰影與圓角；點選手動切換分頁時不走這條路，維持原本的淡入淡出。
     * direction 為 +1 表示新頁面從右邊滑入（向左滑）、-1 表示從左邊滑入（向右滑）。
     */
    fun switchTabWithSlide(target: FlowBoxTab, direction: Int) {
        if (target == currentTab || tabSlide != null) return
        tabSlide = TabSlide(from = currentTab, to = target, direction = direction)
        currentTab = target
        isBrowserFullscreen = false
        isFloatingMenuExpanded = false
    }

    /**
     * 無限循環左右滑：順序是影音 → 下載 → 瀏覽器 → 檔案 → 雲端 → 影音。
     * v6.1 依實機手感翻轉為標準分頁器方向：向左滑是下一個分頁、向右滑是上一個分頁。
     * 下載頁向左滑到瀏覽器、向右滑到影音；瀏覽器向左滑到檔案、向右滑到下載；
     * 雲端向右滑回到影音。direction 不變：1 是新頁面從右邊滑入（向左滑）、
     * -1 是從左邊滑入（向右滑）；只有目標分頁的 +1／-1 對調。
     */
    fun switchTabBySwipeLeft() {
        val target = FlowBoxTab.entries[(currentTab.ordinal + 1) % FlowBoxTab.entries.size]
        shellScope.launch { swipeDragProgress.snapTo(0f) }
        swipeDragTarget = null
        switchTabWithSlide(target, direction = 1)
    }

    fun switchTabBySwipeRight() {
        val target = FlowBoxTab.entries[
            (currentTab.ordinal - 1 + FlowBoxTab.entries.size) % FlowBoxTab.entries.size
        ]
        shellScope.launch { swipeDragProgress.snapTo(0f) }
        swipeDragTarget = null
        switchTabWithSlide(target, direction = -1)
    }

    /**
     * 手指左右滑的即時進度回呼：手勢偵測器在手指移動時呼叫，progress 是位移／120dp
     * 門檻（0f..1f），direction 為 1 表示正往左滑（下一個分頁）、-1 表示正往右滑
     * （上一個分頁）。過場進行中不接受，避免與過場提示打架。
     */
    fun onSwipeDrag(progress: Float, direction: Int) {
        if (tabSlide != null) return
        val target = FlowBoxTab.entries[
            (currentTab.ordinal + direction + FlowBoxTab.entries.size) % FlowBoxTab.entries.size
        ]
        swipeDragTarget = if (progress > 0f) target else null
        swipeDragDirection = direction
        shellScope.launch { swipeDragProgress.snapTo(progress.coerceIn(0f, 1f)) }
    }

    /** 手指放開但沒換頁（位移不夠或頁面還能水平捲動）：提示膠囊 150ms 淡回 0。 */
    fun onSwipeDragCancelled() {
        swipeDragTarget = null
        shellScope.launch {
            swipeDragProgress.animateTo(0f, tween(durationMillis = 150, easing = FastOutSlowInEasing))
        }
    }

    /** 懸浮選單點選切換：直接切分頁，不走滑動過場。 */
    fun switchTabDirect(target: FlowBoxTab) {
        tabSlide = null
        currentTab = target
        isBrowserFullscreen = false
        isFloatingMenuExpanded = false
    }
    var pendingYouTubeTargetUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var youtubeActiveMediaTitle by remember { mutableStateOf("") }
    var browserActiveMediaTitle by remember { mutableStateOf("") }
    var pauseWebMediaEpoch by remember { mutableIntStateOf(0) }
    val backgroundStopEpoch by BackgroundMediaBus.pauseSignal.collectAsStateWithLifecycle()
    val browserPrefs = remember(context) {
        context.getSharedPreferences("flowbox_browser_prefs", Context.MODE_PRIVATE)
    }
    var showBatteryOptPrompt by rememberSaveable { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        if (!BackgroundKeepAliveHelper.isIgnoringBatteryOptimizations(context)) {
            BackgroundKeepAliveHelper.launchBatteryOptimizationPrompt(context)
        }
    }

    // 滑動切換過場：進度 0 -> 1 跑完後清除狀態，回到一般顯示。
    LaunchedEffect(tabSlide) {
        if (tabSlide == null) return@LaunchedEffect
        lastTabSlide = tabSlide
        tabSlideProgress.snapTo(0f)
        tabSlideProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        )
        tabSlide = null
    }

    LaunchedEffect(activePlaybackItem) {
        if (activePlaybackItem != null) {
            pauseWebMediaEpoch += 1
        }
    }

    // 切到設定頁或播放器時關掉懸浮選單，避免回來時選單還蓋在畫面上。
    LaunchedEffect(showSettings, activePlaybackItem) {
        if (showSettings || activePlaybackItem != null) isFloatingMenuExpanded = false
    }

    LaunchedEffect(backgroundStopEpoch) {
        if (backgroundStopEpoch > 0) {
            pauseWebMediaEpoch += 1
        }
    }

    LaunchedEffect(currentTab) {
        when (currentTab) {
            FlowBoxTab.YOUTUBE -> hasOpenedYouTube = true
            FlowBoxTab.BROWSER -> hasOpenedBrowser = true
            else -> Unit
        }
        if (currentTab == FlowBoxTab.YOUTUBE || currentTab == FlowBoxTab.BROWSER) {
            val alreadyPrompted = browserPrefs.getBoolean("battery_prompt_shown", false)
            if (!alreadyPrompted && !BackgroundKeepAliveHelper.isIgnoringBatteryOptimizations(context)) {
                showBatteryOptPrompt = true
            }
        }
    }

    val shouldKeepBackgroundAlive =
        activePlaybackItem == null &&
            ((hasOpenedYouTube && youtubeBackgroundPlayEnabled) || (hasOpenedBrowser && browserBackgroundPlayEnabled))
    val activeBackgroundTitle = when {
        currentTab == FlowBoxTab.YOUTUBE && youtubeBackgroundPlayEnabled ->
            youtubeActiveMediaTitle.ifBlank { if (browserBackgroundPlayEnabled) browserActiveMediaTitle else "" }
        currentTab == FlowBoxTab.BROWSER && browserBackgroundPlayEnabled ->
            browserActiveMediaTitle.ifBlank { if (youtubeBackgroundPlayEnabled) youtubeActiveMediaTitle else "" }
        youtubeBackgroundPlayEnabled && youtubeActiveMediaTitle.isNotBlank() -> youtubeActiveMediaTitle
        browserBackgroundPlayEnabled -> browserActiveMediaTitle
        else -> ""
    }.takeIf { it.isNotBlank() }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context, shouldKeepBackgroundAlive, activeBackgroundTitle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    val act = context as? Activity
                    if (act?.isChangingConfigurations != true && shouldKeepBackgroundAlive) {
                        BrowserBackgroundMediaService.start(context, title = activeBackgroundTitle)
                    }
                }
                Lifecycle.Event.ON_START -> {
                    BrowserBackgroundMediaService.stop(context)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    var lastSeenClipboardUrl by rememberSaveable { mutableStateOf<String?>(null) }

    val resolvedExternalPlayback = remember(externalPlaybackSignal) {
        externalPlaybackSignal ?: MutableStateFlow<PlaybackItem?>(null).asStateFlow()
    }
    val incomingExternalItem by resolvedExternalPlayback.collectAsStateWithLifecycle()
    LaunchedEffect(incomingExternalItem) {
        val item = incomingExternalItem ?: return@LaunchedEffect
        formatSheetUrl = null
        formatSheetCookie = null
        showSettings = false
        activePlaybackItem = item
        onExternalPlaybackConsumed()
    }
    var lastDismissedClipboardUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var clipboardCandidateUrl by rememberSaveable { mutableStateOf<String?>(null) }

    val ambientHazeState = remember { HazeState() }
    val dockHazeState = remember { HazeState() }
    val saveableStateHolder = rememberSaveableStateHolder()

    LaunchedEffect(
        windowFocusEpoch,
        settings.clipboardAutoDetect,
        currentTab,
        activePlaybackItem,
        showSettings,
        formatSheetUrl,
    ) {
        if (!settings.clipboardAutoDetect) {
            clipboardCandidateUrl = null
            return@LaunchedEffect
        }
        if (activePlaybackItem != null || showSettings || formatSheetUrl != null) {
            return@LaunchedEffect
        }
        val detected = detectSupportedClipboardMediaUrl(context) ?: return@LaunchedEffect
        if (detected != lastSeenClipboardUrl && detected != lastDismissedClipboardUrl) {
            lastSeenClipboardUrl = detected
            clipboardCandidateUrl = detected
        }
    }

    // 滑動切換過場的修飾詞：新頁面從邊緣滑入（帶陰影與圓角），舊頁面往反方向滑出並變暗。
    val slideProgress = if (tabSlide != null) tabSlideProgress.value else 0f
    val slideWidthPx = contentWidthPx.toFloat()
    fun tabSlideModifier(tab: FlowBoxTab): Modifier {
        val slide = tabSlide ?: return Modifier
        return when (tab) {
            slide.to -> Modifier.graphicsLayer {
                translationX = slide.direction * (1f - slideProgress) * slideWidthPx
                shadowElevation = 12.dp.toPx() * slideProgress
                clip = slideProgress < 1f
                shape = RoundedCornerShape(24.dp)
            }
            slide.from -> Modifier.graphicsLayer {
                translationX = -slide.direction * slideProgress * slideWidthPx * 0.5f
                alpha = 1f - 0.35f * slideProgress
            }
            else -> Modifier
        }
    }
    // 過場進行中，參與切換的兩個分頁都要完整顯示（不受平常的 alpha / zIndex 隱藏邏輯影響）。
    fun tabRouteModifier(tab: FlowBoxTab, isVisible: Boolean): Modifier {
        val slide = tabSlide
        val (zIndex, alpha) = if (slide != null && (slide.from == tab || slide.to == tab)) {
            (if (slide.to == tab) 2f else 1f) to 1f
        } else {
            (if (isVisible) 1f else -1f) to (if (isVisible) 1f else 0f)
        }
        return Modifier
            .fillMaxSize()
            .then(tabSlideModifier(tab))
            .zIndex(zIndex)
            .alpha(alpha)
    }

    FlowBoxTheme(
        preset = settings.themePreset,
        glassBlurIntensity = settings.glassBlurIntensity,
        hazeState = ambientHazeState,
    ) {
        val colors = LocalFlowBoxColors.current
        val view = LocalView.current
        if (!view.isInEditMode) {
            SideEffect {
                val window = (view.context as? Activity)?.window
                if (window != null) {
                    val controller = WindowCompat.getInsetsController(window, view)
                    val lightSystemIcons = !colors.isDark && activePlaybackItem == null
                    controller.isAppearanceLightStatusBars = lightSystemIcons
                    controller.isAppearanceLightNavigationBars = lightSystemIcons
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { floatingMenuContainerSize = it },
        ) {
            when {
                activePlaybackItem != null -> {
                    BackHandler { activePlaybackItem = null }
                    FlowBoxAmbientBackground(modifier = Modifier.fillMaxSize()) {
                        PlayerRoute(
                            item = activePlaybackItem!!,
                            appContainer = appContainer,
                            onBack = { activePlaybackItem = null },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                showSettings -> {
                    BackHandler { showSettings = false }
                    FlowBoxAmbientBackground(modifier = Modifier.fillMaxSize()) {
                        SettingsScreen(
                            appContainer = appContainer,
                            onBack = { showSettings = false },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                else -> {
                    val isYouTubeVisible = currentTab == FlowBoxTab.YOUTUBE
                    val isBrowserVisible = currentTab == FlowBoxTab.BROWSER
                    val isWebTabVisible = isYouTubeVisible || isBrowserVisible
                    // v6 沒有底部導覽列了：圓點膠囊與懸浮選單在五個分頁都顯示，
                    // 只有全螢幕（瀏覽器／YouTube 自訂全螢幕）時才隱藏。
                    // YouTube 分頁有自己的 48dp 功能列，圓點與選單膠囊改貼在功能列上方。
                    val hideV6Dock =
                        (isBrowserVisible && (isBrowserFullscreen || isBrowserCustomFullscreen)) ||
                            (isYouTubeVisible && isYouTubeCustomFullscreen)
                    val removeSystemBarPadding =
                        (isBrowserVisible && (isBrowserFullscreen || isBrowserCustomFullscreen))
                    val useLiveDockHaze = !isWebTabVisible
                    val effectiveDockHaze = if (useLiveDockHaze) dockHazeState else null
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (useLiveDockHaze) {
                                    Modifier.haze(state = dockHazeState)
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        FlowBoxAmbientBackground(
                            modifier = Modifier.fillMaxSize(),
                            hazeState = if (useLiveDockHaze) ambientHazeState else null,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(
                                        if (removeSystemBarPadding) {
                                            Modifier
                                        } else {
                                            Modifier
                                                .statusBarsPadding()
                                                .navigationBarsPadding()
                                        },
                                    )
                                    .onSizeChanged { contentWidthPx = it.width },
                            ) {
                                if (hasOpenedYouTube || isYouTubeVisible) {
                                    YouTubeRoute(
                                        appContainer = appContainer,
                                        onOpenFormatSheet = { url, cookieHeader ->
                                            openFormatSheet(url, cookieHeader)
                                        },
                                        onOpenFormatSheetRich = { url, cookieHeader, streams, title, headers ->
                                            openFormatSheet(url, cookieHeader, streams, title, headers)
                                        },
                                        onOpenSettings = { showSettings = true },
                                        modifier = tabRouteModifier(FlowBoxTab.YOUTUBE, isYouTubeVisible),
                                        isTabActive = isYouTubeVisible,
                                        onSwipeLeft = { switchTabBySwipeLeft() },
                                        onSwipeRight = { switchTabBySwipeRight() },
                                        onSwipeDrag = { progress, direction -> onSwipeDrag(progress, direction) },
                                        onSwipeDragCancelled = { onSwipeDragCancelled() },
                                        onSwitchFlowBoxTab = { tabIndex ->
                                            FlowBoxTab.entries.getOrNull(tabIndex)?.let { targetTab ->
                                                tabSlide = null
                                                currentTab = targetTab
                                                isBrowserFullscreen = false
                                            }
                                        },
                                        externalTargetUrl = pendingYouTubeTargetUrl,
                                        onExternalTargetConsumed = { pendingYouTubeTargetUrl = null },
                                        backgroundPlayEnabled = youtubeBackgroundPlayEnabled,
                                        onBackgroundPlayChanged = { enabled ->
                                            youtubeBackgroundPlayEnabled = enabled
                                            if (!enabled && !browserBackgroundPlayEnabled) {
                                                BrowserBackgroundMediaService.stop(context)
                                            }
                                        },
                                        pauseMediaEpoch = pauseWebMediaEpoch,
                                        onCustomFullscreenChanged = { isYouTubeCustomFullscreen = it },
                                        onActiveMediaTitleChanged = { youtubeActiveMediaTitle = it.orEmpty() },
                                        onMenuStateChanged = { youtubeMenuState = it },
                                    )
                                }

                                if (hasOpenedBrowser || isBrowserVisible) {
                                    BrowserRoute(
                                        appContainer = appContainer,
                                        onOpenFormatSheet = { url, cookieHeader ->
                                            openFormatSheet(url, cookieHeader)
                                        },
                                        onOpenFormatSheetRich = { url, cookieHeader, streams, title, headers ->
                                            openFormatSheet(url, cookieHeader, streams, title, headers)
                                        },
                                        onOpenSettings = { showSettings = true },
                                        modifier = tabRouteModifier(FlowBoxTab.BROWSER, isBrowserVisible),
                                        onSwipeLeft = { switchTabBySwipeLeft() },
                                        onSwipeRight = { switchTabBySwipeRight() },
                                        onSwipeDrag = { progress, direction -> onSwipeDrag(progress, direction) },
                                        onSwipeDragCancelled = { onSwipeDragCancelled() },
                                        openQuickSitesSignal = quickSitesSignal,
                                        openToolsDrawerSignal = toolsDrawerSignal,
                                        openIncognitoSignal = incognitoSignal,
                                        openVideoParserSignal = videoParserSignal,
                                        isFullscreen = isBrowserFullscreen,
                                        onToggleFullscreen = { isBrowserFullscreen = !isBrowserFullscreen },
                                        onOpenInYouTubeTab = { ytUrl ->
                                            pendingYouTubeTargetUrl = ytUrl
                                            isBrowserFullscreen = false
                                            currentTab = FlowBoxTab.YOUTUBE
                                        },
                                        pauseMediaEpoch = pauseWebMediaEpoch,
                                        backgroundPlayEnabled = browserBackgroundPlayEnabled,
                                        onBackgroundPlayChanged = { enabled ->
                                            browserBackgroundPlayEnabled = enabled
                                            if (!enabled && !youtubeBackgroundPlayEnabled) {
                                                BrowserBackgroundMediaService.stop(context)
                                            }
                                        },
                                        onCustomFullscreenChanged = { isBrowserCustomFullscreen = it },
                                        onActiveMediaTitleChanged = { browserActiveMediaTitle = it.orEmpty() },
                                        isTabActive = isBrowserVisible,
                                    )
                                }

                                if (!isWebTabVisible) {
                                    AnimatedContent(
                                        targetState = currentTab,
                                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                                        label = "main_tab_transition",
                                        modifier = Modifier
                                            .then(tabSlideModifier(currentTab))
                                            // 非 WebView 分頁的底部留 44dp，避開共用的頁面圓點膠囊。
                                            .padding(bottom = 44.dp)
                                            // 下載／檔案／雲端三頁的左右滑：與 WebView 上的手勢同一套門檻。
                                            // 格式表單打開、正在滑動過場時不觸發。
                                            .tabSwipeDetector(
                                                enabled = tabSlide == null && formatSheetUrl == null,
                                                onSwipeLeft = { switchTabBySwipeLeft() },
                                                onSwipeRight = { switchTabBySwipeRight() },
                                                onDragProgress = { progress, direction ->
                                                    onSwipeDrag(progress, direction)
                                                },
                                                onDragCancelled = { onSwipeDragCancelled() },
                                            ),
                                    ) { tab ->
                                        saveableStateHolder.SaveableStateProvider(key = tab) {
                                            when (tab) {
                                                FlowBoxTab.YOUTUBE -> Unit
                                                FlowBoxTab.DOWNLOADS -> DownloadsRoute(
                                                    appContainer = appContainer,
                                                    onOpenPlayer = { activePlaybackItem = it },
                                                    onOpenFormatSheet = { url ->
                                                        openFormatSheet(url)
                                                    },
                                                    onOpenSettings = { showSettings = true },
                                                )

                                                FlowBoxTab.BROWSER -> Unit

                                                FlowBoxTab.FILES -> FilesRoute(
                                                    appContainer = appContainer,
                                                    onOpenPlayer = { activePlaybackItem = it },
                                                    onOpenSettings = { showSettings = true },
                                                    onOpenCloudTab = { currentTab = FlowBoxTab.CLOUD },
                                                    onOpenDownloadsTab = { currentTab = FlowBoxTab.DOWNLOADS },
                                                )

                                                FlowBoxTab.CLOUD -> CloudRoute(
                                                    appContainer = appContainer,
                                                    onOpenPlayer = { activePlaybackItem = it },
                                                    onOpenSettings = { showSettings = true },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (!hideV6Dock) {
                        // v6 共用浮動層：正在切換提示（頂部）、懸浮選單膠囊＋3×3 快捷選單、
                        // 底部頁面圓點膠囊。五個分頁共用，不再有底部導覽列與上滑把手。
                        // 返回鍵先關 3×3 選單。
                        BackHandler(enabled = isFloatingMenuExpanded) {
                            isFloatingMenuExpanded = false
                        }

                        // 展開 3×3 選單時，點選單以外的地方關閉。
                        if (isFloatingMenuExpanded) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.35f))
                                    .clickable { isFloatingMenuExpanded = false },
                            )
                        }

                        // 正在切換到 X：手指還在滑、過場進行中，兩種狀態共用同一顆膠囊。
                        // 手指階段：透明度直接跟著手指進度（0→1），目標是手指方向的下一個分頁；
                        // 放開取消時進度 150ms 淡回 0，不會突然不見。
                        // 過場階段：不透明顯示，跑完淡出；換頁成功瞬間手指進度已歸 0，由過場接手。
                        if (swipeDragProgress.value > 0.01f && tabSlide == null) {
                            val dragTarget = swipeDragTarget ?: currentTab
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .statusBarsPadding()
                                    .padding(top = 10.dp)
                                    .graphicsLayer { alpha = swipeDragProgress.value },
                            ) {
                                SwitchingToPill(target = dragTarget, direction = swipeDragDirection)
                            }
                        }
                        AnimatedVisibility(
                            visible = tabSlide != null,
                            enter = fadeIn() + slideInVertically { -it / 2 },
                            exit = fadeOut() + slideOutVertically { -it / 2 },
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .statusBarsPadding()
                                .padding(top = 10.dp),
                        ) {
                            (tabSlide ?: lastTabSlide)?.let { slide ->
                                SwitchingToPill(target = slide.to, direction = slide.direction)
                            }
                        }

                        // 底部頁面圓點膠囊：五個分頁各一顆，目前分頁拉長；切換時跟著過場進度移動。
                        // 膠囊本身也可以左右滑切換分頁（與頁面同一套門檻與翻轉後的方向）。
                        // YouTube 分頁有自己的 48dp 功能列，圓點改貼在功能列上方。
                        CompositionLocalProvider(LocalHazeState provides effectiveDockHaze) {
                            TabPageDotsPill(
                                currentTabIndex = currentTab.ordinal,
                                transition = tabSlide,
                                progress = tabSlideProgress.value,
                                onSwipeLeft = { switchTabBySwipeLeft() },
                                onSwipeRight = { switchTabBySwipeRight() },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(bottom = if (isYouTubeVisible) 56.dp else 8.dp),
                            )
                        }

                        // 3×3 快捷選單：不再固定貼在膠囊上方，改看膠囊現在拖到哪半邊。
                        // 膠囊在上半部 → 選單往下開；膠囊在下半部 → 選單往上開；
                        // 選單永遠貼著膠囊的另一側（中間留 8dp），兩者不重疊。
                        // 選單寬固定 360dp（小螢幕改為畫面寬 − 32dp），高固定 268dp
                        // （3 排 × 76dp ＋ 2 × 8dp 間距 ＋ 2 × 12dp 內距），方便直接算位置。
                        val density = LocalDensity.current
                        val menuWidthPx = with(density) {
                            minOf(
                                360.dp,
                                (floatingMenuContainerSize.width.toDp() - 32.dp).coerceAtLeast(200.dp),
                            ).roundToPx()
                        }
                        val fallbackMenuHeightPx = with(density) {
                            (if (currentTab == FlowBoxTab.YOUTUBE) 480.dp else 276.dp).roundToPx()
                        }
                        val menuHeightPx = quickMenuMeasuredSize.height.takeIf { it > 0 } ?: fallbackMenuHeightPx
                        val menuEdgePx = with(density) { 16.dp.roundToPx() }
                        val menuGapPx = with(density) { 8.dp.roundToPx() }
                        val maxMenuHeightDp = with(density) {
                            if (floatingMenuContainerSize.height > 0) {
                                (floatingMenuContainerSize.height - 2 * menuGapPx).toDp().coerceAtLeast(240.dp)
                            } else {
                                540.dp
                            }
                        }
                        val menuExpandDown = floatingMenuCapsuleBounds != Rect.Zero &&
                            floatingMenuCapsuleBounds.center.y < floatingMenuContainerSize.height / 2f
                        val menuLeftPx = if (floatingMenuCapsuleBounds == Rect.Zero) {
                            (floatingMenuContainerSize.width - menuWidthPx - menuEdgePx)
                                .coerceAtLeast(menuEdgePx)
                        } else {
                            (floatingMenuCapsuleBounds.right - menuWidthPx).coerceIn(
                                menuEdgePx.toFloat(),
                                (floatingMenuContainerSize.width - menuWidthPx - menuEdgePx)
                                    .coerceAtLeast(menuEdgePx).toFloat(),
                            ).roundToInt()
                        }
                        val menuTopPx = (
                            if (floatingMenuCapsuleBounds == Rect.Zero) {
                                floatingMenuContainerSize.height - menuHeightPx - menuGapPx
                            } else if (menuExpandDown) {
                                (floatingMenuCapsuleBounds.bottom + menuGapPx).roundToInt()
                            } else {
                                (floatingMenuCapsuleBounds.top - menuGapPx - menuHeightPx).roundToInt()
                            }
                            ).coerceIn(
                            menuGapPx,
                            (floatingMenuContainerSize.height - menuHeightPx - menuGapPx)
                                .coerceAtLeast(menuGapPx),
                        )
                        AnimatedVisibility(
                            visible = isFloatingMenuExpanded,
                            enter = fadeIn() +
                                slideInVertically { if (menuExpandDown) -it / 4 else it / 4 },
                            exit = fadeOut() +
                                slideOutVertically { if (menuExpandDown) -it / 4 else it / 4 },
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .offset { IntOffset(menuLeftPx, menuTopPx) }
                                .width(with(density) { menuWidthPx.toDp() })
                                .onSizeChanged { quickMenuMeasuredSize = it },
                        ) {
                            FloatingQuickMenu(
                                currentTab = currentTab,
                                youtubeMenuState = if (currentTab == FlowBoxTab.YOUTUBE) youtubeMenuState else null,
                                maxMenuHeight = maxMenuHeightDp,
                                onDismissMenu = { isFloatingMenuExpanded = false },
                                onSelectTab = { switchTabDirect(it) },
                                onOpenBookmarks = {
                                    isFloatingMenuExpanded = false
                                    tabSlide = null
                                    currentTab = FlowBoxTab.BROWSER
                                    isBrowserFullscreen = false
                                    quickSitesSignal += 1
                                },
                                onOpenTools = {
                                    isFloatingMenuExpanded = false
                                    tabSlide = null
                                    currentTab = FlowBoxTab.BROWSER
                                    isBrowserFullscreen = false
                                    toolsDrawerSignal += 1
                                },
                                onOpenSettings = {
                                    isFloatingMenuExpanded = false
                                    showSettings = true
                                },
                                onOpenIncognito = {
                                    isFloatingMenuExpanded = false
                                    tabSlide = null
                                    currentTab = FlowBoxTab.BROWSER
                                    isBrowserFullscreen = false
                                    incognitoSignal += 1
                                },
                                onOpenVideoParser = {
                                    isFloatingMenuExpanded = false
                                    tabSlide = null
                                    currentTab = FlowBoxTab.BROWSER
                                    isBrowserFullscreen = false
                                    videoParserSignal += 1
                                },
                            )
                        }

                        // 懸浮選單膠囊：預設右下角，可拖到任意位置；點一下開關選單。
                        // 只有圖示沒有文字的 56dp 圓形按鈕；實測位置回報給主畫面，決定選單往哪開。
                        FloatingMenuCapsule(
                            expanded = isFloatingMenuExpanded,
                            offset = floatingMenuOffset,
                            onOffsetChange = { floatingMenuOffset = it },
                            containerSize = floatingMenuContainerSize,
                            onPositionChange = { floatingMenuCapsuleBounds = it },
                            onToggle = { isFloatingMenuExpanded = !isFloatingMenuExpanded },
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .navigationBarsPadding()
                                .padding(
                                    end = 16.dp,
                                    bottom = if (isYouTubeVisible) 92.dp else 48.dp,
                                ),
                        )
                    }

                    AnimatedVisibility(
                        visible = settings.clipboardAutoDetect &&
                            clipboardCandidateUrl != null &&
                            formatSheetUrl == null,
                        enter = fadeIn() + slideInVertically { it / 2 },
                        exit = fadeOut() + slideOutVertically { it / 2 },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(
                                start = 16.dp,
                                end = 16.dp,
                                bottom = when {
                                    isYouTubeVisible && isYouTubeCustomFullscreen -> 14.dp
                                    isYouTubeVisible -> 58.dp
                                    hideV6Dock -> 14.dp
                                    else -> 48.dp
                                },
                            ),
                    ) {
                        clipboardCandidateUrl?.let { candidateUrl ->
                            CompositionLocalProvider(LocalHazeState provides effectiveDockHaze) {
                                ClipboardSmartPill(
                                    url = candidateUrl,
                                    onParseDownload = {
                                        lastDismissedClipboardUrl = candidateUrl
                                        clipboardCandidateUrl = null
                                        openFormatSheet(candidateUrl)
                                    },
                                    onDismiss = {
                                        lastDismissedClipboardUrl = candidateUrl
                                        clipboardCandidateUrl = null
                                    },
                                )
                            }
                        }
                    }
                }
            }

            formatSheetUrl?.let { url ->
                BackHandler { dismissFormatSheet() }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.64f))
                        .clickable { dismissFormatSheet() },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    DownloadFormatBottomSheet(
                        initialUrl = url,
                        appContainer = appContainer,
                        onDismiss = { dismissFormatSheet() },
                        onStarted = { dismissFormatSheet() },
                        initialCookieHeader = formatSheetCookie,
                        initialSniffedStreams = formatSheetSniffedStreams,
                        initialPageTitle = formatSheetPageTitle,
                        initialCustomHeaders = formatSheetCustomHeaders,
                    )
                }
            }

            if (showBatteryOptPrompt) {
                AlertDialog(
                    onDismissRequest = {
                        browserPrefs.edit().putBoolean("battery_prompt_shown", true).apply()
                        showBatteryOptPrompt = false
                    },
                    containerColor = colors.surfaceElevated,
                    titleContentColor = colors.onBackground,
                    textContentColor = colors.onBackground,
                    title = {
                        Text("解除背景電量限制（避免轉圈圈）", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    },
                    text = {
                        Text(
                            text = "Android 系統會在 App 縮至背景幾分鐘後自動限制網路與 CPU 電量，導致 YouTube 背景播放轉圈圈。請由您親自確認允許 FlowBox「不受電池最佳化限制」與通知權限，以維持長時間穩定背景播放。",
                            color = colors.onSurfaceMuted,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                browserPrefs.edit().putBoolean("battery_prompt_shown", true).apply()
                                showBatteryOptPrompt = false
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    !BackgroundKeepAliveHelper.hasPostNotificationPermission(context)
                                ) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    BackgroundKeepAliveHelper.launchBatteryOptimizationPrompt(context)
                                }
                            },
                        ) {
                            Text("前往確認解除", color = colors.primary, fontWeight = FontWeight.SemiBold)
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = {
                                browserPrefs.edit().putBoolean("battery_prompt_shown", true).apply()
                                showBatteryOptPrompt = false
                            },
                        ) {
                            Text("稍後再說", color = colors.onSurfaceMuted)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun ClipboardSmartPill(
    url: String,
    onParseDownload: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val fontScale = LocalDensity.current.fontScale
    val useStackedLayout = fontScale >= 1.25f

    FlowBoxGlassCard(
        cornerRadius = if (useStackedLayout) 22.dp else 99.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentPaste,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(16.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "偵測到複製連結",
                        color = colors.onBackground,
                        fontSize = 12.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                    )
                    Text(
                        text = url,
                        color = colors.onSurfaceMuted,
                        fontSize = 10.sp,
                        lineHeight = 13.sp,
                        maxLines = if (useStackedLayout) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!useStackedLayout) {
                    Text(
                        text = "解析下載",
                        color = colors.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(colors.primary.copy(alpha = if (colors.isDark) 0.2f else 0.14f))
                            .clickable(onClick = onParseDownload)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                    Text(
                        text = "|",
                        color = colors.onSurfaceMuted.copy(alpha = 0.5f),
                        fontSize = 12.sp,
                    )
                    Text(
                        text = "忽略",
                        color = colors.onSurfaceMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                    )
                }
            }
            if (useStackedLayout) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "忽略",
                        color = colors.onSurfaceMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                    Text(
                        text = "解析下載",
                        color = colors.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(colors.primary.copy(alpha = if (colors.isDark) 0.2f else 0.14f))
                            .clickable(onClick = onParseDownload)
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}

private val SUPPORTED_MEDIA_EXTENSIONS = setOf(
    "torrent", "m3u8", "mpd",
    "mp4", "mkv", "webm", "mov", "avi", "flv", "m4v",
    "mp3", "m4a", "flac", "opus", "aac", "ogg", "wav",
)

private val SUPPORTED_MEDIA_HOSTS = setOf(
    "youtube.com", "youtu.be", "music.youtube.com",
    "bilibili.com", "b23.tv",
    "instagram.com", "tiktok.com", "vm.tiktok.com",
    "twitter.com", "x.com", "t.co",
    "facebook.com", "fb.watch",
    "vimeo.com", "twitch.tv", "clips.twitch.tv",
    "dailymotion.com", "soundcloud.com", "reddit.com", "v.redd.it",
    "threads.net", "threads.com", "nicovideo.jp",
    "xiaohongshu.com", "xhslink.com", "douyin.com", "iesdouyin.com",
    "weibo.com", "kuaishou.com", "vk.com", "ok.ru", "rutube.ru",
    "streamable.com", "rumble.com", "odysee.com", "kick.com",
    "bandcamp.com", "mixcloud.com", "ani.gamer.com.tw",
    "pornhub.com", "xvideos.com", "xnxx.com", "spankbang.com",
    "drive.google.com",
)

private fun detectSupportedClipboardMediaUrl(context: Context): String? = runCatching {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return null
    if (!clipboard.hasPrimaryClip()) return null
    val clip = clipboard.primaryClip ?: return null
    if (clip.itemCount <= 0) return null
    val raw = clip.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
    val extracted = ShareIntentParser.extractFromSharedText(raw) ?: return null
    extracted.takeIf { isSupportedClipboardMediaOrMagnetUrl(it) }
}.getOrNull()

internal fun isSupportedClipboardMediaOrMagnetUrl(rawUrl: String): Boolean {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return false
    val lower = trimmed.lowercase(Locale.ROOT)
    if (lower.startsWith("com.flowbox.app:")) return false
    if (lower.startsWith("magnet:?")) return true
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false

    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
    val host = uri.host?.lowercase(Locale.ROOT)?.removePrefix("www.") ?: return false
    if (host == "127.0.0.1" || host == "localhost") return false

    if (SUPPORTED_MEDIA_HOSTS.any { hint -> host == hint || host.endsWith(".$hint") }) {
        return true
    }

    val pathWithoutQuery = lower.substringBefore('?').substringBefore('#')
    val ext = pathWithoutQuery.substringAfterLast('/', "").substringAfterLast('.', "")
    if (ext in SUPPORTED_MEDIA_EXTENSIONS) return true

    val query = uri.rawQuery?.lowercase(Locale.ROOT).orEmpty()
    return query.contains(".m3u8") || query.contains(".mpd") || query.contains("mime=video") || query.contains("mime=audio")
}

/**
 * 「正在切換到 X」提示膠囊：手指階段與過場階段共用。direction 為 1 表示向左滑
 * （新頁面從右邊滑入）、-1 表示向右滑（新頁面從左邊滑入）；箭頭跟著滑動方向。
 */
@Composable
private fun SwitchingToPill(
    target: FlowBoxTab,
    direction: Int,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFlowBoxColors.current
    FlowBoxGlassCard(cornerRadius = 99.dp, modifier = modifier) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = if (direction == 1) {
                    Icons.AutoMirrored.Rounded.ArrowBack
                } else {
                    Icons.AutoMirrored.Rounded.ArrowForward
                },
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "正在切換到 ${target.label}",
                color = colors.onBackground,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/**
 * 底部頁面圓點膠囊：五個分頁各一顆圓點，目前分頁的圓點拉長；
 * 滑動切換時，舊分頁的圓點依過場進度縮回、新分頁的圓點依過場進度拉長。
 * 與 v4 瀏覽器內的 TabPageDots 同一套算法，v6 改為主畫面共用，五個分頁都看得到。
 * 膠囊本身也可以左右滑切換分頁（與頁面同一套門檻與方向，過場進行中不觸發）。
 */
@Composable
private fun TabPageDotsPill(
    currentTabIndex: Int,
    transition: TabSlide?,
    progress: Float,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFlowBoxColors.current
    val activeIndex = transition?.to?.ordinal ?: currentTabIndex
    FlowBoxGlassCard(
        cornerRadius = 99.dp,
        modifier = modifier.tabSwipeDetector(
            enabled = transition == null,
            onSwipeLeft = onSwipeLeft,
            onSwipeRight = onSwipeRight,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (index in FlowBoxTab.entries.indices) {
                val width = when {
                    transition == null -> if (index == currentTabIndex) 24.dp else 8.dp
                    index == transition.to.ordinal -> 8.dp + 16.dp * progress
                    index == transition.from.ordinal -> 8.dp + 16.dp * (1f - progress)
                    else -> 8.dp
                }
                Box(
                    modifier = Modifier
                        .width(width)
                        .height(8.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(
                            if (index == activeIndex) colors.primary
                            else colors.onSurfaceMuted.copy(alpha = 0.45f),
                        ),
                )
            }
        }
    }
}

internal data class FloatingMenuUtilityItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
)

internal object FloatingMenuCatalog {
    val extraUtilities: List<FloatingMenuUtilityItem> = listOf(
        FloatingMenuUtilityItem("bookmarks", "我的書籤", Icons.Rounded.Bookmark),
        FloatingMenuUtilityItem("tools", "網頁工具", Icons.Rounded.Build),
        FloatingMenuUtilityItem("incognito", "無痕瀏覽", Icons.Rounded.VisibilityOff),
        FloatingMenuUtilityItem("settings", "系統設定", Icons.Rounded.Settings),
        FloatingMenuUtilityItem("parse_video", "解析影片", Icons.Rounded.Radar),
    )
}

private data class FloatingQuickPillSpec(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val enabled: Boolean = true,
    val isActive: Boolean = false,
    val iconTint: androidx.compose.ui.graphics.Color? = null,
    val onClick: () -> Unit,
)

/**
 * 分區式懸浮快捷選單：
 * 1. 上層「功能頁面」：獨立內凹卡片容納五大主分頁（YT影音、下載、瀏覽器、檔案、雲端），
 *    以五欄橫向方塊呈現並用主色框出當前所在分頁。
 * 2. 若目前位於「YT影音」分頁，顯示「YT影音」專屬控制區（收納原底部 ⋮ 選單全部項目），
 *    與下方「附加功能」皆置於可捲動區域中，確保小螢幕與大字體下不裁切。
 * 3. 下層「附加功能」：橫向圓角膠囊（Pill）按鈕（我的書籤、網頁工具、無痕瀏覽、系統設定、解析影片）。
 *
 * 背景使用不透明實色表面，避免在 WebView 分頁上方出現底層網頁文字透視重疊。
 */
@Composable
private fun FloatingQuickMenu(
    currentTab: FlowBoxTab,
    youtubeMenuState: YouTubeMenuState?,
    maxMenuHeight: Dp,
    onDismissMenu: () -> Unit,
    onSelectTab: (FlowBoxTab) -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenIncognito: () -> Unit,
    onOpenVideoParser: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFlowBoxColors.current
    val utilityActions = mapOf(
        "bookmarks" to onOpenBookmarks,
        "tools" to onOpenTools,
        "incognito" to onOpenIncognito,
        "settings" to onOpenSettings,
        "parse_video" to onOpenVideoParser,
    )

    val youtubePills: List<FloatingQuickPillSpec> = if (currentTab == FlowBoxTab.YOUTUBE && youtubeMenuState != null) {
        val actions = youtubeMenuState.actions
        val loopIcon = when (youtubeMenuState.playlistModeKey) {
            "shuffle" -> Icons.Rounded.Shuffle
            "single_loop" -> Icons.Rounded.RepeatOne
            else -> Icons.Rounded.Repeat
        }
        val adLabel = when {
            !youtubeMenuState.isAdBlockEnabled -> "去廣告：關閉"
            youtubeMenuState.blockedAdCount > 0 -> "去廣告：已擋 ${youtubeMenuState.blockedAdCount}"
            else -> "去廣告：開啟"
        }
        listOf(
            FloatingQuickPillSpec(
                id = "yt_back",
                label = if (youtubeMenuState.canGoBack) "上一頁" else "上一頁（無紀錄）",
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                enabled = youtubeMenuState.canGoBack,
                onClick = { onDismissMenu(); actions.onGoBack() },
            ),
            FloatingQuickPillSpec(
                id = "yt_notifications",
                label = "通知中心",
                icon = Icons.Rounded.Notifications,
                onClick = { onDismissMenu(); actions.onOpenNotifications() },
            ),
            FloatingQuickPillSpec(
                id = "yt_reload",
                label = "重新整理",
                icon = Icons.Rounded.Refresh,
                onClick = { onDismissMenu(); actions.onReload() },
            ),
            FloatingQuickPillSpec(
                id = "yt_adblock",
                label = adLabel,
                icon = Icons.Rounded.Block,
                isActive = youtubeMenuState.isAdBlockEnabled,
                iconTint = if (youtubeMenuState.isAdBlockEnabled) colors.success else colors.onSurfaceMuted,
                onClick = { onDismissMenu(); actions.onToggleAdBlock() },
            ),
            FloatingQuickPillSpec(
                id = "yt_bg_play",
                label = if (youtubeMenuState.backgroundPlayEnabled) "背景保活：開啟" else "背景保活：關閉",
                icon = Icons.Rounded.Headphones,
                isActive = youtubeMenuState.backgroundPlayEnabled,
                iconTint = if (youtubeMenuState.backgroundPlayEnabled) colors.primary else colors.onSurfaceMuted,
                onClick = { onDismissMenu(); actions.onToggleBackgroundPlay() },
            ),
            FloatingQuickPillSpec(
                id = "yt_playlist_mode",
                label = "清單：${youtubeMenuState.playlistModeLabel}",
                icon = loopIcon,
                isActive = youtubeMenuState.playlistModeKey != "sequential",
                onClick = { onDismissMenu(); actions.onCyclePlaylistMode() },
            ),
            FloatingQuickPillSpec(
                id = "yt_next",
                label = "跳至下一首",
                icon = Icons.Rounded.SkipNext,
                onClick = { onDismissMenu(); actions.onPlayNextInList() },
            ),
            FloatingQuickPillSpec(
                id = "yt_desktop",
                label = if (youtubeMenuState.isDesktopMode) "切回行動版" else "電腦版網頁",
                icon = Icons.Rounded.Computer,
                isActive = youtubeMenuState.isDesktopMode,
                onClick = { onDismissMenu(); actions.onToggleDesktop() },
            ),
            FloatingQuickPillSpec(
                id = "yt_streams",
                label = if (youtubeMenuState.detectedStreamsCount > 0) {
                    "嗅探影音 (${youtubeMenuState.detectedStreamsCount})"
                } else {
                    "嗅探／解析網頁"
                },
                icon = Icons.Rounded.Radar,
                isActive = youtubeMenuState.detectedStreamsCount > 0,
                onClick = { onDismissMenu(); actions.onOpenStreams() },
            ),
            FloatingQuickPillSpec(
                id = "yt_sync_cookies",
                label = if (youtubeMenuState.isCurrentDomainSynced) "Cookie 已同步" else "同步 Cookie",
                icon = if (youtubeMenuState.isCurrentDomainSynced) Icons.Rounded.VerifiedUser else Icons.Rounded.Shield,
                isActive = youtubeMenuState.isCurrentDomainSynced,
                iconTint = if (youtubeMenuState.isCurrentDomainSynced) colors.success else colors.primary,
                onClick = { onDismissMenu(); actions.onSyncCookies() },
            ),
            FloatingQuickPillSpec(
                id = "yt_import_cookies",
                label = "手動匯入 Cookie",
                icon = Icons.Rounded.Cookie,
                onClick = { onDismissMenu(); actions.onOpenImportCookies() },
            ),
            FloatingQuickPillSpec(
                id = "yt_settings",
                label = "外觀與系統設定",
                icon = Icons.Rounded.Settings,
                onClick = onOpenSettings,
            ),
        )
    } else {
        emptyList()
    }

    Box(
        modifier = modifier
            .widthIn(max = 360.dp)
            .heightIn(max = maxMenuHeight)
            .clip(RoundedCornerShape(24.dp))
            .background(colors.surfaceElevated.copy(alpha = 1f))
            .border(1.dp, colors.glassBorder, RoundedCornerShape(24.dp)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Section 1: 核心功能頁面
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "功能頁面",
                        color = colors.onSurfaceMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(colors.primary.copy(alpha = if (colors.isDark) 0.16f else 0.12f))
                            .border(
                                0.5.dp,
                                colors.primary.copy(alpha = 0.35f),
                                RoundedCornerShape(99.dp),
                            )
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "主分頁 ${currentTab.ordinal + 1}/${FlowBoxTab.entries.size}",
                            color = colors.primary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (colors.isDark) {
                                colors.background.copy(alpha = 0.52f)
                            } else {
                                colors.trackBackground.copy(alpha = 0.45f)
                            },
                        )
                        .border(0.5.dp, colors.glassBorder, RoundedCornerShape(16.dp))
                        .padding(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FlowBoxTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(64.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (selected) {
                                            colors.primary.copy(alpha = if (colors.isDark) 0.22f else 0.16f)
                                        } else {
                                            androidx.compose.ui.graphics.Color.Transparent
                                        },
                                    )
                                    .then(
                                        if (selected) {
                                            Modifier.border(
                                                1.dp,
                                                colors.primary,
                                                RoundedCornerShape(12.dp),
                                            )
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clickable { onSelectTab(tab) }
                                    .padding(vertical = 6.dp, horizontal = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.label,
                                    tint = if (selected) colors.primary else colors.onBackground,
                                    modifier = Modifier.size(21.dp),
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = tab.label,
                                    color = if (selected) colors.primary else colors.onBackground,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip,
                                )
                            }
                        }
                    }
                }
            }

            // Hairline separator clearly splitting 功能頁面 and lower sections
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.8.dp)
                    .background(colors.glassBorder),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (youtubePills.isNotEmpty()) {
                    // Section 2 (YouTube tab only): YT影音 專屬控制
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "YT影音",
                                color = colors.onSurfaceMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "專屬功能",
                                color = colors.onSurfaceMuted.copy(alpha = 0.72f),
                                fontSize = 10.sp,
                            )
                        }

                        FloatingQuickPillGrid(pills = youtubePills)
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(0.8.dp)
                            .background(colors.glassBorder),
                    )
                }

                // Section 3: 附加功能 (橫向圓角膠囊按鈕)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "附加功能",
                            color = colors.onSurfaceMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "快捷工具",
                            color = colors.onSurfaceMuted.copy(alpha = 0.72f),
                            fontSize = 10.sp,
                        )
                    }

                    FloatingQuickPillGrid(
                        pills = FloatingMenuCatalog.extraUtilities.map { util ->
                            FloatingQuickPillSpec(
                                id = util.id,
                                label = util.label,
                                icon = util.icon,
                                onClick = { utilityActions[util.id]?.invoke() },
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun FloatingQuickPillGrid(
    pills: List<FloatingQuickPillSpec>,
) {
    val colors = LocalFlowBoxColors.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        pills.chunked(2).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { pill ->
                    val bgColor = when {
                        !pill.enabled -> colors.background.copy(alpha = if (colors.isDark) 0.28f else 0.25f)
                        pill.isActive -> colors.primary.copy(alpha = if (colors.isDark) 0.18f else 0.14f)
                        colors.isDark -> colors.background.copy(alpha = 0.52f)
                        else -> colors.trackBackground.copy(alpha = 0.55f)
                    }
                    val borderColor = if (pill.enabled && pill.isActive) {
                        colors.primary.copy(alpha = 0.48f)
                    } else {
                        colors.glassBorder
                    }
                    val resolvedIconTint = when {
                        !pill.enabled -> colors.onSurfaceMuted.copy(alpha = 0.45f)
                        pill.iconTint != null -> pill.iconTint
                        else -> colors.primary
                    }
                    val resolvedTextColor = if (pill.enabled) {
                        colors.onBackground
                    } else {
                        colors.onSurfaceMuted.copy(alpha = 0.5f)
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(bgColor)
                            .border(0.5.dp, borderColor, RoundedCornerShape(99.dp))
                            .clickable(enabled = pill.enabled, onClick = pill.onClick)
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = pill.icon,
                            contentDescription = pill.label,
                            tint = resolvedIconTint,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = pill.label,
                            color = resolvedTextColor,
                            fontSize = 11.5.sp,
                            fontWeight = if (pill.isActive) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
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

/**
 * 懸浮選單按鈕：預設右下角，可拖到任意位置（App 開著時記住位置），點一下開關 3×3 選單。
 * 只有九宮格圖示、沒有文字的 56dp 圓形按鈕；拖動與點按用同一個手勢迴圈判斷：
 * 放開前沒超過觸控門檻就是點按，超過就是拖動；選單打開時不可拖動
 * （避免按鈕與選單分離），點一下關閉。拖動範圍限制在畫面內，不會被拖到看不見的地方。
 * 實測位置（boundsInParent）回報給主畫面，決定 3×3 選單往上開還是往下開。
 */
@Composable
private fun FloatingMenuCapsule(
    expanded: Boolean,
    offset: Offset,
    onOffsetChange: (Offset) -> Unit,
    containerSize: IntSize,
    onPositionChange: (Rect) -> Unit,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFlowBoxColors.current
    val offsetState = rememberUpdatedState(offset)
    val onOffsetChangeState = rememberUpdatedState(onOffsetChange)
    val onPositionChangeState = rememberUpdatedState(onPositionChange)
    val onToggleState = rememberUpdatedState(onToggle)
    var capsuleSize by remember { mutableStateOf(IntSize.Zero) }

    fun clampOffset(raw: Offset): Offset {
        if (containerSize.width <= 0 || capsuleSize.width <= 0) return raw
        val maxLeft = -(containerSize.width - capsuleSize.width - 16).toFloat()
        val maxUp = -(containerSize.height - capsuleSize.height - 16).toFloat()
        return Offset(
            x = raw.x.coerceIn(maxLeft, 16f),
            y = raw.y.coerceIn(maxUp, 16f),
        )
    }

    Box(
        modifier = modifier
            .onSizeChanged { capsuleSize = it }
            .offset { IntOffset(offset.x.roundToInt(), offset.y.roundToInt()) }
            .onGloballyPositioned { coordinates ->
                onPositionChangeState.value(coordinates.boundsInParent())
            }
            .size(56.dp)
            .clip(CircleShape)
            .background(colors.surfaceElevated.copy(alpha = 0.92f))
            .border(1.dp, colors.glassBorder, CircleShape)
            .pointerInput(expanded, containerSize, capsuleSize) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (expanded) {
                        // 選單打開時只接受點按關閉，不可拖動；拖曳要吃掉，
                        // 避免傳到下方分頁觸發左右滑切換。
                        val up = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                        if (up == null) {
                            onToggleState.value()
                        } else {
                            drag(up.id) { change -> change.consume() }
                        }
                        return@awaitEachGesture
                    }
                    var dragged = false
                    val slopChange = awaitTouchSlopOrCancellation(down.id) { change, overSlop ->
                        dragged = true
                        onOffsetChangeState.value(clampOffset(offsetState.value + overSlop))
                        change.consume()
                    }
                    if (slopChange != null) {
                        drag(slopChange.id) { change ->
                            onOffsetChangeState.value(
                                // 與 change.positionChange() 相同的意思（這裡 consume() 緊接在後，
                                // 還沒有其他消費者先吃掉這次位移），用原始位移直接算，避免 API 差異。
                                clampOffset(offsetState.value + (change.position - change.previousPosition)),
                            )
                            change.consume()
                        }
                    } else if (!dragged) {
                        onToggleState.value()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.GridView,
            contentDescription = "選單",
            tint = colors.primary,
            modifier = Modifier.size(20.dp),
        )
    }
}
