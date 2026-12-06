package com.flowbox.feature.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.media.AudioManager
import android.media.MediaScannerConnection
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Rational
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.core.designsystem.FlowBoxGlassCard
import com.flowbox.core.designsystem.LocalFlowBoxColors
import com.flowbox.core.model.PlaybackItem
import com.flowbox.core.model.PlaybackSourceType
import com.flowbox.core.model.SubtitleTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class DragGestureMode {
    NONE,
    BRIGHTNESS,
    VOLUME,
    SEEK,
}

private data class SelectableTrackOption(
    val id: String,
    val label: String,
    val language: String?,
    val group: Tracks.Group,
    val trackIndex: Int,
    val isSelected: Boolean,
)

@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@OptIn(UnstableApi::class)
@Composable
fun PlayerRoute(
    item: PlaybackItem,
    appContainer: FlowBoxAppContainer,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFlowBoxColors.current
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = remember(context) { context.findActivity() }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    val scope = rememberCoroutineScope()

    val exoPlayer = remember(context) { FlowBoxPlayerHolder.ensurePlayer(context) }
    val backgroundAudioEnabled by FlowBoxPlayerHolder.backgroundAudioEnabled.collectAsStateWithLifecycle()

    var activeItem by remember(item) { mutableStateOf(item) }
    var siblingEpisodes by remember(item.id) { mutableStateOf<List<PlaybackItem>>(emptyList()) }
    val episodeNeighbors = remember(siblingEpisodes, activeItem) {
        EpisodeNavigator.resolveNeighbors(siblingEpisodes, activeItem)
    }

    var controllerFuture by remember {
        mutableStateOf(FlowBoxPlaybackService.connectSessionController(context))
    }

    var resolvedStreamUrl by remember(
        activeItem.id,
        activeItem.uri,
        activeItem.remoteAccountId,
        activeItem.remotePath,
    ) {
        mutableStateOf<String?>(null)
    }
    var isResolvingSource by remember(activeItem.id) { mutableStateOf(false) }
    var playbackError by remember(activeItem.id) { mutableStateOf<ConcisePlaybackError?>(null) }
    var resolutionAttempt by remember { mutableIntStateOf(0) }
    var forceRePrepareNonce by remember { mutableIntStateOf(0) }
    var lastHandledForcePrepareNonce by remember { mutableIntStateOf(0) }
    var pendingRetryPositionMs by remember { mutableLongStateOf(-1L) }

    var isPlaying by remember { mutableStateOf(exoPlayer.isPlaying) }
    var isBuffering by remember { mutableStateOf(exoPlayer.playbackState == Player.STATE_BUFFERING) }
    var exoPlaybackState by remember { mutableIntStateOf(exoPlayer.playbackState) }
    var isPlayWhenReady by remember { mutableStateOf(exoPlayer.playWhenReady) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var bufferedPositionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(activeItem.durationMillis) }
    var videoResolutionLabel by remember(activeItem.id) {
        mutableStateOf(resolveInitialBadge(activeItem))
    }
    var videoWidth by remember { mutableIntStateOf(1920) }
    var videoHeight by remember { mutableIntStateOf(1080) }
    var userSpeed by remember { mutableFloatStateOf(1.0f) }
    var isLongPressBoostActive by remember { mutableStateOf(false) }
    var aspectMode by remember { mutableStateOf(PlayerAspectMode.FIT) }
    var isLandscape by remember { mutableStateOf(false) }
    var isImmersiveFullscreen by remember { mutableStateOf(true) }
    var isScreenLocked by remember { mutableStateOf(false) }
    var lockButtonVisible by remember { mutableStateOf(false) }

    val pipSupported = remember(context) {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }
    var isInPipMode by remember {
        mutableStateOf(activity?.isInPictureInPictureMode == true)
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var showTracksSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showAudioBoostSheet by remember { mutableStateOf(false) }
    var tracksState by remember { mutableStateOf(Tracks.EMPTY) }
    var toastMessage by remember { mutableStateOf<String?>(null) }

    // Subtitles & styling state
    val activeSubtitles = remember(activeItem.id) {
        mutableStateListOf<SubtitleTrack>().apply { addAll(activeItem.subtitleTracks) }
    }
    var subtitleDelayMs by remember(activeItem.id) { mutableLongStateOf(0L) }
    var subtitleScale by remember { mutableFloatStateOf(1.0f) }
    var subtitleBottomPaddingFraction by remember {
        mutableFloatStateOf(SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION)
    }
    var lastSelectedExternalSubId by remember(activeItem.id) { mutableStateOf<String?>(null) }
    var pendingRestoreTextId by remember(activeItem.id) { mutableStateOf<String?>(null) }
    var pendingRestoreTextLabel by remember(activeItem.id) { mutableStateOf<String?>(null) }
    var pendingRestoreAudioId by remember(activeItem.id) { mutableStateOf<String?>(null) }

    // Audio Loudness Boost state
    var audioSessionId by remember { mutableIntStateOf(exoPlayer.audioSessionId) }
    var loudnessBoostPercent by remember { mutableIntStateOf(LoudnessBoostMath.MIN_PERCENT) }
    var loudnessEnhancer by remember { mutableStateOf<LoudnessEnhancer?>(null) }

    // Sleep Timer state
    var sleepTimerOption by remember { mutableStateOf(SleepTimerOption.OFF) }
    var sleepRemainingMs by remember { mutableLongStateOf(0L) }

    // Play Queue Repeat & Shuffle Mode
    var playQueueMode by remember { mutableStateOf(PlayQueueLoopMode.SEQUENTIAL) }
    val shufflePlayedIds = remember(siblingEpisodes) { mutableStateListOf<String>() }

    // A-B Repeat state
    var abLoopState by remember(activeItem.id) { mutableStateOf(AbLoopState()) }

    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var dragMode by remember { mutableStateOf(DragGestureMode.NONE) }
    var brightnessFraction by remember {
        mutableFloatStateOf(resolveInitialBrightnessFraction(activity, context))
    }
    var volumeFraction by remember {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        mutableFloatStateOf(curVol.toFloat() / maxVol.toFloat())
    }
    var seekPreviewPositionMs by remember { mutableLongStateOf(0L) }
    var seekStartPositionMs by remember { mutableLongStateOf(0L) }
    var accumulatedHorizontalDragPx by remember { mutableFloatStateOf(0f) }
    var doubleTapFeedback by remember { mutableStateOf<String?>(null) }

    var resumeAppliedForItem by remember(activeItem.id) { mutableStateOf(false) }
    var pendingSavedResumeMs by remember(activeItem.id) { mutableLongStateOf(0L) }

    fun saveProgressForItem(targetItem: PlaybackItem) {
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        if (pos > 0L) {
            scope.launch {
                val effectiveDuration = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
                appContainer.repositories.playbackHistory.savePlaybackState(
                    item = targetItem.copy(durationMillis = effectiveDuration),
                    positionMillis = pos,
                )
            }
        }
    }

    fun saveCurrentProgress() {
        saveProgressForItem(activeItem)
    }

    fun showToast(message: String) {
        toastMessage = PlaybackErrorFormatter.sanitizeRawErrorText(message).ifBlank { message.take(120) }
    }

    fun restoreSystemUiBars() {
        activity?.let { act ->
            val controller = WindowCompat.getInsetsController(act.window, view)
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    fun handleExit() {
        saveCurrentProgress()
        FlowBoxPlayerHolder.pauseOrStopIfNotBackgrounding()
        playerViewRef?.keepScreenOn = false
        restoreSystemUiBars()
        activity?.let { act ->
            act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            val lp = act.window.attributes
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            act.window.attributes = lp
        }
        onBack()
    }

    fun reloadSubtitlesWithCurrentDelay(newDelayMs: Long, addedTrackId: String? = null) {
        val streamUri = resolvedStreamUrl ?: ExternalPlayerRouting.normalizePlayableUri(activeItem.uri)
        if (streamUri.isBlank()) return
        scope.launch {
            val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val wasPlaying = exoPlayer.playWhenReady
            val currentAudioTrackId = extractSelectedTrackId(exoPlayer.currentTracks, C.TRACK_TYPE_AUDIO)
            val selectedTextId = addedTrackId
                ?: findSelectedExternalSubtitleId(exoPlayer.currentTracks)
                ?: lastSelectedExternalSubId
            val selectedTextLabel = addedTrackId?.let { id ->
                activeSubtitles.firstOrNull { it.id == id }?.label
            } ?: extractSelectedTrackLabel(exoPlayer.currentTracks, C.TRACK_TYPE_TEXT)

            pendingRestoreTextId = selectedTextId
            pendingRestoreTextLabel = selectedTextLabel
            pendingRestoreAudioId = currentAudioTrackId

            val preparedSubs = SubtitleCacheProcessor.preparePlayableSubtitles(
                context = context,
                tracks = activeSubtitles.toList(),
                delayMs = newDelayMs,
                httpHeaders = activeItem.headers,
            )
            val updatedMedia = buildMedia3Item(
                item = activeItem.copy(subtitleTracks = preparedSubs),
                resolvedUri = streamUri,
            )
            exoPlayer.setMediaItem(updatedMedia, resumePos)
            val paramBuilder = exoPlayer.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            if (selectedTextId != null) {
                val matchedSub = preparedSubs.firstOrNull {
                    it.id == selectedTextId || selectedTextId.endsWith(":${it.id}")
                }
                if (matchedSub?.language != null) {
                    paramBuilder.setPreferredTextLanguage(matchedSub.language)
                }
            }
            exoPlayer.trackSelectionParameters = paramBuilder.build()
            exoPlayer.setPlaybackSpeed(userSpeed)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = wasPlaying
        }
    }

    fun switchToEpisode(target: PlaybackItem) {
        saveCurrentProgress()
        playbackError = null
        pendingRestoreTextId = null
        pendingRestoreTextLabel = null
        pendingRestoreAudioId = null
        exoPlayer.stop()
        pendingRetryPositionMs = -1L
        abLoopState = AbLoopState()
        subtitleDelayMs = 0L
        durationMs = target.durationMillis
        currentPositionMs = 0L
        bufferedPositionMs = 0L
        isResolvingSource = false
        activeItem = target
        forceRePrepareNonce++
    }

    fun retryPlayback() {
        val resumeAt = when {
            exoPlaybackState == Player.STATE_ENDED -> 0L
            exoPlayer.currentPosition > 0L -> exoPlayer.currentPosition
            else -> -1L
        }
        pendingRetryPositionMs = resumeAt
        playbackError = null
        exoPlayer.stop()
        resolutionAttempt++
        forceRePrepareNonce++
    }

    val subtitlePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { pickedUri: Uri? ->
        if (pickedUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    pickedUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            val label = queryDisplayName(context, pickedUri) ?: "外掛字幕 (${activeSubtitles.size + 1})"
            val newId = "ext_sub_${System.currentTimeMillis()}"
            val newTrack = SubtitleTrack(
                id = newId,
                label = label,
                uri = pickedUri.toString(),
                isEmbedded = false,
            )
            activeSubtitles.add(newTrack)
            lastSelectedExternalSubId = newId
            reloadSubtitlesWithCurrentDelay(subtitleDelayMs, addedTrackId = newId)
            showToast("已載入外掛字幕：$label")
        }
    }

    BackHandler { handleExit() }

    // Manual-only PiP mode listener (NEVER auto-enters PiP on Home / onUserLeaveHint)
    DisposableEffect(activity) {
        val compActivity = activity as? ComponentActivity
        if (compActivity == null) {
            onDispose {}
        } else {
            val pipListener = Consumer<PictureInPictureModeChangedInfo> { info ->
                isInPipMode = info.isInPictureInPictureMode
                if (info.isInPictureInPictureMode) {
                    showTracksSheet = false
                    showSleepTimerSheet = false
                    showAudioBoostSheet = false
                    controlsVisible = false
                }
            }
            compActivity.addOnPictureInPictureModeChangedListener(pipListener)
            onDispose {
                compActivity.removeOnPictureInPictureModeChangedListener(pipListener)
            }
        }
    }

    // Lifecycle ON_STOP behavior: when leaving to Home (and not in manual PiP), respect background audio toggle
    DisposableEffect(lifecycleOwner, activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP &&
                !isInPipMode &&
                activity?.isChangingConfigurations != true
            ) {
                saveCurrentProgress()
                FlowBoxPlayerHolder.pauseOrStopIfNotBackgrounding()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Immersive Fullscreen via WindowInsetsControllerCompat
    LaunchedEffect(activity, view, isImmersiveFullscreen, isInPipMode) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        if (isImmersiveFullscreen && !isInPipMode) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Auto-pause when Bluetooth/wired headphones disconnect
    DisposableEffect(context, exoPlayer) {
        val noisyReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                    if (exoPlayer.isPlaying || exoPlayer.playWhenReady) {
                        exoPlayer.playWhenReady = false
                        exoPlayer.pause()
                        showToast("音訊輸出裝置已中斷，已自動暫停")
                    }
                }
            }
        }
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        runCatching {
            ContextCompat.registerReceiver(
                context,
                noisyReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        onDispose {
            runCatching { context.unregisterReceiver(noisyReceiver) }
        }
    }

    // LoudnessEnhancer tied cleanly to ExoPlayer audioSessionId
    DisposableEffect(audioSessionId) {
        val enhancer = if (audioSessionId != C.AUDIO_SESSION_ID_UNSET && audioSessionId > 0) {
            runCatching { LoudnessEnhancer(audioSessionId) }.getOrNull()
        } else {
            null
        }
        loudnessEnhancer = enhancer
        if (enhancer != null) {
            runCatching {
                val gainMb = LoudnessBoostMath.percentToGainMb(loudnessBoostPercent)
                enhancer.setTargetGain(gainMb)
                enhancer.enabled = loudnessBoostPercent > LoudnessBoostMath.MIN_PERCENT
            }
        }
        onDispose {
            loudnessEnhancer = null
            runCatching {
                enhancer?.enabled = false
                enhancer?.release()
            }
        }
    }

    LaunchedEffect(loudnessBoostPercent, loudnessEnhancer) {
        val enhancer = loudnessEnhancer ?: return@LaunchedEffect
        runCatching {
            val gainMb = LoudnessBoostMath.percentToGainMb(loudnessBoostPercent)
            enhancer.setTargetGain(gainMb)
            enhancer.enabled = loudnessBoostPercent > LoudnessBoostMath.MIN_PERCENT
        }
    }

    // Toast auto-dismiss
    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            delay(2_400L)
            toastMessage = null
        }
    }

    LaunchedEffect(doubleTapFeedback) {
        if (doubleTapFeedback != null) {
            delay(850L)
            doubleTapFeedback = null
        }
    }

    // Auto-hide lock button
    LaunchedEffect(lockButtonVisible, isScreenLocked) {
        if (isScreenLocked && lockButtonVisible) {
            delay(2_600L)
            lockButtonVisible = false
        }
    }

    // Auto-hide controls after inactivity while playing
    LaunchedEffect(
        controlsVisible,
        isPlaying,
        dragMode,
        showTracksSheet,
        showSleepTimerSheet,
        showAudioBoostSheet,
        isScreenLocked,
    ) {
        if (controlsVisible &&
            isPlaying &&
            dragMode == DragGestureMode.NONE &&
            !showTracksSheet &&
            !showSleepTimerSheet &&
            !showAudioBoostSheet &&
            !isScreenLocked
        ) {
            delay(3_600L)
            controlsVisible = false
        }
    }

    // Sleep Timer countdown
    LaunchedEffect(sleepTimerOption) {
        val targetMs = sleepTimerOption.durationMs
        if (targetMs == null) {
            sleepRemainingMs = 0L
            return@LaunchedEffect
        }
        val deadlineElapsed = SystemClock.elapsedRealtime() + targetMs
        while (true) {
            val remaining = (deadlineElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            sleepRemainingMs = remaining
            if (remaining <= 0L) {
                exoPlayer.playWhenReady = false
                exoPlayer.pause()
                sleepTimerOption = SleepTimerOption.OFF
                showToast("睡眠定時時間已到，已暫停播放")
                break
            }
            delay(1_000L)
        }
    }

    // A-B Repeat Loop position watcher
    LaunchedEffect(abLoopState, exoPlayer) {
        val pointA = abLoopState.pointAMs ?: return@LaunchedEffect
        if (!abLoopState.isActive) return@LaunchedEffect
        while (true) {
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val ended = exoPlayer.playbackState == Player.STATE_ENDED
            if (AbRepeatMath.shouldLoopBack(pos, abLoopState, ended)) {
                exoPlayer.seekTo(pointA)
                currentPositionMs = pointA
                if (ended) {
                    exoPlayer.play()
                }
            }
            delay(if (exoPlayer.isPlaying) 120L else 250L)
        }
    }

    // Discover sibling episodes for Next/Prev episode navigation
    LaunchedEffect(activeItem.id, activeItem.remoteAccountId, activeItem.remotePath) {
        val alreadyListed = siblingEpisodes.isNotEmpty() &&
            EpisodeNavigator.resolveNeighbors(siblingEpisodes, activeItem).currentIndex >= 0
        if (alreadyListed) return@LaunchedEffect

        val discovered = when (activeItem.sourceType) {
            PlaybackSourceType.LOCAL_FILE -> withContext(Dispatchers.IO) {
                EpisodeNavigator.discoverLocalSiblingVideos(activeItem)
            }
            PlaybackSourceType.REMOTE_STREAM -> {
                val accId = activeItem.remoteAccountId
                val rPath = activeItem.remotePath
                if (accId != null && rPath != null) {
                    appContainer.remoteStreamBridge.listSiblingVideos(accId, rPath)
                        .getOrDefault(emptyList())
                } else {
                    emptyList()
                }
            }
            else -> emptyList()
        }
        if (discovered.isNotEmpty()) {
            siblingEpisodes = discovered
        }
    }

    // Load saved resume position + resolve remote stream URL + transcode/prepare subtitles + prepare ExoPlayer
    LaunchedEffect(activeItem.id, resolutionAttempt, forceRePrepareNonce) {
        playbackError = null
        FlowBoxPlayerHolder.updateWakeModeForSource(activeItem.sourceType)
        pendingSavedResumeMs = appContainer.repositories.playbackHistory.getLastPosition(activeItem.id)

        val needsRemoteResolve = activeItem.sourceType == PlaybackSourceType.REMOTE_STREAM &&
            activeItem.remoteAccountId != null &&
            activeItem.remotePath != null

        val targetUri: String? = if (needsRemoteResolve) {
            isResolvingSource = true
            val result = appContainer.remoteStreamBridge.resolveStreamUrl(
                accountId = activeItem.remoteAccountId!!,
                remotePath = activeItem.remotePath!!,
            )
            isResolvingSource = false
            result.getOrElse { err ->
                playbackError = PlaybackErrorFormatter.format(
                    rawMessage = err.message,
                    errorCodeName = "REMOTE_RESOLVE",
                )
                null
            }
        } else {
            withContext(Dispatchers.IO) {
                resolveReadableLocalOrDirectUri(context, activeItem.uri)
            }
        }

        if (targetUri.isNullOrBlank()) {
            if (playbackError == null) {
                playbackError = PlaybackErrorFormatter.format("無效的播放路徑", "INVALID_URI")
            }
            return@LaunchedEffect
        }

        if (activeItem.sourceType == PlaybackSourceType.LOCAL_FILE) {
            val discoveredSubs = withContext(Dispatchers.IO) {
                EpisodeNavigator.discoverLocalSiblingSubtitles(targetUri, activeItem.uri)
            }
            discoveredSubs.forEach { sub ->
                if (activeSubtitles.none { it.uri == sub.uri }) {
                    activeSubtitles.add(sub)
                }
            }
        }

        resolvedStreamUrl = targetUri
        FlowBoxPlayerHolder.updateHttpHeaders(activeItem.headers)

        val forcePrepare = forceRePrepareNonce != lastHandledForcePrepareNonce
        val isSameActiveItem = FlowBoxPlayerHolder.activeItemId == activeItem.id &&
            exoPlayer.mediaItemCount > 0 &&
            exoPlayer.playbackState != Player.STATE_IDLE &&
            exoPlayer.playbackState != Player.STATE_ENDED &&
            exoPlayer.playerError == null

        if (!isSameActiveItem || forcePrepare) {
            lastHandledForcePrepareNonce = forceRePrepareNonce
            FlowBoxPlayerHolder.activeItemId = activeItem.id

            val preparedSubtitles = SubtitleCacheProcessor.preparePlayableSubtitles(
                context = context,
                tracks = activeSubtitles.toList(),
                delayMs = subtitleDelayMs,
                httpHeaders = activeItem.headers,
            )
            val mediaItem = buildMedia3Item(
                item = activeItem.copy(subtitleTracks = preparedSubtitles),
                resolvedUri = targetUri,
            )
            val explicitRetryPos = pendingRetryPositionMs
            pendingRetryPositionMs = -1L

            if (forcePrepare) {
                exoPlayer.stop()
            }
            if (explicitRetryPos >= 0L) {
                resumeAppliedForItem = true
                exoPlayer.setMediaItem(mediaItem, explicitRetryPos)
            } else {
                exoPlayer.setMediaItem(mediaItem)
            }
            if (preparedSubtitles.isNotEmpty()) {
                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .build()
            }
            exoPlayer.setPlaybackSpeed(userSpeed)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
            exoPlayer.play()
        }
    }

    val latestPlayQueueMode by rememberUpdatedState(playQueueMode)
    val latestSiblingEpisodes by rememberUpdatedState(siblingEpisodes)
    val latestActiveItem by rememberUpdatedState(activeItem)

    // Attach ExoPlayer listener
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing) saveCurrentProgress()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                isPlayWhenReady = playWhenReady
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                exoPlaybackState = playbackState
                isBuffering = playbackState == Player.STATE_BUFFERING
                val exoDur = exoPlayer.duration
                if (exoDur > 0L) durationMs = exoDur
                if (playbackState == Player.STATE_READY && !resumeAppliedForItem) {
                    resumeAppliedForItem = true
                    val resumePos = ResumePolicy.resolveResumePosition(
                        savedPositionMs = pendingSavedResumeMs,
                        fallbackItemPositionMs = activeItem.lastPositionMillis,
                        durationMs = exoDur.takeIf { it > 0L } ?: activeItem.durationMillis,
                    )
                    if (resumePos != null) {
                        exoPlayer.seekTo(resumePos)
                        showToast("已從 ${SeekMath.formatTimestamp(resumePos)} 繼續播放")
                    }
                }
                if (playbackState == Player.STATE_ENDED) {
                    if (sleepTimerOption == SleepTimerOption.END_OF_EPISODE) {
                        exoPlayer.playWhenReady = false
                        exoPlayer.pause()
                        sleepTimerOption = SleepTimerOption.OFF
                        showToast("本集播放結束，睡眠定時已暫停")
                    } else {
                        val modeNow = latestPlayQueueMode
                        val curItem = latestActiveItem
                        val playlistNow = latestSiblingEpisodes
                        if (modeNow == PlayQueueLoopMode.SINGLE_LOOP) {
                            exoPlayer.seekTo(0L)
                            exoPlayer.playWhenReady = true
                            exoPlayer.play()
                        } else if (playlistNow.size > 1 || modeNow == PlayQueueLoopMode.LIST_LOOP) {
                            if (curItem.id !in shufflePlayedIds) {
                                shufflePlayedIds.add(curItem.id)
                            }
                            val nextItem = EpisodeNavigator.pickNextTrack(
                                episodes = playlistNow.ifEmpty { listOf(curItem) },
                                currentItem = curItem,
                                mode = modeNow,
                                playedIds = shufflePlayedIds.toSet(),
                            )
                            if (nextItem != null) {
                                if (nextItem.id == curItem.id) {
                                    exoPlayer.seekTo(0L)
                                    exoPlayer.playWhenReady = true
                                    exoPlayer.play()
                                } else {
                                    if (playlistNow.all { it.id in shufflePlayedIds }) {
                                        shufflePlayedIds.clear()
                                        shufflePlayedIds.add(curItem.id)
                                    }
                                    shufflePlayedIds.add(nextItem.id)
                                    switchToEpisode(nextItem)
                                }
                            }
                        }
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                tracksState = tracks
                val restoreSubId = pendingRestoreTextId
                val restoreSubLabel = pendingRestoreTextLabel
                val restoreAudioId = pendingRestoreAudioId
                if (restoreSubId != null || restoreSubLabel != null || restoreAudioId != null) {
                    val paramsBuilder = exoPlayer.trackSelectionParameters.buildUpon()
                    var changed = false
                    if (restoreSubId != null || restoreSubLabel != null) {
                        val match = findMatchingTrack(tracks, C.TRACK_TYPE_TEXT, restoreSubId, restoreSubLabel)
                        if (match != null) {
                            paramsBuilder
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                .addOverride(TrackSelectionOverride(match.first.mediaTrackGroup, match.second))
                            changed = true
                            pendingRestoreTextId = null
                            pendingRestoreTextLabel = null
                        }
                    }
                    if (restoreAudioId != null) {
                        val match = findMatchingTrack(tracks, C.TRACK_TYPE_AUDIO, restoreAudioId, null)
                        if (match != null) {
                            paramsBuilder
                                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                                .addOverride(TrackSelectionOverride(match.first.mediaTrackGroup, match.second))
                            changed = true
                            pendingRestoreAudioId = null
                        }
                    }
                    if (changed) {
                        exoPlayer.trackSelectionParameters = paramsBuilder.build()
                    }
                }
            }

            override fun onAudioSessionIdChanged(sessionId: Int) {
                audioSessionId = sessionId
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoWidth = videoSize.width
                    videoHeight = videoSize.height
                    videoResolutionLabel = when {
                        videoSize.height >= 2100 -> "4K"
                        videoSize.height >= 1400 -> "2K"
                        videoSize.height >= 1000 -> "1080p"
                        videoSize.height >= 700 -> "720p"
                        else -> "${videoSize.height}p"
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                playbackError = PlaybackErrorFormatter.format(
                    rawMessage = error.localizedMessage ?: error.message,
                    errorCodeName = error.errorCodeName,
                )
            }
        }
        exoPlayer.addListener(listener)
        tracksState = exoPlayer.currentTracks
        audioSessionId = exoPlayer.audioSessionId
        exoPlaybackState = exoPlayer.playbackState
        isPlayWhenReady = exoPlayer.playWhenReady
        onDispose {
            exoPlayer.removeListener(listener)
        }
    }

    // Poll position & periodically persist playback history
    LaunchedEffect(exoPlayer, activeItem.id) {
        var tick = 0
        while (true) {
            if (dragMode != DragGestureMode.SEEK) {
                currentPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            }
            bufferedPositionMs = exoPlayer.bufferedPosition.coerceAtLeast(0L)
            val exoDur = exoPlayer.duration
            if (exoDur > 0L) durationMs = exoDur
            if (exoPlayer.isPlaying && tick % 10 == 0) {
                saveCurrentProgress()
            }
            tick++
            delay(500L)
        }
    }

    // Release MediaController future & restore window/bars when leaving PlayerRoute
    DisposableEffect(Unit) {
        onDispose {
            saveCurrentProgress()
            FlowBoxPlayerHolder.pauseOrStopIfNotBackgrounding()
            MediaController.releaseFuture(controllerFuture)
            playerViewRef?.keepScreenOn = false
            restoreSystemUiBars()
            activity?.let { act ->
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                val lp = act.window.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                act.window.attributes = lp
            }
        }
    }

    val shouldKeepScreenOn = playbackError == null &&
        (isPlaying || (isBuffering && isPlayWhenReady)) &&
        exoPlaybackState != Player.STATE_ENDED &&
        exoPlaybackState != Player.STATE_IDLE

    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestUserSpeed by rememberUpdatedState(userSpeed)
    val latestIsLocked by rememberUpdatedState(isScreenLocked)
    val latestIsPip by rememberUpdatedState(isInPipMode)
    val latestContainerSize by rememberUpdatedState(containerSize)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { containerSize = it },
    ) {
        // Video Surface + SubtitleView styling + dynamic keepScreenOn
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    useController = false
                    keepScreenOn = shouldKeepScreenOn
                    player = exoPlayer
                    playerViewRef = this
                }
            },
            update = { viewRef ->
                playerViewRef = viewRef
                if (viewRef.player !== exoPlayer) viewRef.player = exoPlayer
                viewRef.keepScreenOn = shouldKeepScreenOn
                viewRef.resizeMode = when (aspectMode) {
                    PlayerAspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    PlayerAspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    PlayerAspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                }
                viewRef.subtitleView?.let { subView ->
                    val effectiveScale = if (isInPipMode) (subtitleScale * 0.78f) else subtitleScale
                    subView.setApplyEmbeddedFontSizes(false)
                    subView.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * effectiveScale)
                    subView.setBottomPaddingFraction(subtitleBottomPaddingFraction)
                }
            },
        )

        // Touch Gesture Layer (uses pointerInput(Unit) + rememberUpdatedState so durationMs never cancels active drags)
        if (!isInPipMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = {
                                if (!latestIsPip) {
                                    if (latestIsLocked) {
                                        lockButtonVisible = !lockButtonVisible
                                    } else {
                                        controlsVisible = !controlsVisible
                                    }
                                }
                            },
                            onDoubleTap = { offset ->
                                if (!latestIsLocked && !latestIsPip) {
                                    val width = latestContainerSize.width.toFloat().coerceAtLeast(1f)
                                    val dur = latestDurationMs
                                    when {
                                        offset.x < width * 0.33f -> {
                                            val target = SeekMath.clampSeekPosition(
                                                exoPlayer.currentPosition - 10_000L,
                                                dur,
                                            )
                                            exoPlayer.seekTo(target)
                                            currentPositionMs = target
                                            doubleTapFeedback = "後退 10 秒"
                                        }
                                        offset.x > width * 0.67f -> {
                                            val target = SeekMath.clampSeekPosition(
                                                exoPlayer.currentPosition + 10_000L,
                                                dur,
                                            )
                                            exoPlayer.seekTo(target)
                                            currentPositionMs = target
                                            doubleTapFeedback = "快轉 10 秒"
                                        }
                                        else -> {
                                            togglePlayOrReplayEnded(exoPlayer)
                                        }
                                    }
                                }
                            },
                            onLongPress = {
                                if (!latestIsLocked && !latestIsPip && !isLongPressBoostActive) {
                                    isLongPressBoostActive = true
                                    exoPlayer.setPlaybackSpeed(2.0f)
                                }
                            },
                            onPress = {
                                tryAwaitRelease()
                                if (isLongPressBoostActive) {
                                    isLongPressBoostActive = false
                                    exoPlayer.setPlaybackSpeed(latestUserSpeed)
                                }
                            },
                        )
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { startOffset ->
                                if (latestIsLocked || latestIsPip) {
                                    dragMode = DragGestureMode.NONE
                                    return@detectDragGestures
                                }
                                dragMode = DragGestureMode.NONE
                                seekStartPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                                seekPreviewPositionMs = seekStartPositionMs
                                accumulatedHorizontalDragPx = 0f
                                val maxVol = audioManager
                                    .getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                    .coerceAtLeast(1)
                                volumeFraction = audioManager
                                    .getStreamVolume(AudioManager.STREAM_MUSIC)
                                    .toFloat() / maxVol
                                brightnessFraction = resolveInitialBrightnessFraction(activity, context)
                                if (startOffset.x < 0f) Unit
                            },
                            onDrag = { change, dragAmount ->
                                if (latestIsLocked || latestIsPip) return@detectDragGestures
                                change.consume()
                                val width = latestContainerSize.width.toFloat().coerceAtLeast(1f)
                                val height = latestContainerSize.height.toFloat().coerceAtLeast(1f)
                                val dur = latestDurationMs

                                if (dragMode == DragGestureMode.NONE) {
                                    if (abs(dragAmount.x) > abs(dragAmount.y) * 1.15f) {
                                        dragMode = DragGestureMode.SEEK
                                    } else if (abs(dragAmount.y) > 2f) {
                                        dragMode = if (change.position.x < width * 0.5f) {
                                            DragGestureMode.BRIGHTNESS
                                        } else {
                                            DragGestureMode.VOLUME
                                        }
                                    }
                                }

                                when (dragMode) {
                                    DragGestureMode.BRIGHTNESS -> {
                                        val delta = -dragAmount.y / (height * 0.7f)
                                        brightnessFraction = (brightnessFraction + delta).coerceIn(0.01f, 1.0f)
                                        activity?.let { act ->
                                            val lp = act.window.attributes
                                            lp.screenBrightness = brightnessFraction
                                            act.window.attributes = lp
                                        }
                                    }
                                    DragGestureMode.VOLUME -> {
                                        val delta = -dragAmount.y / (height * 0.7f)
                                        volumeFraction = (volumeFraction + delta).coerceIn(0f, 1f)
                                        val maxVol = audioManager
                                            .getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                            .coerceAtLeast(1)
                                        val targetVol = (volumeFraction * maxVol).roundToInt().coerceIn(0, maxVol)
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                    }
                                    DragGestureMode.SEEK -> {
                                        accumulatedHorizontalDragPx += dragAmount.x
                                        seekPreviewPositionMs = SeekMath.computeHorizontalDragSeekTarget(
                                            startPositionMs = seekStartPositionMs,
                                            dragDeltaPx = accumulatedHorizontalDragPx,
                                            containerWidthPx = width,
                                            durationMs = dur,
                                        )
                                    }
                                    DragGestureMode.NONE -> Unit
                                }
                            },
                            onDragEnd = {
                                if (!latestIsLocked && dragMode == DragGestureMode.SEEK && latestDurationMs > 0L) {
                                    exoPlayer.seekTo(seekPreviewPositionMs)
                                    currentPositionMs = seekPreviewPositionMs
                                }
                                dragMode = DragGestureMode.NONE
                            },
                            onDragCancel = {
                                dragMode = DragGestureMode.NONE
                            },
                        )
                    },
            )
        }

        // Everything below is hidden when inside Android PiP window
        if (!isInPipMode) {
            // Left Vertical Brightness HUD Pill
            AnimatedVisibility(
                visible = dragMode == DragGestureMode.BRIGHTNESS && !isScreenLocked,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 18.dp),
            ) {
                VerticalGestureHudPill(
                    icon = Icons.Rounded.Brightness6,
                    fraction = brightnessFraction,
                    primaryColor = colors.primary,
                    secondaryColor = colors.secondary,
                )
            }

            // Right Vertical Volume HUD Pill
            AnimatedVisibility(
                visible = dragMode == DragGestureMode.VOLUME && !isScreenLocked,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 18.dp),
            ) {
                VerticalGestureHudPill(
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    fraction = volumeFraction,
                    primaryColor = colors.primary,
                    secondaryColor = colors.secondary,
                )
            }

            // Horizontal Seek Preview HUD
            AnimatedVisibility(
                visible = dragMode == DragGestureMode.SEEK && !isScreenLocked,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center),
            ) {
                val deltaSec = ((seekPreviewPositionMs - seekStartPositionMs) / 1000L)
                val deltaText = if (deltaSec >= 0) "+${deltaSec}s" else "${deltaSec}s"
                Surface(
                    color = Color(0xCC121620),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.border(
                        0.5.dp,
                        Color.White.copy(alpha = 0.24f),
                        RoundedCornerShape(18.dp),
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "${SeekMath.formatTimestamp(seekPreviewPositionMs)} / ${SeekMath.formatTimestamp(durationMs)}",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = deltaText,
                            color = colors.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            // Long-Press 2.0x Boost Pill
            AnimatedVisibility(
                visible = isLongPressBoostActive && !isScreenLocked,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 64.dp),
            ) {
                Surface(
                    color = Color(0xCC121620),
                    shape = RoundedCornerShape(99.dp),
                    modifier = Modifier.border(
                        0.5.dp,
                        colors.primary.copy(alpha = 0.6f),
                        RoundedCornerShape(99.dp),
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FastForward,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "2.0x 快轉中",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            // Double-Tap Skip Feedback Pill
            AnimatedVisibility(
                visible = doubleTapFeedback != null && !isScreenLocked,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 96.dp),
            ) {
                Surface(
                    color = Color(0xB8121620),
                    shape = RoundedCornerShape(99.dp),
                ) {
                    Text(
                        text = doubleTapFeedback.orEmpty(),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            // Loading / Buffering Indicator
            if (isResolvingSource || isBuffering) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(color = colors.primary, strokeWidth = 3.dp)
                    if (isResolvingSource) {
                        Text(
                            text = "正在解析遠端串流位址…",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 13.sp,
                        )
                    }
                }
            }

            // Concise Playback Error Card
            val activeError = playbackError
            if (activeError != null) {
                Surface(
                    color = Color(0xDD141822),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .widthIn(max = 380.dp)
                        .padding(horizontal = 24.dp)
                        .border(
                            0.5.dp,
                            Color.White.copy(alpha = 0.22f),
                            RoundedCornerShape(22.dp),
                        ),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = activeError.title,
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = activeError.detail,
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 12.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { retryPlayback() },
                                colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                            ) {
                                Icon(
                                    Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("重試")
                            }
                            Button(
                                onClick = {
                                    val selectedSubId = findSelectedExternalSubtitleId(exoPlayer.currentTracks)
                                        ?: lastSelectedExternalSubId
                                    val res = ExternalPlayerRouting.launchExternalVlcOrChooser(
                                        context = context,
                                        item = activeItem,
                                        resolvedRemoteUrl = resolvedStreamUrl,
                                        subtitles = activeSubtitles.toList(),
                                        preferredSubtitleId = selectedSubId,
                                    )
                                    res.onFailure {
                                        showToast(it.message ?: "開啟外部播放器失敗")
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF283044)),
                            ) {
                                Text("外開 VLC")
                            }
                        }
                    }
                }
            }

            // Screen Lock Unlock-Only Floating Pill
            AnimatedVisibility(
                visible = isScreenLocked && lockButtonVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 18.dp),
            ) {
                Surface(
                    color = Color(0xCC141822),
                    shape = RoundedCornerShape(99.dp),
                    modifier = Modifier
                        .border(
                            0.5.dp,
                            colors.primary.copy(alpha = 0.65f),
                            RoundedCornerShape(99.dp),
                        )
                        .clip(RoundedCornerShape(99.dp))
                        .clickable {
                            isScreenLocked = false
                            lockButtonVisible = false
                            controlsVisible = true
                            showToast("已解除螢幕鎖定")
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "解除螢幕鎖定",
                            tint = colors.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "已鎖定 · 點擊解鎖",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            // Glass Top Overlay Bar & Center Controls & Bottom Deck (hidden when locked)
            AnimatedVisibility(
                visible = controlsVisible && !isScreenLocked,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Top Glass Overlay Bar (proper statusBar + cutout inset spacing & no truncation overlap)
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xC4090B10), Color.Transparent),
                                ),
                            )
                            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PlayerGlassCircleButton(
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回",
                            size = 38.dp,
                            onClick = { handleExit() },
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = activeItem.title,
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Surface(
                                    color = Color(0x99192130),
                                    shape = RoundedCornerShape(99.dp),
                                    modifier = Modifier.border(
                                        0.5.dp,
                                        Color.White.copy(alpha = 0.2f),
                                        RoundedCornerShape(99.dp),
                                    ),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFF4ADE80)),
                                        )
                                        Text(
                                            text = sourceBadgeLabel(activeItem.sourceType),
                                            color = Color(0xFF86EFAC),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }

                                if (sleepTimerOption != SleepTimerOption.OFF) {
                                    Surface(
                                        color = colors.primary.copy(alpha = 0.24f),
                                        shape = RoundedCornerShape(99.dp),
                                        modifier = Modifier
                                            .border(
                                                0.5.dp,
                                                colors.primary.copy(alpha = 0.55f),
                                                RoundedCornerShape(99.dp),
                                            )
                                            .clip(RoundedCornerShape(99.dp))
                                            .clickable { showSleepTimerSheet = true },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Bedtime,
                                                contentDescription = null,
                                                tint = colors.primary,
                                                modifier = Modifier.size(12.dp),
                                            )
                                            Text(
                                                text = SleepTimerFormatter.formatBadge(
                                                    sleepTimerOption,
                                                    sleepRemainingMs,
                                                ),
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                    }
                                }

                                val abA = abLoopState.pointAMs
                                val abB = abLoopState.pointBMs
                                if (abA != null) {
                                    val abText = if (abLoopState.isActive && abB != null) {
                                        "A ${SeekMath.formatTimestamp(abA)} ⇄ B ${SeekMath.formatTimestamp(abB)}"
                                    } else {
                                        "A ${SeekMath.formatTimestamp(abA)}"
                                    }
                                    Surface(
                                        color = colors.secondary.copy(alpha = 0.24f),
                                        shape = RoundedCornerShape(99.dp),
                                        modifier = Modifier.border(
                                            0.5.dp,
                                            colors.secondary.copy(alpha = 0.55f),
                                            RoundedCornerShape(99.dp),
                                        ),
                                    ) {
                                        Text(
                                            text = abText,
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                            }
                        }

                        // 外開 VLC pill
                        Surface(
                            color = Color(0xAA1B2130),
                            shape = RoundedCornerShape(99.dp),
                            modifier = Modifier
                                .border(
                                    0.5.dp,
                                    Color.White.copy(alpha = 0.24f),
                                    RoundedCornerShape(99.dp),
                                )
                                .clip(RoundedCornerShape(99.dp))
                                .clickable {
                                    saveCurrentProgress()
                                    val selectedSubId = findSelectedExternalSubtitleId(exoPlayer.currentTracks)
                                        ?: lastSelectedExternalSubId
                                    val res = ExternalPlayerRouting.launchExternalVlcOrChooser(
                                        context = context,
                                        item = activeItem,
                                        resolvedRemoteUrl = resolvedStreamUrl,
                                        subtitles = activeSubtitles.toList(),
                                        preferredSubtitleId = selectedSubId,
                                    )
                                    res.onFailure {
                                        showToast(it.message ?: "無法開啟外部播放器")
                                    }
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = "外開 VLC",
                                    tint = colors.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "外開 VLC",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }

                        PlayerGlassCircleButton(
                            icon = Icons.Rounded.Subtitles,
                            contentDescription = "字幕與音軌",
                            size = 38.dp,
                            onClick = { showTracksSheet = true },
                        )
                    }

                    // Center Controls: Prev Episode / -10s / Play-Pause / +10s / Next Episode
                    if (playbackError == null && !isResolvingSource) {
                        val centerSpacing = if (episodeNeighbors.totalCount > 1) 12.dp else 22.dp
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(centerSpacing),
                        ) {
                            if (episodeNeighbors.totalCount > 1) {
                                PlayerGlassCircleButton(
                                    icon = Icons.Rounded.SkipPrevious,
                                    contentDescription = "上一集",
                                    size = 44.dp,
                                    enabled = episodeNeighbors.previous != null,
                                    onClick = {
                                        episodeNeighbors.previous?.let { switchToEpisode(it) }
                                    },
                                )
                            }

                            PlayerGlassCircleButton(
                                icon = Icons.Rounded.Replay10,
                                contentDescription = "後退 10 秒",
                                size = 52.dp,
                                onClick = {
                                    val target = SeekMath.clampSeekPosition(
                                        exoPlayer.currentPosition - 10_000L,
                                        durationMs,
                                    )
                                    exoPlayer.seekTo(target)
                                    currentPositionMs = target
                                },
                            )

                            PlayerGlassCircleButton(
                                icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "暫停" else "播放",
                                size = 70.dp,
                                iconSize = 36.dp,
                                onClick = { togglePlayOrReplayEnded(exoPlayer) },
                            )

                            PlayerGlassCircleButton(
                                icon = Icons.Rounded.Forward10,
                                contentDescription = "快轉 10 秒",
                                size = 52.dp,
                                onClick = {
                                    val target = SeekMath.clampSeekPosition(
                                        exoPlayer.currentPosition + 10_000L,
                                        durationMs,
                                    )
                                    exoPlayer.seekTo(target)
                                    currentPositionMs = target
                                },
                            )

                            if (episodeNeighbors.totalCount > 1) {
                                val nextPlayTarget = if (playQueueMode == PlayQueueLoopMode.SHUFFLE ||
                                    playQueueMode == PlayQueueLoopMode.LIST_LOOP
                                ) {
                                    EpisodeNavigator.pickNextTrack(
                                        episodes = siblingEpisodes,
                                        currentItem = activeItem,
                                        mode = playQueueMode,
                                        playedIds = shufflePlayedIds.toSet(),
                                    )
                                } else {
                                    episodeNeighbors.next
                                }
                                PlayerGlassCircleButton(
                                    icon = Icons.Rounded.SkipNext,
                                    contentDescription = "下一首 / 下一集",
                                    size = 44.dp,
                                    enabled = nextPlayTarget != null,
                                    onClick = {
                                        nextPlayTarget?.let { target ->
                                            if (target.id == activeItem.id) {
                                                exoPlayer.seekTo(0L)
                                                exoPlayer.play()
                                            } else {
                                                shufflePlayedIds.add(activeItem.id)
                                                shufflePlayedIds.add(target.id)
                                                switchToEpisode(target)
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }

                    // Glass Bottom Control Deck
                    Surface(
                        color = Color(0xC2131722),
                        shape = RoundedCornerShape(26.dp),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .border(
                                0.5.dp,
                                Color.White.copy(alpha = 0.22f),
                                RoundedCornerShape(26.dp),
                            ),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = SeekMath.formatTimestamp(currentPositionMs),
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    Text(
                                        text = " / ${SeekMath.formatTimestamp(durationMs)}",
                                        color = Color.White.copy(alpha = 0.58f),
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (episodeNeighbors.totalCount > 1 && episodeNeighbors.currentIndex >= 0) {
                                        Surface(
                                            color = Color.White.copy(alpha = 0.1f),
                                            shape = RoundedCornerShape(99.dp),
                                        ) {
                                            Text(
                                                text = "第 ${episodeNeighbors.currentIndex + 1}/${episodeNeighbors.totalCount} 集",
                                                color = Color.White.copy(alpha = 0.85f),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            )
                                        }
                                    }

                                    Surface(
                                        color = colors.primary.copy(alpha = 0.2f),
                                        shape = RoundedCornerShape(99.dp),
                                    ) {
                                        Text(
                                            text = videoResolutionLabel,
                                            color = colors.primary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                            }

                            // Scrub Slider with Buffered Track + optional A-B markers
                            BufferedVideoScrubber(
                                positionMs = currentPositionMs,
                                bufferedMs = bufferedPositionMs,
                                durationMs = durationMs,
                                abLoopState = abLoopState,
                                primaryColor = colors.primary,
                                secondaryColor = colors.secondary,
                                onSeekPreview = { previewMs ->
                                    currentPositionMs = previewMs
                                },
                                onSeekCommit = { targetMs ->
                                    exoPlayer.seekTo(targetMs)
                                    currentPositionMs = targetMs
                                },
                            )

                            // Primary Bottom Action Row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                // Speed Cycle Pill (0.5x - 3.0x)
                                Surface(
                                    color = Color.White.copy(alpha = 0.1f),
                                    shape = RoundedCornerShape(99.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .clickable {
                                            val next = PlayerSpeedCycle.nextSpeed(userSpeed)
                                            userSpeed = next
                                            exoPlayer.setPlaybackSpeed(next)
                                        },
                                ) {
                                    Text(
                                        text = PlayerSpeedCycle.formatSpeedLabel(userSpeed),
                                        color = colors.primary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    )
                                }

                                // Skip Intro (+85s) Pill
                                Surface(
                                    color = Color.White.copy(alpha = 0.1f),
                                    shape = RoundedCornerShape(99.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .clickable {
                                            val target = SeekMath.computeSkipIntroTarget(
                                                exoPlayer.currentPosition,
                                                durationMs,
                                            )
                                            exoPlayer.seekTo(target)
                                            currentPositionMs = target
                                            showToast("已跳過片頭 (+85 秒)")
                                        },
                                ) {
                                    Text(
                                        text = "+85s",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    )
                                }

                                // CC / Track selector
                                PlayerActionIcon(
                                    icon = Icons.Rounded.ClosedCaption,
                                    contentDescription = "字幕與音軌",
                                    tint = Color.White.copy(alpha = 0.85f),
                                    onClick = { showTracksSheet = true },
                                )

                                // Background Audio Toggle Pill
                                Surface(
                                    color = if (backgroundAudioEnabled) {
                                        colors.primary.copy(alpha = 0.26f)
                                    } else {
                                        Color.White.copy(alpha = 0.1f)
                                    },
                                    shape = RoundedCornerShape(99.dp),
                                    modifier = Modifier
                                        .border(
                                            width = 0.5.dp,
                                            color = if (backgroundAudioEnabled) {
                                                colors.primary
                                            } else {
                                                Color.White.copy(alpha = 0.18f)
                                            },
                                            shape = RoundedCornerShape(99.dp),
                                        )
                                        .clip(RoundedCornerShape(99.dp))
                                        .clickable {
                                            val next = !backgroundAudioEnabled
                                            FlowBoxPlayerHolder.setBackgroundAudioEnabled(next)
                                            if (next) {
                                                MediaController.releaseFuture(controllerFuture)
                                                controllerFuture = FlowBoxPlaybackService.connectSessionController(context)
                                                showToast("已開啟背景聽音訊與鎖屏控制")
                                            } else {
                                                showToast("已關閉背景聽音訊")
                                            }
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Headphones,
                                            contentDescription = "背景聽音訊",
                                            tint = if (backgroundAudioEnabled) colors.primary else colors.secondary,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = "背景聽",
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }

                                // Aspect Ratio Mode Toggle
                                PlayerActionIcon(
                                    icon = Icons.Rounded.AspectRatio,
                                    contentDescription = "畫面比例",
                                    tint = Color.White.copy(alpha = 0.85f),
                                    onClick = {
                                        aspectMode = aspectMode.next()
                                        showToast("畫面比例：${aspectMode.label}")
                                    },
                                )

                                // Orientation Toggle
                                PlayerActionIcon(
                                    icon = Icons.Rounded.ScreenRotation,
                                    contentDescription = "旋轉螢幕",
                                    tint = if (isLandscape) colors.primary else Color.White.copy(alpha = 0.85f),
                                    onClick = {
                                        val nextLandscape = !isLandscape
                                        isLandscape = nextLandscape
                                        activity?.requestedOrientation = if (nextLandscape) {
                                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                        } else {
                                            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                        }
                                    },
                                )
                            }

                            // Secondary Feature Strip (Manual PiP, Screen Lock, Immersive, Screenshot, Boost, Timer, A-B)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                // Manual-Only PiP button
                                if (pipSupported && activity != null) {
                                    PlayerFeatureChip(
                                        icon = Icons.Rounded.PictureInPictureAlt,
                                        label = "小窗 / PiP",
                                        highlighted = false,
                                        primaryColor = colors.primary,
                                        onClick = {
                                            enterManualPictureInPicture(
                                                activity = activity,
                                                videoWidth = videoWidth,
                                                videoHeight = videoHeight,
                                                playerView = playerViewRef,
                                                onError = { msg -> showToast(msg) },
                                            )
                                        },
                                    )
                                }

                                // Screen Lock Toggle Pill
                                PlayerFeatureChip(
                                    icon = Icons.Rounded.LockOpen,
                                    label = "鎖定螢幕",
                                    highlighted = false,
                                    primaryColor = colors.primary,
                                    onClick = {
                                        isScreenLocked = true
                                        lockButtonVisible = true
                                        controlsVisible = false
                                    },
                                )

                                // Immersive Fullscreen Toggle
                                PlayerFeatureChip(
                                    icon = if (isImmersiveFullscreen) {
                                        Icons.Rounded.FullscreenExit
                                    } else {
                                        Icons.Rounded.Fullscreen
                                    },
                                    label = if (isImmersiveFullscreen) "沉浸全屏" else "顯示狀態列",
                                    highlighted = isImmersiveFullscreen,
                                    primaryColor = colors.primary,
                                    onClick = {
                                        isImmersiveFullscreen = !isImmersiveFullscreen
                                    },
                                )

                                // One-tap Screenshot (PixelCopy -> Pictures/FlowBox)
                                PlayerFeatureChip(
                                    icon = Icons.Rounded.CameraAlt,
                                    label = "截圖",
                                    highlighted = false,
                                    primaryColor = colors.primary,
                                    onClick = {
                                        capturePlayerScreenshot(
                                            context = context,
                                            playerView = playerViewRef,
                                            scope = scope,
                                            onResult = { msg -> showToast(msg) },
                                        )
                                    },
                                )

                                // Audio Loudness Boost (up to 200%)
                                PlayerFeatureChip(
                                    icon = Icons.Rounded.GraphicEq,
                                    label = if (loudnessBoostPercent > 100) "音量 $loudnessBoostPercent%" else "音量增強",
                                    highlighted = loudnessBoostPercent > 100,
                                    primaryColor = colors.primary,
                                    onClick = { showAudioBoostSheet = true },
                                )

                                // Play Queue Loop / Shuffle Mode
                                val queueModeIcon = when (playQueueMode) {
                                    PlayQueueLoopMode.SINGLE_LOOP -> Icons.Rounded.RepeatOne
                                    PlayQueueLoopMode.SHUFFLE -> Icons.Rounded.Shuffle
                                    else -> Icons.Rounded.Repeat
                                }
                                PlayerFeatureChip(
                                    icon = queueModeIcon,
                                    label = playQueueMode.label,
                                    highlighted = playQueueMode != PlayQueueLoopMode.SEQUENTIAL,
                                    primaryColor = colors.primary,
                                    onClick = {
                                        val nextMode = playQueueMode.next()
                                        playQueueMode = nextMode
                                        showToast("播放模式：${nextMode.label}")
                                    },
                                )

                                // Sleep Timer
                                PlayerFeatureChip(
                                    icon = Icons.Rounded.Bedtime,
                                    label = if (sleepTimerOption == SleepTimerOption.OFF) {
                                        "睡眠定時"
                                    } else {
                                        SleepTimerFormatter.formatBadge(sleepTimerOption, sleepRemainingMs)
                                    },
                                    highlighted = sleepTimerOption != SleepTimerOption.OFF,
                                    primaryColor = colors.primary,
                                    onClick = { showSleepTimerSheet = true },
                                )

                                // A-B Repeat Loop
                                val abButtonLabel = when {
                                    abLoopState.pointAMs == null -> "設定 A 點"
                                    !abLoopState.isActive -> "設定 B 點"
                                    else -> "取消 A-B"
                                }
                                PlayerFeatureChip(
                                    icon = Icons.Rounded.Repeat,
                                    label = abButtonLabel,
                                    highlighted = abLoopState.pointAMs != null,
                                    primaryColor = colors.primary,
                                    onClick = {
                                        val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                                        val currentA = abLoopState.pointAMs
                                        when {
                                            currentA == null -> {
                                                when (val res = AbRepeatMath.setPointA(curPos, durationMs)) {
                                                    is AbPointResult.Updated -> {
                                                        abLoopState = res.state
                                                        val aVal = res.state.pointAMs
                                                        if (aVal != null) {
                                                            showToast("已設定 A 點：${SeekMath.formatTimestamp(aVal)}")
                                                        }
                                                    }
                                                    is AbPointResult.Invalid -> showToast(res.reason)
                                                }
                                            }
                                            !abLoopState.isActive -> {
                                                when (
                                                    val res = AbRepeatMath.setPointB(
                                                        currentA,
                                                        curPos,
                                                        durationMs,
                                                    )
                                                ) {
                                                    is AbPointResult.Updated -> {
                                                        abLoopState = res.state
                                                        val aVal = res.state.pointAMs
                                                        val bVal = res.state.pointBMs
                                                        if (aVal != null && bVal != null) {
                                                            exoPlayer.seekTo(aVal)
                                                            showToast(
                                                                "已啟用 A-B 循環 (${SeekMath.formatTimestamp(aVal)} ~ ${SeekMath.formatTimestamp(bVal)})",
                                                            )
                                                        }
                                                    }
                                                    is AbPointResult.Invalid -> showToast(res.reason)
                                                }
                                            }
                                            else -> {
                                                abLoopState = AbLoopState()
                                                showToast("已取消 A-B 循環")
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Transient Toast Message (compact pill, never full-screen raw URIs)
            AnimatedVisibility(
                visible = toastMessage != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
                    .padding(top = 68.dp, start = 24.dp, end = 24.dp),
            ) {
                Surface(
                    color = Color(0xCC121620),
                    shape = RoundedCornerShape(99.dp),
                    modifier = Modifier
                        .widthIn(max = 340.dp)
                        .border(
                            0.5.dp,
                            Color.White.copy(alpha = 0.22f),
                            RoundedCornerShape(99.dp),
                        ),
                ) {
                    Text(
                        text = toastMessage.orEmpty(),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }

    // Subtitle & Audio Track + Styling Selector Sheet (single scrollable LazyColumn)
    if (showTracksSheet && !isInPipMode) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val subtitleOptions = remember(tracksState) { extractTracks(tracksState, C.TRACK_TYPE_TEXT) }
        val audioOptions = remember(tracksState) { extractTracks(tracksState, C.TRACK_TYPE_AUDIO) }
        val isSubtitleDisabled = exoPlayer.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)

        ModalBottomSheet(
            onDismissRequest = { showTracksSheet = false },
            sheetState = sheetState,
            dragHandle = { PlayerSheetDragHandle(colors.onSurfaceMuted) },
            containerColor = colors.background,
            contentColor = colors.onBackground,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 22.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "tracks_title") {
                    PlayerSheetBackHeader(
                        title = "字幕與音軌設定",
                        onBack = { showTracksSheet = false },
                    )
                }

                // Subtitle Delay, Font Size & Bottom Padding controls
                item(key = "subtitle_tuning") {
                    FlowBoxGlassCard(cornerRadius = 18.dp) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "外掛字幕時間軸延遲",
                                        color = colors.onBackground,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Surface(
                                        color = colors.primary.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(99.dp),
                                    ) {
                                        Text(
                                            text = SubtitleDelayFormatter.formatDelaySeconds(subtitleDelayMs),
                                            color = colors.primary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                        )
                                    }
                                }

                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    SmallStepChip(
                                        label = "-0.5s",
                                        onClick = {
                                            val nextDelay = subtitleDelayMs - 500L
                                            subtitleDelayMs = nextDelay
                                            if (activeSubtitles.isNotEmpty()) {
                                                reloadSubtitlesWithCurrentDelay(nextDelay)
                                            } else {
                                                showToast("目前僅偵測到內嵌字幕，偏移將於載入外掛字幕後生效")
                                            }
                                        },
                                    )
                                    SmallStepChip(
                                        label = "+0.5s",
                                        onClick = {
                                            val nextDelay = subtitleDelayMs + 500L
                                            subtitleDelayMs = nextDelay
                                            if (activeSubtitles.isNotEmpty()) {
                                                reloadSubtitlesWithCurrentDelay(nextDelay)
                                            } else {
                                                showToast("目前僅偵測到內嵌字幕，偏移將於載入外掛字幕後生效")
                                            }
                                        },
                                    )
                                    if (subtitleDelayMs != 0L) {
                                        SmallStepChip(
                                            label = "重設",
                                            onClick = {
                                                subtitleDelayMs = 0L
                                                if (activeSubtitles.isNotEmpty()) {
                                                    reloadSubtitlesWithCurrentDelay(0L)
                                                }
                                            },
                                        )
                                    }
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "字幕字體大小",
                                        color = colors.onSurfaceMuted,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    Text(
                                        text = "${(subtitleScale * 100).roundToInt()}%",
                                        color = colors.primary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                                Slider(
                                    value = subtitleScale,
                                    onValueChange = { subtitleScale = it },
                                    valueRange = 0.7f..1.8f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = colors.primary,
                                        activeTrackColor = colors.primary,
                                    ),
                                    modifier = Modifier.height(34.dp),
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "字幕底部距邊",
                                        color = colors.onSurfaceMuted,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    Text(
                                        text = "${(subtitleBottomPaddingFraction * 100).roundToInt()}%",
                                        color = colors.primary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                                Slider(
                                    value = subtitleBottomPaddingFraction,
                                    onValueChange = { subtitleBottomPaddingFraction = it },
                                    valueRange = 0.02f..0.25f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = colors.primary,
                                        activeTrackColor = colors.primary,
                                    ),
                                    modifier = Modifier.height(34.dp),
                                )
                            }
                        }
                    }
                }

                item(key = "subtitle_header") {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "字幕軌道",
                            color = colors.onSurfaceMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.align(Alignment.CenterVertically),
                        )
                        OutlinedButton(
                            onClick = { subtitlePickerLauncher.launch(arrayOf("*/*")) },
                            shape = RoundedCornerShape(99.dp),
                            border = BorderStroke(0.5.dp, colors.primary.copy(alpha = 0.55f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "+ 載入外掛字幕 (.srt/.vtt/.ass)",
                                color = colors.primary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                item(key = "subtitle_off") {
                    TrackOptionRow(
                        label = "關閉字幕",
                        selected = isSubtitleDisabled || subtitleOptions.none { it.isSelected },
                        onClick = {
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .build()
                            showTracksSheet = false
                        },
                    )
                }

                if (subtitleOptions.isEmpty()) {
                    item(key = "subtitle_empty") {
                        Text(
                            text = "目前影片未偵測到內嵌或外掛字幕軌",
                            color = colors.onSurfaceMuted,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                } else {
                    items(subtitleOptions, key = { it.id }) { track ->
                        TrackOptionRow(
                            label = track.label,
                            selected = !isSubtitleDisabled && track.isSelected,
                            onClick = {
                                val fmtId = track.group.getTrackFormat(track.trackIndex).id
                                if (!fmtId.isNullOrBlank()) {
                                    lastSelectedExternalSubId = fmtId
                                }
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                    .addOverride(
                                        TrackSelectionOverride(
                                            track.group.mediaTrackGroup,
                                            track.trackIndex,
                                        ),
                                    )
                                    .build()
                                showTracksSheet = false
                            },
                        )
                    }
                }

                item(key = "audio_header") {
                    Text(
                        text = "音訊軌道",
                        color = colors.onSurfaceMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }

                if (audioOptions.isEmpty()) {
                    item(key = "audio_empty") {
                        Text(
                            text = "使用預設音軌",
                            color = colors.onSurfaceMuted,
                            fontSize = 12.sp,
                        )
                    }
                } else {
                    items(audioOptions, key = { it.id }) { track ->
                        TrackOptionRow(
                            label = track.label,
                            selected = track.isSelected,
                            onClick = {
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                    .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                                    .addOverride(
                                        TrackSelectionOverride(
                                            track.group.mediaTrackGroup,
                                            track.trackIndex,
                                        ),
                                    )
                                    .build()
                                showTracksSheet = false
                            },
                        )
                    }
                }
            }
        }
    }

    // Audio Loudness Boost Sheet (100% - 200%)
    if (showAudioBoostSheet && !isInPipMode) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAudioBoostSheet = false },
            sheetState = sheetState,
            dragHandle = { PlayerSheetDragHandle(colors.onSurfaceMuted) },
            containerColor = colors.background,
            contentColor = colors.onBackground,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PlayerSheetBackHeader(
                    title = "音訊響度增強",
                    trailingBadge = "$loudnessBoostPercent%",
                    onBack = { showAudioBoostSheet = false },
                )

                Slider(
                    value = loudnessBoostPercent.toFloat(),
                    onValueChange = {
                        loudnessBoostPercent = it.roundToInt().coerceIn(
                            LoudnessBoostMath.MIN_PERCENT,
                            LoudnessBoostMath.MAX_PERCENT,
                        )
                    },
                    valueRange = LoudnessBoostMath.MIN_PERCENT.toFloat()..LoudnessBoostMath.MAX_PERCENT.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = colors.primary,
                        activeTrackColor = colors.primary,
                    ),
                    modifier = Modifier.height(36.dp),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(100, 125, 150, 175, 200).forEach { preset ->
                        val selected = loudnessBoostPercent == preset
                        Surface(
                            color = if (selected) colors.primary.copy(alpha = 0.24f) else colors.glassSurface,
                            shape = RoundedCornerShape(99.dp),
                            modifier = Modifier
                                .weight(1f)
                                .border(
                                    0.5.dp,
                                    if (selected) colors.primary else colors.onSurfaceMuted.copy(alpha = 0.24f),
                                    RoundedCornerShape(99.dp),
                                )
                                .clip(RoundedCornerShape(99.dp))
                                .clickable { loudnessBoostPercent = preset },
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "$preset%",
                                    color = if (selected) colors.primary else colors.onBackground,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Sleep Timer Sheet
    if (showSleepTimerSheet && !isInPipMode) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSleepTimerSheet = false },
            sheetState = sheetState,
            dragHandle = { PlayerSheetDragHandle(colors.onSurfaceMuted) },
            containerColor = colors.background,
            contentColor = colors.onBackground,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PlayerSheetBackHeader(
                    title = "睡眠定時關閉",
                    onBack = { showSleepTimerSheet = false },
                )
                SleepTimerOption.entries.forEach { option ->
                    val label = if (option == sleepTimerOption && option.durationMs != null) {
                        "${option.label}（剩餘 ${SleepTimerFormatter.formatBadge(option, sleepRemainingMs)}）"
                    } else {
                        option.label
                    }
                    TrackOptionRow(
                        label = label,
                        selected = sleepTimerOption == option,
                        onClick = {
                            sleepTimerOption = option
                            showSleepTimerSheet = false
                            showToast(
                                if (option == SleepTimerOption.OFF) {
                                    "已關閉睡眠定時"
                                } else {
                                    "已設定睡眠定時：${option.label}"
                                },
                            )
                        },
                    )
                }
            }
        }
    }
}

private fun togglePlayOrReplayEnded(exoPlayer: Player) {
    if (exoPlayer.isPlaying) {
        exoPlayer.pause()
    } else {
        if (exoPlayer.playbackState == Player.STATE_ENDED) {
            exoPlayer.seekTo(0L)
        }
        exoPlayer.play()
    }
}

private fun resolveInitialBrightnessFraction(activity: Activity?, context: Context): Float {
    val windowBrightness = activity?.window?.attributes?.screenBrightness
    if (windowBrightness != null && windowBrightness > 0f) {
        return windowBrightness.coerceIn(0.01f, 1.0f)
    }
    val systemRaw = runCatching {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
    }.getOrNull()
    if (systemRaw != null && systemRaw >= 0) {
        return (systemRaw / 255f).coerceIn(0.01f, 1.0f)
    }
    return 0.5f
}

private fun enterManualPictureInPicture(
    activity: Activity,
    videoWidth: Int,
    videoHeight: Int,
    playerView: PlayerView?,
    onError: (String) -> Unit,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
        onError("系統版本不支援畫中畫小窗")
        return
    }
    runCatching {
        val (w, h) = PipMath.clampAspectRatio(videoWidth, videoHeight)
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(w, h))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(false)
        }
        playerView?.let { pv ->
            val rect = Rect()
            if (pv.getGlobalVisibleRect(rect) && !rect.isEmpty) {
                builder.setSourceRectHint(rect)
            }
        }
        activity.enterPictureInPictureMode(builder.build())
    }.onFailure {
        onError("無法啟動小窗模式")
    }
}

@OptIn(UnstableApi::class)
private fun capturePlayerScreenshot(
    context: Context,
    playerView: PlayerView?,
    scope: kotlinx.coroutines.CoroutineScope,
    onResult: (String) -> Unit,
) {
    val videoSurface = playerView?.videoSurfaceView
    if (videoSurface == null || videoSurface.width <= 0 || videoSurface.height <= 0) {
        onResult("目前無可擷取的視訊畫面")
        return
    }

    if (videoSurface is TextureView) {
        val bitmap = videoSurface.bitmap
        if (bitmap == null) {
            onResult("截圖失敗（TextureView 無影像）")
            return
        }
        scope.launch {
            val saved = saveScreenshotBitmap(context, bitmap)
            onResult(if (saved) "截圖已儲存至 Pictures/FlowBox" else "截圖儲存失敗")
        }
        return
    }

    if (videoSurface !is SurfaceView || !videoSurface.holder.surface.isValid) {
        onResult("目前畫面尚未準備好截圖")
        return
    }

    val bitmap = Bitmap.createBitmap(
        videoSurface.width,
        videoSurface.height,
        Bitmap.Config.ARGB_8888,
    )
    runCatching {
        PixelCopy.request(
            videoSurface,
            bitmap,
            { copyResult ->
                if (copyResult == PixelCopy.SUCCESS) {
                    scope.launch {
                        val saved = saveScreenshotBitmap(context, bitmap)
                        onResult(if (saved) "截圖已儲存至 Pictures/FlowBox" else "截圖儲存失敗")
                    }
                } else {
                    bitmap.recycle()
                    onResult("截圖失敗（無法擷取畫面影格）")
                }
            },
            Handler(Looper.getMainLooper()),
        )
    }.onFailure {
        bitmap.recycle()
        onResult("截圖失敗（Surface 無法存取）")
    }
}

private suspend fun saveScreenshotBitmap(context: Context, bitmap: Bitmap): Boolean =
    withContext(Dispatchers.IO) {
        try {
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "FlowBox_$timestamp.png"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_PICTURES}/FlowBox",
                    )
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext false
                val written = resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                } ?: false
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                written
            } else {
                @Suppress("DEPRECATION")
                val publicPictures = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_PICTURES,
                )
                val targetDir = File(publicPictures, "FlowBox").apply { mkdirs() }
                val targetFile = File(targetDir, fileName)
                val saved = runCatching {
                    FileOutputStream(targetFile).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                }.getOrDefault(false)
                if (saved) {
                    MediaScannerConnection.scanFile(
                        context,
                        arrayOf(targetFile.absolutePath),
                        arrayOf("image/png"),
                        null,
                    )
                    true
                } else {
                    false
                }
            }
        } catch (_: Throwable) {
            false
        } finally {
            bitmap.recycle()
        }
    }

@Composable
private fun PlayerFeatureChip(
    icon: ImageVector,
    label: String,
    highlighted: Boolean,
    primaryColor: Color,
    onClick: () -> Unit,
) {
    Surface(
        color = if (highlighted) primaryColor.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.09f),
        shape = RoundedCornerShape(99.dp),
        modifier = Modifier
            .border(
                width = 0.5.dp,
                color = if (highlighted) primaryColor else Color.White.copy(alpha = 0.16f),
                shape = RoundedCornerShape(99.dp),
            )
            .clip(RoundedCornerShape(99.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (highlighted) primaryColor else Color.White.copy(alpha = 0.85f),
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun PlayerSheetDragHandle(tint: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(tint.copy(alpha = 0.35f)),
        )
    }
}

@Composable
private fun PlayerSheetBackHeader(
    title: String,
    trailingBadge: String? = null,
    onBack: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            color = colors.glassSurface,
            shape = RoundedCornerShape(99.dp),
            modifier = Modifier
                .border(0.5.dp, colors.glassBorder, RoundedCornerShape(99.dp))
                .clip(RoundedCornerShape(99.dp))
                .clickable(onClick = onBack),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "上一頁",
                    tint = colors.onBackground,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = "上一頁",
                    color = colors.onBackground,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        Text(
            text = title,
            color = colors.onBackground,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        if (!trailingBadge.isNullOrBlank()) {
            Text(
                text = trailingBadge,
                color = colors.primary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun SmallStepChip(
    label: String,
    onClick: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    Surface(
        color = colors.primary.copy(alpha = 0.16f),
        shape = RoundedCornerShape(99.dp),
        modifier = Modifier
            .border(0.5.dp, colors.primary.copy(alpha = 0.45f), RoundedCornerShape(99.dp))
            .clip(RoundedCornerShape(99.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            color = colors.primary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun BufferedVideoScrubber(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    abLoopState: AbLoopState,
    primaryColor: Color,
    secondaryColor: Color,
    onSeekPreview: (Long) -> Unit,
    onSeekCommit: (Long) -> Unit,
) {
    val safeDuration = durationMs.coerceAtLeast(1L)
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val activeFraction = if (isDragging) {
        dragFraction
    } else {
        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    }
    val bufferedFraction = (bufferedMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp),
        ) {
            val radius = CornerRadius(size.height / 2f, size.height / 2f)
            drawRoundRect(
                color = Color.White.copy(alpha = 0.18f),
                cornerRadius = radius,
            )
            if (bufferedFraction > 0f) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.36f),
                    size = Size(size.width * bufferedFraction, size.height),
                    cornerRadius = radius,
                )
            }
            if (activeFraction > 0f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(listOf(primaryColor, secondaryColor)),
                    size = Size(size.width * activeFraction, size.height),
                    cornerRadius = radius,
                )
            }
            abLoopState.pointAMs?.let { aMs ->
                val aX = ((aMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)) * size.width
                drawCircle(
                    color = Color.White,
                    radius = 4.dp.toPx(),
                    center = Offset(aX, size.height / 2f),
                )
            }
            abLoopState.pointBMs?.let { bMs ->
                val bX = ((bMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)) * size.width
                drawCircle(
                    color = secondaryColor,
                    radius = 4.dp.toPx(),
                    center = Offset(bX, size.height / 2f),
                )
            }
        }

        Slider(
            value = activeFraction,
            onValueChange = { next ->
                isDragging = true
                dragFraction = next
                onSeekPreview((next * safeDuration).toLong())
            },
            onValueChangeFinished = {
                isDragging = false
                onSeekCommit((dragFraction * safeDuration).toLong())
            },
            colors = SliderDefaults.colors(
                thumbColor = primaryColor,
                activeTrackColor = Color.Transparent,
                inactiveTrackColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun VerticalGestureHudPill(
    icon: ImageVector,
    fraction: Float,
    primaryColor: Color,
    secondaryColor: Color,
) {
    val clamped = fraction.coerceIn(0f, 1f)
    Surface(
        color = Color(0xB8141822),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier
            .width(50.dp)
            .height(176.dp)
            .border(0.5.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(24.dp)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 12.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = primaryColor,
                modifier = Modifier.size(18.dp),
            )
            Box(
                modifier = Modifier
                    .width(7.dp)
                    .weight(1f)
                    .padding(vertical = 8.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(Color.White.copy(alpha = 0.18f)),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(clamped)
                        .clip(RoundedCornerShape(99.dp))
                        .background(Brush.verticalGradient(listOf(primaryColor, secondaryColor))),
                )
            }
            Text(
                text = "${(clamped * 100).roundToInt()}%",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun PlayerGlassCircleButton(
    icon: ImageVector,
    contentDescription: String,
    size: Dp,
    iconSize: Dp = 22.dp,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Surface(
        color = Color(0xA6191E2A),
        shape = CircleShape,
        modifier = Modifier
            .size(size)
            .border(
                0.5.dp,
                Color.White.copy(alpha = if (enabled) 0.24f else 0.08f),
                CircleShape,
            )
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color.White.copy(alpha = if (enabled) 1f else 0.35f),
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
private fun PlayerActionIcon(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun TrackOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    FlowBoxGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        cornerRadius = 16.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                color = if (selected) colors.primary else colors.onBackground,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

private fun buildMedia3Item(item: PlaybackItem, resolvedUri: String): MediaItem {
    val mimeType = MediaUriExtensionResolver.resolveExoMimeType(resolvedUri, item.mimeType)
    val subtitles = item.subtitleTracks.map { sub ->
        MediaItem.SubtitleConfiguration.Builder(
            Uri.parse(ExternalPlayerRouting.normalizePlayableUri(sub.uri)),
        )
            .setId(sub.id)
            .setLabel(sub.label)
            .setLanguage(sub.language)
            .setMimeType(MediaUriExtensionResolver.inferSubtitleMimeType(sub.uri, sub.label))
            .build()
    }
    return MediaItem.Builder()
        .setMediaId(item.id)
        .setUri(resolvedUri)
        .apply {
            if (mimeType != null) setMimeType(mimeType)
            if (subtitles.isNotEmpty()) setSubtitleConfigurations(subtitles)
        }
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(item.title)
                .build(),
        )
        .build()
}

private fun sourceBadgeLabel(type: PlaybackSourceType): String = when (type) {
    PlaybackSourceType.LOCAL_FILE -> "本機影音"
    PlaybackSourceType.TORRENT_SEQUENTIAL -> "BT 邊下邊播"
    PlaybackSourceType.REMOTE_STREAM -> "遠端串流"
    PlaybackSourceType.DIRECT_HTTP -> "線上串流"
}

private fun resolveInitialBadge(item: PlaybackItem): String {
    val lower = item.uri.lowercase(Locale.ROOT)
    return when {
        lower.contains(".m3u8") -> "HLS"
        lower.contains(".mpd") -> "DASH"
        item.sourceType == PlaybackSourceType.REMOTE_STREAM -> "STREAM"
        else -> "HD"
    }
}

private fun extractTracks(tracks: Tracks, trackType: Int): List<SelectableTrackOption> {
    val out = mutableListOf<SelectableTrackOption>()
    tracks.groups.forEachIndexed { groupIdx, group ->
        if (group.type == trackType) {
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val fmt = group.getTrackFormat(i)
                val lang = fmt.language?.takeIf { it != C.LANGUAGE_UNDETERMINED }
                val label = fmt.label?.takeIf { it.isNotBlank() }
                    ?: lang?.let { Locale(it).displayLanguage.ifBlank { it } }
                    ?: "軌道 ${out.size + 1}"
                out += SelectableTrackOption(
                    id = "${trackType}_${groupIdx}_$i",
                    label = if (lang != null && !label.contains(lang, ignoreCase = true)) {
                        "$label ($lang)"
                    } else {
                        label
                    },
                    language = lang,
                    group = group,
                    trackIndex = i,
                    isSelected = group.isTrackSelected(i),
                )
            }
        }
    }
    return out
}

private fun findSelectedExternalSubtitleId(tracks: Tracks): String? {
    for (group in tracks.groups) {
        if (group.type == C.TRACK_TYPE_TEXT) {
            for (i in 0 until group.length) {
                if (group.isTrackSelected(i)) {
                    val id = group.getTrackFormat(i).id
                    if (!id.isNullOrBlank()) return id
                }
            }
        }
    }
    return null
}

private fun extractSelectedTrackId(tracks: Tracks, trackType: Int): String? {
    for (group in tracks.groups) {
        if (group.type == trackType) {
            for (i in 0 until group.length) {
                if (group.isTrackSelected(i)) {
                    return group.getTrackFormat(i).id
                }
            }
        }
    }
    return null
}

private fun extractSelectedTrackLabel(tracks: Tracks, trackType: Int): String? {
    for (group in tracks.groups) {
        if (group.type == trackType) {
            for (i in 0 until group.length) {
                if (group.isTrackSelected(i)) {
                    return group.getTrackFormat(i).label
                }
            }
        }
    }
    return null
}

private fun findMatchingTrack(
    tracks: Tracks,
    trackType: Int,
    targetId: String?,
    targetLabel: String?,
): Pair<Tracks.Group, Int>? {
    for (group in tracks.groups) {
        if (group.type != trackType) continue
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val fmt = group.getTrackFormat(i)
            val idMatch = targetId != null && fmt.id != null &&
                (fmt.id == targetId || fmt.id!!.endsWith(":$targetId") || targetId.endsWith(":${fmt.id}"))
            val labelMatch = targetLabel != null && fmt.label == targetLabel
            if (idMatch || labelMatch) {
                return group to i
            }
        }
    }
    return null
}

private fun resolveReadableLocalOrDirectUri(context: Context, rawUri: String): String {
    val normalized = ExternalPlayerRouting.normalizePlayableUri(rawUri)
    val localPath = ExternalPlayerRouting.extractLocalFilePath(normalized) ?: return normalized
    val file = File(localPath)
    if (file.exists() && file.canRead() && file.length() > 0L) {
        return normalized
    }
    val collections = listOf(
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
    )
    for (collection in collections) {
        runCatching {
            @Suppress("DEPRECATION")
            val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME)
            context.contentResolver.query(
                collection,
                projection,
                "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                arrayOf(file.name),
                "${MediaStore.MediaColumns.DATE_ADDED} DESC",
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                    if (idIdx >= 0) {
                        val contentUri = Uri.withAppendedPath(
                            collection,
                            cursor.getLong(idIdx).toString(),
                        )
                        return contentUri.toString()
                    }
                }
            }
        }
    }
    return normalized
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
    }
    return uri.lastPathSegment?.substringAfterLast('/')
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
