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
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.state.AppDestination
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.AppUiState
import dev.butterfin.app.state.NavDestination
import dev.butterfin.app.state.ReadyState
import dev.butterfin.app.state.SearchScope
import dev.butterfin.app.ui.player.PlayerScreen
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.butterfinAmbientBackground

@Composable
fun MobileRoot(
    state: AppUiState,
    dispatch: (AppEvent) -> Unit,
) {
    when (state) {
        is AppUiState.Booting -> Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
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
            isReloading = dest.isReloading,
            reloadError = ready.transientError,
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

        AppDestination.Search -> {
            BackHandler { dispatch(AppEvent.NavigateBack) }
            MobileSearchScreen(
                search = ready.search,
                libraries = ready.home.libraries,
                isOpeningPlayback = ready.isOpeningPlayback,
                transientError = ready.transientError,
                dispatch = dispatch,
            )
        }

        AppDestination.Home,
        is AppDestination.Library,
        AppDestination.Settings -> {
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
        modifier = Modifier
            .fillMaxSize()
            .butterfinAmbientBackground(colors),
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                ),
                title = {
                    when (activeNav) {
                        NavDestination.Home -> Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Text(
                                text = stringResource(
                                    R.string.home_session_header,
                                    ready.session.serverName,
                                    ready.session.username,
                                ),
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

                        NavDestination.Settings -> Text(
                            text = stringResource(R.string.settings_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                },
                actions = {
                    when (activeNav) {
                        NavDestination.Home -> {
                            IconButton(onClick = { dispatch(AppEvent.OpenSearch(SearchScope.All)) }) {
                                Icon(
                                    imageVector = ButterfinIcons.Search,
                                    contentDescription = stringResource(R.string.search_title),
                                )
                            }
                            TextButton(
                                onClick = { dispatch(AppEvent.RefreshHome) },
                                enabled = !ready.home.isRefreshing,
                            ) {
                                Text(stringResource(R.string.action_refresh))
                            }
                        }

                        is NavDestination.Library -> {
                            IconButton(
                                onClick = {
                                    dispatch(
                                        AppEvent.OpenSearch(
                                            SearchScope.Library(activeNav.libraryId, activeNav.name),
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

                        NavDestination.Settings -> Unit
                    }
                },
            )
        },
        bottomBar = {
            val homeLabel = stringResource(R.string.nav_home)
            val librariesLabel = stringResource(R.string.nav_libraries)
            val settingsLabel = stringResource(R.string.settings_title)
            NavigationBar(containerColor = colors.railSurface) {
                NavigationBarItem(
                    selected = activeNav is NavDestination.Home,
                    onClick = { dispatch(AppEvent.SelectNav(NavDestination.Home)) },
                    icon = { Icon(ButterfinIcons.Home, contentDescription = homeLabel) },
                    label = { Text(homeLabel) },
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
                    label = { Text(librariesLabel) },
                )
                NavigationBarItem(
                    selected = activeNav is NavDestination.Settings,
                    onClick = { dispatch(AppEvent.SelectNav(NavDestination.Settings)) },
                    icon = { Icon(ButterfinIcons.Settings, contentDescription = settingsLabel) },
                    label = { Text(settingsLabel) },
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

                NavDestination.Settings -> MobileSettingsScreen(
                    session = ready.session,
                    settings = ready.settings,
                    dispatch = dispatch,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
