package dev.butterfin.app.ui.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.FavoritesSection
import dev.butterfin.app.state.FavoritesState
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.favoritesSectionLabel
import uniffi.butterfin_core.CardAspect
import uniffi.butterfin_core.MediaCard

internal const val MOBILE_FAVORITES_PULL_REFRESH_TEST_TAG = "mobile-favorites-pull-refresh"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileFavoritesScreen(
    favorites: FavoritesState,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val effectiveTab = favorites.effectiveTab
    val isRefreshing = favorites.isLoading && !favorites.isEmpty
    val pullState = rememberPullToRefreshState()

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(
                items = favorites.availableSections,
                key = { it.name },
                contentType = { "section-chip" },
            ) { section ->
                FilterChip(
                    selected = effectiveTab == section,
                    onClick = { dispatch(AppEvent.FavoritesSelectSection(section)) },
                    label = { Text(favoritesSectionLabel(section)) },
                )
            }
            item(key = "unwatched-toggle", contentType = "toggle-chip") {
                FilterChip(
                    selected = favorites.unwatchedOnly,
                    onClick = {
                        dispatch(AppEvent.FavoritesSetUnwatchedOnly(!favorites.unwatchedOnly))
                    },
                    leadingIcon =
                        if (favorites.unwatchedOnly) {
                            {
                                Icon(
                                    imageVector = ButterfinIcons.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else {
                            null
                        },
                    label = { Text(stringResource(R.string.favorites_filter_unwatched)) },
                )
            }
        }

        val error = favorites.error
        if (error != null && !favorites.isEmpty) {
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { dispatch(AppEvent.RefreshFavorites) },
            state = pullState,
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag(MOBILE_FAVORITES_PULL_REFRESH_TEST_TAG),
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullState,
                    isRefreshing = isRefreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                    containerColor = colors.railSurface,
                    color = colors.accent,
                )
            },
        ) {
            when {
                favorites.isLoading && favorites.isEmpty -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = colors.accent)
                    }
                }

                error != null && favorites.isEmpty -> {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    ) {
                        Text(
                            text = error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        OutlinedButton(onClick = { dispatch(AppEvent.RefreshFavorites) }) {
                            Text(stringResource(R.string.action_refresh))
                        }
                    }
                }

                favorites.isEmpty -> {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    ) {
                        Text(
                            text =
                                stringResource(
                                    if (favorites.unwatchedOnly) {
                                        R.string.favorites_empty_unwatched
                                    } else {
                                        R.string.favorites_empty
                                    },
                                ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.mutedText,
                        )
                        if (favorites.unwatchedOnly) {
                            OutlinedButton(
                                onClick = { dispatch(AppEvent.FavoritesSetUnwatchedOnly(false)) },
                            ) {
                                Text(stringResource(R.string.favorites_show_all))
                            }
                        }
                    }
                }

                else -> {
                    when (effectiveTab) {
                        FavoritesSection.All -> {
                            val sections = favorites.nonEmptySections
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(24.dp),
                            ) {
                                items(
                                    items = sections,
                                    key = { (section, _) -> section.name },
                                    contentType = { (section, _) -> section },
                                ) { (section, cards) ->
                                    MobileFavoritesRail(
                                        section = section,
                                        cards = cards,
                                        dispatch = dispatch,
                                    )
                                }
                            }
                        }

                        FavoritesSection.Movies,
                        FavoritesSection.Series,
                        FavoritesSection.Episodes,
                        -> {
                            val cards = favorites.itemsFor(effectiveTab)
                            val isEpisodes = effectiveTab == FavoritesSection.Episodes
                            key(effectiveTab) {
                                LazyVerticalGrid(
                                    columns =
                                        if (isEpisodes) {
                                            GridCells.Adaptive(minSize = 160.dp)
                                        } else {
                                            GridCells.Adaptive(minSize = 104.dp)
                                        },
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding =
                                        PaddingValues(
                                            start = 16.dp,
                                            end = 16.dp,
                                            top = 8.dp,
                                            bottom = 24.dp,
                                        ),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    items(
                                        items = cards,
                                        key = { it.id },
                                        contentType = { if (!isEpisodes) CardAspect.POSTER else it.aspect },
                                    ) { card ->
                                        MobileMediaCard(
                                            card = card,
                                            onClick = { dispatch(AppEvent.CardClick(card)) },
                                            onLongClick = { dispatch(AppEvent.CardLongPress(card)) },
                                            forcePoster = !isEpisodes,
                                            fillWidth = true,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileFavoritesRail(
    section: FavoritesSection,
    cards: List<MediaCard>,
    dispatch: (AppEvent) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = favoritesSectionLabel(section),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(
                items = cards,
                key = { it.id },
                contentType = { if (section != FavoritesSection.Episodes) CardAspect.POSTER else it.aspect },
            ) { card ->
                MobileMediaCard(
                    card = card,
                    onClick = { dispatch(AppEvent.CardClick(card)) },
                    onLongClick = { dispatch(AppEvent.CardLongPress(card)) },
                    forcePoster = section != FavoritesSection.Episodes,
                    fillWidth = false,
                )
            }
        }
    }
}
