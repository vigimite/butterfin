package dev.butterfin.app.ui.tv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.HomeState
import dev.butterfin.app.state.SearchScope
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.itemSubtitleText
import dev.butterfin.app.ui.shared.metadataLineText
import dev.butterfin.app.ui.shared.railTitle
import dev.butterfin.app.ui.shared.requestFocusSafely
import kotlinx.coroutines.delay
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaRail

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvHomeScreen(
    home: HomeState,
    dispatch: (AppEvent) -> Unit,
    railFocus: FocusRequester,
    initialFocus: FocusRequester,
) {
    val colors = ButterfinTheme.colors
    var focusedCardId by remember { mutableStateOf<String?>(null) }
    val firstNonEmptyRailIndex = home.rails.indexOfFirst { it.items.isNotEmpty() }
    var hasRequestedInitialFocus by remember { mutableStateOf(false) }

    LaunchedEffect(firstNonEmptyRailIndex) {
        if (!hasRequestedInitialFocus && firstNonEmptyRailIndex >= 0) {
            hasRequestedInitialFocus = true
            initialFocus.requestFocusSafely()
        }
    }

    val focusedCard = home.rails.firstNotNullOfOrNull { rail ->
        rail.items.firstOrNull { it.id == focusedCardId }
    } ?: home.rails.firstOrNull { it.items.isNotEmpty() }?.items?.firstOrNull()

    val targetBackdrop = focusedCard?.backdropUrl ?: focusedCard?.imageUrl
    var settledBackdrop by remember { mutableStateOf(targetBackdrop) }

    LaunchedEffect(focusedCard?.id, targetBackdrop) {
        if (settledBackdrop == null) {
            settledBackdrop = targetBackdrop
        } else if (settledBackdrop != targetBackdrop) {
            delay(150)
            settledBackdrop = targetBackdrop
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        TvHomeHero(
            card = focusedCard,
            backdropUrl = settledBackdrop,
            isRefreshing = home.isRefreshing,
            error = home.error,
            railFocus = railFocus,
            onSearchClick = { dispatch(AppEvent.OpenSearch(SearchScope.All)) },
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.37f),
        )

        val horizontalBringIntoView = LocalBringIntoViewSpec.current
        ProvideTvPivotScroll(parentFraction = 0.14f) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.63f)
                    .focusRestorer(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (home.rails.isEmpty()) {
                    item(key = "home-empty") {
                        Column(
                            modifier = Modifier.padding(horizontal = 32.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    if (home.isRefreshing) {
                                        R.string.home_loading_libraries
                                    } else {
                                        R.string.home_no_libraries
                                    },
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.mutedText,
                            )
                            if (!home.isRefreshing) {
                                TvActionButton(
                                    label = stringResource(R.string.action_refresh),
                                    onClick = { dispatch(AppEvent.RefreshHome) },
                                    modifier = Modifier
                                        .focusRequester(initialFocus)
                                        .focusProperties { left = railFocus },
                                )
                            }
                        }
                    }
                }

                itemsIndexed(
                    items = home.rails,
                    key = { _, rail -> rail.id },
                ) { index, rail ->
                    TvHomeRail(
                        rail = rail,
                        onCardClick = { card -> dispatch(AppEvent.CardClick(card)) },
                        onCardLongClick = { card -> dispatch(AppEvent.CardLongPress(card)) },
                        onCardFocused = { card -> focusedCardId = card.id },
                        horizontalBringIntoView = horizontalBringIntoView,
                        railFocus = railFocus,
                        firstCardFocus = if (index == firstNonEmptyRailIndex) initialFocus else null,
                    )
                }
            }
        }
    }
}

@Composable
private fun TvHomeHero(
    card: MediaCard?,
    backdropUrl: String?,
    isRefreshing: Boolean,
    error: String?,
    railFocus: FocusRequester,
    onSearchClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    Box(modifier = modifier) {
        TvBackdropScrim(
            backdropUrl = backdropUrl,
            contentDescription = card?.title.orEmpty(),
            crossfadeMs = 220,
            modifier = Modifier.fillMaxSize(),
        )

        TvSearchTrigger(
            placeholder = stringResource(R.string.search_trigger_all),
            onClick = onSearchClick,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 28.dp, top = 14.dp)
                .focusProperties { left = railFocus },
        )

        if (isRefreshing || error != null) {
            val statusText = error ?: stringResource(R.string.home_refreshing)
            val statusColor = if (error != null) MaterialTheme.colorScheme.error else colors.accent
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium,
                color = statusColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 18.dp, end = 32.dp)
                    .widthIn(max = 360.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.railSurface.copy(alpha = 0.86f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }

        if (card != null) {
            val actionHint = stringResource(
                when (card.clickAction) {
                    CardClickAction.PLAY -> R.string.home_hint_play
                    CardClickAction.OPEN_SERIES -> R.string.home_hint_series
                },
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(0.58f)
                    .padding(start = 28.dp, end = 24.dp, top = 56.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = itemSubtitleText(card.subtitle, includeYear = card.metadata.year == null)
                val metaLine = metadataLineText(card.metadata)
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!metaLine.isNullOrBlank()) {
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val overview = card.overview
                if (!overview.isNullOrBlank()) {
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = overview,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = actionHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvHomeRail(
    rail: MediaRail,
    onCardClick: (MediaCard) -> Unit,
    onCardLongClick: (MediaCard) -> Unit,
    onCardFocused: (MediaCard) -> Unit,
    horizontalBringIntoView: BringIntoViewSpec,
    railFocus: FocusRequester,
    modifier: Modifier = Modifier,
    firstCardFocus: FocusRequester? = null,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = railTitle(rail.kind),
            style = MaterialTheme.typography.titleSmall,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 28.dp),
        )
        CompositionLocalProvider(
            LocalBringIntoViewSpec provides horizontalBringIntoView,
        ) {
            LazyRow(
                modifier = Modifier.focusRestorer(),
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(
                    items = rail.items,
                    key = { _, card -> card.id },
                    contentType = { _, card -> card.aspect },
                ) { cardIndex, card ->
                    TvMediaCard(
                        card = card,
                        onClick = { onCardClick(card) },
                        onLongClick = { onCardLongClick(card) },
                        onFocused = { onCardFocused(card) },
                        modifier = if (cardIndex == 0) {
                            Modifier.focusProperties { left = railFocus }
                        } else {
                            Modifier
                        },
                        focusRequester = if (cardIndex == 0) firstCardFocus else null,
                    )
                }
            }
        }
    }
}
