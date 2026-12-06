package com.flowbox.feature.browser

import com.flowbox.core.data.repository.InMemoryBookmarkRepository
import com.flowbox.core.data.repository.InMemoryCookieRepository
import com.flowbox.core.data.security.InMemoryCredentialStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewCookieSyncTest {

    @Test
    fun `syncs non-empty cookies into repository and encrypted credential store`() = runTest {
        val cookieRepo = InMemoryCookieRepository()
        val credStore = InMemoryCredentialStore()
        val sync = WebViewCookieSync(
            cookieRepository = cookieRepo,
            credentialStore = credStore,
            cookieReader = { "SESSDATA=abc123; bili_jct=xyz789" },
            clock = { 50_000L },
        )

        val result = sync.syncCookiesForUrl("https://www.bilibili.com/video/BV1xx411c7mD")
        assertNotNull(result)
        assertTrue(result!!.synced)
        assertEquals("bilibili.com", result.domain)
        assertEquals(2, result.cookiePairCount)

        val saved = cookieRepo.getCookieForDomain("bilibili.com")
        assertEquals("SESSDATA=abc123; bili_jct=xyz789", saved?.cookieString)
        assertEquals("SESSDATA=abc123; bili_jct=xyz789", credStore.get("cookie_bilibili.com")?.accessToken)
    }

    @Test
    fun `skips persistence when site has no cookies`() = runTest {
        val cookieRepo = InMemoryCookieRepository()
        val credStore = InMemoryCredentialStore()
        val sync = WebViewCookieSync(
            cookieRepository = cookieRepo,
            credentialStore = credStore,
            cookieReader = { "   " },
        )

        val result = sync.syncCookiesForUrl("https://m.youtube.com/watch?v=dQw4w9WgXcQ")
        assertNotNull(result)
        assertFalse(result!!.synced)
        assertEquals(0, result.cookiePairCount)
        assertEquals(0, cookieRepo.observeCookies().first().size)
    }

    @Test
    fun `domain matching handles subdomains and normalization`() {
        assertTrue(DomainCookieHelper.domainMatches("https://m.bilibili.com/video/1", "bilibili.com"))
        assertTrue(DomainCookieHelper.domainMatches("https://www.instagram.com/reel/abc", "instagram.com"))
        assertFalse(DomainCookieHelper.domainMatches("https://youtube.com", "bilibili.com"))
    }

    @Test
    fun `url formatter and bookmark seeding work as expected`() = runTest {
        assertEquals("https://x.com", BrowserUrlFormatter.normalizeInput("x.com"))
        assertEquals("https://m.bilibili.com", BrowserUrlFormatter.normalizeInput("https://m.bilibili.com"))
        assertTrue(
            BrowserUrlFormatter.normalizeInput("4k hdr video").startsWith("https://www.google.com/search?q="),
        )

        val bookmarkRepo = InMemoryBookmarkRepository()
        BrowserBookmarksDefaults.seedIfEmpty(bookmarkRepo, emptyList())
        val seeded = bookmarkRepo.observeBookmarks().first()
        assertEquals(BrowserBookmarksDefaults.DefaultBookmarks.size, seeded.size)
        assertTrue(seeded.any { it.url == "https://m.youtube.com" })
        assertTrue(seeded.any { it.url == "https://m.bilibili.com" })
        assertTrue(seeded.any { it.url == "https://m.facebook.com" })
        assertTrue(seeded.any { it.url == "https://www.instagram.com" })
        assertTrue(seeded.any { it.url == "https://ani.gamer.com.tw" })
    }
}
