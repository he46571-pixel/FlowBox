package com.flowbox.feature.browser

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.core.designsystem.FlowBoxGlassCard
import com.flowbox.core.designsystem.FlowBoxGlassPillButton
import com.flowbox.core.designsystem.LocalFlowBoxColors
import com.flowbox.core.model.BrowserBookmark
import com.flowbox.core.model.SniffedMediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/**
 * 分頁滑動切換的過場狀態（由主畫面 MainActivity 擁有並傳入，瀏覽器用它來畫頁面圓點動畫）。
 * fromIndex / toIndex 是分頁在底部導覽列的順序：0 影音、1 下載、2 瀏覽器、3 檔案、4 雲端；
 * direction 為 +1 表示新頁面從右邊滑入（向左滑）、-1 表示從左邊滑入（向右滑）；
 * progress 為 0f..1f 的過場進度。
 */
/**
 * General-purpose built-in browser tab with compact single address-bar chrome, AdBlock, Incognito,
 * Desktop UA, batch image grabber, stream sniffer, cookie sync, and optional quick handoff to YouTube tab.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun BrowserRoute(
    appContainer: FlowBoxAppContainer,
    onOpenFormatSheet: (url: String, cookieHeader: String?) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenFormatSheetRich: ((url: String, cookieHeader: String?, sniffedStreams: List<SniffedMediaItem>, pageTitle: String?, customHeaders: Map<String, String>) -> Unit)? = null,
    isFullscreen: Boolean = false,
    onToggleFullscreen: () -> Unit = {},
    onOpenInYouTubeTab: (String) -> Unit = {},
    pauseMediaEpoch: Int = 0,
    backgroundPlayEnabled: Boolean = true,
    onBackgroundPlayChanged: (Boolean) -> Unit = {},
    onCustomFullscreenChanged: (Boolean) -> Unit = {},
    onActiveMediaTitleChanged: (String?) -> Unit = {},
    isTabActive: Boolean = true,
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
    /**
     * 懸浮選單「書籤」點開的訊號（遞增計數）：主畫面切到瀏覽器分頁時打開常用網站下拉選單。
     * 0 表示沒有要求；只在數值變化且大於 0 時觸發一次。
     */
    openQuickSitesSignal: Int = 0,
    /** 懸浮選單「工具」點開的訊號：打開工具與書籤抽屜（App 目前沒有獨立的瀏覽紀錄頁面）。 */
    openToolsDrawerSignal: Int = 0,
    /** 懸浮選單「無痕模式」點開的訊號：切到瀏覽器分頁並開啟無痕模式（已是無痕時不重複開啟）。 */
    openIncognitoSignal: Int = 0,
    /** 懸浮選單「解析影片」點開的訊號：由附加功能手動觸發影片解析與串流清單。 */
    openVideoParserSignal: Int = 0,
) {
    val colors = LocalFlowBoxColors.current
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val bookmarks by appContainer.repositories.bookmarks
        .observeBookmarks()
        .collectAsStateWithLifecycle(initialValue = emptyList())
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

    LaunchedEffect(Unit) {
        val currentBookmarks = appContainer.repositories.bookmarks.observeBookmarks().first()
        BrowserBookmarksDefaults.seedIfEmpty(appContainer.repositories.bookmarks, currentBookmarks)
    }

    val browserPrefs = remember(context) {
        context.getSharedPreferences("flowbox_browser_prefs", Context.MODE_PRIVATE)
    }
    val defaultInitialUrl = remember {
        val saved = browserPrefs.getString("last_url", null)?.trim()
        if (!saved.isNullOrBlank() && BrowserUrlFormatter.isAllowedWebViewUrl(saved)) {
            saved
        } else {
            "https://m.bilibili.com"
        }
    }

    var currentUrl by rememberSaveable { mutableStateOf(defaultInitialUrl) }
    var addressInput by rememberSaveable { mutableStateOf(defaultInitialUrl) }
    var pageTitle by rememberSaveable { mutableStateOf("瀏覽器") }
    var lastSpaKey by remember { mutableStateOf(BrowserUserAgentHelper.normalizeSpaPageKey(defaultInitialUrl)) }
    var pageProgress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var showStreamsSheet by remember { mutableStateOf(false) }
    // 下拉更新：從網頁頂端往下拉觸發強制重新整理，顯示「正在更新」小藥丸。
    var isPullRefreshing by remember { mutableStateOf(false) }
    var showToolsAndBookmarks by rememberSaveable { mutableStateOf(false) }
    var showQuickSitesDropdown by remember { mutableStateOf(false) }
    var showAddBookmarkDialog by remember { mutableStateOf(false) }
    var bookmarkTitleDraft by remember { mutableStateOf("") }
    var bookmarkUrlDraft by remember { mutableStateOf("") }
    var showImportCookieDialog by remember { mutableStateOf(false) }
    var importCookieText by remember { mutableStateOf("") }
    var popupWebView by remember { mutableStateOf<WebView?>(null) }
    var cookieBannerNotice by remember { mutableStateOf<String?>(null) }

    var isAdBlockEnabled by rememberSaveable { mutableStateOf(true) }
    var blockedAdCount by remember { mutableIntStateOf(0) }
    var isIncognito by rememberSaveable { mutableStateOf(false) }
    var isDesktopMode by rememberSaveable { mutableStateOf(false) }
    var playlistMode by rememberSaveable { mutableStateOf(WebPlaylistMode.SEQUENTIAL) }
    var defaultMobileUserAgent by remember { mutableStateOf<String?>(null) }

    val adBlockEnabledRef = remember { AtomicBoolean(true) }
    val isIncognitoRef = remember { AtomicBoolean(false) }
    val isDesktopModeRef = remember { AtomicBoolean(false) }
    val playlistModeRef = remember { AtomicReference(WebPlaylistMode.SEQUENTIAL) }
    val injectYouTubeCleanupRef = remember { AtomicBoolean(false) }
    val defaultMobileUaRef = remember { AtomicReference<String?>(null) }
    val currentUrlRef = remember { AtomicReference(defaultInitialUrl) }

    val webViewHolder = remember { mutableStateOf<BackgroundAudioWebView?>(null) }

    // WebView 上的手勢：左右滑切換分頁、從頂端往下拉強制更新。
    // 用 rememberUpdatedState 轉發回呼，避免 AndroidView factory 只執行一次造成閉包過期。
    val swipeLeftState = rememberUpdatedState(onSwipeLeft)
    val swipeRightState = rememberUpdatedState(onSwipeRight)
    val swipeDragState = rememberUpdatedState(onSwipeDrag)
    val swipeDragCancelledState = rememberUpdatedState(onSwipeDragCancelled)
    val pullRefreshState = rememberUpdatedState {
        isPullRefreshing = true
        webViewHolder.value?.reload()
    }
    val density = LocalDensity.current
    val gestureListener = remember(density) {
        BrowserWebViewGestureListener(
            density = density.density,
            onSwipeLeft = { swipeLeftState.value() },
            onSwipeRight = { swipeRightState.value() },
            onPullRefresh = { pullRefreshState.value() },
            onDragProgress = { progress, direction -> swipeDragState.value(progress, direction) },
            onDragCancelled = { swipeDragCancelledState.value() },
        )
    }

    val isOnYouTubePage = BrowserUserAgentHelper.isYouTubeUrl(currentUrl)

    LaunchedEffect(currentUrl, isIncognito) {
        if (!isIncognito &&
            BrowserUrlFormatter.isAllowedWebViewUrl(currentUrl) &&
            !BrowserUserAgentHelper.isGoogleAuthUrl(currentUrl)
        ) {
            browserPrefs.edit().putString("last_url", currentUrl).apply()
        }
    }

    LaunchedEffect(pageTitle) {
        onActiveMediaTitleChanged(pageTitle)
    }

    SideEffect {
        adBlockEnabledRef.set(isAdBlockEnabled)
        isIncognitoRef.set(isIncognito)
        isDesktopModeRef.set(isDesktopMode)
        playlistModeRef.set(playlistMode)
        if (defaultMobileUserAgent != null) {
            defaultMobileUaRef.set(defaultMobileUserAgent)
        }
        currentUrlRef.set(currentUrl)
    }

    var grabbedImages by remember { mutableStateOf<List<GrabbedImageItem>>(emptyList()) }
    var showImageGrabberSheet by remember { mutableStateOf(false) }
    var isGrabbingImages by remember { mutableStateOf(false) }
    var isSavingGrabbedImages by remember { mutableStateOf(false) }

    LaunchedEffect(cookieBannerNotice) {
        if (cookieBannerNotice != null) {
            delay(2_200L)
            cookieBannerNotice = null
        }
    }

    // 下拉更新的安全上限：若 onPageFinish 沒有回來（例如離線），10 秒後自動收起提示。
    LaunchedEffect(isPullRefreshing) {
        if (isPullRefreshing) {
            delay(10_000L)
            isPullRefreshing = false
        }
    }

    val isCurrentDomainSynced = remember(currentUrl, syncedCookies, isIncognito) {
        !isIncognito && syncedCookies.any { DomainCookieHelper.domainMatches(currentUrl, it.domain) }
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

    fun openDownloadSheetForUrl(targetUrl: String) {
        val pageTitleSnap = pageTitle.takeIf { it.isNotBlank() && it != "瀏覽器" }
        val streamsSnap = detectedStreams.toList()
        val uaSnap = webViewHolder.value?.settings?.userAgentString?.takeIf { it.isNotBlank() }
        val refSnap = currentUrlRef.get().takeIf { it.startsWith("http", ignoreCase = true) }
        val headerSnap = buildMap {
            if (uaSnap != null) put("User-Agent", uaSnap)
            if (refSnap != null) put("Referer", refSnap)
        }
        scope.launch {
            val cookieHeader = if (isIncognito) {
                runCatching { CookieManager.getInstance().getCookie(targetUrl) }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
            } else {
                val ownCookie = cookieSync.resolveCookieHeaderForUrl(targetUrl)
                if (!ownCookie.isNullOrBlank()) {
                    ownCookie
                } else if (DomainCookieHelper.domainMatches(targetUrl, currentUrl)) {
                    cookieSync.resolveCookieHeaderForUrl(currentUrl)
                } else {
                    null
                }
            }
            if (onOpenFormatSheetRich != null) {
                onOpenFormatSheetRich(targetUrl, cookieHeader, streamsSnap, pageTitleSnap, headerSnap)
            } else {
                onOpenFormatSheet(targetUrl, cookieHeader)
            }
        }
    }

    fun requestActiveVideoFullscreen() {
        val wv = webViewHolder.value ?: return
        wv.evaluateJavascript(YouTubePlaylistScript.REQUEST_ACTIVE_VIDEO_FULLSCREEN_JS) { res ->
            if (res == "\"none\"" || res == "\"unsupported\"" || res == "\"err\"") {
                cookieBannerNotice = "請先播放頁面中的影片後再進入全螢幕"
            }
        }
    }

    val customFullscreen = remember(activity) {
        CustomVideoFullscreenState(
            activityProvider = { activity },
            webViewProvider = { webViewHolder.value },
            isDesktopModeProvider = { isDesktopModeRef.get() },
            playlistModeProvider = { playlistModeRef.get() },
            onPlaylistModeChanged = { next ->
                playlistMode = next
                playlistModeRef.set(next)
            },
            onDownloadCurrentVideo = { openDownloadSheetForUrl(currentUrlRef.get()) },
            onFullscreenChanged = onCustomFullscreenChanged,
        )
    }

    fun navigateTo(rawInput: String) {
        val extracted = BrowserUrlFormatter.extractFirstUrlOrMagnet(rawInput)
        if (extracted != null && extracted.startsWith("magnet:", ignoreCase = true)) {
            focusManager.clearFocus()
            openDownloadSheetForUrl(extracted)
            return
        }
        val normalized = BrowserUrlFormatter.normalizeInput(rawInput)
        if (!BrowserUrlFormatter.isAllowedWebViewUrl(normalized)) {
            cookieBannerNotice = "已攔截不安全的網址協定"
            return
        }
        val target = BrowserUserAgentHelper.rewriteUrlForDesktopMode(
            url = normalized,
            isDesktopMode = isDesktopModeRef.get(),
        )
        currentUrl = target
        addressInput = target
        currentUrlRef.set(target)
        lastSpaKey = BrowserUserAgentHelper.normalizeSpaPageKey(target)
        blockedAdCount = 0
        sniffer.resetForPage(target)
        focusManager.clearFocus()
        webViewHolder.value?.let { wv ->
            syncWebViewUserAgentForUrl(wv, target, defaultMobileUaRef, isDesktopModeRef)
            wv.loadUrl(target)
        }
    }

    fun syncCurrentPageCookies(showFeedback: Boolean) {
        if (isIncognito) {
            if (showFeedback) {
                cookieBannerNotice = "無痕模式下不儲存網站 Cookie"
            }
            return
        }
        scope.launch {
            val result = cookieSync.syncCookiesForUrl(currentUrl)
            if (showFeedback) {
                cookieBannerNotice = when {
                    result == null -> "目前網址無法同步 Cookie"
                    result.synced -> "已同步 ${result.domain} 的登入 Cookie"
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
        val targetUrl = BrowserUserAgentHelper.rewriteUrlForDesktopMode(
            url = currentUrl,
            isDesktopMode = next,
        )
        val effectiveUa = BrowserUserAgentHelper.resolveEffectiveUserAgent(
            defaultMobileUserAgent = mobileUa,
            isDesktopMode = next,
            targetUrl = targetUrl,
        )
        applyWebViewAuthAndCompatSettings(wv, effectiveUa)
        wv.settings.setSupportZoom(true)
        wv.settings.builtInZoomControls = true
        wv.settings.displayZoomControls = false
        wv.settings.useWideViewPort = true
        wv.settings.loadWithOverviewMode = true
        if (!next) {
            wv.evaluateJavascript(MOBILE_VIEWPORT_RESET_JS, null)
        }
        if (targetUrl != currentUrl) {
            currentUrl = targetUrl
            addressInput = targetUrl
            currentUrlRef.set(targetUrl)
            lastSpaKey = BrowserUserAgentHelper.normalizeSpaPageKey(targetUrl)
            wv.loadUrl(targetUrl)
        } else {
            wv.reload()
        }
        cookieBannerNotice = if (next) "已切換為電腦版網頁（支援雙指縮放）" else "已切換為行動版網頁"
    }

    fun toggleIncognitoMode() {
        val next = !isIncognito
        val wv = webViewHolder.value
        if (next) {
            runCatching { CookieManager.getInstance().flush() }
            isIncognito = true
            isIncognitoRef.set(true)
            wv?.let {
                applyIncognitoWebViewSettings(it, incognito = true)
                it.clearHistory()
                it.clearFormData()
            }
            canGoBack = false
            canGoForward = false
            cookieBannerNotice = "已開啟無痕模式（不保留書籤與紀錄）"
        } else {
            isIncognito = false
            isIncognitoRef.set(false)
            wv?.let {
                clearIncognitoBrowserData(it, context)
                applyIncognitoWebViewSettings(it, incognito = false)
                it.reload()
            }
            sniffer.clear()
            canGoBack = false
            canGoForward = false
            cookieBannerNotice = "已退出無痕模式並清除 Cookie、DOM 與快取"
        }
    }

    // 懸浮選單從主畫面發來的三個訊號：書籤（開常用網站下拉選單）、工具（開工具抽屜）、
    // 無痕模式（開無痕）。數值是遞增計數，> 0 才觸發，避免初次組合時誤觸。
    LaunchedEffect(openQuickSitesSignal) {
        if (openQuickSitesSignal > 0) showQuickSitesDropdown = true
    }
    LaunchedEffect(openToolsDrawerSignal) {
        if (openToolsDrawerSignal > 0) showToolsAndBookmarks = true
    }
    LaunchedEffect(openIncognitoSignal) {
        if (openIncognitoSignal > 0 && !isIncognito) toggleIncognitoMode()
    }
    LaunchedEffect(openVideoParserSignal) {
        if (openVideoParserSignal > 0) {
            if (detectedStreams.isNotEmpty()) {
                showStreamsSheet = true
            } else {
                openDownloadSheetForUrl(currentUrl)
            }
        }
    }

    fun grabImagesFromCurrentPage() {
        val wv = webViewHolder.value ?: return
        if (isGrabbingImages) return
        isGrabbingImages = true
        wv.evaluateJavascript(BrowserImageFilter.IMAGE_EXTRACTION_JS) { rawResult ->
            scope.launch {
                val extracted = withContext(Dispatchers.Default) {
                    BrowserImageDownloader.parseJsImagesPayload(rawResult, currentUrl)
                }
                isGrabbingImages = false
                if (extracted.isEmpty()) {
                    cookieBannerNotice = "本頁未偵測到符合尺寸（≥150px）的圖片"
                } else {
                    grabbedImages = extracted
                    showImageGrabberSheet = true
                }
            }
        }
    }

    fun executeSaveSelectedImages() {
        val selected = grabbedImages.filter { it.selected }
        if (selected.isEmpty() || isSavingGrabbedImages) return
        val wv = webViewHolder.value
        val activeUa = wv?.settings?.userAgentString
        val pageUrlSnapshot = currentUrl
        val incognitoSnapshot = isIncognito
        isSavingGrabbedImages = true
        scope.launch {
            val result = BrowserImageDownloader.saveImagesToGallery(
                context = context,
                images = selected,
                pageUrl = pageUrlSnapshot,
                userAgent = activeUa,
                cookieResolver = { imageUrl ->
                    val webViewCookie = runCatching {
                        CookieManager.getInstance().getCookie(imageUrl)
                    }.getOrNull()?.takeIf { it.isNotBlank() }
                    if (!webViewCookie.isNullOrBlank()) {
                        webViewCookie
                    } else if (!incognitoSnapshot) {
                        cookieSync.resolveCookieHeaderForUrl(imageUrl)
                            ?: if (DomainCookieHelper.domainMatches(imageUrl, pageUrlSnapshot)) {
                                cookieSync.resolveCookieHeaderForUrl(pageUrlSnapshot)
                            } else {
                                null
                            }
                    } else {
                        null
                    }
                },
            )
            isSavingGrabbedImages = false
            showImageGrabberSheet = false
            cookieBannerNotice = if (result.failedCount == 0) {
                "已儲存 ${result.savedCount} 張圖片至 Pictures/FlowBox"
            } else {
                "已儲存 ${result.savedCount} 張圖片（${result.failedCount} 張失敗）"
            }
        }
    }

    val storagePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            executeSaveSelectedImages()
        } else {
            cookieBannerNotice = "需要儲存權限才能儲存圖片至 Pictures/FlowBox"
        }
    }

    fun requestSaveSelectedImages() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            executeSaveSelectedImages()
        }
    }

    BackHandler(enabled = isTabActive && (popupWebView != null || customFullscreen.isActive || isFullscreen || canGoBack)) {
        when {
            popupWebView != null -> {
                val p = popupWebView
                popupWebView = null
                runCatching { p?.stopLoading(); p?.destroy() }
            }
            customFullscreen.isActive -> customFullscreen.exit()
            isFullscreen -> onToggleFullscreen()
            else -> webViewHolder.value?.goBack()
        }
    }

    // 工具抽屜打開時，返回鍵先關抽屜（不是上一頁）。這個 BackHandler 在上面那個
    // 之後註冊，啟用時優先執行；抽屜關掉後才輪到上一頁／全螢幕的處理。
    // 從懸浮選單的「工具」打開也一樣，因為走的是同一個 showToolsAndBookmarks 狀態。
    BackHandler(enabled = isTabActive && showToolsAndBookmarks) {
        showToolsAndBookmarks = false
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
                if (isIncognitoRef.get()) {
                    clearIncognitoBrowserData(this, context)
                }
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
            AnimatedVisibility(visible = !isFullscreen) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    val incognitoAccent = Color(0xFFA855F7)
                    // 精簡頂欄：只有一條 48dp 網址列（鎖頭、16sp 網址、清除、重新整理、下拉箭頭）。
                    // 上一頁 / 下一頁、去廣告、無痕、電腦版等功能移到下方的工具抽屜；
                    // 設定改由工具抽屜內的「設定」開啟；直接下載改由底部嗅探浮動條的「下載此影片」。
                    val displayBookmarks = remember(bookmarks) {
                        BrowserBookmarksDefaults.orderWithYouTubeFirst(bookmarks)
                    }
                    val activeQuickSite = remember(currentUrl, displayBookmarks) {
                        displayBookmarks.firstOrNull { DomainCookieHelper.domainMatches(currentUrl, it.url) }
                    }
                    Box {
                        FlowBoxGlassCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .then(
                                    if (isIncognito) {
                                        Modifier.border(
                                            1.dp,
                                            incognitoAccent.copy(alpha = 0.65f),
                                            RoundedCornerShape(24.dp),
                                        )
                                    } else {
                                        Modifier
                                    },
                                ),
                            cornerRadius = 24.dp,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Icon(
                                    imageVector = when {
                                        isIncognito -> Icons.Rounded.VisibilityOff
                                        currentUrl.startsWith("https://") -> Icons.Rounded.Lock
                                        else -> Icons.Rounded.Public
                                    },
                                    contentDescription = null,
                                    tint = when {
                                        isIncognito -> incognitoAccent
                                        currentUrl.startsWith("https://") -> Color(0xFF4ADE80)
                                        else -> colors.onSurfaceMuted
                                    },
                                    modifier = Modifier.size(20.dp),
                                )

                                BasicTextField(
                                    value = addressInput,
                                    onValueChange = { addressInput = it },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        color = colors.onBackground,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    cursorBrush = SolidColor(colors.primary),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Uri,
                                        imeAction = ImeAction.Go,
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onGo = { navigateTo(addressInput) },
                                    ),
                                    modifier = Modifier.weight(1f),
                                    decorationBox = { innerTextField ->
                                        if (addressInput.isEmpty()) {
                                            Text(
                                                text = if (isIncognito) "無痕瀏覽 · 輸入網址或搜尋..." else "輸入網址或搜尋...",
                                                color = colors.onSurfaceMuted,
                                                fontSize = 16.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        innerTextField()
                                    },
                                )

                                if (addressInput.isNotEmpty()) {
                                    AddressBarIconButton(
                                        icon = Icons.Rounded.Close,
                                        contentDescription = "清除網址",
                                        onClick = { addressInput = "" },
                                    )
                                }
                                AddressBarIconButton(
                                    icon = if (isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                                    contentDescription = if (isLoading) "停止" else "重新整理",
                                    onClick = {
                                        val wv = webViewHolder.value
                                        if (isLoading) wv?.stopLoading() else wv?.reload()
                                    },
                                )
                                AddressBarIconButton(
                                    icon = Icons.Rounded.ArrowDropDown,
                                    contentDescription = "常用網站選單",
                                    onClick = { showQuickSitesDropdown = true },
                                    tint = if (showQuickSitesDropdown || activeQuickSite != null) colors.primary else colors.onBackground,
                                )
                            }
                        }

                        // 常用網站下拉選單：沿用既有書籤資料來源（YouTube 排第一），
                        // 每一列加大為 56dp，站名 14sp、網址 12sp。
                        DropdownMenu(
                            expanded = showQuickSitesDropdown,
                            onDismissRequest = { showQuickSitesDropdown = false },
                            modifier = Modifier
                                .width(300.dp)
                                .heightIn(max = 420.dp)
                                .background(colors.surfaceElevated),
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "＋ 加入目前網頁到常用",
                                        color = colors.primary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.BookmarkAdd,
                                        contentDescription = null,
                                        tint = colors.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                                onClick = {
                                    showQuickSitesDropdown = false
                                    if (isIncognito) {
                                        cookieBannerNotice = "無痕模式下不儲存書籤"
                                    } else {
                                        val host = DomainCookieHelper.extractHost(currentUrl) ?: "網站"
                                        bookmarkTitleDraft = pageTitle.takeIf { it.isNotBlank() }?.take(18) ?: host
                                        bookmarkUrlDraft = currentUrl
                                        showAddBookmarkDialog = true
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "＋ 新增自訂網址...",
                                        color = colors.onBackground,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        tint = colors.onBackground,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                                onClick = {
                                    showQuickSitesDropdown = false
                                    if (isIncognito) {
                                        cookieBannerNotice = "無痕模式下不儲存書籤"
                                    } else {
                                        bookmarkTitleDraft = ""
                                        bookmarkUrlDraft = ""
                                        showAddBookmarkDialog = true
                                    }
                                },
                            )
                            HorizontalDivider(color = colors.glassBorder)
                            displayBookmarks.forEach { bookmark ->
                                val isSelected = DomainCookieHelper.domainMatches(currentUrl, bookmark.url)
                                DropdownMenuItem(
                                    modifier = Modifier.heightIn(min = 56.dp),
                                    text = {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(28.dp)
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(
                                                        if (isSelected) colors.primary else colors.primary.copy(alpha = 0.14f),
                                                    ),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = bookmark.iconLabel.ifBlank { bookmark.title.take(2) },
                                                    color = if (isSelected) Color.White else colors.primary,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                )
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = bookmark.title,
                                                    color = if (isSelected) colors.primary else colors.onBackground,
                                                    fontSize = 14.sp,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = DomainCookieHelper.extractHost(bookmark.url) ?: bookmark.url,
                                                    color = colors.onSurfaceMuted,
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .clip(CircleShape)
                                                    .clickable {
                                                        if (isIncognito) {
                                                            cookieBannerNotice = "無痕模式下不修改書籤"
                                                        } else {
                                                            scope.launch {
                                                                appContainer.repositories.bookmarks.deleteBookmark(bookmark.id)
                                                                cookieBannerNotice = "已移除常用網站：${bookmark.title}"
                                                            }
                                                        }
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "移除 ${bookmark.title}",
                                                    tint = colors.onSurfaceMuted.copy(alpha = 0.7f),
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        }
                                    },
                                    onClick = {
                                        showQuickSitesDropdown = false
                                        showToolsAndBookmarks = false
                                        navigateTo(bookmark.url)
                                    },
                                )
                            }
                            HorizontalDivider(color = colors.glassBorder)
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "補齊台灣常用預設網站",
                                        color = colors.onSurfaceMuted,
                                        fontSize = 14.sp,
                                    )
                                },
                                onClick = {
                                    showQuickSitesDropdown = false
                                    scope.launch {
                                        BrowserBookmarksDefaults.restoreMissingDefaults(
                                            appContainer.repositories.bookmarks,
                                            bookmarks,
                                        )
                                        cookieBannerNotice = "已補齊台灣常用網站清單"
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "更多工具",
                                        color = colors.onBackground,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Menu,
                                        contentDescription = null,
                                        tint = colors.onBackground,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                                onClick = {
                                    showQuickSitesDropdown = false
                                    showToolsAndBookmarks = true
                                },
                            )
                        }
                    }

                    // Collapsible Tools + Bookmarks Drawer (default collapsed in portrait)
                    // 關閉方式有三種：標題列右邊的 X、點抽屜外面的網頁區域（遮罩）、系統返回鍵。
                    // 之前只有抽屜內的功能按鈕會關它，點外面沒反應，才會卡住無法操作瀏覽器。
                    AnimatedVisibility(visible = showToolsAndBookmarks) {
                        FlowBoxGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 18.dp,
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "工具",
                                        color = colors.onBackground,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(start = 4.dp),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .clickable { showToolsAndBookmarks = false },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "關閉工具",
                                            tint = colors.onBackground,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                                // 上一頁 / 下一頁：頂欄精簡後移到這裡，維持 48dp 觸控目標與 14sp 標籤。
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(colors.trackBackground)
                                            .clickable(enabled = canGoBack) { webViewHolder.value?.goBack() }
                                            .padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                            contentDescription = "上一頁",
                                            tint = if (canGoBack) colors.onBackground else colors.onSurfaceMuted.copy(alpha = 0.4f),
                                            modifier = Modifier.size(24.dp),
                                        )
                                        Text(
                                            text = "上一頁",
                                            color = if (canGoBack) colors.onBackground else colors.onSurfaceMuted.copy(alpha = 0.4f),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(colors.trackBackground)
                                            .clickable(enabled = canGoForward) { webViewHolder.value?.goForward() }
                                            .padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                            contentDescription = "下一頁",
                                            tint = if (canGoForward) colors.onBackground else colors.onSurfaceMuted.copy(alpha = 0.4f),
                                            modifier = Modifier.size(24.dp),
                                        )
                                        Text(
                                            text = "下一頁",
                                            color = if (canGoForward) colors.onBackground else colors.onSurfaceMuted.copy(alpha = 0.4f),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    BrowserModeTogglePill(
                                        label = if (isAdBlockEnabled && blockedAdCount > 0) {
                                            "去廣告 ($blockedAdCount)"
                                        } else {
                                            "去廣告"
                                        },
                                        icon = Icons.Rounded.Block,
                                        active = isAdBlockEnabled,
                                        activeColor = colors.success,
                                        onClick = {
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
                                            cookieBannerNotice = if (next) "已開啟強效去廣告與彈窗攔截" else "已暫停廣告攔截"
                                        },
                                    )
                                    BrowserModeTogglePill(
                                        label = if (isIncognito) "無痕模式中" else "無痕模式",
                                        icon = Icons.Rounded.VisibilityOff,
                                        active = isIncognito,
                                        activeColor = incognitoAccent,
                                        onClick = { toggleIncognitoMode() },
                                    )
                                    BrowserModeTogglePill(
                                        label = "電腦版網頁",
                                        icon = Icons.Rounded.Computer,
                                        active = isDesktopMode,
                                        activeColor = colors.primary,
                                        onClick = { toggleDesktopMode() },
                                    )
                                    BrowserModeTogglePill(
                                        label = "影片全螢幕",
                                        icon = Icons.Rounded.Fullscreen,
                                        active = customFullscreen.isActive,
                                        activeColor = colors.primary,
                                        onClick = {
                                            showToolsAndBookmarks = false
                                            requestActiveVideoFullscreen()
                                        },
                                    )
                                    BrowserModeTogglePill(
                                        label = if (backgroundPlayEnabled) "背景播放中" else "背景播放",
                                        icon = Icons.Rounded.Headphones,
                                        active = backgroundPlayEnabled,
                                        activeColor = colors.success,
                                        onClick = {
                                            val next = !backgroundPlayEnabled
                                            onBackgroundPlayChanged(next)
                                            cookieBannerNotice = if (next) "已開啟背景播放保活（切頁 / 鎖屏不斷線）" else "已關閉背景播放"
                                        },
                                    )
                                    val loopIcon = when (playlistMode) {
                                        WebPlaylistMode.SEQUENTIAL -> Icons.Rounded.Repeat
                                        WebPlaylistMode.LIST_LOOP -> Icons.Rounded.Repeat
                                        WebPlaylistMode.SINGLE_LOOP -> Icons.Rounded.RepeatOne
                                        WebPlaylistMode.SHUFFLE -> Icons.Rounded.Shuffle
                                    }
                                    BrowserModeTogglePill(
                                        label = "模式：${playlistMode.label}",
                                        icon = loopIcon,
                                        active = playlistMode != WebPlaylistMode.SEQUENTIAL,
                                        activeColor = colors.primary,
                                        onClick = {
                                            val next = playlistMode.next()
                                            playlistMode = next
                                            playlistModeRef.set(next)
                                            webViewHolder.value?.evaluateJavascript(
                                                YouTubePlaylistScript.buildApplyModeJs(next),
                                                null,
                                            )
                                            cookieBannerNotice = "播放模式：${next.label}"
                                        },
                                    )
                                    BrowserModeTogglePill(
                                        label = "下一集/首",
                                        icon = Icons.Rounded.SkipNext,
                                        active = false,
                                        activeColor = colors.primary,
                                        onClick = {
                                            showToolsAndBookmarks = false
                                            webViewHolder.value?.evaluateJavascript(
                                                "window.__fbAdvancePlaylist && window.__fbAdvancePlaylist(true);",
                                                null,
                                            )
                                            cookieBannerNotice = "正在嘗試切換下一部"
                                        },
                                    )
                                    BrowserModeTogglePill(
                                        label = "網頁沉浸全螢幕",
                                        icon = Icons.Rounded.Fullscreen,
                                        active = isFullscreen,
                                        activeColor = colors.primary,
                                        onClick = {
                                            showToolsAndBookmarks = false
                                            onToggleFullscreen()
                                        },
                                    )
                                    if (isOnYouTubePage) {
                                        BrowserModeTogglePill(
                                            label = "切至 YouTube 專頁",
                                            icon = Icons.Rounded.PlayCircle,
                                            active = true,
                                            activeColor = colors.primary,
                                            onClick = {
                                                showToolsAndBookmarks = false
                                                onOpenInYouTubeTab(currentUrl)
                                            },
                                        )
                                    }
                                    BrowserModeTogglePill(
                                        label = if (isGrabbingImages) "掃描中..." else "抓取本頁圖片",
                                        icon = Icons.Rounded.Collections,
                                        active = showImageGrabberSheet || isGrabbingImages,
                                        activeColor = colors.primary,
                                        onClick = { grabImagesFromCurrentPage() },
                                    )
                                    BrowserModeTogglePill(
                                        label = if (detectedStreams.isNotEmpty()) "影音嗅探 (${detectedStreams.size})" else "影音嗅探",
                                        icon = Icons.Rounded.Radar,
                                        active = detectedStreams.isNotEmpty(),
                                        activeColor = colors.primary,
                                        onClick = { showStreamsSheet = true },
                                    )
                                    BrowserModeTogglePill(
                                        label = "解析下載此頁",
                                        icon = Icons.Rounded.Download,
                                        active = false,
                                        activeColor = colors.primary,
                                        onClick = { openDownloadSheetForUrl(currentUrl) },
                                    )
                                    BrowserModeTogglePill(
                                        label = if (isCurrentDomainSynced) "Cookie 已同步" else "同步 Cookie",
                                        icon = if (isCurrentDomainSynced) Icons.Rounded.VerifiedUser else Icons.Rounded.Shield,
                                        active = isCurrentDomainSynced,
                                        activeColor = Color(0xFF4ADE80),
                                        onClick = { syncCurrentPageCookies(showFeedback = true) },
                                    )
                                    BrowserModeTogglePill(
                                        label = "匯入 Cookie",
                                        icon = Icons.Rounded.Cookie,
                                        active = false,
                                        activeColor = colors.primary,
                                        onClick = {
                                            importCookieText = ""
                                            showImportCookieDialog = true
                                        },
                                    )
                                    BrowserModeTogglePill(
                                        label = "設定",
                                        icon = Icons.Rounded.Settings,
                                        active = false,
                                        activeColor = colors.primary,
                                        onClick = {
                                            showToolsAndBookmarks = false
                                            onOpenSettings()
                                        },
                                    )
                                }

                                val (platformBookmarks, customBookmarks) = remember(bookmarks) {
                                    BrowserBookmarksDefaults.partitionPlatformAndCustom(bookmarks)
                                }

                                Text(
                                    text = "各大平台",
                                    color = colors.onSurfaceMuted,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(start = 2.dp),
                                )
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    contentPadding = PaddingValues(horizontal = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    items(platformBookmarks, key = { it.id }) { bookmark ->
                                        val isSelected = DomainCookieHelper.domainMatches(currentUrl, bookmark.url)
                                        Surface(
                                            color = if (isSelected) colors.primary.copy(alpha = 0.22f) else colors.background.copy(alpha = 0.45f),
                                            shape = RoundedCornerShape(99.dp),
                                            modifier = Modifier
                                                .border(
                                                    width = 0.5.dp,
                                                    color = if (isSelected) colors.primary.copy(alpha = 0.65f) else colors.glassBorder,
                                                    shape = RoundedCornerShape(99.dp),
                                                )
                                                .clip(RoundedCornerShape(99.dp))
                                                .clickable {
                                                    showToolsAndBookmarks = false
                                                    navigateTo(bookmark.url)
                                                },
                                        ) {
                                            Text(
                                                text = bookmark.title,
                                                color = if (isSelected) colors.primary else colors.onBackground,
                                                fontSize = 14.sp,
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            )
                                        }
                                    }
                                }

                                if (customBookmarks.isNotEmpty()) {
                                    Text(
                                        text = "我的書籤（長按刪除）",
                                        color = colors.onSurfaceMuted,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(start = 2.dp),
                                    )
                                    LazyRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        contentPadding = PaddingValues(horizontal = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        items(customBookmarks, key = { it.id }) { bookmark ->
                                            val isSelected = DomainCookieHelper.domainMatches(currentUrl, bookmark.url)
                                            Surface(
                                                color = if (isSelected) colors.primary.copy(alpha = 0.22f) else colors.background.copy(alpha = 0.45f),
                                                shape = RoundedCornerShape(99.dp),
                                                modifier = Modifier
                                                    .border(
                                                        width = 0.5.dp,
                                                        color = if (isSelected) colors.primary.copy(alpha = 0.65f) else colors.glassBorder,
                                                        shape = RoundedCornerShape(99.dp),
                                                    )
                                                    .clip(RoundedCornerShape(99.dp))
                                                    .combinedClickable(
                                                        onClick = {
                                                            showToolsAndBookmarks = false
                                                            navigateTo(bookmark.url)
                                                        },
                                                        onLongClick = {
                                                            if (isIncognito) {
                                                                cookieBannerNotice = "無痕模式下不修改書籤"
                                                                return@combinedClickable
                                                            }
                                                            scope.launch {
                                                                appContainer.repositories.bookmarks.deleteBookmark(bookmark.id)
                                                                cookieBannerNotice = "已移除書籤：${bookmark.title}"
                                                            }
                                                        },
                                                    ),
                                            ) {
                                                Text(
                                                    text = bookmark.title,
                                                    color = if (isSelected) colors.primary else colors.onBackground,
                                                    fontSize = 14.sp,
                                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Full-Width Edge-to-Edge WebView Viewport (Box overlay prevents 2dp progress shift flicker)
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
                            initialIncognito = isIncognito,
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
                                if (addressInput != url) addressInput = url
                                if (!isLoading) isLoading = true
                                if (pageChanged) {
                                    lastSpaKey = nextKey
                                    blockedAdCount = 0
                                    sniffer.resetForPage(url)
                                }
                            },
                            onPageFinish = { url, canBack, canFwd ->
                                if (currentUrl != url) currentUrl = url
                                if (addressInput != url) addressInput = url
                                if (isLoading) isLoading = false
                                if (isPullRefreshing) isPullRefreshing = false
                                if (canGoBack != canBack) canGoBack = canBack
                                if (canGoForward != canFwd) canGoForward = canFwd
                                webViewHolder.value?.evaluateJavascript(
                                    YouTubePlaylistScript.buildApplyModeJs(playlistModeRef.get()),
                                    null,
                                )
                                if (!isIncognitoRef.get()) {
                                    runCatching { CookieManager.getInstance().flush() }
                                    val domain = DomainCookieHelper.normalizeSyncDomain(url)
                                    if (domain != null && domain in AUTO_SYNC_COOKIE_DOMAINS) {
                                        scope.launch { cookieSync.syncCookiesForUrl(url) }
                                    }
                                }
                            },
                            onHistoryUpdate = { url, canBack, canFwd ->
                                val nextKey = BrowserUserAgentHelper.normalizeSpaPageKey(url)
                                val pageChanged = nextKey.isNotEmpty() && nextKey != lastSpaKey
                                if (pageChanged) {
                                    lastSpaKey = nextKey
                                    currentUrl = url
                                    addressInput = url
                                    blockedAdCount = 0
                                    sniffer.resetForPage(url)
                                }
                                webViewHolder.value?.evaluateJavascript(
                                    YouTubePlaylistScript.buildApplyModeJs(playlistModeRef.get()),
                                    null,
                                )
                                if (canGoBack != canBack) canGoBack = canBack
                                if (canGoForward != canFwd) canGoForward = canFwd
                            },
                            onProgress = { progress ->
                                if (pageProgress != progress) pageProgress = progress
                                if (progress >= 100 && isLoading) isLoading = false
                            },
                            onTitle = { title ->
                                if (!title.isNullOrBlank() && pageTitle != title) pageTitle = title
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
                                if (!isIncognitoRef.get()) {
                                    runCatching { CookieManager.getInstance().flush() }
                                    syncCurrentPageCookies(showFeedback = false)
                                }
                                webViewHolder.value?.reload()
                            },
                        ).also { webView ->
                            webViewHolder.value = webView
                            webView.setOnTouchListener(gestureListener)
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
                        val fwd = webView.canGoForward()
                        if (canGoBack != back) canGoBack = back
                        if (canGoForward != fwd) canGoForward = fwd
                        if (!webView.settings.javaScriptCanOpenWindowsAutomatically) {
                            webView.settings.javaScriptCanOpenWindowsAutomatically = true
                        }
                    },
                )

                // 工具抽屜打開時，點網頁區域（抽屜外面）就關抽屜。遮罩放在 WebView 上面、
                // 其他浮動元件（進度條、更新提示）下面，抽屜打開時網頁點不到，但浮動元件還能用。
                if (showToolsAndBookmarks) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.35f))
                            .clickable { showToolsAndBookmarks = false },
                    )
                }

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

                // 下拉更新提示：顯示在網址列下方，頁面重新整理完成後自動消失。
                androidx.compose.animation.AnimatedVisibility(
                    visible = isPullRefreshing,
                    enter = fadeIn() + slideInVertically { -it / 2 },
                    exit = fadeOut() + slideOutVertically { -it / 2 },
                    modifier = Modifier.align(Alignment.TopCenter),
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
            }
        }

        // Transient Cookie / Bookmark / Mode Toast Banner
        AnimatedVisibility(
            visible = cookieBannerNotice != null,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = if (isFullscreen) 12.dp else 56.dp),
        ) {
            ToastBannerPill(text = cookieBannerNotice.orEmpty())
        }

        // In Fullscreen mode, show translucent corner pills for YouTube handoff, sniffer, Back (← 上一頁), and exit fullscreen
        if (isFullscreen) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isOnYouTubePage) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.62f),
                        shape = RoundedCornerShape(99.dp),
                        modifier = Modifier
                            .border(0.5.dp, colors.primary.copy(alpha = 0.65f), RoundedCornerShape(99.dp))
                            .clip(RoundedCornerShape(99.dp))
                            .clickable {
                                onToggleFullscreen()
                                onOpenInYouTubeTab(currentUrl)
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayCircle,
                                contentDescription = "切至 YouTube 專頁",
                                tint = colors.primary,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "YT專頁",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                softWrap = false,
                            )
                        }
                    }
                }
                if (detectedStreams.isNotEmpty()) {
                    Surface(
                        color = colors.primary.copy(alpha = 0.9f),
                        shape = RoundedCornerShape(99.dp),
                        modifier = Modifier.clickable { showStreamsSheet = true },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Radar,
                                contentDescription = "檢視嗅探影音",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "${detectedStreams.size}",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                Surface(
                    color = Color.Black.copy(alpha = 0.58f),
                    shape = RoundedCornerShape(99.dp),
                    modifier = Modifier
                        .border(0.5.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(99.dp))
                        .clip(RoundedCornerShape(99.dp))
                        .clickable(enabled = canGoBack) { webViewHolder.value?.goBack() },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "上一頁",
                            tint = if (canGoBack) Color.White else Color.White.copy(alpha = 0.4f),
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "上一頁",
                            color = if (canGoBack) Color.White else Color.White.copy(alpha = 0.4f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            softWrap = false,
                        )
                    }
                }
                Surface(
                    color = Color.Black.copy(alpha = 0.55f),
                    shape = CircleShape,
                    modifier = Modifier
                        .size(34.dp)
                        .border(0.5.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                        .clip(CircleShape)
                        .clickable(onClick = onToggleFullscreen),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.FullscreenExit,
                            contentDescription = "退出全螢幕",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        // 底部浮動區（非全螢幕時）：只留嗅探浮動條。
        // 底部留 44dp，避開主畫面共用的頁面圓點膠囊（在最底下）。
        // 已移除自動跳出的底部嗅探浮動條與右下角雷達鈕；改由懸浮選單「附加功能 → 解析影片」手動觸發。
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

    if (showImageGrabberSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val activeUserAgent = webViewHolder.value?.settings?.userAgentString
        ModalBottomSheet(
            onDismissRequest = { if (!isSavingGrabbedImages) showImageGrabberSheet = false },
            sheetState = sheetState,
            containerColor = colors.background,
            contentColor = colors.onBackground,
        ) {
            ImageGrabberSheetContent(
                images = grabbedImages,
                pageUrl = currentUrl,
                userAgent = activeUserAgent,
                isSaving = isSavingGrabbedImages,
                onToggleSelect = { imageId ->
                    grabbedImages = grabbedImages.map { img ->
                        if (img.id == imageId) img.copy(selected = !img.selected) else img
                    }
                },
                onToggleSelectAll = { selectAll ->
                    grabbedImages = grabbedImages.map { it.copy(selected = selectAll) }
                },
                onSaveSelected = { requestSaveSelectedImages() },
            )
        }
    }

    if (showAddBookmarkDialog) {
        AlertDialog(
            onDismissRequest = { showAddBookmarkDialog = false },
            containerColor = colors.surfaceElevated,
            titleContentColor = colors.onBackground,
            textContentColor = colors.onBackground,
            title = {
                Text("新增常用網站", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = bookmarkTitleDraft,
                        onValueChange = { bookmarkTitleDraft = it },
                        label = { Text("網站名稱（如：Bilibili、巴哈動畫瘋）", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = bookmarkUrlDraft,
                        onValueChange = { bookmarkUrlDraft = it },
                        label = { Text("網址", fontSize = 12.sp) },
                        placeholder = { Text("https://...", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val normalized = BrowserUrlFormatter.normalizeInput(bookmarkUrlDraft)
                        val host = DomainCookieHelper.extractHost(normalized) ?: "網站"
                        val title = bookmarkTitleDraft.trim().ifBlank { host }.take(24)
                        showAddBookmarkDialog = false
                        scope.launch {
                            appContainer.repositories.bookmarks.upsertBookmark(
                                BrowserBookmark(
                                    id = BrowserUrlFormatter.formatBookmarkId(normalized),
                                    title = title,
                                    url = normalized,
                                    iconLabel = title.take(2).uppercase(),
                                    createdAtMillis = System.currentTimeMillis(),
                                ),
                            )
                            cookieBannerNotice = "已加入常用網站：$title"
                        }
                    },
                ) {
                    Text("儲存", color = colors.primary, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddBookmarkDialog = false }) {
                    Text("取消", color = colors.onSurfaceMuted)
                }
            },
        )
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
                        cookieBannerNotice = "已匯入 ${result.domain} 共 ${result.cookiePairCount} 筆 Cookie，重新整理中"
                        webViewHolder.value?.reload()
                    } else {
                        cookieBannerNotice = "未偵測到有效 Cookie 格式"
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
private fun ImageGrabberSheetContent(
    images: List<GrabbedImageItem>,
    pageUrl: String,
    userAgent: String?,
    isSaving: Boolean,
    onToggleSelect: (String) -> Unit,
    onToggleSelectAll: (Boolean) -> Unit,
    onSaveSelected: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val context = LocalContext.current
    val selectedCount = remember(images) { images.count { it.selected } }
    val allSelected = selectedCount == images.size && images.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "抓取本頁圖片 (${images.size})",
                    color = colors.onBackground,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "已過濾 <150px 小圖示與廣告追蹤圖 · 已選 $selectedCount 張",
                    color = colors.onSurfaceMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(
                enabled = !isSaving,
                onClick = { onToggleSelectAll(!allSelected) },
            ) {
                Text(
                    text = if (allSelected) "取消全選" else "全選",
                    color = colors.primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 180.dp, max = 380.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(images, key = { it.id }) { item ->
                val cookieHeader = remember(item.url) {
                    runCatching { CookieManager.getInstance().getCookie(item.url) }.getOrNull()
                }
                val imageRequest = remember(item.url, pageUrl, userAgent, cookieHeader) {
                    ImageRequest.Builder(context)
                        .data(item.url)
                        .apply {
                            if (!userAgent.isNullOrBlank()) addHeader("User-Agent", userAgent)
                            if (BrowserUrlFormatter.isAllowedWebViewUrl(pageUrl)) addHeader("Referer", pageUrl)
                            if (!cookieHeader.isNullOrBlank()) addHeader("Cookie", cookieHeader)
                        }
                        .crossfade(true)
                        .build()
                }

                Box(
                    modifier = Modifier
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.glassSurface)
                        .border(
                            width = if (item.selected) 2.dp else 0.5.dp,
                            color = if (item.selected) colors.primary else colors.glassBorder,
                            shape = RoundedCornerShape(14.dp),
                        )
                        .clickable(enabled = !isSaving) { onToggleSelect(item.id) },
                ) {
                    AsyncImage(
                        model = imageRequest,
                        contentDescription = item.alt.ifBlank { "網頁圖片" },
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )

                    if (!item.selected) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.35f)),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(
                                if (item.selected) colors.primary else Color.Black.copy(alpha = 0.45f),
                            )
                            .border(1.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (item.selected) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "已選取",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    if (item.width > 0 && item.height > 0) {
                        Text(
                            text = "${item.width}×${item.height}",
                            color = Color.White,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = 0.58f))
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }

        if (isSaving) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(
                    color = colors.primary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "正在儲存 $selectedCount 張圖片至 Pictures/FlowBox...",
                    color = colors.onSurfaceMuted,
                    fontSize = 13.sp,
                )
            }
        } else {
            FlowBoxGlassPillButton(
                text = "儲存至 Pictures/FlowBox ($selectedCount)",
                icon = Icons.Rounded.Download,
                isPrimary = true,
                enabled = selectedCount > 0,
                onClick = onSaveSelected,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}


/**
 * 網址列圖示按鈕：40dp 觸控目標，20dp 圖示。三顆按鈕（清除、重新整理、下拉選單）
 * 全部保留，只把按鈕改窄、間距改小，讓中間顯示網址的空間變大；網址列高度 48dp、
 * 鎖頭圖示、下拉選單功能都不動。
 */
@Composable
private fun AddressBarIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color? = null,
) {
    val colors = LocalFlowBoxColors.current
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint ?: colors.onBackground,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * WebView 觸控手勢辨識：左右滑切換分頁、從頂端往下拉強制更新。
 * 換頁判定在放開手指（ACTION_UP）時才做，且一律回傳 false，不攔截事件，
 * WebView 原本的捲動、點擊、長按都不受影響。
 * 左右滑只有在網頁無法再往該方向水平捲動時才視為切換分頁，避免與網頁內的橫向捲動衝突；
 * 下拉更新只有在手勢開始時頁面已在最頂端（scrollY == 0）時才觸發。
 * 手指移動時也會回報即時進度（onDragProgress：位移／120dp 門檻，0f..1f；
 * direction 為 1 表示正往左滑、-1 表示正往右滑），供主畫面「正在切換到 X」
 * 提示膠囊跟著手指淡入；放開後沒換頁時回報 onDragCancelled，提示膠囊再淡出。
 * internal：YouTube 分頁共用同一個辨識器（左右滑切換分頁＋下拉更新）。
 */
internal class BrowserWebViewGestureListener(
    private val density: Float,
    private val onSwipeLeft: () -> Unit,
    private val onSwipeRight: () -> Unit,
    private val onPullRefresh: () -> Unit,
    private val onDragProgress: (Float, Int) -> Unit = { _, _ -> },
    private val onDragCancelled: () -> Unit = {},
) : View.OnTouchListener {
    private var downX = 0f
    private var downY = 0f
    private var startScrollY = 0
    private var gestureHandled = false
    private var dragProgressReported = false

    override fun onTouch(view: View, event: MotionEvent): Boolean {
        val webView = view as? WebView ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                startScrollY = webView.scrollY
                gestureHandled = false
                dragProgressReported = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // 多指觸控（例如雙指縮放）不視為手勢
                gestureHandled = true
                if (dragProgressReported) {
                    dragProgressReported = false
                    onDragCancelled()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (gestureHandled) return false
                val dx = event.x - downX
                val dy = event.y - downY
                val dxAbs = abs(dx)
                val dyAbs = abs(dy)
                // 只有水平為主、且網頁無法再往該方向水平捲動時，才算是往換頁方向滑。
                if (dxAbs > 2f * dyAbs && dxAbs > 0f) {
                    val canScrollFurther = webView.canScrollHorizontally(if (dx < 0) 1 else -1)
                    if (!canScrollFurther) {
                        val progress = (dxAbs / (120f * density)).coerceIn(0f, 1f)
                        if (progress > 0f) {
                            dragProgressReported = true
                            onDragProgress(progress, if (dx < 0) 1 else -1)
                        }
                    } else if (dragProgressReported) {
                        // 滑進了還能水平捲動的區域：不再是換頁方向，提示膠囊淡出。
                        dragProgressReported = false
                        onDragCancelled()
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (gestureHandled) return false
                gestureHandled = true
                val dx = event.x - downX
                val dy = event.y - downY
                val swipeThresholdPx = 120f * density
                val dxAbs = abs(dx)
                val dyAbs = abs(dy)
                if (dy > swipeThresholdPx && dyAbs > 2f * dxAbs && startScrollY == 0) {
                    onPullRefresh()
                    if (dragProgressReported) {
                        dragProgressReported = false
                        onDragCancelled()
                    }
                } else if (dxAbs > swipeThresholdPx && dxAbs > 2f * dyAbs) {
                    val canScrollFurther = webView.canScrollHorizontally(if (dx < 0) 1 else -1)
                    if (!canScrollFurther) {
                        // 換頁成功：主畫面會把手指進度歸 0，改由過場提示接手。
                        dragProgressReported = false
                        if (dx < 0) onSwipeLeft() else onSwipeRight()
                    } else if (dragProgressReported) {
                        dragProgressReported = false
                        onDragCancelled()
                    }
                } else if (dragProgressReported) {
                    // 放開了但位移不夠換頁：提示膠囊淡出，不是突然不見。
                    dragProgressReported = false
                    onDragCancelled()
                }
            }
        }
        return false
    }
}
