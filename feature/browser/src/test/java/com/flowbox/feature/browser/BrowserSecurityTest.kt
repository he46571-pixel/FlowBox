package com.flowbox.feature.browser

import com.flowbox.core.data.di.InMemoryFlowBoxRepositories
import com.flowbox.core.data.security.InMemoryCredentialStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserSecurityTest {

    @Test
    fun `isAllowedWebViewUrl allows only http and https with valid host`() {
        assertTrue(BrowserUrlFormatter.isAllowedWebViewUrl("https://m.youtube.com/watch?v=123"))
        assertTrue(BrowserUrlFormatter.isAllowedWebViewUrl("http://nas.local:5000/"))

        assertFalse(BrowserUrlFormatter.isAllowedWebViewUrl("javascript:alert(1)"))
        assertFalse(BrowserUrlFormatter.isAllowedWebViewUrl("file:///etc/passwd"))
        assertFalse(BrowserUrlFormatter.isAllowedWebViewUrl("content://com.flowbox.app.fileprovider/files/a"))
        assertFalse(BrowserUrlFormatter.isAllowedWebViewUrl("data:text/html,<script>alert(1)</script>"))
        assertFalse(BrowserUrlFormatter.isAllowedWebViewUrl("intent://scan/#Intent;end"))
        assertFalse(BrowserUrlFormatter.isAllowedWebViewUrl("https://example.com/\r\nInjected"))
        assertFalse(BrowserUrlFormatter.isAllowedWebViewUrl("https:///no-host"))
    }

    @Test
    fun `normalizeInput neutralizes dangerous schemes into safe search queries`() {
        val jsResult = BrowserUrlFormatter.normalizeInput("javascript:alert(document.cookie)")
        assertTrue(jsResult.startsWith("https://www.google.com/search?q="))
        assertTrue(BrowserUrlFormatter.isAllowedWebViewUrl(jsResult))

        val fileResult = BrowserUrlFormatter.normalizeInput("file:///data/data/com.flowbox.app/databases/flowbox.db")
        assertTrue(fileResult.startsWith("https://www.google.com/search?q="))
        assertTrue(BrowserUrlFormatter.isAllowedWebViewUrl(fileResult))

        val domainResult = BrowserUrlFormatter.normalizeInput("bilibili.com/video/BV123")
        assertTrue(domainResult == "https://bilibili.com/video/BV123")
    }

    @Test
    fun `cookie sync refuses non-http schemes`() = runTest {
        val repos = InMemoryFlowBoxRepositories()
        val store = InMemoryCredentialStore()
        val sync = WebViewCookieSync(
            cookieRepository = repos.cookies,
            credentialStore = store,
            cookieReader = { "SESSION=secret" },
        )
        assertNull(sync.syncCookiesForUrl("file:///etc/hosts"))
        assertNull(sync.syncCookiesForUrl("javascript:alert(1)"))
        assertNull(sync.syncCookiesForUrl("content://settings/secure"))
    }

    @Test
    fun `normalizeInput extracts shared urls from mixed share text and sniffer detects mkv flac`() {
        val sharedText = "【超好看推薦】點這裡看完整影片 https://b23.tv/BV1xx411c7mD，複製打開！"
        val extracted = BrowserUrlFormatter.normalizeInput(sharedText)
        assertTrue(extracted == "https://b23.tv/BV1xx411c7mD")

        val sniffer = MediaUrlSniffer()
        val mkv = sniffer.inspectRequest("https://cdn.example.com/videos/movie.mkv")
        val flac = sniffer.inspectRequest("https://cdn.example.com/audio/song.flac")
        assertTrue(mkv != null)
        assertTrue(flac != null)
    }
}
