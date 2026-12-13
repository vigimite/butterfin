package dev.butterfin.app.ui.player

import android.app.ActivityManager
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.allowRgb565
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import dev.butterfin.app.CONSTRAINED_MEMORY_CLASS_MB
import dev.butterfin.app.R
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.formatTimestampMs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import uniffi.butterfin_core.PlaybackChapter
import uniffi.butterfin_core.TrickplayTrack
import kotlin.math.abs
import kotlin.math.roundToInt

private const val TRICKPLAY_AUTH_HEADER = "Authorization"
private const val SCRUB_MS_PER_SECOND = 1_000L
internal const val DEFAULT_MAX_CACHED_TILES = 3
internal const val LOW_RAM_MAX_CACHED_TILES = 2
internal const val TRICKPLAY_FETCH_DEBOUNCE_MS = 120L
internal const val TRICKPLAY_IDLE_EVICT_DELAY_MS = 8_000L
internal const val MAX_TRICKPLAY_TEXTURE_DIMENSION_PX = 4096
private const val UNIFORM_SCALE_TOLERANCE = 0.05f
private const val MIN_ASPECT_RATIO = 0.5f
private const val MAX_ASPECT_RATIO = 3.0f
private val TV_PREVIEW_MAX_WIDTH = 224.dp
private val TV_PREVIEW_MAX_HEIGHT = 136.dp
private val MOBILE_PREVIEW_MAX_WIDTH = 168.dp
private val MOBILE_PREVIEW_MAX_HEIGHT = 104.dp
private val SCRUB_PILL_SHAPE = RoundedCornerShape(999.dp)
private val PREVIEW_CARD_SHAPE = RoundedCornerShape(10.dp)
private val PREVIEW_IMAGE_SHAPE = RoundedCornerShape(6.dp)

internal data class TrickplayFrameSpec(
    val tileIndex: Int,
    val tileUrl: String,
    val srcOffset: IntOffset,
    val srcSize: IntSize,
    val nextTileUrl: String?,
)

internal fun resolveTrickplayFrame(
    track: TrickplayTrack,
    positionMs: Long,
    scrubDirection: Int = 0,
): TrickplayFrameSpec? {
    val width = track.width.toInt()
    val height = track.height.toInt()
    val tileWidth = track.tileWidth.toInt()
    val tileHeight = track.tileHeight.toInt()
    val thumbnailCount = track.thumbnailCount.toLong()
    val intervalMs = track.intervalMs.toLong()
    val tileCountLong = track.tileCount.toLong()
    if (
        width <= 0 ||
        height <= 0 ||
        tileWidth <= 0 ||
        tileHeight <= 0 ||
        thumbnailCount <= 0L ||
        intervalMs <= 0L ||
        tileCountLong <= 0L ||
        track.tileUrlPrefix.isBlank()
    ) {
        return null
    }

    val tilesPerSheetLong = tileWidth.toLong() * tileHeight.toLong()
    if (tilesPerSheetLong <= 0L || tilesPerSheetLong > Int.MAX_VALUE.toLong()) {
        return null
    }

    val frameIndex =
        (positionMs.coerceAtLeast(0L) / intervalMs)
            .coerceIn(0L, thumbnailCount - 1L)
    val tileIndexLong = frameIndex / tilesPerSheetLong
    if (tileIndexLong >= tileCountLong || tileIndexLong > Int.MAX_VALUE.toLong()) {
        return null
    }

    val tileIndex = tileIndexLong.toInt()
    val offsetInSheet = (frameIndex % tilesPerSheetLong).toInt()
    val col = offsetInSheet % tileWidth
    val row = offsetInSheet / tileWidth
    val srcX = col.toLong() * width.toLong()
    val srcY = row.toLong() * height.toLong()
    if (
        srcX + width.toLong() > Int.MAX_VALUE.toLong() ||
        srcY + height.toLong() > Int.MAX_VALUE.toLong()
    ) {
        return null
    }

    fun tileUrlAt(index: Int): String? =
        if (index >= 0 && index.toLong() < tileCountLong) {
            "${track.tileUrlPrefix}$index${track.tileUrlSuffix}"
        } else {
            null
        }

    val nextTileUrl =
        when {
            scrubDirection > 0 && offsetInSheet.toLong() >= tilesPerSheetLong / 2L -> {
                tileUrlAt(tileIndex + 1)
            }

            scrubDirection < 0 && offsetInSheet.toLong() < (tilesPerSheetLong + 1L) / 2L -> {
                tileUrlAt(tileIndex - 1)
            }

            else -> {
                null
            }
        }

    return TrickplayFrameSpec(
        tileIndex = tileIndex,
        tileUrl = "${track.tileUrlPrefix}$tileIndex${track.tileUrlSuffix}",
        srcOffset = IntOffset(srcX.toInt(), srcY.toInt()),
        srcSize = IntSize(width, height),
        nextTileUrl = nextTileUrl,
    )
}

internal data class TrickplaySrcRect(
    val offset: IntOffset,
    val size: IntSize,
)

internal fun resolveMaxTrickplayCachedTiles(
    isLowRamDevice: Boolean,
    memoryClassMb: Int,
): Int =
    if (isLowRamDevice || memoryClassMb in 1..CONSTRAINED_MEMORY_CLASS_MB) {
        LOW_RAM_MAX_CACHED_TILES
    } else {
        DEFAULT_MAX_CACHED_TILES
    }

internal fun resolveTrickplaySheetDecodeBounds(
    track: TrickplayTrack,
    maxDimensionPx: Int = MAX_TRICKPLAY_TEXTURE_DIMENSION_PX,
): IntSize {
    val cap = maxDimensionPx.coerceAtLeast(1)
    val sheetWidth = track.width.toLong() * track.tileWidth.toLong()
    val sheetHeight = track.height.toLong() * track.tileHeight.toLong()
    if (sheetWidth <= 0L || sheetHeight <= 0L || (sheetWidth <= cap.toLong() && sheetHeight <= cap.toLong())) {
        return IntSize(cap, cap)
    }
    var sampleSize = 1L
    while (
        (sheetWidth + sampleSize - 1L) / sampleSize > cap.toLong() ||
        (sheetHeight + sampleSize - 1L) / sampleSize > cap.toLong()
    ) {
        sampleSize *= 2L
    }
    val targetWidth = (sheetWidth / sampleSize).coerceIn(1L, cap.toLong()).toInt()
    val targetHeight = (sheetHeight / sampleSize).coerceIn(1L, cap.toLong()).toInt()
    return IntSize(targetWidth, targetHeight)
}

internal fun resolveTrickplaySourceRect(
    spec: TrickplayFrameSpec,
    track: TrickplayTrack,
    sheetWidthPx: Int,
    sheetHeightPx: Int,
    maxDimensionPx: Int = MAX_TRICKPLAY_TEXTURE_DIMENSION_PX,
): TrickplaySrcRect? {
    if (sheetWidthPx <= 0 || sheetHeightPx <= 0) return null
    val cap = maxDimensionPx.coerceAtLeast(1).toLong()
    val thumbWidth = track.width.toLong()
    val thumbHeight = track.height.toLong()
    val tileWidth = track.tileWidth.toLong()
    val tileHeight = track.tileHeight.toLong()
    val expectedFullWidth = thumbWidth * tileWidth
    val expectedFullHeight = thumbHeight * tileHeight
    val tilesPerSheet = tileWidth * tileHeight
    val remainingFrames =
        if (tilesPerSheet > 0L) {
            track.thumbnailCount.toLong() - spec.tileIndex.toLong() * tilesPerSheet
        } else {
            0L
        }
    val hasPartialCandidate =
        spec.tileIndex.toLong() == track.tileCount.toLong() - 1L &&
            remainingFrames in 1L until tilesPerSheet &&
            tileWidth > 0L
    val partialWidth: Long
    val partialHeight: Long
    if (hasPartialCandidate) {
        val actualRows = (remainingFrames + tileWidth - 1L) / tileWidth
        val actualCols = if (actualRows == 1L) remainingFrames else tileWidth
        partialWidth = actualCols * thumbWidth
        partialHeight = actualRows * thumbHeight
    } else {
        partialWidth = 0L
        partialHeight = 0L
    }

    val isFullSizeWithinCap =
        expectedFullWidth in 1L..cap &&
            expectedFullHeight in 1L..cap
    val matchesCandidateAtFullScale =
        (sheetWidthPx.toLong() == expectedFullWidth && sheetHeightPx.toLong() == expectedFullHeight) ||
            (hasPartialCandidate && sheetWidthPx.toLong() == partialWidth && sheetHeightPx.toLong() == partialHeight)

    var resolvedScaleX = 1f
    var resolvedScaleY = 1f
    if (!isFullSizeWithinCap && !matchesCandidateAtFullScale) {
        var matched = false
        if (hasPartialCandidate && partialWidth > 0L && partialHeight > 0L) {
            val sx = sheetWidthPx.toFloat() / partialWidth.toFloat()
            val sy = sheetHeightPx.toFloat() / partialHeight.toFloat()
            if (sx < 1f && sy < 1f && abs(sx - sy) <= UNIFORM_SCALE_TOLERANCE) {
                resolvedScaleX = sx
                resolvedScaleY = sy
                matched = true
            }
        }
        if (!matched && expectedFullWidth > 0L && expectedFullHeight > 0L) {
            val sx = sheetWidthPx.toFloat() / expectedFullWidth.toFloat()
            val sy = sheetHeightPx.toFloat() / expectedFullHeight.toFloat()
            if (sx < 1f && sy < 1f && abs(sx - sy) <= UNIFORM_SCALE_TOLERANCE) {
                resolvedScaleX = sx
                resolvedScaleY = sy
            }
        }
    }

    val srcX = (spec.srcOffset.x * resolvedScaleX).roundToInt()
    val srcY = (spec.srcOffset.y * resolvedScaleY).roundToInt()
    if (srcX !in 0 until sheetWidthPx || srcY !in 0 until sheetHeightPx) return null
    val scaledWidth = (spec.srcSize.width * resolvedScaleX).roundToInt().coerceAtLeast(1)
    val scaledHeight = (spec.srcSize.height * resolvedScaleY).roundToInt().coerceAtLeast(1)
    val clampedSize =
        IntSize(
            width = minOf(scaledWidth, sheetWidthPx - srcX),
            height = minOf(scaledHeight, sheetHeightPx - srcY),
        )
    if (clampedSize.width <= 0 || clampedSize.height <= 0) return null
    return TrickplaySrcRect(offset = IntOffset(srcX, srcY), size = clampedSize)
}

@Stable
internal class TrickplayTileCache(
    private val scope: CoroutineScope,
    private val loadTile: suspend (String) -> ImageBitmap?,
    private val maxCachedTiles: Int = DEFAULT_MAX_CACHED_TILES,
    private val fetchDebounceMs: Long = 0L,
    private val idleEvictDelayMs: Long = TRICKPLAY_IDLE_EVICT_DELAY_MS,
    private val delayMs: suspend (Long) -> Unit = ::delay,
) {
    private val tileLimit = maxCachedTiles.coerceAtLeast(1)
    private val lru = LinkedHashMap<String, ImageBitmap>(tileLimit + 1, 0.75f, true)
    private val inFlight = HashMap<String, Job>()
    private var cachedTiles by mutableStateOf<Map<String, ImageBitmap>>(emptyMap())
    private var failedTiles by mutableStateOf<Set<String>>(emptySet())
    private var activeTileUrl: String? = null
    private var isPreviewVisible = false
    private var idleEvictJob: Job? = null
    private var disposed = false

    fun bitmapFor(tileUrl: String): ImageBitmap? = cachedTiles[tileUrl]

    fun hasFailed(tileUrl: String): Boolean = tileUrl in failedTiles

    fun onPreviewVisible() {
        if (disposed) return
        isPreviewVisible = true
        cancelIdleEviction()
    }

    fun onPreviewHidden() {
        if (disposed) return
        isPreviewVisible = false
        activeTileUrl = null
        cancelAllInFlight()
        if (lru.isEmpty()) {
            return
        }
        cancelIdleEviction()
        val delayDuration = idleEvictDelayMs
        if (delayDuration <= 0L) {
            evictAllCachedTiles()
            return
        }
        idleEvictJob =
            scope.launch {
                delayMs(delayDuration)
                if (!disposed && !isPreviewVisible) {
                    evictAllCachedTiles()
                }
            }
    }

    fun ensureLoaded(
        tileUrl: String,
        nextTileUrl: String?,
    ) {
        if (disposed) return
        cancelIdleEviction()
        val previousActive = activeTileUrl
        activeTileUrl = tileUrl

        val staleJobs = mutableListOf<Job>()
        val iterator = inFlight.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key != tileUrl && entry.key != nextTileUrl) {
                staleJobs.add(entry.value)
                iterator.remove()
            }
        }
        for (job in staleJobs) {
            job.cancel()
        }

        val activeDebounceMs =
            if (previousActive == null || previousActive == tileUrl) {
                0L
            } else {
                fetchDebounceMs
            }
        touchOrFetch(tileUrl, debounceMs = activeDebounceMs)
        if (nextTileUrl != null && nextTileUrl != tileUrl) {
            touchOrFetch(nextTileUrl, debounceMs = fetchDebounceMs)
        }
    }

    fun clear() {
        if (disposed) return
        disposed = true
        isPreviewVisible = false
        cancelIdleEviction()
        cancelAllInFlight()
        evictAllCachedTiles()
        failedTiles = emptySet()
    }

    private fun touchOrFetch(
        tileUrl: String,
        debounceMs: Long,
    ) {
        if (lru[tileUrl] != null || tileUrl in failedTiles || tileUrl in inFlight) {
            return
        }

        val job =
            scope.launch(start = CoroutineStart.LAZY) {
                try {
                    if (debounceMs > 0L) {
                        delayMs(debounceMs)
                    }
                    if (disposed || inFlight[tileUrl] !== coroutineContext[Job]) return@launch
                    val bitmap = loadTile(tileUrl)
                    if (disposed || inFlight[tileUrl] !== coroutineContext[Job]) return@launch
                    if (bitmap == null) {
                        failedTiles = failedTiles + tileUrl
                        return@launch
                    }
                    lru[tileUrl] = bitmap
                    evictIfNeeded()
                    cachedTiles = lru.toMap()
                } finally {
                    if (inFlight[tileUrl] === coroutineContext[Job]) {
                        inFlight.remove(tileUrl)
                    }
                }
            }
        inFlight[tileUrl] = job
        job.start()
    }

    private fun cancelIdleEviction() {
        idleEvictJob?.cancel()
        idleEvictJob = null
    }

    private fun cancelAllInFlight() {
        if (inFlight.isEmpty()) return
        val jobs = inFlight.values.toList()
        inFlight.clear()
        for (job in jobs) {
            job.cancel()
        }
    }

    private fun evictAllCachedTiles() {
        activeTileUrl = null
        lru.clear()
        cachedTiles = emptyMap()
    }

    private fun evictIfNeeded() {
        while (lru.size > tileLimit) {
            val candidate =
                lru.keys.firstOrNull { it != activeTileUrl }
                    ?: lru.keys.firstOrNull()
                    ?: break
            lru.remove(candidate)
        }
    }
}

private suspend fun fetchTrickplayTile(
    appContext: Context,
    tileUrl: String,
    headers: NetworkHeaders?,
    decodeBounds: IntSize,
    decodeMutex: Mutex,
): ImageBitmap? =
    withContext(Dispatchers.IO) {
        decodeMutex.withLock {
            try {
                var builder =
                    ImageRequest
                        .Builder(appContext)
                        .data(tileUrl)
                        .size(decodeBounds.width, decodeBounds.height)
                        .scale(Scale.FIT)
                        .precision(Precision.INEXACT)
                        .allowHardware(false)
                        .allowRgb565(true)
                        .memoryCachePolicy(CachePolicy.DISABLED)
                if (headers != null) {
                    builder = builder.httpHeaders(headers)
                }
                val result = SingletonImageLoader.get(appContext).execute(builder.build())
                (result as? SuccessResult)?.image?.toBitmap()?.asImageBitmap()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
        }
    }

@Composable
internal fun rememberTrickplayTileCache(
    sessionKey: Any?,
    track: TrickplayTrack?,
    authHeader: String,
): TrickplayTileCache? {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cache =
        remember(context, scope, sessionKey, track, authHeader) {
            if (track != null) {
                val appContext = context.applicationContext
                val activityManager = appContext.getSystemService(ActivityManager::class.java)
                val maxCachedTiles =
                    resolveMaxTrickplayCachedTiles(
                        isLowRamDevice = activityManager?.isLowRamDevice == true,
                        memoryClassMb = activityManager?.memoryClass ?: 0,
                    )
                val decodeBounds = resolveTrickplaySheetDecodeBounds(track)
                val decodeMutex = Mutex()
                val headers =
                    authHeader.takeIf { it.isNotBlank() }?.let {
                        NetworkHeaders
                            .Builder()
                            .set(TRICKPLAY_AUTH_HEADER, it)
                            .build()
                    }
                TrickplayTileCache(
                    scope = scope,
                    loadTile = { tileUrl ->
                        fetchTrickplayTile(
                            appContext = appContext,
                            tileUrl = tileUrl,
                            headers = headers,
                            decodeBounds = decodeBounds,
                            decodeMutex = decodeMutex,
                        )
                    },
                    maxCachedTiles = maxCachedTiles,
                    fetchDebounceMs = TRICKPLAY_FETCH_DEBOUNCE_MS,
                    idleEvictDelayMs = TRICKPLAY_IDLE_EVICT_DELAY_MS,
                )
            } else {
                null
            }
        }
    DisposableEffect(cache) {
        onDispose {
            cache?.clear()
        }
    }
    return cache
}

@Immutable
private data class ScrubPreviewSnapshot(
    val previewSeconds: Long,
    val deltaNegative: Boolean,
    val deltaSeconds: Long,
    val spec: TrickplayFrameSpec?,
    val chapterIndex: Int,
)

@Composable
internal fun TrickplayScrubPreview(
    timeline: PlayerTimelineHolder,
    chapters: List<PlaybackChapter>,
    track: TrickplayTrack?,
    tileCache: TrickplayTileCache?,
    isTv: Boolean,
    modifier: Modifier = Modifier,
) {
    val snapshot by remember(timeline, chapters, track) {
        derivedStateOf {
            val previewMs = timeline.scrubPreviewMs ?: return@derivedStateOf null
            val deltaMs = timeline.scrubDeltaMs
            ScrubPreviewSnapshot(
                previewSeconds = (previewMs / SCRUB_MS_PER_SECOND).coerceAtLeast(0L),
                deltaNegative = deltaMs < 0L,
                deltaSeconds = abs(deltaMs) / SCRUB_MS_PER_SECOND,
                spec = track?.let { resolveTrickplayFrame(it, previewMs, timeline.scrubDirection) },
                chapterIndex = resolveActiveChapterIndex(chapters, previewMs),
            )
        }
    }
    val currentSnapshot = snapshot ?: return
    val colors = ButterfinTheme.colors
    val sign = if (currentSnapshot.deltaNegative) "-" else "+"
    val deltaText = formatTimestampMs(currentSnapshot.deltaSeconds * SCRUB_MS_PER_SECOND)
    val previewLabel =
        stringResource(
            R.string.player_scrub_preview,
            formatTimestampMs(currentSnapshot.previewSeconds * SCRUB_MS_PER_SECOND),
            sign,
            deltaText,
        )
    val spec = currentSnapshot.spec
    val normalizedChapter =
        if (currentSnapshot.chapterIndex in chapters.indices) {
            chapterDisplayTitle(chapters[currentSnapshot.chapterIndex], currentSnapshot.chapterIndex + 1)
                .takeIf { it.isNotBlank() }
        } else {
            null
        }
    val positionModifier =
        remember(timeline) {
            Modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0))
                val containerWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else placeable.width
                val maxOffset = (containerWidth - placeable.width).coerceAtLeast(0)
                layout(containerWidth, placeable.height) {
                    val durationMs = timeline.durationMs
                    val previewMs = timeline.scrubPreviewMs ?: 0L
                    val fraction =
                        if (durationMs > 0L) {
                            (previewMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                    placeable.placeRelative((maxOffset * fraction).roundToInt(), 0)
                }
            }
        }

    if (tileCache != null) {
        DisposableEffect(tileCache) {
            tileCache.onPreviewVisible()
            onDispose {
                tileCache.onPreviewHidden()
            }
        }
    }

    if (track == null || spec == null || tileCache == null || tileCache.hasFailed(spec.tileUrl)) {
        val pillShape = if (normalizedChapter != null) PREVIEW_CARD_SHAPE else SCRUB_PILL_SHAPE
        Column(
            modifier =
                modifier
                    .fillMaxWidth()
                    .then(positionModifier)
                    .widthIn(max = if (isTv) 280.dp else 220.dp)
                    .clip(pillShape)
                    .background(colors.railSurface.copy(alpha = 0.94f))
                    .border(1.dp, colors.accent, pillShape)
                    .padding(horizontal = 12.dp, vertical = if (normalizedChapter != null) 6.dp else 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = previewLabel,
                style = MaterialTheme.typography.labelMedium,
                color = colors.accent,
                maxLines = 1,
                softWrap = false,
            )
            if (normalizedChapter != null) {
                Text(
                    text = normalizedChapter,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        return
    }

    LaunchedEffect(tileCache, spec.tileUrl, spec.nextTileUrl) {
        tileCache.ensureLoaded(spec.tileUrl, spec.nextTileUrl)
    }

    val aspectRatio =
        (track.width.toFloat() / track.height.toFloat())
            .coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
    val maxWidth = if (isTv) TV_PREVIEW_MAX_WIDTH else MOBILE_PREVIEW_MAX_WIDTH
    val maxHeight = if (isTv) TV_PREVIEW_MAX_HEIGHT else MOBILE_PREVIEW_MAX_HEIGHT
    val thumbHeight = (maxWidth / aspectRatio).coerceAtMost(maxHeight)
    val thumbWidth = thumbHeight * aspectRatio
    val cardPadding = if (isTv) 6.dp else 5.dp
    val labelMaxWidth = thumbWidth.coerceAtLeast(if (isTv) 160.dp else 132.dp)

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .then(positionModifier)
                .clip(PREVIEW_CARD_SHAPE)
                .background(colors.railSurface.copy(alpha = 0.94f))
                .border(1.dp, colors.accent.copy(alpha = 0.72f), PREVIEW_CARD_SHAPE)
                .padding(cardPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (isTv) 6.dp else 4.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(width = thumbWidth, height = thumbHeight)
                    .clip(PREVIEW_IMAGE_SHAPE)
                    .background(colors.cardPlaceholder),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val sheetBitmap = tileCache.bitmapFor(spec.tileUrl) ?: return@Canvas
                val dstWidth = size.width.roundToInt()
                val dstHeight = size.height.roundToInt()
                val srcRect =
                    resolveTrickplaySourceRect(
                        spec = spec,
                        track = track,
                        sheetWidthPx = sheetBitmap.width,
                        sheetHeightPx = sheetBitmap.height,
                    )
                if (dstWidth > 0 && dstHeight > 0 && srcRect != null) {
                    drawImage(
                        image = sheetBitmap,
                        srcOffset = srcRect.offset,
                        srcSize = srcRect.size,
                        dstSize = IntSize(dstWidth, dstHeight),
                    )
                }
            }
        }
        Text(
            text = previewLabel,
            style = MaterialTheme.typography.labelMedium,
            color = colors.accent,
            maxLines = 1,
            softWrap = false,
        )
        if (normalizedChapter != null) {
            Text(
                text = normalizedChapter,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.88f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = labelMaxWidth),
            )
        }
    }
}
