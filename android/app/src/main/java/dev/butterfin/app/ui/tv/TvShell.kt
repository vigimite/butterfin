package dev.butterfin.app.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import dev.butterfin.app.state.NavDestination
import dev.butterfin.app.state.ReadyState
import dev.butterfin.app.ui.player.PlayerScreen
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinMark
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.requestFocusSafely

@Composable
fun TvRoot(
    state: AppUiState,
    dispatch: (AppEvent) -> Unit,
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
        )

        is AppUiState.Ready -> TvReadyContent(
            ready = state.ready,
            dispatch = dispatch,
        )
    }
}

@Composable
private fun TvReadyContent(
    ready: ReadyState,
    dispatch: (AppEvent) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ButterfinTheme.colors.background),
    ) {
        val dest = ready.currentDestination
        when (dest) {
            is AppDestination.Player -> PlayerScreen(
                plan = dest.plan,
                isReloading = dest.isReloading,
                reloadError = ready.transientError,
                isTv = true,
                dispatch = dispatch,
            )

            is AppDestination.Series -> {
                BackHandler { dispatch(AppEvent.NavigateBack) }
                TvSeriesScreen(
                    state = ready.seriesState(dest.seriesId, dest.titleHint),
                    dispatch = dispatch,
                )
            }

            is AppDestination.Detail -> {
                BackHandler { dispatch(AppEvent.NavigateBack) }
                TvDetailScreen(
                    state = ready.detailState(dest.itemId, dest.titleHint),
                    dispatch = dispatch,
                )
            }

            AppDestination.Search -> {
                BackHandler { dispatch(AppEvent.NavigateBack) }
                TvSearchScreen(
                    state = ready.search,
                    libraries = ready.home.libraries,
                    dispatch = dispatch,
                )
            }

            AppDestination.Home,
            is AppDestination.Library,
            AppDestination.Settings -> {
                BackHandler(enabled = dest !is AppDestination.Home) {
                    dispatch(AppEvent.SelectNav(NavDestination.Home))
                }
                TvBrowseShell(ready = ready, dispatch = dispatch)
            }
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
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    var railHasFocus by remember { mutableStateOf(false) }
    val railFocus = remember { FocusRequester() }
    val selectedRailFocus = remember { FocusRequester() }
    val contentFocus = remember(ready.activeNav) { FocusRequester() }
    val initialContentFocus = remember(ready.activeNav) { FocusRequester() }
    val railWidth by animateDpAsState(
        targetValue = if (railHasFocus) 172.dp else 48.dp,
        label = "tvRailWidth",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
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
                    )

                    is NavDestination.Library -> TvLibraryScreen(
                        library = ready.libraryState(nav.libraryId, nav.name),
                        dispatch = dispatch,
                        railFocus = railFocus,
                        initialFocus = initialContentFocus,
                    )

                    NavDestination.Settings -> TvSettingsScreen(
                        session = ready.session,
                        settings = ready.settings,
                        dispatch = dispatch,
                        railFocus = railFocus,
                        initialFocus = initialContentFocus,
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight(),
        ) {
            Column(
                modifier = Modifier
                    .width(railWidth)
                    .fillMaxHeight()
                    .background(colors.railSurface)
                    .clipToBounds()
                    .onFocusChanged { railHasFocus = it.hasFocus }
                    .focusRequester(railFocus)
                    .focusProperties {
                        onEnter = {
                            selectedRailFocus.requestFocusSafely()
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
                            selected = ready.activeNav == NavDestination.Home,
                            expanded = railHasFocus,
                            onClick = { dispatch(AppEvent.SelectNav(NavDestination.Home)) },
                            contentFocus = contentFocus,
                            focusRequester = if (ready.activeNav == NavDestination.Home) selectedRailFocus else null,
                        )
                    }
                    items(
                        items = ready.home.libraries,
                        key = { lib -> "nav-lib-${lib.id}" },
                    ) { lib ->
                        val activeLib = ready.activeNav as? NavDestination.Library
                        val isSelected = activeLib?.libraryId == lib.id
                        TvRailItem(
                            icon = ButterfinIcons.forLibrary(lib.kind),
                            label = lib.name,
                            selected = isSelected,
                            expanded = railHasFocus,
                            onClick = {
                                dispatch(AppEvent.SelectNav(NavDestination.Library(lib.id, lib.name)))
                            },
                            contentFocus = contentFocus,
                            focusRequester = if (isSelected) selectedRailFocus else null,
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                val isSettingsSelected = ready.activeNav == NavDestination.Settings
                TvRailItem(
                    icon = ButterfinIcons.Settings,
                    label = stringResource(R.string.settings_title),
                    selected = isSettingsSelected,
                    expanded = railHasFocus,
                    onClick = { dispatch(AppEvent.SelectNav(NavDestination.Settings)) },
                    contentFocus = contentFocus,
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
}

@Composable
private fun TvRailItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
    contentFocus: FocusRequester,
    focusRequester: FocusRequester? = null,
) {
    val colors = ButterfinTheme.colors
    val shape = RoundedCornerShape(8.dp)
    Surface(
        selected = selected,
        onClick = onClick,
        shape = SelectableSurfaceDefaults.shape(shape = shape),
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
            focusedBorder = Border(BorderStroke(2.dp, colors.accent), shape = shape),
            focusedSelectedBorder = Border(BorderStroke(2.dp, colors.accent), shape = shape),
        ),
        glow = SelectableSurfaceDefaults.glow(),
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .focusProperties {
                right = contentFocus
            }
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
                        .clip(RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp))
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
