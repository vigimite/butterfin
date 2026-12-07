package dev.butterfin.app.ui.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.CollectionState
import dev.butterfin.app.state.GenreState
import dev.butterfin.app.state.LibraryState
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.LibraryAlphabet
import dev.butterfin.app.ui.shared.LibraryPaginationEffect
import dev.butterfin.app.ui.shared.buildActiveFilterPills
import dev.butterfin.app.ui.shared.butterfinAmbientBackground
import dev.butterfin.app.ui.shared.librarySortTriggerLabel
import dev.butterfin.app.ui.shared.requestFocusSafely
import dev.butterfin.app.ui.shared.searchScopeLabel
import uniffi.butterfin_core.LibraryFilters
import uniffi.butterfin_core.LibrarySortBy
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.SearchScope
import uniffi.butterfin_core.SortOrder

private const val LIBRARY_GRID_COLUMNS = 6
private val ALPHABET_ITEM_SHAPE = RoundedCornerShape(6.dp)
private val ALPHABET_FOCUSED_BORDER = Border(BorderStroke(1.5.dp, Color.White), shape = ALPHABET_ITEM_SHAPE)

private enum class TvLibraryOverlay {
    Sort,
    Filter,
}

private class InitialItemIndexCache {
    var rememberedId: String? = null
    var resolvedIndex: Int = 0
    var lastQueryKey: Triple<LibrarySortBy, SortOrder, LibraryFilters>? = null
    var queryEpoch: Int = 0
}

@Composable
internal fun TvLibraryScreen(
    library: LibraryState,
    searchScope: SearchScope,
    dispatch: (AppEvent) -> Unit,
    railFocus: FocusRequester,
    initialFocus: FocusRequester,
    scrollMemory: TvLibraryScrollMemory = remember(library.libraryId) { TvLibraryScrollMemory() },
    gridState: LazyGridState = scrollMemory.gridState,
    autoFocusContent: Boolean = true,
    onContentFocused: () -> Unit = {},
    selectedItemId: String? = null,
) {
    val colors = ButterfinTheme.colors
    val sortTriggerFocus = remember(library.libraryId) { FocusRequester() }
    val filterTriggerFocus = remember(library.libraryId) { FocusRequester() }
    var activeOverlay by remember(library.libraryId) { mutableStateOf<TvLibraryOverlay?>(null) }
    var hasRequestedInitialFocus by remember(library.libraryId) { mutableStateOf(false) }
    val railLeftModifier =
        remember(railFocus) {
            Modifier.focusProperties { left = railFocus }
        }

    val dismissOverlay = {
        when (activeOverlay) {
            TvLibraryOverlay.Sort -> sortTriggerFocus.requestFocusSafely()
            TvLibraryOverlay.Filter -> filterTriggerFocus.requestFocusSafely()
            null -> Unit
        }
        activeOverlay = null
    }

    val items = library.items
    val currentQuery = Triple(library.sortBy, library.sortOrder, library.filters)
    val isQuerySwap = scrollMemory.lastQueryKey != null && scrollMemory.lastQueryKey != currentQuery
    val indexCache = remember(library.libraryId, scrollMemory) { InitialItemIndexCache() }
    if (indexCache.lastQueryKey != null && indexCache.lastQueryKey != currentQuery) {
        indexCache.queryEpoch += 1
    }
    indexCache.lastQueryKey = currentQuery
    val queryEpoch = indexCache.queryEpoch
    val initialItemIndex =
        if (isQuerySwap) {
            indexCache.rememberedId = null
            indexCache.resolvedIndex = 0
            0
        } else {
            val rememberedId = scrollMemory.focusedItemId
            if (rememberedId == null || items.isEmpty()) {
                indexCache.rememberedId = rememberedId
                indexCache.resolvedIndex = 0
                0
            } else if (
                indexCache.rememberedId == rememberedId &&
                items.getOrNull(indexCache.resolvedIndex)?.id == rememberedId
            ) {
                indexCache.resolvedIndex
            } else {
                val resolved = items.indexOfFirst { it.id == rememberedId }.takeIf { it >= 0 } ?: 0
                indexCache.rememberedId = rememberedId
                indexCache.resolvedIndex = resolved
                resolved
            }
        }

    LaunchedEffect(library.libraryId, library.sortBy, library.sortOrder, library.filters) {
        val previousQuery = scrollMemory.lastQueryKey
        scrollMemory.lastQueryKey = currentQuery
        if (previousQuery != null && previousQuery != currentQuery) {
            scrollMemory.focusedItemId = null
            gridState.scrollToItem(0)
        }
    }

    LaunchedEffect(library.libraryId, library.items.isNotEmpty(), library.isLoading, autoFocusContent) {
        if (!autoFocusContent || hasRequestedInitialFocus || activeOverlay != null) {
            return@LaunchedEffect
        }
        if (library.isLoading && library.items.isEmpty()) return@LaunchedEffect
        if (requestFocusWithRetry(initialFocus)) {
            hasRequestedInitialFocus = true
            onContentFocused()
        }
    }

    LibraryPaginationEffect(
        gridState = gridState,
        itemCount = library.items.size,
        hasMore = library.nextStartIndex != null,
        isLoading = library.isLoading,
        isLoadingMore = library.isLoadingMore,
        onLoadMore = { dispatch(AppEvent.LibraryLoadMore) },
    )

    val activePills =
        if (library.activeFilterCount > 0) {
            buildActiveFilterPills(
                filters = library.filters,
                onUpdateFilters = { nextFilters ->
                    dispatch(AppEvent.LibraryUpdateQuery(library.sortBy, library.sortOrder, nextFilters))
                },
            )
        } else {
            emptyList()
        }

    Box(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier =
                Modifier
                    .fillMaxSize()
                    .butterfinAmbientBackground(colors, fillBase = false),
        ) {
            ProvideTvPivotScroll(parentFraction = 0.22f) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(LIBRARY_GRID_COLUMNS),
                    state = gridState,
                    contentPadding =
                        PaddingValues(
                            start = 20.dp,
                            end = 12.dp,
                            top = 16.dp,
                            bottom = 64.dp,
                        ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .focusRestorer(),
                ) {
                    item(
                        key = "library-header",
                        contentType = "library-header",
                        span = { GridItemSpan(maxLineSpan) },
                    ) {
                        val attachInitialToHeader = activeOverlay == null && library.items.isEmpty()
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .focusGroup(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                Text(
                                    text = library.name,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                val totalCount = library.totalCount.toInt()
                                Text(
                                    text =
                                        pluralStringResource(
                                            R.plurals.library_item_count,
                                            totalCount,
                                            totalCount,
                                        ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.mutedText,
                                    maxLines = 1,
                                )
                            }

                            val triggerPlaceholder =
                                when (searchScope) {
                                    SearchScope.ALL -> {
                                        stringResource(R.string.search_trigger_all)
                                    }

                                    SearchScope.MOVIES,
                                    SearchScope.SHOWS,
                                    -> {
                                        stringResource(
                                            R.string.search_trigger_scope,
                                            searchScopeLabel(searchScope),
                                        )
                                    }
                                }
                            TvSearchTrigger(
                                placeholder = triggerPlaceholder,
                                onClick = { dispatch(AppEvent.OpenSearch(searchScope)) },
                                modifier =
                                    Modifier
                                        .width(220.dp)
                                        .then(railLeftModifier)
                                        .then(
                                            if (attachInitialToHeader) {
                                                Modifier.focusRequester(initialFocus)
                                            } else {
                                                Modifier
                                            },
                                        ),
                            )

                            Row(
                                modifier = Modifier.padding(start = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val sortActive =
                                    library.sortBy != LibrarySortBy.TITLE ||
                                        library.sortOrder != SortOrder.ASCENDING
                                TvFilterChip(
                                    label = librarySortTriggerLabel(library.sortBy, library.sortOrder),
                                    selected = sortActive,
                                    leadingIcon = ButterfinIcons.Sort,
                                    onClick = { activeOverlay = TvLibraryOverlay.Sort },
                                    modifier = Modifier.focusRequester(sortTriggerFocus),
                                )
                                val filterCount = library.activeFilterCount
                                val filterLabel =
                                    if (filterCount > 0) {
                                        stringResource(R.string.library_filter_button_count, filterCount)
                                    } else {
                                        stringResource(R.string.library_filter_button)
                                    }
                                TvFilterChip(
                                    label = filterLabel,
                                    selected = filterCount > 0,
                                    leadingIcon = ButterfinIcons.Filter,
                                    onClick = {
                                        if (library.filterOptions == null && !library.isLoadingFilterOptions) {
                                            dispatch(AppEvent.LibraryLoadFilterOptions)
                                        }
                                        activeOverlay = TvLibraryOverlay.Filter
                                    },
                                    modifier = Modifier.focusRequester(filterTriggerFocus),
                                )
                            }
                        }
                    }

                    if (activePills.isNotEmpty()) {
                        item(
                            key = "library-active-filters",
                            contentType = "active-filters",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            LazyRow(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalFocusBleed(8.dp)
                                        .focusRestorer()
                                        .focusGroup(),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                itemsIndexed(
                                    items = activePills,
                                    key = { _, pill -> pill.key },
                                    contentType = { _, _ -> "active-pill" },
                                ) { index, pill ->
                                    TvFilterChip(
                                        label = stringResource(R.string.library_active_filter_pill, pill.label),
                                        selected = true,
                                        onClick = {
                                            filterTriggerFocus.requestFocusSafely()
                                            pill.onRemove()
                                        },
                                        modifier = if (index == 0) railLeftModifier else Modifier,
                                    )
                                }
                                item(
                                    key = "clear-all-filters",
                                    contentType = "clear-pill",
                                ) {
                                    TvFilterChip(
                                        label = stringResource(R.string.library_filter_clear_all),
                                        selected = false,
                                        onClick = {
                                            filterTriggerFocus.requestFocusSafely()
                                            dispatch(AppEvent.LibraryResetFilters)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    val error = library.error
                    if (error != null) {
                        item(
                            key = "library-error",
                            contentType = "library-error",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    when {
                        library.isLoading && library.items.isEmpty() -> {
                            item(
                                key = "library-loading",
                                contentType = "library-loading",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 120.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = stringResource(R.string.library_loading, library.name),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = colors.mutedText,
                                    )
                                }
                            }
                        }

                        !library.isLoading && library.items.isEmpty() -> {
                            item(
                                key = "library-empty",
                                contentType = "library-empty",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                Column(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 100.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    val startsWith = library.filters.startsWith
                                    val emptyMessage =
                                        when {
                                            library.activeFilterCount == 1 && startsWith != null -> {
                                                stringResource(R.string.library_empty_starts_with, startsWith)
                                            }

                                            library.activeFilterCount > 0 -> {
                                                stringResource(R.string.library_empty_filtered)
                                            }

                                            else -> {
                                                stringResource(R.string.library_empty_in, library.name)
                                            }
                                        }
                                    Text(
                                        text = emptyMessage,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = colors.mutedText,
                                    )
                                    if (library.activeFilterCount > 0) {
                                        TvActionButton(
                                            label = stringResource(R.string.library_filter_reset),
                                            onClick = {
                                                filterTriggerFocus.requestFocusSafely()
                                                dispatch(AppEvent.LibraryResetFilters)
                                            },
                                            primary = false,
                                            modifier = railLeftModifier,
                                        )
                                    }
                                }
                            }
                        }

                        else -> {
                            itemsIndexed(
                                items = library.items,
                                key = { _, card -> "$queryEpoch:${card.id}" },
                                contentType = { _, card -> card.aspect },
                            ) { index, card ->
                                TvMediaCard(
                                    card = card,
                                    highlighted = selectedItemId == card.id,
                                    onClick = { dispatch(AppEvent.CardClick(card)) },
                                    onLongClick = { anchor -> dispatch(AppEvent.CardLongPress(card, anchor)) },
                                    onFocused = {
                                        scrollMemory.focusedItemId = card.id
                                        onContentFocused()
                                    },
                                    forcePoster = true,
                                    modifier = if (index % LIBRARY_GRID_COLUMNS == 0) railLeftModifier else Modifier,
                                    focusRequester =
                                        if (activeOverlay == null && index == initialItemIndex) {
                                            initialFocus
                                        } else {
                                            null
                                        },
                                )
                            }

                            if (library.isLoadingMore) {
                                item(
                                    key = "library-loading-more",
                                    contentType = "library-loading-more",
                                    span = { GridItemSpan(maxLineSpan) },
                                ) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 16.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = stringResource(R.string.library_loading_more),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.mutedText,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            TvAlphabetJumpBar(
                activeLetter = library.filters.startsWith,
                onSelectLetter = { letter -> dispatch(AppEvent.LibraryJumpLetter(letter)) },
            )
        }

        when (activeOverlay) {
            TvLibraryOverlay.Sort -> {
                TvLibrarySortOverlay(
                    sortBy = library.sortBy,
                    sortOrder = library.sortOrder,
                    onSelect = { nextSortBy, nextSortOrder ->
                        dispatch(AppEvent.LibraryUpdateQuery(nextSortBy, nextSortOrder, library.filters))
                        dismissOverlay()
                    },
                    onDismiss = dismissOverlay,
                    sheetFocus = initialFocus,
                )
            }

            TvLibraryOverlay.Filter -> {
                TvLibraryFilterOverlay(
                    filters = library.filters,
                    filterOptions = library.filterOptions,
                    isLoadingFilterOptions = library.isLoadingFilterOptions,
                    onApply = { nextFilters ->
                        dispatch(AppEvent.LibraryUpdateQuery(library.sortBy, library.sortOrder, nextFilters))
                        dismissOverlay()
                    },
                    onReset = {
                        dispatch(AppEvent.LibraryResetFilters)
                        dismissOverlay()
                    },
                    onDismiss = dismissOverlay,
                    sheetFocus = initialFocus,
                )
            }

            null -> Unit
        }
    }
}

@Composable
private fun TvAlphabetJumpBar(
    activeLetter: String?,
    onSelectLetter: (String) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val itemShape = SelectableSurfaceDefaults.shape(shape = ALPHABET_ITEM_SHAPE)
    val itemColors =
        SelectableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = colors.mutedText,
            focusedContainerColor = colors.accent,
            focusedContentColor = colors.onAccent,
            selectedContainerColor = colors.accent.copy(alpha = 0.25f),
            selectedContentColor = colors.accent,
            focusedSelectedContainerColor = colors.accent,
            focusedSelectedContentColor = colors.onAccent,
        )
    val itemScale =
        SelectableSurfaceDefaults.scale(
            focusedScale = 1.08f,
            focusedSelectedScale = 1.08f,
        )
    val itemBorder =
        SelectableSurfaceDefaults.border(
            focusedBorder = ALPHABET_FOCUSED_BORDER,
            focusedSelectedBorder = ALPHABET_FOCUSED_BORDER,
        )
    val itemGlow = SelectableSurfaceDefaults.glow()
    ProvideTvPivotScroll(parentFraction = 0.35f) {
        LazyColumn(
            modifier =
                Modifier
                    .width(44.dp)
                    .fillMaxHeight()
                    .padding(end = 6.dp)
                    .focusRestorer(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items(
                items = LibraryAlphabet,
                key = { it },
                contentType = { "alphabet-letter" },
            ) { letter ->
                Surface(
                    selected = activeLetter == letter,
                    onClick = { onSelectLetter(letter) },
                    shape = itemShape,
                    colors = itemColors,
                    scale = itemScale,
                    border = itemBorder,
                    glow = itemGlow,
                    modifier =
                        Modifier
                            .width(32.dp)
                            .height(24.dp),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = letter,
                            fontSize = 12.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun TvCollectionScreen(
    state: CollectionState,
    dispatch: (AppEvent) -> Unit,
    selectedItemId: String? = null,
) {
    val title =
        state.titleHint?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.collection_fallback_title)
    TvBrowseGridScreen(
        screenKey = "collection-${state.collectionId}",
        title = title,
        items = state.items,
        isLoading = state.isLoading,
        error = state.error,
        loadingMessage = stringResource(R.string.collection_loading),
        emptyMessage = stringResource(R.string.collection_empty),
        fallbackErrorMessage = stringResource(R.string.collection_load_error),
        selectedItemId = selectedItemId,
        dispatch = dispatch,
    )
}

@Composable
internal fun TvGenreScreen(
    state: GenreState,
    dispatch: (AppEvent) -> Unit,
    selectedItemId: String? = null,
) {
    TvBrowseGridScreen(
        screenKey = "genre-${state.genre}",
        title = state.genre,
        items = state.items,
        isLoading = state.isLoading,
        error = state.error,
        loadingMessage = stringResource(R.string.genre_loading, state.genre),
        emptyMessage = stringResource(R.string.genre_empty, state.genre),
        fallbackErrorMessage = stringResource(R.string.genre_load_error, state.genre),
        selectedItemId = selectedItemId,
        dispatch = dispatch,
    )
}

@Composable
private fun TvBrowseGridScreen(
    screenKey: String,
    title: String,
    items: List<MediaCard>,
    isLoading: Boolean,
    error: String?,
    loadingMessage: String,
    emptyMessage: String,
    fallbackErrorMessage: String,
    selectedItemId: String?,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val firstItemFocus = remember(screenKey) { FocusRequester() }
    val gridState = remember(screenKey) { LazyGridState() }
    var hasFocusedInitial by remember(screenKey) { mutableStateOf(false) }
    val topRowUpModifier =
        remember {
            Modifier.focusProperties { up = FocusRequester.Cancel }
        }

    LaunchedEffect(screenKey, items.isNotEmpty()) {
        if (hasFocusedInitial || items.isEmpty()) return@LaunchedEffect
        if (requestFocusWithRetry(firstItemFocus)) {
            hasFocusedInitial = true
        }
    }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .butterfinAmbientBackground(colors, fillBase = false)
                .padding(top = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 44.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (items.isNotEmpty()) {
                Text(
                    text =
                        pluralStringResource(
                            R.plurals.library_item_count,
                            items.size,
                            items.size,
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.mutedText,
                    maxLines = 1,
                )
            }
        }

        if (error != null && items.isNotEmpty()) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 44.dp),
            )
        }

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
        ) {
            when {
                isLoading && items.isEmpty() -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        CircularProgressIndicator(color = colors.accent)
                        Text(
                            text = loadingMessage,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.mutedText,
                        )
                    }
                }

                error != null && items.isEmpty() -> {
                    Text(
                        text = error.ifBlank { fallbackErrorMessage },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error,
                        modifier =
                            Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = 44.dp),
                    )
                }

                items.isEmpty() -> {
                    Text(
                        text = emptyMessage,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.mutedText,
                        modifier =
                            Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = 44.dp),
                    )
                }

                else -> {
                    ProvideTvPivotScroll(parentFraction = 0.22f) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(LIBRARY_GRID_COLUMNS),
                            state = gridState,
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .focusRestorer(firstItemFocus)
                                    .focusGroup(),
                            contentPadding =
                                PaddingValues(
                                    start = 44.dp,
                                    end = 44.dp,
                                    top = 12.dp,
                                    bottom = 64.dp,
                                ),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            itemsIndexed(
                                items = items,
                                key = { _, card -> card.id },
                                contentType = { _, card -> card.aspect },
                            ) { index, card ->
                                TvMediaCard(
                                    card = card,
                                    highlighted = selectedItemId == card.id,
                                    onClick = { dispatch(AppEvent.CardClick(card)) },
                                    onLongClick = { anchor ->
                                        dispatch(AppEvent.CardLongPress(card, anchor))
                                    },
                                    forcePoster = true,
                                    modifier =
                                        if (index < LIBRARY_GRID_COLUMNS) {
                                            topRowUpModifier
                                        } else {
                                            Modifier
                                        },
                                    focusRequester = if (index == 0) firstItemFocus else null,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
