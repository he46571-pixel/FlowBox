package com.flowbox.feature.player

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import com.flowbox.core.model.PlaybackSourceType
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared in-process ExoPlayer holder so both `PlayerRoute` (video surface + gestures)
 * and `FlowBoxPlaybackService` (`MediaSessionService` background audio + lock-screen controls)
 * operate on a single unified player instance without surface detachment across IPC.
 */
@OptIn(UnstableApi::class)
object FlowBoxPlayerHolder {
    private val lock = Any()

    @Volatile
    private var player: ExoPlayer? = null

    @Volatile
    private var httpDataSourceFactory: DefaultHttpDataSource.Factory? = null

    private val _backgroundAudioEnabled = MutableStateFlow(true)
    val backgroundAudioEnabled: StateFlow<Boolean> = _backgroundAudioEnabled.asStateFlow()

    @Volatile
    var activeItemId: String? = null

    fun setBackgroundAudioEnabled(enabled: Boolean) {
        _backgroundAudioEnabled.value = enabled
    }

    fun resolveWakeModeForSource(sourceType: PlaybackSourceType): Int = when (sourceType) {
        PlaybackSourceType.LOCAL_FILE -> C.WAKE_MODE_LOCAL
        PlaybackSourceType.TORRENT_SEQUENTIAL,
        PlaybackSourceType.REMOTE_STREAM,
        PlaybackSourceType.DIRECT_HTTP -> C.WAKE_MODE_NETWORK
    }

    fun updateWakeModeForSource(sourceType: PlaybackSourceType) {
        player?.setWakeMode(resolveWakeModeForSource(sourceType))
    }

    fun ensurePlayer(context: Context): ExoPlayer {
        player?.let { return it }
        synchronized(lock) {
            player?.let { return it }
            val appCtx = context.applicationContext
            val renderersFactory = DefaultRenderersFactory(appCtx)
                .setEnableDecoderFallback(true)

            val httpFactory = DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(20_000)
                .setUserAgent("FlowBox/1.0 (Android; Media3)")
            httpDataSourceFactory = httpFactory

            val dataSourceFactory = DefaultDataSource.Factory(appCtx, httpFactory)
            val mediaSourceFactory = DefaultMediaSourceFactory(appCtx)
                .setDataSourceFactory(dataSourceFactory)

            val audioAttributes = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build()

            return ExoPlayer.Builder(appCtx, renderersFactory)
                .setMediaSourceFactory(mediaSourceFactory)
                .setAudioAttributes(audioAttributes, true)
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .build()
                .also { player = it }
        }
    }

    fun updateHttpHeaders(headers: Map<String, String>) {
        val factory = httpDataSourceFactory ?: return
        val sanitized = headers.filterKeys { it.isNotBlank() }
        factory.setDefaultRequestProperties(sanitized)
    }

    fun pauseOrStopIfNotBackgrounding() {
        val current = player ?: return
        if (!_backgroundAudioEnabled.value) {
            current.playWhenReady = false
            current.pause()
        }
    }

    fun releasePlayer() {
        synchronized(lock) {
            player?.release()
            player = null
            httpDataSourceFactory = null
            activeItemId = null
            _backgroundAudioEnabled.value = true
        }
    }
}

class FlowBoxPlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = FlowBoxPlayerHolder.ensurePlayer(applicationContext)
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val sessionActivityPendingIntent = launchIntent?.let { intent ->
            PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        mediaSession = MediaSession.Builder(this, player)
            .apply {
                if (sessionActivityPendingIntent != null) {
                    setSessionActivity(sessionActivityPendingIntent)
                }
            }
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        val keepPlaying = FlowBoxPlayerHolder.backgroundAudioEnabled.value &&
            player != null &&
            player.playWhenReady &&
            player.mediaItemCount > 0
        if (!keepPlaying) {
            player?.pause()
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            if (!FlowBoxPlayerHolder.backgroundAudioEnabled.value) {
                player.pause()
            }
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        fun connectSessionController(context: Context): ListenableFuture<MediaController> {
            val appCtx = context.applicationContext
            val token = SessionToken(appCtx, ComponentName(appCtx, FlowBoxPlaybackService::class.java))
            return MediaController.Builder(appCtx, token).buildAsync()
        }
    }
}
