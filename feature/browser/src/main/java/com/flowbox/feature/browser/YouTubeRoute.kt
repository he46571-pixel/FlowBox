package com.flowbox.feature.browser

import android.content.Context
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.core.designsystem.FlowBoxGlassCard
import com.flowbox.core.designsystem.LocalFlowBoxColors
import com.flowbox.core.model.SniffedMediaItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private val YOUTUBE_SUB_BAR_HEIGHT = 48.dp

@Stable
data class YouTubeMenuActions(
    val onGoBack: () -> Unit = {},
    val onOpenNotifications: () -> Unit = {},
    val onReload: () -> Unit = {},
    val onToggleAdBlock: () -> Unit = {},
    val onToggleBackgroundPlay: () -> Unit = {},
    val onCyclePlaylistMode: () -> Unit = {},
    val onPlayNextInList: () -> Unit = {},
    val onToggleDesktop: () -> Unit = {},
    val onOpenStreams: () -> Unit = {},
    val onSyncCookies: () -> Unit = {},
    val onOpenImportCookies: () -> Unit = {},
)

@Stable
data class YouTubeMenuState(
    val canGoBack: Boolean = false,
    val isAdBlockEnabled: Boolean = true,
    val blockedAdCount: Int = 0,
    val backgroundPlayEnabled: Boolean = true,
    val playlistModeLabel: String = "順序連播",
    val playlistModeKey: String = "sequential",
    val isDesktopMode: Boolean = false,
    val detectedStreamsCount: Int = 0,
    val isCurrentDomainSynced: Boolean = false,
    val actions: YouTubeMenuActions = YouTubeMenuActions(),
)

/**
 * Full-bleed dedicated YouTube tab without a top URL bar, combining YouTube app-style
 * navigation, strong ad-blocking, background playback keepalive, and 1-tap FlowBox downloading.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouTubeRoute(
    appContainer: FlowBoxAppContainer,
    onOpenFormatSheet: (url: String, cookieHeader: String?) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenFormatSheetRich: ((url: String, cookieHeader: String?, sniffedStreams: List<SniffedMediaItem>, pageTitle: String?, customHeaders: Map<String, String>) -> Unit)? = null,
    isTabActive: Boolean = true,
    onSwitchFlowBoxTab: (Int) -> Unit = {},
    externalTargetUrl: String? = null,
    onExternalTargetConsumed: () -> Unit = {},
    backgroundPlayEnabled: Boolean = true,
    onBackgroundPlayChanged: (Boolean) -> Unit = {},
    pauseMediaEpoch: Int = 0,
    onCustomFullscreenChanged: (Boolean) -> Unit = {},
    onActiveMediaTitleChanged: (String?) -> Unit = {},
    onMenuStateChanged: (YouTubeMenuState?) -> Unit = {},
    /** 向左滑：下一個分頁（無限循環：影音 → 下載 → 瀏覽器 → 檔案 → 雲端 → 影音）。 */
    onSwipeLeft: () -> Unit = {},
    /** 向右滑：上一個分頁（無限循環）。 */
    onSwipeRight: () -> Unit = {},
    /**
     * 手指左右滑的即時進度（位移／120dp 門檻，0f..1f；direction 為 1 表示正往左滑、
     * -1 表示正往右滑），供主畫面「正在切換到 X」提示膠囊跟著手指淡入。
     */
    onSwipeDrag: (Float, Int) -> Unit = { _, _ -> },
    /** 手指放開但沒換頁：主畫面把提示膠囊淡出。 */
    onSwipeDragCancelled: () -> Unit = {},
) {
    val colors = LocalFlowBoxColors.current
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val syncedCookies by appContainer.repositories.cookies
        .observeCookies()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val sniffer = remember { MediaUrlSniffer() }
    val detectedStreams by sniffer.detectedItems.collectAsStateWithLifecycle()

    val cookieSync = remember(appContainer) {
        WebViewCookieSync(
            cookieRepository = appContainer.repositories.cookies,
            credentialStore = appContainer.credentialStore,
        )
    }

    val ytPrefs = remember(context) {
        context.getSharedPreferences("flowbox_youtube_prefs", Context.MODE_PRIVATE)
    }
    val initialUrl = remember {
        val saved = ytPrefs.getString("last_yt_url", null)?.trim()
        if (!saved.isNullOrBlank() && BrowserUserAgentHelper.isYouTubeUrl(saved)) {
            saved
        } else {
            BrowserUserAgentHelper.youtubeTabTargetUrl(BrowserUserAgentHelper.YouTubeNavTab.HOME, isDesktopMode = false)
        }
    }

    var currentUrl by rememberSaveable { mutableStateOf(initialUrl) }
    var pageTitle by rememberSaveable { mutableStateOf("YouTube") }
    var lastSpaKey by remember { mutableStateOf(BrowserUserAgentHelper.normalizeSpaPageKey(initialUrl)) }
    var pageProgress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }
    var isAdBlockEnabled by rememberSaveable { mutableStateOf(true) }
    var blockedAdCount by remember { mutableIntStateOf(0) }
    var isDesktopMode by rememberSaveable { mutableStateOf(false) }
    var playlistMode by rememberSaveable { mutableStateOf(WebPlaylistMode.SEQUENTIAL) }
    var defaultMobileUserAgent by remember { mutableStateOf<String?>(null) }

    var showStreamsSheet by remember { mutableStateOf(false) }
    var showImportCookieDialog by remember { mutableStateOf(false) }
    var importCookieText by remember { mutableStateOf("") }
    var popupWebView by remember { mutableStateOf<WebView?>(null) }
    var noticeText by remember { mutableStateOf<String?>(null) }
    // 下拉更新：從頁面頂端往下拉觸發強制重新整理，顯示「正在更新」小藥丸。
    var isPullRefreshing by remember { mutableStateOf(false) }

    val adBlockEnabledRef = remember { AtomicBoolean(true) }
    val isDesktopModeRef = remember { AtomicBoolean(false) }
    val injectYouTubeCleanupRef = remember { AtomicBoolean(true) }
    val defaultMobileUaRef = remember { AtomicReference<String?>(null) }
    val currentUrlRef = remember { AtomicReference(initialUrl) }
    val playlistModeRef = remember { AtomicReference(WebPlaylistMode.SEQUENTIAL) }

    val webViewHolder = remember { mutableStateOf<BackgroundAudioWebView?>(null) }

    LaunchedEffect(currentUrl) {
        if (BrowserUserAgentHelper.isYouTubeUrl(currentUrl) && !BrowserUserAgentHelper.isGoogleAuthUrl(currentUrl)) {
            ytPrefs.edit().putString("last_yt_url", currentUrl).apply()
        }
    }

    LaunchedEffect(pageTitle) {
        onActiveMediaTitleChanged(pageTitle)
    }

    LaunchedEffect(noticeText) {
        if (noticeText != null) {
            delay(2_200L)
            noticeText = null
        }
    }

    // 下拉更新的安全上限：若 onPageFinish 沒有回來（例如離線），10 秒後自動收起提示。
    LaunchedEffect(isPullRefreshing) {
        if (isPullRefreshing) {
            delay(10_000L)
            isPullRefreshing = false
        }
    }

    LaunchedEffect(backgroundPlayEnabled, isTabActive) {
        val wv = webViewHolder.value
        wv?.keepAliveInBackground = backgroundPlayEnabled
        if (!isTabActive && !backgroundPlayEnabled) {
            pauseWebViewMedia(wv)
        }
    }

    LaunchedEffect(pauseMediaEpoch) {
        if (pauseMediaEpoch > 0) {
            pauseWebViewMedia(webViewHolder.value)
        }
    }

    SideEffect {
        adBlockEnabledRef.set(isAdBlockEnabled)
        isDesktopModeRef.set(isDesktopMode)
        playlistModeRef.set(playlistMode)
        if (defaultMobileUserAgent != null) {
            defaultMobileUaRef.set(defaultMobileUserAgent)
        }
        currentUrlRef.set(currentUrl)
        webViewHolder.value?.keepAliveInBackground = backgroundPlayEnabled
    }

    // WebView 上的手勢：左右滑切換分頁、從頂端往下拉強制更新，
    // 與瀏覽器分頁共用同一個 BrowserWebViewGestureListener。
    // 用 rememberUpdatedState 轉發回呼，避免 AndroidView factory 只執行一次造成閉包過期。
    val ytSwipeLeftState = rememberUpdatedState(onSwipeLeft)
    val ytSwipeRightState = rememberUpdatedState(onSwipeRight)
    val ytSwipeDragState = rememberUpdatedState(onSwipeDrag)
    val ytSwipeDragCancelledState = rememberUpdatedState(onSwipeDragCancelled)
    val ytPullRefreshState = rememberUpdatedState {
        isPullRefreshing = true
        webViewHolder.value?.reload()
    }
    val ytDensity = LocalDensity.current
    val ytGestureListener = remember(ytDensity) {
        BrowserWebViewGestureListener(
            density = ytDensity.density,
            onSwipeLeft = { ytSwipeLeftState.value() },
            onSwipeRight = { ytSwipeRightState.value() },
            onPullRefresh = { ytPullRefreshState.value() },
            onDragProgress = { progress, direction -> ytSwipeDragState.value(progress, direction) },
            onDragCancelled = { ytSwipeDragCancelledState.value() },
        )
    }

    val isCurrentDomainSynced = remember(currentUrl, syncedCookies) {
        syncedCookies.any { DomainCookieHelper.domainMatches(currentUrl, it.domain) }
    }

    fun openDownloadSheetForUrl(targetUrl: String) {
        val pageTitleSnap = pageTitle.takeIf { it.isNotBlank() }
        val streamsSnap = detectedStreams.toList()
        val uaSnap = webViewHolder.value?.settings?.userAgentString?.takeIf { it.isNotBlank() }
        val refSnap = currentUrlRef.get().takeIf { it.startsWith("http", ignoreCase = true) }
        val headerSnap = buildMap {
            if (uaSnap != null) put("User-Agent", uaSnap)
            if (refSnap != null) put("Referer", refSnap)
        }
        scope.launch {
            val ownCookie = cookieSync.resolveCookieHeaderForUrl(targetUrl)
            val cookieHeader = if (!ownCookie.isNullOrBlank()) {
                ownCookie
            } else if (DomainCookieHelper.domainMatches(targetUrl, currentUrl)) {
                cookieSync.resolveCookieHeaderForUrl(currentUrl)
            } else {
                null
            }
            if (onOpenFormatSheetRich != null) {
                onOpenFormatSheetRich(targetUrl, cookieHeader, streamsSnap, pageTitleSnap, headerSnap)
            } else {
                onOpenFormatSheet(targetUrl, cookieHeader)
            }
        }
    }

    val customFullscreen = remember(activity) {
        CustomVideoFullscreenState(
            activityProvider = { activity },
            webViewProvider = { webViewHolder.value },
            isDesktopModeProvider = { isDesktopModeRef.get() },
            playlistModeProvider = { playlistModeRef.get() },
            onPlaylistModeChanged = { nextMode ->
                playlistMode = nextMode
                playlistModeRef.set(nextMode)
            },
            onDownloadCurrentVideo = { openDownloadSheetForUrl(currentUrlRef.get()) },
            onFullscreenChanged = onCustomFullscreenChanged,
        )
    }

    val currentOrientation = LocalConfiguration.current.orientation
    var lastOrientation by remember { mutableIntStateOf(currentOrientation) }
    LaunchedEffect(currentOrientation, isTabActive) {
        val prev = lastOrientation
        lastOrientation = currentOrientation
        if (prev == Configuration.ORIENTATION_PORTRAIT &&
            currentOrientation == Configuration.ORIENTATION_LANDSCAPE &&
            isTabActive &&
            !customFullscreen.isActive &&
            BrowserUserAgentHelper.isYouTubeWatchOrShortsUrl(currentUrl)
        ) {
            webViewHolder.value?.evaluateJavascript(
                """
                (function(){
                  try {
                    var vids = document.querySelectorAll('video');
                    var playing = false;
                    for (var i = 0; i < vids.length; i++) {
                      var v = vids[i];
                      if (!v.paused && !v.ended && v.readyState > 0) { playing = true; break; }
                    }
                    if (!playing) return 'not_playing';
                    var fsBtn = document.querySelector('.ytp-fullscreen-button, button.fullscreen-icon, button[aria-label*="全螢幕"], button[aria-label*="Full screen"]');
                    if (fsBtn && typeof fsBtn.click === 'function') {
                      fsBtn.click();
                      return 'clicked';
                    }
                    return 'need_fallback';
                  } catch(e){ return 'err'; }
                })();
                """.trimIndent(),
            ) { res ->
                if (res == "\"need_fallback\"") {
                    webViewHolder.value?.evaluateJavascript(YouTubePlaylistScript.REQUEST_ACTIVE_VIDEO_FULLSCREEN_JS, null)
                }
            }
        }
    }

    fun navigateToYouTubeUrl(rawUrl: String) {
        val normalized = BrowserUrlFormatter.normalizeInput(rawUrl)
        if (!BrowserUrlFormatter.isAllowedWebViewUrl(normalized)) return
        val target = BrowserUserAgentHelper.rewriteUrlForDesktopMode(
            url = normalized,
            isDesktopMode = isDesktopModeRef.get(),
        )
        currentUrl = target
        currentUrlRef.set(target)
        lastSpaKey = BrowserUserAgentHelper.normalizeSpaPageKey(target)
        blockedAdCount = 0
        sniffer.resetForPage(target)
        webViewHolder.value?.let { wv ->
            syncWebViewUserAgentForUrl(wv, target, defaultMobileUaRef, isDesktopModeRef)
            wv.loadUrl(target)
        }
    }

    LaunchedEffect(externalTargetUrl) {
        val target = externalTargetUrl?.trim()
        if (!target.isNullOrBlank()) {
            navigateToYouTubeUrl(target)
            onExternalTargetConsumed()
        }
    }

    fun syncCookies(showFeedback: Boolean) {
        scope.launch {
            val result = cookieSync.syncCookiesForUrl(currentUrl)
            if (showFeedback) {
                noticeText = when {
                    result == null -> "目前網址無法同步 Cookie"
                    result.synced -> "已同步 ${result.domain} 登入 Cookie 給下載器"
                    else -> "${result.domain} 尚未登入或無可用 Cookie"
                }
            }
        }
    }

    fun toggleDesktopMode() {
        val next = !isDesktopMode
        isDesktopMode = next
        isDesktopModeRef.set(next)
        val wv = webViewHolder.value ?: return
        val mobileUa = defaultMobileUserAgent ?: wv.settings.userAgentString
        defaultMobileUserAgent = mobileUa
        defaultMobileUaRef.set(mobileUa)
        val rewrittenUrl = BrowserUserAgentHelper.rewriteUrlForDesktopMode(currentUrl, isDesktopMode = next)
        currentUrl = rewrittenUrl
        currentUrlRef.set(rewrittenUrl)
        syncWebViewUserAgentForUrl(wv, rewrittenUrl, defaultMobileUaRef, isDesktopModeRef)
        wv.settings.useWideViewPort = true
        wv.settings.loadWithOverviewMode = true
        wv.settings.setSupportZoom(true)
        wv.settings.builtInZoomControls = true
        wv.settings.displayZoomControls = false
        if (!next) {
            wv.evaluateJavascript(MOBILE_VIEWPORT_RESET_JS, null)
        }
        wv.loadUrl(rewrittenUrl)
        noticeText = if (next) "YouTube 已切為電腦版網頁（可雙指縮放拖曳）" else "YouTube 已切回行動版介面"
    }

    BackHandler(enabled = isTabActive && (popupWebView != null || customFullscreen.isActive || canGoBack)) {
        when {
            popupWebView != null -> {
                val p = popupWebView
                popupWebView = null
                runCatching { p?.stopLoading(); p?.destroy() }
            }
            customFullscreen.isActive -> customFullscreen.exit()
            else -> webViewHolder.value?.goBack()
        }
    }

    val onMenuStateChangedState = rememberUpdatedState(onMenuStateChanged)
    val goBackAction = rememberUpdatedState {
        webViewHolder.value?.goBack()
        Unit
    }
    val openNotificationsAction = rememberUpdatedState {
        navigateToYouTubeUrl(
            BrowserUserAgentHelper.youtubeTabTargetUrl(
                BrowserUserAgentHelper.YouTubeNavTab.NOTIFICATIONS,
                isDesktopMode,
            ),
        )
    }
    val reloadAction = rememberUpdatedState {
        webViewHolder.value?.reload()
        Unit
    }
    val toggleAdBlockAction = rememberUpdatedState {
        val next = !isAdBlockEnabled
        isAdBlockEnabled = next
        adBlockEnabledRef.set(next)
        webViewHolder.value?.let { wv ->
            if (next) {
                injectAdBlockScripts(wv, currentUrl)
            } else {
                wv.evaluateJavascript(BrowserAdBlocker.GENERIC_COSMETIC_ADBLOCK_REMOVE_JS, null)
            }
        }
        noticeText = if (next) "已開啟 YouTube 強效去廣告" else "已暫停廣告攔截"
    }
    val toggleBackgroundPlayAction = rememberUpdatedState {
        val next = !backgroundPlayEnabled
        onBackgroundPlayChanged(next)
        noticeText = if (next) "已開啟背景播放保活（切頁 / 鎖屏不斷線）" else "已關閉背景播放"
    }
    val cyclePlaylistModeAction = rememberUpdatedState {
        val next = playlistMode.next()
        playlistMode = next
        playlistModeRef.set(next)
        webViewHolder.value?.evaluateJavascript(
            YouTubePlaylistScript.buildApplyModeJs(next),
            null,
        )
        noticeText = "清單播放模式：${next.label}"
    }
    val playNextInListAction = rememberUpdatedState {
        webViewHolder.value?.evaluateJavascript(
            "window.__fbAdvancePlaylist && window.__fbAdvancePlaylist(true);",
            null,
        )
        noticeText = "正在切換下一首"
    }
    val toggleDesktopAction = rememberUpdatedState {
        toggleDesktopMode()
    }
    val openStreamsAction = rememberUpdatedState {
        showStreamsSheet = true
    }
    val syncCookiesAction = rememberUpdatedState {
        syncCookies(showFeedback = true)
    }
    val openImportCookiesAction = rememberUpdatedState {
        importCookieText = ""
        showImportCookieDialog = true
    }
    val menuActions = remember {
        YouTubeMenuActions(
            onGoBack = { goBackAction.value() },
            onOpenNotifications = { openNotificationsAction.value() },
            onReload = { reloadAction.value() },
            onToggleAdBlock = { toggleAdBlockAction.value() },
            onToggleBackgroundPlay = { toggleBackgroundPlayAction.value() },
            onCyclePlaylistMode = { cyclePlaylistModeAction.value() },
            onPlayNextInList = { playNextInListAction.value() },
            onToggleDesktop = { toggleDesktopAction.value() },
            onOpenStreams = { openStreamsAction.value() },
            onSyncCookies = { syncCookiesAction.value() },
            onOpenImportCookies = { openImportCookiesAction.value() },
        )
    }
    LaunchedEffect(
        canGoBack,
        isAdBlockEnabled,
        blockedAdCount,
        backgroundPlayEnabled,
        playlistMode,
        isDesktopMode,
        detectedStreams.size,
        isCurrentDomainSynced,
    ) {
        onMenuStateChangedState.value(
            YouTubeMenuState(
                canGoBack = canGoBack,
                isAdBlockEnabled = isAdBlockEnabled,
                blockedAdCount = blockedAdCount,
                backgroundPlayEnabled = backgroundPlayEnabled,
                playlistModeLabel = playlistMode.label,
                playlistModeKey = playlistMode.jsKey,
                isDesktopMode = isDesktopMode,
                detectedStreamsCount = detectedStreams.size,
                isCurrentDomainSynced = isCurrentDomainSynced,
                actions = menuActions,
            ),
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            onMenuStateChangedState.value(null)
            popupWebView?.let { p ->
                runCatching { p.stopLoading(); p.destroy() }
            }
            popupWebView = null
            if (customFullscreen.isActive) {
                customFullscreen.exit()
            }
            webViewHolder.value?.apply {
                keepAliveInBackground = false
                stopLoading()
                destroy()
            }
            webViewHolder.value = null
            onCustomFullscreenChanged(false)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 100% Full-bleed edge-to-edge YouTube WebView (0dp top URL bar)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        createSecuredBrowserWebView(
                            context = ctx,
                            initialUrl = currentUrl,
                            initialDesktopMode = isDesktopMode,
                            initialIncognito = false,
                            initialBackgroundKeepAlive = backgroundPlayEnabled,
                            adBlockEnabledRef = adBlockEnabledRef,
                            isDesktopModeRef = isDesktopModeRef,
                            defaultMobileUaRef = defaultMobileUaRef,
                            currentUrlRef = currentUrlRef,
                            injectYouTubeCleanupRef = injectYouTubeCleanupRef,
                            sniffer = sniffer,
                            onInitDefaultUserAgent = { mobileUa ->
                                defaultMobileUserAgent = mobileUa
                                defaultMobileUaRef.set(mobileUa)
                            },
                            onAdBlocked = { count ->
                                mainHandler.post { blockedAdCount += count }
                            },
                            onPageStart = { url ->
                                val nextKey = BrowserUserAgentHelper.normalizeSpaPageKey(url)
                                val pageChanged = nextKey.isNotEmpty() && nextKey != lastSpaKey
                                if (currentUrl != url) currentUrl = url
                                if (!isLoading) isLoading = true
                                if (pageChanged) {
                                    lastSpaKey = nextKey
                                    blockedAdCount = 0
                                    sniffer.resetForPage(url)
                                }
                            },
                            onPageFinish = { url, canBack, _ ->
                                if (isPullRefreshing) isPullRefreshing = false
                                if (currentUrl != url) currentUrl = url
                                if (isLoading) isLoading = false
                                if (canGoBack != canBack) canGoBack = canBack
                                webViewHolder.value?.evaluateJavascript(
                                    YouTubePlaylistScript.buildApplyModeJs(playlistModeRef.get()),
                                    null,
                                )
                                runCatching { CookieManager.getInstance().flush() }
                                val domain = DomainCookieHelper.normalizeSyncDomain(url)
                                if (domain != null && domain in AUTO_SYNC_COOKIE_DOMAINS) {
                                    scope.launch { cookieSync.syncCookiesForUrl(url) }
                                }
                            },
                            onHistoryUpdate = { url, canBack, _ ->
                                val nextKey = BrowserUserAgentHelper.normalizeSpaPageKey(url)
                                val pageChanged = nextKey.isNotEmpty() && nextKey != lastSpaKey
                                if (pageChanged) {
                                    lastSpaKey = nextKey
                                    currentUrl = url
                                    blockedAdCount = 0
                                    sniffer.resetForPage(url)
                                }
                                webViewHolder.value?.evaluateJavascript(
                                    YouTubePlaylistScript.buildApplyModeJs(playlistModeRef.get()),
                                    null,
                                )
                                if (canGoBack != canBack) canGoBack = canBack
                            },
                            onProgress = { progress ->
                                if (pageProgress != progress) pageProgress = progress
                                if (progress >= 100 && isLoading) isLoading = false
                            },
                            onTitle = { title ->
                                val cleanTitle = title?.trim()?.takeIf { it.isNotBlank() } ?: return@createSecuredBrowserWebView
                                if (pageTitle != cleanTitle) pageTitle = cleanTitle
                            },
                            onMagnetOrDownloadIntent = { url ->
                                openDownloadSheetForUrl(url)
                            },
                            onShowCustomView = { view, callback ->
                                customFullscreen.enter(view, callback)
                            },
                            onHideCustomView = {
                                customFullscreen.exit()
                            },
                            onOpenPopupWebView = { popup ->
                                popupWebView?.let { prev ->
                                    if (prev !== popup) {
                                        runCatching { prev.stopLoading(); prev.destroy() }
                                    }
                                }
                                popupWebView = popup
                            },
                            onClosePopupWebView = { popup ->
                                if (popupWebView === popup) {
                                    popupWebView = null
                                }
                                runCatching { popup.stopLoading(); popup.destroy() }
                                runCatching { CookieManager.getInstance().flush() }
                                syncCookies(showFeedback = false)
                                webViewHolder.value?.reload()
                            },
                        ).also { wv ->
                            webViewHolder.value = wv
                            wv.setOnTouchListener(ytGestureListener)
                        }
                    },
                    update = { webView ->
                        val desiredVisibility = if (isTabActive || backgroundPlayEnabled) View.VISIBLE else View.GONE
                        if (webView.visibility != desiredVisibility) {
                            webView.visibility = desiredVisibility
                        }
                        if (webView.keepAliveInBackground != backgroundPlayEnabled) {
                            webView.keepAliveInBackground = backgroundPlayEnabled
                        }
                        val back = webView.canGoBack()
                        if (canGoBack != back) canGoBack = back
                    },
                )

                if (isLoading && pageProgress in 1..99) {
                    LinearProgressIndicator(
                        progress = { pageProgress / 100f },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(2.dp),
                        color = colors.primary,
                        trackColor = Color.Transparent,
                    )
                }
            }

            // Slim App-like YouTube Bar right above FlowBox main dock
            AnimatedVisibility(visible = !customFullscreen.isActive) {
                YouTubeDedicatedBottomBar(
                    activeTab = BrowserUserAgentHelper.detectActiveYouTubeTab(currentUrl),
                    isMediaOrListPage = BrowserUserAgentHelper.isYouTubeWatchOrShortsUrl(currentUrl) ||
                        currentUrl.contains("list=", ignoreCase = true),
                    onSelectTab = { tab ->
                        val currentActive = BrowserUserAgentHelper.detectActiveYouTubeTab(currentUrl)
                        val targetUrl = BrowserUserAgentHelper.youtubeTabTargetUrl(tab, isDesktopMode)
                        if (tab == currentActive && !BrowserUserAgentHelper.isYouTubeWatchOrShortsUrl(currentUrl)) {
                            webViewHolder.value?.evaluateJavascript(
                                "(function(){window.scrollTo({top:0,behavior:'smooth'});})();",
                                null,
                            )
                        } else {
                            navigateToYouTubeUrl(targetUrl)
                        }
                    },
                    onDownloadClick = { openDownloadSheetForUrl(currentUrl) },
                )
            }
        }

        // 下拉更新提示：顯示在頂部中央，頁面重新整理完成後自動消失。
        AnimatedVisibility(
            visible = isPullRefreshing,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 10.dp),
        ) {
            FlowBoxGlassCard(cornerRadius = 99.dp) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(
                        color = colors.primary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "正在更新",
                        color = colors.onBackground,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Transient notification pill near top without permanent obstruction
        AnimatedVisibility(
            visible = noticeText != null,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 10.dp),
        ) {
            ToastBannerPill(text = noticeText.orEmpty())
        }
    }

    if (showStreamsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showStreamsSheet = false },
            sheetState = sheetState,
            containerColor = colors.background,
            contentColor = colors.onBackground,
        ) {
            DetectedStreamsSheetContent(
                pageTitle = pageTitle,
                currentUrl = currentUrl,
                streams = detectedStreams,
                onSelectStream = { item ->
                    showStreamsSheet = false
                    openDownloadSheetForUrl(item.url)
                },
                onParsePage = {
                    showStreamsSheet = false
                    openDownloadSheetForUrl(currentUrl)
                },
                onClearStreams = { sniffer.clear() },
            )
        }
    }

    if (showImportCookieDialog) {
        val targetDomain = DomainCookieHelper.normalizeSyncDomain(currentUrl) ?: "youtube.com"
        SharedImportCookieDialog(
            targetDomain = targetDomain,
            value = importCookieText,
            onValueChange = { importCookieText = it },
            onDismiss = { showImportCookieDialog = false },
            onConfirm = {
                val payload = importCookieText
                showImportCookieDialog = false
                scope.launch {
                    val result = cookieSync.importCookiesForUrl(currentUrl, payload)
                    if (result != null && result.synced) {
                        noticeText = "已匯入 ${result.domain} 共 ${result.cookiePairCount} 筆 Cookie，重新整理中"
                        webViewHolder.value?.reload()
                    } else {
                        noticeText = "未偵測到有效 Cookie 格式"
                    }
                }
            },
        )
    }

    popupWebView?.let { activePopup ->
        SharedPopupWebViewDialog(
            popupWebView = activePopup,
            onDismiss = {
                popupWebView = null
                runCatching { activePopup.stopLoading(); activePopup.destroy() }
            },
        )
    }
}

@Composable
private fun YouTubeDedicatedBottomBar(
    activeTab: BrowserUserAgentHelper.YouTubeNavTab,
    isMediaOrListPage: Boolean,
    onSelectTab: (BrowserUserAgentHelper.YouTubeNavTab) -> Unit,
    onDownloadClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFlowBoxColors.current
    val navTabs = listOf(
        BrowserUserAgentHelper.YouTubeNavTab.HOME to Icons.Rounded.Home,
        BrowserUserAgentHelper.YouTubeNavTab.SHORTS to Icons.Rounded.PlayCircle,
        BrowserUserAgentHelper.YouTubeNavTab.SUBSCRIPTIONS to Icons.Rounded.Subscriptions,
        BrowserUserAgentHelper.YouTubeNavTab.YOU to Icons.Rounded.Person,
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(YOUTUBE_SUB_BAR_HEIGHT),
        color = colors.surfaceElevated.copy(alpha = 0.96f),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            HorizontalDivider(thickness = 0.75.dp, color = colors.glassBorder)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                navTabs.forEach { (tab, icon) ->
                    val selected = tab == activeTab
                    val shortLabel = when (tab) {
                        BrowserUserAgentHelper.YouTubeNavTab.SUBSCRIPTIONS -> "訂閱"
                        BrowserUserAgentHelper.YouTubeNavTab.YOU -> "個人"
                        else -> tab.label
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectTab(tab) }
                            .padding(vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = tab.label,
                            tint = if (selected) colors.primary else colors.onSurfaceMuted,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = shortLabel,
                            color = if (selected) colors.primary else colors.onSurfaceMuted,
                            fontSize = 9.5.sp,
                            lineHeight = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                // Direct 1-tap FlowBox Downloader trigger integrated into YouTube bar
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = 2.dp, vertical = 3.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isMediaOrListPage) {
                                colors.primary.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
                            } else {
                                colors.glassSurface
                            },
                        )
                        .border(
                            0.5.dp,
                            if (isMediaOrListPage) colors.primary.copy(alpha = 0.65f) else colors.glassBorder,
                            RoundedCornerShape(12.dp),
                        )
                        .clickable(onClick = onDownloadClick),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = "下載此影片或合輯",
                        tint = if (isMediaOrListPage) colors.primary else colors.onBackground,
                        modifier = Modifier.size(17.dp),
                    )
                    Text(
                        text = "下載",
                        color = if (isMediaOrListPage) colors.primary else colors.onBackground,
                        fontSize = 9.5.sp,
                        lineHeight = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
