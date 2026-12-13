package dev.butterfin.app.ui.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.butterfin.app.R
import dev.butterfin.app.state.AppDestination
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.RemoteControlSheet
import dev.butterfin.app.state.RemoteControlState
import dev.butterfin.app.state.toSafeLong
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.MediaArtwork
import dev.butterfin.app.ui.shared.audioTrackDetail
import dev.butterfin.app.ui.shared.audioTrackTitle
import dev.butterfin.app.ui.shared.butterfinAmbientBackground
import dev.butterfin.app.ui.shared.formatTimestampMs
import dev.butterfin.app.ui.shared.itemSubtitleText
import dev.butterfin.app.ui.shared.subtitleTrackDetail
import dev.butterfin.app.ui.shared.subtitleTrackTitle
import dev.butterfin.app.ui.shared.topRoundedSheetBorder
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import uniffi.butterfin_core.RemoteNowPlaying
import uniffi.butterfin_core.RemoteSession
import uniffi.butterfin_core.SubtitleSelection
import kotlin.math.abs
import kotlin.math.roundToLong

private val REMOTE_SHEET_CORNER_RADIUS = 18.dp
private val REMOTE_SHEET_SHAPE = RoundedCornerShape(topStart = REMOTE_SHEET_CORNER_RADIUS, topEnd = REMOTE_SHEET_CORNER_RADIUS)
private val REMOTE_ROW_SHAPE = RoundedCornerShape(10.dp)
private val REMOTE_ARTWORK_SHAPE = RoundedCornerShape(6.dp)
private val REMOTE_EXPANDED_ARTWORK_SHAPE = RoundedCornerShape(14.dp)
private val SUBTLE_ICON_TINT = Color.White.copy(alpha = 0.86f)
private const val MS_PER_SECOND = 1_000L
private const val PENDING_SEEK_TIMEOUT_MS = 2_500L
private const val PENDING_SEEK_MATCH_TOLERANCE_MS = 3_000L

internal const val MOBILE_REMOTE_CAST_BUTTON_TEST_TAG = "mobile-remote-cast-button"
internal const val MOBILE_REMOTE_MINI_BAR_TEST_TAG = "mobile-remote-mini-bar"
internal const val MOBILE_REMOTE_PICKER_SHEET_TEST_TAG = "mobile-remote-picker-sheet"
internal const val MOBILE_REMOTE_CONTROLS_SHEET_TEST_TAG = "mobile-remote-controls-sheet"
internal const val MOBILE_REMOTE_TRACK_PICKER_SHEET_TEST_TAG = "mobile-remote-track-picker-sheet"

private enum class RemoteTrackPicker {
    Audio,
    Subtitles,
}

@Composable
internal fun MobileRemoteBarHost(
    dest: AppDestination,
    remoteControl: StateFlow<RemoteControlState>,
    dispatch: (AppEvent) -> Unit,
    overlays: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val showMiniBar =
        when (dest) {
            is AppDestination.Series,
            is AppDestination.Detail,
            is AppDestination.Collection,
            is AppDestination.Genre,
            AppDestination.Search,
            AppDestination.Downloads,
            -> true

            is AppDestination.Player,
            AppDestination.Home,
            AppDestination.Favorites,
            is AppDestination.Library,
            AppDestination.Settings,
            -> false
        }
    Box(modifier = Modifier.fillMaxSize()) {
        if (!showMiniBar) {
            content()
        } else {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    MobileRemoteMiniBar(
                        remoteControl = remoteControl,
                        dispatch = dispatch,
                        applyNavigationBarsPadding = true,
                    )
                },
            ) { innerPadding ->
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .consumeWindowInsets(innerPadding),
                ) {
                    content()
                }
            }
        }
        overlays()
    }
}

@Composable
internal fun MobileRemoteCastButton(
    remoteControl: StateFlow<RemoteControlState>,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.onBackground,
) {
    val state by remoteControl.collectAsStateWithLifecycle()
    val connectedName = state.activeTarget?.deviceName
    val colors = ButterfinTheme.colors
    IconButton(onClick = onClick, modifier = Modifier.testTag(MOBILE_REMOTE_CAST_BUTTON_TEST_TAG)) {
        Icon(
            imageVector = if (connectedName != null) ButterfinIcons.CastConnected else ButterfinIcons.Cast,
            contentDescription =
                if (connectedName != null) {
                    stringResource(R.string.remote_control_connected_to, connectedName)
                } else {
                    stringResource(R.string.remote_control_play_on_device)
                },
            tint = if (connectedName != null) colors.accent else tint,
        )
    }
}

@Composable
internal fun MobileRemoteMiniBar(
    remoteControl: StateFlow<RemoteControlState>,
    dispatch: (AppEvent) -> Unit,
    applyNavigationBarsPadding: Boolean = false,
) {
    val state by remoteControl.collectAsStateWithLifecycle()
    val target = state.activeTarget ?: return
    val visibleError = state.error?.takeIf { state.activeSheet == RemoteControlSheet.None }
    MobileRemoteMiniBarContent(
        target = target,
        error = visibleError,
        dispatch = dispatch,
        applyNavigationBarsPadding = applyNavigationBarsPadding,
    )
}

@Composable
private fun MobileRemoteMiniBarContent(
    target: RemoteSession,
    error: String?,
    dispatch: (AppEvent) -> Unit,
    applyNavigationBarsPadding: Boolean,
) {
    val playing = target.nowPlaying
    val colors = ButterfinTheme.colors
    val progress = remoteProgressFraction(playing)
    val sides =
        if (applyNavigationBarsPadding) WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal else WindowInsetsSides.Horizontal
    val insets =
        WindowInsets.navigationBars
            .exclude(WindowInsets.ime)
            .union(WindowInsets.displayCutout)
            .only(sides)

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(colors.railSurface)
                .windowInsetsPadding(insets)
                .testTag(MOBILE_REMOTE_MINI_BAR_TEST_TAG),
    ) {
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = colors.accent,
                trackColor = colors.subtleBorder.copy(alpha = 0.35f),
            )
        } else {
            HorizontalDivider(color = colors.subtleBorder.copy(alpha = 0.55f))
        }
        error?.let { err ->
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f))
                        .clickable { dispatch(AppEvent.DismissRemoteControlError) }
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = ButterfinIcons.Close,
                    contentDescription = stringResource(R.string.action_close),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable { dispatch(AppEvent.OpenRemoteControls) }
                    .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RemoteArtwork(
                url = playing?.imageUrl,
                iconSize = 20.dp,
                shape = REMOTE_ARTWORK_SHAPE,
                modifier = Modifier.size(40.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = playing?.title ?: target.deviceName,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle =
                    if (playing != null) {
                        formatRemoteTime(playing)?.let {
                            stringResource(R.string.remote_control_device_playing, target.deviceName, it)
                        } ?: target.deviceName
                    } else {
                        stringResource(R.string.remote_control_connected_ready)
                    }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (playing != null) {
                IconButton(onClick = { dispatch(AppEvent.RemotePlayPause) }, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = if (playing.isPaused) ButterfinIcons.Play else ButterfinIcons.Pause,
                        contentDescription = stringResource(if (playing.isPaused) R.string.action_play else R.string.action_pause),
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun MobileRemoteOverlays(
    remoteControl: StateFlow<RemoteControlState>,
    seekBackSeconds: Int,
    seekForwardSeconds: Int,
    dispatch: (AppEvent) -> Unit,
) {
    val state by remoteControl.collectAsStateWithLifecycle()
    when (state.activeSheet) {
        RemoteControlSheet.None -> Unit

        RemoteControlSheet.DevicePicker -> {
            MobileRemoteDevicePickerSheetContent(state = state, dispatch = dispatch)
        }

        RemoteControlSheet.Controls -> {
            MobileRemoteControlsSheetContent(
                state = state,
                seekBackSeconds = seekBackSeconds,
                seekForwardSeconds = seekForwardSeconds,
                dispatch = dispatch,
            )
        }
    }
}

@Composable
private fun MobileRemoteControlsSheetContent(
    state: RemoteControlState,
    seekBackSeconds: Int,
    seekForwardSeconds: Int,
    dispatch: (AppEvent) -> Unit,
) {
    val target = state.activeTarget ?: return
    val playing = target.nowPlaying
    val colors = ButterfinTheme.colors
    var trackPicker by remember { mutableStateOf<RemoteTrackPicker?>(null) }
    val dismiss = { dispatch(AppEvent.DismissRemoteSheet) }

    LaunchedEffect(playing?.itemId) {
        trackPicker = null
    }
    BackHandler {
        if (trackPicker != null) trackPicker = null else dismiss()
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .butterfinAmbientBackground(colors)
                .clickable(remember { MutableInteractionSource() }, indication = null) {}
                .testTag(MOBILE_REMOTE_CONTROLS_SHEET_TEST_TAG),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = dismiss) {
                    Icon(ButterfinIcons.ChevronDown, contentDescription = stringResource(R.string.action_close), tint = Color.White)
                }
                Row(
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(ButterfinIcons.TvShows, contentDescription = null, tint = colors.mutedText, modifier = Modifier.size(16.dp))
                    Text(
                        text = target.deviceName,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { dispatch(AppEvent.OpenRemoteDevicePicker) }) {
                    Icon(
                        imageVector = ButterfinIcons.CastConnected,
                        contentDescription = stringResource(R.string.remote_control_play_on_device),
                        tint = colors.accent,
                    )
                }
            }
            state.error?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { dispatch(AppEvent.DismissRemoteControlError) }
                            .padding(horizontal = 8.dp),
                )
            }
            if (playing != null) {
                RemoteControlsPlayingBody(
                    target = target,
                    playing = playing,
                    error = state.error,
                    seekBackSeconds = seekBackSeconds,
                    seekForwardSeconds = seekForwardSeconds,
                    dispatch = dispatch,
                    onOpenTrackPicker = { trackPicker = it },
                    modifier = Modifier.weight(1f),
                )
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
                ) {
                    RemoteArtwork(url = null, iconSize = 36.dp, shape = CircleShape, modifier = Modifier.size(80.dp))
                    Text(
                        text = target.deviceName,
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.remote_control_connected_ready),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.mutedText,
                    )
                }
            }
        }
        val activePicker = trackPicker
        if (activePicker != null && playing != null) {
            RemoteBottomSheetFrame(
                testTag = MOBILE_REMOTE_TRACK_PICKER_SHEET_TEST_TAG,
                onDismiss = { trackPicker = null },
            ) {
                RemoteTrackPickerBody(
                    picker = activePicker,
                    playing = playing,
                    onDismiss = { trackPicker = null },
                    onSelectAudio = { index ->
                        dispatch(AppEvent.RemoteSelectAudioTrack(index))
                        trackPicker = null
                    },
                    onSelectSubtitle = { selection ->
                        dispatch(AppEvent.RemoteSelectSubtitleTrack(selection))
                        trackPicker = null
                    },
                )
            }
        }
    }
}

@Composable
private fun RemoteControlsPlayingBody(
    target: RemoteSession,
    playing: RemoteNowPlaying,
    error: String?,
    seekBackSeconds: Int,
    seekForwardSeconds: Int,
    dispatch: (AppEvent) -> Unit,
    onOpenTrackPicker: (RemoteTrackPicker) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val subtitle = itemSubtitleText(playing.subtitle)
    val durationMs = playing.durationMs?.toSafeLong()?.takeIf { it > 0L }
    val serverPosMs = playing.positionMs.toSafeLong()

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val compact = maxHeight < 400.dp
        val bodyModifier =
            if (compact) {
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 4.dp)
            } else {
                Modifier.fillMaxSize().padding(vertical = 8.dp)
            }
        Column(
            modifier = bodyModifier,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 16.dp),
        ) {
            if (compact) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RemoteArtwork(
                        url = playing.imageUrl,
                        iconSize = 26.dp,
                        shape = REMOTE_ARTWORK_SHAPE,
                        modifier = Modifier.size(width = 56.dp, height = if (!playing.imageUrl.isNullOrBlank()) 82.dp else 56.dp),
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = playing.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    RemoteArtwork(
                        url = playing.imageUrl,
                        iconSize = 44.dp,
                        shape = REMOTE_EXPANDED_ARTWORK_SHAPE,
                        modifier =
                            if (!playing.imageUrl.isNullOrBlank()) {
                                Modifier.heightIn(max = 280.dp).aspectRatio(2f / 3f, matchHeightConstraintsFirst = true)
                            } else {
                                Modifier.sizeIn(maxWidth = 140.dp, maxHeight = 140.dp).aspectRatio(1f, matchHeightConstraintsFirst = true)
                            },
                    )
                }
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = playing.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.mutedText,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            RemoteSeekSection(
                itemId = playing.itemId,
                serverPosMs = serverPosMs,
                durationMs = durationMs,
                error = error,
                onSeekTo = { dispatch(AppEvent.RemoteSeekTo(it)) },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (playing.isEpisode) {
                    TransportButton(ButterfinIcons.SkipPrevious, stringResource(R.string.remote_control_previous)) {
                        dispatch(AppEvent.RemotePreviousTrack)
                    }
                }
                TransportButton(ButterfinIcons.SeekBack, stringResource(R.string.player_seek_back, seekBackSeconds)) {
                    dispatch(AppEvent.RemoteSeekBy(-seekBackSeconds.toLong() * MS_PER_SECOND))
                }
                Surface(
                    onClick = { dispatch(AppEvent.RemotePlayPause) },
                    shape = CircleShape,
                    color = colors.accent,
                    contentColor = colors.onAccent,
                    modifier = Modifier.size(if (compact) 56.dp else 64.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (playing.isPaused) ButterfinIcons.Play else ButterfinIcons.Pause,
                            contentDescription = stringResource(if (playing.isPaused) R.string.action_play else R.string.action_pause),
                            modifier = Modifier.size(if (compact) 30.dp else 34.dp),
                        )
                    }
                }
                TransportButton(ButterfinIcons.SeekForward, stringResource(R.string.player_seek_forward, seekForwardSeconds)) {
                    dispatch(AppEvent.RemoteSeekBy(seekForwardSeconds.toLong() * MS_PER_SECOND))
                }
                if (playing.isEpisode) {
                    TransportButton(ButterfinIcons.SkipNext, stringResource(R.string.remote_control_next)) {
                        dispatch(AppEvent.RemoteNextTrack)
                    }
                }
            }

            val showAudio = target.supportsAudioStreamSelection && playing.audioTracks.isNotEmpty()
            val showSubtitles = target.supportsSubtitleStreamSelection && playing.subtitleTracks.isNotEmpty()
            val subtitlesActive = playing.selectedSubtitle is SubtitleSelection.Track

            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showAudio) {
                    RemotePlayerIconButton(
                        icon = ButterfinIcons.AudioTrack,
                        contentDescription = stringResource(R.string.player_audio),
                        active = false,
                        onClick = { onOpenTrackPicker(RemoteTrackPicker.Audio) },
                    )
                }
                if (showSubtitles) {
                    RemotePlayerIconButton(
                        icon = ButterfinIcons.Subtitles,
                        contentDescription = stringResource(R.string.player_subtitles),
                        active = subtitlesActive,
                        onClick = { onOpenTrackPicker(RemoteTrackPicker.Subtitles) },
                    )
                }
                RemotePlayerIconButton(
                    icon = ButterfinIcons.Stop,
                    contentDescription = stringResource(R.string.remote_control_stop),
                    active = false,
                    onClick = { dispatch(AppEvent.RemoteStop) },
                )
            }
        }
    }
}

@Composable
private fun RemoteSeekSection(
    itemId: String,
    serverPosMs: Long,
    durationMs: Long?,
    error: String?,
    onSeekTo: (Long) -> Unit,
) {
    val colors = ButterfinTheme.colors
    var dragFraction by remember(itemId) { mutableStateOf<Float?>(null) }
    var pendingSeekMs by remember(itemId) { mutableStateOf<Long?>(null) }

    LaunchedEffect(serverPosMs, pendingSeekMs) {
        val pending = pendingSeekMs ?: return@LaunchedEffect
        if (abs(serverPosMs - pending) <= PENDING_SEEK_MATCH_TOLERANCE_MS) {
            pendingSeekMs = null
        }
    }
    LaunchedEffect(pendingSeekMs, error) {
        if (error != null) {
            pendingSeekMs = null
        } else if (pendingSeekMs != null) {
            delay(PENDING_SEEK_TIMEOUT_MS)
            pendingSeekMs = null
        }
    }

    if (durationMs != null) {
        val sliderColors =
            SliderDefaults.colors(
                thumbColor = colors.accent,
                activeTrackColor = colors.accent,
                inactiveTrackColor = colors.subtleBorder.copy(alpha = 0.55f),
            )
        val displayPosMs =
            dragFraction
                ?.takeIf { it.isFinite() }
                ?.let { (it.coerceIn(0f, 1f).toDouble() * durationMs.toDouble()).roundToLong().coerceIn(0L, durationMs) }
                ?: pendingSeekMs?.coerceIn(0L, durationMs)
                ?: serverPosMs.coerceIn(0L, durationMs)
        val sliderValue = (displayPosMs.toDouble() / durationMs.toDouble()).toFloat().coerceIn(0f, 1f)
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Slider(
                value = sliderValue,
                onValueChange = { value -> if (value.isFinite()) dragFraction = value.coerceIn(0f, 1f) },
                onValueChangeFinished = {
                    val frac = dragFraction?.takeIf { it.isFinite() } ?: return@Slider
                    val targetMs = (frac.coerceIn(0f, 1f).toDouble() * durationMs.toDouble()).roundToLong().coerceIn(0L, durationMs)
                    pendingSeekMs = targetMs
                    dragFraction = null
                    onSeekTo(targetMs)
                },
                colors = sliderColors,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(text = formatTimestampMs(displayPosMs), style = MaterialTheme.typography.labelMedium, color = colors.mutedText)
                Text(text = formatTimestampMs(durationMs), style = MaterialTheme.typography.labelMedium, color = colors.mutedText)
            }
        }
    } else if (serverPosMs > 0L) {
        Text(
            text = formatTimestampMs(serverPosMs),
            style = MaterialTheme.typography.labelMedium,
            color = colors.mutedText,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun RemoteTrackPickerBody(
    picker: RemoteTrackPicker,
    playing: RemoteNowPlaying,
    onDismiss: () -> Unit,
    onSelectAudio: (UInt) -> Unit,
    onSelectSubtitle: (SubtitleSelection) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val separator = stringResource(R.string.metadata_separator)
    val forcedLabel = stringResource(R.string.player_subtitle_forced)

    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text =
                stringResource(
                    when (picker) {
                        RemoteTrackPicker.Audio -> R.string.player_audio
                        RemoteTrackPicker.Subtitles -> R.string.player_subtitles
                    },
                ),
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDismiss) {
            Icon(ButterfinIcons.ChevronDown, contentDescription = stringResource(R.string.action_close), tint = colors.mutedText)
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 340.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        when (picker) {
            RemoteTrackPicker.Audio -> {
                for (track in playing.audioTracks) {
                    val primary = audioTrackTitle(track)
                    RemoteSelectableRow(
                        title = primary,
                        subtitle = audioTrackDetail(track, primary, separator),
                        isSelected = track.index == playing.selectedAudioIndex,
                        onClick = { onSelectAudio(track.index) },
                    )
                }
            }

            RemoteTrackPicker.Subtitles -> {
                RemoteSelectableRow(
                    title = stringResource(R.string.player_subtitles_off),
                    subtitle = null,
                    isSelected = playing.selectedSubtitle is SubtitleSelection.Off,
                    onClick = { onSelectSubtitle(SubtitleSelection.Off) },
                )
                for (track in playing.subtitleTracks) {
                    val primary = subtitleTrackTitle(track)
                    RemoteSelectableRow(
                        title = primary,
                        subtitle = subtitleTrackDetail(track, primary, forcedLabel, separator),
                        isSelected = playing.selectedSubtitle == SubtitleSelection.Track(track.index),
                        onClick = { onSelectSubtitle(SubtitleSelection.Track(track.index)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MobileRemoteDevicePickerSheetContent(
    state: RemoteControlState,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val dismiss = { dispatch(AppEvent.DismissRemoteSheet) }
    BackHandler(onBack = dismiss)

    RemoteBottomSheetFrame(testTag = MOBILE_REMOTE_PICKER_SHEET_TEST_TAG, onDismiss = dismiss) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.remote_control_play_on_device),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = { dispatch(AppEvent.RefreshRemoteSessions) }, enabled = !state.isLoadingSessions) {
                if (state.isLoadingSessions) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.accent)
                } else {
                    Icon(ButterfinIcons.Replay, contentDescription = stringResource(R.string.action_refresh), tint = colors.mutedText)
                }
            }
        }
        state.error?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            RemoteSelectableRow(
                title = stringResource(R.string.remote_control_this_device),
                subtitle = stringResource(R.string.remote_control_this_device_desc),
                isSelected = state.activeTarget == null,
                leadingIcon = ButterfinIcons.Devices,
            ) { dispatch(AppEvent.SelectRemoteDevice(null)) }
            if (state.isLoadingSessions && state.availableSessions.isEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.accent)
                    Text(
                        text = stringResource(R.string.remote_control_loading_devices),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.mutedText,
                    )
                }
            } else if (state.availableSessions.isEmpty() && state.error == null) {
                Text(
                    text = stringResource(R.string.remote_control_no_devices),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.mutedText,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                )
            } else {
                for (session in state.availableSessions) {
                    val subtitle =
                        session.nowPlaying?.title?.let { title ->
                            if (session.clientName.isNotBlank()) {
                                stringResource(R.string.remote_control_device_playing, session.clientName, title)
                            } else {
                                title
                            }
                        } ?: session.clientName
                    RemoteSelectableRow(
                        title = session.deviceName,
                        subtitle = subtitle,
                        isSelected = state.activeTarget?.deviceId == session.deviceId,
                        leadingIcon = ButterfinIcons.TvShows,
                    ) { dispatch(AppEvent.SelectRemoteDevice(session.deviceId)) }
                }
            }
        }
    }
}

@Composable
private fun RemoteBottomSheetFrame(
    testTag: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = ButterfinTheme.colors
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.56f))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
                .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
                .testTag(testTag),
    ) {
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .clip(REMOTE_SHEET_SHAPE)
                    .background(colors.railSurface)
                    .topRoundedSheetBorder(colors.subtleBorder.copy(alpha = 0.65f), REMOTE_SHEET_CORNER_RADIUS)
                    .clickable(remember { MutableInteractionSource() }, indication = null) {}
                    .windowInsetsPadding(
                        WindowInsets.navigationBars
                            .union(WindowInsets.displayCutout)
                            .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                    ).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun RemoteArtwork(
    url: String?,
    iconSize: Dp,
    shape: Shape,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    if (!url.isNullOrBlank()) {
        MediaArtwork(
            url = url,
            contentDescription = "",
            crossfadeMs = 0,
            compactPlaceholder = true,
            modifier = modifier.clip(shape),
        )
    } else {
        Box(
            modifier = modifier.clip(shape).background(colors.accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(ButterfinIcons.CastConnected, contentDescription = null, tint = colors.accent, modifier = Modifier.size(iconSize))
        }
    }
}

@Composable
private fun TransportButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(icon, contentDescription = contentDescription, tint = Color.White, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun RemotePlayerIconButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val activeBorder = remember(colors.accent) { BorderStroke(1.dp, colors.accent.copy(alpha = 0.48f)) }
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (active) colors.accent.copy(alpha = 0.16f) else Color.Transparent,
        contentColor = if (active) colors.accent else SUBTLE_ICON_TINT,
        border = if (active) activeBorder else null,
        modifier = Modifier.size(44.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun RemoteSelectableRow(
    title: String,
    subtitle: String?,
    isSelected: Boolean,
    leadingIcon: ImageVector? = null,
    onClick: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    Surface(
        onClick = onClick,
        shape = REMOTE_ROW_SHAPE,
        color = if (isSelected) colors.accent.copy(alpha = 0.14f) else Color.Transparent,
        contentColor = Color.White,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = if (isSelected) colors.accent else colors.mutedText,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isSelected) colors.accent else Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (isSelected) {
                Icon(ButterfinIcons.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
            } else {
                Spacer(modifier = Modifier.size(18.dp))
            }
        }
    }
}

private fun remoteProgressFraction(nowPlaying: RemoteNowPlaying?): Float? {
    val dur = nowPlaying?.durationMs?.toSafeLong() ?: return null
    if (dur <= 0L) return null
    val pos = nowPlaying.positionMs.toSafeLong()
    return (pos.toDouble() / dur.toDouble()).toFloat().coerceIn(0f, 1f)
}

@Composable
private fun formatRemoteTime(nowPlaying: RemoteNowPlaying): String? {
    val pos = nowPlaying.positionMs.toSafeLong()
    val dur = nowPlaying.durationMs?.toSafeLong()
    return when {
        dur != null && dur > 0L -> stringResource(R.string.remote_control_time_progress, formatTimestampMs(pos), formatTimestampMs(dur))
        pos > 0L -> formatTimestampMs(pos)
        else -> null
    }
}
