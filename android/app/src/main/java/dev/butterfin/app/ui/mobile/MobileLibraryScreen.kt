package dev.butterfin.app.ui.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.CollectionState
import dev.butterfin.app.state.GenreState
import dev.butterfin.app.state.LibraryState
import dev.butterfin.app.state.NavDestination
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.LibraryAlphabet
import dev.butterfin.app.ui.shared.LibraryPaginationEffect
import dev.butterfin.app.ui.shared.buildActiveFilterPills
import dev.butterfin.app.ui.shared.butterfinAmbientBackground
import dev.butterfin.app.ui.shared.librarySortTriggerLabel
import uniffi.butterfin_core.LibrarySortBy
import uniffi.butterfin_core.LibrarySummary
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.SortOrder
import uniffi.butterfin_core.WatchStatusFilter

private enum class MobileLibrarySheet {
    Sort,
    Filter,
}

@Composable
internal fun MobileLibraryScreen(
    libraries: List<LibrarySummary>,
    library: LibraryState,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val gridState = rememberLazyGridState()
    var activeSheet by remember(library.libraryId) { mutableStateOf<MobileLibrarySheet?>(null) }

    LaunchedEffect(library.libraryId, library.sortBy, library.sortOrder, library.filters) {
        gridState.scrollToItem(0)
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
        buildActiveFilterPills(
            filters = library.filters,
            onUpdateFilters = { nextFilters ->
                dispatch(AppEvent.LibraryUpdateQuery(library.sortBy, library.sortOrder, nextFilters))
            },
        )

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (libraries.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(
                    items = libraries,
                    key = { it.id },
                    contentType = { "library-tab" },
                ) { lib ->
                    FilterChip(
                        selected = lib.id == library.libraryId,
                        onClick = { dispatch(AppEvent.SelectNav(NavDestination.Library(lib.id, lib.name))) },
                        label = { Text(lib.name) },
                    )
                }
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "sort-trigger", contentType = "control-chip") {
                val sortActive =
                    library.sortBy != LibrarySortBy.TITLE ||
                        library.sortOrder != SortOrder.ASCENDING
                FilterChip(
                    selected = sortActive,
                    onClick = { activeSheet = MobileLibrarySheet.Sort },
                    leadingIcon = {
                        Icon(
                            imageVector = ButterfinIcons.Sort,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    label = { Text(librarySortTriggerLabel(library.sortBy, library.sortOrder)) },
                )
            }
            item(key = "filter-trigger", contentType = "control-chip") {
                val filterCount = library.activeFilterCount
                val filterLabel =
                    if (filterCount > 0) {
                        stringResource(R.string.library_filter_button_count, filterCount)
                    } else {
                        stringResource(R.string.library_filter_button)
                    }
                FilterChip(
                    selected = filterCount > 0,
                    onClick = {
                        if (library.filterOptions == null && !library.isLoadingFilterOptions) {
                            dispatch(AppEvent.LibraryLoadFilterOptions)
                        }
                        activeSheet = MobileLibrarySheet.Filter
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = ButterfinIcons.Filter,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    label = { Text(filterLabel) },
                )
            }
            item(key = "quick-unwatched", contentType = "quick-chip") {
                val isUnwatched = library.filters.watchStatus == WatchStatusFilter.UNWATCHED
                FilterChip(
                    selected = isUnwatched,
                    onClick = {
                        val nextStatus =
                            if (isUnwatched) {
                                WatchStatusFilter.ALL
                            } else {
                                WatchStatusFilter.UNWATCHED
                            }
                        dispatch(
                            AppEvent.LibraryUpdateQuery(
                                sortBy = library.sortBy,
                                sortOrder = library.sortOrder,
                                filters = library.filters.copy(watchStatus = nextStatus),
                            ),
                        )
                    },
                    label = { Text(stringResource(R.string.library_filter_status_unwatched)) },
                )
            }
            item(key = "quick-favorites", contentType = "quick-chip") {
                FilterChip(
                    selected = library.filters.favoritesOnly,
                    onClick = {
                        dispatch(
                            AppEvent.LibraryUpdateQuery(
                                sortBy = library.sortBy,
                                sortOrder = library.sortOrder,
                                filters =
                                    library.filters.copy(
                                        favoritesOnly = !library.filters.favoritesOnly,
                                    ),
                            ),
                        )
                    },
                    label = { Text(stringResource(R.string.library_filter_section_favorites)) },
                )
            }
        }

        if (activePills.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(
                    items = activePills,
                    key = { it.key },
                    contentType = { "active-pill" },
                ) { pill ->
                    FilterChip(
                        selected = true,
                        onClick = pill.onRemove,
                        label = {
                            Text(stringResource(R.string.library_active_filter_pill, pill.label))
                        },
                    )
                }
                item(key = "clear-all-filters", contentType = "clear-pill") {
                    FilterChip(
                        selected = false,
                        onClick = { dispatch(AppEvent.LibraryResetFilters) },
                        label = { Text(stringResource(R.string.library_filter_clear_all)) },
                    )
                }
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(
                items = LibraryAlphabet,
                key = { it },
                contentType = { "alphabet-letter" },
            ) { letter ->
                FilterChip(
                    selected = library.filters.startsWith == letter,
                    onClick = { dispatch(AppEvent.LibraryJumpLetter(letter)) },
                    label = { Text(letter) },
                )
            }
        }

        if (library.error != null) {
            Text(
                text = library.error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        when {
            library.isLoading && library.items.isEmpty() -> {
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = colors.accent)
                }
            }

            library.items.isEmpty() && library.error == null -> {
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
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
                                stringResource(R.string.library_empty)
                            }
                        }
                    Text(
                        text = emptyMessage,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.mutedText,
                    )
                    if (library.activeFilterCount > 0) {
                        OutlinedButton(onClick = { dispatch(AppEvent.LibraryResetFilters) }) {
                            Text(stringResource(R.string.library_filter_reset))
                        }
                    }
                }
            }

            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    state = gridState,
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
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
                        items = library.items,
                        key = { it.id },
                        contentType = { it.aspect },
                    ) { card ->
                        MobileMediaCard(
                            card = card,
                            onClick = { dispatch(AppEvent.CardClick(card)) },
                            onLongClick = { dispatch(AppEvent.CardLongPress(card)) },
                            forcePoster = true,
                        )
                    }
                    if (library.isLoadingMore) {
                        item(
                            key = "library-loading-more",
                            contentType = "loading-more",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(28.dp),
                                    color = colors.accent,
                                    strokeWidth = 3.dp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    when (activeSheet) {
        MobileLibrarySheet.Sort -> {
            MobileLibrarySortSheet(
                sortBy = library.sortBy,
                sortOrder = library.sortOrder,
                onSelect = { nextSortBy, nextSortOrder ->
                    dispatch(AppEvent.LibraryUpdateQuery(nextSortBy, nextSortOrder, library.filters))
                    activeSheet = null
                },
                onDismiss = { activeSheet = null },
            )
        }

        MobileLibrarySheet.Filter -> {
            MobileLibraryFilterSheet(
                filters = library.filters,
                filterOptions = library.filterOptions,
                isLoadingFilterOptions = library.isLoadingFilterOptions,
                onApply = { nextFilters ->
                    dispatch(AppEvent.LibraryUpdateQuery(library.sortBy, library.sortOrder, nextFilters))
                    activeSheet = null
                },
                onReset = {
                    dispatch(AppEvent.LibraryResetFilters)
                    activeSheet = null
                },
                onDismiss = { activeSheet = null },
            )
        }

        null -> Unit
    }
}

@Composable
internal fun MobileCollectionScreen(
    collection: CollectionState,
    isOpeningPlayback: Boolean,
    transientError: String?,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val title =
        collection.titleHint?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.collection_fallback_title)
    MobileBrowseGridScreen(
        screenKey = "collection-${collection.collectionId}",
        title = title,
        items = collection.items,
        isLoading = collection.isLoading,
        error = collection.error,
        emptyMessage = stringResource(R.string.collection_empty),
        fallbackErrorMessage = stringResource(R.string.collection_load_error),
        isOpeningPlayback = isOpeningPlayback,
        transientError = transientError,
        dispatch = dispatch,
        modifier = modifier,
    )
}

@Composable
internal fun MobileGenreScreen(
    genreState: GenreState,
    isOpeningPlayback: Boolean,
    transientError: String?,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    MobileBrowseGridScreen(
        screenKey = "genre-${genreState.genre}",
        title = genreState.genre,
        items = genreState.items,
        isLoading = genreState.isLoading,
        error = genreState.error,
        emptyMessage = stringResource(R.string.genre_empty, genreState.genre),
        fallbackErrorMessage = stringResource(R.string.genre_load_error, genreState.genre),
        isOpeningPlayback = isOpeningPlayback,
        transientError = transientError,
        dispatch = dispatch,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileBrowseGridScreen(
    screenKey: String,
    title: String,
    items: List<MediaCard>,
    isLoading: Boolean,
    error: String?,
    emptyMessage: String,
    fallbackErrorMessage: String,
    isOpeningPlayback: Boolean,
    transientError: String?,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val gridState = remember(screenKey) { LazyGridState() }

    Scaffold(
        modifier =
            modifier
                .fillMaxSize()
                .butterfinAmbientBackground(colors),
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                    ),
                navigationIcon = {
                    MobileBackButton(onClick = { dispatch(AppEvent.NavigateBack) })
                },
                title = {
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (items.isNotEmpty()) {
                            Text(
                                text =
                                    pluralStringResource(
                                        R.plurals.library_item_count,
                                        items.size,
                                        items.size,
                                    ),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.mutedText,
                                maxLines = 1,
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
        ) {
            if (isOpeningPlayback) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.accent,
                    trackColor = colors.railSurface,
                )
            }

            val topError = transientError ?: error.takeIf { items.isNotEmpty() }
            if (topError != null) {
                Text(
                    text = topError,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
            ) {
                when {
                    isLoading && items.isEmpty() -> {
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center),
                            color = colors.accent,
                        )
                    }

                    error != null && items.isEmpty() -> {
                        Text(
                            text = error.ifBlank { fallbackErrorMessage },
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center,
                            modifier =
                                Modifier
                                    .align(Alignment.Center)
                                    .padding(24.dp),
                        )
                    }

                    items.isEmpty() -> {
                        Text(
                            text = emptyMessage,
                            color = colors.mutedText,
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center,
                            modifier =
                                Modifier
                                    .align(Alignment.Center)
                                    .padding(24.dp),
                        )
                    }

                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            state = gridState,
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
                                items = items,
                                key = { it.id },
                                contentType = { it.aspect },
                            ) { card ->
                                MobileMediaCard(
                                    card = card,
                                    onClick = { dispatch(AppEvent.CardClick(card)) },
                                    onLongClick = { dispatch(AppEvent.CardLongPress(card)) },
                                    forcePoster = true,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
