@file:OptIn(UnstableApi::class)

package dev.butterfin.app.ui.player

import android.app.Activity
import android.app.ActivityManager
import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.media3.common.DeviceInfo
import androidx.media3.common.FlagSet
import androidx.media3.common.Format
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.BaseRenderer
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.extractor.text.CueDecoder
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.MediaSession
import dev.butterfin.app.MainActivity
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DEFAULT_SEGMENT_SKIP_PREFERENCES
import dev.butterfin.app.state.RemotePlaystateAction
import dev.butterfin.app.state.RemoteSubtitleSource
import dev.butterfin.app.state.audioCodecMimeTypes
import dev.butterfin.app.ui.shared.AUDIO_OFFSET_MAX_MS
import dev.butterfin.app.ui.shared.AUDIO_OFFSET_MIN_MS
import dev.butterfin.app.ui.shared.AUDIO_OFFSET_STEP_MS
import dev.butterfin.app.ui.shared.AppLocaleManager
import dev.butterfin.app.ui.shared.SUBTITLE_OFFSET_MAX_MS
import dev.butterfin.app.ui.shared.SUBTITLE_OFFSET_MIN_MS
import dev.butterfin.app.ui.shared.SUBTITLE_OFFSET_STEP_MS
import dev.butterfin.app.ui.shared.modeFor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.transformWhile
import uniffi.butterfin_core.AdjacentEpisode
import uniffi.butterfin_core.AudioCodec
import uniffi.butterfin_core.AudioNormalizationMode
import uniffi.butterfin_core.AudioTrack
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.ItemSubtitle
import uniffi.butterfin_core.MatchFrameRateMode
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaSegment
import uniffi.butterfin_core.MediaSegmentKind
import uniffi.butterfin_core.MediaStreamInfo
import uniffi.butterfin_core.MediaVersionOption
import uniffi.butterfin_core.PlaybackChapter
import uniffi.butterfin_core.PlaybackEvent
import uniffi.butterfin_core.PlaybackMode
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.PlaybackPreference
import uniffi.butterfin_core.SegmentSkipMode
import uniffi.butterfin_core.SegmentSkipPreferences
import uniffi.butterfin_core.SeriesSubtitlePreference
import uniffi.butterfin_core.SubtitleCodec
import uniffi.butterfin_core.SubtitleDelivery
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.SubtitleTrack
import java.io.FileNotFoundException
import java.lang.ref.WeakReference
import java.util.IdentityHashMap
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToLong
import android.view.KeyEvent as AndroidKeyEvent

private const val TAG = "PlayerController"
private const val AUTH_HEADER_NAME = "Authorization"
internal const val DEFAULT_SEEK_BACK_SECONDS = 10
internal const val DEFAULT_SEEK_FORWARD_SECONDS = 30
private const val MS_PER_SECOND = 1_000L
private const val US_PER_MS = 1_000L

internal const val MSG_SET_AUDIO_OFFSET = Renderer.MSG_CUSTOM_BASE + 1
internal const val MSG_SET_SUBTITLE_OFFSET = Renderer.MSG_CUSTOM_BASE + 2

private const val MSG_UPDATE_TEXT_OUTPUT = 1
private const val TEXT_CUE_RETENTION_WINDOW_US = 35_000_000L
private const val TEXT_CUE_EVICTION_INTERVAL_US = 2_000_000L
private const val TEXT_CUE_MAX_BUFFERED_PACKETS = 512
private const val TEXT_CUE_MAX_ENCODED_BYTES = 4 * 1024 * 1024
private const val BYTES_PER_MIB = 1024 * 1024
private const val CONSTRAINED_MEMORY_CLASS_MB = 192
private const val LOW_RAM_TARGET_BUFFER_BYTES = 24 * BYTES_PER_MIB
private const val CONSTRAINED_TARGET_BUFFER_BYTES = 32 * BYTES_PER_MIB
private const val STANDARD_TARGET_BUFFER_BYTES = 48 * BYTES_PER_MIB
private const val LOW_RAM_MIN_BUFFER_MS = 15_000
private const val LOW_RAM_MAX_BUFFER_MS = 25_000
private const val STANDARD_MIN_BUFFER_MS = 15_000
private const val STANDARD_MAX_BUFFER_MS = 30_000
private const val BUFFER_FOR_PLAYBACK_MS = 1_000
private const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 2_000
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
internal const val MEDIA_SESSION_ID = "butterfin-player"
private const val MEDIA_SESSION_ACTIVITY_REQUEST_CODE = 100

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

internal enum class SyncAdjusterKind {
    Audio,
    Subtitle,
}

internal val PlaybackMode.isOffline: Boolean
    get() =
        when (this) {
            PlaybackMode.OnlineDirectPlay, is PlaybackMode.OnlineTranscode -> false
            is PlaybackMode.OfflineOriginal, is PlaybackMode.OfflineTranscoded -> true
        }

internal val PlaybackMode.isHls: Boolean
    get() =
        when (this) {
            PlaybackMode.OnlineDirectPlay, is PlaybackMode.OfflineOriginal -> false
            is PlaybackMode.OnlineTranscode -> isHls
            is PlaybackMode.OfflineTranscoded -> true
        }

internal enum class SubtitlePlaybackMode {
    ClientSide,
    ServerBurnIn,
    Unsupported,
}

internal fun classifySubtitlePlaybackMode(
    mode: PlaybackMode,
    track: SubtitleTrack,
): SubtitlePlaybackMode =
    when (track.delivery) {
        SubtitleDelivery.BURNED_IN -> {
            when (mode) {
                is PlaybackMode.OnlineTranscode,
                is PlaybackMode.OfflineTranscoded,
                -> SubtitlePlaybackMode.ServerBurnIn

                PlaybackMode.OnlineDirectPlay,
                is PlaybackMode.OfflineOriginal,
                -> SubtitlePlaybackMode.Unsupported
            }
        }

        SubtitleDelivery.HLS -> {
            when (mode) {
                is PlaybackMode.OnlineTranscode -> {
                    SubtitlePlaybackMode.ClientSide
                }

                PlaybackMode.OnlineDirectPlay -> {
                    if (track.directPlaySupported) {
                        SubtitlePlaybackMode.ClientSide
                    } else {
                        SubtitlePlaybackMode.Unsupported
                    }
                }

                is PlaybackMode.OfflineOriginal,
                is PlaybackMode.OfflineTranscoded,
                -> {
                    SubtitlePlaybackMode.Unsupported
                }
            }
        }

        SubtitleDelivery.EXTERNAL -> {
            if (track.directPlaySupported && !track.url.isNullOrBlank() && !track.mimeType.isNullOrBlank()) {
                SubtitlePlaybackMode.ClientSide
            } else {
                SubtitlePlaybackMode.Unsupported
            }
        }

        SubtitleDelivery.EMBEDDED -> {
            when (mode) {
                PlaybackMode.OnlineDirectPlay,
                is PlaybackMode.OfflineOriginal,
                -> if (track.directPlaySupported) SubtitlePlaybackMode.ClientSide else SubtitlePlaybackMode.Unsupported

                is PlaybackMode.OnlineTranscode,
                is PlaybackMode.OfflineTranscoded,
                -> SubtitlePlaybackMode.Unsupported
            }
        }
    }

internal fun subtitlePlaybackModeFor(
    plan: PlaybackPlan,
    selection: SubtitleSelection,
): SubtitlePlaybackMode? =
    when (selection) {
        SubtitleSelection.Off -> {
            null
        }

        is SubtitleSelection.Track -> {
            plan.subtitleTracks
                .firstOrNull { it.index == selection.index }
                ?.let { classifySubtitlePlaybackMode(plan.mode, it) }
        }
    }

internal fun isOfflineBurnedInSubtitle(
    plan: PlaybackPlan,
    selection: SubtitleSelection,
): Boolean =
    plan.mode is PlaybackMode.OfflineTranscoded &&
        subtitlePlaybackModeFor(plan, selection) == SubtitlePlaybackMode.ServerBurnIn

internal fun isAdjustableSubtitleSelection(
    plan: PlaybackPlan,
    selection: SubtitleSelection,
): Boolean =
    when (selection) {
        SubtitleSelection.Off -> {
            false
        }

        is SubtitleSelection.Track -> {
            val track = plan.subtitleTracks.firstOrNull { it.index == selection.index }
            track != null &&
                classifySubtitlePlaybackMode(plan.mode, track) == SubtitlePlaybackMode.ClientSide
        }
    }

internal data class PlaybackLoadTag(
    val playSessionId: String,
    val sequence: Long,
)

internal sealed interface SubtitleReconcileAction {
    data object WaitForTracks : SubtitleReconcileAction

    data object AlreadyBound : SubtitleReconcileAction

    data object DisableTextTracks : SubtitleReconcileAction

    data class BindTextTrack(
        val candidate: TrackCandidate,
    ) : SubtitleReconcileAction

    data class ReloadForBurnIn(
        val selection: SubtitleSelection.Track,
    ) : SubtitleReconcileAction

    data object ClearToOff : SubtitleReconcileAction
}

internal fun reconcileSubtitleSelection(
    desiredSelection: SubtitleSelection,
    mode: PlaybackMode,
    planTracks: List<SubtitleTrack>,
    tracks: Tracks,
    textTracksDisabled: Boolean,
    isMediaReady: Boolean,
    burnInAttemptedForTrack: Boolean,
): SubtitleReconcileAction =
    when (desiredSelection) {
        SubtitleSelection.Off -> {
            if (textTracksDisabled) {
                SubtitleReconcileAction.AlreadyBound
            } else {
                SubtitleReconcileAction.DisableTextTracks
            }
        }

        is SubtitleSelection.Track -> {
            val track = planTracks.firstOrNull { it.index == desiredSelection.index }
            if (track == null) {
                SubtitleReconcileAction.ClearToOff
            } else {
                when (classifySubtitlePlaybackMode(mode, track)) {
                    SubtitlePlaybackMode.ServerBurnIn -> {
                        if (textTracksDisabled) {
                            SubtitleReconcileAction.AlreadyBound
                        } else {
                            SubtitleReconcileAction.DisableTextTracks
                        }
                    }

                    SubtitlePlaybackMode.Unsupported -> {
                        if (mode.isOffline || burnInAttemptedForTrack) {
                            SubtitleReconcileAction.ClearToOff
                        } else {
                            SubtitleReconcileAction.ReloadForBurnIn(desiredSelection)
                        }
                    }

                    SubtitlePlaybackMode.ClientSide -> {
                        val candidate =
                            findMatchingSubtitleCandidate(
                                tracks = tracks,
                                mode = mode,
                                planTracks = planTracks,
                                target = track,
                            )
                        if (candidate != null) {
                            if (!textTracksDisabled && candidate.isSelected) {
                                SubtitleReconcileAction.AlreadyBound
                            } else {
                                SubtitleReconcileAction.BindTextTrack(candidate)
                            }
                        } else {
                            val shouldWait =
                                shouldWaitForClientSideSubtitle(
                                    track = track,
                                    tracks = tracks,
                                    isMediaReady = isMediaReady,
                                )
                            when {
                                shouldWait -> SubtitleReconcileAction.WaitForTracks
                                mode.isOffline || burnInAttemptedForTrack -> SubtitleReconcileAction.ClearToOff
                                else -> SubtitleReconcileAction.ReloadForBurnIn(desiredSelection)
                            }
                        }
                    }
                }
            }
        }
    }

private fun shouldWaitForClientSideSubtitle(
    track: SubtitleTrack,
    tracks: Tracks,
    isMediaReady: Boolean,
): Boolean {
    if (tracks.groups.isEmpty()) return true
    return when (track.delivery) {
        SubtitleDelivery.EXTERNAL -> {
            val expectedId = "$EXTERNAL_SUBTITLE_ID_PREFIX${track.index}"
            !isMediaReady && !hasTrackWithId(tracks, C.TRACK_TYPE_TEXT, expectedId)
        }

        SubtitleDelivery.HLS,
        SubtitleDelivery.EMBEDDED,
        -> {
            !isMediaReady
        }

        SubtitleDelivery.BURNED_IN -> {
            false
        }
    }
}

internal fun computeOffsetRenderPositionUs(
    positionUs: Long,
    audioOffsetMs: Int,
    subtitleOffsetMs: Int,
    isTextRenderer: Boolean,
): Long {
    val audioOffsetUs = audioOffsetMs.toLong() * US_PER_MS
    val subtitleOffsetUs = if (isTextRenderer) subtitleOffsetMs.toLong() * US_PER_MS else 0L
    return (positionUs + audioOffsetUs - subtitleOffsetUs).coerceAtLeast(0L)
}

@OptIn(UnstableApi::class)
internal class OffsetForwardingRenderer(
    delegate: Renderer,
) : ForwardingRenderer(delegate) {
    private var audioOffsetMs: Int = 0

    override fun handleMessage(
        messageType: Int,
        message: Any?,
    ) {
        if (messageType == MSG_SET_AUDIO_OFFSET) {
            audioOffsetMs = (message as? Int) ?: return
        } else {
            super.handleMessage(messageType, message)
        }
    }

    override fun render(
        positionUs: Long,
        elapsedRealtimeUs: Long,
    ) {
        super.render(
            computeOffsetRenderPositionUs(
                positionUs = positionUs,
                audioOffsetMs = audioOffsetMs,
                subtitleOffsetMs = 0,
                isTextRenderer = false,
            ),
            elapsedRealtimeUs,
        )
    }

    override fun getDurationToProgressUs(
        positionUs: Long,
        elapsedRealtimeUs: Long,
    ): Long =
        super.getDurationToProgressUs(
            computeOffsetRenderPositionUs(
                positionUs = positionUs,
                audioOffsetMs = audioOffsetMs,
                subtitleOffsetMs = 0,
                isTextRenderer = false,
            ),
            elapsedRealtimeUs,
        )
}

@OptIn(UnstableApi::class)
internal class SyncOffsetTextRenderer(
    private val output: TextOutput,
    outputLooper: Looper?,
    private val maxBufferedPackets: Int = TEXT_CUE_MAX_BUFFERED_PACKETS,
    private val maxEncodedBytes: Int = TEXT_CUE_MAX_ENCODED_BYTES,
) : BaseRenderer(C.TRACK_TYPE_TEXT),
    Handler.Callback {
    private class BufferedCuePacket(
        val startTimeUs: Long,
        var encodedBytes: ByteArray?,
        var decoded: CuesWithTiming? = null,
        var decodedBitmapBytes: Int = 0,
        var hasDecodedTiming: Boolean = false,
        var explicitEndTimeUs: Long = C.TIME_UNSET,
        var nextHigherStartTimeUs: Long = C.TIME_UNSET,
        var effectiveEndTimeUs: Long = C.TIME_UNSET,
        var lastActiveEpoch: Long = 0L,
    )

    private val outputHandler: Handler? = outputLooper?.let { Util.createHandler(it, this) }
    private val cueDecoder = CueDecoder()
    private val inputBuffer = DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL)
    private val timelinePeriod = Timeline.Period()
    private val cueWindow = ArrayDeque<BufferedCuePacket>()
    private var cueReplacementBehavior: Int = Format.CUE_REPLACEMENT_BEHAVIOR_MERGE
    private var audioOffsetMs: Int = 0
    private var subtitleOffsetMs: Int = 0
    private var inputStreamEnded: Boolean = false
    private var lastPositionUs: Long = C.TIME_UNSET
    private var lastReadSampleTimeUs: Long = C.TIME_UNSET
    private var latestCueEndTimeUs: Long = C.TIME_UNSET
    private var totalEncodedBytes: Int = 0
    private var totalDecodedBitmapBytes: Int = 0
    private var resolvedValid: Boolean = false
    private var validWindowStartUs: Long = C.TIME_UNSET
    private var nextTransitionTimeUs: Long = C.TIME_UNSET
    private var nextEvictionPositionUs: Long = C.TIME_UNSET
    private var resolutionEpoch: Long = 0L
    private var lastEmittedCues: List<Cue> = emptyList()

    internal var cueResolutionCount: Int = 0
        private set

    internal var cueDecodeCount: Int = 0
        private set

    internal val bufferedPacketCount: Int
        get() = cueWindow.size

    internal val retainedDecodedBitmapBytes: Int
        get() = totalDecodedBitmapBytes

    internal val decodedPacketCount: Int
        get() {
            var count = 0
            for (index in 0 until cueWindow.size) {
                if (cueWindow[index].decoded != null) {
                    count += 1
                }
            }
            return count
        }

    override fun getName(): String = "SyncOffsetTextRenderer"

    override fun supportsFormat(format: Format): Int =
        when {
            format.sampleMimeType == MimeTypes.APPLICATION_MEDIA3_CUES -> {
                val formatSupport =
                    if (format.cryptoType == C.CRYPTO_TYPE_NONE) {
                        C.FORMAT_HANDLED
                    } else {
                        C.FORMAT_UNSUPPORTED_DRM
                    }
                RendererCapabilities.create(formatSupport)
            }

            MimeTypes.isText(format.sampleMimeType) -> {
                RendererCapabilities.create(C.FORMAT_UNSUPPORTED_SUBTYPE)
            }

            else -> {
                RendererCapabilities.create(C.FORMAT_UNSUPPORTED_TYPE)
            }
        }

    override fun onStreamChanged(
        formats: Array<Format>,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ) {
        updateCueReplacementBehavior(formats.firstOrNull())
        clearBufferedCueState()
        clearOutput()
    }

    override fun onPositionReset(
        positionUs: Long,
        joining: Boolean,
        sampleStreamIsResetToKeyFrame: Boolean,
    ) {
        clearBufferedCueState()
        lastPositionUs = positionUs
        clearOutput()
    }

    override fun onDisabled() {
        resetCueState()
    }

    override fun onReset() {
        resetCueState()
    }

    override fun handleMessage(
        messageType: Int,
        message: Any?,
    ) {
        when (messageType) {
            MSG_SET_AUDIO_OFFSET -> {
                val next = (message as? Int) ?: return
                if (audioOffsetMs != next) {
                    audioOffsetMs = next
                    resolvedValid = false
                    refreshOutputForLastPosition()
                }
            }

            MSG_SET_SUBTITLE_OFFSET -> {
                val next = (message as? Int) ?: return
                if (subtitleOffsetMs != next) {
                    subtitleOffsetMs = next
                    resolvedValid = false
                    refreshOutputForLastPosition()
                }
            }

            else -> {
                super.handleMessage(messageType, message)
            }
        }
    }

    override fun render(
        positionUs: Long,
        elapsedRealtimeUs: Long,
    ) {
        lastPositionUs = positionUs
        val shiftedPositionUs =
            computeOffsetRenderPositionUs(
                positionUs = positionUs,
                audioOffsetMs = audioOffsetMs,
                subtitleOffsetMs = subtitleOffsetMs,
                isTextRenderer = true,
            )
        val readTargetUs = maxOf(positionUs, shiftedPositionUs)
        if (
            !inputStreamEnded &&
            (lastReadSampleTimeUs == C.TIME_UNSET || lastReadSampleTimeUs <= readTargetUs)
        ) {
            readAvailableCues(positionUs, shiftedPositionUs)
        }
        val referenceUs = minOf(positionUs, shiftedPositionUs)
        if (
            cueWindow.isNotEmpty() &&
            (nextEvictionPositionUs == C.TIME_UNSET || referenceUs >= nextEvictionPositionUs)
        ) {
            evictExpiredCues(referenceUs)
        }
        if (
            !resolvedValid ||
            shiftedPositionUs < validWindowStartUs ||
            shiftedPositionUs >= nextTransitionTimeUs
        ) {
            emitCues(resolveActiveCues(shiftedPositionUs), shiftedPositionUs)
        }
    }

    override fun isReady(): Boolean = true

    override fun isEnded(): Boolean {
        if (!inputStreamEnded || !isCurrentStreamFinal || lastPositionUs == C.TIME_UNSET) {
            return false
        }
        val streamEndUs = resolveUnshiftedStreamEndUs()
        if (streamEndUs != C.TIME_UNSET && lastPositionUs >= streamEndUs) {
            return true
        }
        resolveTrailingCueEndTimeIfNeeded()
        return latestCueEndTimeUs == C.TIME_UNSET || lastPositionUs >= latestCueEndTimeUs
    }

    override fun handleMessage(msg: Message): Boolean =
        when (msg.what) {
            MSG_UPDATE_TEXT_OUTPUT -> {
                (msg.obj as? CueGroup)?.let(output::onCues)
                true
            }

            else -> {
                false
            }
        }

    private fun refreshOutputForLastPosition() {
        val positionUs = lastPositionUs
        if (positionUs == C.TIME_UNSET) return
        val shiftedPositionUs =
            computeOffsetRenderPositionUs(
                positionUs = positionUs,
                audioOffsetMs = audioOffsetMs,
                subtitleOffsetMs = subtitleOffsetMs,
                isTextRenderer = true,
            )
        readAvailableCues(positionUs, shiftedPositionUs)
        emitCues(resolveActiveCues(shiftedPositionUs), shiftedPositionUs)
    }

    private fun readAvailableCues(
        positionUs: Long,
        shiftedPositionUs: Long,
    ) {
        if (inputStreamEnded || state == Renderer.STATE_DISABLED || stream == null) return
        val readTargetUs = maxOf(positionUs, shiftedPositionUs)
        val referenceUs = minOf(positionUs, shiftedPositionUs)
        while (!inputStreamEnded) {
            if (lastReadSampleTimeUs != C.TIME_UNSET && lastReadSampleTimeUs > readTargetUs) {
                break
            }
            inputBuffer.clear()
            when (readSource(formatHolder, inputBuffer, 0)) {
                C.RESULT_FORMAT_READ -> {
                    updateCueReplacementBehavior(formatHolder.format)
                }

                C.RESULT_BUFFER_READ -> {
                    if (inputBuffer.isEndOfStream) {
                        inputStreamEnded = true
                        break
                    }
                    val sampleTimeUs = inputBuffer.timeUs
                    lastReadSampleTimeUs =
                        if (lastReadSampleTimeUs == C.TIME_UNSET) {
                            sampleTimeUs
                        } else {
                            maxOf(lastReadSampleTimeUs, sampleTimeUs)
                        }
                    bufferEncodedCue(inputBuffer, referenceUs)
                }

                else -> {
                    break
                }
            }
        }
    }

    private fun bufferEncodedCue(
        buffer: DecoderInputBuffer,
        referenceUs: Long,
    ) {
        buffer.flip()
        val data = buffer.data ?: return
        val remaining = data.remaining()
        val startTimeUs = buffer.timeUs
        if (remaining <= 0 || startTimeUs == C.TIME_UNSET) return
        val bytes = ByteArray(remaining)
        data.get(bytes)
        insertPacket(
            packet = BufferedCuePacket(startTimeUs = startTimeUs, encodedBytes = bytes),
            referenceUs = referenceUs,
        )
    }

    private fun insertPacket(
        packet: BufferedCuePacket,
        referenceUs: Long,
    ) {
        val packetSize = packet.encodedBytes?.size ?: 0
        if (cueWindow.isEmpty() || cueWindow.last().startTimeUs <= packet.startTimeUs) {
            if (cueWindow.isNotEmpty() && cueWindow.last().startTimeUs < packet.startTimeUs) {
                var index = cueWindow.lastIndex
                while (index >= 0 && cueWindow[index].nextHigherStartTimeUs == C.TIME_UNSET) {
                    val existing = cueWindow[index]
                    existing.nextHigherStartTimeUs = packet.startTimeUs
                    if (existing.hasDecodedTiming && existing.explicitEndTimeUs == C.TIME_UNSET) {
                        existing.effectiveEndTimeUs = packet.startTimeUs
                    }
                    index -= 1
                }
            }
            cueWindow.addLast(packet)
        } else {
            var insertIndex = cueWindow.size
            while (insertIndex > 0 && cueWindow[insertIndex - 1].startTimeUs > packet.startTimeUs) {
                insertIndex -= 1
            }
            var nextHigherUs = C.TIME_UNSET
            for (index in insertIndex until cueWindow.size) {
                if (cueWindow[index].startTimeUs > packet.startTimeUs) {
                    nextHigherUs = cueWindow[index].startTimeUs
                    break
                }
            }
            packet.nextHigherStartTimeUs = nextHigherUs
            for (index in insertIndex - 1 downTo 0) {
                val existing = cueWindow[index]
                if (existing.startTimeUs < packet.startTimeUs) {
                    if (
                        existing.nextHigherStartTimeUs == C.TIME_UNSET ||
                        existing.nextHigherStartTimeUs > packet.startTimeUs
                    ) {
                        existing.nextHigherStartTimeUs = packet.startTimeUs
                        if (existing.hasDecodedTiming && existing.explicitEndTimeUs == C.TIME_UNSET) {
                            existing.effectiveEndTimeUs = packet.startTimeUs
                        }
                    } else {
                        break
                    }
                }
            }
            cueWindow.add(insertIndex, packet)
        }
        totalEncodedBytes += packetSize
        if (latestCueEndTimeUs == C.TIME_UNSET || packet.startTimeUs > latestCueEndTimeUs) {
            latestCueEndTimeUs = packet.startTimeUs
        }
        resolvedValid = false
        nextEvictionPositionUs = C.TIME_UNSET
        enforceBufferLimits(referenceUs)
    }

    private fun enforceBufferLimits(referenceUs: Long) {
        while (
            cueWindow.size > maxBufferedPackets ||
            totalEncodedBytes > maxEncodedBytes
        ) {
            if (cueWindow.size <= 1) break
            val evictIndex = findEvictablePacketIndex(referenceUs)
            if (evictIndex < 0) break
            removePacketAt(evictIndex)
        }
    }

    private fun findEvictablePacketIndex(referenceUs: Long): Int {
        val hasResolved = resolutionEpoch > 0L
        var fallbackExpiredIndex = -1
        for (index in 0 until cueWindow.size) {
            val entry = cueWindow[index]
            if (entry.startTimeUs >= referenceUs) break
            val isProtectedActive = hasResolved && entry.lastActiveEpoch == resolutionEpoch
            if (cueReplacementBehavior == Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE) {
                val superseded =
                    entry.nextHigherStartTimeUs != C.TIME_UNSET &&
                        entry.nextHigherStartTimeUs <= referenceUs
                val explicitlyEnded =
                    entry.hasDecodedTiming &&
                        entry.explicitEndTimeUs != C.TIME_UNSET &&
                        entry.explicitEndTimeUs <= referenceUs
                if (superseded || explicitlyEnded) {
                    if (!isProtectedActive) {
                        return index
                    }
                    if (fallbackExpiredIndex < 0) {
                        fallbackExpiredIndex = index
                    }
                }
            } else {
                if (!entry.hasDecodedTiming) {
                    ensureDecoded(entry)
                    if (!isProtectedActive) {
                        releaseDecodedBitmap(entry)
                    }
                }
                val ended =
                    entry.hasDecodedTiming &&
                        entry.effectiveEndTimeUs != C.TIME_UNSET &&
                        entry.effectiveEndTimeUs <= referenceUs
                if (ended) {
                    if (!isProtectedActive) {
                        return index
                    }
                    if (fallbackExpiredIndex < 0) {
                        fallbackExpiredIndex = index
                    }
                }
            }
        }
        return fallbackExpiredIndex
    }

    private fun evictExpiredCues(referenceUs: Long) {
        val evictBeforeUs = referenceUs - TEXT_CUE_RETENTION_WINDOW_US
        var removedAny = false
        while (cueWindow.isNotEmpty()) {
            val head = cueWindow.first()
            val effectiveEndUs = resolveEvictionEndTimeUs(head, evictBeforeUs)
            if (effectiveEndUs != C.TIME_UNSET && effectiveEndUs < evictBeforeUs) {
                removePacketAt(0)
                removedAny = true
            } else {
                break
            }
        }
        if (cueWindow.size > 1 && cueWindow.first().startTimeUs < evictBeforeUs) {
            var index = 1
            while (index < cueWindow.size) {
                val entry = cueWindow[index]
                if (entry.startTimeUs >= evictBeforeUs) break
                val effectiveEndUs = resolveEvictionEndTimeUs(entry, evictBeforeUs)
                if (effectiveEndUs != C.TIME_UNSET && effectiveEndUs < evictBeforeUs) {
                    removePacketAt(index)
                    removedAny = true
                } else {
                    index += 1
                }
            }
        }
        val sizeBeforeCap = cueWindow.size
        enforceBufferLimits(referenceUs)
        if (cueWindow.size != sizeBeforeCap) {
            removedAny = true
        }
        if (removedAny) {
            resolvedValid = false
        }
        nextEvictionPositionUs =
            if (cueWindow.isEmpty()) {
                C.TIME_UNSET
            } else {
                val head = cueWindow.first()
                val headEndUs =
                    if (
                        cueReplacementBehavior == Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE &&
                        !head.hasDecodedTiming
                    ) {
                        head.nextHigherStartTimeUs
                    } else {
                        head.effectiveEndTimeUs
                    }
                val fallbackNextUs = referenceUs + TEXT_CUE_EVICTION_INTERVAL_US
                val headExpiryUs =
                    if (
                        headEndUs != C.TIME_UNSET &&
                        headEndUs < Long.MAX_VALUE - TEXT_CUE_RETENTION_WINDOW_US - 1L
                    ) {
                        maxOf(headEndUs + TEXT_CUE_RETENTION_WINDOW_US + 1L, referenceUs + 1L)
                    } else {
                        Long.MAX_VALUE
                    }
                minOf(headExpiryUs, fallbackNextUs)
            }
    }

    private fun resolveEvictionEndTimeUs(
        packet: BufferedCuePacket,
        evictBeforeUs: Long,
    ): Long {
        if (
            cueReplacementBehavior == Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE &&
            packet.nextHigherStartTimeUs != C.TIME_UNSET &&
            packet.nextHigherStartTimeUs < evictBeforeUs
        ) {
            return packet.nextHigherStartTimeUs
        }
        if (!packet.hasDecodedTiming) {
            if (packet.startTimeUs >= evictBeforeUs) {
                return C.TIME_UNSET
            }
            ensureDecoded(packet)
            releaseDecodedBitmap(packet)
        }
        return packet.effectiveEndTimeUs
    }

    private fun resolveActiveCues(shiftedPositionUs: Long): List<Cue> {
        cueResolutionCount += 1
        resolutionEpoch += 1L
        val currentEpoch = resolutionEpoch
        var activeBitmapBytes = 0
        var nextBoundaryUs = Long.MAX_VALUE
        val result: List<Cue>

        if (cueWindow.isEmpty()) {
            result = emptyList()
        } else if (cueReplacementBehavior == Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE) {
            var latestIndex = -1
            for (index in 0 until cueWindow.size) {
                val startUs = cueWindow[index].startTimeUs
                if (startUs <= shiftedPositionUs) {
                    latestIndex = index
                } else {
                    nextBoundaryUs = minOf(nextBoundaryUs, startUs)
                    break
                }
            }
            if (latestIndex < 0) {
                result = emptyList()
            } else {
                val entry = cueWindow[latestIndex]
                if (!entry.hasDecodedTiming) {
                    ensureDecoded(entry)
                }
                val endUs = entry.explicitEndTimeUs
                val isActive = endUs == C.TIME_UNSET || shiftedPositionUs < endUs
                if (isActive) {
                    val decoded = ensureDecoded(entry)
                    if (decoded != null) {
                        entry.lastActiveEpoch = currentEpoch
                        activeBitmapBytes += entry.decodedBitmapBytes
                        if (endUs != C.TIME_UNSET) {
                            nextBoundaryUs = minOf(nextBoundaryUs, endUs)
                        }
                        result = decoded.cues
                    } else {
                        result = emptyList()
                    }
                } else {
                    result = emptyList()
                }
            }
        } else {
            var active: MutableList<Cue>? = null
            var singleActiveCues: List<Cue>? = null
            for (index in 0 until cueWindow.size) {
                val entry = cueWindow[index]
                if (entry.startTimeUs > shiftedPositionUs) {
                    nextBoundaryUs = minOf(nextBoundaryUs, entry.startTimeUs)
                    break
                }
                if (!entry.hasDecodedTiming) {
                    ensureDecoded(entry)
                }
                val effectiveEndUs = entry.effectiveEndTimeUs
                val isActive = effectiveEndUs == C.TIME_UNSET || shiftedPositionUs < effectiveEndUs
                if (isActive) {
                    val decoded = ensureDecoded(entry)
                    if (effectiveEndUs != C.TIME_UNSET) {
                        nextBoundaryUs = minOf(nextBoundaryUs, effectiveEndUs)
                    }
                    if (decoded != null) {
                        entry.lastActiveEpoch = currentEpoch
                        activeBitmapBytes += entry.decodedBitmapBytes
                        if (decoded.cues.isNotEmpty()) {
                            if (active != null) {
                                active.addAll(decoded.cues)
                            } else if (singleActiveCues == null) {
                                singleActiveCues = decoded.cues
                            } else {
                                active = ArrayList<Cue>(singleActiveCues.size + decoded.cues.size)
                                active.addAll(singleActiveCues)
                                active.addAll(decoded.cues)
                            }
                        }
                    }
                }
            }
            result = active ?: singleActiveCues ?: emptyList()
        }

        if (totalDecodedBitmapBytes > activeBitmapBytes) {
            for (index in 0 until cueWindow.size) {
                val entry = cueWindow[index]
                if (entry.decodedBitmapBytes > 0 && entry.lastActiveEpoch != currentEpoch) {
                    releaseDecodedBitmap(entry)
                }
            }
        }

        validWindowStartUs = shiftedPositionUs
        nextTransitionTimeUs = nextBoundaryUs
        resolvedValid = true
        return result
    }

    private fun ensureDecoded(packet: BufferedCuePacket): CuesWithTiming? {
        packet.decoded?.let { return it }
        val bytes = packet.encodedBytes ?: return null
        cueDecodeCount += 1
        val decoded = cueDecoder.decode(packet.startTimeUs, bytes, 0, bytes.size)
        val bitmapBytes = estimateBitmapBytes(decoded.cues)
        packet.decoded = decoded
        packet.decodedBitmapBytes = bitmapBytes
        totalDecodedBitmapBytes += bitmapBytes
        if (!packet.hasDecodedTiming) {
            packet.hasDecodedTiming = true
            packet.explicitEndTimeUs = decoded.endTimeUs
            packet.effectiveEndTimeUs =
                if (decoded.endTimeUs != C.TIME_UNSET) {
                    decoded.endTimeUs
                } else {
                    packet.nextHigherStartTimeUs
                }
            val candidateEndUs =
                if (decoded.endTimeUs != C.TIME_UNSET) {
                    decoded.endTimeUs
                } else {
                    decoded.startTimeUs
                }
            if (latestCueEndTimeUs == C.TIME_UNSET || candidateEndUs > latestCueEndTimeUs) {
                latestCueEndTimeUs = candidateEndUs
            }
        }
        if (bitmapBytes == 0) {
            totalEncodedBytes -= bytes.size
            packet.encodedBytes = null
        }
        return decoded
    }

    private fun releaseDecodedBitmap(packet: BufferedCuePacket) {
        if (packet.decodedBitmapBytes <= 0) return
        totalDecodedBitmapBytes -= packet.decodedBitmapBytes
        packet.decodedBitmapBytes = 0
        packet.decoded = null
    }

    private fun removePacketAt(index: Int) {
        val removed = if (index == 0) cueWindow.removeFirst() else cueWindow.removeAt(index)
        removed.encodedBytes?.let { totalEncodedBytes -= it.size }
        if (removed.decodedBitmapBytes > 0) {
            totalDecodedBitmapBytes -= removed.decodedBitmapBytes
        }
        removed.encodedBytes = null
        removed.decoded = null
        removed.decodedBitmapBytes = 0
    }

    private fun estimateBitmapBytes(cues: List<Cue>): Int {
        var total = 0
        for (index in cues.indices) {
            val bitmap = cues[index].bitmap
            if (bitmap != null) {
                total += bitmap.allocationByteCount.coerceAtLeast(bitmap.byteCount)
            }
        }
        return total
    }

    private fun resolveTrailingCueEndTimeIfNeeded() {
        if (cueWindow.isEmpty()) return
        for (index in cueWindow.lastIndex downTo 0) {
            val packet = cueWindow[index]
            if (packet.hasDecodedTiming) continue
            if (latestCueEndTimeUs != C.TIME_UNSET && lastPositionUs < latestCueEndTimeUs) {
                return
            }
            ensureDecoded(packet)
            if (packet.lastActiveEpoch != resolutionEpoch) {
                releaseDecodedBitmap(packet)
            }
        }
    }

    private fun resolveUnshiftedStreamEndUs(): Long {
        val endPos = streamEndPositionUs
        if (endPos != C.TIME_UNSET) return endPos
        val currentTimeline = timeline
        val periodId = mediaPeriodId
        if (!currentTimeline.isEmpty && periodId != null) {
            val periodIndex = currentTimeline.getIndexOfPeriod(periodId.periodUid)
            if (periodIndex != C.INDEX_UNSET) {
                val periodDurationUs = currentTimeline.getPeriod(periodIndex, timelinePeriod).durationUs
                if (periodDurationUs != C.TIME_UNSET) {
                    return streamOffsetUs + periodDurationUs
                }
            }
        }
        return C.TIME_UNSET
    }

    private fun updateCueReplacementBehavior(format: Format?) {
        val behavior = format?.cueReplacementBehavior ?: return
        if (
            (
                behavior == Format.CUE_REPLACEMENT_BEHAVIOR_MERGE ||
                    behavior == Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE
            ) &&
            cueReplacementBehavior != behavior
        ) {
            cueReplacementBehavior = behavior
            resolvedValid = false
        }
    }

    private fun clearBufferedCueState() {
        cueWindow.clear()
        totalEncodedBytes = 0
        totalDecodedBitmapBytes = 0
        resolvedValid = false
        validWindowStartUs = C.TIME_UNSET
        nextTransitionTimeUs = C.TIME_UNSET
        nextEvictionPositionUs = C.TIME_UNSET
        inputStreamEnded = false
        lastReadSampleTimeUs = C.TIME_UNSET
        latestCueEndTimeUs = C.TIME_UNSET
    }

    private fun resetCueState() {
        clearBufferedCueState()
        lastPositionUs = C.TIME_UNSET
        clearOutput()
    }

    private fun emitCues(
        cues: List<Cue>,
        shiftedPositionUs: Long,
    ) {
        if (cues == lastEmittedCues) return
        val copy = if (cues.isEmpty()) emptyList() else ArrayList(cues)
        lastEmittedCues = copy
        val presentationTimeUs =
            if (shiftedPositionUs == C.TIME_UNSET) {
                0L
            } else {
                (shiftedPositionUs - streamOffsetUs).coerceAtLeast(0L)
            }
        val cueGroup =
            if (copy.isEmpty() && presentationTimeUs == 0L) {
                CueGroup.EMPTY_TIME_ZERO
            } else {
                CueGroup(copy, presentationTimeUs)
            }
        updateOutput(cueGroup)
    }

    private fun clearOutput() {
        outputHandler?.removeMessages(MSG_UPDATE_TEXT_OUTPUT)
        lastEmittedCues = emptyList()
        updateOutput(CueGroup.EMPTY_TIME_ZERO)
    }

    private fun updateOutput(cueGroup: CueGroup) {
        val handler = outputHandler
        if (handler != null) {
            handler.obtainMessage(MSG_UPDATE_TEXT_OUTPUT, cueGroup).sendToTarget()
        } else {
            output.onCues(cueGroup)
        }
    }
}

@Immutable
internal data class PlayerTelemetry(
    val videoDecoderName: String? = null,
    val audioDecoderName: String? = null,
    val directPlayFallbackReason: String? = null,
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
    val playWhenReady: Boolean = true,
    val isScrubbing: Boolean = false,
    val playbackError: String? = null,
    val showHud: Boolean = true,
    val showStatsForNerds: Boolean = false,
    val activePicker: PlayerPicker? = null,
    val activeSyncAdjuster: SyncAdjusterKind? = null,
    val audioOffsetMs: Int = 0,
    val subtitleOffsetMs: Int = 0,
    val selectedAudioIndex: UInt? = null,
    val selectedSubtitle: SubtitleSelection = SubtitleSelection.Off,
    val audioNormalizationMode: AudioNormalizationMode = AudioNormalizationMode.OFF,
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

@Stable
internal class PlayerTimelineHolder(
    initialPositionMs: Long = 0L,
    initialDurationMs: Long = 0L,
) {
    var positionMs: Long by mutableLongStateOf(initialPositionMs)
        internal set

    var bufferedPositionMs: Long by mutableLongStateOf(initialPositionMs)
        internal set

    var durationMs: Long by mutableLongStateOf(initialDurationMs)
        internal set

    var scrubPreviewMs: Long? by mutableStateOf(null)
        internal set

    var scrubDeltaMs: Long by mutableLongStateOf(0L)
        internal set

    var scrubDirection: Int by mutableIntStateOf(0)
        internal set

    var bufferedAheadMs: Long by mutableLongStateOf(0L)
        internal set

    var droppedFrames: Int by mutableIntStateOf(0)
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
    defaultAudioOffsetMs: Int = 0,
    audioNormalizationMode: AudioNormalizationMode = AudioNormalizationMode.OFF,
    private val localAudioDecoderMimeTypes: () -> Set<String>? = ::cachedLocalAudioDecoderMimeTypesOrNull,
    private val onPlaybackActiveChanged: (Boolean) -> Unit = {},
) {
    private val appContext: Context = context.applicationContext
    private val audioPipeline: AudioNormalizationPipeline =
        AudioNormalizationPipeline(
            resolveEffectiveAudioNormalizationMode(
                requested = audioNormalizationMode,
                plan = initialPlan,
                selectedAudioIndex = initialPlan.selectedAudioIndex,
                tracks = null,
            ),
        )
    private val httpFactory: DefaultHttpDataSource.Factory =
        DefaultHttpDataSource
            .Factory()
            .setDefaultRequestProperties(mapOf(AUTH_HEADER_NAME to initialPlan.authHeader))
            .setAllowCrossProtocolRedirects(true)

    val player: ExoPlayer = buildExoPlayer(appContext, httpFactory, audioPipeline)

    internal val sessionPlayer: MediaSessionForwardingPlayer =
        MediaSessionForwardingPlayer(
            player = player,
            hasNextEpisode = { activePlan.nextEpisode != null },
            hasPreviousEpisode = { activePlan.previousEpisode != null },
            seekBackIncrementMs = { seekBackMs },
            seekForwardIncrementMs = { seekForwardMs },
            onPrepare = ::prepareFromMediaSession,
            onPlay = ::playFromMediaSession,
            onPause = ::pauseFromMediaSession,
            onStop = ::finish,
            onSeekBack = ::seekBackFromMediaSession,
            onSeekForward = ::seekForwardFromMediaSession,
            onSeekTo = ::seekToFromMediaSession,
            onSeekToDefaultPosition = ::seekToDefaultPositionFromMediaSession,
            onSeekToNextEpisode = ::switchToNextEpisodeFromMediaSession,
            onSeekToPreviousEpisode = ::switchToPreviousEpisodeFromMediaSession,
        )

    internal var mediaSession: MediaSession? = null
        private set

    val subtitleCues: SubtitleCueHolder = SubtitleCueHolder()

    val timeline: PlayerTimelineHolder =
        PlayerTimelineHolder(
            initialPositionMs = initialPlan.resumePositionMs.toLong(),
            initialDurationMs = initialPlan.durationMs?.toLong() ?: 0L,
        )

    var activePlan: PlaybackPlan = initialPlan
        private set

    internal var defaultAudioOffsetMs: Int by mutableIntStateOf(
        defaultAudioOffsetMs.coerceIn(AUDIO_OFFSET_MIN_MS, AUDIO_OFFSET_MAX_MS),
    )
        private set

    var hudState: PlayerHudState by mutableStateOf(
        PlayerHudState(
            isPlaying = false,
            isBuffering = true,
            audioOffsetMs = defaultAudioOffsetMs.coerceIn(AUDIO_OFFSET_MIN_MS, AUDIO_OFFSET_MAX_MS),
            subtitleOffsetMs = 0,
            selectedAudioIndex = initialPlan.selectedAudioIndex,
            selectedSubtitle = initialPlan.selectedSubtitle,
            audioNormalizationMode = audioNormalizationMode,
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

    internal var pendingFallbackErrorMessage: String? by mutableStateOf(null)
        private set

    internal val effectiveAudioNormalizationMode: AudioNormalizationMode
        get() = audioPipeline.mode

    private var lastPlaybackError: PlaybackException? = null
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
    private var suppressAudioReconfigureReport: Boolean = false
    private var normalizationTriggeredSafeAudioForItem: String? = null
    private var nextLoadSequence: Long = 0L
    private var activeLoadTag: PlaybackLoadTag? = null
    private var appliedInitialAudioForLoadTag: PlaybackLoadTag? = null
    private var mediaReadyForLoadTag: PlaybackLoadTag? = null
    private var pendingTrackReloadForLoadTag: PlaybackLoadTag? = null
    private var pendingSubtitleReportAfterBind: Boolean = false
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
    private val playbackLoopMode = MutableStateFlow(PlaybackLoopMode.Active)

    private fun syncPlaybackLoopMode() {
        playbackLoopMode.value =
            resolvePlaybackLoopMode(
                closed = closed,
                isLifecycleStarted = isLifecycleStarted,
                isPlaying = hudState.isPlaying || player.isPlaying,
            )
    }

    private fun notifyPlaybackActive(isPlaying: Boolean) {
        if (lastReportedPlaybackActive != isPlaying) {
            lastReportedPlaybackActive = isPlaying
            onPlaybackActiveChanged(isPlaying)
        }
    }

    init {
        subtitleCues.videoAspectRatio = initialPlan.mediaInfo.aspectRatioOrNull()
        applyMatchFrameRateConfiguration()
        syncRendererOffsets()
    }

    fun applyPlan(plan: PlaybackPlan) {
        if (
            plan.playSessionId == activePlan.playSessionId &&
            plan.streamUrl == activePlan.streamUrl &&
            plan.itemId == activePlan.itemId &&
            plan.mediaSourceId == activePlan.mediaSourceId &&
            plan.subtitleTracks == activePlan.subtitleTracks &&
            plan.selectedSubtitle == activePlan.selectedSubtitle &&
            hudState.playbackError == null &&
            pendingFallbackErrorMessage == null &&
            player.playerError == null
        ) {
            return
        }
        val isSameItem = plan.itemId == activePlan.itemId
        val isSameMediaSource = isSameItem && plan.mediaSourceId == activePlan.mediaSourceId
        val preserveSubtitleReloadPlaybackState =
            pendingSubtitleDownloadReload &&
                isSameMediaSource &&
                hudState.playbackError == null &&
                player.playerError == null
        pendingSubtitleDownloadReload = false
        pendingPlaybackEndedWhileRemoteSearchOpen = false
        val targetPlayWhenReady =
            if (preserveSubtitleReloadPlaybackState) {
                player.playWhenReady
            } else {
                true
            }
        val livePositionMs = currentPositionMs()
        val rawTargetPositionMs =
            if (preserveSubtitleReloadPlaybackState && livePositionMs > 0L) {
                maxOf(plan.resumePositionMs.toLong(), livePositionMs)
            } else {
                plan.resumePositionMs.toLong()
            }
        val targetPositionMs =
            plan.durationMs
                ?.toLong()
                ?.takeIf { it > 0L }
                ?.let { rawTargetPositionMs.coerceAtMost(it) }
                ?: rawTargetPositionMs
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
        val nextAudioOffsetMs =
            if (isSameItem) {
                hudState.audioOffsetMs
            } else {
                defaultAudioOffsetMs
            }
        val nextSubtitleOffsetMs =
            if (
                isSameMediaSource &&
                plan.selectedSubtitle == hudState.selectedSubtitle &&
                isAdjustableSubtitleSelection(plan, plan.selectedSubtitle)
            ) {
                hudState.subtitleOffsetMs
            } else {
                0
            }
        if (!isSameMediaSource) {
            safeAudioFallbackAttemptedForKey = null
            subtitleFallbackAttemptedForKey = null
            transcodeFallbackAttemptedForItem = null
            normalizationTriggeredSafeAudioForItem = null
        } else if (plan.mode is PlaybackMode.OnlineDirectPlay) {
            normalizationTriggeredSafeAudioForItem = null
        }
        val preservedFallbackReason =
            if (isSameMediaSource && plan.mode is PlaybackMode.OnlineTranscode) {
                hudState.telemetry.directPlayFallbackReason
            } else {
                null
            }
        pendingFallbackErrorMessage = null
        lastPlaybackError = null
        lastVideoFrameRateHz = null
        if (!isSameItem && !isEpisodeSwitch) {
            displayRefreshRateController.restore()
        }
        activePlan = plan
        reportedStart = false
        resumeAfterScrub = false
        suppressNextUnpausedReport = false
        appliedInitialAudioForLoadTag = null
        mediaReadyForLoadTag = null
        pendingTrackReloadForLoadTag = null
        pendingSubtitleReportAfterBind = false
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
        timeline.positionMs = targetPositionMs
        timeline.bufferedPositionMs = targetPositionMs
        timeline.durationMs = plan.durationMs?.toLong() ?: 0L
        timeline.scrubPreviewMs = null
        timeline.scrubDeltaMs = 0L
        timeline.scrubDirection = 0
        timeline.bufferedAheadMs = 0L
        timeline.droppedFrames = 0
        hudState =
            hudState.copy(
                isPlaying = false,
                isBuffering = true,
                isScrubbing = false,
                playbackError = null,
                activePicker = null,
                activeSyncAdjuster = null,
                audioOffsetMs = nextAudioOffsetMs,
                subtitleOffsetMs = nextSubtitleOffsetMs,
                selectedAudioIndex = plan.selectedAudioIndex,
                selectedSubtitle = plan.selectedSubtitle,
                playbackSpeed = nextPlaybackSpeed,
                aspectMode = nextAspectMode,
                telemetry = PlayerTelemetry(directPlayFallbackReason = preservedFallbackReason),
                activeSegment = null,
                autoSkippedNotice = null,
                upNextState = null,
            )
        hudGeneration += 1
        syncPlaybackLoopMode()
        audioPipeline.setMode(
            resolveEffectiveAudioNormalizationMode(
                requested = hudState.audioNormalizationMode,
                plan = plan,
                selectedAudioIndex = plan.selectedAudioIndex,
                tracks = null,
            ),
        )
        loadPlanIntoPlayer(
            plan = plan,
            startPositionMs = targetPositionMs,
            playWhenReady = targetPlayWhenReady,
        )
    }

    fun togglePlayPause(showHud: Boolean = true) {
        if (pendingFallbackErrorMessage != null) return
        if (hudState.playbackError != null || player.playerError != null) {
            if (!isReloading) {
                retryPlayback()
            }
            return
        }
        if (timeline.scrubPreviewMs != null) {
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
            if (hudState.activeSyncAdjuster == null) {
                bumpHud()
            }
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
        if (activePlan.mode.isOffline) {
            val currentError = lastPlaybackError ?: player.playerError
            if (isMissingLocalFilePlaybackError(currentError)) {
                pendingFallbackErrorMessage =
                    hudState.playbackError ?: currentError?.localizedMessage ?: currentError?.errorCodeName
                hudState = hudState.copy(isBuffering = true, playbackError = null)
                dispatch(
                    AppEvent.PlayItem(
                        itemId = activePlan.itemId,
                        resume = retryPositionMs() > 0L || activePlan.resumePositionMs > 0uL,
                        mediaSourceId = activePlan.mediaSourceId,
                        preference = PlaybackPreference.FORCE_ONLINE,
                    ),
                )
                return
            }
            hudState = hudState.copy(isBuffering = true, playbackError = null)
            loadPlanIntoPlayer(
                plan = activePlan,
                startPositionMs = retryPositionMs(),
                playWhenReady = true,
            )
            return
        }
        val preferTranscode = activePlan.mode is PlaybackMode.OnlineTranscode
        reloadCurrent(
            maxBitrateBps = activePlan.maxBitrateBps,
            audioStreamIndex = hudState.selectedAudioIndex,
            subtitleSelection = hudState.selectedSubtitle,
            persistBitrate = false,
            forceSafeAudio = preferTranscode,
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

    fun setAudioNormalizationMode(mode: AudioNormalizationMode) {
        if (closed) return
        dispatch(AppEvent.SetAudioNormalizationMode(mode))
        applyAudioNormalizationMode(mode)
        bumpHud()
    }

    fun updateAudioNormalizationMode(mode: AudioNormalizationMode) {
        if (closed) return
        applyAudioNormalizationMode(mode)
    }

    private fun applyAudioNormalizationMode(mode: AudioNormalizationMode) {
        val previousRequested = hudState.audioNormalizationMode
        val previousEffective = audioPipeline.mode
        val effectiveMode =
            resolveEffectiveAudioNormalizationMode(
                requested = mode,
                plan = activePlan,
                selectedAudioIndex = hudState.selectedAudioIndex,
                tracks = player.currentTracks,
            )
        if (previousRequested == mode && previousEffective == effectiveMode) return
        hudState = hudState.copy(audioNormalizationMode = mode)
        audioPipeline.setMode(effectiveMode)
        val crossesOffBoundary =
            (previousEffective == AudioNormalizationMode.OFF) != (effectiveMode == AudioNormalizationMode.OFF)
        if (!crossesOffBoundary) return
        if (effectiveMode != AudioNormalizationMode.OFF && needsSafeAudioReloadForNormalization()) {
            notifyAudioFormatSupportChangedOnPlaybackLooper()
            normalizationTriggeredSafeAudioForItem = activePlan.itemId
            safeAudioFallbackAttemptedForKey = "${activePlan.itemId}:${hudState.selectedAudioIndex ?: "any"}"
            reloadCurrent(
                maxBitrateBps = activePlan.maxBitrateBps,
                audioStreamIndex = hudState.selectedAudioIndex,
                subtitleSelection = hudState.selectedSubtitle,
                persistBitrate = false,
                forceSafeAudio = true,
                positionOverrideMs = retryPositionMs(),
            )
            return
        }
        if (effectiveMode == AudioNormalizationMode.OFF) {
            val shouldRecover = shouldReloadForPassthroughRecovery()
            if (normalizationTriggeredSafeAudioForItem == activePlan.itemId) {
                normalizationTriggeredSafeAudioForItem = null
                safeAudioFallbackAttemptedForKey = null
            }
            if (shouldRecover) {
                notifyAudioFormatSupportChangedOnPlaybackLooper()
                safeAudioFallbackAttemptedForKey = null
                reloadCurrent(
                    maxBitrateBps = activePlan.maxBitrateBps,
                    audioStreamIndex = hudState.selectedAudioIndex,
                    subtitleSelection = hudState.selectedSubtitle,
                    persistBitrate = false,
                    forceSafeAudio = false,
                    positionOverrideMs = retryPositionMs(),
                )
                return
            }
        }
        if (!reconfigureAudioSinkAtCurrentPosition()) {
            notifyAudioFormatSupportChangedOnPlaybackLooper()
        }
    }

    private fun notifyAudioFormatSupportChangedOnPlaybackLooper() {
        val playbackLooper = player.playbackLooper
        if (Looper.myLooper() == playbackLooper) {
            audioPipeline.notifyFormatSupportChanged()
        } else {
            Handler(playbackLooper).post {
                if (!closed) {
                    audioPipeline.notifyFormatSupportChanged()
                }
            }
        }
    }

    private fun reconfigureAudioSinkAtCurrentPosition(): Boolean {
        if (
            isReloading ||
            player.playbackState == Player.STATE_IDLE ||
            player.playbackState == Player.STATE_ENDED ||
            player.playerError != null
        ) {
            return false
        }
        val positionMs = retryPositionMs()
        val shouldPlay = player.playWhenReady
        appliedInitialAudioForLoadTag = null
        mediaReadyForLoadTag = null
        suppressAudioReconfigureReport = true
        suppressNextUnpausedReport = shouldPlay
        try {
            player.stop()
            player.seekTo(positionMs)
            player.playWhenReady = shouldPlay
            player.prepare()
        } finally {
            suppressAudioReconfigureReport = false
        }
        return true
    }

    private fun activeAudioLacksLocalDecoder(
        plan: PlaybackPlan,
        selectedAudioIndex: UInt?,
        tracks: Tracks?,
    ): Boolean {
        val decoderMimes = localAudioDecoderMimeTypes() ?: return false
        if (decoderMimes.isEmpty()) return false
        val selectedTrackMime =
            tracks
                ?.let { collectTrackCandidates(it, C.TRACK_TYPE_AUDIO) }
                ?.firstOrNull { it.isSelected }
                ?.format
                ?.sampleMimeType
        if (selectedTrackMime != null) {
            return !hasLocalAudioDecoder(selectedTrackMime, decoderMimes)
        }
        val selectedCodec =
            selectedAudioIndex
                ?.let { idx -> plan.audioTracks.firstOrNull { it.index == idx } }
                ?.codecKind
                ?: plan.audioTracks.firstOrNull { it.isDefault }?.codecKind
                ?: plan.audioTracks.firstOrNull()?.codecKind
                ?: return false
        return audioCodecMimeTypes(selectedCodec).none { hasLocalAudioDecoder(it, decoderMimes) }
    }

    private fun resolveEffectiveAudioNormalizationMode(
        requested: AudioNormalizationMode,
        plan: PlaybackPlan,
        selectedAudioIndex: UInt?,
        tracks: Tracks?,
    ): AudioNormalizationMode =
        if (
            requested != AudioNormalizationMode.OFF &&
            plan.mode is PlaybackMode.OfflineOriginal &&
            activeAudioLacksLocalDecoder(plan, selectedAudioIndex, tracks)
        ) {
            AudioNormalizationMode.OFF
        } else {
            requested
        }

    private fun syncOfflineOriginalAudioNormalization(
        tracks: Tracks?,
        selectedAudioIndex: UInt? = hudState.selectedAudioIndex,
    ) {
        if (activePlan.mode !is PlaybackMode.OfflineOriginal) return
        val requested = hudState.audioNormalizationMode
        if (requested == AudioNormalizationMode.OFF) return
        val effective = resolveEffectiveAudioNormalizationMode(requested, activePlan, selectedAudioIndex, tracks)
        if (audioPipeline.mode != effective) {
            audioPipeline.setMode(effective)
            if (!reconfigureAudioSinkAtCurrentPosition()) {
                notifyAudioFormatSupportChangedOnPlaybackLooper()
            }
        }
    }

    private fun needsSafeAudioReloadForNormalization(): Boolean =
        activePlan.mode == PlaybackMode.OnlineDirectPlay &&
            activeAudioLacksLocalDecoder(activePlan, hudState.selectedAudioIndex, player.currentTracks)

    private fun shouldReloadForPassthroughRecovery(): Boolean {
        if (activePlan.mode !is PlaybackMode.OnlineTranscode) return false
        if (activePlan.maxBitrateBps != null) return false
        if (transcodeFallbackAttemptedForItem == activePlan.itemId) return false
        val hasBurnInSubtitle =
            (hudState.selectedSubtitle as? SubtitleSelection.Track)?.let { selection ->
                activePlan.subtitleTracks
                    .firstOrNull { it.index == selection.index }
                    ?.let { !it.directPlaySupported }
            } == true
        if (hasBurnInSubtitle) return false
        if (normalizationTriggeredSafeAudioForItem == activePlan.itemId) return true
        val decoderMimes = localAudioDecoderMimeTypes() ?: return false
        if (decoderMimes.isEmpty()) return false
        val selectedCodec =
            hudState.selectedAudioIndex
                ?.let { idx -> activePlan.audioTracks.firstOrNull { it.index == idx } }
                ?.codecKind
                ?: return false
        return audioCodecMimeTypes(selectedCodec).none { hasLocalAudioDecoder(it, decoderMimes) }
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
        syncPlaybackLoopMode()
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
        val nextBackMs = seekBackSeconds.coerceAtLeast(1) * MS_PER_SECOND
        val nextForwardMs = seekForwardSeconds.coerceAtLeast(1) * MS_PER_SECOND
        val backChanged = nextBackMs != seekBackMs
        val forwardChanged = nextForwardMs != seekForwardMs
        if (!backChanged && !forwardChanged) return
        seekBackMs = nextBackMs
        seekForwardMs = nextForwardMs
        sessionPlayer.notifySeekIncrementsChanged(
            seekBackMs = nextBackMs,
            seekForwardMs = nextForwardMs,
            backChanged = backChanged,
            forwardChanged = forwardChanged,
        )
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

    fun updateDefaultAudioOffsetMs(offsetMs: Int) {
        defaultAudioOffsetMs = offsetMs.coerceIn(AUDIO_OFFSET_MIN_MS, AUDIO_OFFSET_MAX_MS)
    }

    fun openSyncAdjuster(kind: SyncAdjusterKind) {
        if (closed) return
        if (
            kind == SyncAdjusterKind.Subtitle &&
            !isAdjustableSubtitleSelection(activePlan, hudState.selectedSubtitle)
        ) {
            return
        }
        swallowKeyCodeUntilUp = null
        clearSpeedHoldBoost()
        commitPendingScrub()
        hudState =
            hudState.copy(
                activeSyncAdjuster = kind,
                activePicker = null,
                showHud = false,
                activeSegment = null,
                upNextState = null,
            )
        hudGeneration += 1
    }

    fun closeSyncAdjuster() {
        if (hudState.activeSyncAdjuster != null) {
            hudState = hudState.copy(activeSyncAdjuster = null)
            hudGeneration += 1
            evaluateSegments()
        }
    }

    fun stepSyncOffset(deltaSteps: Int) {
        if (closed || deltaSteps == 0) return
        when (hudState.activeSyncAdjuster) {
            SyncAdjusterKind.Audio -> {
                val next =
                    (hudState.audioOffsetMs + deltaSteps * AUDIO_OFFSET_STEP_MS)
                        .coerceIn(AUDIO_OFFSET_MIN_MS, AUDIO_OFFSET_MAX_MS)
                if (next != hudState.audioOffsetMs) {
                    hudState = hudState.copy(audioOffsetMs = next)
                    dispatchAudioOffset(next)
                }
            }

            SyncAdjusterKind.Subtitle -> {
                val next =
                    (hudState.subtitleOffsetMs + deltaSteps * SUBTITLE_OFFSET_STEP_MS)
                        .coerceIn(SUBTITLE_OFFSET_MIN_MS, SUBTITLE_OFFSET_MAX_MS)
                if (next != hudState.subtitleOffsetMs) {
                    hudState = hudState.copy(subtitleOffsetMs = next)
                    dispatchSubtitleOffset(next)
                }
            }

            null -> Unit
        }
    }

    fun resetSyncOffset() {
        if (closed) return
        when (hudState.activeSyncAdjuster) {
            SyncAdjusterKind.Audio -> {
                if (hudState.audioOffsetMs != 0) {
                    hudState = hudState.copy(audioOffsetMs = 0)
                    dispatchAudioOffset(0)
                }
            }

            SyncAdjusterKind.Subtitle -> {
                if (hudState.subtitleOffsetMs != 0) {
                    hudState = hudState.copy(subtitleOffsetMs = 0)
                    dispatchSubtitleOffset(0)
                }
            }

            null -> Unit
        }
    }

    fun saveDefaultAudioOffset() {
        if (closed) return
        val current = hudState.audioOffsetMs.coerceIn(AUDIO_OFFSET_MIN_MS, AUDIO_OFFSET_MAX_MS)
        defaultAudioOffsetMs = current
        dispatch(AppEvent.SetAudioOffsetMs(current))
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

    internal fun setReloading(
        reloading: Boolean,
        reloadError: String? = null,
    ) {
        val wasReloading = isReloading
        if (wasReloading != reloading) {
            isReloading = reloading
            if (reloading) {
                if (remoteSubtitleSearchOpen && hudState.activePicker != null) {
                    hudState = hudState.copy(activePicker = null)
                }
                setActiveSegmentIfChanged(null)
                clearUpNextIfPresent()
                return
            }
        }
        if (!reloading && (wasReloading || reloadError != null)) {
            val pendingMessage = pendingFallbackErrorMessage
            if (pendingMessage != null) {
                pendingFallbackErrorMessage = null
                if (!closed) {
                    hudState =
                        hudState.copy(
                            isBuffering = false,
                            playbackError = reloadError ?: pendingMessage,
                            showHud = true,
                            activePicker = null,
                        )
                    displayRefreshRateController.restore()
                }
            } else if (wasReloading && (hudState.playbackError != null || player.playerError != null)) {
                displayRefreshRateController.restore()
            }
            if (wasReloading) {
                evaluateSegments()
            }
        }
    }

    internal fun setLifecycleStarted(started: Boolean) {
        isLifecycleStarted = started
        syncPlaybackLoopMode()
        if (started) {
            reapplyDisplayRefreshRateIfActive()
        } else {
            displayRefreshRateController.restore()
        }
    }

    internal fun tickUpNextCountdown() {
        if (closed || isReloading || !isLifecycleStarted || !autoPlayNextEpisode || remoteSubtitleSearchOpen) return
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
            timeline.positionMs = target
            timeline.bufferedPositionMs = player.bufferedPosition.coerceAtLeast(target)
            hudState = hudState.copy(activeSegment = null)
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
            remoteSubtitleSearchOpen ||
            hudState.playbackError != null ||
            timeline.scrubPreviewMs != null ||
            hudState.activePicker != null ||
            hudState.activeSyncAdjuster != null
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
        val existingPreview = timeline.scrubPreviewMs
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
        timeline.positionMs = currentPos
        timeline.durationMs = duration
        timeline.scrubPreviewMs = nextPreview
        timeline.scrubDeltaMs = nextPreview - scrubAnchorMs
        timeline.scrubDirection = stepDirection
        if (
            !hudState.isScrubbing ||
            !hudState.showHud ||
            hudState.activeSegment != null ||
            hudState.upNextState != null
        ) {
            hudState =
                hudState.copy(
                    isScrubbing = true,
                    showHud = true,
                    activeSegment = null,
                    upNextState = null,
                )
            hudGeneration += 1
        }
        scrubGeneration += 1
        if (pauseForScrub) {
            player.pause()
        }
    }

    fun beginTouchScrub(targetMs: Long) {
        clearSpeedHoldBoost()
        val currentPos = currentPositionMs()
        val duration = effectiveDurationMs()
        val enteringScrub = timeline.scrubPreviewMs == null
        val pauseForScrub = enteringScrub && (player.playWhenReady || player.isPlaying)
        if (enteringScrub) {
            resumeAfterScrub = pauseForScrub
            scrubAnchorMs = currentPos
        }
        resetScrubStreak()
        isTouchScrubbing = true
        val clamped = clampPosition(targetMs, duration)
        val referencePos = timeline.scrubPreviewMs ?: currentPos
        val direction = clamped.compareTo(referencePos)
        timeline.positionMs = currentPos
        timeline.durationMs = duration
        timeline.scrubPreviewMs = clamped
        timeline.scrubDeltaMs = clamped - scrubAnchorMs
        timeline.scrubDirection = direction
        if (
            !hudState.isScrubbing ||
            !hudState.showHud ||
            hudState.activeSegment != null ||
            hudState.upNextState != null
        ) {
            hudState =
                hudState.copy(
                    isScrubbing = true,
                    showHud = true,
                    activeSegment = null,
                    upNextState = null,
                )
        }
        hudGeneration += 1
        if (pauseForScrub) {
            player.pause()
        }
    }

    fun updateTouchScrub(targetMs: Long) {
        if (!isTouchScrubbing) return
        val duration = effectiveDurationMs()
        val clamped = clampPosition(targetMs, duration)
        val prev = timeline.scrubPreviewMs ?: timeline.positionMs
        val direction =
            when {
                clamped > prev -> 1
                clamped < prev -> -1
                else -> timeline.scrubDirection
            }
        timeline.durationMs = duration
        timeline.scrubPreviewMs = clamped
        timeline.scrubDeltaMs = clamped - scrubAnchorMs
        timeline.scrubDirection = direction
        if (!hudState.isScrubbing || !hudState.showHud) {
            hudState = hudState.copy(isScrubbing = true, showHud = true)
        }
    }

    fun onTimelineActivate() {
        if (!commitPendingScrub()) {
            togglePlayPause()
        }
    }

    fun commitPendingScrub(): Boolean {
        val target = timeline.scrubPreviewMs ?: return false
        val shouldResume = resumeAfterScrub
        resumeAfterScrub = false
        isTouchScrubbing = false
        resetScrubStreak()
        val clamped = clampPosition(target, effectiveDurationMs())
        timeline.positionMs = clamped
        timeline.scrubPreviewMs = null
        timeline.scrubDeltaMs = 0L
        timeline.scrubDirection = 0
        hudState =
            hudState.copy(
                isScrubbing = false,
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
        val wasScrubbing = timeline.scrubPreviewMs != null || resumeAfterScrub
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
        timeline.bufferedAheadMs = (player.bufferedPosition - current).coerceAtLeast(0L)
        timeline.droppedFrames = player.videoDecoderCounters?.droppedBufferCount ?: timeline.droppedFrames
        hudState = hudState.copy(showStatsForNerds = nextShow)
        bumpHud()
    }

    fun openPicker(picker: PlayerPicker) {
        if (picker == PlayerPicker.Quality && activePlan.mode.isOffline) return
        swallowKeyCodeUntilUp = null
        clearSpeedHoldBoost()
        commitPendingScrub()
        hudState =
            hudState.copy(
                activePicker = picker,
                activeSyncAdjuster = null,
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

    private var remoteSubtitleSearchOpen: Boolean = false
    private var pendingPlaybackEndedWhileRemoteSearchOpen: Boolean = false
    private var pendingSubtitleDownloadReload: Boolean = false

    fun setRemoteSubtitleSearchOpen(open: Boolean) {
        if (remoteSubtitleSearchOpen == open) return
        remoteSubtitleSearchOpen = open
        hudGeneration += 1
        if (open) {
            setActiveSegmentIfChanged(null)
            clearUpNextIfPresent()
        } else if (pendingPlaybackEndedWhileRemoteSearchOpen) {
            pendingPlaybackEndedWhileRemoteSearchOpen = false
            if (!closed && !isReloading && player.playbackState == Player.STATE_ENDED) {
                handlePlaybackEnded()
            } else {
                evaluateSegments()
            }
        } else {
            evaluateSegments()
        }
    }

    fun openRemoteSubtitleSearch() {
        if (activePlan.mode.isOffline) return
        swallowKeyCodeUntilUp = null
        clearSpeedHoldBoost()
        commitPendingScrub()
        hudGeneration += 1
        dispatch(
            AppEvent.OpenRemoteSubtitleSearch(
                itemId = activePlan.itemId,
                itemTitle = activePlan.title,
                source = RemoteSubtitleSource.Player,
            ),
        )
    }

    fun searchRemoteSubtitles(languageCode: String) {
        if (activePlan.mode.isOffline) return
        hudGeneration += 1
        dispatch(AppEvent.SearchRemoteSubtitles(languageCode))
    }

    fun downloadRemoteSubtitle(subtitleId: String) {
        if (activePlan.mode.isOffline) return
        hudGeneration += 1
        val preferTranscode =
            transcodeFallbackAttemptedForItem == activePlan.itemId ||
                activePlan.mode is PlaybackMode.OnlineTranscode
        val audioFallbackKey = "${activePlan.itemId}:${hudState.selectedAudioIndex ?: "any"}"
        val preferSafeAudio =
            safeAudioFallbackAttemptedForKey == audioFallbackKey ||
                preferTranscode
        pendingSubtitleDownloadReload = true
        dispatch(
            AppEvent.DownloadRemoteSubtitle(
                subtitleId = subtitleId,
                playerPositionMs = currentPositionMs(),
                playerAudioStreamIndex = hudState.selectedAudioIndex,
                playerSubtitleSelection = hudState.selectedSubtitle,
                forceTranscode = preferTranscode,
                forceSafeAudio = preferSafeAudio,
            ),
        )
    }

    fun dismissRemoteSubtitleSearch() {
        pendingSubtitleDownloadReload = false
        hudGeneration += 1
        dispatch(AppEvent.DismissRemoteSubtitleSearch)
    }

    fun selectBitrate(option: BitrateOption) {
        closePicker()
        if (activePlan.mode.isOffline) return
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
        if (activePlan.mode.isOffline) return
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
        if (closed || isReloading || track.index == hudState.selectedAudioIndex) return
        val audioLanguage = track.normalizedLanguage?.takeIf { it.isNotBlank() }
        when (activePlan.mode) {
            is PlaybackMode.OfflineTranscoded -> Unit

            PlaybackMode.OnlineDirectPlay,
            is PlaybackMode.OfflineOriginal,
            -> {
                if (activePlan.mode is PlaybackMode.OfflineOriginal) {
                    val nextEffective =
                        resolveEffectiveAudioNormalizationMode(
                            requested = hudState.audioNormalizationMode,
                            plan = activePlan,
                            selectedAudioIndex = track.index,
                            tracks = null,
                        )
                    if (nextEffective != audioPipeline.mode) {
                        audioPipeline.setMode(nextEffective)
                        appliedInitialAudioForLoadTag = null
                        pendingTrackReloadForLoadTag = null
                        hudState = hudState.copy(selectedAudioIndex = track.index)
                        audioLanguage?.let { persistManualSeriesTrackPreference(audioLanguage = it) }
                        bumpHud()
                        reportCurrentTrackSelection()
                        if (!reconfigureAudioSinkAtCurrentPosition()) {
                            notifyAudioFormatSupportChangedOnPlaybackLooper()
                        }
                        return
                    }
                }
                val requireDistinct = hudState.selectedAudioIndex != null
                if (applyAudioTrack(tracks, track, requireUnselected = requireDistinct)) {
                    appliedInitialAudioForLoadTag = activeLoadTag
                    pendingTrackReloadForLoadTag = null
                    hudState = hudState.copy(selectedAudioIndex = track.index)
                    audioLanguage?.let { persistManualSeriesTrackPreference(audioLanguage = it) }
                    bumpHud()
                    reportCurrentTrackSelection()
                } else if (!activePlan.mode.isOffline) {
                    audioLanguage?.let { persistManualSeriesTrackPreference(audioLanguage = it) }
                    safeAudioFallbackAttemptedForKey = "${activePlan.itemId}:${track.index}"
                    pendingTrackReloadForLoadTag = activeLoadTag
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

            is PlaybackMode.OnlineTranscode -> {
                audioLanguage?.let { persistManualSeriesTrackPreference(audioLanguage = it) }
                pendingTrackReloadForLoadTag = activeLoadTag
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
        selectSubtitleTrackWithTracks(
            selection = selection,
            tracks = player.currentTracks,
            isMediaReady = isActiveLoadMediaReady(),
        )
    }

    internal fun selectSubtitleTrackWithTracks(
        selection: SubtitleSelection,
        tracks: Tracks,
        isMediaReady: Boolean = isActiveLoadMediaReady(),
    ) {
        closePicker()
        if (closed || isReloading || selection == hudState.selectedSubtitle) return

        val currentMode = subtitlePlaybackModeFor(activePlan, hudState.selectedSubtitle)
        val targetTrack =
            when (selection) {
                SubtitleSelection.Off -> null
                is SubtitleSelection.Track -> activePlan.subtitleTracks.firstOrNull { it.index == selection.index } ?: return
            }
        val targetMode = targetTrack?.let { classifySubtitlePlaybackMode(activePlan.mode, it) }
        val seriesSubtitlePreference =
            when (selection) {
                SubtitleSelection.Off -> {
                    SeriesSubtitlePreference.Off
                }

                is SubtitleSelection.Track -> {
                    targetTrack?.normalizedLanguage?.takeIf { it.isNotBlank() }?.let { language ->
                        SeriesSubtitlePreference.Track(
                            language = language,
                            forced = targetTrack.isForced,
                        )
                    }
                }
            }

        if (
            currentMode == SubtitlePlaybackMode.ServerBurnIn ||
            targetMode == SubtitlePlaybackMode.ServerBurnIn ||
            targetMode == SubtitlePlaybackMode.Unsupported
        ) {
            if (activePlan.mode.isOffline) return
            seriesSubtitlePreference?.let { persistManualSeriesTrackPreference(subtitle = it) }
            val canRenegotiateEmbedded =
                targetTrack != null &&
                    activePlan.mode is PlaybackMode.OnlineTranscode &&
                    targetTrack.delivery == SubtitleDelivery.EMBEDDED &&
                    targetTrack.directPlaySupported
            val forceBurnIn = targetMode == SubtitlePlaybackMode.Unsupported && !canRenegotiateEmbedded
            if (forceBurnIn && selection is SubtitleSelection.Track) {
                subtitleFallbackAttemptedForKey = subtitleFallbackKey(activePlan, selection.index)
            }
            pendingTrackReloadForLoadTag = activeLoadTag
            pendingSubtitleReportAfterBind = false
            reloadCurrent(
                maxBitrateBps = activePlan.maxBitrateBps,
                audioStreamIndex = hudState.selectedAudioIndex,
                subtitleSelection = selection,
                persistBitrate = false,
                forceBurnInSubtitles = forceBurnIn,
            )
            return
        }

        when (selection) {
            SubtitleSelection.Off -> {
                seriesSubtitlePreference?.let { persistManualSeriesTrackPreference(subtitle = it) }
                pendingTrackReloadForLoadTag = null
                pendingSubtitleReportAfterBind = false
                if (isTextTrackTypeDisabled()) {
                    subtitleCues.cues = emptyList()
                } else {
                    disableTextTracks()
                }
                applyLocalSubtitleSelection(SubtitleSelection.Off, reportSelection = true)
            }

            is SubtitleSelection.Track -> {
                val track = targetTrack ?: return
                val candidate =
                    findMatchingSubtitleCandidate(
                        tracks = tracks,
                        mode = activePlan.mode,
                        planTracks = activePlan.subtitleTracks,
                        target = track,
                    )
                when {
                    candidate != null -> {
                        seriesSubtitlePreference?.let { persistManualSeriesTrackPreference(subtitle = it) }
                        pendingTrackReloadForLoadTag = null
                        pendingSubtitleReportAfterBind = false
                        if (isTextTrackTypeDisabled() || !candidate.isSelected) {
                            subtitleCues.cues = emptyList()
                            bindSubtitleCandidate(candidate)
                        }
                        applyLocalSubtitleSelection(selection, reportSelection = true)
                    }

                    shouldWaitForClientSideSubtitle(track, tracks, isMediaReady) -> {
                        seriesSubtitlePreference?.let { persistManualSeriesTrackPreference(subtitle = it) }
                        pendingTrackReloadForLoadTag = null
                        pendingSubtitleReportAfterBind = true
                        subtitleCues.cues = emptyList()
                        applyLocalSubtitleSelection(selection, reportSelection = false)
                    }

                    else -> {
                        if (activePlan.mode.isOffline) return
                        seriesSubtitlePreference?.let { persistManualSeriesTrackPreference(subtitle = it) }
                        val canRenegotiateHls =
                            activePlan.mode is PlaybackMode.OnlineTranscode &&
                                track.delivery == SubtitleDelivery.HLS &&
                                activePlan.selectedSubtitle != selection
                        val forceBurnIn = !canRenegotiateHls
                        if (forceBurnIn) {
                            subtitleFallbackAttemptedForKey = subtitleFallbackKey(activePlan, selection.index)
                        }
                        pendingTrackReloadForLoadTag = activeLoadTag
                        pendingSubtitleReportAfterBind = false
                        reloadCurrent(
                            maxBitrateBps = activePlan.maxBitrateBps,
                            audioStreamIndex = hudState.selectedAudioIndex,
                            subtitleSelection = selection,
                            persistBitrate = false,
                            forceBurnInSubtitles = forceBurnIn,
                        )
                    }
                }
            }
        }
    }

    private fun persistManualSeriesTrackPreference(
        audioLanguage: String? = null,
        subtitle: SeriesSubtitlePreference? = null,
    ) {
        val seriesId = activePlan.seriesId?.takeIf { it.isNotBlank() } ?: return
        if (audioLanguage == null && subtitle == null) return
        dispatch(
            AppEvent.SaveSeriesTrackPreference(
                seriesId = seriesId,
                audioLanguage = audioLanguage,
                subtitle = subtitle,
            ),
        )
    }

    fun switchToPreviousEpisode() {
        val target = activePlan.previousEpisode ?: return
        switchEpisode(target.id, currentPositionMs())
    }

    fun switchToNextEpisode() {
        val target = activePlan.nextEpisode ?: return
        switchEpisode(target.id, currentPositionMs())
    }

    internal fun handleRemotePlaystate(action: RemotePlaystateAction) {
        if (closed) return
        if (action == RemotePlaystateAction.Stop) {
            finish()
            return
        }
        if (isReloading || pendingFallbackErrorMessage != null) return
        when (action) {
            RemotePlaystateAction.PlayPause -> {
                togglePlayPause(showHud = true)
            }

            RemotePlaystateAction.Pause -> {
                if (timeline.scrubPreviewMs != null) {
                    resumeAfterScrub = false
                    commitPendingScrub()
                } else {
                    suppressNextUnpausedReport = false
                    clearSpeedHoldBoost()
                    player.pause()
                }
                if (hudState.activeSyncAdjuster == null) bumpHud()
            }

            RemotePlaystateAction.Unpause -> {
                if (hudState.playbackError != null || player.playerError != null) {
                    retryPlayback()
                } else if (timeline.scrubPreviewMs != null) {
                    resumeAfterScrub = true
                    commitPendingScrub()
                } else {
                    player.play()
                }
                if (hudState.activeSyncAdjuster == null) bumpHud()
            }

            is RemotePlaystateAction.Seek -> {
                if (hudState.playbackError == null && player.playerError == null) {
                    seekToPosition(action.positionMs, showHud = true)
                }
            }

            RemotePlaystateAction.NextTrack -> {
                switchToNextEpisode()
            }

            RemotePlaystateAction.PreviousTrack -> {
                switchToPreviousEpisode()
            }

            is RemotePlaystateAction.SetAudioStreamIndex -> {
                activePlan.audioTracks.firstOrNull { it.index == action.index }?.let(::selectAudioTrack)
            }

            is RemotePlaystateAction.SetSubtitleStreamIndex -> {
                selectSubtitleTrack(action.selection)
            }

            RemotePlaystateAction.Stop -> Unit
        }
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
        timeline.positionMs = current
        timeline.bufferedPositionMs = player.bufferedPosition.coerceAtLeast(current)
        timeline.durationMs = knownDuration
        if (!hudState.showHud) {
            hudState = hudState.copy(showHud = true)
        }
        hudGeneration += 1
    }

    fun finish() {
        if (closed) return
        closed = true
        pendingFallbackErrorMessage = null
        pendingPlaybackEndedWhileRemoteSearchOpen = false
        pendingSubtitleDownloadReload = false
        releaseMediaSession()
        syncPlaybackLoopMode()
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

        if (hudState.activePicker != null || remoteSubtitleSearchOpen) {
            hudGeneration += 1
            return false
        }

        if (hudState.activeSyncAdjuster != null) {
            return when (code) {
                AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                AndroidKeyEvent.KEYCODE_SPACE,
                -> {
                    togglePlayPause(showHud = false)
                    true
                }

                else -> {
                    false
                }
            }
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
        if (
            hudState.showHud &&
            hudState.activePicker == null &&
            hudState.activeSyncAdjuster == null &&
            !remoteSubtitleSearchOpen &&
            !hudState.isScrubbing
        ) {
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
                    val buffering =
                        playbackState == Player.STATE_BUFFERING ||
                            (playbackState == Player.STATE_IDLE && pendingFallbackErrorMessage != null)
                    if (playbackState == Player.STATE_READY && player.duration > 0L) {
                        timeline.durationMs = player.duration
                    }
                    val nextError = if (playbackState == Player.STATE_READY) null else hudState.playbackError
                    if (playbackState == Player.STATE_READY) {
                        lastPlaybackError = null
                    }
                    if (hudState.isBuffering != buffering || hudState.playbackError != nextError) {
                        hudState =
                            hudState.copy(
                                isBuffering = buffering,
                                playbackError = nextError,
                            )
                    }
                    when (playbackState) {
                        Player.STATE_READY -> {
                            if (!reportedStart) {
                                reportedStart = true
                                report(currentPositionMs(), PlaybackEvent.STARTED)
                            }
                            if (isCurrentMediaItemActive()) {
                                mediaReadyForLoadTag = activeLoadTag
                                onTracksAvailable(
                                    tracks = player.currentTracks,
                                    isMediaReady = true,
                                )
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

                override fun onPlayWhenReadyChanged(
                    playWhenReady: Boolean,
                    reason: Int,
                ) {
                    if (hudState.playWhenReady != playWhenReady) {
                        hudState = hudState.copy(playWhenReady = playWhenReady)
                    }
                }

                override fun onIsPlayingChanged(playing: Boolean) {
                    hudState = hudState.copy(isPlaying = playing)
                    syncPlaybackLoopMode()
                    notifyPlaybackActive(playing)
                    if (playing) {
                        reapplyDisplayRefreshRateIfActive()
                    }
                    if (!playing && !player.playWhenReady) {
                        clearSpeedHoldBoost()
                    }
                    if (
                        suppressAudioReconfigureReport ||
                        timeline.scrubPreviewMs != null ||
                        (!playing && pendingFallbackErrorMessage != null)
                    ) {
                        return
                    }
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
                    if (!playing && !closed && hudState.activeSyncAdjuster == null) {
                        bumpHud()
                    }
                    if (playing) {
                        evaluateSegments(playbackActive = true)
                    }
                }

                override fun onTracksChanged(tracks: Tracks) {
                    onTracksAvailable(
                        tracks = tracks,
                        isMediaReady = isActiveLoadMediaReady(),
                    )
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
        try {
            releaseMediaSession()
            mediaSession = buildMediaSession()
            syncRendererOffsets()
            if (!initialPlanLoaded) {
                loadPlanIntoPlayer(activePlan)
            } else {
                player.playerError?.let { handlePlayerError(it) }
            }
        } catch (t: Throwable) {
            try {
                releaseMediaSession()
            } finally {
                player.removeAnalyticsListener(analyticsListener)
                player.removeListener(playerListener)
            }
            throw t
        }
        return {
            val finalPos = currentPositionMs()
            try {
                displayRefreshRateController.restore()
            } finally {
                try {
                    releaseMediaSession()
                } finally {
                    player.removeAnalyticsListener(analyticsListener)
                    player.removeListener(playerListener)
                    player.release()
                    notifyPlaybackActive(false)
                    val wasClosed = closed
                    closed = true
                    pendingFallbackErrorMessage = null
                    syncPlaybackLoopMode()
                    if (!wasClosed) {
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
    }

    internal suspend fun runPlaybackLoop(onTick: () -> Unit = {}) {
        var ticksSinceReport = 0
        playbackLoopMode
            .transformWhile { mode ->
                emit(mode)
                mode != PlaybackLoopMode.Closed
            }.collectLatest { mode ->
                when (mode) {
                    PlaybackLoopMode.Active -> {
                        while (!closed) {
                            delay(POLL_INTERVAL_MS)
                            if (closed) break
                            onTick()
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

                    PlaybackLoopMode.Paused,
                    PlaybackLoopMode.Closed,
                    -> Unit
                }
            }
    }

    internal fun handlePlayerError(error: PlaybackException) {
        if (closed) return
        resumeAfterScrub = false
        suppressNextUnpausedReport = false
        clearSpeedHoldBoost()
        clearScrubState()
        val errorMessage = error.localizedMessage ?: error.errorCodeName
        val fallbackToTranscode =
            activePlan.mode == PlaybackMode.OnlineDirectPlay &&
                transcodeFallbackAttemptedForItem != activePlan.itemId &&
                shouldFallbackToTranscode(error)
        if (fallbackToTranscode) {
            Log.w(
                TAG,
                "Direct play failed (${error.errorCodeName}) for ${activePlan.itemId}; falling back to transcode",
                error,
            )
            transcodeFallbackAttemptedForItem = activePlan.itemId
            pendingFallbackErrorMessage = errorMessage
            hudState =
                hudState.copy(
                    isBuffering = true,
                    playbackError = null,
                    activePicker = null,
                    activeSyncAdjuster = null,
                    activeSegment = null,
                    autoSkippedNotice = null,
                    upNextState = null,
                    telemetry = hudState.telemetry.copy(directPlayFallbackReason = error.errorCodeName),
                )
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
            Log.e(
                TAG,
                "Playback failed (${error.errorCodeName}) for ${activePlan.itemId} via ${activePlan.mode}",
                error,
            )
            pendingFallbackErrorMessage = null
            lastPlaybackError = error
            hudState =
                hudState.copy(
                    isBuffering = false,
                    playbackError = errorMessage,
                    showHud = true,
                    activePicker = null,
                    activeSyncAdjuster = null,
                    activeSegment = null,
                    autoSkippedNotice = null,
                    upNextState = null,
                )
            displayRefreshRateController.restore()
        }
    }

    private fun loadPlanIntoPlayer(
        plan: PlaybackPlan,
        startPositionMs: Long = plan.resumePositionMs.toLong(),
        playWhenReady: Boolean = true,
    ) {
        initialPlanLoaded = true
        lastPlaybackError = null
        nextLoadSequence += 1L
        val loadTag = PlaybackLoadTag(playSessionId = plan.playSessionId, sequence = nextLoadSequence)
        activeLoadTag = loadTag
        appliedInitialAudioForLoadTag = null
        mediaReadyForLoadTag = null
        pendingTrackReloadForLoadTag = null
        pendingSubtitleReportAfterBind = false
        httpFactory.setDefaultRequestProperties(
            if (plan.authHeader.isNotBlank()) mapOf(AUTH_HEADER_NAME to plan.authHeader) else emptyMap(),
        )

        val localizedContext = AppLocaleManager.localizedContext(appContext)
        val subtitles =
            plan.subtitleTracks.mapNotNull { sub ->
                if (sub.delivery != SubtitleDelivery.EXTERNAL || !sub.directPlaySupported) return@mapNotNull null
                val url = sub.url?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val mimeType = sub.mimeType?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val label =
                    sub.title
                        ?: sub.language
                        ?: localizedContext.getString(R.string.player_subtitle_fallback, sub.index.toInt())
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
                .setMediaId(plan.itemId)
                .setUri(plan.streamUrl)
                .setTag(loadTag)
                .setMediaMetadata(buildPlaybackMediaMetadata(appContext, plan))
                .setSubtitleConfigurations(subtitles)
        if (plan.mode.isHls) {
            itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }

        player.setMediaItem(itemBuilder.build(), startPositionMs)
        val disableText = subtitlePlaybackModeFor(plan, plan.selectedSubtitle) != SubtitlePlaybackMode.ClientSide
        player.trackSelectionParameters =
            player.trackSelectionParameters
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, disableText)
                .build()
        sessionPlayer.notifyAvailableCommandsChanged()
        syncRendererOffsets()
        applyEffectivePlaybackSpeed()
        player.playWhenReady = playWhenReady
        player.prepare()
    }

    private fun buildMediaSession(): MediaSession =
        MediaSession
            .Builder(appContext, sessionPlayer)
            .setId(MEDIA_SESSION_ID)
            .setSessionActivity(buildSessionActivityPendingIntent(appContext))
            .setBitmapLoader(buildMediaSessionBitmapLoader(appContext))
            .build()

    private fun releaseMediaSession() {
        val session = mediaSession ?: return
        mediaSession = null
        session.release()
    }

    private fun prepareFromMediaSession() {
        if (closed || isReloading) return
        if (hudState.playbackError != null || player.playerError != null) {
            retryPlayback()
            return
        }
        player.prepare()
    }

    private fun playFromMediaSession() {
        if (closed || isReloading) return
        if (hudState.playbackError != null || player.playerError != null) {
            retryPlayback()
            return
        }
        if (timeline.scrubPreviewMs != null) {
            resumeAfterScrub = true
            commitPendingScrub()
            return
        }
        player.play()
    }

    private fun pauseFromMediaSession() {
        if (closed || isReloading) return
        if (timeline.scrubPreviewMs != null) {
            resumeAfterScrub = false
            commitPendingScrub()
            return
        }
        suppressNextUnpausedReport = false
        clearSpeedHoldBoost()
        player.pause()
    }

    private fun seekBackFromMediaSession() {
        if (closed || isReloading || hudState.playbackError != null || player.playerError != null) return
        seekBack(showHud = false)
    }

    private fun seekForwardFromMediaSession() {
        if (closed || isReloading || hudState.playbackError != null || player.playerError != null) return
        seekForward(showHud = false)
    }

    private fun seekToFromMediaSession(positionMs: Long) {
        if (closed || isReloading || hudState.playbackError != null || player.playerError != null) return
        val targetMs = if (positionMs == C.TIME_UNSET) 0L else positionMs
        seekToPosition(targetMs, showHud = false)
    }

    private fun seekToDefaultPositionFromMediaSession() {
        if (closed || isReloading || hudState.playbackError != null || player.playerError != null) return
        seekToPosition(0L, showHud = false)
    }

    private fun switchToNextEpisodeFromMediaSession() {
        if (closed || isReloading) return
        switchToNextEpisode()
    }

    private fun switchToPreviousEpisodeFromMediaSession() {
        if (closed || isReloading) return
        switchToPreviousEpisode()
    }

    private fun syncRendererOffsets() {
        dispatchAudioOffset(hudState.audioOffsetMs)
        dispatchSubtitleOffset(hudState.subtitleOffsetMs)
    }

    private fun dispatchAudioOffset(offsetMs: Int) {
        if (closed || player.isReleased) return
        for (index in 0 until player.rendererCount) {
            val renderer = player.getRenderer(index)
            if (renderer is OffsetForwardingRenderer || renderer is SyncOffsetTextRenderer) {
                player
                    .createMessage(renderer)
                    .setType(MSG_SET_AUDIO_OFFSET)
                    .setPayload(offsetMs)
                    .send()
            }
        }
    }

    private fun dispatchSubtitleOffset(offsetMs: Int) {
        if (closed || player.isReleased) return
        for (index in 0 until player.rendererCount) {
            val renderer = player.getRenderer(index)
            if (renderer is SyncOffsetTextRenderer) {
                player
                    .createMessage(renderer)
                    .setType(MSG_SET_SUBTITLE_OFFSET)
                    .setPayload(offsetMs)
                    .send()
            }
        }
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

    internal fun isCurrentMediaItemActive(): Boolean {
        val expected = activeLoadTag ?: return false
        return player.currentMediaItem?.localConfiguration?.tag == expected
    }

    internal fun isActiveLoadMediaReady(): Boolean =
        (activeLoadTag != null && mediaReadyForLoadTag == activeLoadTag) ||
            player.playbackState == Player.STATE_READY

    internal fun onTracksAvailable(
        tracks: Tracks,
        isMediaReady: Boolean = isActiveLoadMediaReady(),
    ) {
        if (
            closed ||
            isReloading ||
            !isCurrentMediaItemActive() ||
            pendingTrackReloadForLoadTag == activeLoadTag ||
            tracks.groups.isEmpty()
        ) {
            return
        }
        if (isMediaReady) {
            mediaReadyForLoadTag = activeLoadTag
        }
        if (reconcileInitialAudio(tracks)) return
        syncOfflineOriginalAudioNormalization(tracks = tracks)
        reconcileSubtitles(tracks = tracks, isMediaReady = isMediaReady)
    }

    private fun reconcileInitialAudio(tracks: Tracks): Boolean {
        when (activePlan.mode) {
            is PlaybackMode.OnlineTranscode, is PlaybackMode.OfflineTranscoded -> return false
            PlaybackMode.OnlineDirectPlay, is PlaybackMode.OfflineOriginal -> Unit
        }
        val loadTag = activeLoadTag ?: return false
        if (appliedInitialAudioForLoadTag == loadTag) return false

        val audioCandidates = collectTrackCandidates(tracks, C.TRACK_TYPE_AUDIO)
        if (audioCandidates.isEmpty()) return false

        appliedInitialAudioForLoadTag = loadTag
        val initialAudio = hudState.selectedAudioIndex
        val selectedAudioTrack =
            initialAudio?.let { idx ->
                activePlan.audioTracks.firstOrNull { it.index == idx }
            }
        if (audioCandidates.none { it.isSupported }) {
            if (!activePlan.mode.isOffline) {
                val fallbackKey = "${activePlan.itemId}:${initialAudio ?: "any"}"
                if (safeAudioFallbackAttemptedForKey != fallbackKey) {
                    safeAudioFallbackAttemptedForKey = fallbackKey
                    pendingTrackReloadForLoadTag = loadTag
                    reloadCurrent(
                        maxBitrateBps = activePlan.maxBitrateBps,
                        audioStreamIndex = initialAudio,
                        subtitleSelection = hudState.selectedSubtitle,
                        persistBitrate = false,
                        forceSafeAudio = true,
                        forceTranscode = selectedAudioTrack?.codecKind.isSafeFallbackCodec(),
                        positionOverrideMs = retryPositionMs(),
                    )
                    return true
                }
            }
        } else if (
            selectedAudioTrack != null &&
            !applyAudioTrack(tracks, selectedAudioTrack) &&
            !activePlan.mode.isOffline
        ) {
            val fallbackKey = "${activePlan.itemId}:${selectedAudioTrack.index}"
            if (safeAudioFallbackAttemptedForKey != fallbackKey) {
                safeAudioFallbackAttemptedForKey = fallbackKey
                pendingTrackReloadForLoadTag = loadTag
                reloadCurrent(
                    maxBitrateBps = activePlan.maxBitrateBps,
                    audioStreamIndex = selectedAudioTrack.index,
                    subtitleSelection = hudState.selectedSubtitle,
                    persistBitrate = false,
                    forceSafeAudio = true,
                    forceTranscode = selectedAudioTrack.codecKind.isSafeFallbackCodec(),
                    positionOverrideMs = retryPositionMs(),
                )
                return true
            }
        }
        return false
    }

    private fun reconcileSubtitles(
        tracks: Tracks,
        isMediaReady: Boolean,
    ) {
        val loadTag = activeLoadTag ?: return
        val desired = hudState.selectedSubtitle
        val burnInAttempted =
            desired is SubtitleSelection.Track &&
                subtitleFallbackAttemptedForKey == subtitleFallbackKey(activePlan, desired.index)
        when (
            val action =
                reconcileSubtitleSelection(
                    desiredSelection = desired,
                    mode = activePlan.mode,
                    planTracks = activePlan.subtitleTracks,
                    tracks = tracks,
                    textTracksDisabled = isTextTrackTypeDisabled(),
                    isMediaReady = isMediaReady,
                    burnInAttemptedForTrack = burnInAttempted,
                )
        ) {
            SubtitleReconcileAction.WaitForTracks -> Unit

            SubtitleReconcileAction.AlreadyBound -> {
                if (pendingSubtitleReportAfterBind) {
                    pendingSubtitleReportAfterBind = false
                    if (reportedStart) {
                        reportCurrentTrackSelection()
                    }
                }
            }

            SubtitleReconcileAction.DisableTextTracks -> {
                pendingSubtitleReportAfterBind = false
                disableTextTracks()
            }

            is SubtitleReconcileAction.BindTextTrack -> {
                bindSubtitleCandidate(action.candidate)
                if (pendingSubtitleReportAfterBind) {
                    pendingSubtitleReportAfterBind = false
                    if (reportedStart) {
                        reportCurrentTrackSelection()
                    }
                }
            }

            is SubtitleReconcileAction.ReloadForBurnIn -> {
                val targetTrack = activePlan.subtitleTracks.firstOrNull { it.index == action.selection.index }
                val canRenegotiateHls =
                    activePlan.mode is PlaybackMode.OnlineTranscode &&
                        targetTrack?.delivery == SubtitleDelivery.HLS &&
                        activePlan.selectedSubtitle != action.selection
                val forceBurnIn = !canRenegotiateHls
                if (forceBurnIn) {
                    subtitleFallbackAttemptedForKey = subtitleFallbackKey(activePlan, action.selection.index)
                }
                pendingTrackReloadForLoadTag = loadTag
                pendingSubtitleReportAfterBind = false
                reloadCurrent(
                    maxBitrateBps = activePlan.maxBitrateBps,
                    audioStreamIndex = hudState.selectedAudioIndex,
                    subtitleSelection = action.selection,
                    persistBitrate = false,
                    forceBurnInSubtitles = forceBurnIn,
                    positionOverrideMs = retryPositionMs(),
                )
            }

            SubtitleReconcileAction.ClearToOff -> {
                pendingSubtitleReportAfterBind = false
                disableTextTracks()
                hudState =
                    hudState.copy(
                        selectedSubtitle = SubtitleSelection.Off,
                        subtitleOffsetMs = 0,
                        activeSyncAdjuster =
                            hudState.activeSyncAdjuster.takeUnless { it == SyncAdjusterKind.Subtitle },
                    )
                dispatchSubtitleOffset(0)
            }
        }
    }

    private fun applyLocalSubtitleSelection(
        selection: SubtitleSelection,
        reportSelection: Boolean,
    ) {
        hudState =
            hudState.copy(
                selectedSubtitle = selection,
                subtitleOffsetMs = 0,
                activeSyncAdjuster =
                    if (selection == SubtitleSelection.Off) {
                        hudState.activeSyncAdjuster.takeUnless { it == SyncAdjusterKind.Subtitle }
                    } else {
                        hudState.activeSyncAdjuster
                    },
            )
        dispatchSubtitleOffset(0)
        bumpHud()
        if (reportSelection) {
            reportCurrentTrackSelection()
        }
    }

    private fun isTextTrackTypeDisabled(): Boolean = C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes

    private fun subtitleFallbackKey(
        plan: PlaybackPlan,
        subtitleIndex: UInt,
    ): String = "${plan.itemId}:${plan.mediaSourceId}:$subtitleIndex"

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

    private fun bindSubtitleCandidate(candidate: TrackCandidate) {
        player.trackSelectionParameters =
            player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .addOverride(TrackSelectionOverride(candidate.group.mediaTrackGroup, candidate.trackIndex))
                .build()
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
        val sameSource = (mediaSourceId ?: activePlan.mediaSourceId) == activePlan.mediaSourceId
        val targetAudioKey = "${activePlan.itemId}:${audioStreamIndex ?: "any"}"
        val matchedSafeAudioFallback = sameSource && safeAudioFallbackAttemptedForKey == targetAudioKey
        val safeAudioRequiresTranscode =
            matchedSafeAudioFallback &&
                normalizationTriggeredSafeAudioForItem != activePlan.itemId &&
                audioStreamIndex?.let { index ->
                    activePlan.audioTracks
                        .firstOrNull { it.index == index }
                        ?.codecKind
                        .isSafeFallbackCodec()
                } == true
        val stickyTranscode =
            sameSource && (
                transcodeFallbackAttemptedForItem == activePlan.itemId ||
                    safeAudioRequiresTranscode
            )
        val stickySafeAudio = stickyTranscode || matchedSafeAudioFallback
        val stickyBurnInSubtitles =
            sameSource &&
                subtitleSelection is SubtitleSelection.Track &&
                subtitleFallbackAttemptedForKey == subtitleFallbackKey(activePlan, subtitleSelection.index)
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
                forceSafeAudio = forceSafeAudio || stickySafeAudio,
                forceBurnInSubtitles = forceBurnInSubtitles || stickyBurnInSubtitles,
                forceTranscode = forceTranscode || stickyTranscode,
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
        if (hudState.activePicker != null || hudState.activeSyncAdjuster != null || hudState.upNextState != null) {
            hudState =
                hudState.copy(
                    activePicker = null,
                    activeSyncAdjuster = null,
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
        if (hudState.showHud) {
            timeline.positionMs = currentPosition
            timeline.bufferedPositionMs = bufferedPos
            timeline.durationMs = knownDuration
        }
        if (hudState.showStatsForNerds) {
            timeline.bufferedAheadMs = (bufferedPos - currentPosition).coerceAtLeast(0L)
            timeline.droppedFrames = player.videoDecoderCounters?.droppedBufferCount ?: timeline.droppedFrames
        }
    }

    private fun clearScrubState() {
        isTouchScrubbing = false
        resetScrubStreak()
        timeline.scrubPreviewMs = null
        timeline.scrubDeltaMs = 0L
        timeline.scrubDirection = 0
        if (hudState.isScrubbing) {
            hudState = hudState.copy(isScrubbing = false)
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
        if (remoteSubtitleSearchOpen) {
            pendingPlaybackEndedWhileRemoteSearchOpen = true
            return
        }
        pendingPlaybackEndedWhileRemoteSearchOpen = false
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
                activeSyncAdjuster = null,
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
        if (hudState.showHud) {
            timeline.positionMs = target
            timeline.bufferedPositionMs = player.bufferedPosition.coerceAtLeast(target)
        }
        hudState =
            hudState.copy(
                activeSegment = null,
                autoSkippedNotice = segment.kind,
                upNextState = null,
            )
    }

    private fun isPlaybackActiveForAutoSkip(): Boolean = player.isPlaying

    internal fun effectiveDurationMs(): Long = player.duration.takeIf { it > 0L } ?: timeline.durationMs

    private fun clampPosition(
        positionMs: Long,
        durationMs: Long,
    ): Long {
        val nonNegative = positionMs.coerceAtLeast(0L)
        return if (durationMs > 0L) nonNegative.coerceAtMost(durationMs) else nonNegative
    }

    internal fun currentPositionMs(): Long = player.currentPosition.coerceAtLeast(0L)

    private fun retryPositionMs(): Long {
        val current = currentPositionMs()
        return if (!reportedStart && current == 0L && timeline.positionMs > 0L) {
            timeline.positionMs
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

internal enum class PlaybackLoopMode {
    Active,
    Paused,
    Closed,
}

@OptIn(UnstableApi::class)
internal class MediaSessionForwardingPlayer(
    player: Player,
    private val hasNextEpisode: () -> Boolean,
    private val hasPreviousEpisode: () -> Boolean,
    private val seekBackIncrementMs: () -> Long,
    private val seekForwardIncrementMs: () -> Long,
    private val onPrepare: () -> Unit,
    private val onPlay: () -> Unit,
    private val onPause: () -> Unit,
    private val onStop: () -> Unit,
    private val onSeekBack: () -> Unit,
    private val onSeekForward: () -> Unit,
    private val onSeekTo: (Long) -> Unit,
    private val onSeekToDefaultPosition: () -> Unit,
    private val onSeekToNextEpisode: () -> Unit,
    private val onSeekToPreviousEpisode: () -> Unit,
) : ForwardingPlayer(player) {
    private val wrappedListeners = IdentityHashMap<Player.Listener, Player.Listener>()
    private var lastNotifiedCommands: Player.Commands? = null

    private inner class CommandsForwardingListener(
        private val delegate: Player.Listener,
    ) : Player.Listener {
        override fun onEvents(
            player: Player,
            events: Player.Events,
        ) {
            delegate.onEvents(player, events)
        }

        override fun onTimelineChanged(
            timeline: Timeline,
            reason: Int,
        ) {
            delegate.onTimelineChanged(timeline, reason)
        }

        override fun onMediaItemTransition(
            mediaItem: MediaItem?,
            reason: Int,
        ) {
            delegate.onMediaItemTransition(mediaItem, reason)
        }

        override fun onTracksChanged(tracks: Tracks) {
            delegate.onTracksChanged(tracks)
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            delegate.onMediaMetadataChanged(mediaMetadata)
        }

        override fun onPlaylistMetadataChanged(mediaMetadata: MediaMetadata) {
            delegate.onPlaylistMetadataChanged(mediaMetadata)
        }

        override fun onIsLoadingChanged(isLoading: Boolean) {
            delegate.onIsLoadingChanged(isLoading)
        }

        override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
            val augmented = augmentAvailableCommands(availableCommands)
            lastNotifiedCommands = augmented
            delegate.onAvailableCommandsChanged(augmented)
        }

        override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
            delegate.onTrackSelectionParametersChanged(parameters)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            delegate.onPlaybackStateChanged(playbackState)
        }

        override fun onPlayWhenReadyChanged(
            playWhenReady: Boolean,
            reason: Int,
        ) {
            delegate.onPlayWhenReadyChanged(playWhenReady, reason)
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            delegate.onPlaybackSuppressionReasonChanged(playbackSuppressionReason)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            delegate.onIsPlayingChanged(isPlaying)
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            delegate.onRepeatModeChanged(repeatMode)
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            delegate.onShuffleModeEnabledChanged(shuffleModeEnabled)
        }

        override fun onPlayerError(error: PlaybackException) {
            delegate.onPlayerError(error)
        }

        override fun onPlayerErrorChanged(error: PlaybackException?) {
            delegate.onPlayerErrorChanged(error)
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            delegate.onPositionDiscontinuity(oldPosition, newPosition, reason)
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            delegate.onPlaybackParametersChanged(playbackParameters)
        }

        override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) {
            delegate.onSeekBackIncrementChanged(this@MediaSessionForwardingPlayer.seekBackIncrementMs())
        }

        override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) {
            delegate.onSeekForwardIncrementChanged(this@MediaSessionForwardingPlayer.seekForwardIncrementMs())
        }

        override fun onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs: Long) {
            delegate.onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs)
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            delegate.onAudioSessionIdChanged(audioSessionId)
        }

        override fun onAudioAttributesChanged(audioAttributes: AudioAttributes) {
            delegate.onAudioAttributesChanged(audioAttributes)
        }

        override fun onVolumeChanged(volume: Float) {
            delegate.onVolumeChanged(volume)
        }

        override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) {
            delegate.onSkipSilenceEnabledChanged(skipSilenceEnabled)
        }

        override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) {
            delegate.onDeviceInfoChanged(deviceInfo)
        }

        override fun onDeviceVolumeChanged(
            volume: Int,
            muted: Boolean,
        ) {
            delegate.onDeviceVolumeChanged(volume, muted)
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            delegate.onVideoSizeChanged(videoSize)
        }

        override fun onSurfaceSizeChanged(
            width: Int,
            height: Int,
        ) {
            delegate.onSurfaceSizeChanged(width, height)
        }

        override fun onRenderedFirstFrame() {
            delegate.onRenderedFirstFrame()
        }

        override fun onCues(cueGroup: CueGroup) {
            delegate.onCues(cueGroup)
        }

        override fun onMetadata(metadata: Metadata) {
            delegate.onMetadata(metadata)
        }
    }

    override fun addListener(listener: Player.Listener) {
        if (wrappedListeners.containsKey(listener)) return
        val wrapped = CommandsForwardingListener(listener)
        wrappedListeners[listener] = wrapped
        super.addListener(wrapped)
    }

    override fun removeListener(listener: Player.Listener) {
        val wrapped = wrappedListeners.remove(listener) ?: return
        if (wrappedListeners.isEmpty()) {
            lastNotifiedCommands = null
        }
        super.removeListener(wrapped)
    }

    override fun getAvailableCommands(): Player.Commands = augmentAvailableCommands(super.getAvailableCommands())

    override fun isCommandAvailable(command: Int): Boolean =
        when (command) {
            Player.COMMAND_SET_REPEAT_MODE,
            Player.COMMAND_SET_SHUFFLE_MODE,
            Player.COMMAND_SET_SPEED_AND_PITCH,
            -> false

            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            -> hasNextEpisode()

            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            -> hasPreviousEpisode()

            else -> super.isCommandAvailable(command)
        }

    override fun hasNextMediaItem(): Boolean = hasNextEpisode()

    override fun hasPreviousMediaItem(): Boolean = hasPreviousEpisode()

    override fun getSeekBackIncrement(): Long = seekBackIncrementMs()

    override fun getSeekForwardIncrement(): Long = seekForwardIncrementMs()

    override fun prepare() {
        onPrepare()
    }

    override fun play() {
        onPlay()
    }

    override fun pause() {
        onPause()
    }

    override fun stop() {
        onStop()
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (playWhenReady) {
            onPlay()
        } else {
            onPause()
        }
    }

    override fun setRepeatMode(repeatMode: Int) = Unit

    override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) = Unit

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) = Unit

    override fun setPlaybackSpeed(speed: Float) = Unit

    override fun seekBack() {
        onSeekBack()
    }

    override fun seekForward() {
        onSeekForward()
    }

    override fun seekTo(positionMs: Long) {
        onSeekTo(positionMs)
    }

    override fun seekTo(
        mediaItemIndex: Int,
        positionMs: Long,
    ) {
        if (mediaItemIndex == C.INDEX_UNSET || mediaItemIndex == currentMediaItemIndex) {
            onSeekTo(positionMs)
        }
    }

    override fun seekToDefaultPosition() {
        onSeekToDefaultPosition()
    }

    override fun seekToDefaultPosition(mediaItemIndex: Int) {
        if (mediaItemIndex == C.INDEX_UNSET || mediaItemIndex == currentMediaItemIndex) {
            onSeekToDefaultPosition()
        }
    }

    override fun seekToNext() {
        if (hasNextEpisode()) {
            onSeekToNextEpisode()
        }
    }

    override fun seekToNextMediaItem() {
        if (hasNextEpisode()) {
            onSeekToNextEpisode()
        }
    }

    override fun seekToPrevious() {
        if (hasPreviousEpisode()) {
            onSeekToPreviousEpisode()
        }
    }

    override fun seekToPreviousMediaItem() {
        if (hasPreviousEpisode()) {
            onSeekToPreviousEpisode()
        }
    }

    fun notifyAvailableCommandsChanged() {
        val updated = availableCommands
        if (updated == lastNotifiedCommands) return
        lastNotifiedCommands = updated
        val listeners = wrappedListeners.keys.toList()
        if (listeners.isEmpty()) return
        val events =
            Player.Events(
                FlagSet
                    .Builder()
                    .add(Player.EVENT_AVAILABLE_COMMANDS_CHANGED)
                    .build(),
            )
        for (listener in listeners) {
            listener.onAvailableCommandsChanged(updated)
            listener.onEvents(this, events)
        }
    }

    fun notifySeekIncrementsChanged(
        seekBackMs: Long,
        seekForwardMs: Long,
        backChanged: Boolean,
        forwardChanged: Boolean,
    ) {
        if (!backChanged && !forwardChanged) return
        val listeners = wrappedListeners.keys.toList()
        if (listeners.isEmpty()) return
        val events =
            Player.Events(
                FlagSet
                    .Builder()
                    .addIf(Player.EVENT_SEEK_BACK_INCREMENT_CHANGED, backChanged)
                    .addIf(Player.EVENT_SEEK_FORWARD_INCREMENT_CHANGED, forwardChanged)
                    .build(),
            )
        for (listener in listeners) {
            if (backChanged) {
                listener.onSeekBackIncrementChanged(seekBackMs)
            }
            if (forwardChanged) {
                listener.onSeekForwardIncrementChanged(seekForwardMs)
            }
            listener.onEvents(this, events)
        }
    }

    private fun augmentAvailableCommands(base: Player.Commands): Player.Commands {
        val next = hasNextEpisode()
        val previous = hasPreviousEpisode()
        return base
            .buildUpon()
            .remove(Player.COMMAND_SET_REPEAT_MODE)
            .remove(Player.COMMAND_SET_SHUFFLE_MODE)
            .remove(Player.COMMAND_SET_SPEED_AND_PITCH)
            .remove(Player.COMMAND_SEEK_TO_NEXT)
            .remove(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            .remove(Player.COMMAND_SEEK_TO_PREVIOUS)
            .remove(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .addIf(Player.COMMAND_SEEK_TO_NEXT, next)
            .addIf(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, next)
            .addIf(Player.COMMAND_SEEK_TO_PREVIOUS, previous)
            .addIf(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, previous)
            .build()
    }
}

internal fun buildPlaybackMediaMetadata(
    context: Context,
    plan: PlaybackPlan,
): MediaMetadata =
    buildMediaMetadata(
        context = context,
        title = plan.title,
        subtitle = plan.subtitle,
        durationMs = plan.durationMs,
        artworkUrl = plan.artworkUrl,
        mediaType = resolveMediaMetadataType(plan),
        allowLocalFileArtwork = plan.mode.isOffline,
    )

internal fun buildMediaMetadata(
    context: Context,
    title: String,
    subtitle: ItemSubtitle?,
    durationMs: ULong?,
    artworkUrl: String?,
    mediaType: Int,
    deviceName: String? = null,
    allowLocalFileArtwork: Boolean = false,
): MediaMetadata {
    val localizedContext = AppLocaleManager.localizedContext(context)
    val baseTitle = title.trim().takeIf { it.isNotEmpty() }
    val trimmedDevice = deviceName?.trim()?.takeIf { it.isNotEmpty() }
    val builder = MediaMetadata.Builder().setMediaType(mediaType)

    val resolvedTitle: String?
    val itemSubtitle: String?
    val albumTitle: String?
    when (subtitle) {
        null -> {
            resolvedTitle = baseTitle
            itemSubtitle = null
            albumTitle = null
        }

        is ItemSubtitle.Year -> {
            resolvedTitle = baseTitle
            itemSubtitle = subtitle.year.takeIf { it > 0u }?.toString()
            albumTitle = null
            if (subtitle.year > 0u) {
                builder.setRecordingYear(subtitle.year.toInt())
            }
        }

        is ItemSubtitle.Season -> {
            resolvedTitle = baseTitle
            itemSubtitle =
                subtitle.seasonTitle?.trim()?.takeIf { it.isNotEmpty() }
                    ?: subtitle.seasonNumber?.let {
                        localizedContext.getString(R.string.season_number_label, it.toInt())
                    }
            albumTitle = baseTitle
        }

        is ItemSubtitle.Episode -> {
            val code = formatEpisodeCode(localizedContext, subtitle.seasonNumber, subtitle.episodeNumber)
            val episodeTitle = subtitle.episodeTitle?.trim()?.takeIf { it.isNotEmpty() }
            if (episodeTitle != null) {
                resolvedTitle = episodeTitle
                itemSubtitle =
                    when {
                        baseTitle != null && code != null -> {
                            localizedContext.getString(R.string.episode_subtitle_with_title, baseTitle, code)
                        }

                        baseTitle != null -> {
                            baseTitle
                        }

                        else -> {
                            code
                        }
                    }
            } else {
                resolvedTitle = baseTitle
                itemSubtitle = code
            }
            albumTitle = baseTitle
        }
    }

    val combinedSubtitle =
        when {
            trimmedDevice != null && !itemSubtitle.isNullOrBlank() -> {
                localizedContext.getString(R.string.remote_control_device_playing, trimmedDevice, itemSubtitle)
            }

            trimmedDevice != null -> {
                trimmedDevice
            }

            else -> {
                itemSubtitle
            }
        }

    if (resolvedTitle != null) {
        builder.setTitle(resolvedTitle)
        builder.setDisplayTitle(resolvedTitle)
    }
    if (!combinedSubtitle.isNullOrBlank()) {
        builder.setSubtitle(combinedSubtitle)
        builder.setArtist(combinedSubtitle)
    }
    if (albumTitle != null) {
        builder.setAlbumTitle(albumTitle)
    }
    val safeDurationMs = durationMs?.takeIf { it > 0UL && it <= Long.MAX_VALUE.toULong() }?.toLong()
    if (safeDurationMs != null) {
        builder.setDurationMs(safeDurationMs)
    }
    parseArtworkUri(artworkUrl, allowLocalFile = allowLocalFileArtwork)?.let(builder::setArtworkUri)
    return builder.build()
}

private fun resolveMediaMetadataType(plan: PlaybackPlan): Int =
    when (plan.mediaKind) {
        MediaKind.MOVIE -> {
            MediaMetadata.MEDIA_TYPE_MOVIE
        }

        MediaKind.EPISODE,
        MediaKind.SERIES,
        MediaKind.SEASON,
        -> {
            MediaMetadata.MEDIA_TYPE_TV_SHOW
        }

        MediaKind.COLLECTION,
        MediaKind.OTHER,
        -> {
            MediaMetadata.MEDIA_TYPE_VIDEO
        }

        null -> {
            when {
                plan.subtitle is ItemSubtitle.Episode ||
                    plan.subtitle is ItemSubtitle.Season ||
                    plan.previousEpisode != null ||
                    plan.nextEpisode != null -> {
                    MediaMetadata.MEDIA_TYPE_TV_SHOW
                }

                plan.subtitle is ItemSubtitle.Year -> {
                    MediaMetadata.MEDIA_TYPE_MOVIE
                }

                else -> {
                    MediaMetadata.MEDIA_TYPE_VIDEO
                }
            }
        }
    }

private fun formatEpisodeCode(
    context: Context,
    seasonNumber: UInt?,
    episodeNumber: UInt?,
): String? =
    when {
        seasonNumber != null && episodeNumber != null -> {
            context.getString(R.string.episode_season_number, seasonNumber.toInt(), episodeNumber.toInt())
        }

        episodeNumber != null -> {
            context.getString(R.string.episode_number_only, episodeNumber.toInt())
        }

        seasonNumber != null -> {
            context.getString(R.string.episode_season_only, seasonNumber.toInt())
        }

        else -> {
            null
        }
    }

internal fun parseArtworkUri(
    artworkUrl: String?,
    allowLocalFile: Boolean = false,
): Uri? {
    val trimmed = artworkUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val uri = trimmed.toUri()
    val scheme = uri.scheme?.lowercase(Locale.ROOT)
    val allowed = scheme == "http" || scheme == "https" || (allowLocalFile && scheme == "file")
    return if (allowed) uri else null
}

@OptIn(UnstableApi::class)
internal fun buildMediaSessionBitmapLoader(context: Context): BitmapLoader {
    val appContext = context.applicationContext
    val artworkDataSourceFactory =
        DefaultDataSource.Factory(
            appContext,
            DefaultHttpDataSource
                .Factory()
                .setAllowCrossProtocolRedirects(true),
        )
    return CacheBitmapLoader(
        DataSourceBitmapLoader
            .Builder(appContext)
            .setDataSourceFactory(artworkDataSourceFactory)
            .setMaximumOutputDimension(MediaSession.getBitmapDimensionLimit(appContext))
            .build(),
    )
}

internal fun buildSessionActivityPendingIntent(context: Context): PendingIntent {
    val intent =
        Intent(context, MainActivity::class.java)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
    return PendingIntent.getActivity(
        context,
        MEDIA_SESSION_ACTIVITY_REQUEST_CODE,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

internal fun resolvePlaybackLoopMode(
    closed: Boolean,
    isLifecycleStarted: Boolean,
    isPlaying: Boolean,
): PlaybackLoopMode =
    when {
        closed -> PlaybackLoopMode.Closed
        isLifecycleStarted || isPlaying -> PlaybackLoopMode.Active
        else -> PlaybackLoopMode.Paused
    }

internal fun isMissingLocalFilePlaybackError(error: PlaybackException?): Boolean {
    if (error == null) return false
    if (error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND) return true
    var cause: Throwable? = error.cause
    var depth = 0
    while (cause != null && depth < 8) {
        if (cause is FileNotFoundException) return true
        cause = cause.cause
        depth += 1
    }
    return false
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
    reloadError: String? = null,
    seekBackSeconds: Int = DEFAULT_SEEK_BACK_SECONDS,
    seekForwardSeconds: Int = DEFAULT_SEEK_FORWARD_SECONDS,
    segmentSkipPreferences: SegmentSkipPreferences = DEFAULT_SEGMENT_SKIP_PREFERENCES,
    autoPlayNextEpisode: Boolean = true,
    isTv: Boolean = false,
    matchFrameRateMode: MatchFrameRateMode = MatchFrameRateMode.OFF,
    defaultAudioOffsetMs: Int = 0,
    audioNormalizationMode: AudioNormalizationMode = AudioNormalizationMode.OFF,
    onPlaybackActiveChanged: (Boolean) -> Unit = {},
    shouldSuppressAutoPauseOnStop: () -> Boolean = { false },
    isRemoteSubtitleSearchOpen: Boolean = false,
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
                defaultAudioOffsetMs = defaultAudioOffsetMs,
                audioNormalizationMode = audioNormalizationMode,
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

    LaunchedEffect(controller, defaultAudioOffsetMs) {
        controller.updateDefaultAudioOffsetMs(defaultAudioOffsetMs)
    }

    LaunchedEffect(controller, audioNormalizationMode) {
        controller.updateAudioNormalizationMode(audioNormalizationMode)
    }
    LaunchedEffect(controller, plan) {
        controller.applyPlan(plan)
    }

    LaunchedEffect(controller, isReloading, reloadError, controller.pendingFallbackErrorMessage) {
        controller.setReloading(isReloading, reloadError)
    }

    LaunchedEffect(controller, isRemoteSubtitleSearchOpen) {
        controller.setRemoteSubtitleSearchOpen(isRemoteSubtitleSearchOpen)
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
        isRemoteSubtitleSearchOpen,
    ) {
        val upNext = hudState.upNextState
        if (
            upNext != null &&
            upNext.remainingSeconds != null &&
            (upNext.isPlaybackEnded || hudState.isPlaying) &&
            controller.isLifecycleStarted &&
            !isReloading &&
            !isRemoteSubtitleSearchOpen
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
        hudState.isScrubbing,
        controller.scrubGeneration,
        controller.isTouchScrubbing,
    ) {
        if (hudState.isScrubbing && !controller.isTouchScrubbing) {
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
        hudState.activeSyncAdjuster,
        hudState.isScrubbing,
        isReloading,
        isRemoteSubtitleSearchOpen,
    ) {
        if (
            hudState.showHud &&
            hudState.isPlaying &&
            hudState.playbackError == null &&
            hudState.activePicker == null &&
            hudState.activeSyncAdjuster == null &&
            !hudState.isScrubbing &&
            !isReloading &&
            !isRemoteSubtitleSearchOpen
        ) {
            delay(HUD_AUTO_HIDE_MS)
            controller.hideHud()
        }
    }

    return controller
}

@OptIn(UnstableApi::class)
internal class SingleOwnerTextOutput(
    private val downstream: TextOutput,
) {
    private var activeOwner: Any? = null

    fun outputFor(owner: Any): TextOutput =
        object : TextOutput {
            override fun onCues(cueGroup: CueGroup) {
                if (cueGroup.cues.isNotEmpty()) {
                    activeOwner = owner
                    downstream.onCues(cueGroup)
                } else if (activeOwner == null || activeOwner === owner) {
                    activeOwner = null
                    downstream.onCues(cueGroup)
                }
            }
        }
}

@OptIn(UnstableApi::class)
private class ButterfinRenderersFactory(
    context: Context,
    private val audioPipeline: AudioNormalizationPipeline,
) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink {
        val baseProvider = AudioTrackAudioOutputProvider.Builder(context).build()
        val outputProvider = audioPipeline.attachOutputProvider(baseProvider)
        return DefaultAudioSink
            .Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams)
            .setAudioOutputProvider(outputProvider)
            .setAudioProcessors(
                arrayOf(
                    audioPipeline.downmixProcessor,
                    audioPipeline.compressorProcessor,
                ),
            ).build()
    }

    override fun buildTextRenderers(
        context: Context,
        output: TextOutput,
        outputLooper: Looper,
        extensionRendererMode: Int,
        out: ArrayList<Renderer>,
    ) {
        val coordinator = SingleOwnerTextOutput(output)
        val syncOwner = Any()
        val defaultOwner = Any()
        out.add(SyncOffsetTextRenderer(coordinator.outputFor(syncOwner), outputLooper))
        super.buildTextRenderers(
            context,
            coordinator.outputFor(defaultOwner),
            outputLooper,
            extensionRendererMode,
            out,
        )
    }

    override fun createRenderers(
        eventHandler: Handler,
        videoRendererEventListener: VideoRendererEventListener,
        audioRendererEventListener: AudioRendererEventListener,
        textRendererOutput: TextOutput,
        metadataRendererOutput: MetadataOutput,
    ): Array<Renderer> {
        val renderers =
            super.createRenderers(
                eventHandler,
                videoRendererEventListener,
                audioRendererEventListener,
                textRendererOutput,
                metadataRendererOutput,
            )
        return Array(renderers.size) { index ->
            val renderer = renderers[index]
            if (renderer.trackType == C.TRACK_TYPE_VIDEO) {
                OffsetForwardingRenderer(renderer)
            } else {
                renderer
            }
        }
    }
}

internal data class PlayerLoadControlConfig(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val targetBufferBytes: Int,
    val prioritizeTimeOverSizeThresholds: Boolean,
)

internal fun resolvePlayerLoadControlConfig(
    isLowRamDevice: Boolean,
    memoryClassMb: Int,
): PlayerLoadControlConfig =
    when {
        isLowRamDevice -> {
            PlayerLoadControlConfig(
                minBufferMs = LOW_RAM_MIN_BUFFER_MS,
                maxBufferMs = LOW_RAM_MAX_BUFFER_MS,
                bufferForPlaybackMs = BUFFER_FOR_PLAYBACK_MS,
                bufferForPlaybackAfterRebufferMs = BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
                targetBufferBytes = LOW_RAM_TARGET_BUFFER_BYTES,
                prioritizeTimeOverSizeThresholds = false,
            )
        }

        memoryClassMb in 1..CONSTRAINED_MEMORY_CLASS_MB -> {
            PlayerLoadControlConfig(
                minBufferMs = STANDARD_MIN_BUFFER_MS,
                maxBufferMs = STANDARD_MAX_BUFFER_MS,
                bufferForPlaybackMs = BUFFER_FOR_PLAYBACK_MS,
                bufferForPlaybackAfterRebufferMs = BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
                targetBufferBytes = CONSTRAINED_TARGET_BUFFER_BYTES,
                prioritizeTimeOverSizeThresholds = false,
            )
        }

        else -> {
            PlayerLoadControlConfig(
                minBufferMs = STANDARD_MIN_BUFFER_MS,
                maxBufferMs = STANDARD_MAX_BUFFER_MS,
                bufferForPlaybackMs = BUFFER_FOR_PLAYBACK_MS,
                bufferForPlaybackAfterRebufferMs = BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
                targetBufferBytes = STANDARD_TARGET_BUFFER_BYTES,
                prioritizeTimeOverSizeThresholds = false,
            )
        }
    }

@OptIn(UnstableApi::class)
internal fun buildPlayerLoadControl(config: PlayerLoadControlConfig): DefaultLoadControl =
    DefaultLoadControl
        .Builder()
        .setBufferDurationsMs(
            config.minBufferMs,
            config.maxBufferMs,
            config.bufferForPlaybackMs,
            config.bufferForPlaybackAfterRebufferMs,
        ).setTargetBufferBytes(config.targetBufferBytes)
        .setPrioritizeTimeOverSizeThresholds(config.prioritizeTimeOverSizeThresholds)
        .build()

@OptIn(UnstableApi::class)
private fun buildExoPlayer(
    context: Context,
    httpFactory: DefaultHttpDataSource.Factory,
    audioPipeline: AudioNormalizationPipeline,
): ExoPlayer {
    val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
    val mediaSourceFactory =
        DefaultMediaSourceFactory(context)
            .setDataSourceFactory(dataSourceFactory)

    val renderersFactory =
        ButterfinRenderersFactory(context, audioPipeline)
            .setEnableDecoderFallback(true)

    val trackSelector =
        DefaultTrackSelector(context).apply {
            parameters =
                buildUponParameters()
                    .setAllowInvalidateSelectionsOnRendererCapabilitiesChange(true)
                    .build()
        }

    val activityManager = context.getSystemService(ActivityManager::class.java)
    val loadControl =
        buildPlayerLoadControl(
            resolvePlayerLoadControlConfig(
                isLowRamDevice = activityManager?.isLowRamDevice == true,
                memoryClassMb = activityManager?.memoryClass ?: 0,
            ),
        )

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
        .setLoadControl(loadControl)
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
    mode: PlaybackMode,
    planTracks: List<SubtitleTrack>,
    target: SubtitleTrack,
): TrackCandidate? {
    val candidates = collectTrackCandidates(tracks, C.TRACK_TYPE_TEXT).filter { it.isSupported }
    if (candidates.isEmpty()) return null

    if (target.delivery == SubtitleDelivery.EXTERNAL) {
        val expectedId = "$EXTERNAL_SUBTITLE_ID_PREFIX${target.index}"
        return candidates.firstOrNull { matchesExternalSubtitleFormatId(it.format.id, expectedId) }
    }

    val embeddedCandidates =
        candidates
            .filter { candidate ->
                if (isExternalSubtitleFormatId(candidate.format.id)) {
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
            it.delivery != SubtitleDelivery.EXTERNAL &&
                classifySubtitlePlaybackMode(mode, it) == SubtitlePlaybackMode.ClientSide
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
        best != null && bestScore > 0 -> {
            best
        }

        sameCount && targetOrdinal in embeddedCandidates.indices -> {
            val byOrdinal = embeddedCandidates[targetOrdinal]
            val byOrdinalLang = normalizeFormatLanguage(byOrdinal.format.language)
            if (targetLang != null && byOrdinalLang != null && targetLang != byOrdinalLang) {
                null
            } else {
                byOrdinal
            }
        }

        target.delivery == SubtitleDelivery.HLS && embeddedCandidates.size == 1 -> {
            val single = embeddedCandidates[0]
            val singleLang = normalizeFormatLanguage(single.format.language)
            if (targetLang != null && singleLang != null && targetLang != singleLang) {
                null
            } else {
                single
            }
        }

        else -> {
            null
        }
    }
}

private fun externalSubtitleIdStart(formatId: String): Int {
    val colon = formatId.indexOf(':')
    if (colon <= 0) return 0
    for (i in 0 until colon) {
        if (formatId[i] !in '0'..'9') return 0
    }
    return colon + 1
}

internal fun matchesExternalSubtitleFormatId(
    formatId: String?,
    expectedId: String,
): Boolean {
    if (formatId.isNullOrEmpty()) return false
    val start = externalSubtitleIdStart(formatId)
    return formatId.length - start == expectedId.length &&
        formatId.regionMatches(start, expectedId, 0, expectedId.length)
}

internal fun isExternalSubtitleFormatId(formatId: String?): Boolean {
    if (formatId.isNullOrEmpty()) return false
    return formatId.startsWith(EXTERNAL_SUBTITLE_ID_PREFIX, startIndex = externalSubtitleIdStart(formatId))
}

private fun hasTrackWithId(
    tracks: Tracks,
    trackType: Int,
    id: String,
): Boolean {
    for (group in tracks.groups) {
        if (group.type != trackType) continue
        for (i in 0 until group.length) {
            if (matchesExternalSubtitleFormatId(group.getTrackFormat(i).id, id)) {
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
