package dev.butterfin.app.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Window
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private const val TAG = "MobilePlayerGestures"
private const val MS_PER_SECOND = 1_000L
internal const val DOUBLE_TAP_STACK_WINDOW_MS = 750L
internal const val TOUCH_LOCK_UNLOCK_AUTO_HIDE_MS = 3_000L
internal const val HORIZONTAL_SEEK_FULL_WIDTH_SPAN_MS = 90_000L
private const val MIN_DOUBLE_TAP_TIMEOUT_MS = 350L
private const val TAP_SEEK_BACK_MAX_FRACTION = 0.40f
private const val TAP_SEEK_FORWARD_MIN_FRACTION = 0.60f
private const val DOUBLE_TAP_DRIFT_SLOP_MULTIPLIER = 2f
private const val VERTICAL_FEEDBACK_HIDE_MS = 850L
private const val VERTICAL_LOCK_RATIO = 1.25f
private const val HORIZONTAL_LOCK_RATIO = 1.25f
private const val VERTICAL_SPAN_FRACTION = 0.65f
private const val MIN_WINDOW_BRIGHTNESS = 0.01f
private const val MAX_WINDOW_BRIGHTNESS = 1f
private const val BRIGHTNESS_QUANTIZATION_STEPS = 100f
private const val BRIGHTNESS_APPLY_EPSILON = 0.005f
private const val SEEK_PILL_PULSE_START = 0.88f
private const val SEEK_PILL_PULSE_DURATION_MS = 140
private val HORIZONTAL_EDGE_INSET = 32.dp
private val VERTICAL_EDGE_INSET = 48.dp
private val MIN_VERTICAL_GESTURE_SPAN = 180.dp
private val GESTURE_PILL_SHAPE = RoundedCornerShape(999.dp)
private val LEVEL_BAR_SHAPE = RoundedCornerShape(999.dp)

internal const val MOBILE_GESTURE_LAYER_TEST_TAG = "mobile-gesture-layer"
internal const val MOBILE_SPEED_BOOST_PILL_TEST_TAG = "mobile-speed-boost-pill"
internal const val MOBILE_TOUCH_LOCK_BLOCKER_TEST_TAG = "mobile-touch-lock-blocker"
internal const val MOBILE_UNLOCK_PILL_TEST_TAG = "mobile-unlock-pill"

internal enum class TapSeekZone {
    Back,
    Center,
    Forward,
}

internal enum class VerticalDragZone {
    None,
    Brightness,
    Volume,
}

private enum class GestureMode {
    Pending,
    VerticalDrag,
    HorizontalSeek,
    SpeedBoostHeld,
    Ignored,
}

@Immutable
internal data class StackedSeekState(
    val zone: TapSeekZone,
    val totalSeconds: Int,
    val generation: Long,
)

@Immutable
internal data class VerticalAdjustmentFeedback(
    val zone: VerticalDragZone,
    val fraction: Float,
)

internal class DoubleTapSeekAccumulator(
    private val stackWindowMs: Long = DOUBLE_TAP_STACK_WINDOW_MS,
) {
    private var activeZone: TapSeekZone? = null
    private var accumulatedSeconds: Int = 0
    private var lastTapElapsedMs: Long = Long.MIN_VALUE
    private var generation: Long = 0L

    fun isStackActive(
        zone: TapSeekZone,
        nowMs: Long,
    ): Boolean {
        if (zone == TapSeekZone.Center || lastTapElapsedMs == Long.MIN_VALUE) return false
        return activeZone == zone && nowMs - lastTapElapsedMs <= stackWindowMs
    }

    fun recordSeekTap(
        zone: TapSeekZone,
        seekBackSeconds: Int,
        seekForwardSeconds: Int,
        nowMs: Long,
        windowReferenceMs: Long = nowMs,
    ): StackedSeekState? {
        val step =
            when (zone) {
                TapSeekZone.Back -> -seekBackSeconds.coerceAtLeast(1)
                TapSeekZone.Forward -> seekForwardSeconds.coerceAtLeast(1)
                TapSeekZone.Center -> return null
            }
        val withinWindow =
            activeZone == zone &&
                lastTapElapsedMs != Long.MIN_VALUE &&
                windowReferenceMs - lastTapElapsedMs <= stackWindowMs
        accumulatedSeconds = if (withinWindow) accumulatedSeconds + step else step
        activeZone = zone
        lastTapElapsedMs = nowMs
        generation += 1L
        return StackedSeekState(
            zone = zone,
            totalSeconds = accumulatedSeconds,
            generation = generation,
        )
    }

    fun clear() {
        activeZone = null
        accumulatedSeconds = 0
        lastTapElapsedMs = Long.MIN_VALUE
    }
}

internal fun classifyTapSeekZone(
    x: Float,
    width: Float,
): TapSeekZone {
    if (width <= 0f) return TapSeekZone.Center
    val fraction = (x / width).coerceIn(0f, 1f)
    return when {
        fraction < TAP_SEEK_BACK_MAX_FRACTION -> TapSeekZone.Back
        fraction > TAP_SEEK_FORWARD_MIN_FRACTION -> TapSeekZone.Forward
        else -> TapSeekZone.Center
    }
}

internal fun isWithinHorizontalSeekBounds(
    x: Float,
    width: Float,
    horizontalEdgeInsetPx: Float,
): Boolean {
    if (width <= 0f || width <= horizontalEdgeInsetPx * 2f) return false
    return x >= horizontalEdgeInsetPx && x <= width - horizontalEdgeInsetPx
}

internal fun computeHorizontalSeekTargetMs(
    startPositionMs: Long,
    dragDeltaX: Float,
    viewportWidthPx: Float,
    durationMs: Long,
): Long {
    if (durationMs <= 0L) return startPositionMs.coerceAtLeast(0L)
    val clampedStart = startPositionMs.coerceIn(0L, durationMs)
    if (viewportWidthPx <= 0f || !dragDeltaX.isFinite()) return clampedStart
    val spanMs = minOf(durationMs, HORIZONTAL_SEEK_FULL_WIDTH_SPAN_MS)
    val deltaMs = ((dragDeltaX.toDouble() / viewportWidthPx.toDouble()) * spanMs.toDouble()).roundToLong()
    return (clampedStart + deltaMs).coerceIn(0L, durationMs)
}

internal fun classifyVerticalDragZone(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    horizontalEdgeInsetPx: Float,
    verticalEdgeInsetPx: Float,
): VerticalDragZone {
    if (width <= 0f || height <= 0f) return VerticalDragZone.None
    if (x < horizontalEdgeInsetPx || x > width - horizontalEdgeInsetPx) {
        return VerticalDragZone.None
    }
    if (y < verticalEdgeInsetPx || y > height - verticalEdgeInsetPx) {
        return VerticalDragZone.None
    }
    return if (x < width / 2f) {
        VerticalDragZone.Brightness
    } else {
        VerticalDragZone.Volume
    }
}

internal fun computeAdjustedFraction(
    startFraction: Float,
    dragDeltaY: Float,
    gestureSpanPx: Float,
): Float {
    val clampedStart = startFraction.coerceIn(0f, 1f)
    if (gestureSpanPx <= 0f) return clampedStart
    val deltaFraction = -dragDeltaY / gestureSpanPx
    return (clampedStart + deltaFraction).coerceIn(0f, 1f)
}

internal fun quantizeWindowBrightness(fraction: Float): Float =
    ((fraction.coerceIn(0f, 1f) * BRIGHTNESS_QUANTIZATION_STEPS).roundToInt().toFloat() / BRIGHTNESS_QUANTIZATION_STEPS)
        .coerceIn(MIN_WINDOW_BRIGHTNESS, MAX_WINDOW_BRIGHTNESS)

@Stable
private class MobileGestureFeedbackState {
    var seekFeedback: StackedSeekState? by mutableStateOf(null)
    var verticalFeedback: VerticalAdjustmentFeedback? by mutableStateOf(null)
}

private class PendingTapState {
    var zone: TapSeekZone? = null
    var elapsedMs: Long = Long.MIN_VALUE
    var generation: Long = 0L
    var singleTapJob: Job? = null

    fun clear() {
        singleTapJob?.cancel()
        singleTapJob = null
        zone = null
        elapsedMs = Long.MIN_VALUE
    }
}

@Stable
internal class BrightnessOverrideMemory {
    var initialBrightness: Float? = null
    var overrideBrightness: Float? = null
    val modified: Boolean
        get() = overrideBrightness != null
}

@Composable
internal fun MobilePlayerGestureLayer(
    isPlaying: Boolean,
    isSpeedBoostActive: Boolean,
    gesturesEnabled: Boolean,
    seekBackSeconds: Int,
    seekForwardSeconds: Int,
    brightnessMemory: BrightnessOverrideMemory,
    currentPositionMs: () -> Long,
    durationMs: () -> Long,
    onSingleTap: () -> Unit,
    onDoubleTapSeek: (Long) -> Unit,
    onBeginHorizontalSeek: (Long) -> Unit,
    onUpdateHorizontalSeek: (Long) -> Unit,
    onCommitHorizontalSeek: () -> Unit,
    onCancelHorizontalSeek: () -> Unit,
    onSpeedHoldChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val gestureScope = rememberCoroutineScope()
    val feedback = remember { MobileGestureFeedbackState() }
    val pendingTap = remember { PendingTapState() }
    val accumulator = remember { DoubleTapSeekAccumulator() }
    val audioManager = remember(context) { context.getSystemService(AudioManager::class.java) }

    val currentIsPlaying = rememberUpdatedState(isPlaying)
    val currentGesturesEnabled = rememberUpdatedState(gesturesEnabled)
    val currentSeekBackSeconds = rememberUpdatedState(seekBackSeconds)
    val currentSeekForwardSeconds = rememberUpdatedState(seekForwardSeconds)
    val currentPositionProvider = rememberUpdatedState(currentPositionMs)
    val currentDurationProvider = rememberUpdatedState(durationMs)
    val currentOnSingleTap = rememberUpdatedState(onSingleTap)
    val currentOnDoubleTapSeek = rememberUpdatedState(onDoubleTapSeek)
    val currentOnBeginHorizontalSeek = rememberUpdatedState(onBeginHorizontalSeek)
    val currentOnUpdateHorizontalSeek = rememberUpdatedState(onUpdateHorizontalSeek)
    val currentOnCommitHorizontalSeek = rememberUpdatedState(onCommitHorizontalSeek)
    val currentOnCancelHorizontalSeek = rememberUpdatedState(onCancelHorizontalSeek)
    val currentOnSpeedHoldChange = rememberUpdatedState(onSpeedHoldChange)

    val horizontalInsetPx = with(density) { HORIZONTAL_EDGE_INSET.toPx() }
    val verticalInsetPx = with(density) { VERTICAL_EDGE_INSET.toPx() }
    val minVerticalSpanPx = with(density) { MIN_VERTICAL_GESTURE_SPAN.toPx() }

    LaunchedEffect(gesturesEnabled) {
        if (!gesturesEnabled) {
            pendingTap.clear()
            feedback.verticalFeedback = null
            feedback.seekFeedback = null
            accumulator.clear()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            pendingTap.clear()
            currentOnSpeedHoldChange.value(false)
        }
    }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .testTag(MOBILE_GESTURE_LAYER_TEST_TAG)
                .pointerInput(horizontalInsetPx, verticalInsetPx, minVerticalSpanPx) {
                    var seekHideJob: Job? = null
                    var verticalHideJob: Job? = null

                    fun scheduleSeekFeedbackHide(generation: Long) {
                        seekHideJob?.cancel()
                        seekHideJob =
                            gestureScope.launch {
                                delay(DOUBLE_TAP_STACK_WINDOW_MS)
                                if (feedback.seekFeedback?.generation == generation) {
                                    feedback.seekFeedback = null
                                    accumulator.clear()
                                }
                            }
                    }

                    fun triggerStackedSeek(
                        zone: TapSeekZone,
                        downElapsedMs: Long,
                        upElapsedMs: Long,
                    ) {
                        val backSecs = currentSeekBackSeconds.value
                        val forwardSecs = currentSeekForwardSeconds.value
                        val stacked =
                            accumulator.recordSeekTap(
                                zone = zone,
                                seekBackSeconds = backSecs,
                                seekForwardSeconds = forwardSecs,
                                nowMs = upElapsedMs,
                                windowReferenceMs = downElapsedMs,
                            ) ?: return
                        val stepMs =
                            when (zone) {
                                TapSeekZone.Back -> -backSecs.coerceAtLeast(1) * MS_PER_SECOND
                                TapSeekZone.Forward -> forwardSecs.coerceAtLeast(1) * MS_PER_SECOND
                                TapSeekZone.Center -> return
                            }
                        feedback.seekFeedback = stacked
                        currentOnDoubleTapSeek.value(stepMs)
                        scheduleSeekFeedbackHide(stacked.generation)
                    }

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        if (!currentGesturesEnabled.value) return@awaitEachGesture

                        val downElapsedMs = SystemClock.elapsedRealtime()
                        val pointerId = down.id
                        val downPos = down.position
                        val width = size.width.toFloat()
                        val height = size.height.toFloat()
                        val touchSlop = viewConfiguration.touchSlop
                        val doubleTapDriftLimit = touchSlop * DOUBLE_TAP_DRIFT_SLOP_MULTIPLIER
                        val effectiveDoubleTapTimeoutMs =
                            maxOf(viewConfiguration.doubleTapTimeoutMillis, MIN_DOUBLE_TAP_TIMEOUT_MS)
                        val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis
                        val tapZone = classifyTapSeekZone(downPos.x, width)
                        val verticalZone =
                            classifyVerticalDragZone(
                                x = downPos.x,
                                y = downPos.y,
                                width = width,
                                height = height,
                                horizontalEdgeInsetPx = horizontalInsetPx,
                                verticalEdgeInsetPx = verticalInsetPx,
                            )
                        val canStartHorizontalSeek =
                            isWithinHorizontalSeekBounds(
                                x = downPos.x,
                                width = width,
                                horizontalEdgeInsetPx = horizontalInsetPx,
                            )
                        val gestureSpanPx = (height * VERTICAL_SPAN_FRACTION).coerceAtLeast(minVerticalSpanPx)
                        val isStackActive = accumulator.isStackActive(tapZone, downElapsedMs)
                        val matchesPendingTap =
                            pendingTap.zone == tapZone &&
                                pendingTap.elapsedMs != Long.MIN_VALUE &&
                                downElapsedMs - pendingTap.elapsedMs <= effectiveDoubleTapTimeoutMs
                        val isDoubleTapCandidate =
                            tapZone != TapSeekZone.Center && (isStackActive || matchesPendingTap)
                        if (isDoubleTapCandidate) {
                            pendingTap.clear()
                            if (isStackActive) {
                                seekHideJob?.cancel()
                            }
                        } else if (pendingTap.zone != null) {
                            pendingTap.clear()
                        }

                        var mode = GestureMode.Pending
                        var startFraction = 0f
                        var dragWindow: Window? = null
                        var lastAppliedBrightness = Float.NaN
                        var dragVolumeFixed = true
                        var dragVolumeMax = 0
                        var lastAppliedVolumeIndex = -1
                        var horizontalSeekStartMs = 0L
                        var horizontalSeekDurationMs = 0L
                        var horizontalSeekCommitted = false
                        val longPressJob =
                            gestureScope.launch {
                                delay(longPressTimeoutMs)
                                if (mode == GestureMode.Pending) {
                                    pendingTap.clear()
                                    if (currentGesturesEnabled.value && currentIsPlaying.value) {
                                        mode = GestureMode.SpeedBoostHeld
                                        seekHideJob?.cancel()
                                        accumulator.clear()
                                        feedback.seekFeedback = null
                                        currentOnSpeedHoldChange.value(true)
                                    } else {
                                        mode = GestureMode.Ignored
                                    }
                                }
                            }

                        fun applyVerticalAdjustment(fraction: Float) {
                            when (verticalZone) {
                                VerticalDragZone.Brightness -> {
                                    val applied =
                                        applyWindowBrightness(
                                            window = dragWindow,
                                            fraction = fraction,
                                            lastAppliedBrightness = lastAppliedBrightness,
                                        )
                                    if (applied != null) {
                                        lastAppliedBrightness = applied
                                        brightnessMemory.overrideBrightness = applied
                                    }
                                }

                                VerticalDragZone.Volume -> {
                                    lastAppliedVolumeIndex =
                                        applyMediaVolume(
                                            audioManager = audioManager,
                                            fraction = fraction,
                                            maxVolume = dragVolumeMax,
                                            isVolumeFixed = dragVolumeFixed,
                                            lastAppliedIndex = lastAppliedVolumeIndex,
                                        )
                                }

                                VerticalDragZone.None -> Unit
                            }
                            if (
                                feedback.verticalFeedback?.zone != verticalZone ||
                                feedback.verticalFeedback?.fraction != fraction
                            ) {
                                feedback.verticalFeedback =
                                    VerticalAdjustmentFeedback(
                                        zone = verticalZone,
                                        fraction = fraction,
                                    )
                            }
                        }

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == pointerId }
                                if (change == null || !change.pressed) {
                                    longPressJob.cancel()
                                    when (mode) {
                                        GestureMode.SpeedBoostHeld -> {
                                            change?.consume()
                                        }

                                        GestureMode.VerticalDrag -> {
                                            change?.consume()
                                        }

                                        GestureMode.HorizontalSeek -> {
                                            if (change != null && !change.isConsumed && currentGesturesEnabled.value) {
                                                change.consume()
                                                horizontalSeekCommitted = true
                                                currentOnCommitHorizontalSeek.value()
                                            }
                                        }

                                        GestureMode.Pending -> {
                                            if (change != null && !change.isConsumed && currentGesturesEnabled.value) {
                                                val upElapsedMs = SystemClock.elapsedRealtime()
                                                when {
                                                    isDoubleTapCandidate -> {
                                                        triggerStackedSeek(
                                                            zone = tapZone,
                                                            downElapsedMs = downElapsedMs,
                                                            upElapsedMs = upElapsedMs,
                                                        )
                                                    }

                                                    tapZone == TapSeekZone.Center -> {
                                                        pendingTap.clear()
                                                        seekHideJob?.cancel()
                                                        accumulator.clear()
                                                        feedback.seekFeedback = null
                                                        currentOnSingleTap.value()
                                                    }

                                                    else -> {
                                                        pendingTap.clear()
                                                        val generation = pendingTap.generation + 1L
                                                        pendingTap.generation = generation
                                                        pendingTap.zone = tapZone
                                                        pendingTap.elapsedMs = upElapsedMs
                                                        pendingTap.singleTapJob =
                                                            gestureScope.launch {
                                                                delay(effectiveDoubleTapTimeoutMs)
                                                                if (
                                                                    pendingTap.generation == generation &&
                                                                    pendingTap.zone == tapZone &&
                                                                    currentGesturesEnabled.value
                                                                ) {
                                                                    pendingTap.zone = null
                                                                    pendingTap.elapsedMs = Long.MIN_VALUE
                                                                    pendingTap.singleTapJob = null
                                                                    currentOnSingleTap.value()
                                                                }
                                                            }
                                                    }
                                                }
                                            }
                                        }

                                        GestureMode.Ignored -> Unit
                                    }
                                    break
                                }

                                if (event.changes.count { it.pressed } > 1) {
                                    longPressJob.cancel()
                                    break
                                }

                                val dx = change.position.x - downPos.x
                                val dy = change.position.y - downPos.y
                                when (mode) {
                                    GestureMode.Pending -> {
                                        val distance = hypot(dx, dy)
                                        if (distance > touchSlop) {
                                            longPressJob.cancel()
                                            if (!isDoubleTapCandidate || distance > doubleTapDriftLimit) {
                                                val canLockVertical =
                                                    verticalZone != VerticalDragZone.None &&
                                                        abs(dy) > abs(dx) * VERTICAL_LOCK_RATIO &&
                                                        currentGesturesEnabled.value
                                                val activeDurationMs =
                                                    if (canStartHorizontalSeek) {
                                                        currentDurationProvider.value()
                                                    } else {
                                                        0L
                                                    }
                                                val canLockHorizontal =
                                                    activeDurationMs > 0L &&
                                                        abs(dx) > abs(dy) * HORIZONTAL_LOCK_RATIO &&
                                                        currentGesturesEnabled.value
                                                when {
                                                    canLockVertical -> {
                                                        pendingTap.clear()
                                                        seekHideJob?.cancel()
                                                        accumulator.clear()
                                                        feedback.seekFeedback = null
                                                        mode = GestureMode.VerticalDrag
                                                        verticalHideJob?.cancel()
                                                        when (verticalZone) {
                                                            VerticalDragZone.Brightness -> {
                                                                dragWindow = context.findActivityWindow()
                                                                val windowBrightness = dragWindow?.attributes?.screenBrightness
                                                                lastAppliedBrightness =
                                                                    if (windowBrightness != null && windowBrightness >= 0f) {
                                                                        windowBrightness.coerceIn(MIN_WINDOW_BRIGHTNESS, 1f)
                                                                    } else {
                                                                        Float.NaN
                                                                    }
                                                                startFraction = readWindowBrightness(context, dragWindow)
                                                            }

                                                            VerticalDragZone.Volume -> {
                                                                dragVolumeFixed = audioManager?.isVolumeFixed ?: true
                                                                dragVolumeMax =
                                                                    audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
                                                                val currentVolume =
                                                                    if (audioManager != null && dragVolumeMax > 0) {
                                                                        audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                                                    } else {
                                                                        0
                                                                    }
                                                                startFraction =
                                                                    if (dragVolumeMax > 0) {
                                                                        (currentVolume.toFloat() / dragVolumeMax.toFloat())
                                                                            .coerceIn(0f, 1f)
                                                                    } else {
                                                                        0f
                                                                    }
                                                                lastAppliedVolumeIndex =
                                                                    if (dragVolumeMax > 0) currentVolume else -1
                                                            }

                                                            VerticalDragZone.None -> {
                                                                startFraction = 0f
                                                            }
                                                        }
                                                        applyVerticalAdjustment(
                                                            computeAdjustedFraction(startFraction, dy, gestureSpanPx),
                                                        )
                                                        change.consume()
                                                    }

                                                    canLockHorizontal -> {
                                                        pendingTap.clear()
                                                        seekHideJob?.cancel()
                                                        accumulator.clear()
                                                        feedback.seekFeedback = null
                                                        verticalHideJob?.cancel()
                                                        feedback.verticalFeedback = null
                                                        mode = GestureMode.HorizontalSeek
                                                        horizontalSeekStartMs = currentPositionProvider.value()
                                                        horizontalSeekDurationMs = activeDurationMs
                                                        val targetMs =
                                                            computeHorizontalSeekTargetMs(
                                                                startPositionMs = horizontalSeekStartMs,
                                                                dragDeltaX = dx,
                                                                viewportWidthPx = width,
                                                                durationMs = horizontalSeekDurationMs,
                                                            )
                                                        currentOnBeginHorizontalSeek.value(targetMs)
                                                        change.consume()
                                                    }

                                                    else -> {
                                                        pendingTap.clear()
                                                        mode = GestureMode.Ignored
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    GestureMode.VerticalDrag -> {
                                        if (!currentGesturesEnabled.value) {
                                            break
                                        }
                                        change.consume()
                                        applyVerticalAdjustment(
                                            computeAdjustedFraction(startFraction, dy, gestureSpanPx),
                                        )
                                    }

                                    GestureMode.HorizontalSeek -> {
                                        if (!currentGesturesEnabled.value) {
                                            break
                                        }
                                        val moved = change.positionChanged()
                                        change.consume()
                                        if (moved) {
                                            val targetMs =
                                                computeHorizontalSeekTargetMs(
                                                    startPositionMs = horizontalSeekStartMs,
                                                    dragDeltaX = dx,
                                                    viewportWidthPx = width,
                                                    durationMs = horizontalSeekDurationMs,
                                                )
                                            currentOnUpdateHorizontalSeek.value(targetMs)
                                        }
                                    }

                                    GestureMode.SpeedBoostHeld -> {
                                        change.consume()
                                    }

                                    GestureMode.Ignored -> Unit
                                }
                            }
                        } finally {
                            longPressJob.cancel()
                            if (mode == GestureMode.SpeedBoostHeld) {
                                currentOnSpeedHoldChange.value(false)
                            }
                            if (mode == GestureMode.HorizontalSeek && !horizontalSeekCommitted) {
                                currentOnCancelHorizontalSeek.value()
                            }
                            if (mode == GestureMode.VerticalDrag) {
                                verticalHideJob?.cancel()
                                verticalHideJob =
                                    gestureScope.launch {
                                        delay(VERTICAL_FEEDBACK_HIDE_MS)
                                        feedback.verticalFeedback = null
                                    }
                            }
                            val activeSeekFeedback = feedback.seekFeedback
                            if (activeSeekFeedback != null && seekHideJob?.isActive != true) {
                                scheduleSeekFeedbackHide(activeSeekFeedback.generation)
                            }
                        }
                    }
                },
    ) {
        MobileGestureFeedbackOverlay(
            feedback = feedback,
            isSpeedBoostActive = isSpeedBoostActive,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun MobileGestureFeedbackOverlay(
    feedback: MobileGestureFeedbackState,
    isSpeedBoostActive: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        if (isSpeedBoostActive) {
            SpeedHoldBoostPill(
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(
                            WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                        ).statusBarsPadding()
                        .padding(top = 18.dp),
            )
        }

        val seekFeedback = feedback.seekFeedback
        if (seekFeedback != null && seekFeedback.zone != TapSeekZone.Center) {
            val alignment =
                when (seekFeedback.zone) {
                    TapSeekZone.Back -> Alignment.CenterStart
                    TapSeekZone.Forward -> Alignment.CenterEnd
                    TapSeekZone.Center -> Alignment.Center
                }
            DoubleTapSeekPill(
                feedback = seekFeedback,
                modifier =
                    Modifier
                        .align(alignment)
                        .windowInsetsPadding(
                            WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal),
                        ).padding(horizontal = 32.dp),
            )
        }

        val verticalFeedback = feedback.verticalFeedback
        if (verticalFeedback != null && verticalFeedback.zone != VerticalDragZone.None && !isSpeedBoostActive) {
            VerticalAdjustmentPill(
                feedback = verticalFeedback,
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(
                            WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                        ).statusBarsPadding()
                        .padding(top = 20.dp),
            )
        }
    }
}

@Composable
internal fun MobileTouchLockOverlay(
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    var showUnlockControls by remember { mutableStateOf(true) }
    var unlockRevealGeneration by remember { mutableLongStateOf(0L) }
    val unlockInteractionSource = remember { MutableInteractionSource() }
    val isUnlockPressed by unlockInteractionSource.collectIsPressedAsState()

    LaunchedEffect(showUnlockControls, unlockRevealGeneration, isUnlockPressed) {
        if (showUnlockControls && !isUnlockPressed) {
            delay(TOUCH_LOCK_UNLOCK_AUTO_HIDE_MS)
            showUnlockControls = false
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .testTag(MOBILE_TOUCH_LOCK_BLOCKER_TEST_TAG)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val downPos = down.position
                            val pointerId = down.id
                            val touchSlop = viewConfiguration.touchSlop
                            var dragged = false
                            var multiTouch = false
                            down.consume()
                            while (true) {
                                val event = awaitPointerEvent()
                                var anyPressed = false
                                var pressedCount = 0
                                for (change in event.changes) {
                                    change.consume()
                                    if (change.pressed) {
                                        anyPressed = true
                                        pressedCount += 1
                                    }
                                    if (change.id == pointerId) {
                                        val dx = change.position.x - downPos.x
                                        val dy = change.position.y - downPos.y
                                        if (hypot(dx, dy) > touchSlop) {
                                            dragged = true
                                        }
                                    }
                                }
                                if (pressedCount > 1) {
                                    multiTouch = true
                                }
                                if (!anyPressed) break
                            }
                            if (!dragged && !multiTouch) {
                                showUnlockControls = true
                                unlockRevealGeneration += 1L
                            }
                        }
                    },
        )
        if (showUnlockControls) {
            Surface(
                onClick = onUnlock,
                shape = GESTURE_PILL_SHAPE,
                color = colors.railSurface.copy(alpha = 0.78f),
                contentColor = Color.White,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                interactionSource = unlockInteractionSource,
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(
                            WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.End),
                        ).statusBarsPadding()
                        .padding(top = 12.dp, end = 16.dp)
                        .testTag(MOBILE_UNLOCK_PILL_TEST_TAG),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = ButterfinIcons.LockOpen,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.player_unlock_controls),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeedHoldBoostPill(modifier: Modifier = Modifier) {
    val colors = ButterfinTheme.colors
    Row(
        modifier =
            modifier
                .testTag(MOBILE_SPEED_BOOST_PILL_TEST_TAG)
                .clip(GESTURE_PILL_SHAPE)
                .background(colors.railSurface.copy(alpha = 0.90f))
                .border(1.dp, colors.accent.copy(alpha = 0.75f), GESTURE_PILL_SHAPE)
                .padding(horizontal = 14.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = ButterfinIcons.FastForward,
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = stringResource(R.string.player_speed_2_0),
            style = MaterialTheme.typography.labelLarge,
            color = Color.White,
            maxLines = 1,
        )
    }
}

@Composable
private fun DoubleTapSeekPill(
    feedback: StackedSeekState,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val pulseScale = remember { Animatable(1f) }
    LaunchedEffect(feedback.generation) {
        pulseScale.snapTo(SEEK_PILL_PULSE_START)
        pulseScale.animateTo(1f, animationSpec = tween(durationMillis = SEEK_PILL_PULSE_DURATION_MS))
    }

    val seconds = abs(feedback.totalSeconds)
    val label =
        if (feedback.totalSeconds < 0) {
            stringResource(R.string.player_seek_back, seconds)
        } else {
            stringResource(R.string.player_seek_forward, seconds)
        }
    val icon =
        if (feedback.totalSeconds < 0) {
            ButterfinIcons.SeekBack
        } else {
            ButterfinIcons.SeekForward
        }

    Row(
        modifier =
            modifier
                .graphicsLayer {
                    scaleX = pulseScale.value
                    scaleY = pulseScale.value
                }.clip(GESTURE_PILL_SHAPE)
                .background(colors.railSurface.copy(alpha = 0.88f))
                .border(1.dp, Color.White.copy(alpha = 0.24f), GESTURE_PILL_SHAPE)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = Color.White,
            maxLines = 1,
        )
    }
}

@Composable
internal fun VerticalAdjustmentPill(
    feedback: VerticalAdjustmentFeedback,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val percent = (feedback.fraction.coerceIn(0f, 1f) * 100f).roundToInt()
    val baseLabelStyle = MaterialTheme.typography.labelMedium
    val percentStyle = remember(baseLabelStyle) { baseLabelStyle.copy(fontFeatureSettings = "tnum") }
    val icon =
        when (feedback.zone) {
            VerticalDragZone.Brightness -> ButterfinIcons.Brightness
            VerticalDragZone.Volume -> if (percent == 0) ButterfinIcons.VolumeOff else ButterfinIcons.Volume
            VerticalDragZone.None -> ButterfinIcons.Brightness
        }
    val iconDescription =
        when (feedback.zone) {
            VerticalDragZone.Brightness -> stringResource(R.string.player_brightness)
            VerticalDragZone.Volume -> stringResource(R.string.player_volume)
            VerticalDragZone.None -> null
        }

    Row(
        modifier =
            modifier
                .clip(GESTURE_PILL_SHAPE)
                .background(colors.railSurface.copy(alpha = 0.90f))
                .border(1.dp, colors.subtleBorder.copy(alpha = 0.7f), GESTURE_PILL_SHAPE)
                .padding(horizontal = 14.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = iconDescription,
            tint = colors.accent,
            modifier = Modifier.size(18.dp),
        )
        Box(
            modifier =
                Modifier
                    .width(108.dp)
                    .height(4.dp)
                    .clip(LEVEL_BAR_SHAPE)
                    .background(Color.White.copy(alpha = 0.24f)),
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth(feedback.fraction.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(colors.accent),
            )
        }
        Box(contentAlignment = Alignment.CenterEnd) {
            Text(
                text = stringResource(R.string.player_percent, 100),
                style = percentStyle,
                maxLines = 1,
                modifier =
                    Modifier
                        .clearAndSetSemantics {}
                        .drawWithContent {},
            )
            Text(
                text = stringResource(R.string.player_percent, percent),
                style = percentStyle,
                color = Color.White,
                maxLines = 1,
            )
        }
    }
}

internal fun readWindowBrightnessOverride(context: Context): Float? = context.findActivityWindow()?.attributes?.screenBrightness

internal fun setWindowBrightnessOverride(
    context: Context,
    brightness: Float,
) {
    val window = context.findActivityWindow() ?: return
    val params = window.attributes
    if (params.screenBrightness == brightness) return
    params.screenBrightness = brightness
    window.attributes = params
}

private fun readWindowBrightness(
    context: Context,
    window: Window? = context.findActivityWindow(),
): Float {
    val current = window?.attributes?.screenBrightness
    if (current != null && current >= 0f) {
        return current.coerceIn(0f, 1f)
    }
    val raw =
        try {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        } catch (_: Settings.SettingNotFoundException) {
            128
        }
    return (raw.toFloat() / 255f).coerceIn(0.05f, 1f)
}

internal fun applyWindowBrightness(
    window: Window?,
    fraction: Float,
    lastAppliedBrightness: Float,
): Float? {
    if (window == null) return null
    val target = quantizeWindowBrightness(fraction)
    val atBoundary = target == MIN_WINDOW_BRIGHTNESS || target == MAX_WINDOW_BRIGHTNESS
    val skipWrite =
        !lastAppliedBrightness.isNaN() &&
            if (atBoundary) {
                target == lastAppliedBrightness
            } else {
                abs(target - lastAppliedBrightness) < BRIGHTNESS_APPLY_EPSILON
            }
    if (skipWrite) {
        return lastAppliedBrightness
    }
    val params = window.attributes
    if (params.screenBrightness != target) {
        params.screenBrightness = target
        window.attributes = params
    }
    return target
}

internal fun applyMediaVolume(
    audioManager: AudioManager?,
    fraction: Float,
    maxVolume: Int,
    isVolumeFixed: Boolean,
    lastAppliedIndex: Int,
): Int {
    if (audioManager == null || isVolumeFixed || maxVolume <= 0) return lastAppliedIndex
    val targetIndex = (fraction.coerceIn(0f, 1f) * maxVolume.toFloat()).roundToInt().coerceIn(0, maxVolume)
    if (targetIndex == lastAppliedIndex) return lastAppliedIndex
    try {
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetIndex, 0)
    } catch (e: SecurityException) {
        Log.w(TAG, "Unable to adjust media volume", e)
    }
    return targetIndex
}

internal tailrec fun Context.findActivityWindow(): Window? =
    when (this) {
        is Activity -> window
        is ContextWrapper -> baseContext.findActivityWindow()
        else -> null
    }
