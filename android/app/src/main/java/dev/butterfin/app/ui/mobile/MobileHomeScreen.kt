package dev.butterfin.app.ui.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.HomeState
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.railTitle
import uniffi.butterfin_core.MediaRail
import uniffi.butterfin_core.RailKind

internal const val MOBILE_HOME_PULL_REFRESH_TEST_TAG = "mobile-home-pull-refresh"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileHomeScreen(
    home: HomeState,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val pullState = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = home.isRefreshing,
        onRefresh = { dispatch(AppEvent.RefreshHome) },
        state = pullState,
        modifier =
            modifier
                .fillMaxSize()
                .testTag(MOBILE_HOME_PULL_REFRESH_TEST_TAG),
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = pullState,
                isRefreshing = home.isRefreshing,
                modifier = Modifier.align(Alignment.TopCenter),
                containerColor = colors.railSurface,
                color = colors.accent,
            )
        },
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (home.error != null) {
                item(key = "home-error", contentType = "home-error") {
                    Text(
                        text = home.error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }

            if (home.rails.isEmpty() && !home.isRefreshing) {
                item(key = "home-empty", contentType = "home-empty") {
                    Text(
                        text =
                            stringResource(
                                if (home.libraries.isEmpty()) {
                                    R.string.home_no_libraries
                                } else {
                                    R.string.home_all_rows_hidden
                                },
                            ),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.mutedText,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }

            items(
                items = home.rails,
                key = { it.id },
                contentType = { rail ->
                    when (rail.kind) {
                        RailKind.ContinueWatching -> "continue-watching-rail"
                        RailKind.Favorites -> "favorites-rail"
                        RailKind.Collections -> "collections-rail"
                        is RailKind.Latest -> "latest-rail"
                    }
                },
            ) { rail ->
                MobileHomeRail(rail = rail, dispatch = dispatch)
            }
        }
    }
}

@Composable
private fun MobileHomeRail(
    rail: MediaRail,
    dispatch: (AppEvent) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = railTitle(rail.kind),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(
                items = rail.items,
                key = { it.id },
                contentType = { it.aspect },
            ) { card ->
                MobileMediaCard(
                    card = card,
                    onClick = { dispatch(AppEvent.CardClick(card)) },
                    onLongClick = { dispatch(AppEvent.CardLongPress(card)) },
                )
            }
        }
    }
}
