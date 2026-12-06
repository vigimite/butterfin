package dev.butterfin.app.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.tv.material3.Border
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
import dev.butterfin.app.state.PlaybackStopSnapshot
import dev.butterfin.app.state.ReadyState
import dev.butterfin.app.ui.player.PlayerScreen
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinMark
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.requestFocusSafely
import uniffi.butterfin_core.IdleBackdropItem
import uniffi.butterfin_core.LibrarySummary
import uniffi.butterfin_core.MediaRail

private val RAIL_ITEM_SHAPE = RoundedCornerShape(8.dp)
private val RAIL_INDICATOR_SHAPE = RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp)
private val EXIT_DIALOG_SHAPE = RoundedCornerShape(14.dp)
private const val IDLE_OVERLAY_ENTER_FADE_MS = 600
private const val IDLE_OVERLAY_EXIT_FADE_MS = 220

private class FocusFlag(var isFocused: Boolean = false)

private class PlaybackStopperRef(var stop: (() -> PlaybackStopSnapshot?)? = null)

@Stable
internal class TvLibraryScrollMemory {
    val gridState: LazyGridState = LazyGridState()
    var lastQueryKey: Any? = null
    var focusedItemId: String? = null
}

@OptIn(ExperimentalFoundationApi::class)
private val HOME_BROWSE_CACHE_WINDOW = LazyLayoutCacheWindow(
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

    private val libraryStates = mutableMapOf<String, TvLibraryScrollMemory>()

    val favoritesColumnState: LazyListState = LazyListState()
    private val favoritesRowStates = mutableMapOf<FavoritesSection, LazyListState>()
    private val favoritesGridStates = mutableMapOf<FavoritesSection, LazyGridState>()
    var favoritesFocusedSection: FavoritesSection? = null
    var favoritesFocusedItemId: String? = null

    fun homeRowState(railId: String): LazyListState =
        homeRowStates.getOrPut(railId) { LazyListState(cacheWindow = HOME_BROWSE_CACHE_WINDOW) }

    fun libraryState(libraryId: String): TvLibraryScrollMemory =
        libraryStates.getOrPut(libraryId) { TvLibraryScrollMemory() }

    fun favoritesRowState(section: FavoritesSection): LazyListState =
        favoritesRowStates.getOrPut(section) { LazyListState() }

    fun favoritesGridState(section: FavoritesSection): LazyGridState =
        favoritesGridStates.getOrPut(section) { LazyGridState() }
}

internal suspend fun requestFocusWithRetry(focusRequester: FocusRequester): Boolean {
    if (focusRequester.requestFocusSafely()) return true
    repeat(3) {
        withFrameNanos {}
        if (focusRequester.requestFocusSafely()) return true
    }
    return false
}

private suspend fun restoreFocusGroup(focusRequester: FocusRequester) {
    if (focusRequester.restoreFocusedChild()) return
    withFrameNanos {}
    if (!focusRequester.restoreFocusedChild()) {
        focusRequester.requestFocusSafely()
    }
}

@Composable
internal fun TvRoot(
    state: AppUiState,
    dispatch: (AppEvent) -> Unit,
    idleTracker: IdleTracker? = null,
    loadIdleBackdrops: suspend () -> List<IdleBackdropItem> = { emptyList() },
    showExitDialog: Boolean = false,
    onDismissExitDialog: () -> Unit = {},
    onConfirmExit: (PlaybackStopSnapshot?) -> Unit = {},
) {
    val rootContentFocus = remember { FocusRequester() }
    val rootFocusFlag = remember { FocusFlag() }
    val playbackStopper = remember { PlaybackStopperRef() }
    val registerExitStopper = remember(playbackStopper) {
        { stopper: (() -> PlaybackStopSnapshot?)? -> playbackStopper.stop = stopper }
    }
    val onPlaybackActiveChanged = remember(idleTracker) {
        { isPlaying: Boolean -> idleTracker?.setPlaybackActive(isPlaying) ?: Unit }
    }
    var wasExitDialogOpen by remember { mutableStateOf(false) }

    LaunchedEffect(showExitDialog) {
        if (showExitDialog) {
            if (!wasExitDialogOpen) {
                rootContentFocus.saveFocusedChild()
            }
            wasExitDialogOpen = true
        } else if (wasExitDialogOpen) {
            wasExitDialogOpen = false
            restoreFocusGroup(rootContentFocus)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onFocusChanged { rootFocusFlag.isFocused = it.hasFocus }
                .focusRequester(rootContentFocus)
                .focusRestorer()
                .focusGroup(),
        ) {
            when (state) {
                is AppUiState.Booting -> Box(
                    modifier = Modifier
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

                is AppUiState.SignIn -> TvSignInScreen(
                    state = state,
                    dispatch = dispatch,
                    exitDialogOpen = showExitDialog,
                )

                is AppUiState.Ready -> TvReadyContent(
                    ready = state.ready,
                    dispatch = dispatch,
                    exitDialogOpen = showExitDialog,
                    onRegisterExitStopper = registerExitStopper,
                    onPlaybackActiveChanged = onPlaybackActiveChanged,
                )
            }
        }

        if (idleTracker != null) {
            val ready = (state as? AppUiState.Ready)?.ready
            TvIdleOverlayHost(
                idleTracker = idleTracker,
                enabled = ready != null && !showExitDialog,
                timeoutMinutes = state.settings.idleTimeoutMinutes,
                homeRails = ready?.home?.rails.orEmpty(),
                loadIdleBackdrops = loadIdleBackdrops,
                rootContentFocus = rootContentFocus,
                rootFocusFlag = rootFocusFlag,
            )
        }

        if (showExitDialog) {
            TvExitConfirmDialog(
                onDismiss = onDismissExitDialog,
                onConfirmExit = { onConfirmExit(playbackStopper.stop?.invoke()) },
            )
        }
    }
}

@Composable
private fun TvIdleOverlayHost(
    idleTracker: IdleTracker,
    enabled: Boolean,
    timeoutMinutes: UInt?,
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
    var wasIdle by remember { mutableStateOf(false) }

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
        visible = isIdle && activeEnabled,
        enter = fadeIn(animationSpec = tween(durationMillis = IDLE_OVERLAY_ENTER_FADE_MS)),
        exit = fadeOut(animationSpec = tween(durationMillis = IDLE_OVERLAY_EXIT_FADE_MS)),
    ) {
        TvIdleScreen(
            homeRails = homeRails,
            loadIdleBackdrops = loadIdleBackdrops,
        )
    }
}

@Composable
private fun TvReadyContent(
    ready: ReadyState,
    dispatch: (AppEvent) -> Unit,
    exitDialogOpen: Boolean,
    onRegisterExitStopper: ((() -> PlaybackStopSnapshot?)?) -> Unit,
    onPlaybackActiveChanged: (Boolean) -> Unit,
) {
    val dest = ready.currentDestination
    val screenFocus = remember(dest) { FocusRequester() }
    val browseMemory = remember(ready.session.userId) { TvBrowseFocusMemory() }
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
                restoreFocusGroup(screenFocus)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ButterfinTheme.colors.background),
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
                suspendPlayback = exitDialogOpen,
                onRegisterExitStopper = onRegisterExitStopper,
                onPlaybackActiveChanged = onPlaybackActiveChanged,
            )
        } else {
            val selectedItemId = ready.contextMenu?.itemId
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .focusRequester(screenFocus)
                    .focusRestorer()
                    .focusGroup(),
            ) {
                when (dest) {
                    is AppDestination.Series -> {
                        BackHandler(enabled = !exitDialogOpen) { dispatch(AppEvent.NavigateBack) }
                        TvSeriesScreen(
                            state = ready.seriesState(dest.seriesId, dest.titleHint),
                            dispatch = dispatch,
                            selectedItemId = selectedItemId,
                        )
                    }

                    is AppDestination.Detail -> {
                        BackHandler(enabled = !exitDialogOpen) { dispatch(AppEvent.NavigateBack) }
                        TvDetailScreen(
                            state = ready.detailState(dest.itemId, dest.titleHint),
                            dispatch = dispatch,
                            selectedItemId = selectedItemId,
                            exitDialogOpen = exitDialogOpen,
                        )
                    }

                    is AppDestination.Collection -> {
                        BackHandler(enabled = !exitDialogOpen) { dispatch(AppEvent.NavigateBack) }
                        TvCollectionScreen(
                            state = ready.collectionState(dest.collectionId, dest.titleHint),
                            dispatch = dispatch,
                            selectedItemId = selectedItemId,
                            exitDialogOpen = exitDialogOpen,
                        )
                    }

                    is AppDestination.Genre -> {
                        BackHandler(enabled = !exitDialogOpen) { dispatch(AppEvent.NavigateBack) }
                        TvGenreScreen(
                            state = ready.genreState(dest.genre),
                            dispatch = dispatch,
                            selectedItemId = selectedItemId,
                            exitDialogOpen = exitDialogOpen,
                        )
                    }

                    AppDestination.Search -> {
                        BackHandler(enabled = !exitDialogOpen) { dispatch(AppEvent.NavigateBack) }
                        TvSearchScreen(
                            state = ready.search,
                            dispatch = dispatch,
                            selectedItemId = selectedItemId,
                        )
                    }

                    AppDestination.Home,
                    AppDestination.Favorites,
                    is AppDestination.Library,
                    AppDestination.Settings -> {
                        TvBrowseShell(
                            ready = ready,
                            selectedItemId = selectedItemId,
                            exitDialogOpen = exitDialogOpen,
                            browseMemory = browseMemory,
                            dispatch = dispatch,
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
                backEnabled = !exitDialogOpen,
            )
        }

        if (dest !is AppDestination.Player) {
            TvTransientOverlay(
                isOpeningPlayback = ready.isOpeningPlayback,
                transientError = ready.transientError,
                modifier = Modifier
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
    exitDialogOpen: Boolean,
    browseMemory: TvBrowseFocusMemory,
    dispatch: (AppEvent) -> Unit,
) {
    val railFocus = remember { FocusRequester() }
    val railFocusFlag = remember { FocusFlag() }
    val onRailFocusChanged = remember(railFocusFlag) {
        { focused: Boolean -> railFocusFlag.isFocused = focused }
    }
    var blockAutoRailFocus by remember { mutableStateOf(true) }
    val onContentFocused = remember {
        { blockAutoRailFocus = false }
    }
    val contentFocus = remember(ready.activeNav) { FocusRequester() }
    val initialContentFocus = remember(ready.activeNav) { FocusRequester() }
    val autoFocusContent = remember(ready.activeNav) { !railFocusFlag.isFocused }

    LaunchedEffect(Unit) {
        repeat(3) { withFrameNanos {} }
        blockAutoRailFocus = false
    }

    BackHandler(enabled = !exitDialogOpen) {
        if (railFocusFlag.isFocused) {
            contentFocus.requestFocusSafely()
        } else {
            blockAutoRailFocus = false
            railFocus.requestFocusSafely()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        key(ready.activeNav) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 48.dp)
                    .focusRequester(contentFocus)
                    .focusRestorer(initialContentFocus)
                    .focusGroup(),
            ) {
                when (val nav = ready.activeNav) {
                    NavDestination.Home -> TvHomeScreen(
                        home = ready.home,
                        dispatch = dispatch,
                        railFocus = railFocus,
                        initialFocus = initialContentFocus,
                        browseMemory = browseMemory,
                        autoFocusContent = autoFocusContent,
                        onContentFocused = onContentFocused,
                        selectedItemId = selectedItemId,
                    )

                    NavDestination.Favorites -> TvFavoritesScreen(
                        favorites = ready.favorites,
                        dispatch = dispatch,
                        railFocus = railFocus,
                        initialFocus = initialContentFocus,
                        browseMemory = browseMemory,
                        autoFocusContent = autoFocusContent,
                        onContentFocused = onContentFocused,
                        selectedItemId = selectedItemId,
                    )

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
                            exitDialogOpen = exitDialogOpen,
                        )
                    }

                    NavDestination.Settings -> TvSettingsScreen(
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
                        lastCrashLog = ready.lastCrashLog,
                        exitDialogOpen = exitDialogOpen,
                    )
                }
            }
        }

        TvOverlayRail(
            activeNav = ready.activeNav,
            libraries = ready.home.libraries,
            railFocus = railFocus,
            contentFocus = contentFocus,
            allowFocus = !blockAutoRailFocus,
            onRailFocusChanged = onRailFocusChanged,
            dispatch = dispatch,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight(),
        )
    }
}

@Composable
private fun TvOverlayRail(
    activeNav: NavDestination,
    libraries: List<LibrarySummary>,
    railFocus: FocusRequester,
    contentFocus: FocusRequester,
    allowFocus: Boolean,
    onRailFocusChanged: (Boolean) -> Unit,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    var railHasFocus by remember { mutableStateOf(false) }
    val selectedRailFocus = remember { FocusRequester() }
    val railWidth by animateDpAsState(
        targetValue = if (railHasFocus) 172.dp else 48.dp,
        label = "tvRailWidth",
    )
    val contentRightModifier = remember(contentFocus, allowFocus) {
        Modifier.focusProperties {
            canFocus = allowFocus
            right = contentFocus
        }
    }

    Row(modifier = modifier) {
        Column(
            modifier = Modifier
                .width(railWidth)
                .fillMaxHeight()
                .background(colors.railSurface)
                .clipToBounds()
                .onFocusChanged {
                    val hasFocus = it.hasFocus
                    railHasFocus = hasFocus
                    onRailFocusChanged(hasFocus)
                }
                .focusRequester(railFocus)
                .focusProperties {
                    onEnter = {
                        if (allowFocus) {
                            selectedRailFocus.requestFocusSafely()
                        } else {
                            cancelFocusChange()
                        }
                    }
                }
                .focusGroup()
                .padding(horizontal = 6.dp, vertical = 14.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 6.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ButterfinMark(size = 24.dp)
                if (railHasFocus) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item(key = "nav-home") {
                    TvRailItem(
                        icon = ButterfinIcons.Home,
                        label = stringResource(R.string.nav_home),
                        selected = activeNav == NavDestination.Home,
                        expanded = railHasFocus,
                        onClick = { dispatch(AppEvent.SelectNav(NavDestination.Home)) },
                        modifier = contentRightModifier,
                        focusRequester = if (activeNav == NavDestination.Home) selectedRailFocus else null,
                    )
                }
                item(key = "nav-favorites") {
                    TvRailItem(
                        icon = ButterfinIcons.Favorite,
                        label = stringResource(R.string.nav_favorites),
                        selected = activeNav == NavDestination.Favorites,
                        expanded = railHasFocus,
                        onClick = { dispatch(AppEvent.SelectNav(NavDestination.Favorites)) },
                        modifier = contentRightModifier,
                        focusRequester = if (activeNav == NavDestination.Favorites) selectedRailFocus else null,
                    )
                }
                items(
                    items = libraries,
                    key = { lib -> "nav-lib-${lib.id}" },
                ) { lib ->
                    val activeLib = activeNav as? NavDestination.Library
                    val isSelected = activeLib?.libraryId == lib.id
                    TvRailItem(
                        icon = ButterfinIcons.forLibrary(lib.kind),
                        label = lib.name,
                        selected = isSelected,
                        expanded = railHasFocus,
                        onClick = {
                            dispatch(AppEvent.SelectNav(NavDestination.Library(lib.id, lib.name)))
                        },
                        modifier = contentRightModifier,
                        focusRequester = if (isSelected) selectedRailFocus else null,
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            val isSettingsSelected = activeNav == NavDestination.Settings
            TvRailItem(
                icon = ButterfinIcons.Settings,
                label = stringResource(R.string.settings_title),
                selected = isSettingsSelected,
                expanded = railHasFocus,
                onClick = { dispatch(AppEvent.SelectNav(NavDestination.Settings)) },
                modifier = contentRightModifier,
                focusRequester = if (isSettingsSelected) selectedRailFocus else null,
            )
        }

        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(colors.subtleBorder.copy(alpha = 0.45f)),
        )
    }
}

@Composable
private fun TvRailItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    val colors = ButterfinTheme.colors
    val focusedBorder = remember(colors.accent) {
        Border(BorderStroke(2.dp, colors.accent), shape = RAIL_ITEM_SHAPE)
    }
    Surface(
        selected = selected,
        onClick = onClick,
        shape = SelectableSurfaceDefaults.shape(shape = RAIL_ITEM_SHAPE),
        colors = SelectableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = colors.mutedText,
            selectedContainerColor = colors.accent.copy(alpha = 0.16f),
            selectedContentColor = colors.accent,
            focusedContainerColor = colors.accent.copy(alpha = 0.24f),
            focusedContentColor = Color.White,
            focusedSelectedContainerColor = colors.accent.copy(alpha = 0.30f),
            focusedSelectedContentColor = Color.White,
        ),
        scale = SelectableSurfaceDefaults.scale(
            focusedScale = 1.0f,
            focusedSelectedScale = 1.0f,
        ),
        border = SelectableSurfaceDefaults.border(
            focusedBorder = focusedBorder,
            focusedSelectedBorder = focusedBorder,
        ),
        glow = SelectableSurfaceDefaults.glow(),
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .then(
                if (focusRequester != null) {
                    Modifier.focusRequester(focusRequester)
                } else {
                    Modifier
                },
            ),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .width(3.dp)
                        .height(16.dp)
                        .clip(RAIL_INDICATOR_SHAPE)
                        .background(colors.accent),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 9.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    modifier = Modifier.size(17.dp),
                )
                if (expanded) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun TvExitConfirmDialog(
    onDismiss: () -> Unit,
    onConfirmExit: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val cancelFocus = remember { FocusRequester() }
    val exitFocus = remember { FocusRequester() }
    val confirmKeyGuard = rememberConfirmKeyGuard(Unit)

    BackHandler(onBack = onDismiss)

    LaunchedEffect(Unit) {
        withFrameNanos {}
        cancelFocus.requestFocusSafely()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.64f))
            .confirmKeyGuard(confirmKeyGuard)
            .padding(horizontal = 48.dp, vertical = 36.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 340.dp, max = 440.dp)
                .clip(EXIT_DIALOG_SHAPE)
                .background(colors.railSurface.copy(alpha = 0.96f))
                .border(1.dp, colors.subtleBorder.copy(alpha = 0.75f), EXIT_DIALOG_SHAPE)
                .focusGroup()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.exit_confirm_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                )
                Text(
                    text = stringResource(R.string.exit_confirm_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.mutedText,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvActionButton(
                    label = stringResource(R.string.action_cancel),
                    onClick = onDismiss,
                    primary = false,
                    modifier = Modifier
                        .focusRequester(cancelFocus)
                        .focusProperties {
                            left = FocusRequester.Cancel
                            up = FocusRequester.Cancel
                            down = FocusRequester.Cancel
                            right = exitFocus
                        },
                )
                TvActionButton(
                    label = stringResource(R.string.action_exit),
                    onClick = onConfirmExit,
                    primary = true,
                    modifier = Modifier
                        .focusRequester(exitFocus)
                        .focusProperties {
                            left = cancelFocus
                            right = FocusRequester.Cancel
                            up = FocusRequester.Cancel
                            down = FocusRequester.Cancel
                        },
                )
            }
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

        else -> return
    }

    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .widthIn(max = 560.dp)
            .clip(shape)
            .background(colors.railSurface.copy(alpha = 0.94f))
            .border(1.dp, accentColor, shape)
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
