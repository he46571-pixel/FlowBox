package com.flowbox.feature.browser

import com.flowbox.core.data.di.InMemoryFlowBoxRepositories
import com.flowbox.core.data.security.InMemoryCredentialStore
import com.flowbox.core.model.BrowserBookmark
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserFeaturesTest {

    @Test
    fun `adblocker blocks ad hosts subdomains and popups while allowing media CDNs`() {
        assertTrue(BrowserAdBlocker.isAdHost("doubleclick.net"))
        assertTrue(BrowserAdBlocker.isAdHost("googleads.g.doubleclick.net"))
        assertTrue(BrowserAdBlocker.isAdHost("pagead2.googlesyndication.com"))
        assertTrue(BrowserAdBlocker.isAdHost("popads.net"))
        assertTrue(BrowserAdBlocker.isAdHost("ads.example.com"))
        assertTrue(BrowserAdBlocker.isAdHost("tracker.mediacorp.org"))

        assertFalse(BrowserAdBlocker.isAdHost("m.youtube.com"))
        assertFalse(BrowserAdBlocker.isAdHost("rr1---sn-4g5e6nsz.googlevideo.com"))
        assertFalse(BrowserAdBlocker.isAdHost("upos-sz-mirrorcos.bilivideo.com"))
        assertFalse(BrowserAdBlocker.isAdHost("i.ytimg.com"))
        assertFalse(BrowserAdBlocker.isAdHost("m.bilibili.com"))

        assertTrue(BrowserAdBlocker.shouldBlockRequest("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"))
        assertTrue(BrowserAdBlocker.shouldBlockRequest("https://example.com/adserver/banner.js", isForMainFrame = false))
        assertFalse(BrowserAdBlocker.shouldBlockRequest("https://cdn.example.com/videos/episode_01.mp4", isForMainFrame = false))

        assertTrue(BrowserAdBlocker.shouldBlockPopup("https://popcash.net/popunder?id=9", "https://example.com"))
        assertTrue(BrowserAdBlocker.shouldBlockPopup("intent://open/#Intent;end", "https://example.com"))
        assertTrue(BrowserAdBlocker.shouldBlockPopup("", "https://example.com"))
        assertFalse(BrowserAdBlocker.shouldBlockPopup("https://m.bilibili.com/video/BV1xx411c7mD", "https://m.bilibili.com"))
    }

    @Test
    fun `desktop user agent helper switches cleanly between mobile and desktop`() {
        val mobileUa =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP1A) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/129.0.6668.100 Mobile Safari/537.36"

        val desktopUa = BrowserUserAgentHelper.resolveUserAgent(mobileUa, isDesktopMode = true)
        assertTrue(BrowserUserAgentHelper.isDesktopUserAgent(desktopUa))
        assertTrue(desktopUa.contains("Chrome/129.0.6668.100"))
        assertFalse(desktopUa.contains("Mobile"))
        assertFalse(desktopUa.contains("Android"))

        val revertedUa = BrowserUserAgentHelper.resolveUserAgent(mobileUa, isDesktopMode = false)
        assertEquals(mobileUa, revertedUa)
        assertFalse(BrowserUserAgentHelper.isDesktopUserAgent(revertedUa))

        val fallbackDesktop = BrowserUserAgentHelper.buildDesktopUserAgent(null)
        assertEquals(BrowserUserAgentHelper.DESKTOP_CHROME_UA, fallbackDesktop)
        assertTrue(BrowserUserAgentHelper.isDesktopUserAgent(fallbackDesktop))
    }

    @Test
    fun `google auth login temporarily switches desktop UA to clean mobile chrome UA and restores on youtube`() {
        val webViewMobileUa =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/130.0.6723.58 Mobile Safari/537.36"

        assertTrue(BrowserUserAgentHelper.isGoogleAuthUrl("https://accounts.google.com/v3/signin/identifier"))
        assertTrue(BrowserUserAgentHelper.isGoogleAuthUrl("https://accounts.youtube.com/accounts/SetSID"))
        assertTrue(BrowserUserAgentHelper.isGoogleAuthUrl("https://myaccount.google.com/"))
        assertTrue(BrowserUserAgentHelper.isGoogleAuthUrl("https://apis.google.com/js/api.js"))
        assertTrue(BrowserUserAgentHelper.isGoogleAuthUrl("https://gsi.gstatic.com/gsi/client"))
        assertFalse(BrowserUserAgentHelper.isGoogleAuthUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))

        val authUa = BrowserUserAgentHelper.resolveEffectiveUserAgent(
            defaultMobileUserAgent = webViewMobileUa,
            isDesktopMode = true,
            targetUrl = "https://accounts.google.com/o/oauth2/v2/auth",
        )
        assertFalse(authUa.contains("; wv"))
        assertFalse(authUa.contains("Version/4.0"))
        assertFalse(authUa.contains("Windows NT"))
        assertTrue(authUa.contains("Android"))
        assertTrue(authUa.contains("Chrome/130.0.6723.58"))

        val restoredDesktopUa = BrowserUserAgentHelper.resolveEffectiveUserAgent(
            defaultMobileUserAgent = webViewMobileUa,
            isDesktopMode = true,
            targetUrl = "https://www.youtube.com/",
        )
        assertTrue(BrowserUserAgentHelper.isDesktopUserAgent(restoredDesktopUa))
        assertTrue(restoredDesktopUa.contains("Windows NT"))

        // AdBlock & popup rules must never block Google Auth
        assertFalse(BrowserAdBlocker.shouldBlockRequest("https://accounts.google.com/ServiceLogin", isForMainFrame = true))
        assertFalse(BrowserAdBlocker.shouldBlockRequest("https://gsi.gstatic.com/gsi/client", isForMainFrame = false))
        assertFalse(BrowserAdBlocker.shouldBlockPopup("https://accounts.google.com/v3/signin", "https://www.youtube.com/"))
    }

    @Test
    fun `spa page key normalization deduplicates volatile params while separating video ids`() {
        val base = BrowserUserAgentHelper.normalizeSpaPageKey("https://www.youtube.com/watch?v=abc123&t=45s#comments")
        val sameVideo = BrowserUserAgentHelper.normalizeSpaPageKey("https://www.youtube.com/watch?v=abc123&feature=share")
        val otherVideo = BrowserUserAgentHelper.normalizeSpaPageKey("https://www.youtube.com/watch?v=xyz999")

        assertEquals(base, sameVideo)
        assertFalse(base == otherVideo)
    }

    @Test
    fun `image URL resolver and srcset parser pick highest resolution safe http URL`() {
        val baseUrl = "https://gallery.example.com/post/42"

        assertEquals(
            "https://gallery.example.com/images/hero.jpg",
            BrowserImageFilter.resolveImageUrl("/images/hero.jpg", baseUrl),
        )
        assertEquals(
            "https://cdn.example.com/pic.webp",
            BrowserImageFilter.resolveImageUrl("//cdn.example.com/pic.webp", baseUrl),
        )
        assertNull(BrowserImageFilter.resolveImageUrl("data:image/png;base64,AAAA", baseUrl))
        assertNull(BrowserImageFilter.resolveImageUrl("javascript:alert(1)", baseUrl))
        assertNull(BrowserImageFilter.resolveImageUrl("blob:https://gallery.example.com/123", baseUrl))

        val srcset = "https://cdn.example.com/cdn-cgi/image,width=320/a.jpg 320w, https://cdn.example.com/cdn-cgi/image,width=1600/a.jpg 1600w"
        assertEquals(
            "https://cdn.example.com/cdn-cgi/image,width=1600/a.jpg",
            BrowserImageFilter.pickBestSrcsetUrl(srcset, baseUrl),
        )

        val densitySrcset = "/img/thumb.png 1x, /img/thumb@2x.png 2x"
        assertEquals(
            "https://gallery.example.com/img/thumb@2x.png",
            BrowserImageFilter.pickBestSrcsetUrl(densitySrcset, baseUrl),
        )
    }

    @Test
    fun `image filter removes small icons badges trackers and deduplicates results`() {
        val pageUrl = "https://example.com/gallery"
        val raw = listOf(
            RawExtractedImage(url = "https://example.com/small_icon.png", width = 64, height = 64),
            RawExtractedImage(url = "https://example.com/thin_banner.jpg", width = 728, height = 90),
            RawExtractedImage(url = "https://example.com/assets/logo.svg", width = 0, height = 0),
            RawExtractedImage(url = "https://example.com/favicon.ico", width = 0, height = 0),
            RawExtractedImage(url = "https://example.com/pixel.gif?w=1", width = 0, height = 0),
            RawExtractedImage(url = "https://doubleclick.net/ad_banner.jpg", width = 800, height = 600),
            RawExtractedImage(url = "https://example.com/avatar.jpg?w=48", width = 0, height = 0),
            RawExtractedImage(
                url = "/photos/pic1_small.jpg",
                srcset = "/photos/pic1_small.jpg 400w, /photos/pic1_hd.jpg 1920w",
                width = 400,
                height = 300,
                alt = "Main photo",
            ),
            RawExtractedImage(
                url = "https://example.com/photos/pic1_hd.jpg",
                width = 1920,
                height = 1080,
                alt = "Main photo HD",
            ),
            RawExtractedImage(
                url = "https://cdn.example.com/art/cover.webp",
                width = 800,
                height = 1200,
            ),
        )

        val filtered = BrowserImageFilter.filterAndNormalizeImages(raw, pageUrl)
        assertEquals(2, filtered.size)
        assertEquals("https://example.com/photos/pic1_hd.jpg", filtered[0].url)
        assertEquals(1920, filtered[0].width)
        assertEquals(1080, filtered[0].height)
        assertEquals("https://cdn.example.com/art/cover.webp", filtered[1].url)
    }

    @Test
    fun `image extension and mime inference handles content types and query urls`() {
        assertEquals("webp", BrowserImageFilter.inferFileExtension("https://cdn.example.com/img?id=9", "image/webp; charset=utf-8"))
        assertEquals("png", BrowserImageFilter.inferFileExtension("https://cdn.example.com/pic.png?token=abc", null))
        assertEquals("jpg", BrowserImageFilter.inferFileExtension("https://cdn.example.com/photo.jpeg", null))
        assertEquals("image/png", BrowserImageFilter.inferMimeType("png"))
        assertEquals("image/jpeg", BrowserImageFilter.inferMimeType("jpg"))
    }

    @Test
    fun `mobile youtube strips webview token and expanded google auth hosts are preserved`() {
        val webViewMobileUa =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/130.0.6723.58 Mobile Safari/537.36"
        val mobileYtUa = BrowserUserAgentHelper.resolveEffectiveUserAgent(
            defaultMobileUserAgent = webViewMobileUa,
            isDesktopMode = false,
            targetUrl = "https://m.youtube.com/",
        )
        assertFalse(mobileYtUa.contains("; wv"))
        assertFalse(mobileYtUa.contains("Version/4.0"))
        assertTrue(mobileYtUa.contains("Chrome/130.0.6723.58"))

        assertTrue(BrowserUserAgentHelper.isGoogleAuthUrl("https://accounts.google.com.tw/ServiceLogin"))
        assertTrue(BrowserUserAgentHelper.isGoogleAuthUrl("https://consent.youtube.com/ml"))
        assertTrue(BrowserUserAgentHelper.isGoogleAuthUrl("https://ssl.gstatic.com/accounts/ui/logo.png"))
        assertFalse(BrowserAdBlocker.shouldBlockPopup("https://accounts.google.com.tw/v3/signin", "https://www.youtube.com/"))
    }

    @Test
    fun `taiwan default bookmarks seed and upgrade legacy installations while cookie import parses formats`() = runTest {
        val repos = InMemoryFlowBoxRepositories()
        // Legacy 4-bookmark setup upgrades automatically to full Taiwan quick-sites list
        listOf("preset_youtube", "preset_bilibili", "preset_x", "preset_ig").forEach { id ->
            repos.bookmarks.upsertBookmark(BrowserBookmark(id = id, title = id, url = "https://example.com/$id"))
        }
        BrowserBookmarksDefaults.seedIfEmpty(repos.bookmarks, repos.bookmarks.observeBookmarks().first())
        val upgraded = repos.bookmarks.observeBookmarks().first()
        assertTrue(upgraded.any { it.url.contains("facebook.com") })
        assertTrue(upgraded.any { it.url.contains("ani.gamer.com.tw") })
        assertTrue(upgraded.any { it.url.contains("ptt.cc") })

        val sync = WebViewCookieSync(repos.cookies, InMemoryCredentialStore())
        val netscape = """
            # Netscape HTTP Cookie File
            .youtube.com	TRUE	/	TRUE	0	SID	sid_val_1
            .youtube.com	TRUE	/	TRUE	0	HSID	hsid_val_2
        """.trimIndent()
        val injected = mutableListOf<Pair<String, String>>()
        val res = sync.importCookiesForUrl("https://www.youtube.com/", netscape) { target, pair ->
            injected += target to pair
        }
        assertTrue(res?.synced == true)
        assertEquals(2, res?.cookiePairCount)
        assertTrue(injected.any { it.first == "https://m.youtube.com/" && it.second.startsWith("SID=sid_val_1") })
    }

    @Test
    fun `desktop mode rewrites mobile youtube bilibili facebook twitch urls cleanly without touching auth`() {
        assertEquals(
            "https://www.youtube.com/watch?v=abc123&app=desktop",
            BrowserUserAgentHelper.rewriteUrlForDesktopMode(
                "https://m.youtube.com/watch?v=abc123",
                isDesktopMode = true,
            ),
        )
        assertEquals(
            "https://m.youtube.com/watch?v=abc123",
            BrowserUserAgentHelper.rewriteUrlForDesktopMode(
                "https://www.youtube.com/watch?v=abc123&app=desktop",
                isDesktopMode = false,
            ),
        )
        assertEquals(
            "https://www.bilibili.com/video/BV1xx411c7mD",
            BrowserUserAgentHelper.rewriteUrlForDesktopMode(
                "https://m.bilibili.com/video/BV1xx411c7mD",
                isDesktopMode = true,
            ),
        )
        assertEquals(
            "https://m.facebook.com/",
            BrowserUserAgentHelper.rewriteUrlForDesktopMode(
                "https://www.facebook.com/",
                isDesktopMode = false,
            ),
        )
        assertEquals(
            "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fm.youtube.com",
            BrowserUserAgentHelper.rewriteUrlForDesktopMode(
                "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fm.youtube.com",
                isDesktopMode = true,
            ),
        )
    }

    @Test
    fun `youtube immersive helpers detect urls map tabs and append seek seconds cleanly`() {
        assertTrue(BrowserUserAgentHelper.isYouTubeUrl("https://m.youtube.com/"))
        assertTrue(BrowserUserAgentHelper.isYouTubeUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertTrue(BrowserUserAgentHelper.isYouTubeUrl("https://youtu.be/dQw4w9WgXcQ"))
        assertFalse(BrowserUserAgentHelper.isYouTubeUrl("https://accounts.youtube.com/accounts/SetSID"))
        assertFalse(BrowserUserAgentHelper.isYouTubeUrl("https://m.bilibili.com/"))

        assertTrue(BrowserUserAgentHelper.isYouTubeWatchOrShortsUrl("https://m.youtube.com/watch?v=abc123"))
        assertTrue(BrowserUserAgentHelper.isYouTubeWatchOrShortsUrl("https://www.youtube.com/shorts/xyz789"))
        assertTrue(BrowserUserAgentHelper.isYouTubeWatchOrShortsUrl("https://youtu.be/xyz789"))
        assertFalse(BrowserUserAgentHelper.isYouTubeWatchOrShortsUrl("https://m.youtube.com/feed/subscriptions"))

        assertEquals(
            "https://m.youtube.com/shorts",
            BrowserUserAgentHelper.youtubeTabTargetUrl(BrowserUserAgentHelper.YouTubeNavTab.SHORTS, isDesktopMode = false),
        )
        assertEquals(
            "https://www.youtube.com/feed/subscriptions?app=desktop",
            BrowserUserAgentHelper.youtubeTabTargetUrl(BrowserUserAgentHelper.YouTubeNavTab.SUBSCRIPTIONS, isDesktopMode = true),
        )
        assertEquals(
            "https://m.youtube.com/feed/library",
            BrowserUserAgentHelper.youtubeTabTargetUrl(BrowserUserAgentHelper.YouTubeNavTab.YOU, isDesktopMode = false),
        )
        assertEquals(
            "https://www.youtube.com/feed/you?app=desktop",
            BrowserUserAgentHelper.youtubeTabTargetUrl(BrowserUserAgentHelper.YouTubeNavTab.YOU, isDesktopMode = true),
        )
        assertEquals(
            BrowserUserAgentHelper.YouTubeNavTab.YOU,
            BrowserUserAgentHelper.detectActiveYouTubeTab("https://m.youtube.com/feed/library"),
        )
        val reordered = BrowserBookmarksDefaults.orderWithYouTubeFirst(
            listOf(
                BrowserBookmark(id = "custom_1", title = "Custom", url = "https://example.com", createdAtMillis = 999_999L),
                BrowserBookmark(id = "preset_bilibili", title = "B站", url = "https://m.bilibili.com", createdAtMillis = 15_000L),
                BrowserBookmark(id = "preset_youtube", title = "YouTube", url = "https://m.youtube.com", createdAtMillis = 16_000L),
            ),
        )
        assertEquals("preset_youtube", reordered.first().id)

        val (platforms, custom) = BrowserBookmarksDefaults.partitionPlatformAndCustom(
            listOf(
                BrowserBookmark(id = "custom_1", title = "My Song", url = "https://m.youtube.com/watch?v=1", createdAtMillis = 999_999L),
                BrowserBookmark(id = "preset_bilibili", title = "B站", url = "https://m.bilibili.com", createdAtMillis = 15_000L),
                BrowserBookmark(id = "preset_youtube", title = "YouTube", url = "https://m.youtube.com", createdAtMillis = 16_000L),
            ),
        )
        assertEquals(listOf("preset_youtube", "preset_bilibili"), platforms.map { it.id })
        assertEquals(listOf("custom_1"), custom.map { it.id })
        assertEquals(
            BrowserUserAgentHelper.YouTubeNavTab.NOTIFICATIONS,
            BrowserUserAgentHelper.detectActiveYouTubeTab("https://m.youtube.com/notifications"),
        )
        assertEquals(
            "https://m.youtube.com/watch?v=abc123&t=42s",
            BrowserUserAgentHelper.appendSeekSecondsToYouTubeUrl("https://m.youtube.com/watch?v=abc123&t=10s", 42L),
        )
    }

    @Test
    fun `enhanced youtube adblock blocks ad endpoints and ad streams while allowing video playback and auth`() {
        assertTrue(BrowserAdBlocker.shouldBlockRequest("https://www.youtube.com/api/stats/ads?ns=yt"))
        assertTrue(BrowserAdBlocker.shouldBlockRequest("https://m.youtube.com/ptracking?video_id=xyz"))
        assertTrue(BrowserAdBlocker.shouldBlockRequest("https://www.youtube.com/get_midroll_info?ei=abc"))
        assertTrue(BrowserAdBlocker.shouldBlockRequest("https://rr1---sn.googlevideo.com/videoplayback?itag=18&source=yt_ad"))
        assertTrue(BrowserAdBlocker.shouldBlockRequest("https://rr2---sn.googlevideo.com/videoplayback?itag=22&oad=123"))
        assertTrue(BrowserAdBlocker.isAdHost("ads.youtube.com"))
        assertTrue(BrowserAdBlocker.isAdHost("dable.io"))

        assertFalse(BrowserAdBlocker.shouldBlockRequest("https://rr1---sn.googlevideo.com/videoplayback?itag=18&source=youtube"))
        assertFalse(BrowserAdBlocker.shouldBlockRequest("https://www.youtube.com/api/stats/watchtime?ns=yt"))
        assertFalse(BrowserAdBlocker.shouldBlockRequest("https://accounts.google.com/v3/signin"))
    }

    @Test
    fun `desktop viewport js enables pinch zoom without re-locking scale and exit fix clears portrait left edge`() {
        assertTrue(DESKTOP_VIEWPORT_JS.contains("user-scalable=yes"))
        assertTrue(DESKTOP_VIEWPORT_JS.contains("touch-action: pan-x pan-y pinch-zoom"))
        assertTrue(DESKTOP_VIEWPORT_JS.contains("flowboxInit"))
        assertTrue(FULLSCREEN_EXIT_LAYOUT_FIX_JS.contains("scrollLeft = 0"))
        assertTrue(FULLSCREEN_EXIT_LAYOUT_FIX_JS.contains("@media (orientation: portrait)"))
        assertTrue(FULLSCREEN_EXIT_LAYOUT_FIX_JS.contains("padding-left: 0 !important"))
    }

    @Test
    fun `youtube high quality js targets 1080p and 720p defaults`() {
        assertTrue(YOUTUBE_HIGH_QUALITY_JS.contains("hd1080"))
        assertTrue(YOUTUBE_HIGH_QUALITY_JS.contains("hd720"))
        assertTrue(YOUTUBE_HIGH_QUALITY_JS.contains("setPlaybackQualityRange"))
        assertTrue(YOUTUBE_HIGH_QUALITY_JS.contains("yt-player-quality"))
    }

    @Test
    fun `youtube playlist mode js and sleep timer cycle cleanly`() {
        assertEquals(WebPlaylistMode.LIST_LOOP, WebPlaylistMode.SEQUENTIAL.next())
        assertEquals(WebPlaylistMode.SINGLE_LOOP, WebPlaylistMode.LIST_LOOP.next())
        assertEquals(WebPlaylistMode.SHUFFLE, WebPlaylistMode.SINGLE_LOOP.next())
        assertEquals(WebPlaylistMode.SEQUENTIAL, WebPlaylistMode.SHUFFLE.next())

        val shuffleJs = YouTubePlaylistScript.buildApplyModeJs(WebPlaylistMode.SHUFFLE)
        assertTrue(shuffleJs.contains("window.__fbPlaylistMode = 'shuffle'"))
        assertTrue(shuffleJs.contains("window.__fbAdvancePlaylist"))
        assertTrue(shuffleJs.contains("__fbPlaylistEndedHooked"))

        assertEquals(WebSleepTimerOption.MIN_15, WebSleepTimerOption.OFF.next())
        assertEquals(WebSleepTimerOption.END_OF_VIDEO, WebSleepTimerOption.MIN_60.next())
        assertEquals(WebSleepTimerOption.OFF, WebSleepTimerOption.END_OF_VIDEO.next())
    }

    @Test
    fun `multi platform playlist and fullscreen helper scripts support non youtube html5 videos`() {
        val singleLoopJs = YouTubePlaylistScript.buildApplyModeJs(WebPlaylistMode.SINGLE_LOOP)
        assertTrue(singleLoopJs.contains("bpx-player-ctrl-next"))
        assertTrue(singleLoopJs.contains("clickGenericNext"))
        assertTrue(singleLoopJs.contains("window.__fbPlaylistMode === 'single_loop'"))

        val fullscreenJs = YouTubePlaylistScript.REQUEST_ACTIVE_VIDEO_FULLSCREEN_JS
        assertTrue(fullscreenJs.contains("querySelectorAll('video')"))
        assertTrue(fullscreenJs.contains("requestFullscreen"))
        assertTrue(fullscreenJs.contains("webkitEnterFullscreen"))
    }
}
