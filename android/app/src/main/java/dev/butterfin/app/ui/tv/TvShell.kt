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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.butterfin.app.state.AppDestination
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.AppUiState
import dev.butterfin.app.state.NavDestination
import dev.butterfin.app.state.ReadyState
import dev.butterfin.app.ui.player.PlayerScreen
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme

@Composable
fun TvRoot(
    state: AppUiState,
    dispatch: (AppEvent) -> Unit,
) {
    when (state) {
        AppUiState.Booting -> Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ButterfinTheme.colors.background),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "Loading Butterfin...",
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

            AppDestination.Home,
            is AppDestination.Library,
            AppDestination.Search -> {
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
    val selectedRailFocus = remember { FocusRequester() }
    val railWidth by animateDpAsState(
        targetValue = if (railHasFocus) 196.dp else 60.dp,
        label = "tvRailWidth",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 60.dp),
        ) {
            when (val nav = ready.activeNav) {
                NavDestination.Home -> TvHomeScreen(
                    home = ready.home,
                    dispatch = dispatch,
                )

                is NavDestination.Library -> TvLibraryScreen(
                    library = ready.libraryState(nav.libraryId, nav.name),
                    dispatch = dispatch,
                )

                NavDestination.Search -> TvSearchScreen(
                    state = ready.search,
                    dispatch = dispatch,
                )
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
                    .focusRestorer(selectedRailFocus)
                    .focusGroup()
                    .padding(horizontal = 8.dp, vertical = 18.dp),
            ) {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item(key = "nav-home") {
                        TvRailItem(
                            icon = ButterfinIcons.Home,
                            label = "Home",
                            selected = ready.activeNav == NavDestination.Home,
                            expanded = railHasFocus,
                            onClick = { dispatch(AppEvent.SelectNav(NavDestination.Home)) },
                            focusRequester = if (ready.activeNav == NavDestination.Home) selectedRailFocus else null,
                        )
                    }
                    item(key = "nav-search") {
                        TvRailItem(
                            icon = ButterfinIcons.Search,
                            label = "Search",
                            selected = ready.activeNav == NavDestination.Search,
                            expanded = railHasFocus,
                            onClick = { dispatch(AppEvent.SelectNav(NavDestination.Search)) },
                            focusRequester = if (ready.activeNav == NavDestination.Search) selectedRailFocus else null,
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
                            focusRequester = if (isSelected) selectedRailFocus else null,
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                TvRailItem(
                    icon = ButterfinIcons.SignOut,
                    label = "Sign out",
                    selected = false,
                    expanded = railHasFocus,
                    onClick = { dispatch(AppEvent.SignOut) },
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
    focusRequester: FocusRequester? = null,
) {
    val colors = ButterfinTheme.colors
    val shape = RoundedCornerShape(10.dp)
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
            .height(42.dp)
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
                        .height(20.dp)
                        .clip(RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp))
                        .background(colors.accent),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 12.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    modifier = Modifier.size(20.dp),
                )
                if (expanded) {
                    Spacer(Modifier.width(14.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleSmall,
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
            message = "Starting playback..."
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
