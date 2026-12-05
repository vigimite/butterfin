package dev.butterfin.app.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.KeyEvent as AndroidKeyEvent
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import dev.butterfin.app.state.AppEvent
import kotlinx.coroutines.delay
import uniffi.butterfin_core.PlaybackEvent
import uniffi.butterfin_core.PlaybackPlan

private const val AUTH_HEADER_NAME = "Authorization"
internal const val SEEK_BACK_MS = -10_000L
internal const val SEEK_FORWARD_MS = 30_000L
private const val POLL_INTERVAL_MS = 500L
private const val HEARTBEAT_POLL_TICKS = 20
private const val HUD_AUTO_HIDE_MS = 4_000L

@Immutable
data class PlayerHudState(
    val isPlaying: Boolean,
    val isBuffering: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val playbackError: String?,
    val showHud: Boolean,
)

@Stable
internal class PlayerController(
    context: Context,
    private val plan: PlaybackPlan,
    isTv: Boolean,
    private val dispatch: (AppEvent) -> Unit,
) {
    val player: ExoPlayer = buildPlayer(context, plan, isTv)

    var hudState: PlayerHudState by mutableStateOf(
        PlayerHudState(
            isPlaying = false,
            isBuffering = true,
            positionMs = plan.resumePositionMs.toLong(),
            durationMs = plan.durationMs?.toLong() ?: 0L,
            playbackError = null,
            showHud = true,
        ),
    )
        private set

    internal var hudGeneration: Long by mutableLongStateOf(0L)
        private set

    private var reportedStart: Boolean = false
    private var closed: Boolean = false

    fun togglePlayPause() {
        if (player.isPlaying) {
            player.pause()
        } else {
            player.play()
        }
        bumpHud()
    }

    fun seekBy(deltaMs: Long) {
        val target = (player.currentPosition + deltaMs).coerceAtLeast(0L)
        val maxDuration = player.duration.takeIf { it > 0L }
        player.seekTo(if (maxDuration != null) target.coerceAtMost(maxDuration) else target)
        val updatedPosition = currentPositionMs()
        report(updatedPosition, if (player.isPlaying) PlaybackEvent.PROGRESS else PlaybackEvent.PAUSED)
        bumpHud()
    }

    fun toggleHudVisibility() {
        if (hudState.showHud && hudState.isPlaying) {
            hideHud()
        } else {
            bumpHud()
        }
    }

    fun bumpHud() {
        val current = currentPositionMs()
        val knownDuration = player.duration.takeIf { it > 0L } ?: hudState.durationMs
        hudState = hudState.copy(
            positionMs = current,
            durationMs = knownDuration,
            showHud = true,
        )
        hudGeneration += 1
    }

    fun finish() {
        if (closed) return
        closed = true
        dispatch(AppEvent.ClosePlayback(plan, currentPositionMs()))
    }

    fun handleKeyEvent(keyEvent: KeyEvent): Boolean {
        if (keyEvent.type != KeyEventType.KeyDown) return false
        val code = keyEvent.nativeKeyEvent.keyCode
        val hudVisible = hudState.showHud
        return when {
            code == AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == AndroidKeyEvent.KEYCODE_SPACE -> {
                togglePlayPause()
                true
            }

            code == AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> {
                seekBy(SEEK_BACK_MS)
                true
            }

            code == AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                seekBy(SEEK_FORWARD_MS)
                true
            }

            !hudVisible && code == AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                seekBy(SEEK_BACK_MS)
                true
            }

            !hudVisible && code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                seekBy(SEEK_FORWARD_MS)
                true
            }

            !hudVisible && (code == AndroidKeyEvent.KEYCODE_DPAD_CENTER || code == AndroidKeyEvent.KEYCODE_ENTER) -> {
                togglePlayPause()
                true
            }

            !hudVisible && (code == AndroidKeyEvent.KEYCODE_DPAD_UP || code == AndroidKeyEvent.KEYCODE_DPAD_DOWN) -> {
                bumpHud()
                true
            }

            else -> {
                if (hudVisible) {
                    hudGeneration += 1
                }
                false
            }
        }
    }

    internal fun hideHud() {
        if (hudState.showHud) {
            hudState = hudState.copy(showHud = false)
        }
    }

    internal fun pauseIfPlaying() {
        if (player.isPlaying) {
            player.pause()
        }
    }

    internal fun attach(): () -> Unit {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                val buffering = playbackState == Player.STATE_BUFFERING
                val knownDuration = if (playbackState == Player.STATE_READY && player.duration > 0L) {
                    player.duration
                } else {
                    hudState.durationMs
                }
                hudState = hudState.copy(
                    isBuffering = buffering,
                    durationMs = knownDuration,
                )
                when (playbackState) {
                    Player.STATE_READY -> {
                        if (!reportedStart) {
                            reportedStart = true
                            report(currentPositionMs(), PlaybackEvent.STARTED)
                        }
                    }

                    Player.STATE_ENDED -> finish()

                    Player.STATE_IDLE,
                    Player.STATE_BUFFERING -> Unit
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                hudState = hudState.copy(isPlaying = playing)
                if (reportedStart && !closed) {
                    val event = if (playing) PlaybackEvent.UNPAUSED else PlaybackEvent.PAUSED
                    report(currentPositionMs(), event)
                }
                if (!playing && !closed) {
                    bumpHud()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                hudState = hudState.copy(
                    isBuffering = false,
                    playbackError = error.localizedMessage ?: error.errorCodeName,
                    showHud = true,
                )
            }
        }
        player.addListener(listener)
        return {
            val finalPos = currentPositionMs()
            player.removeListener(listener)
            player.release()
            if (!closed) {
                closed = true
                dispatch(AppEvent.ClosePlayback(plan, finalPos))
            }
        }
    }

    internal suspend fun runPlaybackLoop() {
        var ticksSinceReport = 0
        while (!closed) {
            delay(POLL_INTERVAL_MS)
            if (closed) break
            val current = currentPositionMs()
            if (hudState.showHud) {
                syncTimeline(current)
            }
            if (player.isPlaying) {
                ticksSinceReport += 1
                if (ticksSinceReport >= HEARTBEAT_POLL_TICKS) {
                    ticksSinceReport = 0
                    report(current, PlaybackEvent.PROGRESS)
                }
            }
        }
    }

    private fun syncTimeline(currentPosition: Long) {
        val knownDuration = player.duration.takeIf { it > 0L } ?: hudState.durationMs
        if (hudState.positionMs != currentPosition || hudState.durationMs != knownDuration) {
            hudState = hudState.copy(
                positionMs = currentPosition,
                durationMs = knownDuration,
            )
        }
    }

    private fun currentPositionMs(): Long = player.currentPosition.coerceAtLeast(0L)

    private fun report(positionMs: Long, event: PlaybackEvent) {
        dispatch(AppEvent.ReportPlayback(plan, positionMs, event))
    }
}

@Composable
internal fun rememberPlayerController(
    plan: PlaybackPlan,
    isTv: Boolean,
    dispatch: (AppEvent) -> Unit,
): PlayerController {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentDispatch = rememberUpdatedState(dispatch)

    val controller = remember(plan.playSessionId) {
        PlayerController(
            context = context,
            plan = plan,
            isTv = isTv,
            dispatch = { event -> currentDispatch.value(event) },
        )
    }

    DisposableEffect(context) {
        val window = context.findActivity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                controller.pauseIfPlaying()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(controller) {
        val detachAndRelease = controller.attach()
        onDispose(detachAndRelease)
    }

    LaunchedEffect(controller) {
        controller.runPlaybackLoop()
    }

    val hudState = controller.hudState
    LaunchedEffect(
        controller,
        hudState.showHud,
        hudState.isPlaying,
        controller.hudGeneration,
        hudState.playbackError,
    ) {
        if (hudState.showHud && hudState.isPlaying && hudState.playbackError == null) {
            delay(HUD_AUTO_HIDE_MS)
            controller.hideHud()
        }
    }

    return controller
}

@OptIn(UnstableApi::class)
private fun buildPlayer(
    context: Context,
    plan: PlaybackPlan,
    isTv: Boolean,
): ExoPlayer {
    val httpFactory = DefaultHttpDataSource.Factory()
        .setDefaultRequestProperties(mapOf(AUTH_HEADER_NAME to plan.authHeader))
        .setAllowCrossProtocolRedirects(true)
    val mediaSourceFactory = DefaultMediaSourceFactory(context)
        .setDataSourceFactory(httpFactory)

    val trackSelector = DefaultTrackSelector(context).apply {
        parameters = buildUponParameters()
            .setTunnelingEnabled(isTv)
            .build()
    }

    val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()

    return ExoPlayer.Builder(context)
        .setTrackSelector(trackSelector)
        .setMediaSourceFactory(mediaSourceFactory)
        .setAudioAttributes(audioAttributes, true)
        .build()
        .apply {
            val subtitles = plan.externalSubtitles.map { sub ->
                MediaItem.SubtitleConfiguration.Builder(sub.url.toUri())
                    .setMimeType(sub.mimeType)
                    .setLanguage(sub.language)
                    .setLabel(sub.title)
                    .setSelectionFlags(if (sub.isDefault) C.SELECTION_FLAG_DEFAULT else 0)
                    .build()
            }
            val itemBuilder = MediaItem.Builder()
                .setUri(plan.streamUrl)
                .setSubtitleConfigurations(subtitles)
            if (plan.isHls) {
                itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            }

            setMediaItem(itemBuilder.build(), plan.resumePositionMs.toLong())
            playWhenReady = true
            prepare()
        }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
