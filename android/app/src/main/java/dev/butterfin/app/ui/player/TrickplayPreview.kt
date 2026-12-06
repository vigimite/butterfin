package dev.butterfin.app.ui.player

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
import coil3.toBitmap
import dev.butterfin.app.R
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.formatTimestampMs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.butterfin_core.TrickplayTrack
import kotlin.math.abs
import kotlin.math.roundToInt
import coil3.size.Size as CoilSize

private const val TRICKPLAY_AUTH_HEADER = "Authorization"
private const val MAX_CACHED_TILES = 3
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

@Stable
internal class TrickplayTileCache(
    private val scope: CoroutineScope,
    private val loadTile: suspend (String) -> ImageBitmap?,
) {
    private val lru = LinkedHashMap<String, ImageBitmap>(MAX_CACHED_TILES + 1, 0.75f, true)
    private val inFlight = HashMap<String, Job>()
    private var cachedTiles by mutableStateOf<Map<String, ImageBitmap>>(emptyMap())
    private var failedTiles by mutableStateOf<Set<String>>(emptySet())
    private var activeTileUrl: String? = null
    private var disposed = false

    fun bitmapFor(tileUrl: String): ImageBitmap? = cachedTiles[tileUrl]

    fun hasFailed(tileUrl: String): Boolean = tileUrl in failedTiles

    fun ensureLoaded(
        tileUrl: String,
        nextTileUrl: String?,
    ) {
        if (disposed) return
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

        touchOrFetch(tileUrl)
        if (nextTileUrl != null && nextTileUrl != tileUrl) {
            touchOrFetch(nextTileUrl)
        }
    }

    fun clear() {
        if (disposed) return
        disposed = true
        activeTileUrl = null
        val jobs = inFlight.values.toList()
        inFlight.clear()
        for (job in jobs) {
            job.cancel()
        }
        lru.clear()
        cachedTiles = emptyMap()
        failedTiles = emptySet()
    }

    private fun touchOrFetch(tileUrl: String) {
        if (lru[tileUrl] != null || tileUrl in failedTiles || tileUrl in inFlight) {
            return
        }

        val job =
            scope.launch(start = CoroutineStart.LAZY) {
                try {
                    val bitmap = loadTile(tileUrl)
                    if (disposed) return@launch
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

    private fun evictIfNeeded() {
        while (lru.size > MAX_CACHED_TILES) {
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
): ImageBitmap? =
    withContext(Dispatchers.IO) {
        try {
            var builder =
                ImageRequest
                    .Builder(appContext)
                    .data(tileUrl)
                    .size(CoilSize.ORIGINAL)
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
                val headers =
                    authHeader.takeIf { it.isNotBlank() }?.let {
                        NetworkHeaders
                            .Builder()
                            .set(TRICKPLAY_AUTH_HEADER, it)
                            .build()
                    }
                TrickplayTileCache(
                    scope = scope,
                    loadTile = { tileUrl -> fetchTrickplayTile(appContext, tileUrl, headers) },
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

@Composable
internal fun TrickplayScrubPreview(
    previewMs: Long,
    deltaMs: Long,
    playedFraction: Float,
    track: TrickplayTrack?,
    tileCache: TrickplayTileCache?,
    scrubDirection: Int,
    isTv: Boolean,
    modifier: Modifier = Modifier,
    chapterTitle: String? = null,
) {
    val colors = ButterfinTheme.colors
    val sign = if (deltaMs >= 0L) "+" else "-"
    val deltaText = formatTimestampMs(abs(deltaMs))
    val previewLabel =
        stringResource(
            R.string.player_scrub_preview,
            formatTimestampMs(previewMs),
            sign,
            deltaText,
        )
    val alignment = BiasAlignment((playedFraction * 2f - 1f).coerceIn(-1f, 1f), 0f)
    val spec = track?.let { resolveTrickplayFrame(it, previewMs, scrubDirection) }
    val normalizedChapter = chapterTitle?.takeIf { it.isNotBlank() }

    if (track == null || spec == null || tileCache == null || tileCache.hasFailed(spec.tileUrl)) {
        val pillShape = if (normalizedChapter != null) PREVIEW_CARD_SHAPE else SCRUB_PILL_SHAPE
        Box(modifier = modifier.fillMaxWidth()) {
            Column(
                modifier =
                    Modifier
                        .align(alignment)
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

    Box(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier =
                Modifier
                    .align(alignment)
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
                    if (
                        dstWidth > 0 &&
                        dstHeight > 0 &&
                        spec.srcOffset.x in 0 until sheetBitmap.width &&
                        spec.srcOffset.y in 0 until sheetBitmap.height
                    ) {
                        val clampedSrcSize =
                            IntSize(
                                width = minOf(spec.srcSize.width, sheetBitmap.width - spec.srcOffset.x),
                                height = minOf(spec.srcSize.height, sheetBitmap.height - spec.srcOffset.y),
                            )
                        drawImage(
                            image = sheetBitmap,
                            srcOffset = spec.srcOffset,
                            srcSize = clampedSrcSize,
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
}
