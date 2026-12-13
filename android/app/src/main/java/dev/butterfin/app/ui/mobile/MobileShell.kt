package dev.butterfin.app.ui.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.butterfin.app.PipAction
import dev.butterfin.app.PlayerPipState
import dev.butterfin.app.R
import dev.butterfin.app.downloads.DownloadsState
import dev.butterfin.app.downloads.formatBytesCompact
import dev.butterfin.app.state.AppDestination
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.AppUiState
import dev.butterfin.app.state.ItemContextMenu
import dev.butterfin.app.state.NavDestination
import dev.butterfin.app.state.ReadyState
import dev.butterfin.app.state.RemoteControlState
import dev.butterfin.app.state.RemoteSubtitleSource
import dev.butterfin.app.state.toSafeLong
import dev.butterfin.app.ui.player.PlayerScreen
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.ContextMenuAction
import dev.butterfin.app.ui.shared.buildContextMenuActions
import dev.butterfin.app.ui.shared.butterfinAmbientBackground
import dev.butterfin.app.ui.shared.itemSubtitleText
import dev.butterfin.app.ui.shared.topRoundedSheetBorder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import uniffi.butterfin_core.DownloadDeleteScope
import uniffi.butterfin_core.DownloadStatus
import uniffi.butterfin_core.DownloadTarget
import uniffi.butterfin_core.LibrarySummary
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.PlaybackPreference
import uniffi.butterfin_core.SearchScope

private val MOBILE_MENU_SHEET_CORNER_RADIUS = 18.dp
private val MOBILE_MENU_SHEET_SHAPE =
    RoundedCornerShape(
        topStart = MOBILE_MENU_SHEET_CORNER_RADIUS,
        topEnd = MOBILE_MENU_SHEET_CORNER_RADIUS,
    )
private val MOBILE_MENU_ROW_SHAPE = RoundedCornerShape(10.dp)
private val MOBILE_LIBRARY_SWITCHER_SHAPE = RoundedCornerShape(8.dp)
private const val HOME_TOP_BAR_TRANSITION_MS = 220
private const val HOME_TOP_BAR_SCROLLED_ALPHA = 0.94f
private val MOBILE_HOME_TOP_BAR_HEIGHT = 64.dp
private val EMPTY_REMOTE_CONTROL_STATE: StateFlow<RemoteControlState> = MutableStateFlow(RemoteControlState())
private val EMPTY_DOWNLOADS_STATE: StateFlow<DownloadsState> = MutableStateFlow(DownloadsState())
internal const val MOBILE_HOME_TOP_BAR_TEST_TAG = "mobile-home-top-bar"
internal const val MOBILE_HOME_TOP_BAR_OVERLAY_TEST_TAG = "mobile-home-top-bar-overlay"
internal const val MOBILE_HOME_TOP_BAR_SCROLLED_TEST_TAG = "mobile-home-top-bar-scrolled"

@Composable
internal fun mobileScaffoldWindowInsets(): WindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun mobileTopAppBarWindowInsets(): WindowInsets =
    TopAppBarDefaults.windowInsets.union(
        WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
    )

@Composable
fun MobileRoot(
    state: AppUiState,
    dispatch: (AppEvent) -> Unit,
    remoteControl: StateFlow<RemoteControlState> = EMPTY_REMOTE_CONTROL_STATE,
    downloads: StateFlow<DownloadsState> = EMPTY_DOWNLOADS_STATE,
    isInPictureInPictureMode: Boolean = false,
    shouldSuppressAutoPauseOnStop: () -> Boolean = { false },
    onPipStateChanged: (PlayerPipState) -> Unit = {},
    onRegisterPipHandlers: (((PipAction) -> Unit)?, (() -> Unit)?) -> Unit = { _, _ -> },
) {
    val downloadsHolder = remember(downloads) { DownloadsStateHolder(downloads.value) }
    LaunchedEffect(downloads, downloadsHolder) {
        downloads.collect { downloadsHolder.state = it }
    }
    CompositionLocalProvider(
        LocalDownloadsStateHolder provides downloadsHolder,
    ) {
        when (state) {
            is AppUiState.Booting -> {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    contentWindowInsets = mobileScaffoldWindowInsets(),
                ) { innerPadding ->
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .padding(innerPadding),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = ButterfinTheme.colors.accent)
                    }
                }
            }

            is AppUiState.ProfilePicker -> {
                MobileProfilePickerScreen(
                    state = state,
                    dispatch = dispatch,
                )
            }

            is AppUiState.SignIn -> {
                MobileSignInScreen(
                    state = state,
                    dispatch = dispatch,
                )
            }

            is AppUiState.Ready -> {
                MobileReadyShell(
                    ready = state.ready,
                    dispatch = dispatch,
                    remoteControl = remoteControl,
                    isInPictureInPictureMode = isInPictureInPictureMode,
                    shouldSuppressAutoPauseOnStop = shouldSuppressAutoPauseOnStop,
                    onPipStateChanged = onPipStateChanged,
                    onRegisterPipHandlers = onRegisterPipHandlers,
                )
            }
        }
    }
}

@Composable
private fun MobileReadyShell(
    ready: ReadyState,
    dispatch: (AppEvent) -> Unit,
    remoteControl: StateFlow<RemoteControlState>,
    isInPictureInPictureMode: Boolean,
    shouldSuppressAutoPauseOnStop: () -> Boolean,
    onPipStateChanged: (PlayerPipState) -> Unit,
    onRegisterPipHandlers: (((PipAction) -> Unit)?, (() -> Unit)?) -> Unit,
) {
    val dest = ready.currentDestination
    MobileRemoteBarHost(
        dest = dest,
        remoteControl = remoteControl,
        dispatch = dispatch,
        overlays = {
            val contextMenu = ready.contextMenu
            if (contextMenu != null && dest !is AppDestination.Player) {
                MobileContextMenuOverlay(menu = contextMenu, dispatch = dispatch)
            }
            val downloadSheet = ready.downloadSheet
            if (downloadSheet != null && dest !is AppDestination.Player) {
                MobileDownloadBottomSheet(sheet = downloadSheet, dispatch = dispatch)
            }
            if (dest !is AppDestination.Player) {
                MobileRemoteOverlays(
                    remoteControl = remoteControl,
                    seekBackSeconds = ready.settings.seekBackSeconds.toInt(),
                    seekForwardSeconds = ready.settings.seekForwardSeconds.toInt(),
                    dispatch = dispatch,
                )
            }
        },
    ) {
        when (dest) {
            is AppDestination.Player -> {
                PlayerScreen(
                    plan = dest.plan,
                    isReloading = dest.isReloading,
                    reloadError = ready.transientError,
                    isTv = false,
                    dispatch = dispatch,
                    seekBackSeconds = ready.settings.seekBackSeconds.toInt(),
                    seekForwardSeconds = ready.settings.seekForwardSeconds.toInt(),
                    subtitleStyle = ready.settings.subtitleStyle,
                    segmentSkipPreferences = ready.settings.segmentSkipPreferences,
                    autoPlayNextEpisode = ready.settings.autoPlayNextEpisode,
                    defaultAudioOffsetMs = ready.settings.audioOffsetMs,
                    audioNormalizationMode = ready.settings.audioNormalizationMode,
                    timeFormat = ready.settings.timeFormat,
                    isInPictureInPictureMode = isInPictureInPictureMode,
                    shouldSuppressAutoPauseOnStop = shouldSuppressAutoPauseOnStop,
                    onPipStateChanged = onPipStateChanged,
                    onRegisterPipHandlers = onRegisterPipHandlers,
                    remoteSubtitleSearch =
                        ready.remoteSubtitleSearch?.takeIf {
                            it.source == RemoteSubtitleSource.Player && it.itemId == dest.plan.itemId
                        },
                    languageSettings = ready.languageSettings,
                )
            }

            is AppDestination.Series -> {
                BackHandler { dispatch(AppEvent.NavigateBack) }
                MobileSeriesScreen(
                    series = ready.seriesState(dest.seriesId, dest.titleHint),
                    isOpeningPlayback = ready.isOpeningPlayback,
                    transientError = ready.transientError,
                    dispatch = dispatch,
                )
            }

            is AppDestination.Detail -> {
                BackHandler { dispatch(AppEvent.NavigateBack) }
                MobileDetailScreen(
                    detailState = ready.detailState(dest.itemId, dest.titleHint),
                    isOpeningPlayback = ready.isOpeningPlayback,
                    transientError = ready.transientError,
                    dispatch = dispatch,
                    remoteSubtitleSearch =
                        ready.remoteSubtitleSearch?.takeIf {
                            it.source == RemoteSubtitleSource.Detail && it.itemId == dest.itemId
                        },
                    languageSettings = ready.languageSettings,
                )
            }

            is AppDestination.Collection -> {
                BackHandler { dispatch(AppEvent.NavigateBack) }
                MobileCollectionScreen(
                    collection = ready.collectionState(dest.collectionId, dest.titleHint),
                    isOpeningPlayback = ready.isOpeningPlayback,
                    transientError = ready.transientError,
                    dispatch = dispatch,
                )
            }

            is AppDestination.Genre -> {
                BackHandler { dispatch(AppEvent.NavigateBack) }
                MobileGenreScreen(
                    genreState = ready.genreState(dest.genre),
                    isOpeningPlayback = ready.isOpeningPlayback,
                    transientError = ready.transientError,
                    dispatch = dispatch,
                )
            }

            AppDestination.Search -> {
                BackHandler { dispatch(AppEvent.NavigateBack) }
                MobileSearchScreen(
                    search = ready.search,
                    isOpeningPlayback = ready.isOpeningPlayback,
                    transientError = ready.transientError,
                    dispatch = dispatch,
                )
            }

            AppDestination.Downloads -> {
                BackHandler { dispatch(AppEvent.NavigateBack) }
                MobileDownloadsScreen(dispatch = dispatch)
            }

            AppDestination.Home,
            AppDestination.Favorites,
            is AppDestination.Library,
            AppDestination.Settings,
            -> {
                BackHandler(enabled = dest !is AppDestination.Home) {
                    dispatch(AppEvent.SelectNav(NavDestination.Home))
                }
                MobileTabbedScaffold(
                    activeNav = ready.activeNav,
                    ready = ready,
                    remoteControl = remoteControl,
                    dispatch = dispatch,
                )
            }
        }
    }
}

@Immutable
private data class ContextMenuDownloadSlice(
    val downloadId: String,
    val status: DownloadStatus,
    val completedBytes: Long,
    val completedResumeMs: ULong,
)

@Composable
internal fun MobileContextMenuOverlay(
    menu: ItemContextMenu,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val download by rememberDownloadsSlice(menu.itemId) { state ->
        state.byItemId[menu.itemId]?.let { item ->
            val isCompleted = item.status == DownloadStatus.COMPLETED
            ContextMenuDownloadSlice(
                downloadId = item.downloadId,
                status = item.status,
                completedBytes = if (isCompleted) item.bytesDownloaded.toSafeLong() else 0L,
                completedResumeMs = if (isCompleted) item.resumePositionMs else 0uL,
            )
        }
    }
    val effectiveCanResume = menu.canResume || (download?.completedResumeMs ?: 0uL) > 0uL
    val effectiveMenu = if (effectiveCanResume == menu.canResume) menu else menu.copy(canResume = effectiveCanResume)
    val baseActions = buildContextMenuActions(effectiveMenu, dispatch)
    val downloadActions = buildMobileDownloadContextActions(effectiveMenu, download, dispatch)
    val actions =
        if (downloadActions.isEmpty()) {
            baseActions
        } else {
            val insertAt = baseActions.indexOfFirst { it.key == "details" }.let { if (it >= 0) it else baseActions.size }
            buildList(baseActions.size + downloadActions.size) {
                addAll(baseActions.subList(0, insertAt))
                addAll(downloadActions)
                addAll(baseActions.subList(insertAt, baseActions.size))
            }
        }
    val dismiss = { dispatch(AppEvent.DismissContextMenu) }

    BackHandler(onBack = dismiss)

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.56f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = dismiss,
                ),
    ) {
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .clip(MOBILE_MENU_SHEET_SHAPE)
                    .background(colors.railSurface)
                    .topRoundedSheetBorder(
                        color = colors.subtleBorder.copy(alpha = 0.65f),
                        cornerRadius = MOBILE_MENU_SHEET_CORNER_RADIUS,
                    ).clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ).navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = menu.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = itemSubtitleText(menu.subtitle)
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

            for (action in actions) {
                Surface(
                    onClick = action.onSelect,
                    shape = MOBILE_MENU_ROW_SHAPE,
                    color = Color.Transparent,
                    contentColor = Color.White,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = action.icon,
                            contentDescription = null,
                            tint = if (action.accented) colors.accent else Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = action.label,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun buildMobileDownloadContextActions(
    menu: ItemContextMenu,
    download: ContextMenuDownloadSlice?,
    dispatch: (AppEvent) -> Unit,
): List<ContextMenuAction> =
    buildList {
        when (menu.kind) {
            MediaKind.MOVIE,
            MediaKind.EPISODE,
            -> {
                when (download?.status) {
                    null -> {
                        add(
                            ContextMenuAction(
                                key = "download",
                                label = stringResource(R.string.action_download),
                                icon = ButterfinIcons.Download,
                                onSelect = {
                                    dispatch(AppEvent.OpenDownloadSheet(DownloadTarget.SingleItem(menu.itemId, null)))
                                },
                            ),
                        )
                    }

                    DownloadStatus.COMPLETED -> {
                        add(
                            ContextMenuAction(
                                key = "stream-online",
                                label = stringResource(R.string.action_stream_from_server),
                                icon = ButterfinIcons.Play,
                                onSelect = {
                                    dispatch(AppEvent.PlayItem(menu.itemId, menu.canResume, preference = PlaybackPreference.FORCE_ONLINE))
                                },
                            ),
                        )
                        add(
                            ContextMenuAction(
                                key = "remove-download",
                                label = stringResource(R.string.action_remove_download_size, formatBytesCompact(download.completedBytes)),
                                icon = ButterfinIcons.Delete,
                                onSelect = {
                                    dispatch(AppEvent.DismissContextMenu)
                                    dispatch(AppEvent.DeleteDownloads(DownloadDeleteScope.Item(download.downloadId)))
                                },
                            ),
                        )
                    }

                    DownloadStatus.QUEUED,
                    DownloadStatus.DOWNLOADING,
                    DownloadStatus.PAUSED,
                    DownloadStatus.FAILED,
                    -> {
                        downloadPauseOrRetryUi(download.status)?.let { action ->
                            add(
                                ContextMenuAction(
                                    key = if (action.pauseTarget) "pause-download" else "resume-download",
                                    label = stringResource(action.labelRes),
                                    icon = action.icon,
                                    onSelect = {
                                        dispatch(AppEvent.DismissContextMenu)
                                        dispatch(AppEvent.SetDownloadPaused(download.downloadId, paused = action.pauseTarget))
                                    },
                                ),
                            )
                        }
                        add(
                            ContextMenuAction(
                                key = "cancel-download",
                                label = stringResource(R.string.action_cancel),
                                icon = ButterfinIcons.Close,
                                onSelect = {
                                    dispatch(AppEvent.DismissContextMenu)
                                    dispatch(AppEvent.DeleteDownloads(DownloadDeleteScope.Item(download.downloadId)))
                                },
                            ),
                        )
                    }
                }
            }

            MediaKind.SERIES -> {
                add(
                    ContextMenuAction(
                        key = "download-series",
                        label = stringResource(R.string.action_download),
                        icon = ButterfinIcons.Download,
                        onSelect = {
                            dispatch(AppEvent.OpenDownloadSheet(DownloadTarget.SeriesBatch(menu.seriesId ?: menu.itemId, null)))
                        },
                    ),
                )
            }

            MediaKind.SEASON,
            MediaKind.COLLECTION,
            MediaKind.OTHER,
            -> Unit
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileTabbedScaffold(
    activeNav: NavDestination,
    ready: ReadyState,
    remoteControl: StateFlow<RemoteControlState>,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val homeListState = key(ready.session.accountId) { rememberLazyListState() }
    val homeHeroItems =
        remember(ready.home.rails, ready.home.isOffline) {
            buildMobileHomeHeroItems(ready.home.rails, isOffline = ready.home.isOffline)
        }
    val hasHomeHero = homeHeroItems.isNotEmpty()
    val targetLibrary =
        ready.library
            ?.takeIf { active ->
                ready.home.libraries.isEmpty() || ready.home.libraries.any { it.id == active.libraryId }
            }?.let { NavDestination.Library(it.libraryId, it.name) }
            ?: ready.home.libraries
                .firstOrNull()
                ?.let { NavDestination.Library(it.id, it.name) }

    Scaffold(
        modifier =
            Modifier
                .fillMaxSize()
                .then(
                    if (activeNav is NavDestination.Home && hasHomeHero) {
                        Modifier.background(colors.background)
                    } else {
                        Modifier.butterfinAmbientBackground(colors)
                    },
                ),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        contentWindowInsets = mobileScaffoldWindowInsets(),
        topBar = {
            when (activeNav) {
                NavDestination.Home -> {
                    MobileHomeFloatingTopBar(
                        serverName = ready.session.serverName,
                        username = ready.session.username,
                        listState = homeListState,
                        hasHero = hasHomeHero,
                        remoteControl = remoteControl,
                        onOpenDownloads = { dispatch(AppEvent.OpenDownloads) },
                        onOpenRemotePicker = { dispatch(AppEvent.OpenRemoteDevicePicker) },
                        onOpenSearch = { dispatch(AppEvent.OpenSearch(SearchScope.ALL)) },
                    )
                }

                NavDestination.Favorites,
                is NavDestination.Library,
                NavDestination.Settings,
                -> {
                    TopAppBar(
                        windowInsets = mobileTopAppBarWindowInsets(),
                        colors =
                            TopAppBarDefaults.topAppBarColors(
                                containerColor = Color.Transparent,
                                titleContentColor = MaterialTheme.colorScheme.onBackground,
                                actionIconContentColor = MaterialTheme.colorScheme.onBackground,
                                navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                            ),
                        title = {
                            when (activeNav) {
                                NavDestination.Favorites -> {
                                    Text(
                                        text = stringResource(R.string.nav_favorites),
                                        style = MaterialTheme.typography.titleLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                is NavDestination.Library -> {
                                    if (ready.home.libraries.size > 1) {
                                        MobileLibrarySwitcherTitle(
                                            activeLibraryId = activeNav.libraryId,
                                            activeLibraryName = activeNav.name,
                                            libraries = ready.home.libraries,
                                            onSelectLibrary = { library ->
                                                dispatch(
                                                    AppEvent.SelectNav(NavDestination.Library(library.id, library.name)),
                                                )
                                            },
                                        )
                                    } else {
                                        Text(
                                            text = activeNav.name,
                                            style = MaterialTheme.typography.titleLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }

                                NavDestination.Settings -> {
                                    Text(
                                        text = stringResource(R.string.settings_title),
                                        style = MaterialTheme.typography.titleLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                NavDestination.Home -> Unit
                            }
                        },
                        actions = {
                            if (activeNav is NavDestination.Favorites || activeNav is NavDestination.Library) {
                                MobileDownloadsTopBarButton(
                                    onClick = { dispatch(AppEvent.OpenDownloads) },
                                    tint = MaterialTheme.colorScheme.onBackground,
                                )
                                MobileRemoteCastButton(
                                    remoteControl = remoteControl,
                                    onClick = { dispatch(AppEvent.OpenRemoteDevicePicker) },
                                )
                            }
                            when (activeNav) {
                                NavDestination.Favorites -> {
                                    IconButton(onClick = { dispatch(AppEvent.OpenSearch(SearchScope.ALL)) }) {
                                        Icon(
                                            imageVector = ButterfinIcons.Search,
                                            contentDescription = stringResource(R.string.search_title),
                                        )
                                    }
                                }

                                is NavDestination.Library -> {
                                    IconButton(
                                        onClick = {
                                            dispatch(
                                                AppEvent.OpenSearch(
                                                    ready.defaultSearchScope(activeNav.libraryId),
                                                ),
                                            )
                                        },
                                    ) {
                                        Icon(
                                            imageVector = ButterfinIcons.Search,
                                            contentDescription = stringResource(R.string.search_title),
                                        )
                                    }
                                }

                                NavDestination.Home,
                                NavDestination.Settings,
                                -> Unit
                            }
                        },
                    )
                }
            }
        },
        bottomBar = {
            val homeLabel = stringResource(R.string.nav_home)
            val favoritesLabel = stringResource(R.string.nav_favorites)
            val librariesLabel = stringResource(R.string.nav_libraries)
            val settingsLabel = stringResource(R.string.settings_title)
            Column(modifier = Modifier.fillMaxWidth()) {
                MobileRemoteMiniBar(
                    remoteControl = remoteControl,
                    dispatch = dispatch,
                )
                NavigationBar(
                    containerColor = colors.railSurface,
                    windowInsets =
                        NavigationBarDefaults.windowInsets.union(
                            WindowInsets.displayCutout.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                        ),
                ) {
                    NavigationBarItem(
                        selected = activeNav is NavDestination.Home,
                        onClick = { dispatch(AppEvent.SelectNav(NavDestination.Home)) },
                        icon = { Icon(ButterfinIcons.Home, contentDescription = homeLabel) },
                        label = {
                            Text(
                                text = homeLabel,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                    NavigationBarItem(
                        selected = activeNav is NavDestination.Favorites,
                        onClick = { dispatch(AppEvent.SelectNav(NavDestination.Favorites)) },
                        icon = { Icon(ButterfinIcons.Favorite, contentDescription = favoritesLabel) },
                        label = {
                            Text(
                                text = favoritesLabel,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                    NavigationBarItem(
                        selected = activeNav is NavDestination.Library,
                        enabled = targetLibrary != null,
                        onClick = {
                            if (targetLibrary != null) {
                                dispatch(AppEvent.SelectNav(targetLibrary))
                            }
                        },
                        icon = { Icon(ButterfinIcons.Library, contentDescription = librariesLabel) },
                        label = {
                            Text(
                                text = librariesLabel,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                    NavigationBarItem(
                        selected = activeNav is NavDestination.Settings,
                        onClick = { dispatch(AppEvent.SelectNav(NavDestination.Settings)) },
                        icon = { Icon(ButterfinIcons.Settings, contentDescription = settingsLabel) },
                        label = {
                            Text(
                                text = settingsLabel,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        },
    ) { innerPadding ->
        when (activeNav) {
            NavDestination.Home -> {
                if (hasHomeHero) {
                    val layoutDirection = LocalLayoutDirection.current
                    val topBarInset = innerPadding.calculateTopPadding()
                    val homeBodyPadding =
                        PaddingValues(
                            start = innerPadding.calculateStartPadding(layoutDirection),
                            end = innerPadding.calculateEndPadding(layoutDirection),
                            bottom = innerPadding.calculateBottomPadding(),
                        )
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .padding(homeBodyPadding),
                    ) {
                        MobileHomeScreen(
                            home = ready.home,
                            dispatch = dispatch,
                            listState = homeListState,
                            topBarInset = topBarInset,
                            isOpeningPlayback = ready.isOpeningPlayback,
                            heroItems = homeHeroItems,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (ready.isOpeningPlayback || ready.transientError != null) {
                            Column(
                                modifier =
                                    Modifier
                                        .align(Alignment.TopCenter)
                                        .fillMaxWidth()
                                        .padding(top = topBarInset),
                            ) {
                                if (ready.isOpeningPlayback) {
                                    LinearProgressIndicator(
                                        modifier = Modifier.fillMaxWidth(),
                                        color = colors.accent,
                                        trackColor = colors.railSurface,
                                    )
                                }
                                if (ready.transientError != null) {
                                    Text(
                                        text = ready.transientError,
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .background(colors.background.copy(alpha = 0.92f))
                                                .padding(horizontal = 16.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .padding(innerPadding),
                    ) {
                        if (ready.isOpeningPlayback) {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = colors.accent,
                                trackColor = colors.railSurface,
                            )
                        }
                        if (ready.transientError != null) {
                            Text(
                                text = ready.transientError,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        MobileHomeScreen(
                            home = ready.home,
                            dispatch = dispatch,
                            listState = homeListState,
                            topBarInset = 0.dp,
                            isOpeningPlayback = ready.isOpeningPlayback,
                            heroItems = homeHeroItems,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            NavDestination.Favorites,
            is NavDestination.Library,
            NavDestination.Settings,
            -> {
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                ) {
                    if (ready.isOpeningPlayback) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = colors.accent,
                            trackColor = colors.railSurface,
                        )
                    }

                    if (ready.transientError != null) {
                        Text(
                            text = ready.transientError,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }

                    when (activeNav) {
                        NavDestination.Favorites -> {
                            MobileFavoritesScreen(
                                favorites = ready.favorites,
                                dispatch = dispatch,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        is NavDestination.Library -> {
                            MobileLibraryScreen(
                                library = ready.libraryState(activeNav.libraryId, activeNav.name),
                                dispatch = dispatch,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        NavDestination.Settings -> {
                            MobileSettingsScreen(
                                session = ready.session,
                                settings = ready.settings,
                                bitrateOptions = ready.bitrateOptions,
                                seekIntervalOptions = ready.seekIntervalOptions,
                                dispatch = dispatch,
                                modifier = Modifier.weight(1f),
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
                            )
                        }

                        NavDestination.Home -> Unit
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileHomeFloatingTopBar(
    serverName: String,
    username: String,
    listState: LazyListState,
    hasHero: Boolean,
    remoteControl: StateFlow<RemoteControlState>,
    onOpenDownloads: () -> Unit,
    onOpenRemotePicker: () -> Unit,
    onOpenSearch: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(MOBILE_HOME_TOP_BAR_TEST_TAG),
    ) {
        MobileHomeTopBarBackdrop(
            listState = listState,
            hasHero = hasHero,
            backgroundColor = colors.background,
            modifier = Modifier.matchParentSize(),
        )
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(mobileTopAppBarWindowInsets())
                    .height(MOBILE_HOME_TOP_BAR_HEIGHT)
                    .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.home_session_header, serverName, username),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.84f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            MobileDownloadsTopBarButton(
                onClick = onOpenDownloads,
                tint = MaterialTheme.colorScheme.onBackground,
            )
            MobileRemoteCastButton(
                remoteControl = remoteControl,
                onClick = onOpenRemotePicker,
                tint = MaterialTheme.colorScheme.onBackground,
            )
            IconButton(onClick = onOpenSearch) {
                Icon(
                    imageVector = ButterfinIcons.Search,
                    contentDescription = stringResource(R.string.search_title),
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
        }
    }
}

@Composable
private fun MobileHomeTopBarBackdrop(
    listState: LazyListState,
    hasHero: Boolean,
    backgroundColor: Color,
    modifier: Modifier = Modifier,
) {
    val isScrolled by
        remember(listState, hasHero) {
            derivedStateOf {
                if (!hasHero) {
                    true
                } else if (listState.firstVisibleItemIndex > 0) {
                    true
                } else {
                    val heroSize =
                        listState.layoutInfo.visibleItemsInfo
                            .firstOrNull { it.index == 0 }
                            ?.size
                            ?: 0
                    heroSize > 0 && listState.firstVisibleItemScrollOffset >= heroSize / 2
                }
            }
        }
    val solidAlpha =
        animateFloatAsState(
            targetValue = if (isScrolled) 1f else 0f,
            animationSpec = tween(durationMillis = HOME_TOP_BAR_TRANSITION_MS),
            label = "mobileHomeTopBarBackdrop",
        )
    val solidBarColor =
        remember(backgroundColor) {
            backgroundColor.copy(alpha = HOME_TOP_BAR_SCROLLED_ALPHA)
        }

    Box(
        modifier =
            modifier
                .testTag(
                    if (isScrolled) {
                        MOBILE_HOME_TOP_BAR_SCROLLED_TEST_TAG
                    } else {
                        MOBILE_HOME_TOP_BAR_OVERLAY_TEST_TAG
                    },
                ).drawWithCache {
                    val topScrim =
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.76f),
                            0.78f to Color.Black.copy(alpha = 0.44f),
                            1.0f to Color.Transparent,
                        )
                    onDrawBehind {
                        val progress = solidAlpha.value
                        if (progress < 1f) {
                            drawRect(brush = topScrim, alpha = 1f - progress)
                        }
                        if (progress > 0f) {
                            drawRect(color = solidBarColor, alpha = progress)
                        }
                    }
                },
    )
}

@Composable
private fun MobileLibrarySwitcherTitle(
    activeLibraryId: String,
    activeLibraryName: String,
    libraries: List<LibrarySummary>,
    onSelectLibrary: (LibrarySummary) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val switchLabel = stringResource(R.string.library_switch_action)
    var expanded by remember(activeLibraryId) { mutableStateOf(false) }

    Box {
        Row(
            modifier =
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(MOBILE_LIBRARY_SWITCHER_SHAPE)
                    .clickable(onClick = { expanded = true })
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = activeLibraryName,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(
                imageVector = ButterfinIcons.ArrowDropDown,
                contentDescription = switchLabel,
                tint = colors.mutedText,
                modifier = Modifier.size(24.dp),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = colors.railSurface,
        ) {
            for (library in libraries) {
                val selected = library.id == activeLibraryId
                DropdownMenuItem(
                    text = {
                        Text(
                            text = library.name,
                            color = if (selected) colors.accent else Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = ButterfinIcons.forLibrary(library.kind),
                            contentDescription = null,
                            tint = if (selected) colors.accent else colors.mutedText,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    trailingIcon =
                        if (selected) {
                            {
                                Icon(
                                    imageVector = ButterfinIcons.Check,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else {
                            null
                        },
                    onClick = {
                        expanded = false
                        if (!selected) {
                            onSelectLibrary(library)
                        }
                    },
                )
            }
        }
    }
}
