package dev.butterfin.app.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.butterfin.app.R
import dev.butterfin.app.state.AppDestination
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.AppUiState
import dev.butterfin.app.state.FavoritesSection
import dev.butterfin.app.state.NavDestination
import dev.butterfin.app.state.ReadyState
import dev.butterfin.app.state.RemoteSubtitleSource
import dev.butterfin.app.ui.player.PlayerScreen
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinMark
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.UserAvatar
import dev.butterfin.app.ui.shared.butterfinAmbientBackground
import dev.butterfin.app.ui.shared.requestFocusSafely
import uniffi.butterfin_core.DateFormatPreference
import uniffi.butterfin_core.IdleBackdropItem
import uniffi.butterfin_core.LibrarySummary
import uniffi.butterfin_core.MediaRail
import uniffi.butterfin_core.SearchScope
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.TimeFormatPreference

internal val TV_COLLAPSED_RAIL_WIDTH = 56.dp
private val TV_EXPANDED_RAIL_WIDTH = 212.dp
private val TV_COLLAPSED_SCRIM_WIDTH = 88.dp
private val TV_EXPANDED_SCRIM_WIDTH = 300.dp
private val RAIL_ITEM_SHAPE = RoundedCornerShape(999.dp)
private val TRANSIENT_OVERLAY_SHAPE = RoundedCornerShape(10.dp)
private const val RAIL_ANIMATION_MS = 180
private const val IDLE_OVERLAY_ENTER_FADE_MS = 600
private const val IDLE_OVERLAY_EXIT_FADE_MS = 220

@Stable
private class FocusFlag(
    var isFocused: Boolean = false,
)

private class RailFocusGate(
    var allowFocus: Boolean = false,
)

@Stable
internal class TvLibraryScrollMemory {
    val gridState: LazyGridState = LazyGridState()
    var lastQueryKey: Any? = null
    var focusedItemId: String? = null
}

@OptIn(ExperimentalFoundationApi::class)
private val HOME_BROWSE_CACHE_WINDOW =
    LazyLayoutCacheWindow(
        aheadFraction = 0.50f,
        behindFraction = 0.25f,
    )

@OptIn(ExperimentalFoundationApi::class)
@Stable
internal class TvBrowseFocusMemory {
    val homeColumnState: LazyListState = LazyListState(cacheWindow = HOME_BROWSE_CACHE_WINDOW)
    private val homeRowStates = mutableMapOf<String, LazyListState>()
    var homeFocusedRailId: String? = null
    var homeFocusedCardId: String? = null
    var homeFocusedCardIndex: Int = 0

    private val libraryStates = mutableMapOf<String, TvLibraryScrollMemory>()

    val favoritesColumnState: LazyListState = LazyListState()
    private val favoritesRowStates = mutableMapOf<FavoritesSection, LazyListState>()
    private val favoritesGridStates = mutableMapOf<FavoritesSection, LazyGridState>()
    var favoritesFocusedSection: FavoritesSection? = null
    var favoritesFocusedItemId: String? = null

    fun homeRowState(railId: String): LazyListState =
        homeRowStates.getOrPut(railId) { LazyListState(cacheWindow = HOME_BROWSE_CACHE_WINDOW) }

    fun libraryState(libraryId: String): TvLibraryScrollMemory = libraryStates.getOrPut(libraryId) { TvLibraryScrollMemory() }

    fun favoritesRowState(section: FavoritesSection): LazyListState = favoritesRowStates.getOrPut(section) { LazyListState() }

    fun favoritesGridState(section: FavoritesSection): LazyGridState = favoritesGridStates.getOrPut(section) { LazyGridState() }
}

internal suspend fun requestFocusWithRetry(focusRequester: FocusRequester): Boolean {
    if (focusRequester.requestFocusSafely()) return true
    repeat(3) {
        withFrameNanos {}
        if (focusRequester.requestFocusSafely()) return true
    }
    return false
}

private suspend fun restoreFocusGroup(
    focusRequester: FocusRequester,
    fallbackFocus: FocusRequester? = null,
) {
    if (focusRequester.restoreFocusedChild()) return
    withFrameNanos {}
    if (focusRequester.restoreFocusedChild()) return
    if (fallbackFocus != null && requestFocusWithRetry(fallbackFocus)) return
    focusRequester.requestFocusSafely()
}

@Composable
internal fun TvRoot(
    state: AppUiState,
    dispatch: (AppEvent) -> Unit,
    idleTracker: IdleTracker? = null,
    loadIdleBackdrops: suspend () -> List<IdleBackdropItem> = { emptyList() },
    onExitApp: () -> Unit = {},
) {
    val rootContentFocus = remember { FocusRequester() }
    val rootFocusFlag = remember { FocusFlag() }
    val idleVisibilityState = remember(idleTracker) { MutableTransitionState(false) }
    val onPlaybackActiveChanged =
        remember(idleTracker) {
            { isPlaying: Boolean -> idleTracker?.setPlaybackActive(isPlaying) ?: Unit }
        }

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        val occluded =
                            idleTracker != null &&
                                state is AppUiState.Ready &&
                                idleTracker.isIdle &&
                                idleVisibilityState.currentState &&
                                idleVisibilityState.targetState
                        if (!occluded) {
                            drawContent()
                        }
                    }.onFocusChanged { rootFocusFlag.isFocused = it.hasFocus }
                    .focusRequester(rootContentFocus)
                    .focusRestorer()
                    .focusGroup(),
        ) {
            when (state) {
                is AppUiState.Booting -> {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .background(ButterfinTheme.colors.background),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.boot_loading),
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                        )
                    }
                }

                is AppUiState.ProfilePicker -> {
                    TvProfilePickerScreen(
                        state = state,
                        dispatch = dispatch,
                    )
                }

                is AppUiState.SignIn -> {
                    TvSignInScreen(
                        state = state,
                        dispatch = dispatch,
                    )
                }

                is AppUiState.Ready -> {
                    TvReadyContent(
                        ready = state.ready,
                        dispatch = dispatch,
                        onPlaybackActiveChanged = onPlaybackActiveChanged,
                        onExitApp = onExitApp,
                    )
                }
            }
        }

        if (idleTracker != null) {
            val ready = (state as? AppUiState.Ready)?.ready
            val activePlaySessionId = (ready?.currentDestination as? AppDestination.Player)?.plan?.playSessionId
            LaunchedEffect(idleTracker, ready?.isOpeningPlayback, activePlaySessionId) {
                if (ready?.isOpeningPlayback == true || activePlaySessionId != null) {
                    idleTracker.dismiss()
                }
            }
            TvIdleOverlayHost(
                idleTracker = idleTracker,
                idleVisibilityState = idleVisibilityState,
                enabled = ready != null,
                timeoutMinutes = state.settings.idleTimeoutMinutes,
                timeFormat = state.settings.timeFormat,
                dateFormat = state.settings.dateFormat,
                homeRails = ready?.home?.rails.orEmpty(),
                loadIdleBackdrops = loadIdleBackdrops,
                rootContentFocus = rootContentFocus,
                rootFocusFlag = rootFocusFlag,
            )
        }
    }
}

@Composable
private fun TvIdleOverlayHost(
    idleTracker: IdleTracker,
    idleVisibilityState: MutableTransitionState<Boolean>,
    enabled: Boolean,
    timeoutMinutes: UInt?,
    timeFormat: TimeFormatPreference,
    dateFormat: DateFormatPreference,
    homeRails: List<MediaRail>,
    loadIdleBackdrops: suspend () -> List<IdleBackdropItem>,
    rootContentFocus: FocusRequester,
    rootFocusFlag: FocusFlag,
) {
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val activeEnabled = enabled && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)

    LaunchedEffect(idleTracker, activeEnabled, timeoutMinutes) {
        if (!activeEnabled || timeoutMinutes == null || timeoutMinutes == 0u) {
            idleTracker.dismiss()
            return@LaunchedEffect
        }
        idleTracker.recordInteraction()
        idleTracker.runMonitor(timeoutMinutes.toLong() * IDLE_MS_PER_MINUTE)
    }

    val isIdle = idleTracker.isIdle
    val showIdleOverlay = isIdle && activeEnabled
    var wasIdle by remember { mutableStateOf(false) }

    LaunchedEffect(showIdleOverlay) {
        idleVisibilityState.targetState = showIdleOverlay
    }

    LaunchedEffect(isIdle, activeEnabled) {
        if (isIdle && activeEnabled) {
            if (!wasIdle) {
                rootContentFocus.saveFocusedChild()
            }
            wasIdle = true
        } else if (wasIdle) {
            wasIdle = false
            if (activeEnabled && !rootFocusFlag.isFocused) {
                restoreFocusGroup(rootContentFocus)
            }
        }
    }

    AnimatedVisibility(
        visibleState = idleVisibilityState,
        enter = fadeIn(animationSpec = tween(durationMillis = IDLE_OVERLAY_ENTER_FADE_MS)),
        exit = fadeOut(animationSpec = tween(durationMillis = IDLE_OVERLAY_EXIT_FADE_MS)),
    ) {
        TvIdleScreen(
            homeRails = homeRails,
            loadIdleBackdrops = loadIdleBackdrops,
            timeFormat = timeFormat,
            dateFormat = dateFormat,
        )
    }
}

@Composable
private fun TvReadyContent(
    ready: ReadyState,
    dispatch: (AppEvent) -> Unit,
    onPlaybackActiveChanged: (Boolean) -> Unit,
    onExitApp: () -> Unit,
) {
    val dest = ready.currentDestination
    val screenFocus = remember(dest) { FocusRequester() }
    val browseFallbackFocus = remember(dest) { FocusRequester() }
    val browseMemory = remember(ready.session.accountId) { TvBrowseFocusMemory() }
    var previousMenuDest by remember { mutableStateOf<AppDestination?>(null) }

    LaunchedEffect(ready.contextMenu != null, dest) {
        if (ready.contextMenu != null) {
            if (previousMenuDest == null && dest !is AppDestination.Player) {
                screenFocus.saveFocusedChild()
            }
            previousMenuDest = dest
        } else if (previousMenuDest != null) {
            val shouldRestore = previousMenuDest == dest && dest !is AppDestination.Player
            previousMenuDest = null
            if (shouldRestore) {
                restoreFocusGroup(screenFocus, browseFallbackFocus)
            }
        }
    }

    val colors = ButterfinTheme.colors
    val rootBackgroundModifier =
        when (dest) {
            is AppDestination.Player -> {
                Modifier
            }

            AppDestination.Home,
            AppDestination.Downloads,
            is AppDestination.Detail,
            is AppDestination.Series,
            -> {
                Modifier.background(colors.background)
            }

            AppDestination.Favorites,
            is AppDestination.Library,
            AppDestination.Search,
            AppDestination.Settings,
            is AppDestination.Collection,
            is AppDestination.Genre,
            -> {
                Modifier.butterfinAmbientBackground(colors)
            }
        }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .then(rootBackgroundModifier),
    ) {
        if (dest is AppDestination.Player) {
            PlayerScreen(
                plan = dest.plan,
                isReloading = dest.isReloading,
                reloadError = ready.transientError,
                isTv = true,
                dispatch = dispatch,
                seekBackSeconds = ready.settings.seekBackSeconds.toInt(),
                seekForwardSeconds = ready.settings.seekForwardSeconds.toInt(),
                subtitleStyle = ready.settings.subtitleStyle,
                segmentSkipPreferences = ready.settings.segmentSkipPreferences,
                autoPlayNextEpisode = ready.settings.autoPlayNextEpisode,
                matchFrameRateMode = ready.settings.matchFrameRateMode,
                defaultAudioOffsetMs = ready.settings.audioOffsetMs,
                audioNormalizationMode = ready.settings.audioNormalizationMode,
                timeFormat = ready.settings.timeFormat,
                onPlaybackActiveChanged = onPlaybackActiveChanged,
                remoteSubtitleSearch =
                    ready.remoteSubtitleSearch?.takeIf {
                        it.source == RemoteSubtitleSource.Player && it.itemId == dest.plan.itemId
                    },
                languageSettings = ready.languageSettings,
            )
        } else {
            val selectedItemId = ready.contextMenu?.itemId
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .focusRequester(screenFocus)
                        .focusRestorer()
                        .focusGroup(),
            ) {
                when (dest) {
                    is AppDestination.Series -> {
                        BackHandler { dispatch(AppEvent.NavigateBack) }
                        TvSeriesScreen(
                            state = ready.seriesState(dest.seriesId, dest.titleHint),
                            dispatch = dispatch,
                            selectedItemId = selectedItemId,
                        )
                    }

                    is AppDestination.Detail -> {
                        BackHandler { dispatch(AppEvent.NavigateBack) }
                        TvDetailScreen(
                            state = ready.detailState(dest.itemId, dest.titleHint),
                            dispatch = dispatch,
                            selectedItemId = selectedItemId,
                            remoteSubtitleSearch =
                                ready.remoteSubtitleSearch?.takeIf {
                                    it.source == RemoteSubtitleSource.Detail && it.itemId == dest.itemId
                                },
                            languageSettings = ready.languageSettings,
                        )
                    }

                    is AppDestination.Collection -> {
                        BackHandler { dispatch(AppEvent.NavigateBack) }
                        TvCollectionScreen(
                            state = ready.collectionState(dest.collectionId, dest.titleHint),
                            dispatch = dispatch,
                            selectedItemId = selectedItemId,
                        )
                    }

                    is AppDestination.Genre -> {
                        BackHandler { dispatch(AppEvent.NavigateBack) }
                        TvGenreScreen(
                            state = ready.genreState(dest.genre),
                            dispatch = dispatch,
                            selectedItemId = selectedItemId,
                        )
                    }

                    AppDestination.Search -> {
                        BackHandler { dispatch(AppEvent.NavigateBack) }
                        TvSearchScreen(
                            state = ready.search,
                            dispatch = dispatch,
                            selectedItemId = selectedItemId,
                        )
                    }

                    AppDestination.Home,
                    AppDestination.Favorites,
                    is AppDestination.Library,
                    AppDestination.Downloads,
                    AppDestination.Settings,
                    -> {
                        TvBrowseShell(
                            ready = ready,
                            selectedItemId = selectedItemId,
                            browseMemory = browseMemory,
                            initialContentFocus = browseFallbackFocus,
                            dispatch = dispatch,
                            onExitApp = onExitApp,
                        )
                    }
                }
            }
        }

        val contextMenu = ready.contextMenu
        if (contextMenu != null && dest !is AppDestination.Player) {
            TvContextMenuOverlay(
                menu = contextMenu,
                dispatch = dispatch,
            )
        }

        if (dest !is AppDestination.Player) {
            TvTransientOverlay(
                isOpeningPlayback = ready.isOpeningPlayback,
                transientError = ready.transientError,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 24.dp),
            )
        }
    }
}

@Composable
private fun TvBrowseShell(
    ready: ReadyState,
    selectedItemId: String?,
    browseMemory: TvBrowseFocusMemory,
    initialContentFocus: FocusRequester,
    dispatch: (AppEvent) -> Unit,
    onExitApp: () -> Unit,
) {
    val railFocus = remember { FocusRequester() }
    val railFocusFlag = remember { FocusFlag() }
    val onRailFocusChanged =
        remember(railFocusFlag) {
            { focused: Boolean -> railFocusFlag.isFocused = focused }
        }
    val railFocusGate = remember { RailFocusGate() }
    val allowRailFocus = remember(railFocusGate) { { railFocusGate.allowFocus } }
    val onContentFocused =
        remember(railFocusGate) {
            { railFocusGate.allowFocus = true }
        }
    val contentFocus = remember(ready.activeNav) { FocusRequester() }
    val autoFocusContent = remember(ready.activeNav) { !railFocusFlag.isFocused }

    LaunchedEffect(Unit) {
        repeat(3) { withFrameNanos {} }
        railFocusGate.allowFocus = true
    }

    BackHandler {
        if (railFocusFlag.isFocused) {
            onExitApp()
        } else {
            railFocusGate.allowFocus = true
            railFocus.requestFocusSafely()
        }
    }

    val contentStartPadding =
        when (ready.activeNav) {
            NavDestination.Home -> 0.dp

            NavDestination.Favorites,
            is NavDestination.Library,
            NavDestination.Settings,
            -> TV_COLLAPSED_RAIL_WIDTH
        }

    Box(modifier = Modifier.fillMaxSize()) {
        key(ready.activeNav) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(start = contentStartPadding)
                        .focusRequester(contentFocus)
                        .focusRestorer(initialContentFocus)
                        .focusGroup(),
            ) {
                when (val nav = ready.activeNav) {
                    NavDestination.Home -> {
                        TvHomeScreen(
                            home = ready.home,
                            dispatch = dispatch,
                            railFocus = railFocus,
                            initialFocus = initialContentFocus,
                            browseMemory = browseMemory,
                            autoFocusContent = autoFocusContent,
                            onContentFocused = onContentFocused,
                            selectedItemId = selectedItemId,
                        )
                    }

                    NavDestination.Favorites -> {
                        TvFavoritesScreen(
                            favorites = ready.favorites,
                            dispatch = dispatch,
                            railFocus = railFocus,
                            initialFocus = initialContentFocus,
                            browseMemory = browseMemory,
                            autoFocusContent = autoFocusContent,
                            onContentFocused = onContentFocused,
                            selectedItemId = selectedItemId,
                        )
                    }

                    is NavDestination.Library -> {
                        val scrollMemory = browseMemory.libraryState(nav.libraryId)
                        TvLibraryScreen(
                            library = ready.libraryState(nav.libraryId, nav.name),
                            searchScope = ready.defaultSearchScope(nav.libraryId),
                            dispatch = dispatch,
                            railFocus = railFocus,
                            initialFocus = initialContentFocus,
                            gridState = scrollMemory.gridState,
                            scrollMemory = scrollMemory,
                            autoFocusContent = autoFocusContent,
                            onContentFocused = onContentFocused,
                            selectedItemId = selectedItemId,
                        )
                    }

                    NavDestination.Settings -> {
                        TvSettingsScreen(
                            session = ready.session,
                            settings = ready.settings,
                            bitrateOptions = ready.bitrateOptions,
                            seekIntervalOptions = ready.seekIntervalOptions,
                            dispatch = dispatch,
                            railFocus = railFocus,
                            initialFocus = initialContentFocus,
                            idleTimeoutOptions = ready.idleTimeoutOptions,
                            languageSettings = ready.languageSettings,
                            libraryScan = ready.libraryScan,
                            libraries = ready.home.libraries,
                            homeLayout = ready.homeLayout,
                            accountPin = ready.accountPin,
                            savedServers = ready.savedServers,
                            removingServerId = ready.removingServerId,
                            localNetworkPermission = ready.localNetworkPermission,
                            serverEndpointsEditor = ready.serverEndpointsEditor,
                            quickConnectAuthorize = ready.quickConnectAuthorize,
                            lastCrashLog = ready.lastCrashLog,
                            aboutInfo = ready.aboutInfo,
                            autoFocusContent = autoFocusContent,
                        )
                    }
                }
            }
        }

        TvOverlayRail(
            session = ready.session,
            activeNav = ready.activeNav,
            libraries = ready.home.libraries,
            railFocus = railFocus,
            contentFocus = contentFocus,
            allowFocus = allowRailFocus,
            onRailFocusChanged = onRailFocusChanged,
            dispatch = dispatch,
            modifier =
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight(),
        )
    }
}

@Composable
private fun TvOverlayRail(
    session: SessionSummary,
    activeNav: NavDestination,
    libraries: List<LibrarySummary>,
    railFocus: FocusRequester,
    contentFocus: FocusRequester,
    allowFocus: () -> Boolean,
    onRailFocusChanged: (Boolean) -> Unit,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    var railHasFocus by remember { mutableStateOf(false) }
    val selectedRailFocus = remember { FocusRequester() }
    val railWidthState =
        animateDpAsState(
            targetValue = if (railHasFocus) TV_EXPANDED_RAIL_WIDTH else TV_COLLAPSED_RAIL_WIDTH,
            animationSpec = tween(durationMillis = RAIL_ANIMATION_MS),
            label = "tvRailWidth",
        )
    val expansionAlphaState =
        animateFloatAsState(
            targetValue = if (railHasFocus) 1f else 0f,
            animationSpec = tween(durationMillis = RAIL_ANIMATION_MS),
            label = "tvRailExpansionAlpha",
        )
    val showLabels by remember {
        derivedStateOf { railHasFocus || expansionAlphaState.value > 0.01f }
    }
    val labelAlpha = remember(expansionAlphaState) { { expansionAlphaState.value } }
    val contentRightModifier =
        remember(contentFocus, allowFocus) {
            Modifier.focusProperties {
                canFocus = allowFocus()
                right = contentFocus
            }
        }

    Box(modifier = modifier) {
        Spacer(
            modifier =
                Modifier
                    .width(TV_EXPANDED_SCRIM_WIDTH)
                    .fillMaxHeight()
                    .drawWithCache {
                        val collapsedWidthPx = TV_COLLAPSED_SCRIM_WIDTH.toPx().coerceAtMost(size.width)
                        val collapsedSize = Size(collapsedWidthPx, size.height)
                        val collapsedBrush =
                            Brush.horizontalGradient(
                                colorStops =
                                    arrayOf(
                                        0.0f to colors.background.copy(alpha = 0.80f),
                                        0.56f to colors.background.copy(alpha = 0.40f),
                                        1.0f to Color.Transparent,
                                    ),
                                startX = 0f,
                                endX = collapsedWidthPx,
                            )
                        val expandedBrush =
                            Brush.horizontalGradient(
                                0.0f to colors.railSurface.copy(alpha = 0.98f),
                                0.64f to colors.railSurface.copy(alpha = 0.94f),
                                0.84f to colors.railSurface.copy(alpha = 0.56f),
                                1.0f to Color.Transparent,
                            )
                        onDrawBehind {
                            val progress = expansionAlphaState.value
                            if (progress < 0.999f) {
                                drawRect(
                                    brush = collapsedBrush,
                                    size = collapsedSize,
                                    alpha = 1f - progress,
                                )
                            }
                            if (progress > 0.001f) {
                                drawRect(
                                    brush = expandedBrush,
                                    alpha = progress,
                                )
                            }
                        }
                    },
        )

        Column(
            modifier =
                Modifier
                    .layout { measurable, constraints ->
                        val widthPx =
                            railWidthState.value
                                .roundToPx()
                                .coerceIn(constraints.minWidth, constraints.maxWidth)
                        val placeable =
                            measurable.measure(
                                constraints.copy(minWidth = widthPx, maxWidth = widthPx),
                            )
                        layout(widthPx, placeable.height) {
                            placeable.placeRelative(0, 0)
                        }
                    }.fillMaxHeight()
                    .clipToBounds()
                    .onFocusChanged {
                        val hasFocus = it.hasFocus
                        railHasFocus = hasFocus
                        onRailFocusChanged(hasFocus)
                    }.focusRequester(railFocus)
                    .focusProperties {
                        onEnter = {
                            if (allowFocus()) {
                                selectedRailFocus.requestFocusSafely()
                            } else {
                                cancelFocusChange()
                            }
                        }
                    }.focusGroup()
                    .padding(horizontal = 8.dp, vertical = 16.dp),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 7.dp, end = 7.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ButterfinMark(size = 26.dp)
                if (showLabels) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer { alpha = labelAlpha() },
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "nav-search", contentType = "rail-action") {
                    TvRailItem(
                        icon = ButterfinIcons.Search,
                        label = stringResource(R.string.search_title),
                        selected = null,
                        expanded = showLabels,
                        labelAlpha = labelAlpha,
                        onClick = { dispatch(AppEvent.OpenSearch(SearchScope.ALL)) },
                        modifier = contentRightModifier,
                    )
                }
                item(key = "nav-home", contentType = "rail-nav") {
                    TvRailItem(
                        icon = ButterfinIcons.Home,
                        label = stringResource(R.string.nav_home),
                        selected = activeNav == NavDestination.Home,
                        expanded = showLabels,
                        labelAlpha = labelAlpha,
                        onClick = { dispatch(AppEvent.SelectNav(NavDestination.Home)) },
                        modifier = contentRightModifier,
                        focusRequester = if (activeNav == NavDestination.Home) selectedRailFocus else null,
                    )
                }
                item(key = "nav-favorites", contentType = "rail-nav") {
                    TvRailItem(
                        icon = ButterfinIcons.Favorite,
                        label = stringResource(R.string.nav_favorites),
                        selected = activeNav == NavDestination.Favorites,
                        expanded = showLabels,
                        labelAlpha = labelAlpha,
                        onClick = { dispatch(AppEvent.SelectNav(NavDestination.Favorites)) },
                        modifier = contentRightModifier,
                        focusRequester = if (activeNav == NavDestination.Favorites) selectedRailFocus else null,
                    )
                }
                if (libraries.isNotEmpty()) {
                    item(key = "nav-separator", contentType = "rail-separator") {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                    .height(1.dp)
                                    .background(colors.subtleBorder.copy(alpha = 0.35f)),
                        )
                    }
                }
                items(
                    items = libraries,
                    key = { lib -> "nav-lib-${lib.id}" },
                    contentType = { "rail-nav" },
                ) { lib ->
                    val activeLib = activeNav as? NavDestination.Library
                    val isSelected = activeLib?.libraryId == lib.id
                    TvRailItem(
                        icon = ButterfinIcons.forLibrary(lib.kind),
                        label = lib.name,
                        selected = isSelected,
                        expanded = showLabels,
                        labelAlpha = labelAlpha,
                        onClick = {
                            dispatch(AppEvent.SelectNav(NavDestination.Library(lib.id, lib.name)))
                        },
                        modifier = contentRightModifier,
                        focusRequester = if (isSelected) selectedRailFocus else null,
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            TvRailProfileItem(
                session = session,
                expanded = showLabels,
                labelAlpha = labelAlpha,
                onClick = { dispatch(AppEvent.OpenProfilePicker) },
                modifier = contentRightModifier,
            )

            Spacer(Modifier.height(6.dp))

            val isSettingsSelected = activeNav == NavDestination.Settings
            TvRailItem(
                icon = ButterfinIcons.Settings,
                label = stringResource(R.string.settings_title),
                selected = isSettingsSelected,
                expanded = showLabels,
                labelAlpha = labelAlpha,
                onClick = { dispatch(AppEvent.SelectNav(NavDestination.Settings)) },
                modifier = contentRightModifier,
                focusRequester = if (isSettingsSelected) selectedRailFocus else null,
            )
        }
    }
}

@Composable
private fun TvRailProfileItem(
    session: SessionSummary,
    expanded: Boolean,
    labelAlpha: () -> Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val switchProfileDescription = stringResource(R.string.nav_switch_profile, session.username)
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = RAIL_ITEM_SHAPE)
        }
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = RAIL_ITEM_SHAPE),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = colors.mutedText,
                focusedContainerColor = colors.accent.copy(alpha = 0.24f),
                focusedContentColor = Color.White,
            ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        border = ClickableSurfaceDefaults.border(focusedBorder = focusedBorder),
        glow = ClickableSurfaceDefaults.glow(),
        modifier =
            modifier
                .fillMaxWidth()
                .height(40.dp)
                .semantics { contentDescription = switchProfileDescription },
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UserAvatar(
                avatarUrl = session.avatarUrl,
                username = session.username,
                size = 22.dp,
                highlighted = true,
            )
            if (expanded) {
                Spacer(Modifier.width(10.dp))
                Text(
                    text = session.username,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.graphicsLayer { alpha = labelAlpha() },
                )
            }
        }
    }
}

@Composable
private fun TvRailItem(
    icon: ImageVector,
    label: String,
    selected: Boolean?,
    expanded: Boolean,
    labelAlpha: () -> Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    val colors = ButterfinTheme.colors
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = RAIL_ITEM_SHAPE)
        }
    val itemModifier =
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .then(
                if (focusRequester != null) {
                    Modifier.focusRequester(focusRequester)
                } else {
                    Modifier
                },
            )
    val content: @Composable () -> Unit = {
        Row(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(20.dp),
            )
            if (expanded) {
                Spacer(Modifier.width(12.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.graphicsLayer { alpha = labelAlpha() },
                )
            }
        }
    }

    if (selected != null) {
        Surface(
            selected = selected,
            onClick = onClick,
            shape = SelectableSurfaceDefaults.shape(shape = RAIL_ITEM_SHAPE),
            colors =
                SelectableSurfaceDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = colors.mutedText,
                    selectedContainerColor = colors.accent.copy(alpha = 0.18f),
                    selectedContentColor = colors.accent,
                    focusedContainerColor = colors.accent.copy(alpha = 0.26f),
                    focusedContentColor = Color.White,
                    focusedSelectedContainerColor = colors.accent.copy(alpha = 0.34f),
                    focusedSelectedContentColor = Color.White,
                ),
            scale =
                SelectableSurfaceDefaults.scale(
                    focusedScale = 1.0f,
                    focusedSelectedScale = 1.0f,
                ),
            border =
                SelectableSurfaceDefaults.border(
                    focusedBorder = focusedBorder,
                    focusedSelectedBorder = focusedBorder,
                ),
            glow = SelectableSurfaceDefaults.glow(),
            modifier = itemModifier,
        ) {
            content()
        }
    } else {
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(shape = RAIL_ITEM_SHAPE),
            colors =
                ClickableSurfaceDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = colors.mutedText,
                    focusedContainerColor = colors.accent.copy(alpha = 0.26f),
                    focusedContentColor = Color.White,
                ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
            border = ClickableSurfaceDefaults.border(focusedBorder = focusedBorder),
            glow = ClickableSurfaceDefaults.glow(),
            modifier = itemModifier,
        ) {
            content()
        }
    }
}

@Composable
private fun TvTransientOverlay(
    isOpeningPlayback: Boolean,
    transientError: String?,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val message: String
    val accentColor: Color
    when {
        isOpeningPlayback -> {
            message = stringResource(R.string.playback_starting)
            accentColor = colors.accent
        }

        transientError != null -> {
            message = transientError
            accentColor = MaterialTheme.colorScheme.error
        }

        else -> {
            return
        }
    }

    Box(
        modifier =
            modifier
                .widthIn(max = 560.dp)
                .clip(TRANSIENT_OVERLAY_SHAPE)
                .background(colors.railSurface.copy(alpha = 0.94f))
                .border(1.dp, accentColor, TRANSIENT_OVERLAY_SHAPE)
                .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = accentColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
