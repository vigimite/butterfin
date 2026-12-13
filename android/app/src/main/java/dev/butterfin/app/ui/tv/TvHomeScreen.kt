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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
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
import dev.butterfin.app.ui.shared.ItemMetadataLine
import dev.butterfin.app.ui.shared.itemSubtitleText
import dev.butterfin.app.ui.shared.railTitle
import kotlinx.coroutines.delay
import uniffi.butterfin_core.CardAspect
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaRail
import uniffi.butterfin_core.RailKind

private val HOME_CONTENT_START_PADDING = TV_COLLAPSED_RAIL_WIDTH + 28.dp
private const val HOME_BACKDROP_HEIGHT_FRACTION = 0.68f
internal const val HOME_BACKDROP_DEBOUNCE_MS = 150L
private val STATUS_PILL_SHAPE = RoundedCornerShape(8.dp)

private enum class TvHomeCardContentType {
    ContinueWatching,
    FavoritesPoster,
    FavoritesBackdrop,
    CollectionsPoster,
    CollectionsBackdrop,
    LatestPoster,
    LatestBackdrop,
}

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
    loadBackdrop: BackdropPainterLoader? = null,
) {
    val colors = ButterfinTheme.colors
    val firstNonEmptyRailIndex = home.rails.indexOfFirst { it.items.isNotEmpty() }
    val restoreTarget =
        remember(home.rails, browseMemory) {
            val targetRailId = browseMemory.homeFocusedRailId
            val targetCardId = browseMemory.homeFocusedCardId
            val railIndex =
                if (targetRailId != null) {
                    home.rails.indexOfFirst { it.id == targetRailId }
                } else {
                    -1
                }
            val rail = home.rails.getOrNull(railIndex)
            if (rail != null && rail.items.isNotEmpty()) {
                val matchedIndex =
                    if (targetCardId != null) {
                        rail.items.indexOfFirst { it.id == targetCardId }
                    } else {
                        -1
                    }
                val resolvedIndex =
                    if (matchedIndex >= 0) {
                        matchedIndex
                    } else {
                        browseMemory.homeFocusedCardIndex.coerceIn(0, rail.items.lastIndex)
                    }
                Triple(railIndex, resolvedIndex, rail.items[resolvedIndex])
            } else {
                val fallbackRail = home.rails.getOrNull(firstNonEmptyRailIndex)
                if (fallbackRail != null && fallbackRail.items.isNotEmpty()) {
                    val visibleIndex =
                        browseMemory
                            .homeRowState(fallbackRail.id)
                            .firstVisibleItemIndex
                            .coerceIn(0, fallbackRail.items.lastIndex)
                    Triple(firstNonEmptyRailIndex, visibleIndex, fallbackRail.items[visibleIndex])
                } else {
                    null
                }
            }
        }
    val fallbackCard =
        restoreTarget?.third
            ?: home.rails
                .getOrNull(firstNonEmptyRailIndex)
                ?.items
                ?.firstOrNull()
    val heroSelection = remember { HomeHeroSelection(fallbackCard) }
    var hasFocusedRails by remember { mutableStateOf(false) }
    var hasFocusedEmpty by remember { mutableStateOf(false) }
    val canFocusEmptyState = home.rails.isEmpty() && !home.isRefreshing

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

    LaunchedEffect(firstNonEmptyRailIndex, canFocusEmptyState, autoFocusContent) {
        if (firstNonEmptyRailIndex < 0) {
            hasFocusedRails = false
        }
        if (!canFocusEmptyState) {
            hasFocusedEmpty = false
        }
        if (!autoFocusContent) {
            return@LaunchedEffect
        }
        val shouldFocusRails = firstNonEmptyRailIndex >= 0 && !hasFocusedRails
        val shouldFocusEmpty = canFocusEmptyState && !hasFocusedEmpty
        if (!shouldFocusRails && !shouldFocusEmpty) {
            return@LaunchedEffect
        }
        if (shouldFocusRails && restoreTarget != null) {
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
            hasFocusedRails = shouldFocusRails
            hasFocusedEmpty = shouldFocusEmpty
            onContentFocused()
        }
    }

    val railLeftModifier =
        remember(railFocus) {
            Modifier.focusProperties { left = railFocus }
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
            { railId: String, cardIndex: Int, card: MediaCard ->
                heroSelection.card = card
                browseMemory.homeFocusedRailId = railId
                browseMemory.homeFocusedCardId = card.id
                browseMemory.homeFocusedCardIndex = cardIndex
                onContentFocused()
            }
        }

    Box(modifier = Modifier.fillMaxSize()) {
        TvHomeBackdrop(
            selection = heroSelection,
            loadBackdrop = loadBackdrop,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(HOME_BACKDROP_HEIGHT_FRACTION)
                    .align(Alignment.TopCenter),
        )

        Column(modifier = Modifier.fillMaxSize()) {
            TvHomeHero(
                selection = heroSelection,
                isRefreshing = home.isRefreshing,
                error = home.error,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(0.35f),
            )

            val horizontalBringIntoView = LocalBringIntoViewSpec.current
            ProvideTvPivotScroll(parentFraction = 0.12f) {
                LazyColumn(
                    state = browseMemory.homeColumnState,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(0.65f)
                            .focusRestorer(initialFocus),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 56.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    if (home.rails.isEmpty()) {
                        item(key = "home-empty", contentType = "home-empty") {
                            Column(
                                modifier =
                                    Modifier.padding(
                                        start = HOME_CONTENT_START_PADDING,
                                        end = 32.dp,
                                        top = 16.dp,
                                        bottom = 16.dp,
                                    ),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text =
                                        stringResource(
                                            when {
                                                home.isRefreshing -> R.string.home_loading_libraries
                                                home.libraries.isEmpty() -> R.string.home_no_libraries
                                                else -> R.string.home_all_rows_hidden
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
                        contentType = { _, rail ->
                            when (rail.kind) {
                                RailKind.ContinueWatching -> "continue-watching-rail"
                                RailKind.Downloads -> "downloads-rail"
                                RailKind.Favorites -> "favorites-rail"
                                RailKind.Collections -> "collections-rail"
                                is RailKind.Latest -> "latest-rail"
                            }
                        },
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
}

@Immutable
private data class SettledBackdrop(
    val backdropUrl: String?,
    val fallbackUrl: String?,
    val title: String,
) {
    val hasArtworkUrl: Boolean
        get() = !backdropUrl.isNullOrBlank() || !fallbackUrl.isNullOrBlank()
}

@Composable
private fun TvHomeBackdrop(
    selection: HomeHeroSelection,
    modifier: Modifier = Modifier,
    loadBackdrop: BackdropPainterLoader? = null,
) {
    val card = selection.card
    val target =
        SettledBackdrop(
            backdropUrl = card?.backdropUrl,
            fallbackUrl = card?.imageUrl,
            title = card?.title.orEmpty(),
        )
    var settledBackdrop by remember { mutableStateOf(target) }

    LaunchedEffect(card?.id, target) {
        if (!settledBackdrop.hasArtworkUrl) {
            settledBackdrop = target
        } else if (settledBackdrop != target) {
            delay(HOME_BACKDROP_DEBOUNCE_MS)
            settledBackdrop = target
        }
    }

    TvBackdropScrim(
        backdropUrl = settledBackdrop.backdropUrl,
        fallbackUrl = settledBackdrop.fallbackUrl,
        contentDescription = settledBackdrop.title,
        crossfadeMs = 220,
        fillBackgroundWhenEmpty = false,
        loadBackdrop = loadBackdrop,
        modifier = modifier,
    )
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

    Box(modifier = modifier) {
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
                        .clip(STATUS_PILL_SHAPE)
                        .background(colors.railSurface.copy(alpha = 0.86f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }

        if (card != null) {
            Column(
                modifier =
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(0.62f)
                        .padding(
                            start = HOME_CONTENT_START_PADDING,
                            end = 24.dp,
                            top = 24.dp,
                            bottom = 12.dp,
                        ),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = itemSubtitleText(card.subtitle, includeYear = card.metadata.year == null)
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White.copy(alpha = 0.90f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ItemMetadataLine(
                    metadata = card.metadata,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val overview = card.overview
                if (!overview.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = overview,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.80f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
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
    onCardFocused: (String, Int, MediaCard) -> Unit,
    horizontalBringIntoView: BringIntoViewSpec,
    modifier: Modifier = Modifier,
    railLeftModifier: Modifier = Modifier,
    initialCardIndex: Int = -1,
    initialCardFocus: FocusRequester? = null,
) {
    val captionMode =
        when (rail.kind) {
            RailKind.ContinueWatching -> TvCardCaptionMode.Overlay

            RailKind.Downloads,
            RailKind.Favorites,
            RailKind.Collections,
            is RailKind.Latest,
            -> TvCardCaptionMode.TitleOnly
        }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = railTitle(rail.kind),
            style = MaterialTheme.typography.titleSmall,
            color = Color.White,
            modifier = Modifier.padding(start = HOME_CONTENT_START_PADDING, end = 32.dp),
        )
        CompositionLocalProvider(
            LocalBringIntoViewSpec provides horizontalBringIntoView,
        ) {
            LazyRow(
                state = rowState,
                modifier =
                    if (initialCardFocus != null) {
                        Modifier.focusRestorer(initialCardFocus)
                    } else {
                        Modifier.focusRestorer()
                    },
                contentPadding =
                    PaddingValues(
                        start = HOME_CONTENT_START_PADDING,
                        end = 32.dp,
                        top = 8.dp,
                        bottom = 8.dp,
                    ),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                itemsIndexed(
                    items = rail.items,
                    key = { _, card -> card.id },
                    contentType = { _, card ->
                        when (rail.kind) {
                            RailKind.ContinueWatching -> TvHomeCardContentType.ContinueWatching

                            RailKind.Favorites -> {
                                when (card.aspect) {
                                    CardAspect.POSTER -> TvHomeCardContentType.FavoritesPoster
                                    CardAspect.BACKDROP -> TvHomeCardContentType.FavoritesBackdrop
                                }
                            }

                            RailKind.Collections -> {
                                when (card.aspect) {
                                    CardAspect.POSTER -> TvHomeCardContentType.CollectionsPoster
                                    CardAspect.BACKDROP -> TvHomeCardContentType.CollectionsBackdrop
                                }
                            }

                            RailKind.Downloads,
                            is RailKind.Latest,
                            -> {
                                when (card.aspect) {
                                    CardAspect.POSTER -> TvHomeCardContentType.LatestPoster
                                    CardAspect.BACKDROP -> TvHomeCardContentType.LatestBackdrop
                                }
                            }
                        }
                    },
                ) { cardIndex, card ->
                    TvMediaCard(
                        card = card,
                        highlighted = selectedItemId == card.id,
                        onClick = { onCardClick(card) },
                        onLongClick = { anchor -> onCardLongClick(card, anchor) },
                        onFocused = { onCardFocused(rail.id, cardIndex, card) },
                        captionMode = captionMode,
                        modifier = if (cardIndex == 0) railLeftModifier else Modifier,
                        focusRequester = if (cardIndex == initialCardIndex) initialCardFocus else null,
                    )
                }
            }
        }
    }
}
