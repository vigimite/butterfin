package dev.butterfin.app.ui.tv

import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Scale
import dev.butterfin.app.R
import dev.butterfin.app.ui.shared.ButterfinMark
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.currentDisplayLocale
import dev.butterfin.app.ui.shared.formatCalendarDate
import dev.butterfin.app.ui.shared.formatClockTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import uniffi.butterfin_core.DateFormatPreference
import uniffi.butterfin_core.IdleBackdropItem
import uniffi.butterfin_core.MediaRail
import uniffi.butterfin_core.TimeFormatPreference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal const val IDLE_SCREEN_TEST_TAG = "tv-idle-screen"
internal const val IDLE_CLOCK_TEST_TAG = "tv-idle-clock"
internal const val IDLE_DATE_TEST_TAG = "tv-idle-date"
internal const val IDLE_MS_PER_MINUTE = 60_000L
private const val SLIDE_DURATION_MS = 15_000L
private const val SLIDE_CROSSFADE_MS = 1_000
private const val KEN_BURNS_END_SCALE = 1.06f
private const val KEN_BURNS_PAN_MARGIN_RATIO = 0.5f
private const val MIN_CLOCK_DELAY_MS = 250L
private val IDLE_FALLBACK_BACKGROUND = Color(0xFF121216)
private val IDLE_LOGO_MAX_WIDTH = 320.dp
private val IDLE_LOGO_MAX_HEIGHT = 64.dp

@Stable
internal class IdleTracker(
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
) {
    private val lastInteractionElapsedMs = AtomicLong(clockMs())
    private val idleActive = AtomicBoolean(false)
    private val playbackActiveFlow = MutableStateFlow(false)
    private var wakeConsumedKeyCode: Int? = null
    private var wakeConsumingTouch: Boolean = false

    var isIdle: Boolean by mutableStateOf(false)
        private set

    fun recordInteraction() {
        lastInteractionElapsedMs.set(clockMs())
        setIdleState(false)
    }

    fun dismiss() = recordInteraction()

    fun clearPendingWakeConsumption() {
        wakeConsumedKeyCode = null
        wakeConsumingTouch = false
    }

    fun setPlaybackActive(isPlaying: Boolean) {
        val wasPlaying = playbackActiveFlow.getAndUpdate { isPlaying }
        if (isPlaying) {
            lastInteractionElapsedMs.set(clockMs())
            setIdleState(false)
        } else if (wasPlaying) {
            lastInteractionElapsedMs.set(clockMs())
        }
    }

    fun elapsedSinceInteractionMs(): Long = (clockMs() - lastInteractionElapsedMs.get()).coerceAtLeast(0L)

    fun remainingUntilIdleMs(timeoutMs: Long): Long = (timeoutMs - elapsedSinceInteractionMs()).coerceAtLeast(0L)

    fun evaluateIdle(timeoutMs: Long): Long? {
        if (timeoutMs <= 0L || playbackActiveFlow.value) {
            setIdleState(false)
            return null
        }
        val remaining = remainingUntilIdleMs(timeoutMs)
        if (remaining <= 0L) {
            setIdleState(true)
            return null
        }
        return remaining
    }

    suspend fun runMonitor(timeoutMs: Long) {
        if (timeoutMs <= 0L) {
            setIdleState(false)
            return
        }
        playbackActiveFlow.collectLatest { isPlaying ->
            if (isPlaying) {
                setIdleState(false)
                return@collectLatest
            }
            while (true) {
                if (idleActive.get()) {
                    snapshotFlow { isIdle }.first { !it }
                }
                val remaining = evaluateIdle(timeoutMs)
                if (remaining != null) {
                    delay(remaining)
                } else if (!idleActive.get()) {
                    playbackActiveFlow.first { !it }
                }
            }
        }
    }

    fun onKeyEvent(event: KeyEvent): Boolean {
        lastInteractionElapsedMs.set(clockMs())
        if (idleActive.get()) {
            setIdleState(false)
            wakeConsumedKeyCode =
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> event.keyCode
                    else -> null
                }
            return true
        }
        val consumedKeyCode = wakeConsumedKeyCode
        if (consumedKeyCode != null && event.keyCode == consumedKeyCode) {
            return when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (event.repeatCount > 0) {
                        true
                    } else {
                        wakeConsumedKeyCode = null
                        false
                    }
                }

                KeyEvent.ACTION_UP -> {
                    wakeConsumedKeyCode = null
                    true
                }

                else -> {
                    wakeConsumedKeyCode = null
                    false
                }
            }
        }
        return false
    }

    fun onTouchEvent(event: MotionEvent): Boolean {
        lastInteractionElapsedMs.set(clockMs())
        if (idleActive.get()) {
            setIdleState(false)
            wakeConsumingTouch = event.actionMasked != MotionEvent.ACTION_UP &&
                event.actionMasked != MotionEvent.ACTION_CANCEL
            return true
        }
        if (wakeConsumingTouch) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                wakeConsumingTouch = false
                return false
            }
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                wakeConsumingTouch = false
            }
            return true
        }
        return false
    }

    fun onGenericMotionEvent(event: MotionEvent): Boolean {
        lastInteractionElapsedMs.set(clockMs())
        if (idleActive.get()) {
            setIdleState(false)
            return true
        }
        return false
    }

    private fun setIdleState(idle: Boolean) {
        idleActive.set(idle)
        if (isIdle != idle) {
            isIdle = idle
        }
    }
}

internal fun fallbackIdleBackdrops(rails: List<MediaRail>): List<IdleBackdropItem> {
    val seenIds = HashSet<String>()
    val items = mutableListOf<IdleBackdropItem>()
    for (rail in rails) {
        for (card in rail.items) {
            val backdropUrl = card.backdropUrl?.takeIf { it.isNotBlank() } ?: continue
            if (!seenIds.add(card.id)) continue
            items.add(
                IdleBackdropItem(
                    id = card.id,
                    title = card.title,
                    year = card.metadata.year,
                    backdropUrl = backdropUrl,
                    logoUrl = null,
                ),
            )
        }
    }
    return items
}

@Immutable
private data class IdleSlideFrame(
    val step: Int,
    val item: IdleBackdropItem,
)

@Composable
internal fun TvIdleScreen(
    homeRails: List<MediaRail>,
    loadIdleBackdrops: suspend () -> List<IdleBackdropItem>,
    modifier: Modifier = Modifier,
    timeFormat: TimeFormatPreference = TimeFormatPreference.SYSTEM,
    dateFormat: DateFormatPreference = DateFormatPreference.SYSTEM,
    slideDurationMs: Long = SLIDE_DURATION_MS,
    nowMsProvider: () -> Long = System::currentTimeMillis,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val currentHomeRails by rememberUpdatedState(homeRails)
    val currentLoadIdleBackdrops by rememberUpdatedState(loadIdleBackdrops)
    var slides by remember { mutableStateOf<List<IdleBackdropItem>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var slideStep by remember(slides) { mutableIntStateOf(0) }
    val displayMetrics = LocalResources.current.displayMetrics
    val backdropWidthPx = displayMetrics.widthPixels.coerceAtLeast(1)
    val backdropHeightPx = displayMetrics.heightPixels.coerceAtLeast(1)
    val logoMaxWidthPx = with(density) { IDLE_LOGO_MAX_WIDTH.roundToPx().coerceAtLeast(1) }
    val logoMaxHeightPx = with(density) { IDLE_LOGO_MAX_HEIGHT.roundToPx().coerceAtLeast(1) }

    LaunchedEffect(Unit) {
        val fetched = currentLoadIdleBackdrops()
        slides = fetched.ifEmpty { fallbackIdleBackdrops(currentHomeRails) }
        loaded = true
    }

    LaunchedEffect(slides, slideStep, slideDurationMs, backdropWidthPx, backdropHeightPx, logoMaxWidthPx, logoMaxHeightPx) {
        if (slides.size <= 1) return@LaunchedEffect
        val nextSlide = slides[(slideStep + 1) % slides.size]
        val imageLoader = SingletonImageLoader.get(context)
        val backdropPrefetch =
            imageLoader.enqueue(
                ImageRequest
                    .Builder(context)
                    .data(nextSlide.backdropUrl)
                    .size(backdropWidthPx, backdropHeightPx)
                    .scale(Scale.FILL)
                    .build(),
            )
        val logoPrefetch =
            nextSlide.logoUrl?.let { logoUrl ->
                imageLoader.enqueue(
                    ImageRequest
                        .Builder(context)
                        .data(logoUrl)
                        .size(logoMaxWidthPx, logoMaxHeightPx)
                        .build(),
                )
            }
        try {
            delay(slideDurationMs)
            slideStep += 1
        } finally {
            backdropPrefetch.dispose()
            logoPrefetch?.dispose()
        }
    }

    val currentFrame =
        if (slides.isNotEmpty()) {
            IdleSlideFrame(
                step = slideStep,
                item = slides[slideStep % slides.size],
            )
        } else {
            null
        }
    val rootBackground = if (currentFrame == null && loaded) IDLE_FALLBACK_BACKGROUND else Color.Black

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(rootBackground)
                .clipToBounds()
                .testTag(IDLE_SCREEN_TEST_TAG),
    ) {
        if (currentFrame != null) {
            Crossfade(
                targetState = currentFrame,
                animationSpec = tween(durationMillis = SLIDE_CROSSFADE_MS),
                label = "tvIdleSlide",
                modifier = Modifier.fillMaxSize(),
            ) { frame ->
                TvIdleBackdropSlide(
                    frame = frame,
                    slideDurationMs = slideDurationMs,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Spacer(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.5f)
                        .drawWithCache {
                            val scrim =
                                Brush.verticalGradient(
                                    colorStops =
                                        arrayOf(
                                            0.0f to Color.Transparent,
                                            0.56f to Color.Black.copy(alpha = 0.54f),
                                            1.0f to Color.Black.copy(alpha = 0.88f),
                                        ),
                                )
                            onDrawBehind {
                                drawRect(brush = scrim)
                            }
                        },
            )
        } else if (loaded) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ButterfinMark(size = 72.dp)
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                    )
                }
            }
        }

        Row(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 56.dp, vertical = 44.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(end = 32.dp),
                contentAlignment = Alignment.BottomStart,
            ) {
                if (currentFrame != null) {
                    Crossfade(
                        targetState = currentFrame.item,
                        animationSpec = tween(durationMillis = SLIDE_CROSSFADE_MS),
                        label = "tvIdleTitle",
                    ) { item ->
                        TvIdleTitleBadge(item = item)
                    }
                }
            }
            TvIdleClock(
                timeFormat = timeFormat,
                dateFormat = dateFormat,
                nowMsProvider = nowMsProvider,
            )
        }
    }
}

@Composable
private fun TvIdleBackdropSlide(
    frame: IdleSlideFrame,
    slideDurationMs: Long,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val request =
        remember(context, frame.item.backdropUrl) {
            ImageRequest
                .Builder(context)
                .data(frame.item.backdropUrl)
                .crossfade(0)
                .build()
        }
    val motionProgress = remember(frame.step) { Animatable(0f) }

    LaunchedEffect(frame.step, slideDurationMs) {
        motionProgress.animateTo(
            targetValue = 1f,
            animationSpec =
                tween(
                    durationMillis = (slideDurationMs + SLIDE_CROSSFADE_MS).toInt(),
                    easing = LinearEasing,
                ),
        )
    }

    val panXSign = if (frame.step % 2 == 0) 1f else -1f
    val panYSign = if ((frame.step / 2) % 2 == 0) 1f else -1f

    AsyncImage(
        model = request,
        contentDescription = frame.item.title,
        contentScale = ContentScale.Crop,
        modifier =
            modifier.graphicsLayer {
                val progress = motionProgress.value
                val scale = 1.0f + (KEN_BURNS_END_SCALE - 1.0f) * progress
                scaleX = scale
                scaleY = scale
                val maxHalfOverflowX = size.width * (scale - 1.0f) * 0.5f
                val maxHalfOverflowY = size.height * (scale - 1.0f) * 0.5f
                translationX = maxHalfOverflowX * KEN_BURNS_PAN_MARGIN_RATIO * panXSign
                translationY = maxHalfOverflowY * KEN_BURNS_PAN_MARGIN_RATIO * panYSign
            },
    )
}

@Composable
private fun TvIdleTitleBadge(
    item: IdleBackdropItem,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = ButterfinTheme.colors
    val logoUrl = item.logoUrl
    var logoFailed by remember(item.id, logoUrl) { mutableStateOf(false) }

    Box(modifier = modifier) {
        if (logoUrl != null && !logoFailed) {
            val logoRequest =
                remember(context, logoUrl) {
                    ImageRequest
                        .Builder(context)
                        .data(logoUrl)
                        .crossfade(0)
                        .build()
                }
            AsyncImage(
                model = logoRequest,
                contentDescription = item.title,
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomStart,
                onError = { logoFailed = true },
                modifier =
                    Modifier
                        .heightIn(max = IDLE_LOGO_MAX_HEIGHT)
                        .widthIn(max = IDLE_LOGO_MAX_WIDTH),
            )
        } else {
            Column(
                modifier = Modifier.widthIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val year = item.year
                if (year != null && year > 0u) {
                    Text(
                        text = year.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.mutedText,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun TvIdleClock(
    timeFormat: TimeFormatPreference,
    dateFormat: DateFormatPreference,
    nowMsProvider: () -> Long,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val locale = currentDisplayLocale()
    var nowEpochMs by remember(nowMsProvider) { mutableLongStateOf(nowMsProvider()) }

    LaunchedEffect(nowMsProvider) {
        while (true) {
            val nowMs = nowMsProvider()
            nowEpochMs = nowMs
            val delayMs =
                (IDLE_MS_PER_MINUTE - Math.floorMod(nowMs, IDLE_MS_PER_MINUTE))
                    .coerceAtLeast(MIN_CLOCK_DELAY_MS)
            delay(delayMs)
        }
    }

    val formattedTime =
        formatClockTime(
            context = context,
            epochMs = nowEpochMs,
            preference = timeFormat,
            locale = locale,
        )
    val formattedDate =
        formatCalendarDate(
            epochMs = nowEpochMs,
            preference = dateFormat,
            locale = locale,
        )

    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier,
    ) {
        Text(
            text = formattedTime,
            style = MaterialTheme.typography.displaySmall,
            color = Color.White.copy(alpha = 0.92f),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.testTag(IDLE_CLOCK_TEST_TAG),
        )
        Text(
            text = formattedDate,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.68f),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.testTag(IDLE_DATE_TEST_TAG),
        )
    }
}
