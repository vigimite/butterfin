package dev.butterfin.app.ui.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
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
import dev.butterfin.app.state.LibraryState
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.LibraryAlphabet
import dev.butterfin.app.ui.shared.LibraryPaginationEffect
import dev.butterfin.app.ui.shared.butterfinAmbientBackground
import dev.butterfin.app.ui.shared.searchScopeLabel
import dev.butterfin.app.ui.shared.sortLabel
import uniffi.butterfin_core.LibrarySort
import uniffi.butterfin_core.SearchScope

private const val LIBRARY_GRID_COLUMNS = 6
private val ALPHABET_ITEM_SHAPE = RoundedCornerShape(6.dp)
private val ALPHABET_FOCUSED_BORDER = Border(BorderStroke(1.5.dp, Color.White), shape = ALPHABET_ITEM_SHAPE)

@Composable
internal fun TvLibraryScreen(
    library: LibraryState,
    searchScope: SearchScope,
    dispatch: (AppEvent) -> Unit,
    railFocus: FocusRequester,
    initialFocus: FocusRequester,
    selectedItemId: String? = null,
) {
    val colors = ButterfinTheme.colors
    val gridState = rememberLazyGridState()
    val railLeftModifier = remember(railFocus) {
        Modifier.focusProperties { left = railFocus }
    }

    LaunchedEffect(library.libraryId, library.sort, library.startsWith) {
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

    Row(
        modifier = Modifier
            .fillMaxSize()
            .butterfinAmbientBackground(colors),
    ) {
        ProvideTvPivotScroll(parentFraction = 0.22f) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(LIBRARY_GRID_COLUMNS),
                state = gridState,
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 12.dp,
                    top = 16.dp,
                    bottom = 64.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .focusRestorer(),
            ) {
                item(
                    key = "library-header",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    val activeLetter = library.startsWith
                    val attachInitialToHeader = library.items.isEmpty()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRestorer()
                            .focusGroup(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                Text(
                                    text = library.name,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val totalCount = library.totalCount.toInt()
                                Text(
                                    text = pluralStringResource(
                                        R.plurals.library_item_count,
                                        totalCount,
                                        totalCount,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.mutedText,
                                    maxLines = 1,
                                )
                            }
                        }

                        val triggerPlaceholder = when (searchScope) {
                            SearchScope.ALL -> stringResource(R.string.search_trigger_all)
                            SearchScope.MOVIES,
                            SearchScope.SHOWS,
                            SearchScope.EPISODES -> stringResource(
                                R.string.search_trigger_scope,
                                searchScopeLabel(searchScope),
                            )
                        }
                        TvSearchTrigger(
                            placeholder = triggerPlaceholder,
                            onClick = { dispatch(AppEvent.OpenSearch(searchScope)) },
                            modifier = Modifier
                                .width(280.dp)
                                .then(railLeftModifier)
                                .then(
                                    if (attachInitialToHeader) {
                                        Modifier.focusRequester(initialFocus)
                                    } else {
                                        Modifier
                                    },
                                ),
                        )

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 12.dp),
                            contentAlignment = Alignment.CenterEnd,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (activeLetter != null) {
                                    TvFilterChip(
                                        label = stringResource(R.string.library_active_letter, activeLetter),
                                        selected = true,
                                        onClick = { dispatch(AppEvent.LibraryJumpLetter(null)) },
                                    )
                                }
                                val nextSort = LibrarySort.entries[
                                    (library.sort.ordinal + 1) % LibrarySort.entries.size,
                                ]
                                TvFilterChip(
                                    label = sortLabel(library.sort),
                                    selected = library.sort != LibrarySort.TITLE_ASC,
                                    onClick = { dispatch(AppEvent.LibrarySortChange(nextSort)) },
                                )
                            }
                        }
                    }
                }

                val error = library.error
                if (error != null) {
                    item(
                        key = "library-error",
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
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            Box(
                                modifier = Modifier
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
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 120.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                val startsWith = library.startsWith
                                val emptyMessage = if (startsWith != null) {
                                    stringResource(R.string.library_empty_starts_with, startsWith)
                                } else {
                                    stringResource(R.string.library_empty_in, library.name)
                                }
                                Text(
                                    text = emptyMessage,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.mutedText,
                                )
                            }
                        }
                    }

                    else -> {
                        itemsIndexed(
                            items = library.items,
                            key = { _, card -> card.id },
                            contentType = { _, card -> card.aspect },
                        ) { index, card ->
                            TvMediaCard(
                                card = card,
                                highlighted = selectedItemId == card.id,
                                onClick = { dispatch(AppEvent.CardClick(card)) },
                                onLongClick = { anchor -> dispatch(AppEvent.CardLongPress(card, anchor)) },
                                forcePoster = true,
                                modifier = if (index % LIBRARY_GRID_COLUMNS == 0) railLeftModifier else Modifier,
                                focusRequester = if (index == 0) initialFocus else null,
                            )
                        }

                        if (library.isLoadingMore) {
                            item(
                                key = "library-loading-more",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                Box(
                                    modifier = Modifier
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
            activeLetter = library.startsWith,
            onSelectLetter = { letter -> dispatch(AppEvent.LibraryJumpLetter(letter)) },
        )
    }
}

@Composable
private fun TvAlphabetJumpBar(
    activeLetter: String?,
    onSelectLetter: (String) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val itemShape = SelectableSurfaceDefaults.shape(shape = ALPHABET_ITEM_SHAPE)
    val itemColors = SelectableSurfaceDefaults.colors(
        containerColor = Color.Transparent,
        contentColor = colors.mutedText,
        focusedContainerColor = colors.accent,
        focusedContentColor = colors.onAccent,
        selectedContainerColor = colors.accent.copy(alpha = 0.25f),
        selectedContentColor = colors.accent,
        focusedSelectedContainerColor = colors.accent,
        focusedSelectedContentColor = colors.onAccent,
    )
    val itemScale = SelectableSurfaceDefaults.scale(
        focusedScale = 1.08f,
        focusedSelectedScale = 1.08f,
    )
    val itemBorder = SelectableSurfaceDefaults.border(
        focusedBorder = ALPHABET_FOCUSED_BORDER,
        focusedSelectedBorder = ALPHABET_FOCUSED_BORDER,
    )
    val itemGlow = SelectableSurfaceDefaults.glow()
    ProvideTvPivotScroll(parentFraction = 0.35f) {
        LazyColumn(
            modifier = Modifier
                .width(44.dp)
                .fillMaxHeight()
                .padding(end = 6.dp)
                .focusRestorer(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items(items = LibraryAlphabet, key = { it }) { letter ->
                Surface(
                    selected = activeLetter == letter,
                    onClick = { onSelectLetter(letter) },
                    shape = itemShape,
                    colors = itemColors,
                    scale = itemScale,
                    border = itemBorder,
                    glow = itemGlow,
                    modifier = Modifier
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
