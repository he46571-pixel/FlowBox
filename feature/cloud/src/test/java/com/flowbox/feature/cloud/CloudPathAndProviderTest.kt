package com.flowbox.feature.cloud

import com.flowbox.core.data.RemoteCredentials
import com.flowbox.core.data.security.InMemoryCredentialStore
import com.flowbox.core.model.CloudSortField
import com.flowbox.core.model.RemoteAccount
import com.flowbox.core.model.RemoteFileItem
import com.flowbox.core.model.RemoteProtocol
import com.flowbox.core.model.SortDirection
import com.flowbox.feature.cloud.provider.CloudFileSorter
import com.flowbox.feature.cloud.provider.CloudPathUtils
import com.flowbox.feature.cloud.provider.GoogleDriveProvider
import com.flowbox.feature.cloud.provider.LanSecurityPolicy
import com.flowbox.feature.cloud.provider.RcloneConfigParser
import com.flowbox.feature.cloud.provider.SmbProvider
import com.flowbox.feature.cloud.provider.WebDavProvider
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class CloudPathAndProviderTest {

    private val credentialStore = InMemoryCredentialStore()

    @Test
    fun webDavBuildsEncodedUrlWithTlsPortAndCjkFilenames() {
        val provider = WebDavProvider(credentialStore)
        val account = RemoteAccount(
            id = "dav1",
            displayName = "Synology",
            protocol = RemoteProtocol.WEBDAV,
            hostOrEndpoint = "nas.example.com",
            port = 5006,
            rootPath = "/Media/4K Movies",
            useTls = true,
        )
        val url = provider.buildRemoteUrl(account, "/星際效應 2014.mkv", isDirectory = false)
        assertEquals(
            "https://nas.example.com:5006/Media/4K%20Movies/%E6%98%9F%E9%9A%9B%E6%95%88%E6%87%89%202014.mkv",
            url,
        )
    }

    @Test
    fun webDavHonorsExplicitPortWhenEndpointAlreadyHasScheme() {
        val provider = WebDavProvider(credentialStore)
        val account = RemoteAccount(
            id = "dav_port",
            displayName = "Synology",
            protocol = RemoteProtocol.WEBDAV,
            hostOrEndpoint = "https://192.168.1.10/dav",
            port = 5006,
            rootPath = "/Movies",
            useTls = true,
        )
        assertEquals(
            "https://192.168.1.10:5006/dav/Movies/Ep%20%231.mkv",
            provider.buildRemoteUrl(account, "/Ep #1.mkv", isDirectory = false),
        )

        val accountWithInlinePort = account.copy(
            hostOrEndpoint = "http://192.168.1.10:8080/dav",
            port = 5005,
            useTls = false,
        )
        assertEquals(
            "http://192.168.1.10:8080/dav/Movies/",
            provider.buildRemoteUrl(accountWithInlinePort, "/", isDirectory = true),
        )
    }

    @Test
    fun webDavSanitizesDavResourceHrefsWithSpacesAndHashesAndGuardsSelfLoops() = runBlocking {
        val seenRequests = mutableListOf<Pair<String, String>>()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                seenRequests += req.method to req.url.toString()
                val xml = when {
                    req.method == "PROPFIND" && req.url.encodedPath == "/Movies/" -> """
                        <?xml version="1.0" encoding="utf-8"?>
                        <D:multistatus xmlns:D="DAV:">
                          <D:response>
                            <D:href>/Movies/</D:href>
                            <D:propstat>
                              <D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop>
                              <D:status>HTTP/1.1 200 OK</D:status>
                            </D:propstat>
                          </D:response>
                          <D:response>
                            <D:href>/</D:href>
                            <D:propstat>
                              <D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop>
                              <D:status>HTTP/1.1 200 OK</D:status>
                            </D:propstat>
                          </D:response>
                          <D:response>
                            <D:href>/Movies/Episode #1 [1080p] &amp; Bonus.mkv</D:href>
                            <D:propstat>
                              <D:prop><D:getcontentlength>1024</D:getcontentlength></D:prop>
                              <D:status>HTTP/1.1 200 OK</D:status>
                            </D:propstat>
                          </D:response>
                        </D:multistatus>
                    """.trimIndent()
                    req.method == "PROPFIND" && req.url.encodedPath == "/SubDir/" -> """
                        <?xml version="1.0" encoding="utf-8"?>
                        <D:multistatus xmlns:D="DAV:">
                          <D:response>
                            <D:href>/SubDir/</D:href>
                            <D:propstat>
                              <D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop>
                              <D:status>HTTP/1.1 200 OK</D:status>
                            </D:propstat>
                          </D:response>
                        </D:multistatus>
                    """.trimIndent()
                    req.method == "PROPFIND" && req.url.encodedPath == "/SubDir" -> """
                        Not Found
                    """.trimIndent()
                    else -> ""
                }
                val code = when {
                    req.method == "PROPFIND" && req.url.encodedPath == "/SubDir" -> 404
                    req.method == "PROPFIND" -> 207
                    else -> 200
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("OK")
                    .body(xml.toResponseBody("application/xml".toMediaType()))
                    .build()
            }
            .build()

        val provider = WebDavProvider(credentialStore, mockClient)
        val account = RemoteAccount(
            id = "dav_mock",
            displayName = "LAN NAS",
            protocol = RemoteProtocol.WEBDAV,
            hostOrEndpoint = "http://192.168.1.20:5005",
            username = "guest",
            useTls = false,
        )
        val creds = RemoteCredentials(username = "guest", password = "")
        val items = provider.listFiles(account, creds, "/Movies").getOrThrow()
        assertEquals(1, items.size)
        assertEquals("Episode #1 [1080p] & Bonus.mkv", items.first().name)
        assertEquals("/Movies/Episode #1 [1080p] & Bonus.mkv", items.first().remotePath)

        // Verify directory stat falls back to trailing "/" when non-trailing fails
        val dirStat = provider.stat(account, creds, "/SubDir").getOrThrow()
        assertTrue(dirStat.isDirectory)
        assertTrue(seenRequests.any { it.second.endsWith("/SubDir/") })
    }

    @Test
    fun webDavOpenRangeStreamHandles200OkVs206PartialContentAndEmptyPasswordAuth() = runBlocking {
        val seenAuth = mutableListOf<String?>()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.method == "GET") {
                    seenAuth += req.header("Authorization")
                }
                when (req.method) {
                    "PROPFIND" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(207)
                        .message("Multi-Status")
                        .body(
                            """
                            <D:multistatus xmlns:D="DAV:">
                              <D:response>
                                <D:href>/video.mp4</D:href>
                                <D:propstat>
                                  <D:prop><D:getcontentlength>100</D:getcontentlength></D:prop>
                                  <D:status>HTTP/1.1 200 OK</D:status>
                                </D:propstat>
                              </D:response>
                            </D:multistatus>
                            """.trimIndent().toResponseBody("application/xml".toMediaType()),
                        )
                        .build()
                    else -> {
                        val isRangeSupported = req.url.encodedPath == "/video.mp4"
                        if (isRangeSupported) {
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(206)
                                .message("Partial Content")
                                .header("Content-Range", "bytes 10-19/100")
                                .body(ByteArray(10) { 1 }.toResponseBody("video/mp4".toMediaType()))
                                .build()
                        } else {
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .body(ByteArray(100) { 2 }.toResponseBody("video/mp4".toMediaType()))
                                .build()
                        }
                    }
                }
            }
            .build()

        val provider = WebDavProvider(credentialStore, mockClient)
        val account = RemoteAccount(
            id = "dav_empty_pw",
            displayName = "LAN",
            protocol = RemoteProtocol.WEBDAV,
            hostOrEndpoint = "http://192.168.1.50:5005",
            username = "public",
            useTls = false,
        )
        val creds = RemoteCredentials(username = "public", password = "")
        val range206 = provider.openRangeStream(account, creds, "/video.mp4", 10L, 19L).getOrThrow()
        range206.use {
            assertEquals(10L, it.startByte)
            assertEquals(19L, it.endByteInclusive)
            assertEquals(100L, it.totalSize)
        }
        val fallback200 = provider.openRangeStream(account, creds, "/no_range.mp4", 25L, 49L).getOrThrow()
        fallback200.use {
            assertEquals(0L, it.startByte)
            assertEquals(99L, it.endByteInclusive)
            assertEquals(100L, it.totalSize)
        }
        assertTrue(seenAuth.isNotEmpty() && seenAuth.all { it == "Basic cHVibGljOg==" })
    }

    @Test
    fun quotaSanitizesSynologyHugeBogusUnlimitedValues() {
        val bogusLongMax = WebDavProvider.parseSafeQuota(usedRaw = 0L, availRaw = Long.MAX_VALUE, allowNullIfZero = true)!!
        assertTrue(CloudPathUtils.isUnlimitedQuota(bogusLongMax.totalBytes, bogusLongMax.freeBytes))
        assertEquals("無容量上限", formatQuotaSummary(bogusLongMax.usedBytes, bogusLongMax.totalBytes))

        // 8388608.0 TB = 8192 PB (> 1 PB threshold)
        val bogus8388608Tb = 8388608L * 1024L * 1024L * 1024L * 1024L
        val parsed = WebDavProvider.parseSafeQuota(usedRaw = 500_000_000L, availRaw = bogus8388608Tb, allowNullIfZero = false)!!
        assertTrue(CloudPathUtils.isUnlimitedQuota(parsed.totalBytes, parsed.freeBytes))
        assertEquals("無容量上限", formatQuotaSummary(parsed.usedBytes, parsed.totalBytes))

        val normal = WebDavProvider.parseSafeQuota(
            usedRaw = 200L * 1024L * 1024L * 1024L,
            availRaw = 800L * 1024L * 1024L * 1024L,
            allowNullIfZero = false,
        )!!
        assertFalse(CloudPathUtils.isUnlimitedQuota(normal.totalBytes, normal.freeBytes))
        assertEquals("200.0 GB / 1000.0 GB", formatQuotaSummary(normal.usedBytes, normal.totalBytes))
    }

    @Test
    fun lanSecurityPolicyMatchesOnlyPrivateLanRangesAndBlocksPublicCleartext() {
        assertTrue(LanSecurityPolicy.isPrivateLanHost("192.168.1.10"))
        assertTrue(LanSecurityPolicy.isPrivateLanHost("10.0.0.5"))
        assertTrue(LanSecurityPolicy.isPrivateLanHost("172.16.0.1"))
        assertTrue(LanSecurityPolicy.isPrivateLanHost("172.31.255.254"))
        assertTrue(LanSecurityPolicy.isPrivateLanHost("127.0.0.1"))
        assertTrue(LanSecurityPolicy.isPrivateLanHost("localhost"))
        assertTrue(LanSecurityPolicy.isPrivateLanHost("synology.local"))
        assertTrue(LanSecurityPolicy.isPrivateLanHost("nas.lan"))
        assertTrue(LanSecurityPolicy.isPrivateLanHost("media.home.arpa"))
        assertTrue(LanSecurityPolicy.isPrivateLanHost("[::1]"))

        assertFalse(LanSecurityPolicy.isPrivateLanHost("8.8.8.8"))
        assertFalse(LanSecurityPolicy.isPrivateLanHost("1.1.1.1"))
        assertFalse(LanSecurityPolicy.isPrivateLanHost("172.15.255.255"))
        assertFalse(LanSecurityPolicy.isPrivateLanHost("172.32.0.1"))
        assertFalse(LanSecurityPolicy.isPrivateLanHost("192.169.1.1"))
        assertFalse(LanSecurityPolicy.isPrivateLanHost("11.0.0.1"))
        assertFalse(LanSecurityPolicy.isPrivateLanHost("example.com"))
        assertFalse(LanSecurityPolicy.isPrivateLanHost("evil.local.com"))
        assertFalse(LanSecurityPolicy.isPrivateLanHost("local"))
        assertFalse(LanSecurityPolicy.isPrivateLanHost(".local"))
        assertFalse(LanSecurityPolicy.isPrivateLanHost("0192.168.1.1"))
        assertFalse(LanSecurityPolicy.isPrivateLanHost(null))

        assertTrue(LanSecurityPolicy.isCleartextUrlAllowed(okhttp3.HttpUrl.Builder().scheme("http").host("192.168.1.1").build()))
        assertFalse(LanSecurityPolicy.isCleartextUrlAllowed(okhttp3.HttpUrl.Builder().scheme("http").host("example.com").build()))

        val strictClient = LanSecurityPolicy.createDefaultStrictHttpClient()
        try {
            strictClient.newCall(Request.Builder().url("http://example.com/dav").build()).execute()
            fail("Expected cleartext HTTP to public host to be blocked")
        } catch (_: IOException) {
            // Expected
        }
    }

    @Test
    fun smbMapsRootShareEnumerationAndReadAheadBufferingCorrectly() {
        val provider = SmbProvider(credentialStore)
        val fixedShareAccount = RemoteAccount(
            id = "smb1",
            displayName = "NAS",
            protocol = RemoteProtocol.SMB,
            hostOrEndpoint = "192.168.1.10",
            shareName = "video",
            rootPath = "/Library",
        )
        assertEquals("Library", provider.toSmbRelativePath(fixedShareAccount, "/"))
        assertEquals("Library\\Anime\\ep01.mkv", provider.toSmbRelativePath(fixedShareAccount, "/Anime/ep01.mkv"))
        assertEquals("video" to "Library\\Anime\\ep01.mkv", provider.resolveShareAndPath(fixedShareAccount, "/Anime/ep01.mkv"))

        val autoShareAccount = RemoteAccount(
            id = "smb_auto",
            displayName = "NAS Auto",
            protocol = RemoteProtocol.SMB,
            hostOrEndpoint = "192.168.1.10",
            shareName = null,
            rootPath = "/",
        )
        assertEquals("Media" to "Anime\\ep01.mkv", provider.resolveShareAndPath(autoShareAccount, "/Media/Anime/ep01.mkv"))
        assertEquals("Media" to "", provider.resolveShareAndPath(autoShareAccount, "/Media"))

        // Verify SeekableSmbInputStream batches small reads via 512 KiB read-ahead buffer
        val backingData = ByteArray(1024 * 1024) { idx -> (idx % 199).toByte() }
        var readCallCount = 0
        val stream = SmbProvider.SeekableSmbInputStream(
            startOffset = 0L,
            endOffsetInclusive = (backingData.size - 1).toLong(),
            totalFileSize = backingData.size.toLong(),
            readAheadBytes = SmbProvider.READ_AHEAD_BUFFER_BYTES,
            reader = { pos, dest, destOff, len ->
                readCallCount++
                val available = (backingData.size - pos.toInt()).coerceAtLeast(0)
                val toCopy = minOf(len, available)
                if (toCopy <= 0) -1 else {
                    System.arraycopy(backingData, pos.toInt(), dest, destOff, toCopy)
                    toCopy
                }
            },
            onClose = {},
        )
        val chunk = ByteArray(4096)
        // Read 128 x 4 KiB = 512 KiB; should trigger only 1 underlying SMB read call!
        var totalRead = 0
        repeat(128) {
            val n = stream.read(chunk)
            assertEquals(4096, n)
            totalRead += n
        }
        assertEquals(512 * 1024, totalRead)
        assertEquals(1, readCallCount)

        // Read another 64 KiB + skip within next 512 KiB block -> triggers 1 more refill
        assertEquals(4096, stream.read(chunk))
        assertEquals(2, readCallCount)
        assertEquals(1024L, stream.skip(1024L))
        assertEquals(2, readCallCount)
        stream.close()

        // Verify NetrShareEnum Level 1 NDR response parser filters IPC$/ADMIN$ and keeps disk shares
        val stub = buildSyntheticNetShareEnumStub(
            listOf(
                Triple("Media", 0, "Media Share"),
                Triple("IPC$", 0x80000003.toInt(), "IPC"),
                Triple("ADMIN$", 0x80000000.toInt(), "Admin"),
                Triple("Anime", 0, ""),
            ),
        )
        val shares = SmbProvider.SmbShareRpcCodec.parseNetShareEnumLevel1Stub(stub)
        assertEquals(listOf("Media", "Anime"), shares.map { it.name })
    }

    @Test
    fun googleDriveNormalizesDriveIdAndResolvesSharedWithMeAndSharedDrives() = runBlocking {
        assertEquals("driveId://0AFolderId123", GoogleDriveProvider.normalizeDriveRootPath("driveId://0AFolderId123"))
        assertEquals("driveId://0AFolderId123", CloudViewModel.normalizeAccountRootPath(RemoteProtocol.GOOGLE_DRIVE, "driveId://0AFolderId123"))
        assertEquals("0AFolderId123", GoogleDriveProvider.extractDriveRootIdOrNull("/driveId:/0AFolderId123"))

        val requestedUrls = mutableListOf<String>()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                requestedUrls += url
                val auth = req.header("Authorization")
                val jsonBody = when {
                    url.startsWith("https://oauth2.googleapis.com/token") ->
                        """{"access_token":"ya29.refreshed_token","token_type":"Bearer"}"""
                    auth == "Bearer expired_token" ->
                        """{"error":"invalid_token"}"""
                    url.contains("/drives?") ->
                        """{"drives":[{"id":"drv_shared_1","name":"TeamAnime"}]}"""
                    url.contains("sharedWithMe") && url.contains("SharedFolder") ->
                        """{"files":[{"id":"fld_shared_1","mimeType":"application/vnd.google-apps.folder"}]}"""
                    url.contains("fld_shared_1") && url.contains("in+parents") && url.contains("ep01.mkv") ->
                        """{"files":[{"id":"file_ep01","mimeType":"video/x-matroska"}]}"""
                    url.contains("/files/file_ep01?fields=") ->
                        """{"id":"file_ep01","name":"ep01.mkv","mimeType":"video/x-matroska","size":"2048"}"""
                    url.contains("/files/file_ep01?alt=media") ->
                        "STREAM_BYTES"
                    else ->
                        """{"files":[]}"""
                }
                val code = when {
                    auth == "Bearer expired_token" -> 401
                    url.contains("alt=media") -> 206
                    else -> 200
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("OK")
                    .body(jsonBody.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val driveStore = InMemoryCredentialStore()
        val driveProvider = GoogleDriveProvider(driveStore, mockClient)
        val account = RemoteAccount(
            id = "gd_1",
            displayName = "My Drive",
            protocol = RemoteProtocol.GOOGLE_DRIVE,
            hostOrEndpoint = "https://www.googleapis.com/drive/v3",
            customClientId = "cid-test",
        )
        val staleCreds = RemoteCredentials(
            accessToken = "expired_token",
            refreshToken = "1//valid_refresh",
            password = "secret",
        )

        // Listing "/" refreshes expired token, lists Shared Drives, and preserves refresh token in credentialStore
        val rootItems = driveProvider.listFiles(account, staleCreds, "/").getOrThrow()
        assertTrue(rootItems.any { it.remotePath == "/與我共用" })
        assertTrue(rootItems.any { it.remotePath == "/共用雲端硬碟/TeamAnime" })
        val savedAfterRefresh = driveStore.get("gd_1")!!
        assertEquals("ya29.refreshed_token", savedAfterRefresh.accessToken)
        assertEquals("1//valid_refresh", savedAfterRefresh.refreshToken)

        // Resolve nested file under /與我共用/SharedFolder/ep01.mkv with cold path cache
        val stream = driveProvider.openRangeStream(account, savedAfterRefresh, "/與我共用/SharedFolder/ep01.mkv", 0L, 11L).getOrThrow()
        stream.close()
        assertTrue(requestedUrls.any { it.contains("acknowledgeAbuse=true") && it.contains("supportsAllDrives=true") })
    }

    @Test
    fun googleDriveAuthUrlEmbedsCustomClientIdAndState() {
        val url = GoogleDriveProvider.buildOAuthAuthorizeUrl(
            clientId = "12345-custom.apps.googleusercontent.com",
            state = "state-xyz-999",
        )
        assertTrue(url.contains("client_id=12345-custom.apps.googleusercontent.com"))
        assertTrue(url.contains("access_type=offline"))
        assertTrue(url.contains("state=state-xyz-999"))
    }

    @Test
    fun pathUtilsNormalizesAndDetectsMediaCorrectly() {
        assertEquals("/a/b", CloudPathUtils.normalizeRemotePath("//a\\b/"))
        assertEquals("/b", CloudPathUtils.normalizeRemotePath("/a/../b"))
        assertEquals("/etc/passwd", CloudPathUtils.normalizeRemotePath("/../../etc/passwd"))
        assertEquals("/a", CloudPathUtils.parentRemotePath("/a/b"))
        assertEquals("movie.mkv", CloudPathUtils.sanitizeLocalFileName("../../movie\u0000.mkv"))
        assertEquals("download", CloudPathUtils.sanitizeLocalFileName(".."))
        assertTrue(CloudPathUtils.isStreamableMedia("movie.mkv"))
        assertTrue(CloudPathUtils.isVideoFile("movie.mkv"))
        assertFalse(CloudPathUtils.isVideoFile("track.flac"))
        assertTrue(CloudPathUtils.isAudioFile("track.flac"))
        assertFalse(CloudPathUtils.isAudioFile("movie.mkv"))
        assertFalse(CloudPathUtils.isStreamableMedia("notes.txt"))
    }

    @Test
    fun multiSectionRcloneConfigParsesSectionsWithoutCrossSectionOverwriting() {
        val multiConf = """
            [my_s3]
            type = s3
            provider = AWS

            [personal_drive]
            type = drive
            client_id = cid_personal
            client_secret = sec_personal
            token = {"access_token":"ya29.personal","token_type":"Bearer","refresh_token":"1//personal_refresh"}
            root_folder_id = 0APersonalRoot

            [team_drive_remote]
            type = drive
            client_id = cid_team
            token = {"access_token":"ya29.team","token_type":"Bearer","refresh_token":"1//team_refresh"}
            team_drive = 0ATeamDriveId
        """.trimIndent()

        val allSections = RcloneConfigParser.parseAll(multiConf)
        assertEquals(2, allSections.size)

        val first = allSections[0]
        assertEquals("personal_drive", first.remoteName)
        assertEquals("cid_personal", first.clientId)
        assertEquals("sec_personal", first.clientSecret)
        assertEquals("ya29.personal", first.accessToken)
        assertEquals("1//personal_refresh", first.refreshToken)
        assertEquals("0APersonalRoot", first.rootFolderId)

        val second = allSections[1]
        assertEquals("team_drive_remote", second.remoteName)
        assertEquals("cid_team", second.clientId)
        assertEquals(null, second.clientSecret)
        assertEquals("ya29.team", second.accessToken)
        assertEquals("1//team_refresh", second.refreshToken)
        assertEquals("0ATeamDriveId", second.rootFolderId)

        val singleParse = RcloneConfigParser.parse(multiConf)
        assertEquals("personal_drive", singleParse?.remoteName)
        assertEquals("cid_personal", singleParse?.clientId)
    }

    @Test
    fun remoteEpisodeHelperSortsNaturallyAndMatchesSidecarSubtitles() = runBlocking {
        val entries = listOf(
            RemoteFileItem(id = "1", accountId = "a", name = "Ep10.mkv", remotePath = "/Series/Ep10.mkv", isDirectory = false, sizeBytes = 100),
            RemoteFileItem(id = "2", accountId = "a", name = "Ep2.mkv", remotePath = "/Series/Ep2.mkv", isDirectory = false, sizeBytes = 100),
            RemoteFileItem(id = "3", accountId = "a", name = "Ep2.cht.ass", remotePath = "/Series/Ep2.cht.ass", isDirectory = false, sizeBytes = 10),
            RemoteFileItem(id = "4", accountId = "a", name = "Ep10.srt", remotePath = "/Series/Ep10.srt", isDirectory = false, sizeBytes = 10),
            RemoteFileItem(id = "5", accountId = "a", name = "Extras", remotePath = "/Series/Extras", isDirectory = true, sizeBytes = 0),
            RemoteFileItem(id = "6", accountId = "a", name = "ost.flac", remotePath = "/Series/ost.flac", isDirectory = false, sizeBytes = 50),
        )
        val items = RemoteEpisodeHelper.buildSiblingPlaybackItems(
            accountId = "a",
            targetRemotePath = "/Series/Ep2.mkv",
            entries = entries,
            urlBuilder = { p -> "http://127.0.0.1:9000/stream?path=$p" },
        )
        assertEquals(listOf("Ep2.mkv", "Ep10.mkv"), items.map { it.title })
        assertEquals(listOf("Ep2.cht.ass"), items[0].subtitleTracks.map { it.label })
        assertEquals(listOf("Ep10.srt"), items[1].subtitleTracks.map { it.label })
    }

    @Test
    fun googleDriveWorkspaceExportMappingsMatchExpectedExtensions() {
        assertEquals(
            "application/pdf" to "pdf",
            GoogleDriveProvider.workspaceExportMapping("application/vnd.google-apps.document"),
        )
        assertEquals(
            "xlsx",
            GoogleDriveProvider.workspaceExportMapping("application/vnd.google-apps.spreadsheet")?.second,
        )
        assertEquals(
            "pdf",
            GoogleDriveProvider.workspaceExportMapping("application/vnd.google-apps.presentation")?.second,
        )
        assertEquals(
            "png",
            GoogleDriveProvider.workspaceExportMapping("application/vnd.google-apps.drawing")?.second,
        )
        assertEquals(null, GoogleDriveProvider.workspaceExportMapping("video/x-matroska"))

        assertTrue(CloudPathUtils.isSubtitleFile("After Impact (2026).srt"))
        assertTrue(CloudPathUtils.isSubtitleFile("movie.cht.ass"))
        assertEquals("zh-Hant", CloudPathUtils.inferSubtitleLanguage("movie.cht.srt"))
        assertEquals("en", CloudPathUtils.inferSubtitleLanguage("movie.eng.vtt"))

        val verifier = GoogleDriveProvider.generatePkceCodeVerifier()
        val challenge = GoogleDriveProvider.computePkceCodeChallenge(verifier)
        val oauthUrl = GoogleDriveProvider.buildOAuthAuthorizeUrl("cid-123", codeChallenge = challenge)
        assertTrue(oauthUrl.contains("code_challenge_method=S256"))

        val rcloneAuthorizeOut = """
            Paste the following into your remote machine --->
            {"access_token":"ya29.only_json","token_type":"Bearer","refresh_token":"1//json_refresh"}
            <---End paste
        """.trimIndent()
        val parsedJson = RcloneConfigParser.parse(rcloneAuthorizeOut)
        assertEquals("ya29.only_json", parsedJson?.accessToken)
        assertEquals("1//json_refresh", parsedJson?.refreshToken)
    }

    @Test
    fun webDavStreamingUploadStreamsBytesReportsProgressAndSkipsRedundantMkcol() = runBlocking {
        val methodsSeen = mutableListOf<String>()
        var uploadedBodyBytes = ByteArray(0)
        val tmpFile = kotlin.io.path.createTempFile("flowbox_up_", ".bin").toFile().apply {
            writeBytes(ByteArray(300 * 1024) { idx -> (idx % 251).toByte() })
        }
        try {
            val mockClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    methodsSeen += "${req.method}:${req.url.encodedPath}"
                    when {
                        req.method == "PROPFIND" && req.url.encodedPath.endsWith("/docker/") -> {
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(207)
                                .message("Multi-Status")
                                .body(
                                    """
                                    <D:multistatus xmlns:D="DAV:">
                                      <D:response>
                                        <D:href>/docker/</D:href>
                                        <D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat>
                                      </D:response>
                                    </D:multistatus>
                                    """.trimIndent().toResponseBody("application/xml".toMediaType()),
                                )
                                .build()
                        }
                        req.method == "PUT" -> {
                            val sink = okio.Buffer()
                            req.body!!.writeTo(sink)
                            uploadedBodyBytes = sink.readByteArray()
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(201)
                                .message("Created")
                                .body("".toResponseBody(null))
                                .build()
                        }
                        req.method == "PROPFIND" -> {
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(207)
                                .message("Multi-Status")
                                .body(
                                    """
                                    <D:multistatus xmlns:D="DAV:">
                                      <D:response>
                                        <D:href>/docker/${tmpFile.name}</D:href>
                                        <D:propstat>
                                          <D:prop><D:getcontentlength>${tmpFile.length()}</D:getcontentlength></D:prop>
                                          <D:status>HTTP/1.1 200 OK</D:status>
                                        </D:propstat>
                                      </D:response>
                                    </D:multistatus>
                                    """.trimIndent().toResponseBody("application/xml".toMediaType()),
                                )
                                .build()
                        }
                        else -> Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(404).message("Not Found").build()
                    }
                }
                .build()

            val provider = WebDavProvider(credentialStore, mockClient)
            val account = RemoteAccount(
                id = "syn_test",
                displayName = "Synology",
                protocol = RemoteProtocol.WEBDAV,
                hostOrEndpoint = "http://192.168.1.9:5005",
                username = "admin",
                useTls = false,
            )
            val creds = RemoteCredentials(username = "admin", password = "pw")
            val progressSnapshots = mutableListOf<Long>()
            val item = provider.uploadFile(
                account = account,
                credentials = creds,
                localFile = tmpFile,
                remotePath = "/docker/${tmpFile.name}",
            ) { uploaded, _ ->
                progressSnapshots += uploaded
            }.getOrThrow()

            assertEquals(tmpFile.length(), item.sizeBytes)
            assertEquals(tmpFile.length().toInt(), uploadedBodyBytes.size)
            assertTrue(progressSnapshots.size >= 3)
            assertEquals(tmpFile.length(), progressSnapshots.last())
            assertFalse(methodsSeen.any { it.startsWith("MKCOL:") })
        } finally {
            tmpFile.delete()
        }
    }

    @Test
    fun webDavUpload403ProducesClearDiagnosticInsteadOfRawErrorContacting() = runBlocking {
        val tmpFile = kotlin.io.path.createTempFile("flowbox_403_", ".apk").toFile().apply {
            writeText("apk-payload")
        }
        try {
            val mockClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(403)
                        .message("Forbidden")
                        .body("Permission denied on root".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
                .build()

            val provider = WebDavProvider(credentialStore, mockClient)
            val account = RemoteAccount(
                id = "syn_403",
                displayName = "Synology",
                protocol = RemoteProtocol.WEBDAV,
                hostOrEndpoint = "http://192.168.1.9:5005",
                username = "admin",
                useTls = false,
            )
            val result = provider.uploadFile(
                account = account,
                credentials = RemoteCredentials("admin", "pw"),
                localFile = tmpFile,
                remotePath = "/${tmpFile.name}",
            ) { _, _ -> }

            assertTrue(result.isFailure)
            val msg = result.exceptionOrNull()?.message.orEmpty()
            assertTrue(msg.startsWith("HTTP 403"))
            assertTrue(msg.contains("共用資料夾"))
        } finally {
            tmpFile.delete()
        }
    }

    private fun buildSyntheticNetShareEnumStub(shares: List<Triple<String, Int, String>>): ByteArray {
        val out = ByteArrayOutputStream()
        fun writeU32(v: Long) {
            out.write((v and 0xFF).toInt())
            out.write(((v ushr 8) and 0xFF).toInt())
            out.write(((v ushr 16) and 0xFF).toInt())
            out.write(((v ushr 24) and 0xFF).toInt())
        }
        fun writeNdrString(s: String) {
            while ((out.size() and 3) != 0) out.write(0)
            val withNull = "$s\u0000"
            writeU32(withNull.length.toLong())
            writeU32(0L)
            writeU32(withNull.length.toLong())
            out.write(withNull.toByteArray(Charsets.UTF_16LE))
        }
        writeU32(1L) // Level = 1
        writeU32(1L) // Switch = 1
        writeU32(0x00020000L) // Container ref
        writeU32(shares.size.toLong()) // EntriesRead
        writeU32(0x00020004L) // Array ref
        writeU32(shares.size.toLong()) // MaxCount
        shares.forEachIndexed { idx, (_, type, _) ->
            writeU32((0x00020010 + idx * 8).toLong())
            writeU32(type.toLong() and 0xFFFFFFFFL)
            writeU32((0x00020014 + idx * 8).toLong())
        }
        shares.forEach { (name, _, remark) ->
            writeNdrString(name)
            writeNdrString(remark)
        }
        return out.toByteArray()
    }

    @Test
    fun cloudFileSorterHandlesAllFieldsAndDirectionsWithFoldersFirst() {
        val folder = RemoteFileItem(
            id = "dir",
            accountId = "a1",
            name = "ZetaFolder",
            remotePath = "/ZetaFolder",
            isDirectory = true,
            sizeBytes = 0L,
            lastModifiedMillis = 100L,
            createdAtMillis = 100L,
        )
        val file1 = RemoteFileItem(
            id = "f1",
            accountId = "a1",
            name = "ep2.mkv",
            remotePath = "/ep2.mkv",
            isDirectory = false,
            sizeBytes = 500L,
            lastModifiedMillis = 300L,
            createdAtMillis = 50L,
            mimeType = "video/x-matroska",
        )
        val file2 = RemoteFileItem(
            id = "f2",
            accountId = "a1",
            name = "ep10.mp4",
            remotePath = "/ep10.mp4",
            isDirectory = false,
            sizeBytes = 100L,
            lastModifiedMillis = 200L,
            createdAtMillis = 400L,
            mimeType = "video/mp4",
        )
        val file3 = RemoteFileItem(
            id = "f3",
            accountId = "a1",
            name = "notes.aac",
            remotePath = "/notes.aac",
            isDirectory = false,
            sizeBytes = 900L,
            lastModifiedMillis = 150L,
            createdAtMillis = 0L, // falls back to lastModifiedMillis (150L)
            mimeType = "audio/aac",
        )
        val items = listOf(file2, file3, folder, file1)

        // NAME asc (natural order: ep2 before ep10)
        assertEquals(
            listOf("ZetaFolder", "ep2.mkv", "ep10.mp4", "notes.aac"),
            CloudFileSorter.sort(items, CloudSortField.NAME, SortDirection.ASCENDING).map { it.name },
        )
        // NAME desc (folders stay first)
        assertEquals(
            listOf("ZetaFolder", "notes.aac", "ep10.mp4", "ep2.mkv"),
            CloudFileSorter.sort(items, CloudSortField.NAME, SortDirection.DESCENDING).map { it.name },
        )
        // SIZE desc
        assertEquals(
            listOf("ZetaFolder", "notes.aac", "ep2.mkv", "ep10.mp4"),
            CloudFileSorter.sort(items, CloudSortField.SIZE, SortDirection.DESCENDING).map { it.name },
        )
        // MODIFIED_DATE desc
        assertEquals(
            listOf("ZetaFolder", "ep2.mkv", "ep10.mp4", "notes.aac"),
            CloudFileSorter.sort(items, CloudSortField.MODIFIED_DATE, SortDirection.DESCENDING).map { it.name },
        )
        // CREATED_DATE asc (f1=50, f3 falls back to 150, f2=400)
        assertEquals(
            listOf("ZetaFolder", "ep2.mkv", "notes.aac", "ep10.mp4"),
            CloudFileSorter.sort(items, CloudSortField.CREATED_DATE, SortDirection.ASCENDING).map { it.name },
        )
        // TYPE asc (aac, mkv, mp4)
        assertEquals(
            listOf("ZetaFolder", "notes.aac", "ep2.mkv", "ep10.mp4"),
            CloudFileSorter.sort(items, CloudSortField.TYPE, SortDirection.ASCENDING).map { it.name },
        )
    }
}
