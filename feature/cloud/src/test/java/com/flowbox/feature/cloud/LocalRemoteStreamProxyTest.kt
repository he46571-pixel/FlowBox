package com.flowbox.feature.cloud

import com.flowbox.core.data.RemoteCredentials
import com.flowbox.core.data.di.InMemoryFlowBoxRepositories
import com.flowbox.core.data.security.InMemoryCredentialStore
import com.flowbox.core.model.RemoteAccount
import com.flowbox.core.model.RemoteFileItem
import com.flowbox.core.model.RemoteProtocol
import com.flowbox.feature.cloud.provider.RemoteProviderRegistry
import com.flowbox.feature.cloud.provider.RemoteRangeStream
import com.flowbox.feature.cloud.provider.RemoteStorageProvider
import com.flowbox.feature.cloud.provider.StorageQuota
import com.flowbox.feature.cloud.proxy.LocalRemoteStreamProxy
import com.flowbox.feature.cloud.proxy.SubtitleEncodingTranscoder
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.net.InetAddress
import java.nio.charset.Charset

class LocalRemoteStreamProxyTest {

    private val credentialStore = InMemoryCredentialStore()
    private val repositories = InMemoryFlowBoxRepositories(credentialStore)
    private val sampleBytes = ByteArray(1024) { idx -> (idx % 251).toByte() }
    private val observedCredentials = mutableListOf<Pair<String, RemoteCredentials?>>()
    private val httpClient = OkHttpClient()

    private val big5SubtitleText = "1\r\n00:00:01,000 --> 00:00:03,000\r\n這是一段繁體中文測試字幕！\r\n"
    private val big5SubtitleBytes = big5SubtitleText.toByteArray(Charset.forName("MS950"))

    private val gbkSubtitleText = "[Script Info]\nTitle: 简体测试\nDialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,,这是一段简体中文测试字幕，请确认编码！\n"
    private val gbkSubtitleBytes = gbkSubtitleText.toByteArray(Charset.forName("GB18030"))

    private val vttSubtitleText = "WEBVTT\n\n00:00:01.000 --> 00:00:02.500\nHello FlowBox\n"
    private val vttSubtitleBytes = vttSubtitleText.toByteArray(Charsets.UTF_8)

    private lateinit var proxy: LocalRemoteStreamProxy

    private fun payloadFor(remotePath: String): Triple<ByteArray, String, String>? = when {
        remotePath.endsWith(".srt") -> Triple(big5SubtitleBytes, "subs.cht.srt", "text/plain")
        remotePath.endsWith(".ass") -> Triple(gbkSubtitleBytes, "subs.chs.ass", "application/octet-stream")
        remotePath.endsWith(".vtt") -> Triple(vttSubtitleBytes, "subs.vtt", "text/plain")
        else -> null
    }

    private val fakeProvider = object : RemoteStorageProvider {
        override val protocol: RemoteProtocol = RemoteProtocol.WEBDAV

        override suspend fun testConnection(account: RemoteAccount, credentials: RemoteCredentials?) =
            Result.success(null)

        override suspend fun fetchQuota(account: RemoteAccount, credentials: RemoteCredentials?) =
            Result.failure<StorageQuota>(UnsupportedOperationException())

        override suspend fun listFiles(account: RemoteAccount, credentials: RemoteCredentials?, remotePath: String) =
            Result.success(emptyList<RemoteFileItem>())

        override suspend fun stat(
            account: RemoteAccount,
            credentials: RemoteCredentials?,
            remotePath: String,
        ): Result<RemoteFileItem> {
            observedCredentials += account.id to credentials
            val custom = payloadFor(remotePath)
            if (custom != null) {
                return Result.success(
                    RemoteFileItem(
                        id = remotePath,
                        accountId = account.id,
                        name = custom.second,
                        remotePath = remotePath,
                        isDirectory = false,
                        sizeBytes = custom.first.size.toLong(),
                        mimeType = custom.third,
                        streamable = false,
                    ),
                )
            }
            return Result.success(
                RemoteFileItem(
                    id = remotePath,
                    accountId = account.id,
                    name = "movie.mkv",
                    remotePath = remotePath,
                    isDirectory = false,
                    sizeBytes = sampleBytes.size.toLong(),
                    mimeType = "video/x-matroska",
                    streamable = true,
                ),
            )
        }

        override suspend fun createDirectory(account: RemoteAccount, credentials: RemoteCredentials?, remotePath: String) =
            Result.success(Unit)

        override suspend fun rename(account: RemoteAccount, credentials: RemoteCredentials?, remotePath: String, newName: String) =
            Result.success(Unit)

        override suspend fun delete(account: RemoteAccount, credentials: RemoteCredentials?, remotePath: String, isDirectory: Boolean) =
            Result.success(Unit)

        override suspend fun uploadFile(
            account: RemoteAccount,
            credentials: RemoteCredentials?,
            localFile: File,
            remotePath: String,
            onProgress: (Long, Long) -> Unit,
        ) = Result.failure<RemoteFileItem>(UnsupportedOperationException())

        override suspend fun downloadFile(
            account: RemoteAccount,
            credentials: RemoteCredentials?,
            remotePath: String,
            localFile: File,
            onProgress: (Long, Long) -> Unit,
        ) = Result.failure<File>(UnsupportedOperationException())

        override suspend fun openRangeStream(
            account: RemoteAccount,
            credentials: RemoteCredentials?,
            remotePath: String,
            startByte: Long,
            endByteInclusive: Long?,
        ): Result<RemoteRangeStream> {
            observedCredentials += account.id to credentials
            val custom = payloadFor(remotePath)
            val source = custom?.first ?: sampleBytes
            val mime = custom?.third ?: "video/x-matroska"
            val start = startByte.toInt().coerceIn(0, source.size - 1)
            val end = (endByteInclusive ?: (source.size - 1L)).toInt().coerceIn(start, source.size - 1)
            val slice = source.copyOfRange(start, end + 1)
            return Result.success(
                RemoteRangeStream(
                    inputStream = ByteArrayInputStream(slice),
                    totalSize = source.size.toLong(),
                    startByte = start.toLong(),
                    endByteInclusive = end.toLong(),
                    contentType = mime,
                ),
            )
        }
    }

    private val registry = object : RemoteProviderRegistry {
        override fun providerFor(protocol: RemoteProtocol): RemoteStorageProvider = fakeProvider
    }

    @Before
    fun setUp() = runBlocking {
        repositories.remoteAccounts.upsertAccount(
            RemoteAccount(
                id = "acct_a",
                displayName = "NAS A",
                protocol = RemoteProtocol.WEBDAV,
                hostOrEndpoint = "https://nas-a.local",
            ),
            RemoteCredentials(username = "alice", password = "secret-a"),
        )
        repositories.remoteAccounts.upsertAccount(
            RemoteAccount(
                id = "acct_b",
                displayName = "NAS B",
                protocol = RemoteProtocol.SMB,
                hostOrEndpoint = "192.168.1.50",
                shareName = "Media",
            ),
            RemoteCredentials(username = "bob", password = "secret-b"),
        )
        proxy = LocalRemoteStreamProxy(
            accountRepository = repositories.remoteAccounts,
            credentialStore = credentialStore,
            providerRegistry = registry,
        )
        proxy.start(5_000, false)
    }

    @After
    fun tearDown() {
        proxy.stop()
    }

    @Test
    fun proxyBindsStrictlyToLoopback127001OnEphemeralPort() {
        assertEquals("127.0.0.1", proxy.boundHost)
        assertEquals("127.0.0.1", proxy.hostname)
        assertTrue(proxy.currentPort() > 0)
        assertTrue(InetAddress.getByName(proxy.hostname).isLoopbackAddress)
        val url = proxy.buildStreamUrl("acct_a", "/Movies/movie.mkv")
        assertTrue(url.startsWith("http://127.0.0.1:${proxy.currentPort()}/stream?"))
    }

    @Test
    fun rejectsMissingAndWrongTokensWith403() {
        val port = proxy.currentPort()
        val noTokenReq = Request.Builder()
            .url("http://127.0.0.1:$port/stream?accountId=acct_a&path=/movie.mkv")
            .get()
            .build()
        httpClient.newCall(noTokenReq).execute().use { resp ->
            assertEquals(403, resp.code)
        }

        val wrongQueryReq = Request.Builder()
            .url("http://127.0.0.1:$port/stream?accountId=acct_a&path=/movie.mkv&token=wrong-token")
            .get()
            .build()
        httpClient.newCall(wrongQueryReq).execute().use { resp ->
            assertEquals(403, resp.code)
        }

        val wrongBearerReq = Request.Builder()
            .url("http://127.0.0.1:$port/stream?accountId=acct_a&path=/movie.mkv")
            .header("Authorization", "Bearer wrong-token")
            .get()
            .build()
        httpClient.newCall(wrongBearerReq).execute().use { resp ->
            assertEquals(403, resp.code)
        }
    }

    @Test
    fun serves206PartialContentRangesAccuratelyWithBearerOrQueryToken() {
        val port = proxy.currentPort()

        // Query token with closed byte range 10..49
        val rangeUrl = proxy.buildStreamUrl("acct_a", "/Movies/movie.mkv")
        val rangeReq = Request.Builder()
            .url(rangeUrl)
            .header("Range", "bytes=10-49")
            .get()
            .build()
        httpClient.newCall(rangeReq).execute().use { resp ->
            assertEquals(206, resp.code)
            assertEquals("bytes 10-49/${sampleBytes.size}", resp.header("Content-Range"))
            assertEquals("bytes", resp.header("Accept-Ranges"))
            assertEquals("40", resp.header("Content-Length"))
            val body = resp.body!!.bytes()
            assertArrayEquals(sampleBytes.copyOfRange(10, 50), body)
        }

        // Bearer token with suffix range -32
        val suffixReq = Request.Builder()
            .url("http://127.0.0.1:$port/stream?accountId=acct_b&path=/Movies/movie.mkv")
            .header("Authorization", "Bearer ${proxy.currentToken()}")
            .header("Range", "bytes=-32")
            .get()
            .build()
        httpClient.newCall(suffixReq).execute().use { resp ->
            assertEquals(206, resp.code)
            assertEquals("bytes 992-1023/1024", resp.header("Content-Range"))
            val body = resp.body!!.bytes()
            assertArrayEquals(sampleBytes.copyOfRange(992, 1024), body)
        }

        // Out-of-bounds range returns 416
        val invalidRangeReq = Request.Builder()
            .url(rangeUrl)
            .header("Range", "bytes=5000-")
            .get()
            .build()
        httpClient.newCall(invalidRangeReq).execute().use { resp ->
            assertEquals(416, resp.code)
            assertEquals("bytes */1024", resp.header("Content-Range"))
        }
    }

    @Test
    fun headRequestsReturnSingleContentLengthAndEmptyBody() {
        val url = proxy.buildStreamUrl("acct_a", "/Movies/movie.mkv")

        val headFull = Request.Builder().url(url).head().build()
        httpClient.newCall(headFull).execute().use { resp ->
            assertEquals(200, resp.code)
            val clHeaders = resp.headers("Content-Length")
            assertEquals(1, clHeaders.size)
            assertEquals(sampleBytes.size.toString(), clHeaders.first())
            assertEquals(0, resp.body!!.bytes().size)
        }

        val headRange = Request.Builder().url(url).header("Range", "bytes=0-99").head().build()
        httpClient.newCall(headRange).execute().use { resp ->
            assertEquals(206, resp.code)
            val clHeaders = resp.headers("Content-Length")
            assertEquals(1, clHeaders.size)
            assertEquals("100", clHeaders.first())
            assertEquals("bytes 0-99/${sampleBytes.size}", resp.header("Content-Range"))
            assertEquals(0, resp.body!!.bytes().size)
        }
    }

    @Test
    fun servesSubtitlesWithCorrectMimeTypesDisabledGzipAndUtf8Transcoding() {
        // Big5 .srt -> application/x-subrip, transcoded to UTF-8
        val srtUrl = proxy.buildStreamUrl("acct_a", "/Movies/subs.cht.srt")
        val srtReq = Request.Builder()
            .url(srtUrl)
            .header("Accept-Encoding", "gzip")
            .get()
            .build()
        httpClient.newCall(srtReq).execute().use { resp ->
            assertEquals(200, resp.code)
            assertEquals("application/x-subrip", resp.header("Content-Type"))
            assertNull(resp.header("Content-Encoding"))
            val decoded = resp.body!!.bytes().toString(Charsets.UTF_8)
            assertEquals(big5SubtitleText, decoded)
        }

        // GBK .ass -> text/x-ssa, no gzip, transcoded to UTF-8
        val assUrl = proxy.buildStreamUrl("acct_a", "/Movies/subs.chs.ass")
        val assReq = Request.Builder()
            .url(assUrl)
            .header("Accept-Encoding", "gzip")
            .get()
            .build()
        httpClient.newCall(assReq).execute().use { resp ->
            assertEquals(200, resp.code)
            assertEquals("text/x-ssa", resp.header("Content-Type"))
            assertNull(resp.header("Content-Encoding"))
            val decoded = resp.body!!.bytes().toString(Charsets.UTF_8)
            assertEquals(gbkSubtitleText, decoded)
        }

        // VTT -> text/vtt, no gzip
        val vttUrl = proxy.buildStreamUrl("acct_a", "/Movies/subs.vtt")
        val vttReq = Request.Builder()
            .url(vttUrl)
            .header("Accept-Encoding", "gzip")
            .get()
            .build()
        httpClient.newCall(vttReq).execute().use { resp ->
            assertEquals(200, resp.code)
            assertEquals("text/vtt", resp.header("Content-Type"))
            assertNull(resp.header("Content-Encoding"))
            assertEquals(vttSubtitleText, resp.body!!.bytes().toString(Charsets.UTF_8))
        }
    }

    @Test
    fun subtitleTranscoderDetectsBig5GbkUtf8AndUtf16WithoutFilenameHints() {
        val big5Sample = "你好，這是沒有副檔名提示的繁體中文字幕，請確認「編碼」是否正確！".toByteArray(Charset.forName("MS950"))
        val big5Result = SubtitleEncodingTranscoder.transcodeToUtf8IfNeeded(big5Sample)
        assertTrue(big5Result.transcoded)
        assertEquals("你好，這是沒有副檔名提示的繁體中文字幕，請確認「編碼」是否正確！", big5Result.bytes.toString(Charsets.UTF_8))

        val gbkSample = "你好，这是没有扩展名提示的简体中文字幕，请确认“编码”是否正确！".toByteArray(Charset.forName("GB18030"))
        val gbkResult = SubtitleEncodingTranscoder.transcodeToUtf8IfNeeded(gbkSample)
        assertTrue(gbkResult.transcoded)
        assertEquals("你好，这是没有扩展名提示的简体中文字幕，请确认“编码”是否正确！", gbkResult.bytes.toString(Charsets.UTF_8))

        val utf8Bytes = "WEBVTT\n\n00:00:01.000 --> 00:00:02.000\n正常 UTF-8 字幕\n".toByteArray(Charsets.UTF_8)
        val utf8Result = SubtitleEncodingTranscoder.transcodeToUtf8IfNeeded(utf8Bytes)
        assertTrue(!utf8Result.transcoded)
        assertArrayEquals(utf8Bytes, utf8Result.bytes)

        val utf16LeWithBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            "字幕 UTF-16LE".toByteArray(Charsets.UTF_16LE)
        val utf16Result = SubtitleEncodingTranscoder.transcodeToUtf8IfNeeded(utf16LeWithBom)
        assertTrue(utf16Result.transcoded)
        assertEquals("字幕 UTF-16LE", utf16Result.bytes.toString(Charsets.UTF_8))
    }

    @Test
    fun isolatesCredentialLookupPerAccount() {
        observedCredentials.clear()
        val urlA = proxy.buildStreamUrl("acct_a", "/a.mkv")
        val urlB = proxy.buildStreamUrl("acct_b", "/b.mkv")

        httpClient.newCall(Request.Builder().url(urlA).header("Range", "bytes=0-3").build()).execute().close()
        httpClient.newCall(Request.Builder().url(urlB).header("Range", "bytes=0-3").build()).execute().close()

        val credsA = observedCredentials.filter { it.first == "acct_a" }.map { it.second }
        val credsB = observedCredentials.filter { it.first == "acct_b" }.map { it.second }

        assertTrue(credsA.isNotEmpty())
        assertTrue(credsB.isNotEmpty())
        assertTrue(credsA.all { it?.username == "alice" && it.password == "secret-a" })
        assertTrue(credsB.all { it?.username == "bob" && it.password == "secret-b" })
    }

    @Test
    fun rejectsTraversalRemotePathsAndVerifiesTokenConstantTime() {
        val port = proxy.currentPort()
        val traversalReq = Request.Builder()
            .url("http://127.0.0.1:$port/stream?accountId=acct_a&path=/../../etc/passwd&token=${proxy.currentToken()}")
            .get()
            .build()
        httpClient.newCall(traversalReq).execute().use { resp ->
            assertEquals(400, resp.code)
        }

        assertTrue(LocalRemoteStreamProxy.verifyTokenConstantTime("secret-token-123", "secret-token-123"))
        assertTrue(!LocalRemoteStreamProxy.verifyTokenConstantTime("secret-token-123", "secret-token-124"))
        assertTrue(!LocalRemoteStreamProxy.verifyTokenConstantTime("secret-token-123", null))
        assertTrue(!LocalRemoteStreamProxy.verifyTokenConstantTime("", ""))
    }
}
