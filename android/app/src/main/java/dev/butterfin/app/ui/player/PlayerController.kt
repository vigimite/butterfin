package dev.butterfin.app.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.util.Log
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DEFAULT_SEGMENT_SKIP_PREFERENCES
import dev.butterfin.app.ui.shared.modeFor
import kotlinx.coroutines.delay
import uniffi.butterfin_core.AdjacentEpisode
import uniffi.butterfin_core.AudioCodec
import uniffi.butterfin_core.AudioTrack
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.MatchFrameRateMode
import uniffi.butterfin_core.MediaSegment
import uniffi.butterfin_core.MediaSegmentKind
import uniffi.butterfin_core.MediaStreamInfo
import uniffi.butterfin_core.MediaVersionOption
import uniffi.butterfin_core.PlayMethod
import uniffi.butterfin_core.PlaybackChapter
import uniffi.butterfin_core.PlaybackEvent
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.SegmentSkipMode
import uniffi.butterfin_core.SegmentSkipPreferences
import uniffi.butterfin_core.SubtitleCodec
import uniffi.butterfin_core.SubtitleDelivery
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.SubtitleTrack
import java.lang.ref.WeakReference
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToLong
import android.view.KeyEvent as AndroidKeyEvent

private const val TAG = "PlayerController"
private const val AUTH_HEADER_NAME = "Authorization"
internal const val DEFAULT_SEEK_BACK_SECONDS = 10
internal const val DEFAULT_SEEK_FORWARD_SECONDS = 30
private const val MS_PER_SECOND = 1_000L
private const val SCRUB_STREAK_GAP_MS = 600L
private const val SCRUB_SETTLE_MS = 500L
private const val POLL_INTERVAL_MS = 500L
private const val HEARTBEAT_POLL_TICKS = 20
private const val HUD_AUTO_HIDE_MS = 4_000L
private const val SEGMENT_END_MARGIN_MS = 1_000L
private const val AUTO_SKIP_NOTICE_MS = 2_500L
private const val UP_NEXT_OUTRO_END_TOLERANCE_MS = 15_000L
private const val UP_NEXT_MIN_EPISODE_DURATION_MS = 60_000L
private const val UP_NEXT_FALLBACK_LONG_DURATION_MS = 3_000_000L
private const val UP_NEXT_FALLBACK_MEDIUM_DURATION_MS = 2_400_000L
private const val UP_NEXT_FALLBACK_STANDARD_DURATION_MS = 600_000L
private const val UP_NEXT_FALLBACK_LONG_WINDOW_MS = 40_000L
private const val UP_NEXT_FALLBACK_MEDIUM_WINDOW_MS = 35_000L
private const val UP_NEXT_FALLBACK_STANDARD_WINDOW_MS = 30_000L
private const val UP_NEXT_FALLBACK_SHORT_WINDOW_MS = 20_000L
internal const val UP_NEXT_MAX_COUNTDOWN_SECONDS = 10
internal const val UP_NEXT_ENDED_COUNTDOWN_SECONDS = 5
private const val EXTERNAL_SUBTITLE_ID_PREFIX = "jf-sub-"

internal fun resolveActiveChapterIndex(
    chapters: List<PlaybackChapter>,
    positionMs: Long,
): Int {
    if (chapters.isEmpty() || positionMs < 0L) return -1
    val pos = positionMs.toULong()
    for (i in chapters.lastIndex downTo 0) {
        if (chapters[i].startPositionMs <= pos) {
            return i
        }
    }
    return -1
}

internal object ScrubAccelerator {
    private val STEP_LADDER_MS =
        longArrayOf(
            10_000L,
            15_000L,
            20_000L,
            30_000L,
            45_000L,
            60_000L,
            90_000L,
            120_000L,
            180_000L,
            240_000L,
            300_000L,
        )
    private const val CONTENT_CAP_DIVISOR = 25L
    private const val UNKNOWN_DURATION_CAP_MS = 60_000L
    private const val RAMP_ELAPSED_MS = 6_000.0
    private const val RAMP_REPEATS = 45.0
    private const val TIME_WEIGHT = 0.65
    private const val REPEAT_WEIGHT = 0.35

    fun stepMs(
        elapsedHoldMs: Long,
        streakCount: Int,
        durationMs: Long,
    ): Long {
        val minStep = STEP_LADDER_MS.first()
        if (streakCount <= 1 || elapsedHoldMs <= 0L) {
            return minStep
        }
        val maxStep = STEP_LADDER_MS.last()
        val capMs =
            if (durationMs <= 0L) {
                UNKNOWN_DURATION_CAP_MS
            } else {
                (durationMs / CONTENT_CAP_DIVISOR).coerceIn(minStep, maxStep)
            }
        val timeProgress = (elapsedHoldMs.toDouble() / RAMP_ELAPSED_MS).coerceIn(0.0, 1.0)
        val repeatProgress = ((streakCount - 1).toDouble() / RAMP_REPEATS).coerceIn(0.0, 1.0)
        val progress = timeProgress * TIME_WEIGHT + repeatProgress * REPEAT_WEIGHT
        val ratio = maxStep.toDouble() / minStep.toDouble()
        val rawStepMs = (minStep.toDouble() * ratio.pow(progress)).roundToLong()
        return snapDown(rawStepMs.coerceAtMost(capMs))
    }

    private fun snapDown(targetMs: Long): Long {
        var snapped = STEP_LADDER_MS[0]
        for (step in STEP_LADDER_MS) {
            if (step <= targetMs) {
                snapped = step
            } else {
                break
            }
        }
        return snapped
    }
}

internal enum class PlaybackSpeed(
    val multiplier: Float,
) {
    X0_5(0.5f),
    X0_75(0.75f),
    X1_0(1.0f),
    X1_25(1.25f),
    X1_5(1.5f),
    X1_75(1.75f),
    X2_0(2.0f),
    ;

    companion object {
        val Default: PlaybackSpeed = X1_0
        val HoldBoost: PlaybackSpeed = X2_0
    }
}

internal enum class VideoAspectMode {
    Fit,
    Crop,
    Stretch,
    ;

    fun toContentScale(): ContentScale =
        when (this) {
            Fit -> ContentScale.Fit
            Crop -> ContentScale.Crop
            Stretch -> ContentScale.FillBounds
        }
}

@Immutable
internal data class PlayerTelemetry(
    val videoDecoderName: String? = null,
    val audioDecoderName: String? = null,
    val bufferedAheadMs: Long = 0L,
    val droppedFrames: Int = 0,
)

@Immutable
internal data class UpNextState(
    val episode: AdjacentEpisode,
    val remainingSeconds: Int?,
    val isPlaybackEnded: Boolean,
)

@Immutable
internal data class PlayerHudState(
    val isPlaying: Boolean,
    val isBuffering: Boolean,
    val positionMs: Long,
    val bufferedPositionMs: Long,
    val durationMs: Long,
    val scrubPreviewMs: Long? = null,
    val scrubDeltaMs: Long = 0L,
    val scrubDirection: Int = 0,
    val playbackError: String? = null,
    val showHud: Boolean = true,
    val showStatsForNerds: Boolean = false,
    val activePicker: PlayerPicker? = null,
    val selectedAudioIndex: UInt? = null,
    val selectedSubtitle: SubtitleSelection = SubtitleSelection.Off,
    val playbackSpeed: PlaybackSpeed = PlaybackSpeed.Default,
    val aspectMode: VideoAspectMode = VideoAspectMode.Fit,
    val telemetry: PlayerTelemetry = PlayerTelemetry(),
    val activeSegment: MediaSegment? = null,
    val autoSkippedNotice: MediaSegmentKind? = null,
    val upNextState: UpNextState? = null,
)

internal data class TrackCandidate(
    val group: Tracks.Group,
    val trackIndex: Int,
    val format: Format,
    val ordinal: Int,
    val isSupported: Boolean,
    val isSelected: Boolean,
)

@Stable
internal class SubtitleCueHolder {
    var cues: List<Cue> by mutableStateOf(emptyList())
        internal set

    var videoAspectRatio: Float? by mutableStateOf(null)
        internal set
}

@OptIn(UnstableApi::class)
@Stable
internal class PlayerController(
    context: Context,
    initialPlan: PlaybackPlan,
    private val dispatch: (AppEvent) -> Unit,
    seekBackSeconds: Int = DEFAULT_SEEK_BACK_SECONDS,
    seekForwardSeconds: Int = DEFAULT_SEEK_FORWARD_SECONDS,
    segmentSkipPreferences: SegmentSkipPreferences = DEFAULT_SEGMENT_SKIP_PREFERENCES,
    autoPlayNextEpisode: Boolean = true,
    private val isTv: Boolean = false,
    matchFrameRateMode: MatchFrameRateMode = MatchFrameRateMode.OFF,
    private val displayRefreshRateController: DisplayRefreshRateController =
        DisplayRefreshRateController(WeakReference(context.findActivity())::get),
    private val onPlaybackActiveChanged: (Boolean) -> Unit = {},
) {
    private val appContext: Context = context.applicationContext
    private val httpFactory: DefaultHttpDataSource.Factory =
        DefaultHttpDataSource
            .Factory()
            .setDefaultRequestProperties(mapOf(AUTH_HEADER_NAME to initialPlan.authHeader))
            .setAllowCrossProtocolRedirects(true)

    val player: ExoPlayer = buildExoPlayer(appContext, httpFactory)

    val subtitleCues: SubtitleCueHolder = SubtitleCueHolder()

    var activePlan: PlaybackPlan = initialPlan
        private set

    var hudState: PlayerHudState by mutableStateOf(
        PlayerHudState(
            isPlaying = false,
            isBuffering = true,
            positionMs = initialPlan.resumePositionMs.toLong(),
            bufferedPositionMs = initialPlan.resumePositionMs.toLong(),
            durationMs = initialPlan.durationMs?.toLong() ?: 0L,
            selectedAudioIndex = initialPlan.selectedAudioIndex,
            selectedSubtitle = initialPlan.selectedSubtitle,
        ),
    )
        private set

    internal var hudGeneration: Long by mutableLongStateOf(0L)
        private set

    internal var scrubGeneration: Long by mutableLongStateOf(0L)
        private set

    internal var isTouchScrubbing: Boolean by mutableStateOf(false)
        private set

    internal var autoSkippedNoticeGeneration: Long by mutableLongStateOf(0L)
        private set

    internal var isLifecycleStarted: Boolean by mutableStateOf(true)
        private set

    internal var isSpeedBoostActive: Boolean by mutableStateOf(false)
        private set

    internal var videoSize: VideoSize by mutableStateOf(initialPlan.mediaInfo.toVideoSize())
        private set

    private var isReloading: Boolean = false
    private var seekBackMs: Long = seekBackSeconds.coerceAtLeast(1) * MS_PER_SECOND
    private var seekForwardMs: Long = seekForwardSeconds.coerceAtLeast(1) * MS_PER_SECOND
    private var segmentSkipPreferences: SegmentSkipPreferences = segmentSkipPreferences
    private var autoPlayNextEpisode: Boolean = autoPlayNextEpisode
    private var matchFrameRateMode: MatchFrameRateMode = matchFrameRateMode
    private var lastVideoFrameRateHz: Float? = null
    private val handledSegmentIds = mutableSetOf<String>()
    private var dismissedUpNextForSession: String? = null
    private var reportedStart: Boolean = false
    private var closed: Boolean = false
    private var resumeAfterScrub: Boolean = false
    private var suppressNextUnpausedReport: Boolean = false
    private var appliedInitialTracksForSession: String? = null
    private var safeAudioFallbackAttemptedForKey: String? = null
    private var subtitleFallbackAttemptedForKey: String? = null
    private var transcodeFallbackAttemptedForItem: String? = null
    private var initialPlanLoaded: Boolean = false
    private var autoAdvanceDispatchedForSession: String? = null
    private var scrubAnchorMs: Long = 0L
    private var scrubStreakDirection: Int = 0
    private var scrubStreakCount: Int = 0
    private var scrubStreakStartMs: Long = 0L
    private var lastScrubStepTimeMs: Long = 0L
    private var swallowKeyCodeUntilUp: Int? = null
    private var lastReportedPlaybackActive: Boolean = false

    private fun notifyPlaybackActive(isPlaying: Boolean) {
        if (lastReportedPlaybackActive != isPlaying) {
            lastReportedPlaybackActive = isPlaying
            onPlaybackActiveChanged(isPlaying)
        }
    }

    init {
        subtitleCues.videoAspectRatio = initialPlan.mediaInfo.aspectRatioOrNull()
        applyMatchFrameRateConfiguration()
    }

    fun applyPlan(plan: PlaybackPlan) {
        if (
            plan.playSessionId == activePlan.playSessionId &&
            plan.streamUrl == activePlan.streamUrl &&
            plan.itemId == activePlan.itemId &&
            plan.mediaSourceId == activePlan.mediaSourceId &&
            hudState.playbackError == null &&
            player.playerError == null
        ) {
            return
        }
        val isSameItem = plan.itemId == activePlan.itemId
        val isSameMediaSource = isSameItem && plan.mediaSourceId == activePlan.mediaSourceId
        val isEpisodeSwitch =
            !isSameItem && (
                plan.itemId == activePlan.nextEpisode?.id ||
                    plan.itemId == activePlan.previousEpisode?.id
            )
        val nextPlaybackSpeed =
            if (isSameItem || isEpisodeSwitch) {
                hudState.playbackSpeed
            } else {
                PlaybackSpeed.Default
            }
        val nextAspectMode =
            if (isSameItem || isEpisodeSwitch) {
                hudState.aspectMode
            } else {
                VideoAspectMode.Fit
            }
        if (!isSameMediaSource) {
            safeAudioFallbackAttemptedForKey = null
            subtitleFallbackAttemptedForKey = null
            transcodeFallbackAttemptedForItem = null
        }
        lastVideoFrameRateHz = null
        if (!isSameItem && !isEpisodeSwitch) {
            displayRefreshRateController.restore()
        }
        activePlan = plan
        reportedStart = false
        resumeAfterScrub = false
        suppressNextUnpausedReport = false
        appliedInitialTracksForSession = null
        autoAdvanceDispatchedForSession = null
        dismissedUpNextForSession = null
        isTouchScrubbing = false
        isSpeedBoostActive = false
        swallowKeyCodeUntilUp = null
        handledSegmentIds.clear()
        autoSkippedNoticeGeneration += 1
        resetScrubStreak()
        notifyPlaybackActive(false)
        subtitleCues.cues = emptyList()
        subtitleCues.videoAspectRatio = plan.mediaInfo.aspectRatioOrNull()
        videoSize = plan.mediaInfo.toVideoSize()
        hudState =
            hudState.copy(
                isPlaying = false,
                isBuffering = true,
                positionMs = plan.resumePositionMs.toLong(),
                bufferedPositionMs = plan.resumePositionMs.toLong(),
                durationMs = plan.durationMs?.toLong() ?: 0L,
                scrubPreviewMs = null,
                scrubDeltaMs = 0L,
                scrubDirection = 0,
                playbackError = null,
                activePicker = null,
                selectedAudioIndex = plan.selectedAudioIndex,
                selectedSubtitle = plan.selectedSubtitle,
                playbackSpeed = nextPlaybackSpeed,
                aspectMode = nextAspectMode,
                telemetry = PlayerTelemetry(),
                activeSegment = null,
                autoSkippedNotice = null,
                upNextState = null,
            )
        hudGeneration += 1
        loadPlanIntoPlayer(plan)
    }

    fun togglePlayPause(showHud: Boolean = true) {
        if (hudState.playbackError != null || player.playerError != null) {
            retryPlayback()
            return
        }
        if (hudState.scrubPreviewMs != null) {
            resumeAfterScrub = !resumeAfterScrub
            commitPendingScrub()
            return
        }
        if (player.playWhenReady || player.isPlaying) {
            suppressNextUnpausedReport = false
            clearSpeedHoldBoost()
            player.pause()
        } else {
            player.play()
        }
        if (showHud || hudState.showHud) {
            bumpHud()
        }
    }

    fun selectPlaybackSpeed(speed: PlaybackSpeed) {
        if (closed) return
        if (hudState.playbackSpeed != speed) {
            hudState = hudState.copy(playbackSpeed = speed)
        }
        applyEffectivePlaybackSpeed()
        bumpHud()
    }

    fun retryPlayback() {
        if (closed) return
        val preferTranscode =
            transcodeFallbackAttemptedForItem == activePlan.itemId ||
                activePlan.playMethod == PlayMethod.TRANSCODE
        val audioFallbackKey = "${activePlan.itemId}:${hudState.selectedAudioIndex ?: "any"}"
        val preferSafeAudio = safeAudioFallbackAttemptedForKey == audioFallbackKey || preferTranscode
        val selectedSub = hudState.selectedSubtitle as? SubtitleSelection.Track
        val preferBurnIn =
            selectedSub != null &&
                subtitleFallbackAttemptedForKey == "${activePlan.itemId}:${selectedSub.index}"
        reloadCurrent(
            maxBitrateBps = activePlan.maxBitrateBps,
            audioStreamIndex = hudState.selectedAudioIndex,
            subtitleSelection = hudState.selectedSubtitle,
            persistBitrate = false,
            forceSafeAudio = preferSafeAudio,
            forceBurnInSubtitles = preferBurnIn,
            forceTranscode = preferTranscode,
            positionOverrideMs = retryPositionMs(),
        )
    }

    fun selectAspectMode(mode: VideoAspectMode) {
        if (closed) return
        if (hudState.aspectMode != mode) {
            hudState = hudState.copy(aspectMode = mode)
        }
        bumpHud()
    }

    fun setSpeedHoldBoost(active: Boolean) {
        if (closed || isSpeedBoostActive == active) return
        isSpeedBoostActive = active
        applyEffectivePlaybackSpeed()
    }

    internal fun effectivePlaybackSpeed(): PlaybackSpeed = if (isSpeedBoostActive) PlaybackSpeed.HoldBoost else hudState.playbackSpeed

    internal fun onLifecycleStop(suppressAutoPause: Boolean) {
        isLifecycleStarted = false
        displayRefreshRateController.restore()
        if (!suppressAutoPause) {
            pauseIfPlaying()
        }
    }

    internal fun onLifecycleResume() {
        if (isLifecycleStarted) {
            reapplyDisplayRefreshRateIfActive()
        }
    }

    fun updateMatchFrameRateMode(mode: MatchFrameRateMode) {
        if (closed || matchFrameRateMode == mode) return
        val previousMode = matchFrameRateMode
        matchFrameRateMode = mode
        applyMatchFrameRateConfiguration(
            forceApply = previousMode == MatchFrameRateMode.SEAMLESS_ONLY && mode == MatchFrameRateMode.ALWAYS,
        )
    }

    internal fun onVideoFrameRateChanged(frameRateHz: Float) {
        if (closed) return
        lastVideoFrameRateHz = frameRateHz.takeIf { it.isFinite() && it > 0f }
        if (!isTv || matchFrameRateMode != MatchFrameRateMode.ALWAYS || !isLifecycleStarted) return
        displayRefreshRateController.applyForVideoFrameRate(matchFrameRateMode, frameRateHz)
    }

    private fun applyMatchFrameRateConfiguration(forceApply: Boolean = false) {
        if (closed) return
        val effectiveMode = if (isTv) matchFrameRateMode else MatchFrameRateMode.OFF
        when (effectiveMode) {
            MatchFrameRateMode.OFF -> {
                player.videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
                displayRefreshRateController.restore()
            }

            MatchFrameRateMode.SEAMLESS_ONLY -> {
                player.videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
                displayRefreshRateController.restore()
            }

            MatchFrameRateMode.ALWAYS -> {
                val frameRateHz = lastVideoFrameRateHz
                if (isLifecycleStarted && frameRateHz != null) {
                    displayRefreshRateController.applyForVideoFrameRate(
                        mode = effectiveMode,
                        frameRateHz = frameRateHz,
                        forceApply = forceApply,
                    )
                }
                player.videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
            }
        }
    }

    private fun reapplyDisplayRefreshRateIfActive() {
        if (!isTv || closed || !isLifecycleStarted || matchFrameRateMode != MatchFrameRateMode.ALWAYS) return
        val frameRateHz = lastVideoFrameRateHz ?: return
        if (player.isPlaying || player.playWhenReady) {
            displayRefreshRateController.applyForVideoFrameRate(matchFrameRateMode, frameRateHz)
        }
    }

    fun updateSeekIntervals(
        seekBackSeconds: Int,
        seekForwardSeconds: Int,
    ) {
        seekBackMs = seekBackSeconds.coerceAtLeast(1) * MS_PER_SECOND
        seekForwardMs = seekForwardSeconds.coerceAtLeast(1) * MS_PER_SECOND
    }

    fun updateSegmentSkipPreferences(preferences: SegmentSkipPreferences) {
        if (segmentSkipPreferences == preferences) return
        segmentSkipPreferences = preferences
        evaluateSegments()
    }

    fun updateAutoPlayNextEpisode(enabled: Boolean) {
        if (autoPlayNextEpisode == enabled) return
        autoPlayNextEpisode = enabled
        val current = hudState.upNextState
        if (current != null) {
            val nextSeconds =
                if (enabled) {
                    if (current.isPlaybackEnded) {
                        UP_NEXT_ENDED_COUNTDOWN_SECONDS
                    } else {
                        val remainingMs = (effectiveDurationMs() - currentPositionMs()).coerceAtLeast(0L)
                        upNextInitialCountdownSeconds(remainingMs)
                    }
                } else {
                    null
                }
            hudState =
                hudState.copy(
                    upNextState = current.copy(remainingSeconds = nextSeconds),
                )
        } else {
            evaluateSegments()
        }
    }

    fun playNextFromUpNext() {
        val current = hudState.upNextState
        val target = current?.episode ?: activePlan.nextEpisode ?: return
        switchEpisode(target.id, upNextAdvancePositionMs(current?.isPlaybackEnded == true))
    }

    fun dismissUpNext() {
        val current = hudState.upNextState ?: return
        dismissedUpNextForSession = activePlan.playSessionId
        val durationMs = effectiveDurationMs()
        for (segment in activePlan.segments) {
            if (isEndOfEpisodeOutro(segment, durationMs)) {
                handledSegmentIds.add(segment.id)
            }
        }
        hudState = hudState.copy(upNextState = null)
        if (current.isPlaybackEnded) {
            finish()
        }
    }

    internal fun setReloading(reloading: Boolean) {
        if (isReloading == reloading) return
        isReloading = reloading
        if (reloading) {
            setActiveSegmentIfChanged(null)
            clearUpNextIfPresent()
        } else {
            if (hudState.playbackError != null || player.playerError != null) {
                displayRefreshRateController.restore()
            }
            evaluateSegments()
        }
    }

    internal fun setLifecycleStarted(started: Boolean) {
        isLifecycleStarted = started
        if (started) {
            reapplyDisplayRefreshRateIfActive()
        } else {
            displayRefreshRateController.restore()
        }
    }

    internal fun tickUpNextCountdown() {
        if (closed || isReloading || !isLifecycleStarted || !autoPlayNextEpisode) return
        val current = hudState.upNextState ?: return
        if (!current.isPlaybackEnded && !player.isPlaying) return
        val remaining = current.remainingSeconds ?: return
        if (dismissedUpNextForSession == activePlan.playSessionId) return
        if (remaining > 1) {
            hudState =
                hudState.copy(
                    upNextState = current.copy(remainingSeconds = remaining - 1),
                )
        } else {
            advanceToNextEpisode(current.episode, current.isPlaybackEnded)
        }
    }

    fun skipActiveSegment() {
        val segment = hudState.activeSegment ?: return
        val target = clampPosition(segment.endPositionMs.toLong(), effectiveDurationMs())
        handledSegmentIds.add(segment.id)
        player.seekTo(target)
        val willBePlaying = player.playWhenReady || player.isPlaying
        report(target, if (willBePlaying) PlaybackEvent.PROGRESS else PlaybackEvent.PAUSED)
        if (hudState.showHud) {
            hudState =
                hudState.copy(
                    positionMs = target,
                    bufferedPositionMs = player.bufferedPosition.coerceAtLeast(target),
                    activeSegment = null,
                )
            hudGeneration += 1
        } else {
            hudState = hudState.copy(activeSegment = null)
        }
        evaluateSegments(positionMs = target, playbackActive = willBePlaying)
    }

    fun dismissActiveSegment() {
        val segment = hudState.activeSegment ?: return
        handledSegmentIds.add(segment.id)
        hudState = hudState.copy(activeSegment = null)
    }

    internal fun clearAutoSkippedNotice(generation: Long) {
        if (autoSkippedNoticeGeneration == generation && hudState.autoSkippedNotice != null) {
            hudState = hudState.copy(autoSkippedNotice = null)
        }
    }

    internal fun evaluateSegments(
        positionMs: Long = currentPositionMs(),
        playbackActive: Boolean = isPlaybackActiveForAutoSkip(),
    ): Boolean {
        if (
            closed ||
            isReloading ||
            hudState.playbackError != null ||
            hudState.scrubPreviewMs != null ||
            hudState.activePicker != null
        ) {
            setActiveSegmentIfChanged(null)
            clearUpNextIfPresent()
            return false
        }
        if (hudState.upNextState?.isPlaybackEnded == true) {
            setActiveSegmentIfChanged(null)
            return false
        }
        if (player.playbackState == Player.STATE_ENDED) {
            setActiveSegmentIfChanged(null)
            val next = activePlan.nextEpisode
            if (
                next != null &&
                dismissedUpNextForSession != activePlan.playSessionId &&
                autoAdvanceDispatchedForSession != activePlan.playSessionId
            ) {
                hudState =
                    hudState.copy(
                        autoSkippedNotice = null,
                        upNextState =
                            UpNextState(
                                episode = next,
                                remainingSeconds = if (autoPlayNextEpisode) UP_NEXT_ENDED_COUNTDOWN_SECONDS else null,
                                isPlaybackEnded = true,
                            ),
                    )
            }
            return false
        }
        val durationMs = effectiveDurationMs()
        val match =
            findActiveSegment(
                segments = activePlan.segments,
                positionMs = positionMs,
                handledSegmentIds = handledSegmentIds,
                preferences = segmentSkipPreferences,
            )
        if (match != null && segmentSkipPreferences.modeFor(match.kind) == SegmentSkipMode.AUTO_SKIP) {
            if (playbackActive) {
                performAutoSkip(match)
                val postSkipPos = clampPosition(match.endPositionMs.toLong(), durationMs)
                updatePlaybackUpNext(postSkipPos, durationMs)
                return true
            }
        }
        val upNextVisible = updatePlaybackUpNext(positionMs, durationMs)
        if (upNextVisible) {
            setActiveSegmentIfChanged(null)
            return false
        }
        val askSegment = match?.takeIf { segmentSkipPreferences.modeFor(it.kind) == SegmentSkipMode.ASK }
        setActiveSegmentIfChanged(askSegment)
        return false
    }

    fun seekBack(showHud: Boolean = true) {
        seekBy(-seekBackMs, showHud = showHud)
    }

    fun seekForward(showHud: Boolean = true) {
        seekBy(seekForwardMs, showHud = showHud)
    }

    fun seekBy(
        deltaMs: Long,
        showHud: Boolean = true,
    ) {
        seekToPosition(currentPositionMs() + deltaMs, showHud = showHud)
    }

    fun seekToChapter(chapter: PlaybackChapter) {
        closePicker()
        val target = chapter.startPositionMs.coerceAtMost(Long.MAX_VALUE.toULong()).toLong()
        seekToPosition(target, showHud = true)
    }

    private fun seekToPosition(
        rawTargetMs: Long,
        showHud: Boolean = true,
    ) {
        val shouldResume = resumeAfterScrub
        resumeAfterScrub = false
        clearScrubState()
        clearUpNextIfPresent()
        val target = clampPosition(rawTargetMs, effectiveDurationMs())
        if (shouldResume) {
            suppressNextUnpausedReport = true
        }
        player.seekTo(target)
        if (shouldResume) {
            player.play()
        }
        val willBePlaying = shouldResume || player.playWhenReady || player.isPlaying
        if (showHud || hudState.showHud) {
            bumpHud(positionOverrideMs = target)
        }
        if (!evaluateSegments(positionMs = target, playbackActive = willBePlaying)) {
            report(target, if (willBePlaying) PlaybackEvent.PROGRESS else PlaybackEvent.PAUSED)
        }
    }

    fun stepScrub(direction: Int) {
        if (direction == 0) return
        clearSpeedHoldBoost()
        val stepDirection = if (direction > 0) 1 else -1
        val now = SystemClock.elapsedRealtime()
        val duration = effectiveDurationMs()
        val currentPos = currentPositionMs()
        val existingPreview = hudState.scrubPreviewMs
        var pauseForScrub = false
        if (existingPreview == null) {
            pauseForScrub = player.playWhenReady || player.isPlaying
            resumeAfterScrub = pauseForScrub
            scrubAnchorMs = currentPos
            scrubStreakDirection = stepDirection
            scrubStreakCount = 1
            scrubStreakStartMs = now
        } else if (stepDirection != scrubStreakDirection || now - lastScrubStepTimeMs > SCRUB_STREAK_GAP_MS) {
            scrubStreakDirection = stepDirection
            scrubStreakCount = 1
            scrubStreakStartMs = now
        } else {
            scrubStreakCount += 1
        }
        lastScrubStepTimeMs = now

        val elapsed = now - scrubStreakStartMs
        val stepMs =
            ScrubAccelerator.stepMs(
                elapsedHoldMs = elapsed,
                streakCount = scrubStreakCount,
                durationMs = duration,
            )
        val base = existingPreview ?: currentPos
        val nextPreview = clampPosition(base + stepDirection * stepMs, duration)
        isTouchScrubbing = false
        hudState =
            hudState.copy(
                positionMs = currentPos,
                durationMs = duration,
                scrubPreviewMs = nextPreview,
                scrubDeltaMs = nextPreview - scrubAnchorMs,
                scrubDirection = stepDirection,
                showHud = true,
                activeSegment = null,
                upNextState = null,
            )
        scrubGeneration += 1
        hudGeneration += 1
        if (pauseForScrub) {
            player.pause()
        }
    }

    fun beginTouchScrub(targetMs: Long) {
        clearSpeedHoldBoost()
        val currentPos = currentPositionMs()
        val duration = effectiveDurationMs()
        val enteringScrub = hudState.scrubPreviewMs == null
        val pauseForScrub = enteringScrub && (player.playWhenReady || player.isPlaying)
        if (enteringScrub) {
            resumeAfterScrub = pauseForScrub
            scrubAnchorMs = currentPos
        }
        resetScrubStreak()
        isTouchScrubbing = true
        val clamped = clampPosition(targetMs, duration)
        val referencePos = hudState.scrubPreviewMs ?: currentPos
        val direction = clamped.compareTo(referencePos)
        hudState =
            hudState.copy(
                positionMs = currentPos,
                durationMs = duration,
                scrubPreviewMs = clamped,
                scrubDeltaMs = clamped - scrubAnchorMs,
                scrubDirection = direction,
                showHud = true,
                activeSegment = null,
                upNextState = null,
            )
        hudGeneration += 1
        if (pauseForScrub) {
            player.pause()
        }
    }

    fun updateTouchScrub(targetMs: Long) {
        if (!isTouchScrubbing) return
        val duration = effectiveDurationMs()
        val clamped = clampPosition(targetMs, duration)
        val prev = hudState.scrubPreviewMs ?: hudState.positionMs
        val direction =
            when {
                clamped > prev -> 1
                clamped < prev -> -1
                else -> hudState.scrubDirection
            }
        hudState =
            hudState.copy(
                durationMs = duration,
                scrubPreviewMs = clamped,
                scrubDeltaMs = clamped - scrubAnchorMs,
                scrubDirection = direction,
                showHud = true,
            )
        hudGeneration += 1
    }

    fun onTimelineActivate() {
        if (!commitPendingScrub()) {
            togglePlayPause()
        }
    }

    fun commitPendingScrub(): Boolean {
        val target = hudState.scrubPreviewMs ?: return false
        val shouldResume = resumeAfterScrub
        resumeAfterScrub = false
        isTouchScrubbing = false
        resetScrubStreak()
        val clamped = clampPosition(target, effectiveDurationMs())
        hudState =
            hudState.copy(
                positionMs = clamped,
                scrubPreviewMs = null,
                scrubDeltaMs = 0L,
                scrubDirection = 0,
                upNextState = null,
            )
        suppressNextUnpausedReport = shouldResume
        player.seekTo(clamped)
        if (shouldResume) {
            player.play()
        }
        bumpHud(positionOverrideMs = clamped)
        if (!evaluateSegments(positionMs = clamped, playbackActive = shouldResume)) {
            report(clamped, if (shouldResume) PlaybackEvent.PROGRESS else PlaybackEvent.PAUSED)
        }
        return true
    }

    fun cancelScrub() {
        val wasScrubbing = hudState.scrubPreviewMs != null || resumeAfterScrub
        val shouldResume = resumeAfterScrub
        resumeAfterScrub = false
        clearScrubState()
        if (!wasScrubbing) return
        if (shouldResume) {
            suppressNextUnpausedReport = true
            player.play()
        }
        evaluateSegments(playbackActive = shouldResume)
    }

    fun toggleStatsForNerds() {
        val nextShow = !hudState.showStatsForNerds
        val current = currentPositionMs()
        val bufferedAhead = (player.bufferedPosition - current).coerceAtLeast(0L)
        val dropped = player.videoDecoderCounters?.droppedBufferCount ?: hudState.telemetry.droppedFrames
        hudState =
            hudState.copy(
                showStatsForNerds = nextShow,
                telemetry =
                    hudState.telemetry.copy(
                        bufferedAheadMs = bufferedAhead,
                        droppedFrames = dropped,
                    ),
            )
        bumpHud()
    }

    fun openPicker(picker: PlayerPicker) {
        swallowKeyCodeUntilUp = null
        clearSpeedHoldBoost()
        commitPendingScrub()
        hudState =
            hudState.copy(
                activePicker = picker,
                showHud = true,
                activeSegment = null,
                upNextState = null,
            )
        hudGeneration += 1
    }

    fun closePicker() {
        if (hudState.activePicker != null) {
            hudState = hudState.copy(activePicker = null)
            hudGeneration += 1
            evaluateSegments()
        }
    }

    fun selectBitrate(option: BitrateOption) {
        closePicker()
        if (option.maxBitrateBps == activePlan.maxBitrateBps) return
        reloadCurrent(
            maxBitrateBps = option.maxBitrateBps,
            audioStreamIndex = hudState.selectedAudioIndex,
            subtitleSelection = hudState.selectedSubtitle,
            persistBitrate = true,
        )
    }

    fun selectMediaVersion(version: MediaVersionOption) {
        closePicker()
        if (closed || isReloading || version.id == activePlan.mediaSourceId) return
        reloadCurrent(
            maxBitrateBps = activePlan.maxBitrateBps,
            audioStreamIndex = null,
            subtitleSelection = null,
            persistBitrate = false,
            mediaSourceId = version.id,
            positionOverrideMs = retryPositionMs(),
        )
    }

    fun selectAudioTrack(track: AudioTrack) {
        selectAudioTrackWithTracks(track, player.currentTracks)
    }

    internal fun selectAudioTrackWithTracks(
        track: AudioTrack,
        tracks: Tracks,
    ) {
        closePicker()
        if (track.index == hudState.selectedAudioIndex) return
        when (activePlan.playMethod) {
            PlayMethod.DIRECT_PLAY -> {
                val requireDistinct = hudState.selectedAudioIndex != null
                if (applyAudioTrack(tracks, track, requireUnselected = requireDistinct)) {
                    appliedInitialTracksForSession = activePlan.playSessionId
                    hudState = hudState.copy(selectedAudioIndex = track.index)
                    bumpHud()
                    reportCurrentTrackSelection()
                } else {
                    safeAudioFallbackAttemptedForKey = "${activePlan.itemId}:${track.index}"
                    reloadCurrent(
                        maxBitrateBps = activePlan.maxBitrateBps,
                        audioStreamIndex = track.index,
                        subtitleSelection = hudState.selectedSubtitle,
                        persistBitrate = false,
                        forceSafeAudio = true,
                        forceTranscode = track.codecKind.isSafeFallbackCodec(),
                    )
                }
            }

            PlayMethod.TRANSCODE -> {
                reloadCurrent(
                    maxBitrateBps = activePlan.maxBitrateBps,
                    audioStreamIndex = track.index,
                    subtitleSelection = hudState.selectedSubtitle,
                    persistBitrate = false,
                )
            }
        }
    }

    fun selectSubtitleTrack(selection: SubtitleSelection) {
        closePicker()
        if (selection == hudState.selectedSubtitle) return
        val currentTrack =
            (hudState.selectedSubtitle as? SubtitleSelection.Track)?.let { current ->
                activePlan.subtitleTracks.firstOrNull { it.index == current.index }
            }
        val currentIsExternalOrOff = currentTrack == null || currentTrack.delivery == SubtitleDelivery.EXTERNAL
        when (selection) {
            SubtitleSelection.Off -> {
                when (activePlan.playMethod) {
                    PlayMethod.DIRECT_PLAY -> {
                        disableTextTracks()
                        if (player.currentTracks.groups.isNotEmpty()) {
                            appliedInitialTracksForSession = activePlan.playSessionId
                        }
                        hudState = hudState.copy(selectedSubtitle = SubtitleSelection.Off)
                        bumpHud()
                        reportCurrentTrackSelection()
                    }

                    PlayMethod.TRANSCODE -> {
                        if (currentIsExternalOrOff) {
                            disableTextTracks()
                            appliedInitialTracksForSession = activePlan.playSessionId
                            hudState = hudState.copy(selectedSubtitle = SubtitleSelection.Off)
                            bumpHud()
                            reportCurrentTrackSelection()
                        } else {
                            reloadCurrent(
                                maxBitrateBps = activePlan.maxBitrateBps,
                                audioStreamIndex = hudState.selectedAudioIndex,
                                subtitleSelection = SubtitleSelection.Off,
                                persistBitrate = false,
                            )
                        }
                    }
                }
            }

            is SubtitleSelection.Track -> {
                val track = activePlan.subtitleTracks.firstOrNull { it.index == selection.index } ?: return
                when (activePlan.playMethod) {
                    PlayMethod.DIRECT_PLAY -> {
                        if (track.directPlaySupported && applySubtitleTrack(player.currentTracks, track)) {
                            appliedInitialTracksForSession = activePlan.playSessionId
                            subtitleCues.cues = emptyList()
                            hudState = hudState.copy(selectedSubtitle = selection)
                            bumpHud()
                            reportCurrentTrackSelection()
                        } else {
                            subtitleFallbackAttemptedForKey = "${activePlan.itemId}:${selection.index}"
                            reloadCurrent(
                                maxBitrateBps = activePlan.maxBitrateBps,
                                audioStreamIndex = hudState.selectedAudioIndex,
                                subtitleSelection = selection,
                                persistBitrate = false,
                                forceBurnInSubtitles = true,
                            )
                        }
                    }

                    PlayMethod.TRANSCODE -> {
                        val currentTracks = player.currentTracks
                        if (
                            currentIsExternalOrOff &&
                            track.delivery == SubtitleDelivery.EXTERNAL &&
                            track.directPlaySupported &&
                            applySubtitleTrack(currentTracks, track)
                        ) {
                            appliedInitialTracksForSession = activePlan.playSessionId
                            subtitleCues.cues = emptyList()
                            hudState = hudState.copy(selectedSubtitle = selection)
                            bumpHud()
                            reportCurrentTrackSelection()
                        } else {
                            val shouldForceBurnIn =
                                currentIsExternalOrOff &&
                                    track.delivery == SubtitleDelivery.EXTERNAL &&
                                    (!track.directPlaySupported || currentTracks.groups.isNotEmpty())
                            if (shouldForceBurnIn) {
                                subtitleFallbackAttemptedForKey = "${activePlan.itemId}:${selection.index}"
                            }
                            reloadCurrent(
                                maxBitrateBps = activePlan.maxBitrateBps,
                                audioStreamIndex = hudState.selectedAudioIndex,
                                subtitleSelection = selection,
                                persistBitrate = false,
                                forceBurnInSubtitles = shouldForceBurnIn,
                            )
                        }
                    }
                }
            }
        }
    }

    fun switchToPreviousEpisode() {
        val target = activePlan.previousEpisode ?: return
        switchEpisode(target.id, currentPositionMs())
    }

    fun switchToNextEpisode() {
        val target = activePlan.nextEpisode ?: return
        switchEpisode(target.id, currentPositionMs())
    }

    fun toggleHudVisibility() {
        if (hudState.activePicker != null) {
            closePicker()
            return
        }
        if (hudState.showHud && hudState.isPlaying) {
            commitPendingScrub()
            hideHud()
        } else {
            bumpHud()
        }
    }

    fun bumpHud(positionOverrideMs: Long? = null) {
        val current = positionOverrideMs ?: currentPositionMs()
        val knownDuration = effectiveDurationMs()
        hudState =
            hudState.copy(
                positionMs = current,
                bufferedPositionMs = player.bufferedPosition.coerceAtLeast(current),
                durationMs = knownDuration,
                showHud = true,
            )
        hudGeneration += 1
    }

    fun finish() {
        if (closed) return
        closed = true
        displayRefreshRateController.restore()
        resumeAfterScrub = false
        suppressNextUnpausedReport = false
        swallowKeyCodeUntilUp = null
        isSpeedBoostActive = false
        clearScrubState()
        notifyPlaybackActive(false)
        val finalPos = currentPositionMs()
        player.pause()
        dispatch(
            AppEvent.ClosePlayback(
                plan = activePlan,
                finalPositionMs = finalPos,
                audioStreamIndex = hudState.selectedAudioIndex,
                subtitleSelection = hudState.selectedSubtitle,
            ),
        )
    }

    fun handleKeyEvent(keyEvent: KeyEvent): Boolean {
        val code = keyEvent.nativeKeyEvent.keyCode
        val swallowedCode = swallowKeyCodeUntilUp
        if (swallowedCode != null && code == swallowedCode) {
            when (keyEvent.type) {
                KeyEventType.KeyDown -> {
                    if (keyEvent.nativeKeyEvent.repeatCount > 0) {
                        return true
                    } else {
                        swallowKeyCodeUntilUp = null
                    }
                }

                KeyEventType.KeyUp -> {
                    swallowKeyCodeUntilUp = null
                    return true
                }

                else -> {
                    return false
                }
            }
        }

        if (keyEvent.type != KeyEventType.KeyDown) return false
        val hudVisible = hudState.showHud

        if (hudState.activePicker != null) {
            hudGeneration += 1
            return false
        }

        return when {
            code == AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == AndroidKeyEvent.KEYCODE_SPACE -> {
                togglePlayPause()
                true
            }

            code == AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> {
                seekBack()
                true
            }

            code == AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                seekForward()
                true
            }

            code == AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS && activePlan.previousEpisode != null -> {
                switchToPreviousEpisode()
                true
            }

            code == AndroidKeyEvent.KEYCODE_MEDIA_NEXT && activePlan.nextEpisode != null -> {
                switchToNextEpisode()
                true
            }

            !hudVisible && hudState.activeSegment == null && hudState.upNextState == null && isConfirmKeyCode(code) -> {
                togglePlayPause()
                swallowKeyCodeUntilUp = code
                true
            }

            !hudVisible && isDpadDirectionKeyCode(code) -> {
                if (hudState.upNextState != null && isHorizontalDpadKeyCode(code)) {
                    false
                } else {
                    bumpHud()
                    swallowKeyCodeUntilUp = code
                    true
                }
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
        if (hudState.showHud && hudState.activePicker == null && hudState.scrubPreviewMs == null) {
            hudState = hudState.copy(showHud = false)
        }
    }

    internal fun pauseIfPlaying() {
        val wasPausedForScrub = resumeAfterScrub
        resumeAfterScrub = false
        suppressNextUnpausedReport = false
        swallowKeyCodeUntilUp = null
        clearSpeedHoldBoost()
        clearScrubState()
        if (player.playWhenReady || player.isPlaying) {
            player.pause()
        }
        if (wasPausedForScrub && reportedStart && !closed) {
            report(currentPositionMs(), PlaybackEvent.PAUSED)
        }
    }

    internal fun attach(): () -> Unit {
        val playerListener =
            object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    val buffering = playbackState == Player.STATE_BUFFERING
                    val knownDuration =
                        if (playbackState == Player.STATE_READY && player.duration > 0L) {
                            player.duration
                        } else {
                            hudState.durationMs
                        }
                    hudState =
                        hudState.copy(
                            isBuffering = buffering,
                            durationMs = knownDuration,
                            playbackError = if (playbackState == Player.STATE_READY) null else hudState.playbackError,
                        )
                    when (playbackState) {
                        Player.STATE_READY -> {
                            if (!reportedStart) {
                                reportedStart = true
                                report(currentPositionMs(), PlaybackEvent.STARTED)
                            }
                            evaluateSegments()
                        }

                        Player.STATE_ENDED -> {
                            handlePlaybackEnded()
                        }

                        Player.STATE_IDLE,
                        Player.STATE_BUFFERING,
                        -> Unit
                    }
                }

                override fun onIsPlayingChanged(playing: Boolean) {
                    hudState = hudState.copy(isPlaying = playing)
                    notifyPlaybackActive(playing)
                    if (playing) {
                        reapplyDisplayRefreshRateIfActive()
                    }
                    if (!playing && !player.playWhenReady) {
                        clearSpeedHoldBoost()
                    }
                    if (hudState.scrubPreviewMs != null) return
                    if (
                        !playing &&
                        player.playWhenReady &&
                        (player.playbackState == Player.STATE_BUFFERING || player.playbackState == Player.STATE_ENDED)
                    ) {
                        suppressNextUnpausedReport = true
                        return
                    }
                    if (playing && suppressNextUnpausedReport) {
                        suppressNextUnpausedReport = false
                        evaluateSegments(playbackActive = true)
                        return
                    }
                    if (!playing) {
                        suppressNextUnpausedReport = false
                    }
                    if (reportedStart && !closed) {
                        val event = if (playing) PlaybackEvent.UNPAUSED else PlaybackEvent.PAUSED
                        report(currentPositionMs(), event)
                    }
                    if (!playing && !closed) {
                        bumpHud()
                    }
                    if (playing) {
                        evaluateSegments(playbackActive = true)
                    }
                }

                override fun onTracksChanged(tracks: Tracks) {
                    applyInitialTracksIfNeeded(tracks)
                }

                override fun onCues(cueGroup: CueGroup) {
                    if (C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes) {
                        subtitleCues.cues = emptyList()
                        return
                    }
                    subtitleCues.cues = cueGroup.cues
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        this@PlayerController.videoSize = videoSize
                        val ratio =
                            (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) /
                                videoSize.height.toFloat()
                        if (ratio.isFinite() && ratio > 0f) {
                            subtitleCues.videoAspectRatio = ratio
                        }
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    handlePlayerError(error)
                }
            }

        val analyticsListener =
            object : AnalyticsListener {
                override fun onVideoInputFormatChanged(
                    eventTime: AnalyticsListener.EventTime,
                    format: Format,
                    decoderReuseEvaluation: DecoderReuseEvaluation?,
                ) {
                    onVideoFrameRateChanged(format.frameRate)
                }

                override fun onVideoDecoderInitialized(
                    eventTime: AnalyticsListener.EventTime,
                    decoderName: String,
                    initializedTimestampMs: Long,
                    initializationDurationMs: Long,
                ) {
                    hudState =
                        hudState.copy(
                            telemetry = hudState.telemetry.copy(videoDecoderName = decoderName),
                        )
                }

                override fun onAudioDecoderInitialized(
                    eventTime: AnalyticsListener.EventTime,
                    decoderName: String,
                    initializedTimestampMs: Long,
                    initializationDurationMs: Long,
                ) {
                    hudState =
                        hudState.copy(
                            telemetry = hudState.telemetry.copy(audioDecoderName = decoderName),
                        )
                }

                override fun onVideoCodecError(
                    eventTime: AnalyticsListener.EventTime,
                    videoCodecError: Exception,
                ) {
                    Log.w(TAG, "Video codec error for ${activePlan.itemId}", videoCodecError)
                }

                override fun onAudioSinkError(
                    eventTime: AnalyticsListener.EventTime,
                    audioSinkError: Exception,
                ) {
                    Log.w(TAG, "Audio sink error for ${activePlan.itemId}", audioSinkError)
                }
            }

        player.addListener(playerListener)
        player.addAnalyticsListener(analyticsListener)
        if (!initialPlanLoaded) {
            loadPlanIntoPlayer(activePlan)
        } else {
            player.playerError?.let { handlePlayerError(it) }
        }
        return {
            val finalPos = currentPositionMs()
            try {
                displayRefreshRateController.restore()
            } finally {
                player.removeAnalyticsListener(analyticsListener)
                player.removeListener(playerListener)
                player.release()
                notifyPlaybackActive(false)
                if (!closed) {
                    closed = true
                    dispatch(
                        AppEvent.ClosePlayback(
                            plan = activePlan,
                            finalPositionMs = finalPos,
                            audioStreamIndex = hudState.selectedAudioIndex,
                            subtitleSelection = hudState.selectedSubtitle,
                        ),
                    )
                }
            }
        }
    }

    internal suspend fun runPlaybackLoop() {
        var ticksSinceReport = 0
        while (!closed) {
            delay(POLL_INTERVAL_MS)
            if (closed) break
            val current = currentPositionMs()
            val skipped = evaluateSegments(current)
            val positionAfterCheck = if (skipped) currentPositionMs() else current
            if (hudState.showHud || hudState.showStatsForNerds) {
                syncTimelineAndTelemetry(positionAfterCheck)
            }
            if (player.isPlaying) {
                ticksSinceReport += 1
                if (ticksSinceReport >= HEARTBEAT_POLL_TICKS) {
                    ticksSinceReport = 0
                    report(positionAfterCheck, PlaybackEvent.PROGRESS)
                }
            }
        }
    }

    internal fun handlePlayerError(error: PlaybackException) {
        if (closed) return
        resumeAfterScrub = false
        suppressNextUnpausedReport = false
        clearSpeedHoldBoost()
        clearScrubState()
        val fallbackToTranscode =
            activePlan.playMethod == PlayMethod.DIRECT_PLAY &&
                transcodeFallbackAttemptedForItem != activePlan.itemId &&
                shouldFallbackToTranscode(error)
        if (fallbackToTranscode) {
            Log.w(
                TAG,
                "Direct play failed (${error.errorCodeName}) for ${activePlan.itemId}; falling back to transcode",
                error,
            )
            transcodeFallbackAttemptedForItem = activePlan.itemId
        } else {
            Log.e(
                TAG,
                "Playback failed (${error.errorCodeName}) for ${activePlan.itemId} via ${activePlan.playMethod}",
                error,
            )
        }
        hudState =
            hudState.copy(
                isBuffering = fallbackToTranscode,
                playbackError = error.localizedMessage ?: error.errorCodeName,
                showHud = true,
                activeSegment = null,
                autoSkippedNotice = null,
                upNextState = null,
            )
        if (fallbackToTranscode) {
            reloadCurrent(
                maxBitrateBps = activePlan.maxBitrateBps,
                audioStreamIndex = hudState.selectedAudioIndex,
                subtitleSelection = hudState.selectedSubtitle,
                persistBitrate = false,
                forceSafeAudio = true,
                forceTranscode = true,
                positionOverrideMs = retryPositionMs(),
            )
        } else {
            displayRefreshRateController.restore()
        }
    }

    private fun loadPlanIntoPlayer(plan: PlaybackPlan) {
        initialPlanLoaded = true
        httpFactory.setDefaultRequestProperties(mapOf(AUTH_HEADER_NAME to plan.authHeader))
        val selectedSubTrack =
            when (val selection = plan.selectedSubtitle) {
                SubtitleSelection.Off -> null
                is SubtitleSelection.Track -> plan.subtitleTracks.firstOrNull { it.index == selection.index }
            }
        val disableText =
            selectedSubTrack == null ||
                selectedSubTrack.delivery == SubtitleDelivery.BURNED_IN
        player.trackSelectionParameters =
            player.trackSelectionParameters
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, disableText)
                .build()

        val subtitles =
            plan.subtitleTracks.mapNotNull { sub ->
                if (sub.delivery != SubtitleDelivery.EXTERNAL) return@mapNotNull null
                val url = sub.url ?: return@mapNotNull null
                val mimeType = sub.mimeType ?: return@mapNotNull null
                val label =
                    sub.title
                        ?: sub.language
                        ?: appContext.getString(R.string.player_subtitle_fallback, sub.index.toInt())
                val selectionFlags =
                    (if (sub.isDefault) C.SELECTION_FLAG_DEFAULT else 0) or
                        (if (sub.isForced) C.SELECTION_FLAG_FORCED else 0)
                MediaItem.SubtitleConfiguration
                    .Builder(url.toUri())
                    .setId("$EXTERNAL_SUBTITLE_ID_PREFIX${sub.index}")
                    .setMimeType(mimeType)
                    .setLanguage(sub.normalizedLanguage ?: sub.language)
                    .setLabel(label)
                    .setSelectionFlags(selectionFlags)
                    .build()
            }

        val itemBuilder =
            MediaItem
                .Builder()
                .setUri(plan.streamUrl)
                .setSubtitleConfigurations(subtitles)
        if (plan.isHls) {
            itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }

        player.setMediaItem(itemBuilder.build(), plan.resumePositionMs.toLong())
        applyEffectivePlaybackSpeed()
        player.playWhenReady = true
        player.prepare()
    }

    private fun applyEffectivePlaybackSpeed() {
        player.setPlaybackSpeed(effectivePlaybackSpeed().multiplier)
    }

    private fun clearSpeedHoldBoost() {
        if (isSpeedBoostActive) {
            isSpeedBoostActive = false
            applyEffectivePlaybackSpeed()
        }
    }

    internal fun applyInitialTracksIfNeeded(tracks: Tracks) {
        if (appliedInitialTracksForSession == activePlan.playSessionId) return
        if (tracks.groups.isEmpty()) return

        when (activePlan.playMethod) {
            PlayMethod.DIRECT_PLAY -> {
                appliedInitialTracksForSession = activePlan.playSessionId
                val audioCandidates = collectTrackCandidates(tracks, C.TRACK_TYPE_AUDIO)
                val initialAudio = hudState.selectedAudioIndex
                val selectedAudioTrack =
                    initialAudio?.let { idx ->
                        activePlan.audioTracks.firstOrNull { it.index == idx }
                    }
                if (audioCandidates.isNotEmpty() && audioCandidates.none { it.isSupported }) {
                    val fallbackKey = "${activePlan.itemId}:${initialAudio ?: "any"}"
                    if (safeAudioFallbackAttemptedForKey != fallbackKey) {
                        safeAudioFallbackAttemptedForKey = fallbackKey
                        reloadCurrent(
                            maxBitrateBps = activePlan.maxBitrateBps,
                            audioStreamIndex = initialAudio,
                            subtitleSelection = hudState.selectedSubtitle,
                            persistBitrate = false,
                            forceSafeAudio = true,
                            forceTranscode = selectedAudioTrack?.codecKind.isSafeFallbackCodec(),
                            positionOverrideMs = retryPositionMs(),
                        )
                        return
                    }
                } else if (
                    selectedAudioTrack != null &&
                    !applyAudioTrack(tracks, selectedAudioTrack) &&
                    audioCandidates.isNotEmpty()
                ) {
                    val fallbackKey = "${activePlan.itemId}:${selectedAudioTrack.index}"
                    if (safeAudioFallbackAttemptedForKey != fallbackKey) {
                        safeAudioFallbackAttemptedForKey = fallbackKey
                        reloadCurrent(
                            maxBitrateBps = activePlan.maxBitrateBps,
                            audioStreamIndex = selectedAudioTrack.index,
                            subtitleSelection = hudState.selectedSubtitle,
                            persistBitrate = false,
                            forceSafeAudio = true,
                            forceTranscode = selectedAudioTrack.codecKind.isSafeFallbackCodec(),
                            positionOverrideMs = retryPositionMs(),
                        )
                        return
                    }
                }
                applyInitialSubtitleSelection(tracks)
            }

            PlayMethod.TRANSCODE -> {
                val selectedSub = hudState.selectedSubtitle
                if (selectedSub is SubtitleSelection.Track) {
                    val subTrack = activePlan.subtitleTracks.firstOrNull { it.index == selectedSub.index }
                    if (subTrack != null && subTrack.delivery != SubtitleDelivery.BURNED_IN) {
                        val hasMatchingCandidate =
                            findMatchingSubtitleCandidate(
                                tracks = tracks,
                                planTracks = activePlan.subtitleTracks,
                                target = subTrack,
                            ) != null
                        val externalArrivedOrUnrenderable =
                            subTrack.delivery == SubtitleDelivery.EXTERNAL && (
                                !subTrack.directPlaySupported ||
                                    subTrack.url == null ||
                                    subTrack.mimeType == null ||
                                    hasTrackWithId(
                                        tracks = tracks,
                                        trackType = C.TRACK_TYPE_TEXT,
                                        id = "$EXTERNAL_SUBTITLE_ID_PREFIX${subTrack.index}",
                                    )
                            )
                        if (!hasMatchingCandidate && !externalArrivedOrUnrenderable) {
                            return
                        }
                    }
                }
                appliedInitialTracksForSession = activePlan.playSessionId
                applyInitialSubtitleSelection(tracks)
            }
        }
    }

    private fun applyInitialSubtitleSelection(tracks: Tracks) {
        when (val selectedSub = hudState.selectedSubtitle) {
            SubtitleSelection.Off -> {
                disableTextTracks()
            }

            is SubtitleSelection.Track -> {
                val subTrack = activePlan.subtitleTracks.firstOrNull { it.index == selectedSub.index }
                if (subTrack == null) {
                    disableTextTracks()
                    hudState = hudState.copy(selectedSubtitle = SubtitleSelection.Off)
                    return
                }
                when (subTrack.delivery) {
                    SubtitleDelivery.BURNED_IN -> {
                        if (activePlan.playMethod == PlayMethod.DIRECT_PLAY && !subTrack.directPlaySupported) {
                            fallbackToBurnInSubtitle(selectedSub)
                        } else {
                            disableTextTracks()
                        }
                    }

                    SubtitleDelivery.EXTERNAL,
                    SubtitleDelivery.HLS,
                    SubtitleDelivery.EMBEDDED,
                    -> {
                        val canApplyDirectly =
                            (
                                activePlan.playMethod == PlayMethod.TRANSCODE &&
                                    subTrack.delivery == SubtitleDelivery.HLS
                            ) || subTrack.directPlaySupported
                        val applied = canApplyDirectly && applySubtitleTrack(tracks, subTrack)
                        if (!applied) {
                            fallbackToBurnInSubtitle(selectedSub)
                        }
                    }
                }
            }
        }
    }

    private fun fallbackToBurnInSubtitle(selection: SubtitleSelection.Track) {
        val fallbackKey = "${activePlan.itemId}:${selection.index}"
        if (subtitleFallbackAttemptedForKey != fallbackKey) {
            subtitleFallbackAttemptedForKey = fallbackKey
            reloadCurrent(
                maxBitrateBps = activePlan.maxBitrateBps,
                audioStreamIndex = hudState.selectedAudioIndex,
                subtitleSelection = selection,
                persistBitrate = false,
                forceBurnInSubtitles = true,
            )
        } else {
            disableTextTracks()
            hudState = hudState.copy(selectedSubtitle = SubtitleSelection.Off)
        }
    }

    private fun applyAudioTrack(
        tracks: Tracks,
        target: AudioTrack,
        requireUnselected: Boolean = false,
    ): Boolean {
        val match = findMatchingAudioCandidate(tracks, activePlan.audioTracks, target) ?: return false
        if (requireUnselected && match.isSelected) return false
        player.trackSelectionParameters =
            player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .setOverrideForType(TrackSelectionOverride(match.group.mediaTrackGroup, match.trackIndex))
                .build()
        return true
    }

    private fun applySubtitleTrack(
        tracks: Tracks,
        target: SubtitleTrack,
    ): Boolean {
        val match = findMatchingSubtitleCandidate(tracks, activePlan.subtitleTracks, target) ?: return false
        player.trackSelectionParameters =
            player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .addOverride(TrackSelectionOverride(match.group.mediaTrackGroup, match.trackIndex))
                .build()
        return true
    }

    private fun disableTextTracks() {
        subtitleCues.cues = emptyList()
        player.trackSelectionParameters =
            player.trackSelectionParameters
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
    }

    private fun reloadCurrent(
        maxBitrateBps: UInt?,
        audioStreamIndex: UInt?,
        subtitleSelection: SubtitleSelection?,
        persistBitrate: Boolean,
        mediaSourceId: String? = activePlan.mediaSourceId,
        forceSafeAudio: Boolean = false,
        forceBurnInSubtitles: Boolean = false,
        forceTranscode: Boolean = false,
        positionOverrideMs: Long? = null,
    ) {
        resumeAfterScrub = false
        suppressNextUnpausedReport = false
        clearScrubState()
        dispatch(
            AppEvent.ReloadPlayback(
                currentPlan = activePlan,
                positionMs = positionOverrideMs ?: currentPositionMs(),
                maxBitrateBps = maxBitrateBps,
                audioStreamIndex = audioStreamIndex,
                subtitleSelection = subtitleSelection,
                persistBitrate = persistBitrate,
                mediaSourceId = mediaSourceId,
                forceSafeAudio = forceSafeAudio,
                forceBurnInSubtitles = forceBurnInSubtitles,
                forceTranscode = forceTranscode,
                previousAudioStreamIndex = hudState.selectedAudioIndex,
                previousSubtitleSelection = hudState.selectedSubtitle,
            ),
        )
    }

    private fun switchEpisode(
        targetEpisodeId: String,
        positionMs: Long,
    ) {
        resumeAfterScrub = false
        suppressNextUnpausedReport = false
        clearScrubState()
        if (hudState.activePicker != null || hudState.upNextState != null) {
            hudState =
                hudState.copy(
                    activePicker = null,
                    upNextState = null,
                )
            hudGeneration += 1
        }
        dispatch(
            AppEvent.SwitchEpisode(
                currentPlan = activePlan,
                currentPositionMs = positionMs,
                targetEpisodeId = targetEpisodeId,
                audioStreamIndex = hudState.selectedAudioIndex,
                subtitleSelection = hudState.selectedSubtitle,
            ),
        )
    }

    private fun syncTimelineAndTelemetry(currentPosition: Long) {
        val knownDuration = effectiveDurationMs()
        val bufferedPos = player.bufferedPosition.coerceAtLeast(currentPosition)
        var nextState = hudState

        if (nextState.showHud) {
            if (
                nextState.positionMs != currentPosition ||
                nextState.bufferedPositionMs != bufferedPos ||
                nextState.durationMs != knownDuration
            ) {
                nextState =
                    nextState.copy(
                        positionMs = currentPosition,
                        bufferedPositionMs = bufferedPos,
                        durationMs = knownDuration,
                    )
            }
        }

        if (nextState.showStatsForNerds) {
            val bufferedAhead = (bufferedPos - currentPosition).coerceAtLeast(0L)
            val dropped = player.videoDecoderCounters?.droppedBufferCount ?: nextState.telemetry.droppedFrames
            if (
                nextState.telemetry.bufferedAheadMs != bufferedAhead ||
                nextState.telemetry.droppedFrames != dropped
            ) {
                nextState =
                    nextState.copy(
                        telemetry =
                            nextState.telemetry.copy(
                                bufferedAheadMs = bufferedAhead,
                                droppedFrames = dropped,
                            ),
                    )
            }
        }

        if (nextState != hudState) {
            hudState = nextState
        }
    }

    private fun clearScrubState() {
        isTouchScrubbing = false
        resetScrubStreak()
        if (hudState.scrubPreviewMs != null || hudState.scrubDeltaMs != 0L || hudState.scrubDirection != 0) {
            hudState =
                hudState.copy(
                    scrubPreviewMs = null,
                    scrubDeltaMs = 0L,
                    scrubDirection = 0,
                )
        }
    }

    private fun resetScrubStreak() {
        scrubStreakDirection = 0
        scrubStreakCount = 0
        scrubStreakStartMs = 0L
        lastScrubStepTimeMs = 0L
    }

    private fun setActiveSegmentIfChanged(segment: MediaSegment?) {
        if (hudState.activeSegment != segment) {
            hudState = hudState.copy(activeSegment = segment)
        }
    }

    private fun clearUpNextIfPresent() {
        if (hudState.upNextState != null) {
            hudState = hudState.copy(upNextState = null)
        }
    }

    private fun updatePlaybackUpNext(
        positionMs: Long,
        durationMs: Long,
    ): Boolean {
        val nextEpisode = activePlan.nextEpisode
        val isDismissed = dismissedUpNextForSession == activePlan.playSessionId
        val alreadyDispatched = autoAdvanceDispatchedForSession == activePlan.playSessionId
        val currentUpNext = hudState.upNextState
        val wasVisible = currentUpNext != null
        val remainingMs = (durationMs - positionMs).coerceAtLeast(0L)
        if (
            nextEpisode == null ||
            isDismissed ||
            alreadyDispatched ||
            (!wasVisible && remainingMs <= 0L) ||
            !shouldShowUpNextDuringPlayback(
                nextEpisode = nextEpisode,
                positionMs = positionMs,
                durationMs = durationMs,
                segments = activePlan.segments,
                handledSegmentIds = handledSegmentIds,
                isDismissed = isDismissed,
            )
        ) {
            if (wasVisible) {
                hudState = hudState.copy(upNextState = null)
            }
            return false
        }

        val remainingSeconds =
            if (autoPlayNextEpisode) {
                currentUpNext?.remainingSeconds ?: upNextInitialCountdownSeconds(remainingMs)
            } else {
                null
            }
        val nextState =
            UpNextState(
                episode = nextEpisode,
                remainingSeconds = remainingSeconds,
                isPlaybackEnded = false,
            )
        if (currentUpNext != nextState || hudState.autoSkippedNotice != null) {
            hudState =
                hudState.copy(
                    upNextState = nextState,
                    autoSkippedNotice = null,
                )
        }
        return true
    }

    private fun handlePlaybackEnded() {
        if (closed || isReloading) return
        resumeAfterScrub = false
        clearSpeedHoldBoost()
        clearScrubState()
        val next = activePlan.nextEpisode
        if (next == null || dismissedUpNextForSession == activePlan.playSessionId) {
            finish()
            return
        }
        if (autoAdvanceDispatchedForSession == activePlan.playSessionId) {
            return
        }
        val currentUpNext = hudState.upNextState
        val endedRemainingSeconds: Int? =
            if (autoPlayNextEpisode) {
                val carried =
                    currentUpNext
                        ?.takeIf { !it.isPlaybackEnded }
                        ?.remainingSeconds
                        ?: UP_NEXT_ENDED_COUNTDOWN_SECONDS
                if (carried <= 0) {
                    advanceToNextEpisode(next, isPlaybackEnded = true)
                    return
                }
                carried
            } else {
                null
            }
        hudState =
            hudState.copy(
                showHud = false,
                activePicker = null,
                activeSegment = null,
                autoSkippedNotice = null,
                upNextState =
                    UpNextState(
                        episode = next,
                        remainingSeconds = endedRemainingSeconds,
                        isPlaybackEnded = true,
                    ),
            )
    }

    private fun advanceToNextEpisode(
        next: AdjacentEpisode,
        isPlaybackEnded: Boolean,
    ) {
        if (autoAdvanceDispatchedForSession == activePlan.playSessionId) return
        autoAdvanceDispatchedForSession = activePlan.playSessionId
        switchEpisode(next.id, upNextAdvancePositionMs(isPlaybackEnded))
    }

    private fun upNextAdvancePositionMs(isPlaybackEnded: Boolean): Long {
        if (isPlaybackEnded) return endedPositionMs()
        val pos = currentPositionMs()
        val duration = effectiveDurationMs()
        val outro = findEndOfEpisodeOutro(activePlan.segments, pos, duration, handledSegmentIds)
        return if (outro != null) {
            clampPosition(outro.endPositionMs.toLong(), duration).coerceAtLeast(pos)
        } else {
            pos
        }
    }

    private fun endedPositionMs(): Long = effectiveDurationMs().takeIf { it > 0L } ?: currentPositionMs()

    private fun performAutoSkip(segment: MediaSegment) {
        val target = clampPosition(segment.endPositionMs.toLong(), effectiveDurationMs())
        handledSegmentIds.add(segment.id)
        player.seekTo(target)
        report(target, PlaybackEvent.PROGRESS)
        autoSkippedNoticeGeneration += 1
        hudState =
            if (hudState.showHud) {
                hudState.copy(
                    positionMs = target,
                    bufferedPositionMs = player.bufferedPosition.coerceAtLeast(target),
                    activeSegment = null,
                    autoSkippedNotice = segment.kind,
                    upNextState = null,
                )
            } else {
                hudState.copy(
                    activeSegment = null,
                    autoSkippedNotice = segment.kind,
                    upNextState = null,
                )
            }
    }

    private fun isPlaybackActiveForAutoSkip(): Boolean = player.isPlaying

    private fun effectiveDurationMs(): Long = player.duration.takeIf { it > 0L } ?: hudState.durationMs

    private fun clampPosition(
        positionMs: Long,
        durationMs: Long,
    ): Long {
        val nonNegative = positionMs.coerceAtLeast(0L)
        return if (durationMs > 0L) nonNegative.coerceAtMost(durationMs) else nonNegative
    }

    private fun currentPositionMs(): Long = player.currentPosition.coerceAtLeast(0L)

    private fun retryPositionMs(): Long {
        val current = currentPositionMs()
        return if (!reportedStart && current == 0L && hudState.positionMs > 0L) {
            hudState.positionMs
        } else {
            current
        }
    }

    private fun reportCurrentTrackSelection() {
        if (closed) return
        val playing = player.playWhenReady || player.isPlaying
        report(currentPositionMs(), if (playing) PlaybackEvent.PROGRESS else PlaybackEvent.PAUSED)
    }

    private fun report(
        positionMs: Long,
        event: PlaybackEvent,
    ) {
        dispatch(
            AppEvent.ReportPlayback(
                plan = activePlan,
                positionMs = positionMs,
                audioStreamIndex = hudState.selectedAudioIndex,
                subtitleSelection = hudState.selectedSubtitle,
                event = event,
            ),
        )
    }
}

internal fun shouldFallbackToTranscode(error: PlaybackException): Boolean =
    when (error.errorCode) {
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED,
        -> true

        else -> false
    }

internal fun findActiveSegment(
    segments: List<MediaSegment>,
    positionMs: Long,
    handledSegmentIds: Set<String>,
    preferences: SegmentSkipPreferences,
): MediaSegment? {
    if (segments.isEmpty()) return null
    for (segment in segments) {
        if (segment.id in handledSegmentIds) continue
        if (preferences.modeFor(segment.kind) == SegmentSkipMode.OFF) continue
        val startMs = segment.startPositionMs.toLong()
        val endCutoffMs = segment.endPositionMs.toLong() - SEGMENT_END_MARGIN_MS
        if (positionMs in startMs until endCutoffMs) {
            return segment
        }
    }
    return null
}

internal fun isEndOfEpisodeOutro(
    segment: MediaSegment,
    durationMs: Long,
): Boolean {
    if (segment.kind != MediaSegmentKind.OUTRO || durationMs <= 0L) return false
    val endMs = segment.endPositionMs.toLong()
    return durationMs - endMs <= UP_NEXT_OUTRO_END_TOLERANCE_MS
}

internal fun findEndOfEpisodeOutro(
    segments: List<MediaSegment>,
    positionMs: Long,
    durationMs: Long,
    handledSegmentIds: Set<String>,
): MediaSegment? {
    if (segments.isEmpty() || durationMs <= 0L) return null
    for (segment in segments) {
        if (segment.id in handledSegmentIds) continue
        if (!isEndOfEpisodeOutro(segment, durationMs)) continue
        if (positionMs >= segment.startPositionMs.toLong()) {
            return segment
        }
    }
    return null
}

internal fun upNextFallbackWindowMs(durationMs: Long): Long =
    when {
        durationMs >= UP_NEXT_FALLBACK_LONG_DURATION_MS -> UP_NEXT_FALLBACK_LONG_WINDOW_MS
        durationMs >= UP_NEXT_FALLBACK_MEDIUM_DURATION_MS -> UP_NEXT_FALLBACK_MEDIUM_WINDOW_MS
        durationMs >= UP_NEXT_FALLBACK_STANDARD_DURATION_MS -> UP_NEXT_FALLBACK_STANDARD_WINDOW_MS
        else -> UP_NEXT_FALLBACK_SHORT_WINDOW_MS
    }

internal fun shouldShowUpNextDuringPlayback(
    nextEpisode: AdjacentEpisode?,
    positionMs: Long,
    durationMs: Long,
    segments: List<MediaSegment>,
    handledSegmentIds: Set<String>,
    isDismissed: Boolean,
): Boolean {
    if (nextEpisode == null || isDismissed || durationMs <= 0L) return false
    if (findEndOfEpisodeOutro(segments, positionMs, durationMs, handledSegmentIds) != null) {
        return true
    }
    if (durationMs < UP_NEXT_MIN_EPISODE_DURATION_MS) return false
    val remainingMs = (durationMs - positionMs).coerceAtLeast(0L)
    return remainingMs <= upNextFallbackWindowMs(durationMs)
}

internal fun upNextRemainingSeconds(remainingMs: Long): Int {
    val clamped = remainingMs.coerceAtLeast(1L)
    return ((clamped + MS_PER_SECOND - 1L) / MS_PER_SECOND).toInt().coerceAtLeast(1)
}

internal fun upNextInitialCountdownSeconds(remainingMs: Long): Int =
    upNextRemainingSeconds(remainingMs)
        .coerceIn(UP_NEXT_ENDED_COUNTDOWN_SECONDS, UP_NEXT_MAX_COUNTDOWN_SECONDS)

@Composable
internal fun rememberPlayerController(
    plan: PlaybackPlan,
    isReloading: Boolean,
    dispatch: (AppEvent) -> Unit,
    seekBackSeconds: Int = DEFAULT_SEEK_BACK_SECONDS,
    seekForwardSeconds: Int = DEFAULT_SEEK_FORWARD_SECONDS,
    segmentSkipPreferences: SegmentSkipPreferences = DEFAULT_SEGMENT_SKIP_PREFERENCES,
    autoPlayNextEpisode: Boolean = true,
    isTv: Boolean = false,
    matchFrameRateMode: MatchFrameRateMode = MatchFrameRateMode.OFF,
    onPlaybackActiveChanged: (Boolean) -> Unit = {},
    shouldSuppressAutoPauseOnStop: () -> Boolean = { false },
): PlayerController {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentDispatch = rememberUpdatedState(dispatch)
    val currentOnPlaybackActiveChanged = rememberUpdatedState(onPlaybackActiveChanged)
    val currentShouldSuppressAutoPauseOnStop = rememberUpdatedState(shouldSuppressAutoPauseOnStop)

    val controller =
        remember {
            PlayerController(
                context = context,
                initialPlan = plan,
                dispatch = { event -> currentDispatch.value(event) },
                seekBackSeconds = seekBackSeconds,
                seekForwardSeconds = seekForwardSeconds,
                segmentSkipPreferences = segmentSkipPreferences,
                autoPlayNextEpisode = autoPlayNextEpisode,
                isTv = isTv,
                matchFrameRateMode = matchFrameRateMode,
                onPlaybackActiveChanged = { playing -> currentOnPlaybackActiveChanged.value(playing) },
            )
        }

    LaunchedEffect(controller, seekBackSeconds, seekForwardSeconds) {
        controller.updateSeekIntervals(seekBackSeconds, seekForwardSeconds)
    }

    LaunchedEffect(controller, segmentSkipPreferences) {
        controller.updateSegmentSkipPreferences(segmentSkipPreferences)
    }

    LaunchedEffect(controller, autoPlayNextEpisode) {
        controller.updateAutoPlayNextEpisode(autoPlayNextEpisode)
    }

    LaunchedEffect(controller, matchFrameRateMode) {
        controller.updateMatchFrameRateMode(matchFrameRateMode)
    }

    LaunchedEffect(controller, plan) {
        controller.applyPlan(plan)
    }

    LaunchedEffect(controller, isReloading) {
        controller.setReloading(isReloading)
    }

    DisposableEffect(context) {
        val window = context.findActivity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    DisposableEffect(lifecycleOwner, controller) {
        controller.setLifecycleStarted(
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED),
        )
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        controller.setLifecycleStarted(true)
                    }

                    Lifecycle.Event.ON_RESUME -> {
                        controller.onLifecycleResume()
                    }

                    Lifecycle.Event.ON_STOP -> {
                        controller.onLifecycleStop(
                            suppressAutoPause = currentShouldSuppressAutoPauseOnStop.value(),
                        )
                    }

                    Lifecycle.Event.ON_CREATE,
                    Lifecycle.Event.ON_PAUSE,
                    Lifecycle.Event.ON_DESTROY,
                    Lifecycle.Event.ON_ANY,
                    -> Unit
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
        hudState.upNextState?.isPlaybackEnded,
        hudState.upNextState?.remainingSeconds,
        hudState.isPlaying,
        controller.isLifecycleStarted,
        isReloading,
    ) {
        val upNext = hudState.upNextState
        if (
            upNext != null &&
            upNext.remainingSeconds != null &&
            (upNext.isPlaybackEnded || hudState.isPlaying) &&
            controller.isLifecycleStarted &&
            !isReloading
        ) {
            delay(MS_PER_SECOND)
            controller.tickUpNextCountdown()
        }
    }

    LaunchedEffect(
        controller,
        hudState.autoSkippedNotice,
        controller.autoSkippedNoticeGeneration,
    ) {
        if (hudState.autoSkippedNotice != null) {
            val generation = controller.autoSkippedNoticeGeneration
            delay(AUTO_SKIP_NOTICE_MS)
            controller.clearAutoSkippedNotice(generation)
        }
    }

    LaunchedEffect(
        controller,
        hudState.scrubPreviewMs,
        controller.scrubGeneration,
        controller.isTouchScrubbing,
    ) {
        if (hudState.scrubPreviewMs != null && !controller.isTouchScrubbing) {
            delay(SCRUB_SETTLE_MS)
            controller.commitPendingScrub()
        }
    }

    LaunchedEffect(
        controller,
        hudState.showHud,
        hudState.isPlaying,
        controller.hudGeneration,
        hudState.playbackError,
        hudState.activePicker,
        hudState.scrubPreviewMs,
        isReloading,
    ) {
        if (
            hudState.showHud &&
            hudState.isPlaying &&
            hudState.playbackError == null &&
            hudState.activePicker == null &&
            hudState.scrubPreviewMs == null &&
            !isReloading
        ) {
            delay(HUD_AUTO_HIDE_MS)
            controller.hideHud()
        }
    }

    return controller
}

@OptIn(UnstableApi::class)
private fun buildExoPlayer(
    context: Context,
    httpFactory: DefaultHttpDataSource.Factory,
): ExoPlayer {
    val mediaSourceFactory =
        DefaultMediaSourceFactory(context)
            .setDataSourceFactory(httpFactory)

    val renderersFactory =
        DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)

    val trackSelector =
        DefaultTrackSelector(context).apply {
            parameters =
                buildUponParameters()
                    .setAllowInvalidateSelectionsOnRendererCapabilitiesChange(true)
                    .build()
        }

    val audioAttributes =
        AudioAttributes
            .Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

    return ExoPlayer
        .Builder(context)
        .setRenderersFactory(renderersFactory)
        .setTrackSelector(trackSelector)
        .setMediaSourceFactory(mediaSourceFactory)
        .setAudioAttributes(audioAttributes, true)
        .build()
}

internal fun findMatchingAudioCandidate(
    tracks: Tracks,
    planTracks: List<AudioTrack>,
    target: AudioTrack,
): TrackCandidate? {
    val candidates = collectTrackCandidates(tracks, C.TRACK_TYPE_AUDIO)
    if (candidates.isEmpty()) return null

    val targetOrdinal = planTracks.indexOfFirst { it.index == target.index }
    val targetLang = target.normalizedLanguage
    val targetTitle =
        target.title
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() }
    val targetCodec = target.codecKind
    val sameCount = candidates.size == planTracks.size

    var best: TrackCandidate? = null
    var bestScore = Int.MIN_VALUE

    for (candidate in candidates) {
        val format = candidate.format
        val formatLang = normalizeFormatLanguage(format.language)
        if (targetLang != null && formatLang != null && targetLang != formatLang) {
            continue
        }

        var score = 0

        if (targetLang != null && formatLang != null) {
            score += 4
        }

        val formatLabel =
            format.label
                ?.trim()
                ?.lowercase(Locale.ROOT)
                ?.takeIf { it.isNotEmpty() }
        if (targetTitle != null && formatLabel != null && (formatLabel == targetTitle || targetTitle.contains(formatLabel))) {
            score += 4
        }

        if (targetCodec != null) {
            when (audioCodecMatches(format, targetCodec)) {
                true -> score += 3
                false -> score -= 2
                null -> Unit
            }
        }

        if (target.channels != null && format.channelCount > 0) {
            score += if (format.channelCount == target.channels.toInt()) 2 else -1
        }

        if (sameCount && candidate.ordinal == targetOrdinal) {
            score += 3
        }

        if (score > bestScore) {
            bestScore = score
            best = candidate
        }
    }

    val matched =
        when {
            best != null && bestScore > 0 -> {
                best
            }

            sameCount && targetOrdinal in candidates.indices -> {
                val byOrdinal = candidates[targetOrdinal]
                val byOrdinalLang = normalizeFormatLanguage(byOrdinal.format.language)
                if (targetLang != null && byOrdinalLang != null && targetLang != byOrdinalLang) {
                    null
                } else {
                    byOrdinal
                }
            }

            else -> {
                null
            }
        }
    return matched?.takeIf { it.isSupported }
}

private fun findMatchingSubtitleCandidate(
    tracks: Tracks,
    planTracks: List<SubtitleTrack>,
    target: SubtitleTrack,
): TrackCandidate? {
    val candidates = collectTrackCandidates(tracks, C.TRACK_TYPE_TEXT).filter { it.isSupported }
    if (candidates.isEmpty()) return null

    if (target.delivery == SubtitleDelivery.EXTERNAL) {
        val expectedId = "$EXTERNAL_SUBTITLE_ID_PREFIX${target.index}"
        return candidates.firstOrNull { it.format.id == expectedId }
    }

    val embeddedCandidates =
        candidates
            .filter { candidate ->
                if (candidate.format.id?.startsWith(EXTERNAL_SUBTITLE_ID_PREFIX) == true) {
                    return@filter false
                }
                val mime = candidate.format.sampleMimeType?.lowercase(Locale.ROOT)
                if (target.codecKind != null && (mime == MimeTypes.APPLICATION_CEA608 || mime == MimeTypes.APPLICATION_CEA708)) {
                    return@filter false
                }
                true
            }.mapIndexed { idx, candidate -> candidate.copy(ordinal = idx) }
    if (embeddedCandidates.isEmpty()) return null

    val embeddedPlanTracks =
        planTracks.filter {
            it.delivery == SubtitleDelivery.HLS ||
                (it.delivery == SubtitleDelivery.EMBEDDED && it.directPlaySupported)
        }
    val targetOrdinal = embeddedPlanTracks.indexOfFirst { it.index == target.index }
    val targetLang = target.normalizedLanguage
    val targetTitle =
        target.title
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() }
    val targetCodec = target.codecKind
    val sameCount = embeddedCandidates.size == embeddedPlanTracks.size

    var best: TrackCandidate? = null
    var bestScore = Int.MIN_VALUE

    for (candidate in embeddedCandidates) {
        val format = candidate.format
        var score = 0

        val formatLang = normalizeFormatLanguage(format.language)
        if (targetLang != null && formatLang != null) {
            score += if (targetLang == formatLang) 4 else -3
        }

        val formatLabel =
            format.label
                ?.trim()
                ?.lowercase(Locale.ROOT)
                ?.takeIf { it.isNotEmpty() }
        if (targetTitle != null && formatLabel != null && (formatLabel == targetTitle || targetTitle.contains(formatLabel))) {
            score += 4
        }

        val formatForced = (format.selectionFlags and C.SELECTION_FLAG_FORCED) != 0
        if (formatForced == target.isForced) {
            score += 2
        } else {
            score -= 2
        }

        if (targetCodec != null) {
            when (subtitleCodecMatches(format, targetCodec)) {
                true -> score += 2
                false -> score -= 1
                null -> Unit
            }
        }

        if (sameCount && candidate.ordinal == targetOrdinal) {
            score += 3
        }

        if (score > bestScore) {
            bestScore = score
            best = candidate
        }
    }

    return when {
        best != null && bestScore > 0 -> best
        sameCount && targetOrdinal in embeddedCandidates.indices -> embeddedCandidates[targetOrdinal]
        target.delivery == SubtitleDelivery.HLS && embeddedCandidates.size == 1 -> embeddedCandidates[0]
        else -> null
    }
}

private fun hasTrackWithId(
    tracks: Tracks,
    trackType: Int,
    id: String,
): Boolean {
    for (group in tracks.groups) {
        if (group.type != trackType) continue
        for (i in 0 until group.length) {
            if (group.getTrackFormat(i).id == id) {
                return true
            }
        }
    }
    return false
}

private fun collectTrackCandidates(
    tracks: Tracks,
    trackType: Int,
): List<TrackCandidate> {
    val result = mutableListOf<TrackCandidate>()
    var ordinal = 0
    for (group in tracks.groups) {
        if (group.type != trackType) continue
        for (i in 0 until group.length) {
            result.add(
                TrackCandidate(
                    group = group,
                    trackIndex = i,
                    format = group.getTrackFormat(i),
                    ordinal = ordinal,
                    isSupported = group.isTrackSupported(i),
                    isSelected = group.isTrackSelected(i),
                ),
            )
            ordinal += 1
        }
    }
    return result
}

private fun AudioCodec?.isSafeFallbackCodec(): Boolean =
    when (this) {
        AudioCodec.AAC,
        AudioCodec.MP3,
        -> true

        AudioCodec.AC3,
        AudioCodec.EAC3,
        AudioCodec.OPUS,
        AudioCodec.FLAC,
        AudioCodec.VORBIS,
        AudioCodec.DTS,
        AudioCodec.TRUE_HD,
        null,
        -> false
    }

internal fun audioCodecMatches(
    format: Format,
    targetCodec: AudioCodec,
): Boolean? {
    val mime = format.sampleMimeType?.lowercase(Locale.ROOT) ?: return null
    return when (targetCodec) {
        AudioCodec.AAC -> mime == MimeTypes.AUDIO_AAC
        AudioCodec.MP3 -> mime == MimeTypes.AUDIO_MPEG
        AudioCodec.AC3 -> mime == MimeTypes.AUDIO_AC3
        AudioCodec.EAC3 -> mime == MimeTypes.AUDIO_E_AC3 || mime == MimeTypes.AUDIO_E_AC3_JOC
        AudioCodec.OPUS -> mime == MimeTypes.AUDIO_OPUS
        AudioCodec.FLAC -> mime == MimeTypes.AUDIO_FLAC
        AudioCodec.VORBIS -> mime == MimeTypes.AUDIO_VORBIS
        AudioCodec.DTS -> mime == MimeTypes.AUDIO_DTS || mime.startsWith("audio/vnd.dts")
        AudioCodec.TRUE_HD -> mime == MimeTypes.AUDIO_TRUEHD
    }
}

@OptIn(UnstableApi::class)
internal fun subtitleCodecMatches(
    format: Format,
    targetCodec: SubtitleCodec,
): Boolean? {
    val sampleMime = format.sampleMimeType?.lowercase(Locale.ROOT)
    val effectiveMime =
        if (sampleMime == MimeTypes.APPLICATION_MEDIA3_CUES) {
            format.codecs
                ?.trim()
                ?.lowercase(Locale.ROOT)
                ?.substringBefore(' ')
                ?.takeIf { it.isNotEmpty() }
        } else {
            sampleMime
        } ?: return null
    return when (targetCodec) {
        SubtitleCodec.SRT -> effectiveMime == MimeTypes.APPLICATION_SUBRIP
        SubtitleCodec.VTT -> effectiveMime == MimeTypes.TEXT_VTT || effectiveMime == MimeTypes.APPLICATION_MP4VTT
        SubtitleCodec.ASS -> effectiveMime == MimeTypes.TEXT_SSA
        SubtitleCodec.TTML -> effectiveMime == MimeTypes.APPLICATION_TTML
        SubtitleCodec.TX3G -> effectiveMime == MimeTypes.APPLICATION_TX3G
        SubtitleCodec.PGS -> effectiveMime == MimeTypes.APPLICATION_PGS
        SubtitleCodec.VOB_SUB -> effectiveMime == MimeTypes.APPLICATION_VOBSUB
    }
}

private fun MediaStreamInfo.aspectRatioOrNull(): Float? {
    val w = videoWidth?.toFloat() ?: return null
    val h = videoHeight?.toFloat() ?: return null
    return if (w > 0f && h > 0f) w / h else null
}

@OptIn(UnstableApi::class)
private fun MediaStreamInfo.toVideoSize(): VideoSize {
    val w = videoWidth?.toInt() ?: 0
    val h = videoHeight?.toInt() ?: 0
    return if (w > 0 && h > 0) VideoSize(w, h) else VideoSize.UNKNOWN
}

private val MEDIA3_MACROLANGUAGE_PREFIXES =
    setOf(
        "ak",
        "ar",
        "hbs",
        "ms",
        "no",
        "zh",
    )

private val ISO_639_2_FALLBACK_TO_1 =
    mapOf(
        "alb" to "sq",
        "arm" to "hy",
        "baq" to "eu",
        "bos" to "bs",
        "bur" to "my",
        "chi" to "zh",
        "cze" to "cs",
        "dut" to "nl",
        "fre" to "fr",
        "geo" to "ka",
        "ger" to "de",
        "gre" to "el",
        "hrv" to "hr",
        "ice" to "is",
        "in" to "id",
        "ind" to "id",
        "iw" to "he",
        "ji" to "yi",
        "mac" to "mk",
        "mao" to "mi",
        "may" to "ms",
        "mo" to "ro",
        "mol" to "ro",
        "nno" to "nn",
        "nob" to "nb",
        "per" to "fa",
        "rum" to "ro",
        "scc" to "sr",
        "scr" to "hr",
        "slo" to "sk",
        "srp" to "sr",
        "tib" to "bo",
        "twi" to "tw",
        "wel" to "cy",
    )

@OptIn(UnstableApi::class)
internal fun normalizeFormatLanguage(raw: String?): String? {
    val cleaned = raw?.trim()?.replace('_', '-')?.takeIf { it.isNotEmpty() } ?: return null
    val normalizedTag =
        Util
            .normalizeLanguageCode(cleaned)
            .trim()
            .lowercase(Locale.ROOT)
            .takeIf { it.isNotEmpty() }
            ?: return null
    val parts = normalizedTag.split('-')
    val code =
        if (
            parts.size >= 2 &&
            parts[0] in MEDIA3_MACROLANGUAGE_PREFIXES &&
            parts[1].length == 3 &&
            parts[1].all { it in 'a'..'z' }
        ) {
            parts[1]
        } else {
            parts[0]
        }
    if (code.isEmpty() || code == "und" || code == "unknown") return null
    return ISO_639_2_FALLBACK_TO_1[code] ?: code
}

private fun isConfirmKeyCode(keyCode: Int): Boolean =
    when (keyCode) {
        AndroidKeyEvent.KEYCODE_DPAD_CENTER,
        AndroidKeyEvent.KEYCODE_ENTER,
        AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
        AndroidKeyEvent.KEYCODE_BUTTON_A,
        -> true

        else -> false
    }

private fun isDpadDirectionKeyCode(keyCode: Int): Boolean =
    when (keyCode) {
        AndroidKeyEvent.KEYCODE_DPAD_LEFT,
        AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
        AndroidKeyEvent.KEYCODE_DPAD_UP,
        AndroidKeyEvent.KEYCODE_DPAD_DOWN,
        -> true

        else -> false
    }

private fun isHorizontalDpadKeyCode(keyCode: Int): Boolean =
    keyCode == AndroidKeyEvent.KEYCODE_DPAD_LEFT || keyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext?.findActivity()
        else -> null
    }
