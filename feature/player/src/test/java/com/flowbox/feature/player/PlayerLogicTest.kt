package com.flowbox.feature.player

import androidx.media3.common.C
import com.flowbox.core.data.repository.InMemoryPlaybackHistoryRepository
import com.flowbox.core.model.PlaybackItem
import com.flowbox.core.model.PlaybackSourceType
import com.flowbox.core.model.SubtitleTrack
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PlayerLogicTest {

    @Test
    fun `speed cycling traverses 0_5x through 3_0x and wraps`() {
        var speed = 0.5f
        val visited = mutableListOf(speed)
        repeat(PlayerSpeedCycle.SPEED_PRESETS.size) {
            speed = PlayerSpeedCycle.nextSpeed(speed)
            visited += speed
        }
        assertEquals(listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f, 0.5f), visited)
        assertEquals(1.0f, PlayerSpeedCycle.nextSpeed(1.8f))
        assertEquals("1.0x", PlayerSpeedCycle.formatSpeedLabel(1.0f))
        assertEquals("1.25x", PlayerSpeedCycle.formatSpeedLabel(1.25f))
        assertEquals("2.0x", PlayerSpeedCycle.formatSpeedLabel(2.0f))
        assertEquals("3.0x", PlayerSpeedCycle.formatSpeedLabel(3.0f))
    }

    @Test
    fun `seek clamping horizontal drag and skip intro stay within bounds`() {
        assertEquals(0L, SeekMath.clampSeekPosition(-5_000L, 120_000L))
        assertEquals(120_000L, SeekMath.clampSeekPosition(150_000L, 120_000L))
        assertEquals(45_000L, SeekMath.clampSeekPosition(45_000L, 120_000L))
        assertEquals(0L, SeekMath.clampSeekPosition(-100L, 0L))

        val forward = SeekMath.computeHorizontalDragSeekTarget(
            startPositionMs = 30_000L,
            dragDeltaPx = 500f,
            containerWidthPx = 1000f,
            durationMs = 180_000L,
        )
        assertEquals(75_000L, forward)

        val clampedEnd = SeekMath.computeHorizontalDragSeekTarget(
            startPositionMs = 170_000L,
            dragDeltaPx = 500f,
            containerWidthPx = 1000f,
            durationMs = 180_000L,
        )
        assertEquals(180_000L, clampedEnd)

        assertEquals(95_000L, SeekMath.computeSkipIntroTarget(10_000L, 300_000L))
        assertEquals(120_000L, SeekMath.computeSkipIntroTarget(80_000L, 120_000L))

        assertEquals("04:05", SeekMath.formatTimestamp(245_000L))
        assertEquals("01:14:20", SeekMath.formatTimestamp(4_460_000L))
    }

    @Test
    fun `external player routing selects FileProvider for local files and resolves external subtitles`() {
        val localRaw = PlaybackItem(
            id = "local_1",
            title = "Movie.mp4",
            uri = "/storage/emulated/0/Download/FlowBox/Movie.mp4",
            sourceType = PlaybackSourceType.LOCAL_FILE,
        )
        val localTarget = ExternalPlayerRouting.resolveExternalTarget(localRaw, null)
        assertEquals(
            ExternalPlayerTarget.LocalFileProviderTarget("/storage/emulated/0/Download/FlowBox/Movie.mp4"),
            localTarget,
        )

        val localFileUri = localRaw.copy(uri = "file:///storage/emulated/0/Movies/Clip%201.mkv")
        val decodedLocalTarget = ExternalPlayerRouting.resolveExternalTarget(localFileUri, null)
        assertEquals(
            ExternalPlayerTarget.LocalFileProviderTarget("/storage/emulated/0/Movies/Clip 1.mkv"),
            decodedLocalTarget,
        )

        val remote = PlaybackItem(
            id = "remote_1",
            title = "NAS.mkv",
            uri = "",
            sourceType = PlaybackSourceType.REMOTE_STREAM,
            remoteAccountId = "smb_1",
            remotePath = "/movies/NAS.mkv",
        )
        val remoteTarget = ExternalPlayerRouting.resolveExternalTarget(
            remote,
            resolvedRemoteUrl = "http://127.0.0.1:18080/stream/nas.mkv",
        )
        assertEquals(
            ExternalPlayerTarget.DirectStreamTarget("http://127.0.0.1:18080/stream/nas.mkv"),
            remoteTarget,
        )

        val btHttp = PlaybackItem(
            id = "bt_1",
            title = "Torrent.mp4",
            uri = "http://127.0.0.1:19000/torrent/0",
            sourceType = PlaybackSourceType.TORRENT_SEQUENTIAL,
        )
        assertEquals(
            ExternalPlayerTarget.DirectStreamTarget("http://127.0.0.1:19000/torrent/0"),
            ExternalPlayerRouting.resolveExternalTarget(btHttp, null),
        )
        assertTrue(ExternalPlayerRouting.normalizePlayableUri("/tmp/sample.mp4").startsWith("file:///"))

        val malformed = "/file:/file:/storage/emulated/0/Download/FlowBox/44112938960_u1-1-192.mp4"
        assertEquals(
            "file:///storage/emulated/0/Download/FlowBox/44112938960_u1-1-192.mp4",
            ExternalPlayerRouting.normalizePlayableUri(malformed),
        )
        assertEquals(
            ExternalPlayerTarget.LocalFileProviderTarget("/storage/emulated/0/Download/FlowBox/44112938960_u1-1-192.mp4"),
            ExternalPlayerRouting.resolveExternalTarget(localRaw.copy(uri = malformed), null),
        )

        val subs = listOf(
            SubtitleTrack(id = "emb_1", label = "Embedded", uri = "", isEmbedded = true),
            SubtitleTrack(
                id = "sub_local",
                label = "Movie.cht.ass",
                uri = "/file:/file:/storage/emulated/0/Movies/Movie.cht.ass",
                isEmbedded = false,
            ),
            SubtitleTrack(
                id = "sub_remote",
                label = "Movie.chs.srt",
                uri = "http://127.0.0.1:18080/stream?path=%2FMovie.chs.srt",
                isEmbedded = false,
            ),
        )
        assertEquals(
            ExternalSubtitleTarget.LocalFileProviderTarget("/storage/emulated/0/Movies/Movie.cht.ass"),
            ExternalPlayerRouting.resolveExternalSubtitleTarget(subs),
        )
        assertEquals(
            ExternalSubtitleTarget.DirectUriTarget("http://127.0.0.1:18080/stream?path=%2FMovie.chs.srt"),
            ExternalPlayerRouting.resolveExternalSubtitleTarget(subs, preferredSubtitleId = "sub_remote"),
        )
    }

    @Test
    fun `resume threshold ignores beginning and near-end positions and persists history`() = runTest {
        assertNull(ResumePolicy.resolveResumePosition(savedPositionMs = 2_500L, fallbackItemPositionMs = 0L, durationMs = 120_000L))
        assertNull(ResumePolicy.resolveResumePosition(savedPositionMs = 116_000L, fallbackItemPositionMs = 0L, durationMs = 120_000L))
        assertEquals(
            42_000L,
            ResumePolicy.resolveResumePosition(savedPositionMs = 42_000L, fallbackItemPositionMs = 10_000L, durationMs = 120_000L),
        )
        assertEquals(
            18_000L,
            ResumePolicy.resolveResumePosition(savedPositionMs = 0L, fallbackItemPositionMs = 18_000L, durationMs = 120_000L),
        )

        val history = InMemoryPlaybackHistoryRepository()
        val item = PlaybackItem(
            id = "vid_99",
            title = "Interstellar",
            uri = "/storage/emulated/0/Movies/interstellar.mp4",
            sourceType = PlaybackSourceType.LOCAL_FILE,
            durationMillis = 10_000_000L,
        )
        history.savePlaybackState(item, 4_460_000L)
        val restored = history.getLastPosition("vid_99")
        assertEquals(4_460_000L, ResumePolicy.resolveResumePosition(restored, 0L, item.durationMillis))
    }

    @Test
    fun `sibling episode natural sorting and local discovery attach sidecars`() {
        val rawNames = listOf("EP10.mkv", "EP2.mkv", "EP1.mkv", "EP20.mkv", "EP03.mkv")
        val sortedNames = rawNames.sortedWith(EpisodeNavigator::naturalCompare)
        assertEquals(listOf("EP1.mkv", "EP2.mkv", "EP03.mkv", "EP10.mkv", "EP20.mkv"), sortedNames)

        val zhNames = listOf("第10集.mp4", "第2集.mp4", "第1集.mp4")
        assertEquals(listOf("第1集.mp4", "第2集.mp4", "第10集.mp4"), zhNames.sortedWith(EpisodeNavigator::naturalCompare))

        assertTrue(EpisodeNavigator.isSubtitleStemMatch("Show EP1", "Show EP1"))
        assertTrue(EpisodeNavigator.isSubtitleStemMatch("Show EP1", "Show EP1.cht"))
        assertTrue(EpisodeNavigator.isSubtitleStemMatch("Show EP1", "Show EP1_chs"))
        assertFalse(EpisodeNavigator.isSubtitleStemMatch("Show EP1", "Show EP10"))

        val tempDir = Files.createTempDirectory("flowbox_episodes").toFile()
        try {
            File(tempDir, "Anime_EP10.mkv").writeText("v10")
            val ep2 = File(tempDir, "Anime_EP2.mkv").apply { writeText("v2") }
            File(tempDir, "Anime_EP1.mkv").writeText("v1")
            File(tempDir, "Anime_EP2.cht.ass").writeText("[Script Info]")
            File(tempDir, "Anime_EP20.srt").writeText("other")
            File(tempDir, "poster.jpg").writeText("img")

            val currentItem = PlaybackItem(
                id = "custom_id_ep2",
                title = ep2.name,
                uri = ExternalPlayerRouting.toFileTripleSlashUri(ep2.absolutePath),
                sourceType = PlaybackSourceType.LOCAL_FILE,
            )

            val episodes = EpisodeNavigator.discoverLocalSiblingVideos(currentItem)
            assertEquals(listOf("Anime_EP1.mkv", "Anime_EP2.mkv", "Anime_EP10.mkv"), episodes.map { it.title })
            assertEquals("custom_id_ep2", episodes[1].id)
            assertEquals(1, episodes[1].subtitleTracks.size)
            assertEquals("Anime_EP2.cht.ass", episodes[1].subtitleTracks.first().label)
            assertTrue(episodes[0].subtitleTracks.isEmpty())

            val neighbors = EpisodeNavigator.resolveNeighbors(episodes, currentItem)
            assertEquals(1, neighbors.currentIndex)
            assertEquals(3, neighbors.totalCount)
            assertEquals("Anime_EP1.mkv", neighbors.previous?.title)
            assertEquals("Anime_EP10.mkv", neighbors.next?.title)

            val firstNeighbors = EpisodeNavigator.resolveNeighbors(episodes, episodes.first())
            assertNull(firstNeighbors.previous)
            assertNotNull(firstNeighbors.next)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `a-b repeat loop validates span bounds and loop triggers`() {
        val nearEnd = AbRepeatMath.setPointA(positionMs = 59_700L, durationMs = 60_000L)
        assertTrue(nearEnd is AbPointResult.Invalid)

        val validA = AbRepeatMath.setPointA(positionMs = 12_000L, durationMs = 60_000L)
        assertTrue(validA is AbPointResult.Updated)
        val pointA = (validA as AbPointResult.Updated).state.pointAMs!!
        assertEquals(12_000L, pointA)

        // Setting B before or too close to A must fail cleanly
        assertTrue(AbRepeatMath.setPointB(pointA, positionMs = 10_000L, durationMs = 60_000L) is AbPointResult.Invalid)
        assertTrue(AbRepeatMath.setPointB(pointA, positionMs = 12_300L, durationMs = 60_000L) is AbPointResult.Invalid)

        val validB = AbRepeatMath.setPointB(pointA, positionMs = 75_000L, durationMs = 60_000L)
        assertTrue(validB is AbPointResult.Updated)
        val activeState = (validB as AbPointResult.Updated).state
        assertTrue(activeState.isActive)
        assertEquals(60_000L, activeState.pointBMs)

        assertFalse(AbRepeatMath.shouldLoopBack(30_000L, activeState, isEnded = false))
        assertTrue(AbRepeatMath.shouldLoopBack(60_000L, activeState, isEnded = false))
        assertTrue(AbRepeatMath.shouldLoopBack(59_900L, activeState, isEnded = true))
        assertFalse(AbRepeatMath.shouldLoopBack(30_000L, AbLoopState(), isEnded = true))
    }

    @Test
    fun `wake mode loudness boost pip aspect clamping and concise errors work cleanly`() {
        assertEquals(C.WAKE_MODE_LOCAL, FlowBoxPlayerHolder.resolveWakeModeForSource(PlaybackSourceType.LOCAL_FILE))
        assertEquals(C.WAKE_MODE_NETWORK, FlowBoxPlayerHolder.resolveWakeModeForSource(PlaybackSourceType.REMOTE_STREAM))
        assertEquals(C.WAKE_MODE_NETWORK, FlowBoxPlayerHolder.resolveWakeModeForSource(PlaybackSourceType.DIRECT_HTTP))
        assertEquals(C.WAKE_MODE_NETWORK, FlowBoxPlayerHolder.resolveWakeModeForSource(PlaybackSourceType.TORRENT_SEQUENTIAL))

        assertEquals(0, LoudnessBoostMath.percentToGainMb(100))
        assertEquals(500, LoudnessBoostMath.percentToGainMb(150))
        assertEquals(1000, LoudnessBoostMath.percentToGainMb(200))
        assertEquals(1000, LoudnessBoostMath.percentToGainMb(250))

        assertEquals(16 to 9, PipMath.clampAspectRatio(0, 0))
        assertEquals(1920 to 1080, PipMath.clampAspectRatio(1920, 1080))
        assertEquals(238 to 100, PipMath.clampAspectRatio(3840, 1080))
        assertEquals(42 to 100, PipMath.clampAspectRatio(720, 2400))

        val rawUrlError = "Source error at http://127.0.0.1:54321/stream?accountId=gd1&path=%2Fmovies%2Fvery_long_file.mkv&token=secretToken123456"
        val formatted = PlaybackErrorFormatter.format(rawUrlError, "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED")
        assertFalse(formatted.detail.contains("secretToken123456"))
        assertTrue(formatted.detail.length <= 140)
        assertEquals("串流連線中斷或逾時", formatted.title)

        assertEquals("0.0s", SubtitleDelayFormatter.formatDelaySeconds(0L))
        assertEquals("+0.5s", SubtitleDelayFormatter.formatDelaySeconds(500L))
        assertEquals("-0.5s", SubtitleDelayFormatter.formatDelaySeconds(-500L))
        assertEquals("-1.5s", SubtitleDelayFormatter.formatDelaySeconds(-1_500L))
    }

    @Test
    fun `audio folder discovery and play queue repeat shuffle pick next tracks cleanly`() {
        val tempDir = kotlin.io.path.createTempDirectory("flowbox_audio_playlist_").toFile()
        try {
            val s1 = File(tempDir, "01 Intro.mp3").apply { writeText("a") }
            val s2 = File(tempDir, "02 Ballad.m4a").apply { writeText("b") }
            val s3 = File(tempDir, "03 Encore.flac").apply { writeText("c") }
            val vid = File(tempDir, "clip.mp4").apply { writeText("v") }

            val current = PlaybackItem(
                id = s1.absolutePath,
                title = s1.name,
                uri = ExternalPlayerRouting.toFileTripleSlashUri(s1.absolutePath),
                sourceType = PlaybackSourceType.LOCAL_FILE,
                mimeType = "audio/mpeg",
            )
            val discovered = EpisodeNavigator.discoverLocalSiblingVideos(current)
            assertEquals(listOf("01 Intro.mp3", "02 Ballad.m4a", "03 Encore.flac"), discovered.map { it.title })
            assertFalse(discovered.any { it.title == vid.name })

            // Single loop returns active track
            assertEquals(
                s1.absolutePath,
                EpisodeNavigator.pickNextTrack(discovered, discovered[0], PlayQueueLoopMode.SINGLE_LOOP)?.id,
            )
            // Sequential stops after last track
            assertEquals(s2.absolutePath, EpisodeNavigator.pickNextTrack(discovered, discovered[0], PlayQueueLoopMode.SEQUENTIAL)?.id)
            assertNull(EpisodeNavigator.pickNextTrack(discovered, discovered[2], PlayQueueLoopMode.SEQUENTIAL))
            // List loop wraps from last track back to first track
            assertEquals(s1.absolutePath, EpisodeNavigator.pickNextTrack(discovered, discovered[2], PlayQueueLoopMode.LIST_LOOP)?.id)
            // Shuffle avoids current and already played tracks
            val shuffled = EpisodeNavigator.pickNextTrack(
                episodes = discovered,
                currentItem = discovered[0],
                mode = PlayQueueLoopMode.SHUFFLE,
                playedIds = setOf(s1.absolutePath, s2.absolutePath),
                randomIndexProvider = { 0 },
            )
            assertEquals(s3.absolutePath, shuffled?.id)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
