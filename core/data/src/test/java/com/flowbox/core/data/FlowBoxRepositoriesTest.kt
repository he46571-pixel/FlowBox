package com.flowbox.core.data

import com.flowbox.core.data.di.InMemoryFlowBoxRepositories
import com.flowbox.core.model.AppThemePreset
import com.flowbox.core.model.AutoArchiveRule
import com.flowbox.core.model.ContentViewMode
import com.flowbox.core.model.DownloadSourceType
import com.flowbox.core.model.DownloadStatus
import com.flowbox.core.model.DownloadTask
import com.flowbox.core.model.PlaybackItem
import com.flowbox.core.model.PlaybackSourceType
import com.flowbox.core.model.ProgressBarStyle
import com.flowbox.core.model.RemoteAccount
import com.flowbox.core.model.RemoteProtocol
import com.flowbox.core.model.SchedulePolicy
import com.flowbox.core.model.SiteCookieRecord
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowBoxRepositoriesTest {

    @Test
    fun `download repository tracks lifecycle progress and cleanup`() = runTest {
        val repos = InMemoryFlowBoxRepositories()
        val task = DownloadTask(
            id = "dl-1",
            title = "Sample 4K",
            sourceUrl = "https://example.com/v1",
            sourceType = DownloadSourceType.YT_DLP,
            status = DownloadStatus.QUEUED,
        )
        repos.downloads.upsertTask(task)
        repos.downloads.updateProgress(
            taskId = "dl-1",
            progress = 0.65f,
            downloadedBytes = 650L,
            totalBytes = 1000L,
            speedBytesPerSec = 100L,
            etaSeconds = 3L,
            readyForStreaming = true,
            streamBufferPercent = 0.08f,
        )

        val mid = repos.downloads.getTaskById("dl-1")
        assertNotNull(mid)
        assertEquals(0.65f, mid!!.progress, 0.001f)
        assertTrue(mid.readyForStreaming)

        repos.downloads.updateStatus("dl-1", DownloadStatus.COMPLETED, outputPath = "/storage/video.mp4")
        val done = repos.downloads.getTaskById("dl-1")
        assertEquals(DownloadStatus.COMPLETED, done!!.status)
        assertEquals(1f, done.progress, 0.001f)
        assertEquals("/storage/video.mp4", done.outputPath)

        repos.downloads.clearCompleted()
        assertTrue(repos.downloads.observeTasks().first().isEmpty())
    }

    @Test
    fun `settings repository updates theme progress style and schedule policy`() = runTest {
        val repos = InMemoryFlowBoxRepositories()
        repos.settings.updateThemePreset(AppThemePreset.MATCHA)
        repos.settings.updateProgressBarStyle(ProgressBarStyle.LIQUID_WAVE)
        repos.settings.updateSchedulePolicy(
            SchedulePolicy(enabled = true, requireWifi = true, requireCharging = true, startHour = 2, endHour = 6),
        )

        val current = repos.settings.observeSettings().first()
        assertEquals(AppThemePreset.MATCHA, current.themePreset)
        assertEquals(ProgressBarStyle.LIQUID_WAVE, current.progressBarStyle)
        assertTrue(current.schedulePolicy.enabled)
        assertEquals(2, current.schedulePolicy.startHour)
    }

    @Test
    fun `remote account repository isolates credentials and supports auto archive rules`() = runTest {
        val repos = InMemoryFlowBoxRepositories()
        val nas = RemoteAccount(
            id = "smb-1",
            displayName = "Synology NAS",
            protocol = RemoteProtocol.SMB,
            hostOrEndpoint = "192.168.1.50",
            shareName = "Media",
            username = "flowbox",
            isConnected = true,
        )
        repos.remoteAccounts.upsertAccount(
            account = nas,
            credentials = RemoteCredentials(username = "flowbox", password = "secret"),
        )

        assertEquals("secret", repos.remoteAccounts.getCredentials("smb-1")?.password)

        val rule = AutoArchiveRule(
            id = "rule-1",
            name = "Archive to NAS",
            targetAccountId = "smb-1",
            targetRemoteFolder = "/Videos/Inbox",
            deleteLocalAfterUpload = true,
        )
        repos.autoArchive.upsertRule(rule)
        assertEquals(rule, repos.autoArchive.getRuleById("rule-1"))

        repos.remoteAccounts.deleteAccount("smb-1")
        assertNull(repos.remoteAccounts.getCredentials("smb-1"))
    }

    @Test
    fun `cookie repository exports netscape cookie format and playback history stores resume position`() = runTest {
        val repos = InMemoryFlowBoxRepositories()
        repos.cookies.saveCookie(
            SiteCookieRecord(
                domain = "https://www.bilibili.com/video/123",
                cookieString = "SESSDATA=abc123; bili_jct=xyz789",
            ),
        )

        val netscape = repos.cookies.formatNetscapeCookies("www.bilibili.com")
        assertTrue(netscape.contains("# Netscape HTTP Cookie File"))
        assertTrue(netscape.contains(".www.bilibili.com\tTRUE\t/\tTRUE\t0\tSESSDATA\tabc123"))

        val item = PlaybackItem(
            id = "pb-1",
            title = "Interstellar.mkv",
            uri = "http://127.0.0.1:8080/stream/1",
            sourceType = PlaybackSourceType.REMOTE_STREAM,
            durationMillis = 10_000_000L,
        )
        repos.playbackHistory.savePlaybackState(item, 1_234_567L)
        assertEquals(1_234_567L, repos.playbackHistory.getLastPosition("pb-1"))
    }

    @Test
    fun `settings repository persists download threads view mode and resolves parent domain cookies`() = runTest {
        val repos = InMemoryFlowBoxRepositories()
        repos.settings.updateDownloadThreads(12)
        repos.settings.updateContentViewMode(ContentViewMode.GRID)

        var current = repos.settings.observeSettings().first()
        assertEquals(12, current.downloadThreads)
        assertEquals(ContentViewMode.GRID, current.contentViewMode)

        repos.settings.updateDownloadThreads(99)
        current = repos.settings.observeSettings().first()
        assertEquals(32, current.downloadThreads)

        repos.cookies.saveCookie(
            SiteCookieRecord(
                domain = "bilibili.com",
                cookieString = "SESSDATA=rootcookie",
            ),
        )
        val subDomainCookie = repos.cookies.getCookieForDomain("m.bilibili.com")
        assertNotNull(subDomainCookie)
        assertEquals("SESSDATA=rootcookie", subDomainCookie!!.cookieString)
        val exported = repos.cookies.formatNetscapeCookies("m.bilibili.com")
        assertTrue(exported.contains("SESSDATA\trootcookie"))
    }
}
