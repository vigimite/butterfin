package dev.butterfin.app.remote

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.butterfin.app.state.AppDestination
import dev.butterfin.app.state.AppUiState
import dev.butterfin.app.state.RemoteControlState
import dev.butterfin.app.state.saturatingAdd
import dev.butterfin.app.state.toSafeLong
import dev.butterfin.app.ui.player.buildMediaMetadata
import uniffi.butterfin_core.ItemSubtitle
import uniffi.butterfin_core.RemoteNowPlaying

private const val MS_PER_SECOND = 1_000L
private const val US_PER_MS = 1_000L
private const val MAX_DURATION_MS_FOR_US = Long.MAX_VALUE / US_PER_MS
private const val PREVIOUS_PLACEHOLDER_UID = "butterfin-remote-previous"
private const val NEXT_PLACEHOLDER_UID = "butterfin-remote-next"

internal data class RemotePlaybackSnapshot(
    val deviceId: String,
    val deviceName: String,
    val nowPlaying: RemoteNowPlaying,
    val seekBackSeconds: Int,
    val seekForwardSeconds: Int,
    val capturedAtElapsedMs: Long = SystemClock.elapsedRealtime(),
) {
    fun sameContentAs(other: RemotePlaybackSnapshot?): Boolean =
        other != null &&
            deviceId == other.deviceId &&
            deviceName == other.deviceName &&
            nowPlaying == other.nowPlaying &&
            seekBackSeconds == other.seekBackSeconds &&
            seekForwardSeconds == other.seekForwardSeconds
}

internal interface RemotePlaybackCommands {
    fun onPlay()

    fun onPause(anchorPositionMs: Long)

    fun onSeekTo(positionMs: Long)

    fun onNextTrack()

    fun onPreviousTrack()

    fun onStop()
}

internal fun resolveRemotePlaybackSnapshot(
    isTv: Boolean,
    appState: AppUiState,
    remoteState: RemoteControlState,
    capturedAtElapsedMs: Long = SystemClock.elapsedRealtime(),
): RemotePlaybackSnapshot? {
    if (isTv) return null
    val ready = (appState as? AppUiState.Ready)?.ready ?: return null
    if (ready.currentDestination is AppDestination.Player || ready.isOpeningPlayback) return null
    val target = remoteState.activeTarget ?: return null
    val nowPlaying = target.nowPlaying ?: return null
    return RemotePlaybackSnapshot(
        deviceId = target.deviceId,
        deviceName = target.deviceName,
        nowPlaying = nowPlaying,
        seekBackSeconds =
            ready.settings.seekBackSeconds
                .toInt()
                .coerceAtLeast(1),
        seekForwardSeconds =
            ready.settings.seekForwardSeconds
                .toInt()
                .coerceAtLeast(1),
        capturedAtElapsedMs = capturedAtElapsedMs,
    )
}

private data class OptimisticRemoteState(
    val itemId: String,
    val isPaused: Boolean,
    val positionMs: Long,
    val anchoredAtElapsedMs: Long,
)

private data class EffectivePlayback(
    val isPaused: Boolean,
    val durationMs: Long?,
    val anchorPosMs: Long,
    val anchorElapsedMs: Long,
) {
    fun currentPositionMs(nowElapsedMs: Long): Long {
        if (isPaused) return anchorPosMs
        val elapsed = (nowElapsedMs - anchorElapsedMs).coerceAtLeast(0L)
        return clampRemotePositionMs(saturatingAdd(anchorPosMs, elapsed), durationMs)
    }
}

@OptIn(UnstableApi::class)
internal class RemoteSessionPlayer(
    private val context: Context,
    private val commands: () -> RemotePlaybackCommands?,
    looper: Looper = Looper.getMainLooper(),
    private val clock: Clock = Clock.DEFAULT,
) : SimpleBasePlayer(looper, clock) {
    private var authoritative: RemotePlaybackSnapshot? = null
    private var optimistic: OptimisticRemoteState? = null
    private var cachedMetadataKey: MetadataCacheKey? = null
    private var cachedMetadata: MediaMetadata = MediaMetadata.EMPTY

    fun updateSnapshot(snapshot: RemotePlaybackSnapshot?) {
        authoritative = snapshot
        optimistic = null
        invalidateState()
    }

    fun clearOptimisticState() {
        if (optimistic != null) {
            optimistic = null
            invalidateState()
        }
    }

    fun clearSnapshot() {
        if (authoritative != null || optimistic != null) {
            authoritative = null
            optimistic = null
            invalidateState()
        }
    }

    override fun getState(): State {
        val current = authoritative
        if (current == null) {
            return State
                .Builder()
                .setAvailableCommands(Player.Commands.EMPTY)
                .setPlayWhenReady(false, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(STATE_IDLE)
                .setPlaylist(emptyList())
                .setCurrentMediaItemIndex(C.INDEX_UNSET)
                .setContentPositionMs(PositionSupplier.ZERO)
                .build()
        }

        val nowPlaying = current.nowPlaying
        val effective = effectivePlayback(current)
        val durationMs = effective.durationMs
        val durationUs =
            if (durationMs != null && durationMs <= MAX_DURATION_MS_FOR_US) {
                durationMs * US_PER_MS
            } else {
                C.TIME_UNSET
            }
        val isSeekable = durationMs != null
        val positionSupplier =
            if (effective.isPaused) {
                PositionSupplier.getConstant(effective.anchorPosMs)
            } else {
                PositionSupplier { effective.currentPositionMs(clock.elapsedRealtime()) }
            }

        val metadata = resolveMetadata(current)
        val currentItem =
            MediaItemData
                .Builder(nowPlaying.itemId)
                .setMediaItem(
                    MediaItem
                        .Builder()
                        .setMediaId(nowPlaying.itemId)
                        .setMediaMetadata(metadata)
                        .build(),
                ).setMediaMetadata(metadata)
                .setIsSeekable(isSeekable)
                .setDurationUs(durationUs)
                .build()

        val playlist =
            if (nowPlaying.isEpisode) {
                listOf(
                    placeholderMediaItemData(PREVIOUS_PLACEHOLDER_UID),
                    currentItem,
                    placeholderMediaItemData(NEXT_PLACEHOLDER_UID),
                )
            } else {
                listOf(currentItem)
            }

        val availableCommands =
            Player.Commands
                .Builder()
                .add(COMMAND_PLAY_PAUSE)
                .add(COMMAND_STOP)
                .add(COMMAND_GET_CURRENT_MEDIA_ITEM)
                .add(COMMAND_GET_TIMELINE)
                .add(COMMAND_GET_METADATA)
                .addIf(COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, isSeekable)
                .addIf(COMMAND_SEEK_TO_DEFAULT_POSITION, isSeekable)
                .addIf(COMMAND_SEEK_BACK, isSeekable)
                .addIf(COMMAND_SEEK_FORWARD, isSeekable)
                .addIf(COMMAND_SEEK_TO_PREVIOUS, nowPlaying.isEpisode)
                .addIf(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, nowPlaying.isEpisode)
                .addIf(COMMAND_SEEK_TO_NEXT, nowPlaying.isEpisode)
                .addIf(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, nowPlaying.isEpisode)
                .build()

        return State
            .Builder()
            .setAvailableCommands(availableCommands)
            .setPlayWhenReady(!effective.isPaused, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(STATE_READY)
            .setPlaylist(playlist)
            .setCurrentMediaItemIndex(if (nowPlaying.isEpisode) 1 else 0)
            .setContentPositionMs(positionSupplier)
            .setSeekBackIncrementMs(current.seekBackSeconds.toLong() * MS_PER_SECOND)
            .setSeekForwardIncrementMs(current.seekForwardSeconds.toLong() * MS_PER_SECOND)
            .setMaxSeekToPreviousPositionMs(Long.MAX_VALUE)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        val current = authoritative ?: return Futures.immediateVoidFuture()
        val activeCommands = commands() ?: return Futures.immediateVoidFuture()
        val nowElapsed = clock.elapsedRealtime()
        val anchorPosMs = effectivePlayback(current).currentPositionMs(nowElapsed)
        optimistic =
            OptimisticRemoteState(
                itemId = current.nowPlaying.itemId,
                isPaused = !playWhenReady,
                positionMs = anchorPosMs,
                anchoredAtElapsedMs = nowElapsed,
            )
        if (playWhenReady) {
            activeCommands.onPlay()
        } else {
            activeCommands.onPause(anchorPosMs)
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: Int,
    ): ListenableFuture<*> {
        val current = authoritative ?: return Futures.immediateVoidFuture()
        val activeCommands = commands() ?: return Futures.immediateVoidFuture()
        when (seekCommand) {
            COMMAND_SEEK_TO_PREVIOUS,
            COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            -> {
                activeCommands.onPreviousTrack()
            }

            COMMAND_SEEK_TO_NEXT,
            COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            -> {
                activeCommands.onNextTrack()
            }

            COMMAND_SEEK_BACK,
            COMMAND_SEEK_FORWARD,
            COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            COMMAND_SEEK_TO_DEFAULT_POSITION,
            -> {
                val effective = effectivePlayback(current)
                val targetMs =
                    clampRemotePositionMs(
                        positionMs = if (positionMs == C.TIME_UNSET) 0L else positionMs,
                        durationMs = effective.durationMs,
                    )
                optimistic =
                    OptimisticRemoteState(
                        itemId = current.nowPlaying.itemId,
                        isPaused = effective.isPaused,
                        positionMs = targetMs,
                        anchoredAtElapsedMs = clock.elapsedRealtime(),
                    )
                activeCommands.onSeekTo(targetMs)
            }

            else -> Unit
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        if (authoritative != null) {
            commands()?.onStop()
        }
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()

    private fun effectivePlayback(snapshot: RemotePlaybackSnapshot): EffectivePlayback {
        val nowPlaying = snapshot.nowPlaying
        val activeOptimistic = optimistic?.takeIf { it.itemId == nowPlaying.itemId }
        val durationMs = nowPlaying.durationMs?.toSafeLong()?.takeIf { it > 0L }
        return EffectivePlayback(
            isPaused = activeOptimistic?.isPaused ?: nowPlaying.isPaused,
            durationMs = durationMs,
            anchorPosMs =
                clampRemotePositionMs(
                    positionMs = activeOptimistic?.positionMs ?: nowPlaying.positionMs.toSafeLong(),
                    durationMs = durationMs,
                ),
            anchorElapsedMs = activeOptimistic?.anchoredAtElapsedMs ?: snapshot.capturedAtElapsedMs,
        )
    }

    private fun resolveMetadata(snapshot: RemotePlaybackSnapshot): MediaMetadata {
        val np = snapshot.nowPlaying
        val key =
            MetadataCacheKey(
                deviceName = snapshot.deviceName,
                itemId = np.itemId,
                title = np.title,
                subtitle = np.subtitle,
                isEpisode = np.isEpisode,
                durationMs = np.durationMs,
                imageUrl = np.imageUrl,
            )
        if (cachedMetadataKey != key) {
            cachedMetadata =
                buildMediaMetadata(
                    context = context,
                    title = np.title,
                    subtitle = np.subtitle,
                    durationMs = np.durationMs,
                    artworkUrl = np.imageUrl,
                    mediaType = if (np.isEpisode) MediaMetadata.MEDIA_TYPE_TV_SHOW else MediaMetadata.MEDIA_TYPE_MOVIE,
                    deviceName = snapshot.deviceName,
                )
            cachedMetadataKey = key
        }
        return cachedMetadata
    }

    private data class MetadataCacheKey(
        val deviceName: String,
        val itemId: String,
        val title: String,
        val subtitle: ItemSubtitle?,
        val isEpisode: Boolean,
        val durationMs: ULong?,
        val imageUrl: String?,
    )
}

@OptIn(UnstableApi::class)
private fun placeholderMediaItemData(uid: String): SimpleBasePlayer.MediaItemData =
    SimpleBasePlayer.MediaItemData
        .Builder(uid)
        .setMediaItem(MediaItem.Builder().setMediaId(uid).build())
        .setIsPlaceholder(true)
        .build()

internal fun clampRemotePositionMs(
    positionMs: Long,
    durationMs: Long?,
): Long =
    if (durationMs != null && durationMs > 0L) {
        positionMs.coerceIn(0L, durationMs)
    } else {
        positionMs.coerceAtLeast(0L)
    }
