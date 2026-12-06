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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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

private const val TAG = "MobilePlayerGestures"
private const val MS_PER_SECOND = 1_000L
internal const val DOUBLE_TAP_STACK_WINDOW_MS = 750L
private const val VERTICAL_FEEDBACK_HIDE_MS = 850L
private const val VERTICAL_LOCK_RATIO = 1.25f
private const val VERTICAL_SPAN_FRACTION = 0.65f
private const val MIN_WINDOW_BRIGHTNESS = 0.01f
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
private data class VerticalAdjustmentFeedback(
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
        if (zone == TapSeekZone.Center) return false
        return activeZone == zone && nowMs - lastTapElapsedMs <= stackWindowMs
    }

    fun recordSeekTap(
        zone: TapSeekZone,
        seekBackSeconds: Int,
        seekForwardSeconds: Int,
        nowMs: Long,
    ): StackedSeekState? {
        val step =
            when (zone) {
                TapSeekZone.Back -> -seekBackSeconds.coerceAtLeast(1)
                TapSeekZone.Forward -> seekForwardSeconds.coerceAtLeast(1)
                TapSeekZone.Center -> return null
            }
        val withinWindow = activeZone == zone && nowMs - lastTapElapsedMs <= stackWindowMs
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
        fraction < 1f / 3f -> TapSeekZone.Back
        fraction > 2f / 3f -> TapSeekZone.Forward
        else -> TapSeekZone.Center
    }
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

@Stable
private class MobileGestureFeedbackState {
    var seekFeedback: StackedSeekState? by mutableStateOf(null)
    var verticalFeedback: VerticalAdjustmentFeedback? by mutableStateOf(null)
}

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
    onSingleTap: () -> Unit,
    onDoubleTapSeek: (Long) -> Unit,
    onSpeedHoldChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val gestureScope = rememberCoroutineScope()
    val feedback = remember { MobileGestureFeedbackState() }
    val accumulator = remember { DoubleTapSeekAccumulator() }
    val audioManager = remember(context) { context.getSystemService(AudioManager::class.java) }

    val currentIsPlaying = rememberUpdatedState(isPlaying)
    val currentGesturesEnabled = rememberUpdatedState(gesturesEnabled)
    val currentSeekBackSeconds = rememberUpdatedState(seekBackSeconds)
    val currentSeekForwardSeconds = rememberUpdatedState(seekForwardSeconds)
    val currentOnSingleTap = rememberUpdatedState(onSingleTap)
    val currentOnDoubleTapSeek = rememberUpdatedState(onDoubleTapSeek)
    val currentOnSpeedHoldChange = rememberUpdatedState(onSpeedHoldChange)

    val horizontalInsetPx = with(density) { HORIZONTAL_EDGE_INSET.toPx() }
    val verticalInsetPx = with(density) { VERTICAL_EDGE_INSET.toPx() }
    val minVerticalSpanPx = with(density) { MIN_VERTICAL_GESTURE_SPAN.toPx() }

    LaunchedEffect(gesturesEnabled) {
        if (!gesturesEnabled) {
            feedback.verticalFeedback = null
            feedback.seekFeedback = null
            accumulator.clear()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            currentOnSpeedHoldChange.value(false)
        }
    }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .testTag(MOBILE_GESTURE_LAYER_TEST_TAG)
                .pointerInput(horizontalInsetPx, verticalInsetPx, minVerticalSpanPx) {
                    var pendingTapZone: TapSeekZone? = null
                    var pendingTapElapsedMs = Long.MIN_VALUE
                    var singleTapJob: Job? = null
                    var seekHideJob: Job? = null
                    var verticalHideJob: Job? = null

                    fun triggerStackedSeek(
                        zone: TapSeekZone,
                        nowMs: Long,
                    ) {
                        val backSecs = currentSeekBackSeconds.value
                        val forwardSecs = currentSeekForwardSeconds.value
                        val stacked =
                            accumulator.recordSeekTap(
                                zone = zone,
                                seekBackSeconds = backSecs,
                                seekForwardSeconds = forwardSecs,
                                nowMs = nowMs,
                            ) ?: return
                        val stepMs =
                            when (zone) {
                                TapSeekZone.Back -> -backSecs.coerceAtLeast(1) * MS_PER_SECOND
                                TapSeekZone.Forward -> forwardSecs.coerceAtLeast(1) * MS_PER_SECOND
                                TapSeekZone.Center -> return
                            }
                        feedback.seekFeedback = stacked
                        currentOnDoubleTapSeek.value(stepMs)
                        seekHideJob?.cancel()
                        val generation = stacked.generation
                        seekHideJob =
                            gestureScope.launch {
                                delay(DOUBLE_TAP_STACK_WINDOW_MS)
                                if (feedback.seekFeedback?.generation == generation) {
                                    feedback.seekFeedback = null
                                    accumulator.clear()
                                }
                            }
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
                        val doubleTapTimeoutMs = viewConfiguration.doubleTapTimeoutMillis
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
                        val gestureSpanPx = (height * VERTICAL_SPAN_FRACTION).coerceAtLeast(minVerticalSpanPx)
                        val isDoubleTapCandidate =
                            tapZone != TapSeekZone.Center && (
                                accumulator.isStackActive(tapZone, downElapsedMs) ||
                                    (pendingTapZone == tapZone && downElapsedMs - pendingTapElapsedMs <= doubleTapTimeoutMs)
                            )
                        if (isDoubleTapCandidate) {
                            singleTapJob?.cancel()
                            pendingTapZone = null
                        }

                        var mode = GestureMode.Pending
                        var startFraction = 0f
                        var lastAppliedVolumeIndex = -1
                        val longPressJob =
                            gestureScope.launch {
                                delay(longPressTimeoutMs)
                                if (mode == GestureMode.Pending) {
                                    singleTapJob?.cancel()
                                    pendingTapZone = null
                                    if (currentGesturesEnabled.value && currentIsPlaying.value) {
                                        mode = GestureMode.SpeedBoostHeld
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
                                    val applied = applyWindowBrightness(context, fraction)
                                    if (applied != null) {
                                        brightnessMemory.overrideBrightness = applied
                                    }
                                }

                                VerticalDragZone.Volume -> {
                                    lastAppliedVolumeIndex =
                                        applyMediaVolume(
                                            audioManager = audioManager,
                                            fraction = fraction,
                                            lastAppliedIndex = lastAppliedVolumeIndex,
                                        )
                                }

                                VerticalDragZone.None -> Unit
                            }
                            feedback.verticalFeedback =
                                VerticalAdjustmentFeedback(
                                    zone = verticalZone,
                                    fraction = fraction,
                                )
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

                                        GestureMode.Pending -> {
                                            if (change != null && !change.isConsumed && currentGesturesEnabled.value) {
                                                when {
                                                    isDoubleTapCandidate -> {
                                                        triggerStackedSeek(tapZone, downElapsedMs)
                                                    }

                                                    tapZone == TapSeekZone.Center -> {
                                                        singleTapJob?.cancel()
                                                        pendingTapZone = null
                                                        accumulator.clear()
                                                        feedback.seekFeedback = null
                                                        currentOnSingleTap.value()
                                                    }

                                                    else -> {
                                                        singleTapJob?.cancel()
                                                        pendingTapZone = tapZone
                                                        pendingTapElapsedMs = downElapsedMs
                                                        singleTapJob =
                                                            gestureScope.launch {
                                                                delay(doubleTapTimeoutMs)
                                                                if (
                                                                    pendingTapZone == tapZone &&
                                                                    pendingTapElapsedMs == downElapsedMs &&
                                                                    currentGesturesEnabled.value
                                                                ) {
                                                                    pendingTapZone = null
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
                                        if (hypot(dx, dy) > touchSlop) {
                                            longPressJob.cancel()
                                            singleTapJob?.cancel()
                                            pendingTapZone = null
                                            if (
                                                verticalZone != VerticalDragZone.None &&
                                                abs(dy) > abs(dx) * VERTICAL_LOCK_RATIO &&
                                                currentGesturesEnabled.value
                                            ) {
                                                mode = GestureMode.VerticalDrag
                                                verticalHideJob?.cancel()
                                                startFraction =
                                                    when (verticalZone) {
                                                        VerticalDragZone.Brightness -> readWindowBrightness(context)
                                                        VerticalDragZone.Volume -> readMediaVolumeFraction(audioManager)
                                                        VerticalDragZone.None -> 0f
                                                    }
                                                lastAppliedVolumeIndex =
                                                    if (verticalZone == VerticalDragZone.Volume) {
                                                        audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: -1
                                                    } else {
                                                        -1
                                                    }
                                                applyVerticalAdjustment(
                                                    computeAdjustedFraction(startFraction, dy, gestureSpanPx),
                                                )
                                                change.consume()
                                            } else {
                                                mode = GestureMode.Ignored
                                            }
                                        }
                                    }

                                    GestureMode.VerticalDrag -> {
                                        change.consume()
                                        applyVerticalAdjustment(
                                            computeAdjustedFraction(startFraction, dy, gestureSpanPx),
                                        )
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
                            if (mode == GestureMode.VerticalDrag) {
                                verticalHideJob?.cancel()
                                verticalHideJob =
                                    gestureScope.launch {
                                        delay(VERTICAL_FEEDBACK_HIDE_MS)
                                        feedback.verticalFeedback = null
                                    }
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
                        .statusBarsPadding()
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
                        .padding(horizontal = 32.dp),
            )
        }

        val verticalFeedback = feedback.verticalFeedback
        if (verticalFeedback != null && verticalFeedback.zone != VerticalDragZone.None && !isSpeedBoostActive) {
            VerticalAdjustmentPill(
                feedback = verticalFeedback,
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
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
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .testTag(MOBILE_TOUCH_LOCK_BLOCKER_TEST_TAG)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            while (true) {
                                val event = awaitPointerEvent()
                                var anyPressed = false
                                for (change in event.changes) {
                                    change.consume()
                                    if (change.pressed) {
                                        anyPressed = true
                                    }
                                }
                                if (!anyPressed) break
                            }
                        }
                    },
        )
        Surface(
            onClick = onUnlock,
            shape = GESTURE_PILL_SHAPE,
            color = colors.railSurface.copy(alpha = 0.78f),
            contentColor = Color.White,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 24.dp)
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
                )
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
private fun VerticalAdjustmentPill(
    feedback: VerticalAdjustmentFeedback,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val percent = (feedback.fraction.coerceIn(0f, 1f) * 100f).roundToInt()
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
        Text(
            text = stringResource(R.string.player_percent, percent),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            maxLines = 1,
        )
    }
}

internal fun readWindowBrightnessOverride(context: Context): Float? = context.findActivityWindow()?.attributes?.screenBrightness

internal fun setWindowBrightnessOverride(
    context: Context,
    brightness: Float,
) {
    val window = context.findActivityWindow() ?: return
    val params = window.attributes
    params.screenBrightness = brightness
    window.attributes = params
}

private fun readWindowBrightness(context: Context): Float {
    val current = readWindowBrightnessOverride(context)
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

private fun applyWindowBrightness(
    context: Context,
    fraction: Float,
): Float? {
    val window = context.findActivityWindow() ?: return null
    val clamped = fraction.coerceIn(MIN_WINDOW_BRIGHTNESS, 1f)
    val params = window.attributes
    params.screenBrightness = clamped
    window.attributes = params
    return clamped
}

private fun readMediaVolumeFraction(audioManager: AudioManager?): Float {
    if (audioManager == null) return 0f
    val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    if (max <= 0) return 0f
    val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
    return (current.toFloat() / max.toFloat()).coerceIn(0f, 1f)
}

private fun applyMediaVolume(
    audioManager: AudioManager?,
    fraction: Float,
    lastAppliedIndex: Int,
): Int {
    if (audioManager == null || audioManager.isVolumeFixed) return lastAppliedIndex
    val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    if (max <= 0) return lastAppliedIndex
    val targetIndex = (fraction.coerceIn(0f, 1f) * max.toFloat()).roundToInt().coerceIn(0, max)
    if (targetIndex == lastAppliedIndex) return lastAppliedIndex
    try {
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetIndex, 0)
    } catch (e: SecurityException) {
        Log.w(TAG, "Unable to adjust media volume", e)
    }
    return targetIndex
}

private tailrec fun Context.findActivityWindow(): Window? =
    when (this) {
        is Activity -> window
        is ContextWrapper -> baseContext.findActivityWindow()
        else -> null
    }
