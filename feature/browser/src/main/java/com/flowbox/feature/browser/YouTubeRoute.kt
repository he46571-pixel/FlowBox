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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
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
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
    var showOverflowMenu by remember { mutableStateOf(false) }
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

    DisposableEffect(Unit) {
        onDispose {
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
                    showOverflowMenu = showOverflowMenu,
                    canGoBack = canGoBack,
                    isAdBlockEnabled = isAdBlockEnabled,
                    blockedAdCount = blockedAdCount,
                    backgroundPlayEnabled = backgroundPlayEnabled,
                    isDesktopMode = isDesktopMode,
                    playlistMode = playlistMode,
                    detectedStreamsCount = detectedStreams.size,
                    isCurrentDomainSynced = isCurrentDomainSynced,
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
                    onToggleOverflow = { showOverflowMenu = !showOverflowMenu },
                    onDismissOverflow = { showOverflowMenu = false },
                    onGoBack = {
                        showOverflowMenu = false
                        webViewHolder.value?.goBack()
                    },
                    onOpenNotifications = {
                        showOverflowMenu = false
                        navigateToYouTubeUrl(
                            BrowserUserAgentHelper.youtubeTabTargetUrl(
                                BrowserUserAgentHelper.YouTubeNavTab.NOTIFICATIONS,
                                isDesktopMode,
                            ),
                        )
                    },
                    onReload = {
                        showOverflowMenu = false
                        webViewHolder.value?.reload()
                    },
                    onToggleAdBlock = {
                        showOverflowMenu = false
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
                    },
                    onToggleBackgroundPlay = {
                        showOverflowMenu = false
                        val next = !backgroundPlayEnabled
                        onBackgroundPlayChanged(next)
                        noticeText = if (next) "已開啟背景播放保活（切頁 / 鎖屏不斷線）" else "已關閉背景播放"
                    },
                    onCyclePlaylistMode = {
                        showOverflowMenu = false
                        val next = playlistMode.next()
                        playlistMode = next
                        playlistModeRef.set(next)
                        webViewHolder.value?.evaluateJavascript(
                            YouTubePlaylistScript.buildApplyModeJs(next),
                            null,
                        )
                        noticeText = "清單播放模式：${next.label}"
                    },
                    onPlayNextInList = {
                        showOverflowMenu = false
                        webViewHolder.value?.evaluateJavascript(
                            "window.__fbAdvancePlaylist && window.__fbAdvancePlaylist(true);",
                            null,
                        )
                        noticeText = "正在切換下一首"
                    },
                    onToggleDesktop = {
                        showOverflowMenu = false
                        toggleDesktopMode()
                    },
                    onOpenStreams = {
                        showOverflowMenu = false
                        showStreamsSheet = true
                    },
                    onSyncCookies = {
                        showOverflowMenu = false
                        syncCookies(showFeedback = true)
                    },
                    onOpenImportCookies = {
                        showOverflowMenu = false
                        importCookieText = ""
                        showImportCookieDialog = true
                    },
                    onOpenSettings = {
                        showOverflowMenu = false
                        onOpenSettings()
                    },
                    onSwitchFlowBoxTab = { tabIndex ->
                        showOverflowMenu = false
                        onSwitchFlowBoxTab(tabIndex)
                    },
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
    showOverflowMenu: Boolean,
    canGoBack: Boolean,
    isAdBlockEnabled: Boolean,
    blockedAdCount: Int,
    backgroundPlayEnabled: Boolean,
    isDesktopMode: Boolean,
    playlistMode: WebPlaylistMode,
    detectedStreamsCount: Int,
    isCurrentDomainSynced: Boolean,
    onSelectTab: (BrowserUserAgentHelper.YouTubeNavTab) -> Unit,
    onDownloadClick: () -> Unit,
    onToggleOverflow: () -> Unit,
    onDismissOverflow: () -> Unit,
    onGoBack: () -> Unit,
    onOpenNotifications: () -> Unit,
    onReload: () -> Unit,
    onToggleAdBlock: () -> Unit,
    onToggleBackgroundPlay: () -> Unit,
    onCyclePlaylistMode: () -> Unit,
    onPlayNextInList: () -> Unit,
    onToggleDesktop: () -> Unit,
    onOpenStreams: () -> Unit,
    onSyncCookies: () -> Unit,
    onOpenImportCookies: () -> Unit,
    onOpenSettings: () -> Unit,
    onSwitchFlowBoxTab: (Int) -> Unit,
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

                // Overflow More Menu (← Back, Notifications, AdBlock, BgPlay, Desktop, Sniffer, Cookie, Settings)
                Box(
                    modifier = Modifier
                        .size(width = 40.dp, height = 40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onToggleOverflow),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "YouTube 功能選單",
                        tint = colors.onBackground,
                        modifier = Modifier.size(20.dp),
                    )
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = onDismissOverflow,
                        containerColor = colors.surfaceElevated,
                    ) {
                        Text(
                            text = "切換 FlowBox 分頁",
                            color = colors.onSurfaceMuted,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(
                                Triple(1, "下載", Icons.Rounded.Download),
                                Triple(2, "瀏覽器", Icons.Rounded.Public),
                                Triple(3, "檔案", Icons.Rounded.Folder),
                                Triple(4, "雲端", Icons.Rounded.Cloud),
                            ).forEach { (tabIndex, tabLabel, tabIcon) ->
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.primary.copy(alpha = 0.09f))
                                        .border(0.5.dp, colors.glassBorder, RoundedCornerShape(10.dp))
                                        .clickable { onSwitchFlowBoxTab(tabIndex) }
                                        .padding(vertical = 6.dp, horizontal = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Icon(
                                        imageVector = tabIcon,
                                        contentDescription = tabLabel,
                                        tint = colors.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = tabLabel,
                                        color = colors.onBackground,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = colors.glassBorder, modifier = Modifier.padding(vertical = 2.dp))
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = null,
                                    tint = if (canGoBack) colors.onBackground else colors.onSurfaceMuted.copy(alpha = 0.4f),
                                )
                            },
                            text = {
                                Text(
                                    text = if (canGoBack) "上一頁" else "上一頁（無紀錄）",
                                    color = if (canGoBack) colors.onBackground else colors.onSurfaceMuted.copy(alpha = 0.55f),
                                    fontSize = 13.sp,
                                )
                            },
                            enabled = canGoBack,
                            onClick = onGoBack,
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Rounded.Notifications, null, tint = colors.onBackground) },
                            text = { Text("通知中心", color = colors.onBackground, fontSize = 13.sp) },
                            onClick = onOpenNotifications,
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Rounded.Refresh, null, tint = colors.onBackground) },
                            text = { Text("重新整理", color = colors.onBackground, fontSize = 13.sp) },
                            onClick = onReload,
                        )
                        HorizontalDivider(color = colors.glassBorder)
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Block,
                                    contentDescription = null,
                                    tint = if (isAdBlockEnabled) colors.success else colors.onSurfaceMuted,
                                )
                            },
                            text = {
                                val adLabel = if (isAdBlockEnabled) {
                                    if (blockedAdCount > 0) "強效去廣告：開啟（已擋 $blockedAdCount）" else "強效去廣告：開啟"
                                } else {
                                    "強效去廣告：關閉"
                                }
                                Text(adLabel, color = colors.onBackground, fontSize = 13.sp)
                            },
                            onClick = onToggleAdBlock,
                        )
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Headphones,
                                    contentDescription = null,
                                    tint = if (backgroundPlayEnabled) colors.primary else colors.onSurfaceMuted,
                                )
                            },
                            text = {
                                Text(
                                    text = if (backgroundPlayEnabled) "背景播放保活：開啟" else "背景播放保活：關閉",
                                    color = colors.onBackground,
                                    fontSize = 13.sp,
                                )
                            },
                            onClick = onToggleBackgroundPlay,
                        )
                        DropdownMenuItem(
                            leadingIcon = {
                                val loopIcon = when (playlistMode) {
                                    WebPlaylistMode.SHUFFLE -> Icons.Rounded.Shuffle
                                    WebPlaylistMode.SINGLE_LOOP -> Icons.Rounded.RepeatOne
                                    else -> Icons.Rounded.Repeat
                                }
                                Icon(
                                    imageVector = loopIcon,
                                    contentDescription = null,
                                    tint = if (playlistMode != WebPlaylistMode.SEQUENTIAL) colors.primary else colors.onBackground,
                                )
                            },
                            text = {
                                Text(
                                    text = "清單模式：${playlistMode.label}",
                                    color = colors.onBackground,
                                    fontSize = 13.sp,
                                )
                            },
                            onClick = onCyclePlaylistMode,
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Rounded.SkipNext, null, tint = colors.onBackground) },
                            text = { Text("跳至清單下一首", color = colors.onBackground, fontSize = 13.sp) },
                            onClick = onPlayNextInList,
                        )
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Computer,
                                    contentDescription = null,
                                    tint = if (isDesktopMode) colors.primary else colors.onSurfaceMuted,
                                )
                            },
                            text = {
                                Text(
                                    text = if (isDesktopMode) "切換回行動版網頁" else "切換為電腦版網頁",
                                    color = colors.onBackground,
                                    fontSize = 13.sp,
                                )
                            },
                            onClick = onToggleDesktop,
                        )
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Radar,
                                    contentDescription = null,
                                    tint = if (detectedStreamsCount > 0) colors.primary else colors.onBackground,
                                )
                            },
                            text = {
                                Text(
                                    text = if (detectedStreamsCount > 0) "嗅探影音清單 ($detectedStreamsCount)" else "嗅探 / 解析網頁",
                                    color = colors.onBackground,
                                    fontSize = 13.sp,
                                )
                            },
                            onClick = onOpenStreams,
                        )
                        HorizontalDivider(color = colors.glassBorder)
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isCurrentDomainSynced) Icons.Rounded.VerifiedUser else Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = if (isCurrentDomainSynced) Color(0xFF4ADE80) else colors.onBackground,
                                )
                            },
                            text = {
                                Text(
                                    text = if (isCurrentDomainSynced) "Cookie 已同步下載器" else "同步登入 Cookie 給下載器",
                                    color = colors.onBackground,
                                    fontSize = 13.sp,
                                )
                            },
                            onClick = onSyncCookies,
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Rounded.Cookie, null, tint = colors.onBackground) },
                            text = { Text("手動匯入 Cookie（2FA 備援）", color = colors.onBackground, fontSize = 13.sp) },
                            onClick = onOpenImportCookies,
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Rounded.Settings, null, tint = colors.onBackground) },
                            text = { Text("FlowBox 外觀與系統設定", color = colors.onBackground, fontSize = 13.sp) },
                            onClick = onOpenSettings,
                        )
                    }
                }
            }
        }
    }
}
