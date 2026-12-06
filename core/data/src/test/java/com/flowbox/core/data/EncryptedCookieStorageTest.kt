package com.flowbox.core.data

import com.flowbox.core.data.db.SiteCookieDao
import com.flowbox.core.data.db.SiteCookieEntity
import com.flowbox.core.data.repository.RoomCookieRepository
import com.flowbox.core.data.security.InMemoryCredentialStore
import com.flowbox.core.model.SiteCookieRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EncryptedCookieStorageTest {

    private class FakeSiteCookieDao : SiteCookieDao {
        val storedRows = linkedMapOf<String, SiteCookieEntity>()
        private val flow = MutableStateFlow<List<SiteCookieEntity>>(emptyList())

        override fun observeAll(): Flow<List<SiteCookieEntity>> = flow

        override suspend fun getByDomain(domain: String): SiteCookieEntity? = storedRows[domain]

        override suspend fun upsert(entity: SiteCookieEntity) {
            storedRows[entity.domain] = entity
            flow.value = storedRows.values.toList()
        }

        override suspend fun deleteByDomain(domain: String) {
            storedRows.remove(domain)
            flow.value = storedRows.values.toList()
        }
    }

    @Test
    fun `room cookie repository stores secret cookie only in SecureCredentialStore and redacts sqlite column`() = runTest {
        val dao = FakeSiteCookieDao()
        val credentialStore = InMemoryCredentialStore()
        val repo = RoomCookieRepository(dao, credentialStore)

        repo.saveCookie(
            SiteCookieRecord(
                domain = "https://www.bilibili.com/video/BV1",
                cookieString = "SESSDATA=top_secret_token; bili_jct=csrf_123",
                updatedAtMillis = 1234L,
            ),
        )

        // Room SQLite column must NOT contain the plaintext cookie secret.
        val rawEntity = dao.storedRows["www.bilibili.com"]
        assertNotNull(rawEntity)
        assertEquals("", rawEntity!!.cookieString)

        // Encrypted credential store holds the actual cookie value.
        val encryptedCred = credentialStore.get(RoomCookieRepository.cookieStoreKey("www.bilibili.com"))
        assertEquals("SESSDATA=top_secret_token; bili_jct=csrf_123", encryptedCred?.accessToken)

        // Repository transparently resolves the cookie value on read and observe.
        val resolved = repo.getCookieForDomain("www.bilibili.com")
        assertEquals("SESSDATA=top_secret_token; bili_jct=csrf_123", resolved?.cookieString)
        assertEquals("SESSDATA=top_secret_token; bili_jct=csrf_123", repo.observeCookies().first().single().cookieString)

        // Netscape export strips CRLF/TAB injection attempts cleanly.
        repo.saveCookie(
            SiteCookieRecord(
                domain = "example.com",
                cookieString = "auth=good\r\n.evil.com\tTRUE\t/\tTRUE\t0\tpwn\t1",
            ),
        )
        val netscape = repo.formatNetscapeCookies("example.com")
        assertTrue(netscape.contains(".example.com\tTRUE\t/\tTRUE\t0\tauth\t"))
        assertFalse(netscape.lines().any { it.startsWith(".evil.com") })

        // Deleting purges both Room and encrypted store.
        repo.deleteCookie("www.bilibili.com")
        assertNull(dao.storedRows["www.bilibili.com"])
        assertNull(credentialStore.get(RoomCookieRepository.cookieStoreKey("www.bilibili.com")))
    }
}
