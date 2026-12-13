package dev.butterfin.app.ui.tv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.butterfin.app.R
import dev.butterfin.app.state.AnchorBounds
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.FavoritesSection
import dev.butterfin.app.state.FavoritesState
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.favoritesSectionLabel
import dev.butterfin.app.ui.shared.requestFocusSafely
import uniffi.butterfin_core.CardAspect
import uniffi.butterfin_core.MediaCard

private const val POSTER_GRID_COLUMNS = 6
private const val EPISODE_GRID_COLUMNS = 3

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvFavoritesScreen(
    favorites: FavoritesState,
    dispatch: (AppEvent) -> Unit,
    railFocus: FocusRequester,
    initialFocus: FocusRequester,
    browseMemory: TvBrowseFocusMemory = remember { TvBrowseFocusMemory() },
    autoFocusContent: Boolean = true,
    onContentFocused: () -> Unit = {},
    selectedItemId: String? = null,
) {
    val colors = ButterfinTheme.colors
    val effectiveTab = favorites.effectiveTab
    val visibleCount =
        if (effectiveTab == FavoritesSection.All) {
            favorites.totalCount
        } else {
            favorites.itemsFor(effectiveTab).size
        }
    val railLeftModifier =
        remember(railFocus) {
            Modifier.focusProperties { left = railFocus }
        }
    val allChipFocus = remember { FocusRequester() }
    var hasRequestedInitialFocus by remember { mutableStateOf(false) }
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
        remember(browseMemory, onContentFocused) {
            { section: FavoritesSection, card: MediaCard ->
                browseMemory.favoritesFocusedSection = section
                browseMemory.favoritesFocusedItemId = card.id
                onContentFocused()
            }
        }
    val horizontalBringIntoView = LocalBringIntoViewSpec.current

    LaunchedEffect(favorites.isEmpty, favorites.isLoading, effectiveTab, autoFocusContent) {
        if (!autoFocusContent || hasRequestedInitialFocus) return@LaunchedEffect
        if (favorites.isLoading && favorites.isEmpty) return@LaunchedEffect
        val target = if (favorites.isEmpty) allChipFocus else initialFocus
        if (requestFocusWithRetry(target)) {
            hasRequestedInitialFocus = true
            onContentFocused()
        }
    }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(top = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.nav_favorites),
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!favorites.isEmpty) {
                    Text(
                        text =
                            pluralStringResource(
                                R.plurals.library_item_count,
                                visibleCount,
                                visibleCount,
                            ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.mutedText,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Box(modifier = Modifier.weight(1f))
                }
                if (favorites.isLoading && !favorites.isEmpty) {
                    Text(
                        text = stringResource(R.string.home_refreshing),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.accent,
                        maxLines = 1,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val availableSections = favorites.availableSections
                availableSections.forEachIndexed { index, section ->
                    key(section) {
                        TvFilterChip(
                            label = favoritesSectionLabel(section),
                            selected = effectiveTab == section,
                            onClick = { dispatch(AppEvent.FavoritesSelectSection(section)) },
                            modifier =
                                Modifier
                                    .then(if (index == 0) Modifier.focusRequester(allChipFocus) else Modifier)
                                    .then(if (index == 0) railLeftModifier else Modifier)
                                    .then(
                                        if (index == 0 && favorites.isEmpty) {
                                            Modifier.focusRequester(initialFocus)
                                        } else {
                                            Modifier
                                        },
                                    ),
                        )
                    }
                }

                Box(
                    modifier =
                        Modifier
                            .padding(horizontal = 4.dp)
                            .width(1.dp)
                            .height(20.dp)
                            .background(colors.subtleBorder.copy(alpha = 0.6f)),
                )

                TvFilterChip(
                    label = stringResource(R.string.favorites_filter_unwatched),
                    selected = favorites.unwatchedOnly,
                    leadingIcon = if (favorites.unwatchedOnly) ButterfinIcons.Check else null,
                    onClick = {
                        dispatch(AppEvent.FavoritesSetUnwatchedOnly(!favorites.unwatchedOnly))
                    },
                )
            }
        }

        val error = favorites.error
        if (error != null && !favorites.isEmpty) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 28.dp),
            )
        }

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
        ) {
            when {
                favorites.isLoading && favorites.isEmpty -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.favorites_loading),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.mutedText,
                        )
                    }
                }

                error != null && favorites.isEmpty -> {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
                    ) {
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error,
                        )
                        TvActionButton(
                            label = stringResource(R.string.action_refresh),
                            onClick = {
                                allChipFocus.requestFocusSafely()
                                dispatch(AppEvent.RefreshFavorites)
                            },
                            primary = false,
                            modifier = railLeftModifier,
                        )
                    }
                }

                favorites.isEmpty -> {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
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
                            TvActionButton(
                                label = stringResource(R.string.favorites_show_all),
                                onClick = {
                                    allChipFocus.requestFocusSafely()
                                    dispatch(AppEvent.FavoritesSetUnwatchedOnly(false))
                                },
                                primary = false,
                                modifier = railLeftModifier,
                            )
                        }
                    }
                }

                else -> {
                    when (effectiveTab) {
                        FavoritesSection.All -> {
                            val sections = favorites.nonEmptySections
                            val rememberedRailTarget =
                                remember(sections, browseMemory) {
                                    val targetSection = browseMemory.favoritesFocusedSection
                                    val targetId = browseMemory.favoritesFocusedItemId
                                    if (targetSection != null && targetId != null) {
                                        val secIdx = sections.indexOfFirst { it.first == targetSection }
                                        val cards = sections.getOrNull(secIdx)?.second
                                        val cardIdx = cards?.indexOfFirst { it.id == targetId } ?: -1
                                        if (secIdx >= 0 && cardIdx >= 0) secIdx to cardIdx else null
                                    } else {
                                        null
                                    }
                                }
                            ProvideTvPivotScroll(parentFraction = 0.16f) {
                                LazyColumn(
                                    state = browseMemory.favoritesColumnState,
                                    modifier =
                                        Modifier
                                            .fillMaxSize()
                                            .focusRestorer(),
                                    contentPadding = PaddingValues(top = 8.dp, bottom = 64.dp),
                                    verticalArrangement = Arrangement.spacedBy(20.dp),
                                ) {
                                    itemsIndexed(
                                        items = sections,
                                        key = { _, (section, _) -> section.name },
                                        contentType = { _, (section, _) -> section },
                                    ) { sectionIndex, (section, cards) ->
                                        val targetCardIndex =
                                            when {
                                                rememberedRailTarget != null && rememberedRailTarget.first == sectionIndex -> {
                                                    rememberedRailTarget.second
                                                }

                                                rememberedRailTarget == null && sectionIndex == 0 -> {
                                                    0
                                                }

                                                else -> {
                                                    -1
                                                }
                                            }
                                        TvFavoritesRail(
                                            section = section,
                                            cards = cards,
                                            rowState = browseMemory.favoritesRowState(section),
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

                        FavoritesSection.Movies,
                        FavoritesSection.Series,
                        FavoritesSection.Episodes,
                        -> {
                            val cards = favorites.itemsFor(effectiveTab)
                            val targetIndex =
                                remember(cards, browseMemory) {
                                    val rememberedId = browseMemory.favoritesFocusedItemId
                                    if (rememberedId != null) {
                                        cards.indexOfFirst { it.id == rememberedId }.takeIf { it >= 0 } ?: 0
                                    } else {
                                        0
                                    }
                                }
                            val columns =
                                when (effectiveTab) {
                                    FavoritesSection.Episodes -> EPISODE_GRID_COLUMNS

                                    FavoritesSection.All,
                                    FavoritesSection.Movies,
                                    FavoritesSection.Series,
                                    -> POSTER_GRID_COLUMNS
                                }
                            val forcePoster = effectiveTab != FavoritesSection.Episodes
                            key(effectiveTab) {
                                ProvideTvPivotScroll(parentFraction = 0.22f) {
                                    LazyVerticalGrid(
                                        columns = GridCells.Fixed(columns),
                                        state = browseMemory.favoritesGridState(effectiveTab),
                                        contentPadding =
                                            PaddingValues(
                                                start = 28.dp,
                                                end = 28.dp,
                                                top = 12.dp,
                                                bottom = 64.dp,
                                            ),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(16.dp),
                                        modifier =
                                            Modifier
                                                .fillMaxSize()
                                                .focusRestorer(),
                                    ) {
                                        itemsIndexed(
                                            items = cards,
                                            key = { _, card -> card.id },
                                            contentType = { _, card -> if (forcePoster) CardAspect.POSTER else card.aspect },
                                        ) { index, card ->
                                            Box(contentAlignment = Alignment.TopStart) {
                                                TvMediaCard(
                                                    card = card,
                                                    highlighted = selectedItemId == card.id,
                                                    onClick = { onCardClick(card) },
                                                    onLongClick = { anchor -> onCardLongClick(card, anchor) },
                                                    onFocused = { onCardFocused(effectiveTab, card) },
                                                    forcePoster = forcePoster,
                                                    modifier = if (index % columns == 0) railLeftModifier else Modifier,
                                                    focusRequester = if (index == targetIndex) initialFocus else null,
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
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvFavoritesRail(
    section: FavoritesSection,
    cards: List<MediaCard>,
    rowState: LazyListState,
    selectedItemId: String?,
    onCardClick: (MediaCard) -> Unit,
    onCardLongClick: (MediaCard, AnchorBounds?) -> Unit,
    onCardFocused: (FavoritesSection, MediaCard) -> Unit,
    horizontalBringIntoView: BringIntoViewSpec,
    initialCardIndex: Int,
    initialCardFocus: FocusRequester?,
    modifier: Modifier = Modifier,
    railLeftModifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = favoritesSectionLabel(section),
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
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                itemsIndexed(
                    items = cards,
                    key = { _, card -> card.id },
                    contentType = { _, card ->
                        if (section != FavoritesSection.Episodes) CardAspect.POSTER else card.aspect
                    },
                ) { cardIndex, card ->
                    TvMediaCard(
                        card = card,
                        highlighted = selectedItemId == card.id,
                        onClick = { onCardClick(card) },
                        onLongClick = { anchor -> onCardLongClick(card, anchor) },
                        onFocused = { onCardFocused(section, card) },
                        forcePoster = section != FavoritesSection.Episodes,
                        modifier = if (cardIndex == 0) railLeftModifier else Modifier,
                        focusRequester = if (cardIndex == initialCardIndex) initialCardFocus else null,
                    )
                }
            }
        }
    }
}
