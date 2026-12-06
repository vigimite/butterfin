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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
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
import dev.butterfin.app.state.AnchorBounds
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.HomeState
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.itemSubtitleText
import dev.butterfin.app.ui.shared.metadataLineText
import dev.butterfin.app.ui.shared.railTitle
import kotlinx.coroutines.delay
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaRail
import uniffi.butterfin_core.SearchScope

@Stable
private class HomeHeroSelection(
    initial: MediaCard?,
) {
    var card: MediaCard? by mutableStateOf(initial)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvHomeScreen(
    home: HomeState,
    dispatch: (AppEvent) -> Unit,
    railFocus: FocusRequester,
    initialFocus: FocusRequester,
    browseMemory: TvBrowseFocusMemory = remember { TvBrowseFocusMemory() },
    autoFocusContent: Boolean = true,
    onContentFocused: () -> Unit = {},
    selectedItemId: String? = null,
) {
    val colors = ButterfinTheme.colors
    val firstNonEmptyRailIndex = home.rails.indexOfFirst { it.items.isNotEmpty() }
    val fallbackCard =
        home.rails
            .getOrNull(firstNonEmptyRailIndex)
            ?.items
            ?.firstOrNull()
    val restoreTarget =
        remember(home.rails, browseMemory) {
            val targetRailId = browseMemory.homeFocusedRailId
            val targetCardId = browseMemory.homeFocusedCardId
            if (targetRailId != null && targetCardId != null) {
                val railIndex = home.rails.indexOfFirst { it.id == targetRailId }
                val rail = home.rails.getOrNull(railIndex)
                val cardIndex = rail?.items?.indexOfFirst { it.id == targetCardId } ?: -1
                if (rail != null && cardIndex >= 0) {
                    Triple(railIndex, cardIndex, rail.items[cardIndex])
                } else {
                    null
                }
            } else {
                null
            }
        }
    val heroSelection = remember { HomeHeroSelection(restoreTarget?.third ?: fallbackCard) }
    var hasRequestedInitialFocus by remember { mutableStateOf(false) }

    LaunchedEffect(home.rails) {
        val currentId = heroSelection.card?.id
        val refreshed =
            if (currentId != null) {
                home.rails.firstNotNullOfOrNull { rail ->
                    rail.items.firstOrNull { it.id == currentId }
                }
            } else {
                null
            }
        heroSelection.card = refreshed ?: fallbackCard
    }

    LaunchedEffect(firstNonEmptyRailIndex, autoFocusContent) {
        if (!autoFocusContent || hasRequestedInitialFocus || firstNonEmptyRailIndex < 0) {
            return@LaunchedEffect
        }
        if (restoreTarget != null) {
            val (railIndex, cardIndex, _) = restoreTarget
            val rail = home.rails.getOrNull(railIndex)
            if (rail != null) {
                val columnVisible =
                    browseMemory.homeColumnState.layoutInfo.visibleItemsInfo
                        .any { it.index == railIndex }
                if (!columnVisible) {
                    browseMemory.homeColumnState.scrollToItem(railIndex)
                }
                val rowState = browseMemory.homeRowState(rail.id)
                val cardVisible =
                    rowState.layoutInfo.visibleItemsInfo
                        .any { it.index == cardIndex }
                if (!cardVisible) {
                    rowState.scrollToItem(cardIndex)
                }
            }
        }
        if (requestFocusWithRetry(initialFocus)) {
            hasRequestedInitialFocus = true
            onContentFocused()
        }
    }

    val railLeftModifier =
        remember(railFocus) {
            Modifier.focusProperties { left = railFocus }
        }
    val onSearchClick =
        remember(dispatch) {
            { dispatch(AppEvent.OpenSearch(SearchScope.ALL)) }
        }
    val onCardClick =
        remember(dispatch) {
            { card: MediaCard -> dispatch(AppEvent.CardClick(card)) }
        }
    val onCardLongClick =
        remember(dispatch) {
            { card: MediaCard, anchorBounds: AnchorBounds? ->
                dispatch(AppEvent.CardLongPress(card, anchorBounds))
            }
        }
    val onCardFocused =
        remember(heroSelection, browseMemory, onContentFocused) {
            { railId: String, card: MediaCard ->
                heroSelection.card = card
                browseMemory.homeFocusedRailId = railId
                browseMemory.homeFocusedCardId = card.id
                onContentFocused()
            }
        }

    Column(
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(0.37f),
        ) {
            TvHomeHero(
                selection = heroSelection,
                isRefreshing = home.isRefreshing,
                error = home.error,
                modifier = Modifier.fillMaxSize(),
            )
            TvSearchTrigger(
                placeholder = stringResource(R.string.search_trigger_all),
                onClick = onSearchClick,
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 16.dp)
                        .width(280.dp)
                        .then(railLeftModifier),
            )
        }

        val horizontalBringIntoView = LocalBringIntoViewSpec.current
        ProvideTvPivotScroll(parentFraction = 0.14f) {
            LazyColumn(
                state = browseMemory.homeColumnState,
                modifier =
                    Modifier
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
                                text =
                                    stringResource(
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
                                    modifier =
                                        Modifier
                                            .focusRequester(initialFocus)
                                            .then(railLeftModifier),
                                )
                            }
                        }
                    }
                }

                itemsIndexed(
                    items = home.rails,
                    key = { _, rail -> rail.id },
                ) { index, rail ->
                    val targetCardIndex =
                        when {
                            restoreTarget != null && restoreTarget.first == index -> restoreTarget.second
                            restoreTarget == null && index == firstNonEmptyRailIndex -> 0
                            else -> -1
                        }
                    TvHomeRail(
                        rail = rail,
                        rowState = browseMemory.homeRowState(rail.id),
                        selectedItemId = selectedItemId,
                        onCardClick = onCardClick,
                        onCardLongClick = onCardLongClick,
                        onCardFocused = onCardFocused,
                        horizontalBringIntoView = horizontalBringIntoView,
                        railLeftModifier = railLeftModifier,
                        initialCardIndex = targetCardIndex,
                        initialCardFocus = if (targetCardIndex >= 0) initialFocus else null,
                    )
                }
            }
        }
    }
}

@Composable
private fun TvHomeHero(
    selection: HomeHeroSelection,
    isRefreshing: Boolean,
    error: String?,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val card = selection.card
    val targetBackdrop = card?.backdropUrl ?: card?.imageUrl
    var settledBackdrop by remember { mutableStateOf(targetBackdrop) }

    LaunchedEffect(card?.id, targetBackdrop) {
        if (settledBackdrop == null) {
            settledBackdrop = targetBackdrop
        } else if (settledBackdrop != targetBackdrop) {
            delay(150)
            settledBackdrop = targetBackdrop
        }
    }

    Box(modifier = modifier) {
        TvBackdropScrim(
            backdropUrl = settledBackdrop,
            contentDescription = card?.title.orEmpty(),
            crossfadeMs = 220,
            modifier = Modifier.fillMaxSize(),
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
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 18.dp, end = 32.dp)
                        .widthIn(max = 360.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.railSurface.copy(alpha = 0.86f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }

        if (card != null) {
            val actionHint =
                stringResource(
                    when (card.clickAction) {
                        CardClickAction.PLAY -> R.string.home_hint_play
                        CardClickAction.OPEN_SERIES -> R.string.home_hint_series
                        CardClickAction.OPEN_COLLECTION -> R.string.home_hint_collection
                    },
                )

            Column(
                modifier =
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(0.58f)
                        .padding(start = 28.dp, end = 24.dp, top = 62.dp, bottom = 10.dp),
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
    rowState: LazyListState,
    selectedItemId: String?,
    onCardClick: (MediaCard) -> Unit,
    onCardLongClick: (MediaCard, AnchorBounds?) -> Unit,
    onCardFocused: (String, MediaCard) -> Unit,
    horizontalBringIntoView: BringIntoViewSpec,
    modifier: Modifier = Modifier,
    railLeftModifier: Modifier = Modifier,
    initialCardIndex: Int = -1,
    initialCardFocus: FocusRequester? = null,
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
                state = rowState,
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
                        highlighted = selectedItemId == card.id,
                        onClick = { onCardClick(card) },
                        onLongClick = { anchor -> onCardLongClick(card, anchor) },
                        onFocused = { onCardFocused(rail.id, card) },
                        modifier = if (cardIndex == 0) railLeftModifier else Modifier,
                        focusRequester = if (cardIndex == initialCardIndex) initialCardFocus else null,
                    )
                }
            }
        }
    }
}
