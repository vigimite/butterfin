package dev.butterfin.app.ui.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.butterfin.app.state.AppDestination
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.AppUiState
import dev.butterfin.app.state.NavDestination
import dev.butterfin.app.state.ReadyState
import dev.butterfin.app.ui.player.PlayerScreen
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme

@Composable
fun MobileRoot(
    state: AppUiState,
    dispatch: (AppEvent) -> Unit,
) {
    when (state) {
        AppUiState.Booting -> Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = ButterfinTheme.colors.accent)
            }
        }

        is AppUiState.SignIn -> MobileSignInScreen(
            state = state,
            dispatch = dispatch,
        )

        is AppUiState.Ready -> MobileReadyShell(
            ready = state.ready,
            dispatch = dispatch,
        )
    }
}

@Composable
private fun MobileReadyShell(
    ready: ReadyState,
    dispatch: (AppEvent) -> Unit,
) {
    when (val dest = ready.currentDestination) {
        is AppDestination.Player -> PlayerScreen(
            plan = dest.plan,
            isTv = false,
            dispatch = dispatch,
        )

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
            )
        }

        AppDestination.Home,
        is AppDestination.Library,
        AppDestination.Search -> {
            BackHandler(enabled = dest !is AppDestination.Home) {
                dispatch(AppEvent.SelectNav(NavDestination.Home))
            }
            MobileTabbedScaffold(
                activeNav = ready.activeNav,
                ready = ready,
                dispatch = dispatch,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileTabbedScaffold(
    activeNav: NavDestination,
    ready: ReadyState,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val targetLibrary = ready.library
        ?.takeIf { active ->
            ready.home.libraries.isEmpty() || ready.home.libraries.any { it.id == active.libraryId }
        }
        ?.let { NavDestination.Library(it.libraryId, it.name) }
        ?: ready.home.libraries.firstOrNull()?.let { NavDestination.Library(it.id, it.name) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    when (activeNav) {
                        NavDestination.Home -> Column {
                            Text("Butterfin", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "${ready.session.serverName} · ${ready.session.username}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        is NavDestination.Library -> Text(
                            text = activeNav.name,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        NavDestination.Search -> Text(
                            text = "Search",
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                },
                actions = {
                    if (activeNav is NavDestination.Home) {
                        TextButton(
                            onClick = { dispatch(AppEvent.RefreshHome) },
                            enabled = !ready.home.isRefreshing,
                        ) {
                            Text("Refresh")
                        }
                    }
                    TextButton(onClick = { dispatch(AppEvent.SignOut) }) {
                        Text("Sign out")
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar(containerColor = colors.railSurface) {
                NavigationBarItem(
                    selected = activeNav is NavDestination.Home,
                    onClick = { dispatch(AppEvent.SelectNav(NavDestination.Home)) },
                    icon = { Icon(ButterfinIcons.Home, contentDescription = "Home") },
                    label = { Text("Home") },
                )
                NavigationBarItem(
                    selected = activeNav is NavDestination.Library,
                    enabled = targetLibrary != null,
                    onClick = {
                        if (targetLibrary != null) {
                            dispatch(AppEvent.SelectNav(targetLibrary))
                        }
                    },
                    icon = { Icon(ButterfinIcons.Library, contentDescription = "Libraries") },
                    label = { Text("Libraries") },
                )
                NavigationBarItem(
                    selected = activeNav is NavDestination.Search,
                    onClick = { dispatch(AppEvent.SelectNav(NavDestination.Search)) },
                    icon = { Icon(ButterfinIcons.Search, contentDescription = "Search") },
                    label = { Text("Search") },
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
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
                NavDestination.Home -> MobileHomeScreen(
                    home = ready.home,
                    dispatch = dispatch,
                    modifier = Modifier.weight(1f),
                )

                is NavDestination.Library -> MobileLibraryScreen(
                    libraries = ready.home.libraries,
                    library = ready.libraryState(activeNav.libraryId, activeNav.name),
                    dispatch = dispatch,
                    modifier = Modifier.weight(1f),
                )

                NavDestination.Search -> MobileSearchScreen(
                    search = ready.search,
                    dispatch = dispatch,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
