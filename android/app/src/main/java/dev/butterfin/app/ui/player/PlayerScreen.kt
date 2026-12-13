package dev.butterfin.app.ui.player

import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import dev.butterfin.app.PipAction
import dev.butterfin.app.PlayerPipState
import dev.butterfin.app.R
import dev.butterfin.app.state.AnchorBounds
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DEFAULT_SEGMENT_SKIP_PREFERENCES
import dev.butterfin.app.state.DEFAULT_SUBTITLE_STYLE
import dev.butterfin.app.state.LanguageSettingsState
import dev.butterfin.app.state.RemotePlaystateAction
import dev.butterfin.app.state.RemoteSubtitleSearchState
import dev.butterfin.app.state.RemoteSubtitleSource
import dev.butterfin.app.state.canDismissRemoteSubtitleSearch
import dev.butterfin.app.ui.shared.AnchorBoundsRef
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.RemoteSubtitlesOverlay
import dev.butterfin.app.ui.shared.captureAnchorBounds
import dev.butterfin.app.ui.shared.computePlaybackEndsAtEpochMs
import dev.butterfin.app.ui.shared.currentDisplayLocale
import dev.butterfin.app.ui.shared.formatClockTime
import dev.butterfin.app.ui.shared.formatTimestampMs
import dev.butterfin.app.ui.shared.itemSubtitleText
import dev.butterfin.app.ui.shared.requestFocusSafely
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.collectLatest
import uniffi.butterfin_core.AudioNormalizationMode
import uniffi.butterfin_core.MatchFrameRateMode
import uniffi.butterfin_core.PlaybackChapter
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.SegmentSkipPreferences
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.SubtitleStyle
import uniffi.butterfin_core.TimeFormatPreference
import uniffi.butterfin_core.TrickplayTrack
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.material3.Icon as M3Icon
import androidx.compose.material3.Surface as M3Surface
import androidx.tv.material3.Icon as TvIcon
import androidx.tv.material3.Text as TvText

private const val TIMELINE_MS_PER_SECOND = 1_000L
private const val ENDS_AT_MS_PER_MINUTE = 60_000L
private const val ENDS_AT_MIN_CLOCK_DELAY_MS = 250L
private const val ENDS_AT_JITTER_DEADBAND_MS = 2_000L
private val PLAYBACK_ERROR_CARD_SHAPE = RoundedCornerShape(12.dp)
private val PLAYBACK_ERROR_BUTTON_SHAPE = RoundedCornerShape(999.dp)
private val PLAYBACK_ERROR_FOCUSED_BORDER =
    Border(BorderStroke(2.dp, Color.White), shape = PLAYBACK_ERROR_BUTTON_SHAPE)
private val RELOAD_ERROR_SHAPE = RoundedCornerShape(8.dp)
private val TIMELINE_BAR_SHAPE = RoundedCornerShape(10.dp)
private val PLAYER_ICON_FOCUSED_BORDER = Border(BorderStroke(2.dp, Color.White), shape = CircleShape)
private val TOP_BAR_SCRIM_BRUSH =
    Brush.verticalGradient(
        colors = listOf(Color.Black.copy(alpha = 0.84f), Color.Transparent),
    )
private val BOTTOM_HUD_SCRIM_BRUSH =
    Brush.verticalGradient(
        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.90f)),
    )
private val MOBILE_HUD_SCRIM_COLOR = Color.Black.copy(alpha = 0.28f)
private val MOBILE_CENTER_SECONDARY_FILL = Color.Black.copy(alpha = 0.44f)
private val MOBILE_CENTER_SECONDARY_BORDER = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.14f))
private val MOBILE_SUBTLE_ICON_TINT = Color.White.copy(alpha = 0.86f)
internal const val MOBILE_PLAYER_HUD_SCRIM_TEST_TAG = "mobile-player-hud-scrim"
internal const val MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG = "mobile-player-center-controls"
internal const val PLAYER_BOTTOM_HUD_TEST_TAG = "player-bottom-hud"
internal const val PLAYER_BUFFERING_INDICATOR_TEST_TAG = "player-buffering-indicator"
internal const val PLAYER_OPTIONS_BADGE_TEST_TAG = "player-options-badge"
internal const val PLAYER_ENDS_AT_TEST_TAG = "player-ends-at"
internal const val PLAYER_DOWNLOADED_BADGE_TEST_TAG = "player-downloaded-badge"
private val OPTIONS_BADGE_SHAPE = RoundedCornerShape(999.dp)
private val EMPTY_REMOTE_PLAYSTATE_EVENTS: SharedFlow<RemotePlaystateAction> = MutableSharedFlow()

val LocalRemotePlaystateEvents =
    staticCompositionLocalOf<SharedFlow<RemotePlaystateAction>> {
        EMPTY_REMOTE_PLAYSTATE_EVENTS
    }

private enum class MobileButtonTone {
    Standard,
    CenterOverlay,
    Subtle,
}

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    plan: PlaybackPlan,
    isReloading: Boolean,
    reloadError: String?,
    isTv: Boolean,
    dispatch: (AppEvent) -> Unit,
    seekBackSeconds: Int = DEFAULT_SEEK_BACK_SECONDS,
    seekForwardSeconds: Int = DEFAULT_SEEK_FORWARD_SECONDS,
    subtitleStyle: SubtitleStyle = DEFAULT_SUBTITLE_STYLE,
    segmentSkipPreferences: SegmentSkipPreferences = DEFAULT_SEGMENT_SKIP_PREFERENCES,
    autoPlayNextEpisode: Boolean = true,
    matchFrameRateMode: MatchFrameRateMode = MatchFrameRateMode.OFF,
    defaultAudioOffsetMs: Int = 0,
    audioNormalizationMode: AudioNormalizationMode = AudioNormalizationMode.OFF,
    timeFormat: TimeFormatPreference = TimeFormatPreference.SYSTEM,
    onPlaybackActiveChanged: (Boolean) -> Unit = {},
    isInPictureInPictureMode: Boolean = false,
    shouldSuppressAutoPauseOnStop: () -> Boolean = { false },
    onPipStateChanged: (PlayerPipState) -> Unit = {},
    onRegisterPipHandlers: (((PipAction) -> Unit)?, (() -> Unit)?) -> Unit = { _, _ -> },
    remoteSubtitleSearch: RemoteSubtitleSearchState? = null,
    languageSettings: LanguageSettingsState = LanguageSettingsState(),
    remotePlaystateEvents: SharedFlow<RemotePlaystateAction> = LocalRemotePlaystateEvents.current,
) {
    val isRemoteSubtitleSearchOpen =
        remoteSubtitleSearch != null &&
            remoteSubtitleSearch.source == RemoteSubtitleSource.Player &&
            remoteSubtitleSearch.itemId == plan.itemId
    val controller =
        rememberPlayerController(
            plan = plan,
            isReloading = isReloading,
            dispatch = dispatch,
            reloadError = reloadError,
            seekBackSeconds = seekBackSeconds,
            seekForwardSeconds = seekForwardSeconds,
            segmentSkipPreferences = segmentSkipPreferences,
            autoPlayNextEpisode = autoPlayNextEpisode,
            isTv = isTv,
            matchFrameRateMode = matchFrameRateMode,
            defaultAudioOffsetMs = defaultAudioOffsetMs,
            audioNormalizationMode = audioNormalizationMode,
            onPlaybackActiveChanged = onPlaybackActiveChanged,
            shouldSuppressAutoPauseOnStop = shouldSuppressAutoPauseOnStop,
            isRemoteSubtitleSearchOpen = isRemoteSubtitleSearchOpen,
        )
    LaunchedEffect(controller, remotePlaystateEvents) {
        remotePlaystateEvents.collect { action ->
            controller.handleRemotePlaystate(action)
        }
    }
    PlayerScreenContent(
        plan = plan,
        controller = controller,
        isReloading = isReloading,
        reloadError = reloadError,
        isTv = isTv,
        seekBackSeconds = seekBackSeconds,
        seekForwardSeconds = seekForwardSeconds,
        subtitleStyle = subtitleStyle,
        timeFormat = timeFormat,
        isInPictureInPictureMode = isInPictureInPictureMode,
        onPipStateChanged = onPipStateChanged,
        onRegisterPipHandlers = onRegisterPipHandlers,
        remoteSubtitleSearch = remoteSubtitleSearch,
        languageSettings = languageSettings,
    )
}

@OptIn(UnstableApi::class)
@Composable
internal fun PlayerScreenContent(
    plan: PlaybackPlan,
    controller: PlayerController,
    isReloading: Boolean,
    reloadError: String?,
    isTv: Boolean,
    seekBackSeconds: Int = DEFAULT_SEEK_BACK_SECONDS,
    seekForwardSeconds: Int = DEFAULT_SEEK_FORWARD_SECONDS,
    subtitleStyle: SubtitleStyle = DEFAULT_SUBTITLE_STYLE,
    timeFormat: TimeFormatPreference = TimeFormatPreference.SYSTEM,
    isInPictureInPictureMode: Boolean = false,
    onPipStateChanged: (PlayerPipState) -> Unit = {},
    onRegisterPipHandlers: (((PipAction) -> Unit)?, (() -> Unit)?) -> Unit = { _, _ -> },
    nowMsProvider: () -> Long = System::currentTimeMillis,
    remoteSubtitleSearch: RemoteSubtitleSearchState? = null,
    languageSettings: LanguageSettingsState = LanguageSettingsState(),
) {
    val hudState = controller.hudState
    val colors = ButterfinTheme.colors
    val trickplayCache =
        rememberTrickplayTileCache(
            sessionKey = plan.playSessionId,
            track = plan.trickplay,
            authHeader = plan.authHeader,
        )

    val infoFocus = remember { FocusRequester() }
    val timelineFocus = remember { FocusRequester() }
    val playPauseFocus = remember { FocusRequester() }
    val lastTransportFocus = remember { FocusRequester() }
    val chaptersFocus = remember { FocusRequester() }
    val qualityFocus = remember { FocusRequester() }
    val audioFocus = remember { FocusRequester() }
    val subtitlesFocus = remember { FocusRequester() }
    val optionsFocus = remember { FocusRequester() }
    val skipPillFocus = remember { FocusRequester() }
    val upNextPlayFocus = remember { FocusRequester() }
    val upNextCancelFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }

    val displayedPlaybackError =
        if (hudState.playbackError != null && !isReloading) {
            reloadError ?: hudState.playbackError
        } else {
            null
        }
    var isTouchLocked by remember { mutableStateOf(false) }
    var isGestureHorizontalScrubbing by remember { mutableStateOf(false) }
    val brightnessMemory = remember { BrightnessOverrideMemory() }
    val inPip = !isTv && isInPictureInPictureMode
    val touchLocked = !isTv && !inPip && isTouchLocked
    val playerRemoteSubtitleSearch =
        remoteSubtitleSearch?.takeIf {
            !inPip &&
                !touchLocked &&
                it.source == RemoteSubtitleSource.Player &&
                it.itemId == plan.itemId
        }
    val activeSyncAdjuster = hudState.activeSyncAdjuster.takeIf { !inPip && !touchLocked && playerRemoteSubtitleSearch == null }
    val showHud = hudState.showHud && !inPip && !touchLocked && activeSyncAdjuster == null
    val activePicker =
        hudState.activePicker.takeIf {
            !inPip &&
                !touchLocked &&
                !isReloading &&
                activeSyncAdjuster == null &&
                playerRemoteSubtitleSearch == null
        }
    val upNextState = hudState.upNextState
    val showUpNext =
        !inPip &&
            !touchLocked &&
            upNextState != null &&
            hudState.activePicker == null &&
            hudState.activeSyncAdjuster == null &&
            playerRemoteSubtitleSearch == null &&
            !hudState.isScrubbing &&
            hudState.playbackError == null &&
            !isReloading
    val activeSegment = hudState.activeSegment
    val showSkipPill =
        !inPip &&
            !touchLocked &&
            !showUpNext &&
            activeSegment != null &&
            hudState.activePicker == null &&
            hudState.activeSyncAdjuster == null &&
            playerRemoteSubtitleSearch == null &&
            !hudState.isScrubbing &&
            hudState.playbackError == null &&
            !isReloading
    val autoSkippedNotice = hudState.autoSkippedNotice
    val showAutoSkippedNotice =
        !inPip &&
            !touchLocked &&
            !showUpNext &&
            !showSkipPill &&
            autoSkippedNotice != null &&
            hudState.activePicker == null &&
            hudState.activeSyncAdjuster == null &&
            playerRemoteSubtitleSearch == null &&
            !hudState.isScrubbing &&
            hudState.playbackError == null &&
            !isReloading
    val currentShowUpNext by rememberUpdatedState(showUpNext)
    val currentShowSkipPill by rememberUpdatedState(showSkipPill)

    LaunchedEffect(controller, playerRemoteSubtitleSearch != null) {
        controller.setRemoteSubtitleSearchOpen(playerRemoteSubtitleSearch != null)
    }

    LaunchedEffect(inPip) {
        if (inPip) {
            isTouchLocked = false
            isGestureHorizontalScrubbing = false
            controller.cancelScrub()
            controller.setSpeedHoldBoost(false)
            controller.closeSyncAdjuster()
            controller.closePicker()
            if (canDismissRemoteSubtitleSearch(remoteSubtitleSearch)) {
                controller.dismissRemoteSubtitleSearch()
            }
            controller.hideHud()
        }
    }

    if (!isTv) {
        val context = LocalContext.current
        val view = LocalView.current
        val lifecycleOwner = LocalLifecycleOwner.current
        val currentOnPipStateChanged = rememberUpdatedState(onPipStateChanged)
        val currentOnRegisterPipHandlers = rememberUpdatedState(onRegisterPipHandlers)

        LaunchedEffect(controller.isTouchScrubbing, inPip, touchLocked) {
            if (!controller.isTouchScrubbing || inPip || touchLocked) {
                isGestureHorizontalScrubbing = false
            }
        }

        DisposableEffect(context, view, lifecycleOwner, inPip) {
            val window = context.findActivityWindow()
            if (window == null) {
                onDispose {}
            } else {
                val insetsController = WindowCompat.getInsetsController(window, view)
                if (!inPip) {
                    val previousBehavior = insetsController.systemBarsBehavior
                    val previousCutoutMode = applyFullscreenCutoutModeIfNeeded(window)

                    fun applyImmersiveFullscreen() {
                        insetsController.systemBarsBehavior =
                            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        insetsController.hide(WindowInsetsCompat.Type.systemBars())
                    }

                    applyImmersiveFullscreen()
                    val observer =
                        LifecycleEventObserver { _, event ->
                            if (event == Lifecycle.Event.ON_RESUME) {
                                applyImmersiveFullscreen()
                            }
                        }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                        insetsController.show(WindowInsetsCompat.Type.systemBars())
                        insetsController.systemBarsBehavior =
                            if (previousBehavior >= 0) {
                                previousBehavior
                            } else {
                                WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
                            }
                        if (previousCutoutMode != null) {
                            restoreDisplayCutoutModeIfNeeded(window, previousCutoutMode)
                        }
                    }
                } else {
                    insetsController.show(WindowInsetsCompat.Type.systemBars())
                    onDispose {}
                }
            }
        }

        DisposableEffect(context) {
            brightnessMemory.initialBrightness = readWindowBrightnessOverride(context)
            onDispose {
                if (brightnessMemory.modified) {
                    val original = brightnessMemory.initialBrightness
                    if (original != null) {
                        setWindowBrightnessOverride(context, original)
                    }
                }
            }
        }

        LaunchedEffect(context, inPip) {
            if (brightnessMemory.modified) {
                val target =
                    if (inPip) {
                        brightnessMemory.initialBrightness
                    } else {
                        brightnessMemory.overrideBrightness
                    }
                if (target != null) {
                    setWindowBrightnessOverride(context, target)
                }
            }
        }

        DisposableEffect(controller) {
            val actionHandler: (PipAction) -> Unit = { action ->
                when (action) {
                    PipAction.SeekBack -> controller.seekBack(showHud = false)
                    PipAction.TogglePlayPause -> controller.togglePlayPause(showHud = false)
                    PipAction.SeekForward -> controller.seekForward(showHud = false)
                }
            }
            currentOnRegisterPipHandlers.value(actionHandler, controller::finish)
            onDispose {
                currentOnRegisterPipHandlers.value(null, null)
                currentOnPipStateChanged.value(PlayerPipState())
            }
        }

        val currentVideoSize = controller.videoSize
        LaunchedEffect(
            controller,
            hudState.isPlaying,
            currentVideoSize,
            seekBackSeconds,
            seekForwardSeconds,
        ) {
            currentOnPipStateChanged.value(
                PlayerPipState(
                    inPlayer = true,
                    isPlaying = hudState.isPlaying,
                    videoWidth = currentVideoSize.width,
                    videoHeight = currentVideoSize.height,
                    pixelWidthHeightRatio = currentVideoSize.pixelWidthHeightRatio,
                    seekBackSeconds = seekBackSeconds,
                    seekForwardSeconds = seekForwardSeconds,
                ),
            )
        }
    }

    BackHandler(enabled = !inPip) {
        when {
            touchLocked -> {
                isTouchLocked = false
                controller.bumpHud()
            }

            hudState.activeSyncAdjuster != null -> {
                controller.closeSyncAdjuster()
            }

            hudState.activePicker != null -> {
                controller.closePicker()
            }

            hudState.isScrubbing -> {
                controller.cancelScrub()
            }

            !hudState.showHud && showUpNext -> {
                controller.dismissUpNext()
            }

            !hudState.showHud && showSkipPill -> {
                controller.dismissActiveSegment()
            }

            else -> {
                controller.finish()
            }
        }
    }

    LaunchedEffect(reloadError) {
        if (reloadError != null) {
            controller.bumpHud()
        }
    }

    var wasHudVisible by remember { mutableStateOf(false) }
    var wasPlaybackErrorVisible by remember { mutableStateOf(false) }
    var previousPicker by remember { mutableStateOf<PlayerPicker?>(null) }
    var activePickerAnchor by remember { mutableStateOf<AnchorBounds?>(null) }
    var upNextHadFocus by remember { mutableStateOf(false) }
    var skipPillHadFocus by remember { mutableStateOf(false) }
    var retryHadFocus by remember { mutableStateOf(false) }
    val currentShowPlaybackError by rememberUpdatedState(displayedPlaybackError != null)
    val onOpenPicker =
        remember(controller) {
            { picker: PlayerPicker, anchor: AnchorBounds? ->
                activePickerAnchor = anchor
                controller.openPicker(picker)
            }
        }

    LaunchedEffect(hudState.activePicker) {
        if (hudState.activePicker == null) {
            activePickerAnchor = null
        }
    }

    LaunchedEffect(
        hudState.showHud,
        hudState.activePicker,
        hudState.activeSyncAdjuster,
        playerRemoteSubtitleSearch != null,
        displayedPlaybackError != null,
        showUpNext,
        upNextState?.episode?.id,
        showSkipPill,
        activeSegment?.id,
        isTv,
    ) {
        if (!isTv) return@LaunchedEffect

        val prevHud = wasHudVisible
        val prevError = wasPlaybackErrorVisible
        val prevPicker = previousPicker
        val hasPlaybackError = displayedPlaybackError != null
        wasHudVisible = hudState.showHud
        wasPlaybackErrorVisible = hasPlaybackError
        previousPicker = hudState.activePicker

        if (
            hudState.activePicker != null ||
            hudState.activeSyncAdjuster != null ||
            playerRemoteSubtitleSearch != null
        ) {
            return@LaunchedEffect
        }

        if (!hudState.showHud) {
            retryHadFocus = false
            if (showUpNext) {
                skipPillHadFocus = false
                if (!upNextHadFocus && !upNextPlayFocus.requestFocusSafely()) {
                    withFrameNanos {}
                    if (!upNextHadFocus) {
                        upNextPlayFocus.requestFocusSafely()
                    }
                }
            } else if (showSkipPill) {
                upNextHadFocus = false
                if (!skipPillFocus.requestFocusSafely()) {
                    withFrameNanos {}
                    skipPillFocus.requestFocusSafely()
                }
            } else {
                upNextHadFocus = false
                skipPillHadFocus = false
            }
            return@LaunchedEffect
        }

        if (prevPicker != null) {
            when (prevPicker) {
                PlayerPicker.Chapters -> {
                    if (!chaptersFocus.requestFocusSafely()) {
                        qualityFocus.requestFocusSafely()
                    }
                }

                PlayerPicker.Quality -> {
                    qualityFocus.requestFocusSafely()
                }

                PlayerPicker.Audio -> {
                    audioFocus.requestFocusSafely()
                }

                PlayerPicker.Subtitles -> {
                    subtitlesFocus.requestFocusSafely()
                }

                PlayerPicker.Options -> {
                    optionsFocus.requestFocusSafely()
                }
            }
        } else if (hasPlaybackError && !prevError) {
            if (!retryFocus.requestFocusSafely()) {
                withFrameNanos {}
                retryFocus.requestFocusSafely()
            }
        } else if (!prevHud) {
            val target = if (hasPlaybackError) retryFocus else timelineFocus
            if (!target.requestFocusSafely()) {
                withFrameNanos {}
                target.requestFocusSafely()
            }
        } else if (
            (!hasPlaybackError && retryHadFocus) ||
            (!showUpNext && upNextHadFocus) ||
            (!showSkipPill && skipPillHadFocus)
        ) {
            retryHadFocus = false
            upNextHadFocus = false
            skipPillHadFocus = false
            if (!timelineFocus.requestFocusSafely()) {
                withFrameNanos {}
                timelineFocus.requestFocusSafely()
            }
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onPreviewKeyEvent(controller::handleKeyEvent),
    ) {
        ContentFrame(
            player = controller.player,
            modifier = Modifier.fillMaxSize(),
            surfaceType = SURFACE_TYPE_SURFACE_VIEW,
            contentScale = hudState.aspectMode.toContentScale(),
        )

        PlayerSubtitleOverlay(
            cueHolder = controller.subtitleCues,
            style = subtitleStyle,
            isTv = isTv,
            hudVisible = showHud,
            compact = inPip,
            bottomOverlayClearance =
                if (activeSyncAdjuster != null) {
                    if (isTv) 196.dp else 188.dp
                } else {
                    0.dp
                },
            modifier = Modifier.fillMaxSize(),
        )

        val isBuffering = hudState.isBuffering || isReloading
        val showMobileHudScrim =
            !isTv &&
                showHud &&
                activePicker == null &&
                playerRemoteSubtitleSearch == null
        val showMobileCenterTransport =
            showMobileHudScrim &&
                displayedPlaybackError == null &&
                !hudState.isScrubbing &&
                !(showUpNext && upNextState.isPlaybackEnded)

        if (showMobileHudScrim) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(MOBILE_HUD_SCRIM_COLOR)
                        .testTag(MOBILE_PLAYER_HUD_SCRIM_TEST_TAG),
            )
        }

        if (!isTv && !inPip && !touchLocked) {
            MobilePlayerGestureLayer(
                isPlaying = hudState.isPlaying,
                isSpeedBoostActive = controller.isSpeedBoostActive,
                gesturesEnabled =
                    (isGestureHorizontalScrubbing || (!controller.isTouchScrubbing && !hudState.isScrubbing)) &&
                        hudState.activePicker == null &&
                        hudState.activeSyncAdjuster == null &&
                        playerRemoteSubtitleSearch == null &&
                        hudState.playbackError == null,
                seekBackSeconds = seekBackSeconds,
                seekForwardSeconds = seekForwardSeconds,
                brightnessMemory = brightnessMemory,
                currentPositionMs = controller::currentPositionMs,
                durationMs = controller::effectiveDurationMs,
                onSingleTap = controller::toggleHudVisibility,
                onDoubleTapSeek = { deltaMs -> controller.seekBy(deltaMs, showHud = false) },
                onBeginHorizontalSeek = { targetMs ->
                    isGestureHorizontalScrubbing = true
                    controller.beginTouchScrub(targetMs)
                },
                onUpdateHorizontalSeek = controller::updateTouchScrub,
                onCommitHorizontalSeek = {
                    isGestureHorizontalScrubbing = false
                    controller.commitPendingScrub()
                },
                onCancelHorizontalSeek = {
                    isGestureHorizontalScrubbing = false
                    controller.cancelScrub()
                },
                onSpeedHoldChange = controller::setSpeedHoldBoost,
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (
            isTv &&
            !hudState.showHud &&
            hudState.activePicker == null &&
            hudState.activeSyncAdjuster == null &&
            playerRemoteSubtitleSearch == null &&
            !showSkipPill &&
            !showUpNext
        ) {
            HiddenHudFocusSink()
        }

        if (!inPip && isBuffering && displayedPlaybackError == null && !showMobileCenterTransport) {
            CircularProgressIndicator(
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .testTag(PLAYER_BUFFERING_INDICATOR_TEST_TAG),
                color = colors.accent,
            )
        }

        if (!inPip && displayedPlaybackError != null) {
            PlaybackErrorCard(
                message = displayedPlaybackError,
                isTv = isTv,
                onRetry = controller::retryPlayback,
                modifier = Modifier.align(Alignment.Center),
                retryModifier =
                    if (isTv) {
                        Modifier
                            .focusRequester(retryFocus)
                            .onFocusChanged { state ->
                                if (state.isFocused) {
                                    retryHadFocus = true
                                } else if (currentShowPlaybackError) {
                                    retryHadFocus = false
                                }
                            }.focusProperties {
                                up = infoFocus
                                down = timelineFocus
                                left = FocusRequester.Cancel
                                right = FocusRequester.Cancel
                            }
                    } else {
                        Modifier
                    },
            )
        }

        if (showHud) {
            PlayerTopBar(
                plan = plan,
                timeline = controller.timeline,
                playbackSpeed = controller.effectivePlaybackSpeed().multiplier,
                isPlaying = hudState.isPlaying,
                isActive = controller.isLifecycleStarted,
                timeFormat = timeFormat,
                nowMsProvider = nowMsProvider,
                showStatsForNerds = hudState.showStatsForNerds,
                isTv = isTv,
                infoFocus = infoFocus,
                timelineFocus = timelineFocus,
                floatingActionFocus =
                    when {
                        displayedPlaybackError != null -> retryFocus
                        showUpNext -> upNextPlayFocus
                        showSkipPill -> skipPillFocus
                        else -> null
                    },
                onBack = controller::finish,
                onLockControls = {
                    controller.closeSyncAdjuster()
                    controller.closePicker()
                    controller.commitPendingScrub()
                    controller.setSpeedHoldBoost(false)
                    controller.hideHud()
                    isTouchLocked = true
                },
                onToggleStats = controller::toggleStatsForNerds,
                modifier = Modifier.align(Alignment.TopCenter),
            )

            if (showMobileCenterTransport) {
                MobileCenterTransportControls(
                    hasPrevious = plan.previousEpisode != null,
                    hasNext = plan.nextEpisode != null,
                    isPlaying = hudState.isPlaying,
                    playWhenReady = hudState.playWhenReady,
                    isBuffering = hudState.isBuffering,
                    isReloading = isReloading,
                    seekBackSeconds = seekBackSeconds,
                    seekForwardSeconds = seekForwardSeconds,
                    onPreviousEpisode = controller::switchToPreviousEpisode,
                    onSeekBack = controller::seekBack,
                    onTogglePlayPause = controller::togglePlayPause,
                    onSeekForward = controller::seekForward,
                    onNextEpisode = controller::switchToNextEpisode,
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            PlayerBottomHud(
                plan = plan,
                hudState = hudState,
                timeline = controller.timeline,
                trickplayCache = trickplayCache,
                reloadError = reloadError,
                isTv = isTv,
                seekBackSeconds = seekBackSeconds,
                seekForwardSeconds = seekForwardSeconds,
                infoFocus = infoFocus,
                errorRetryFocus = if (displayedPlaybackError != null) retryFocus else null,
                timelineFocus = timelineFocus,
                playPauseFocus = playPauseFocus,
                lastTransportFocus = lastTransportFocus,
                chaptersFocus = chaptersFocus,
                qualityFocus = qualityFocus,
                audioFocus = audioFocus,
                subtitlesFocus = subtitlesFocus,
                optionsFocus = optionsFocus,
                onStepScrub = controller::stepScrub,
                onBeginTouchScrub = controller::beginTouchScrub,
                onUpdateTouchScrub = controller::updateTouchScrub,
                onCommitScrub = { controller.commitPendingScrub() },
                onCancelScrub = controller::cancelScrub,
                onTimelineActivate = controller::onTimelineActivate,
                onPreviousEpisode = controller::switchToPreviousEpisode,
                onSeekBack = controller::seekBack,
                onTogglePlayPause = controller::togglePlayPause,
                onSeekForward = controller::seekForward,
                onNextEpisode = controller::switchToNextEpisode,
                onOpenPicker = onOpenPicker,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        val displayedUpNext = upNextState?.takeIf { showUpNext && (isTv || !showHud || it.isPlaybackEnded) }
        val displayedSegment = activeSegment.takeIf { showSkipPill }
        val displayedNotice = autoSkippedNotice.takeIf { showAutoSkippedNotice }
        if (displayedUpNext != null || displayedSegment != null || displayedNotice != null) {
            val mobileShowHudBottomClearance =
                if (reloadError != null && hudState.playbackError == null) {
                    116.dp + 44.dp
                } else {
                    116.dp
                }
            val bottomEndOverlayModifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .then(
                        if (isTv) {
                            Modifier
                        } else {
                            Modifier
                                .windowInsetsPadding(
                                    WindowInsets.displayCutout.only(WindowInsetsSides.Bottom + WindowInsetsSides.End),
                                ).navigationBarsPadding()
                        },
                    ).padding(
                        start = if (isTv) 48.dp else 16.dp,
                        end = if (isTv) 48.dp else 16.dp,
                        bottom =
                            when {
                                isTv && showHud -> 168.dp
                                isTv -> 44.dp
                                showHud -> mobileShowHudBottomClearance
                                else -> 24.dp
                            },
                    )
            if (displayedUpNext != null) {
                UpNextCard(
                    state = displayedUpNext,
                    isTv = isTv,
                    onPlayNext = controller::playNextFromUpNext,
                    onCancel = controller::dismissUpNext,
                    modifier =
                        if (isTv) {
                            bottomEndOverlayModifier.onFocusChanged { state ->
                                if (state.hasFocus) {
                                    upNextHadFocus = true
                                } else if (currentShowUpNext) {
                                    upNextHadFocus = false
                                }
                            }
                        } else {
                            bottomEndOverlayModifier
                        },
                    playNextModifier =
                        if (isTv) {
                            Modifier
                                .focusRequester(upNextPlayFocus)
                                .focusProperties {
                                    right = upNextCancelFocus
                                    if (hudState.showHud) {
                                        left = timelineFocus
                                        up = infoFocus
                                        down = timelineFocus
                                    } else {
                                        left = FocusRequester.Cancel
                                        up = FocusRequester.Cancel
                                        down = FocusRequester.Cancel
                                    }
                                }
                        } else {
                            Modifier
                        },
                    cancelModifier =
                        if (isTv) {
                            Modifier
                                .focusRequester(upNextCancelFocus)
                                .focusProperties {
                                    left = upNextPlayFocus
                                    right = FocusRequester.Cancel
                                    if (hudState.showHud) {
                                        up = infoFocus
                                        down = timelineFocus
                                    } else {
                                        up = FocusRequester.Cancel
                                        down = FocusRequester.Cancel
                                    }
                                }
                        } else {
                            Modifier
                        },
                )
            } else if (displayedSegment != null) {
                SkipSegmentPill(
                    kind = displayedSegment.kind,
                    isTv = isTv,
                    onSkip = controller::skipActiveSegment,
                    modifier =
                        if (isTv) {
                            bottomEndOverlayModifier
                                .focusRequester(skipPillFocus)
                                .onFocusChanged { state ->
                                    if (state.isFocused) {
                                        skipPillHadFocus = true
                                    } else if (currentShowSkipPill) {
                                        skipPillHadFocus = false
                                    }
                                }.focusProperties {
                                    if (hudState.showHud) {
                                        down = timelineFocus
                                        up = infoFocus
                                        left = timelineFocus
                                        right = FocusRequester.Cancel
                                    } else {
                                        left = FocusRequester.Cancel
                                        right = FocusRequester.Cancel
                                        up = FocusRequester.Cancel
                                        down = FocusRequester.Cancel
                                    }
                                }
                        } else {
                            bottomEndOverlayModifier
                        },
                )
            } else if (displayedNotice != null) {
                AutoSkippedSegmentNotice(
                    kind = displayedNotice,
                    isTv = isTv,
                    modifier = bottomEndOverlayModifier,
                )
            }
        }

        if (hudState.showStatsForNerds && !inPip && !touchLocked) {
            StatsForNerdsOverlay(
                plan = plan,
                selectedAudioIndex = hudState.selectedAudioIndex,
                telemetry = hudState.telemetry,
                timeline = controller.timeline,
                isTv = isTv,
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .then(
                            if (isTv) {
                                Modifier
                            } else {
                                Modifier
                                    .windowInsetsPadding(
                                        WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.End),
                                    ).statusBarsPadding()
                            },
                        ).padding(
                            top =
                                when {
                                    isTv && showHud -> 86.dp
                                    isTv -> 24.dp
                                    showHud -> 68.dp
                                    else -> 16.dp
                                },
                            end = if (isTv) 48.dp else 16.dp,
                        ),
            )
        }

        if (activePicker != null) {
            PlayerPickerOverlay(
                picker = activePicker,
                plan = plan,
                timeline = controller.timeline,
                selectedAudioIndex = hudState.selectedAudioIndex,
                selectedSubtitle = hudState.selectedSubtitle,
                selectedAudioNormalizationMode = hudState.audioNormalizationMode,
                selectedSpeed = hudState.playbackSpeed,
                selectedAspectMode = hudState.aspectMode,
                audioOffsetMs = hudState.audioOffsetMs,
                subtitleOffsetMs = hudState.subtitleOffsetMs,
                isTv = isTv,
                anchorBounds = activePickerAnchor,
                onSelectChapter = controller::seekToChapter,
                onSelectVersion = controller::selectMediaVersion,
                onSelectBitrate = controller::selectBitrate,
                onSelectAudio = controller::selectAudioTrack,
                onSelectSubtitle = controller::selectSubtitleTrack,
                onSelectAudioNormalizationMode = controller::setAudioNormalizationMode,
                onSelectSpeed = controller::selectPlaybackSpeed,
                onSelectAspectMode = controller::selectAspectMode,
                onOpenSyncAdjuster = controller::openSyncAdjuster,
                onDismiss = controller::closePicker,
                onSearchSubtitles = controller::openRemoteSubtitleSearch,
            )
        }

        if (playerRemoteSubtitleSearch != null) {
            RemoteSubtitlesOverlay(
                state = playerRemoteSubtitleSearch,
                languageSettings = languageSettings,
                isTv = isTv,
                onSelectLanguage = controller::searchRemoteSubtitles,
                onRetrySearch = { controller.searchRemoteSubtitles(playerRemoteSubtitleSearch.languageCode) },
                onDownload = { result -> controller.downloadRemoteSubtitle(result.id) },
                onDismiss = controller::dismissRemoteSubtitleSearch,
            )
        }

        if (activeSyncAdjuster != null) {
            if (!isTv) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .testTag(SYNC_ADJUSTER_DISMISS_SCRIM_TEST_TAG)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = controller::closeSyncAdjuster,
                            ),
                )
            }
            val activeOffsetMs =
                when (activeSyncAdjuster) {
                    SyncAdjusterKind.Audio -> hudState.audioOffsetMs
                    SyncAdjusterKind.Subtitle -> hudState.subtitleOffsetMs
                }
            SyncAdjusterOverlay(
                kind = activeSyncAdjuster,
                offsetMs = activeOffsetMs,
                defaultAudioOffsetMs = controller.defaultAudioOffsetMs,
                isTv = isTv,
                onStep = controller::stepSyncOffset,
                onReset = controller::resetSyncOffset,
                onSaveDefault = controller::saveDefaultAudioOffset,
                onDismiss = controller::closeSyncAdjuster,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        if (touchLocked) {
            MobileTouchLockOverlay(
                onUnlock = {
                    isTouchLocked = false
                    controller.bumpHud()
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun HiddenHudFocusSink() {
    val hiddenHudFocus = remember { FocusRequester() }
    var isFocused by remember { mutableStateOf(false) }

    LaunchedEffect(isFocused) {
        if (isFocused) return@LaunchedEffect
        if (!hiddenHudFocus.requestFocusSafely() || !isFocused) {
            withFrameNanos {}
            if (!isFocused) {
                hiddenHudFocus.requestFocusSafely()
            }
        }
    }

    Box(
        modifier =
            Modifier
                .size(1.dp)
                .focusRequester(hiddenHudFocus)
                .onFocusChanged { isFocused = it.isFocused }
                .focusable(),
    )
}

@Composable
private fun PlaybackErrorCard(
    message: String,
    isTv: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    retryModifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    Column(
        modifier =
            modifier
                .widthIn(max = if (isTv) 540.dp else 360.dp)
                .clip(PLAYBACK_ERROR_CARD_SHAPE)
                .background(Color.Black.copy(alpha = 0.86f))
                .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f), PLAYBACK_ERROR_CARD_SHAPE)
                .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.player_playback_failed),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.error,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
        if (isTv) {
            val retryBorder =
                remember(colors.accent) {
                    Border(
                        BorderStroke(1.dp, colors.accent.copy(alpha = 0.65f)),
                        shape = PLAYBACK_ERROR_BUTTON_SHAPE,
                    )
                }
            Surface(
                onClick = onRetry,
                shape = ClickableSurfaceDefaults.shape(shape = PLAYBACK_ERROR_BUTTON_SHAPE),
                colors =
                    ClickableSurfaceDefaults.colors(
                        containerColor = colors.accent.copy(alpha = 0.22f),
                        contentColor = Color.White,
                        focusedContainerColor = colors.accent,
                        focusedContentColor = colors.onAccent,
                    ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
                border =
                    ClickableSurfaceDefaults.border(
                        border = retryBorder,
                        focusedBorder = PLAYBACK_ERROR_FOCUSED_BORDER,
                    ),
                glow = ClickableSurfaceDefaults.glow(),
                modifier = retryModifier,
            ) {
                TvText(
                    text = stringResource(R.string.action_retry),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }
        } else {
            Button(
                onClick = onRetry,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = colors.onAccent,
                    ),
                modifier = retryModifier,
            ) {
                Text(stringResource(R.string.action_retry))
            }
        }
    }
}

@Composable
private fun PlayerTopBar(
    plan: PlaybackPlan,
    timeline: PlayerTimelineHolder,
    playbackSpeed: Float,
    isPlaying: Boolean,
    isActive: Boolean,
    timeFormat: TimeFormatPreference,
    nowMsProvider: () -> Long,
    showStatsForNerds: Boolean,
    isTv: Boolean,
    infoFocus: FocusRequester,
    timelineFocus: FocusRequester,
    floatingActionFocus: FocusRequester?,
    onBack: () -> Unit,
    onLockControls: () -> Unit,
    onToggleStats: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val secondaryColor = Color.White.copy(alpha = 0.78f)
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .background(TOP_BAR_SCRIM_BRUSH)
                .then(
                    if (isTv) {
                        Modifier
                    } else {
                        Modifier
                            .windowInsetsPadding(
                                WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                            ).statusBarsPadding()
                    },
                ).padding(
                    start = if (isTv) 48.dp else 16.dp,
                    end = if (isTv) 48.dp else 16.dp,
                    top = if (isTv) 28.dp else 12.dp,
                    bottom = if (isTv) 36.dp else 24.dp,
                ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!isTv) {
            PlayerIconButton(
                icon = ButterfinIcons.ArrowBack,
                contentDescription = stringResource(R.string.action_back),
                isTv = false,
                onClick = onBack,
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = plan.title,
                    style = if (isTv) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (plan.mode.isOffline) {
                    val colors = ButterfinTheme.colors
                    Box(
                        modifier =
                            Modifier
                                .testTag(PLAYER_DOWNLOADED_BADGE_TEST_TAG)
                                .clip(OPTIONS_BADGE_SHAPE)
                                .background(colors.accent.copy(alpha = 0.24f))
                                .border(1.dp, colors.accent.copy(alpha = 0.55f), OPTIONS_BADGE_SHAPE)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.download_status_downloaded),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 1,
                        )
                    }
                }
            }
            val subtitle = itemSubtitleText(plan.subtitle)
            if (isTv) {
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = secondaryColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else if (!subtitle.isNullOrBlank()) {
                val metadataSeparator = stringResource(R.string.metadata_separator)
                MobilePlayerSubtitleRow(
                    subtitle = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = secondaryColor,
                ) {
                    PlayerEndsAtLabel(
                        timeline = timeline,
                        playbackSpeed = playbackSpeed,
                        isPlaying = isPlaying,
                        timeFormat = timeFormat,
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryColor,
                        isActive = isActive,
                        leadingSeparator = metadataSeparator,
                        nowMsProvider = nowMsProvider,
                    )
                }
            } else {
                PlayerEndsAtLabel(
                    timeline = timeline,
                    playbackSpeed = playbackSpeed,
                    isPlaying = isPlaying,
                    timeFormat = timeFormat,
                    style = MaterialTheme.typography.bodySmall,
                    color = secondaryColor,
                    isActive = isActive,
                    nowMsProvider = nowMsProvider,
                )
            }
        }

        if (isTv) {
            PlayerEndsAtLabel(
                timeline = timeline,
                playbackSpeed = playbackSpeed,
                isPlaying = isPlaying,
                timeFormat = timeFormat,
                style = MaterialTheme.typography.bodyMedium,
                color = secondaryColor,
                isActive = isActive,
                nowMsProvider = nowMsProvider,
            )
        }

        if (!isTv) {
            PlayerIconButton(
                icon = ButterfinIcons.Lock,
                contentDescription = stringResource(R.string.player_lock_controls),
                isTv = false,
                onClick = onLockControls,
            )
        }

        PlayerIconButton(
            icon = ButterfinIcons.Info,
            contentDescription = stringResource(R.string.player_stats_toggle),
            isTv = isTv,
            active = showStatsForNerds,
            onClick = onToggleStats,
            modifier =
                if (isTv) {
                    Modifier
                        .focusRequester(infoFocus)
                        .focusProperties {
                            down = floatingActionFocus ?: timelineFocus
                            left = FocusRequester.Cancel
                        }
                } else {
                    Modifier
                },
        )
    }
}

@Composable
private fun MobilePlayerSubtitleRow(
    subtitle: String,
    style: TextStyle,
    color: Color,
    endsAtContent: @Composable () -> Unit,
) {
    Layout(
        content = {
            Text(
                text = subtitle,
                style = style,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            endsAtContent()
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        if (measurables.size == 1) {
            val subtitlePlaceable = measurables[0].measure(loose)
            layout(subtitlePlaceable.width, subtitlePlaceable.height) {
                subtitlePlaceable.placeRelative(0, 0)
            }
        } else {
            val subtitleMeasurable = measurables[0]
            val endsAtMeasurable = measurables[1]
            val maxWidth = loose.maxWidth
            val endsAtMaxWidth =
                if (maxWidth == Constraints.Infinity) {
                    Constraints.Infinity
                } else {
                    val subtitleDesired = subtitleMeasurable.maxIntrinsicWidth(loose.maxHeight)
                    val reservedSubtitle = minOf(subtitleDesired, maxWidth / 3)
                    (maxWidth - reservedSubtitle).coerceAtLeast(0)
                }
            val endsAtPlaceable = endsAtMeasurable.measure(loose.copy(maxWidth = endsAtMaxWidth))
            val subtitleMaxWidth =
                if (maxWidth == Constraints.Infinity) {
                    Constraints.Infinity
                } else {
                    (maxWidth - endsAtPlaceable.width).coerceAtLeast(0)
                }
            val subtitlePlaceable = subtitleMeasurable.measure(loose.copy(maxWidth = subtitleMaxWidth))
            val width = (subtitlePlaceable.width + endsAtPlaceable.width).coerceIn(constraints.minWidth, constraints.maxWidth)
            val height = maxOf(subtitlePlaceable.height, endsAtPlaceable.height).coerceIn(constraints.minHeight, constraints.maxHeight)
            layout(width, height) {
                subtitlePlaceable.placeRelative(0, (height - subtitlePlaceable.height) / 2)
                endsAtPlaceable.placeRelative(subtitlePlaceable.width, (height - endsAtPlaceable.height) / 2)
            }
        }
    }
}

internal fun resolveStabilizedEndsAtMinuteEpochMs(
    rawEndsAtMs: Long?,
    previousMinuteEpochMs: Long?,
    applyHysteresis: Boolean,
): Long? {
    if (rawEndsAtMs == null) return null
    val candidateMinuteEpochMs = Math.floorDiv(rawEndsAtMs, ENDS_AT_MS_PER_MINUTE) * ENDS_AT_MS_PER_MINUTE
    if (!applyHysteresis || previousMinuteEpochMs == null || candidateMinuteEpochMs == previousMinuteEpochMs) {
        return candidateMinuteEpochMs
    }
    val lowerBoundMs = previousMinuteEpochMs - ENDS_AT_JITTER_DEADBAND_MS
    val upperBoundMs = previousMinuteEpochMs + ENDS_AT_MS_PER_MINUTE + ENDS_AT_JITTER_DEADBAND_MS
    return if (rawEndsAtMs in lowerBoundMs until upperBoundMs) {
        previousMinuteEpochMs
    } else {
        candidateMinuteEpochMs
    }
}

@Composable
internal fun PlayerEndsAtLabel(
    timeline: PlayerTimelineHolder,
    playbackSpeed: Float,
    isPlaying: Boolean,
    timeFormat: TimeFormatPreference,
    style: TextStyle,
    color: Color,
    isActive: Boolean = true,
    leadingSeparator: String? = null,
    nowMsProvider: () -> Long = System::currentTimeMillis,
) {
    val context = LocalContext.current
    val locale = currentDisplayLocale()
    val currentNowMsProvider by rememberUpdatedState(nowMsProvider)

    var displayedMinuteEpochMs by remember(timeline) {
        mutableStateOf(
            Snapshot.withoutReadObservation {
                resolveStabilizedEndsAtMinuteEpochMs(
                    rawEndsAtMs =
                        computePlaybackEndsAtEpochMs(
                            nowEpochMs = nowMsProvider(),
                            displayedMs = timeline.scrubPreviewMs ?: timeline.positionMs,
                            durationMs = timeline.durationMs,
                            playbackSpeed = playbackSpeed,
                        ),
                    previousMinuteEpochMs = null,
                    applyHysteresis = false,
                )
            },
        )
    }

    LaunchedEffect(timeline, playbackSpeed, isPlaying, isActive) {
        if (!isActive) return@LaunchedEffect

        var lastMinuteEpochMs =
            resolveStabilizedEndsAtMinuteEpochMs(
                rawEndsAtMs =
                    computePlaybackEndsAtEpochMs(
                        nowEpochMs = currentNowMsProvider(),
                        displayedMs = timeline.scrubPreviewMs ?: timeline.positionMs,
                        durationMs = timeline.durationMs,
                        playbackSpeed = playbackSpeed,
                    ),
                previousMinuteEpochMs = null,
                applyHysteresis = false,
            )
        displayedMinuteEpochMs = lastMinuteEpochMs

        if (isPlaying) {
            var wasScrubbing = false
            snapshotFlow {
                val scrubMs = timeline.scrubPreviewMs
                Triple(scrubMs ?: timeline.positionMs, timeline.durationMs, scrubMs != null)
            }.collect { (displayedMs, durationMs, isScrubbing) ->
                val rawEndsAtMs =
                    computePlaybackEndsAtEpochMs(
                        nowEpochMs = currentNowMsProvider(),
                        displayedMs = displayedMs,
                        durationMs = durationMs,
                        playbackSpeed = playbackSpeed,
                    )
                val nextMinute =
                    resolveStabilizedEndsAtMinuteEpochMs(
                        rawEndsAtMs = rawEndsAtMs,
                        previousMinuteEpochMs = lastMinuteEpochMs,
                        applyHysteresis = !isScrubbing && !wasScrubbing,
                    )
                wasScrubbing = isScrubbing
                if (nextMinute != lastMinuteEpochMs) {
                    lastMinuteEpochMs = nextMinute
                    displayedMinuteEpochMs = nextMinute
                }
            }
        } else {
            snapshotFlow {
                (timeline.scrubPreviewMs ?: timeline.positionMs) to timeline.durationMs
            }.collectLatest { (displayedMs, durationMs) ->
                while (true) {
                    val rawEndsAtMs =
                        computePlaybackEndsAtEpochMs(
                            nowEpochMs = currentNowMsProvider(),
                            displayedMs = displayedMs,
                            durationMs = durationMs,
                            playbackSpeed = playbackSpeed,
                        )
                    val nextMinute =
                        resolveStabilizedEndsAtMinuteEpochMs(
                            rawEndsAtMs = rawEndsAtMs,
                            previousMinuteEpochMs = null,
                            applyHysteresis = false,
                        )
                    if (nextMinute != lastMinuteEpochMs) {
                        lastMinuteEpochMs = nextMinute
                        displayedMinuteEpochMs = nextMinute
                    }
                    if (rawEndsAtMs == null) break
                    val delayMs =
                        (ENDS_AT_MS_PER_MINUTE - Math.floorMod(rawEndsAtMs, ENDS_AT_MS_PER_MINUTE))
                            .coerceAtLeast(ENDS_AT_MIN_CLOCK_DELAY_MS)
                    delay(delayMs)
                }
            }
        }
    }

    val targetEpochMs = displayedMinuteEpochMs ?: return
    val formattedTime =
        formatClockTime(
            context = context,
            epochMs = targetEpochMs,
            preference = timeFormat,
            locale = locale,
        )
    val label = stringResource(R.string.player_ends_at, formattedTime)

    Row(verticalAlignment = Alignment.CenterVertically) {
        if (leadingSeparator != null) {
            Text(
                text = leadingSeparator,
                style = style,
                color = color,
                maxLines = 1,
                softWrap = false,
            )
        }
        Text(
            text = label,
            style = style,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag(PLAYER_ENDS_AT_TEST_TAG),
        )
    }
}

@Composable
private fun MobileCenterTransportControls(
    hasPrevious: Boolean,
    hasNext: Boolean,
    isPlaying: Boolean,
    playWhenReady: Boolean,
    isBuffering: Boolean,
    isReloading: Boolean,
    seekBackSeconds: Int,
    seekForwardSeconds: Int,
    onPreviousEpisode: () -> Unit,
    onSeekBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekForward: () -> Unit,
    onNextEpisode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val showEpisodeSlots = hasPrevious || hasNext
    val controlsEnabled = !isReloading
    val playPauseLabel =
        stringResource(
            if (isPlaying || (isBuffering && playWhenReady)) {
                R.string.action_pause
            } else {
                R.string.action_play
            },
        )

    Row(
        modifier = modifier.testTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showEpisodeSlots) {
            if (hasPrevious) {
                PlayerIconButton(
                    icon = ButterfinIcons.SkipPrevious,
                    contentDescription = stringResource(R.string.player_previous_episode),
                    isTv = false,
                    enabled = controlsEnabled,
                    mobileTone = MobileButtonTone.CenterOverlay,
                    size = 44.dp,
                    iconSize = 24.dp,
                    onClick = onPreviousEpisode,
                )
            } else {
                Spacer(Modifier.size(44.dp))
            }
        }
        PlayerIconButton(
            icon = ButterfinIcons.SeekBack,
            contentDescription = stringResource(R.string.player_seek_back, seekBackSeconds),
            isTv = false,
            enabled = controlsEnabled,
            mobileTone = MobileButtonTone.CenterOverlay,
            badgeLabel = seekBackSeconds.toString(),
            size = 48.dp,
            iconSize = 30.dp,
            onClick = onSeekBack,
        )
        if (isReloading) {
            Box(
                modifier =
                    Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(MOBILE_CENTER_SECONDARY_FILL)
                        .border(MOBILE_CENTER_SECONDARY_BORDER, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    color = colors.accent,
                    strokeWidth = 3.dp,
                    modifier =
                        Modifier
                            .size(32.dp)
                            .testTag(PLAYER_BUFFERING_INDICATOR_TEST_TAG),
                )
            }
        } else if (isBuffering) {
            M3Surface(
                onClick = onTogglePlayPause,
                shape = CircleShape,
                color = MOBILE_CENTER_SECONDARY_FILL,
                contentColor = colors.accent,
                border = MOBILE_CENTER_SECONDARY_BORDER,
                modifier =
                    Modifier
                        .size(64.dp)
                        .semantics { contentDescription = playPauseLabel },
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        strokeWidth = 3.dp,
                        modifier =
                            Modifier
                                .size(32.dp)
                                .testTag(PLAYER_BUFFERING_INDICATOR_TEST_TAG),
                    )
                }
            }
        } else {
            PlayerIconButton(
                icon = if (isPlaying) ButterfinIcons.Pause else ButterfinIcons.Play,
                contentDescription = playPauseLabel,
                isTv = false,
                primary = true,
                size = 64.dp,
                iconSize = 34.dp,
                onClick = onTogglePlayPause,
            )
        }
        PlayerIconButton(
            icon = ButterfinIcons.SeekForward,
            contentDescription = stringResource(R.string.player_seek_forward, seekForwardSeconds),
            isTv = false,
            enabled = controlsEnabled,
            mobileTone = MobileButtonTone.CenterOverlay,
            badgeLabel = seekForwardSeconds.toString(),
            size = 48.dp,
            iconSize = 30.dp,
            onClick = onSeekForward,
        )
        if (showEpisodeSlots) {
            if (hasNext) {
                PlayerIconButton(
                    icon = ButterfinIcons.SkipNext,
                    contentDescription = stringResource(R.string.player_next_episode),
                    isTv = false,
                    enabled = controlsEnabled,
                    mobileTone = MobileButtonTone.CenterOverlay,
                    size = 44.dp,
                    iconSize = 24.dp,
                    onClick = onNextEpisode,
                )
            } else {
                Spacer(Modifier.size(44.dp))
            }
        }
    }
}

@Composable
private fun PlayerBottomHud(
    plan: PlaybackPlan,
    hudState: PlayerHudState,
    timeline: PlayerTimelineHolder,
    trickplayCache: TrickplayTileCache?,
    reloadError: String?,
    isTv: Boolean,
    seekBackSeconds: Int,
    seekForwardSeconds: Int,
    infoFocus: FocusRequester,
    errorRetryFocus: FocusRequester?,
    timelineFocus: FocusRequester,
    playPauseFocus: FocusRequester,
    lastTransportFocus: FocusRequester,
    chaptersFocus: FocusRequester,
    qualityFocus: FocusRequester,
    audioFocus: FocusRequester,
    subtitlesFocus: FocusRequester,
    optionsFocus: FocusRequester,
    onStepScrub: (Int) -> Unit,
    onBeginTouchScrub: (Long) -> Unit,
    onUpdateTouchScrub: (Long) -> Unit,
    onCommitScrub: () -> Unit,
    onCancelScrub: () -> Unit,
    onTimelineActivate: () -> Unit,
    onPreviousEpisode: () -> Unit,
    onSeekBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekForward: () -> Unit,
    onNextEpisode: () -> Unit,
    onOpenPicker: (PlayerPicker, AnchorBounds?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val chaptersAnchor = remember { AnchorBoundsRef() }
    val qualityAnchor = remember { AnchorBoundsRef() }
    val audioAnchor = remember { AnchorBoundsRef() }
    val subtitlesAnchor = remember { AnchorBoundsRef() }
    val optionsAnchor = remember { AnchorBoundsRef() }
    val hasChapters = plan.chapters.isNotEmpty()
    val showQualityButton = !plan.mode.isOffline
    val firstSwitcherFocus =
        when {
            hasChapters -> chaptersFocus
            showQualityButton -> qualityFocus
            else -> audioFocus
        }
    val horizontalPad = if (isTv) 48.dp else 16.dp
    val bottomPad = if (isTv) 32.dp else 14.dp
    val hasActiveSubtitles =
        when (hudState.selectedSubtitle) {
            SubtitleSelection.Off -> false
            is SubtitleSelection.Track -> true
        }
    val optionsBadge =
        when {
            hudState.playbackSpeed != PlaybackSpeed.Default -> playbackSpeedLabel(hudState.playbackSpeed)
            hudState.aspectMode != VideoAspectMode.Fit -> videoAspectModeLabel(hudState.aspectMode)
            else -> null
        }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag(PLAYER_BOTTOM_HUD_TEST_TAG)
                .background(BOTTOM_HUD_SCRIM_BRUSH)
                .then(
                    if (isTv) {
                        Modifier
                    } else {
                        Modifier
                            .windowInsetsPadding(
                                WindowInsets.displayCutout.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                            ).navigationBarsPadding()
                    },
                ).padding(
                    start = horizontalPad,
                    end = horizontalPad,
                    top = if (isTv) 44.dp else 28.dp,
                    bottom = bottomPad,
                ),
        verticalArrangement = Arrangement.spacedBy(if (isTv) 12.dp else 6.dp),
    ) {
        if (reloadError != null && hudState.playbackError == null) {
            Box(
                modifier =
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .widthIn(max = 560.dp)
                        .clip(RELOAD_ERROR_SHAPE)
                        .background(colors.railSurface.copy(alpha = 0.92f))
                        .border(1.dp, MaterialTheme.colorScheme.error, RELOAD_ERROR_SHAPE)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    text = reloadError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        PlayerTimeline(
            timeline = timeline,
            isScrubbing = hudState.isScrubbing,
            chapters = plan.chapters,
            trickplay = plan.trickplay,
            trickplayCache = trickplayCache,
            isTv = isTv,
            upFocus = errorRetryFocus ?: infoFocus,
            timelineFocus = timelineFocus,
            playPauseFocus = playPauseFocus,
            onStepScrub = onStepScrub,
            onBeginTouchScrub = onBeginTouchScrub,
            onUpdateTouchScrub = onUpdateTouchScrub,
            onCommitScrub = onCommitScrub,
            onCancelScrub = onCancelScrub,
            onTimelineActivate = onTimelineActivate,
        )

        val switcherControls: @Composable (Modifier) -> Unit = { rowModifier ->
            Row(
                modifier = rowModifier,
                horizontalArrangement = Arrangement.spacedBy(if (isTv) 10.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasChapters) {
                    PlayerIconButton(
                        icon = ButterfinIcons.Chapters,
                        contentDescription = stringResource(R.string.player_chapters),
                        isTv = isTv,
                        mobileTone = MobileButtonTone.Subtle,
                        highlighted = hudState.activePicker == PlayerPicker.Chapters,
                        onClick = { onOpenPicker(PlayerPicker.Chapters, chaptersAnchor.snapshot()) },
                        modifier =
                            Modifier
                                .captureAnchorBounds(chaptersAnchor)
                                .focusRequester(chaptersFocus)
                                .focusProperties {
                                    up = timelineFocus
                                    left = lastTransportFocus
                                    right = if (showQualityButton) qualityFocus else audioFocus
                                },
                    )
                }
                if (showQualityButton) {
                    PlayerIconButton(
                        icon = ButterfinIcons.Quality,
                        contentDescription = stringResource(R.string.player_quality),
                        isTv = isTv,
                        mobileTone = MobileButtonTone.Subtle,
                        active = plan.maxBitrateBps != null,
                        highlighted = hudState.activePicker == PlayerPicker.Quality,
                        onClick = { onOpenPicker(PlayerPicker.Quality, qualityAnchor.snapshot()) },
                        modifier =
                            Modifier
                                .captureAnchorBounds(qualityAnchor)
                                .focusRequester(qualityFocus)
                                .focusProperties {
                                    up = timelineFocus
                                    left = if (hasChapters) chaptersFocus else lastTransportFocus
                                    right = audioFocus
                                },
                    )
                }
                PlayerIconButton(
                    icon = ButterfinIcons.AudioTrack,
                    contentDescription = stringResource(R.string.player_audio),
                    isTv = isTv,
                    mobileTone = MobileButtonTone.Subtle,
                    active =
                        hudState.audioNormalizationMode != AudioNormalizationMode.OFF ||
                            hudState.audioOffsetMs != 0,
                    highlighted = hudState.activePicker == PlayerPicker.Audio,
                    onClick = { onOpenPicker(PlayerPicker.Audio, audioAnchor.snapshot()) },
                    modifier =
                        Modifier
                            .captureAnchorBounds(audioAnchor)
                            .focusRequester(audioFocus)
                            .focusProperties {
                                up = timelineFocus
                                left =
                                    when {
                                        showQualityButton -> qualityFocus
                                        hasChapters -> chaptersFocus
                                        else -> lastTransportFocus
                                    }
                                right = subtitlesFocus
                            },
                )
                PlayerIconButton(
                    icon = ButterfinIcons.Subtitles,
                    contentDescription = stringResource(R.string.player_subtitles),
                    isTv = isTv,
                    mobileTone = MobileButtonTone.Subtle,
                    active = hasActiveSubtitles,
                    highlighted = hudState.activePicker == PlayerPicker.Subtitles,
                    onClick = { onOpenPicker(PlayerPicker.Subtitles, subtitlesAnchor.snapshot()) },
                    modifier =
                        Modifier
                            .captureAnchorBounds(subtitlesAnchor)
                            .focusRequester(subtitlesFocus)
                            .focusProperties {
                                up = timelineFocus
                                left = audioFocus
                                right = optionsFocus
                            },
                )
                Box(
                    modifier = Modifier.size(if (isTv) 44.dp else 36.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    PlayerIconButton(
                        icon = ButterfinIcons.PlaybackOptions,
                        contentDescription = stringResource(R.string.player_options),
                        isTv = isTv,
                        mobileTone = MobileButtonTone.Subtle,
                        active = optionsBadge != null,
                        highlighted = hudState.activePicker == PlayerPicker.Options,
                        onClick = { onOpenPicker(PlayerPicker.Options, optionsAnchor.snapshot()) },
                        modifier =
                            Modifier
                                .captureAnchorBounds(optionsAnchor)
                                .focusRequester(optionsFocus)
                                .focusProperties {
                                    up = timelineFocus
                                    left = subtitlesFocus
                                    right = FocusRequester.Cancel
                                },
                    )
                    if (optionsBadge != null) {
                        OptionsBadgePill(
                            text = optionsBadge,
                            isTv = isTv,
                            modifier =
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .wrapContentSize(align = Alignment.TopEnd, unbounded = true)
                                    .offset(
                                        x = if (isTv) 8.dp else 6.dp,
                                        y = if (isTv) (-6).dp else (-4).dp,
                                    ),
                        )
                    }
                }
            }
        }

        if (isTv) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (plan.previousEpisode != null) {
                        PlayerIconButton(
                            icon = ButterfinIcons.SkipPrevious,
                            contentDescription = stringResource(R.string.player_previous_episode),
                            isTv = true,
                            onClick = onPreviousEpisode,
                            modifier = Modifier.focusProperties { up = timelineFocus },
                        )
                    }
                    PlayerIconButton(
                        icon = ButterfinIcons.SeekBack,
                        contentDescription = stringResource(R.string.player_seek_back, seekBackSeconds),
                        isTv = true,
                        badgeLabel = seekBackSeconds.toString(),
                        iconSize = 30.dp,
                        onClick = onSeekBack,
                        modifier = Modifier.focusProperties { up = timelineFocus },
                    )
                    PlayerIconButton(
                        icon = if (hudState.isPlaying) ButterfinIcons.Pause else ButterfinIcons.Play,
                        contentDescription =
                            stringResource(
                                if (hudState.isPlaying) R.string.action_pause else R.string.action_play,
                            ),
                        isTv = true,
                        primary = true,
                        size = 52.dp,
                        iconSize = 28.dp,
                        onClick = onTogglePlayPause,
                        modifier =
                            Modifier
                                .focusRequester(playPauseFocus)
                                .focusProperties { up = timelineFocus },
                    )
                    val hasNext = plan.nextEpisode != null
                    PlayerIconButton(
                        icon = ButterfinIcons.SeekForward,
                        contentDescription = stringResource(R.string.player_seek_forward, seekForwardSeconds),
                        isTv = true,
                        badgeLabel = seekForwardSeconds.toString(),
                        iconSize = 30.dp,
                        onClick = onSeekForward,
                        modifier =
                            if (!hasNext) {
                                Modifier
                                    .focusRequester(lastTransportFocus)
                                    .focusProperties {
                                        up = timelineFocus
                                        right = firstSwitcherFocus
                                    }
                            } else {
                                Modifier.focusProperties { up = timelineFocus }
                            },
                    )
                    if (hasNext) {
                        PlayerIconButton(
                            icon = ButterfinIcons.SkipNext,
                            contentDescription = stringResource(R.string.player_next_episode),
                            isTv = true,
                            onClick = onNextEpisode,
                            modifier =
                                Modifier
                                    .focusRequester(lastTransportFocus)
                                    .focusProperties {
                                        up = timelineFocus
                                        right = firstSwitcherFocus
                                    },
                        )
                    }
                }
                switcherControls(Modifier.align(Alignment.CenterEnd))
            }
        } else {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.CenterEnd,
            ) {
                switcherControls(Modifier)
            }
        }
    }
}

@Immutable
private data class TimelineDisplaySnapshot(
    val displayedSeconds: Long,
    val durationSeconds: Long,
    val chapterIndex: Int,
)

@Composable
private fun PlayerTimeline(
    timeline: PlayerTimelineHolder,
    isScrubbing: Boolean,
    chapters: List<PlaybackChapter>,
    trickplay: TrickplayTrack?,
    trickplayCache: TrickplayTileCache?,
    isTv: Boolean,
    upFocus: FocusRequester,
    timelineFocus: FocusRequester,
    playPauseFocus: FocusRequester,
    onStepScrub: (Int) -> Unit,
    onBeginTouchScrub: (Long) -> Unit,
    onUpdateTouchScrub: (Long) -> Unit,
    onCommitScrub: () -> Unit,
    onCancelScrub: () -> Unit,
    onTimelineActivate: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val timelineLabel = stringResource(R.string.player_timeline)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (isScrubbing) {
            TrickplayScrubPreview(
                timeline = timeline,
                chapters = chapters,
                track = trickplay,
                tileCache = trickplayCache,
                isTv = isTv,
            )
        } else {
            Spacer(Modifier.height(4.dp))
        }

        if (isTv) {
            var isFocused by remember { mutableStateOf(false) }
            val focusedBarBorder =
                remember(colors.accent) {
                    Border(BorderStroke(2.dp, colors.accent), shape = TIMELINE_BAR_SHAPE)
                }
            Surface(
                onClick = onTimelineActivate,
                shape = ClickableSurfaceDefaults.shape(shape = TIMELINE_BAR_SHAPE),
                colors =
                    ClickableSurfaceDefaults.colors(
                        containerColor = Color.Transparent,
                        contentColor = Color.White,
                        focusedContainerColor = Color.White.copy(alpha = 0.08f),
                        focusedContentColor = Color.White,
                    ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                border = ClickableSurfaceDefaults.border(focusedBorder = focusedBarBorder),
                glow = ClickableSurfaceDefaults.glow(),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = timelineLabel }
                        .focusRequester(timelineFocus)
                        .onFocusChanged { isFocused = it.isFocused }
                        .focusProperties {
                            down = playPauseFocus
                            up = upFocus
                        }.onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (keyEvent.nativeKeyEvent.keyCode) {
                                AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                                    onStepScrub(-1)
                                    true
                                }

                                AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                                    onStepScrub(1)
                                    true
                                }

                                AndroidKeyEvent.KEYCODE_DPAD_DOWN,
                                AndroidKeyEvent.KEYCODE_DPAD_UP,
                                -> {
                                    onCommitScrub()
                                    false
                                }

                                else -> {
                                    false
                                }
                            }
                        },
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                            .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    TimelineTrackCanvas(
                        timeline = timeline,
                        chapters = chapters,
                        accentColor = colors.accent,
                        emphasized = isFocused || isScrubbing,
                    )
                }
            }
        } else {
            val currentOnBeginTouchScrub = rememberUpdatedState(onBeginTouchScrub)
            val currentOnUpdateTouchScrub = rememberUpdatedState(onUpdateTouchScrub)
            val currentOnCommitScrub = rememberUpdatedState(onCommitScrub)
            val currentOnCancelScrub = rememberUpdatedState(onCancelScrub)
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .semantics { contentDescription = timelineLabel }
                        .pointerInput(timeline) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val durationMs = timeline.durationMs
                                if (durationMs <= 0L || size.width <= 0) return@awaitEachGesture
                                down.consume()
                                val toMs: (Float) -> Long = { x ->
                                    val frac = (x / size.width.toFloat()).coerceIn(0f, 1f)
                                    (frac * durationMs.toDouble()).toLong()
                                }
                                currentOnBeginTouchScrub.value(toMs(down.position.x))
                                var committed = false
                                try {
                                    val pointerId = down.id
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                        if (!change.pressed) {
                                            change.consume()
                                            committed = true
                                            currentOnCommitScrub.value()
                                            break
                                        }
                                        if (change.positionChanged()) {
                                            change.consume()
                                            currentOnUpdateTouchScrub.value(toMs(change.position.x))
                                        }
                                    }
                                } finally {
                                    if (!committed) {
                                        currentOnCancelScrub.value()
                                    }
                                }
                            }
                        },
                contentAlignment = Alignment.Center,
            ) {
                TimelineTrackCanvas(
                    timeline = timeline,
                    chapters = chapters,
                    accentColor = colors.accent,
                    emphasized = isScrubbing,
                )
            }
        }

        TimelineTimestampsRow(
            timeline = timeline,
            chapters = chapters,
            isScrubbing = isScrubbing,
        )
    }
}

@Composable
private fun TimelineTimestampsRow(
    timeline: PlayerTimelineHolder,
    chapters: List<PlaybackChapter>,
    isScrubbing: Boolean,
) {
    val colors = ButterfinTheme.colors
    val snapshot by remember(timeline, chapters) {
        derivedStateOf {
            val displayedMs = timeline.scrubPreviewMs ?: timeline.positionMs
            val durationMs = timeline.durationMs
            TimelineDisplaySnapshot(
                displayedSeconds = (displayedMs / TIMELINE_MS_PER_SECOND).coerceAtLeast(0L),
                durationSeconds = (durationMs / TIMELINE_MS_PER_SECOND).coerceAtLeast(0L),
                chapterIndex = resolveActiveChapterIndex(chapters, displayedMs),
            )
        }
    }
    val displayedChapterTitle =
        if (!isScrubbing && snapshot.chapterIndex in chapters.indices) {
            chapterDisplayTitle(chapters[snapshot.chapterIndex], snapshot.chapterIndex + 1)
        } else {
            null
        }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = formatTimestampMs(snapshot.displayedSeconds * TIMELINE_MS_PER_SECOND),
            style = MaterialTheme.typography.labelMedium,
            color = if (isScrubbing) colors.accent else Color.White,
            maxLines = 1,
            softWrap = false,
        )
        if (displayedChapterTitle != null) {
            Text(
                text = displayedChapterTitle,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.78f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        Text(
            text = formatTimestampMs(snapshot.durationSeconds * TIMELINE_MS_PER_SECOND),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.78f),
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun TimelineTrackCanvas(
    timeline: PlayerTimelineHolder,
    chapters: List<PlaybackChapter>,
    accentColor: Color,
    emphasized: Boolean,
) {
    Canvas(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(18.dp),
    ) {
        val durationMs = timeline.durationMs
        val displayedMs = timeline.scrubPreviewMs ?: timeline.positionMs
        val playedFraction =
            if (durationMs > 0L) {
                (displayedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
        val bufferedFraction =
            if (durationMs > 0L) {
                (timeline.bufferedPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
        val trackHeight = (if (emphasized) 6.dp else 4.dp).toPx()
        val trackTop = (size.height - trackHeight) / 2f
        val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)

        drawRoundRect(
            color = Color.White.copy(alpha = 0.24f),
            topLeft = Offset(0f, trackTop),
            size = Size(size.width, trackHeight),
            cornerRadius = corner,
        )

        val bufferedWidth = (size.width * bufferedFraction).coerceIn(0f, size.width)
        if (bufferedWidth > 0f) {
            drawRoundRect(
                color = Color.White.copy(alpha = 0.42f),
                topLeft = Offset(0f, trackTop),
                size = Size(bufferedWidth, trackHeight),
                cornerRadius = corner,
            )
        }

        val playedWidth = (size.width * playedFraction).coerceIn(0f, size.width)
        if (playedWidth > 0f) {
            drawRoundRect(
                color = accentColor,
                topLeft = Offset(0f, trackTop),
                size = Size(playedWidth, trackHeight),
                cornerRadius = corner,
            )
        }

        if (durationMs > 0L && chapters.isNotEmpty() && size.width > 0f) {
            val durationULong = durationMs.toULong()
            val durationDouble = durationMs.toDouble()
            val tickWidth = (if (emphasized) 2.dp else 1.5.dp).toPx()
            val halfTick = tickWidth / 2f
            val maxTickX = (size.width - halfTick).coerceAtLeast(halfTick)
            for (i in chapters.indices) {
                val chapter = chapters[i]
                val startMs = chapter.startPositionMs
                if (startMs > 0UL && startMs < durationULong) {
                    val x =
                        ((startMs.toDouble() / durationDouble).toFloat() * size.width)
                            .coerceIn(halfTick, maxTickX)
                    val tickColor =
                        if (x <= playedWidth) {
                            Color.Black.copy(alpha = 0.65f)
                        } else {
                            Color.White.copy(alpha = 0.72f)
                        }
                    drawRect(
                        color = tickColor,
                        topLeft = Offset(x - halfTick, trackTop),
                        size = Size(tickWidth, trackHeight),
                    )
                }
            }
        }

        val thumbRadius = (if (emphasized) 7.dp else 5.dp).toPx()
        val thumbX = playedWidth.coerceIn(thumbRadius, (size.width - thumbRadius).coerceAtLeast(thumbRadius))
        drawCircle(
            color = accentColor,
            radius = thumbRadius,
            center = Offset(thumbX, size.height / 2f),
        )
    }
}

@Composable
private fun OptionsBadgePill(
    text: String,
    isTv: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val density = LocalDensity.current
    val style =
        remember(density, isTv) {
            val sizeSp = with(density) { (if (isTv) 12.dp else 8.dp).toSp() }
            TextStyle(
                fontSize = sizeSp,
                lineHeight = sizeSp,
                fontWeight = FontWeight.Bold,
            )
        }
    Box(
        modifier =
            modifier
                .semantics(mergeDescendants = true) {}
                .testTag(PLAYER_OPTIONS_BADGE_TEST_TAG)
                .clip(OPTIONS_BADGE_SHAPE)
                .background(colors.accent)
                .padding(
                    horizontal = if (isTv) 5.dp else 4.dp,
                    vertical = if (isTv) 2.dp else 1.5.dp,
                ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = style,
            color = colors.onAccent,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = if (isTv) 84.dp else 64.dp),
        )
    }
}

@Composable
private fun PlayerIconButton(
    icon: ImageVector,
    contentDescription: String,
    isTv: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    mobileTone: MobileButtonTone = MobileButtonTone.Standard,
    primary: Boolean = false,
    active: Boolean = false,
    highlighted: Boolean = false,
    badgeLabel: String? = null,
    size: Dp = if (isTv) 44.dp else 36.dp,
    iconSize: Dp = if (isTv) 22.dp else 20.dp,
) {
    val colors = ButterfinTheme.colors
    val density = LocalDensity.current
    val isCompactBadge = badgeLabel != null && badgeLabel.length >= 3
    val largeSeekBadge = isTv || iconSize >= 30.dp
    val badgeStyle =
        if (badgeLabel != null) {
            remember(density, largeSeekBadge, isCompactBadge) {
                val sizeSp =
                    with(density) {
                        when {
                            largeSeekBadge && isCompactBadge -> 8.dp.toSp()
                            largeSeekBadge -> 9.5.dp.toSp()
                            isCompactBadge -> 7.dp.toSp()
                            else -> 8.dp.toSp()
                        }
                    }
                TextStyle(
                    fontSize = sizeSp,
                    lineHeight = sizeSp,
                    fontWeight = FontWeight.Bold,
                )
            }
        } else {
            null
        }
    val badgeTopPadding = if (largeSeekBadge) 2.5.dp else 2.dp
    if (isTv) {
        val containerColor =
            when {
                primary -> Color.White.copy(alpha = 0.22f)
                highlighted -> colors.accent.copy(alpha = 0.34f)
                active -> colors.accent.copy(alpha = 0.24f)
                else -> Color.White.copy(alpha = 0.12f)
            }
        val contentColor = if ((active || highlighted) && !primary) colors.accent else Color.White
        val highlightedBorder =
            remember(colors.accent) {
                Border(BorderStroke(2.dp, colors.accent), shape = CircleShape)
            }
        val activeBorder =
            remember(colors.accent) {
                Border(BorderStroke(1.dp, colors.accent.copy(alpha = 0.7f)), shape = CircleShape)
            }
        Surface(
            onClick = onClick,
            enabled = enabled,
            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
            colors =
                ClickableSurfaceDefaults.colors(
                    containerColor = containerColor,
                    contentColor = contentColor,
                    focusedContainerColor = colors.accent,
                    focusedContentColor = colors.onAccent,
                ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
            border =
                ClickableSurfaceDefaults.border(
                    border =
                        when {
                            highlighted && !primary -> highlightedBorder
                            active && !primary -> activeBorder
                            else -> Border.None
                        },
                    focusedBorder = PLAYER_ICON_FOCUSED_BORDER,
                ),
            glow = ClickableSurfaceDefaults.glow(),
            modifier = modifier.size(size),
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                TvIcon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    modifier = Modifier.size(iconSize),
                )
                if (badgeLabel != null && badgeStyle != null) {
                    TvText(
                        text = badgeLabel,
                        style = badgeStyle,
                        maxLines = 1,
                        softWrap = false,
                        modifier =
                            Modifier
                                .padding(top = badgeTopPadding)
                                .clearAndSetSemantics {},
                    )
                }
            }
        }
    } else {
        val emphasized = active || highlighted
        val isSubtle =
            when (mobileTone) {
                MobileButtonTone.Subtle -> true

                MobileButtonTone.Standard,
                MobileButtonTone.CenterOverlay,
                -> false
            }
        val defaultContainerColor =
            when (mobileTone) {
                MobileButtonTone.Standard -> Color.White.copy(alpha = 0.14f)
                MobileButtonTone.CenterOverlay -> MOBILE_CENTER_SECONDARY_FILL
                MobileButtonTone.Subtle -> Color.Transparent
            }
        val defaultBorder =
            when (mobileTone) {
                MobileButtonTone.CenterOverlay -> MOBILE_CENTER_SECONDARY_BORDER

                MobileButtonTone.Standard,
                MobileButtonTone.Subtle,
                -> null
            }
        val containerColor =
            when {
                primary -> colors.accent
                highlighted -> colors.accent.copy(alpha = if (isSubtle) 0.22f else 0.30f)
                active -> colors.accent.copy(alpha = if (isSubtle) 0.16f else 0.22f)
                else -> defaultContainerColor
            }
        val contentColor =
            when {
                primary -> colors.onAccent
                emphasized -> colors.accent
                isSubtle -> MOBILE_SUBTLE_ICON_TINT
                else -> Color.White
            }
        val border =
            when {
                primary -> null
                highlighted -> BorderStroke(if (isSubtle) 1.dp else 1.5.dp, colors.accent)
                active -> BorderStroke(1.dp, colors.accent.copy(alpha = if (isSubtle) 0.48f else 0.65f))
                else -> defaultBorder
            }
        val effectiveContentColor =
            if (enabled) contentColor else contentColor.copy(alpha = 0.42f)
        M3Surface(
            onClick = onClick,
            enabled = enabled,
            shape = CircleShape,
            color = containerColor,
            contentColor = effectiveContentColor,
            border = border,
            modifier = modifier.size(size),
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                M3Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    modifier = Modifier.size(iconSize),
                )
                if (badgeLabel != null && badgeStyle != null) {
                    Text(
                        text = badgeLabel,
                        style = badgeStyle,
                        maxLines = 1,
                        softWrap = false,
                        modifier =
                            Modifier
                                .padding(top = badgeTopPadding)
                                .clearAndSetSemantics {},
                    )
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
internal fun applyFullscreenCutoutModeIfNeeded(
    window: Window,
    sdkInt: Int = Build.VERSION.SDK_INT,
): Int? {
    if (
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
        sdkInt >= Build.VERSION_CODES.P &&
        sdkInt < Build.VERSION_CODES.VANILLA_ICE_CREAM
    ) {
        val targetMode =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && sdkInt >= Build.VERSION_CODES.R) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        val params = window.attributes
        val previous = params.layoutInDisplayCutoutMode
        if (previous != targetMode) {
            params.layoutInDisplayCutoutMode = targetMode
            window.attributes = params
        }
        return previous
    }
    return null
}

internal fun restoreDisplayCutoutModeIfNeeded(
    window: Window,
    mode: Int,
    sdkInt: Int = Build.VERSION.SDK_INT,
) {
    if (
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
        sdkInt >= Build.VERSION_CODES.P &&
        sdkInt < Build.VERSION_CODES.VANILLA_ICE_CREAM
    ) {
        val params = window.attributes
        if (params.layoutInDisplayCutoutMode != mode) {
            params.layoutInDisplayCutoutMode = mode
            window.attributes = params
        }
    }
}
