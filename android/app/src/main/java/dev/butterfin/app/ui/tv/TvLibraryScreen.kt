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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.key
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
import dev.butterfin.app.state.SearchScope
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.LibraryAlphabet
import dev.butterfin.app.ui.shared.LibraryPaginationEffect
import dev.butterfin.app.ui.shared.butterfinAmbientBackground
import dev.butterfin.app.ui.shared.sortLabel
import uniffi.butterfin_core.LibrarySort

private const val LIBRARY_GRID_COLUMNS = 6

@Composable
internal fun TvLibraryScreen(
    library: LibraryState,
    dispatch: (AppEvent) -> Unit,
    railFocus: FocusRequester,
    initialFocus: FocusRequester,
) {
    val colors = ButterfinTheme.colors
    val gridState = rememberLazyGridState()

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .butterfinAmbientBackground(colors),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier.weight(1f),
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

            Row(
                modifier = Modifier
                    .focusRestorer()
                    .focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val activeLetter = library.startsWith
                val attachInitialToHeader = library.items.isEmpty()
                TvSearchTrigger(
                    placeholder = stringResource(R.string.search_trigger_library, library.name),
                    onClick = {
                        dispatch(
                            AppEvent.OpenSearch(
                                SearchScope.Library(library.libraryId, library.name),
                            ),
                        )
                    },
                    modifier = Modifier
                        .widthIn(max = 240.dp)
                        .focusProperties { left = railFocus }
                        .then(
                            if (attachInitialToHeader) {
                                Modifier.focusRequester(initialFocus)
                            } else {
                                Modifier
                            },
                        ),
                )
                if (activeLetter != null) {
                    TvFilterChip(
                        label = stringResource(R.string.library_active_letter, activeLetter),
                        selected = true,
                        onClick = { dispatch(AppEvent.LibraryJumpLetter(null)) },
                    )
                }
                LibrarySort.entries.forEach { option ->
                    key(option) {
                        TvFilterChip(
                            label = sortLabel(option),
                            selected = library.sort == option,
                            onClick = { dispatch(AppEvent.LibrarySortChange(option)) },
                        )
                    }
                }
            }
        }

        val error = library.error
        if (error != null) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                when {
                    library.isLoading && library.items.isEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.library_loading, library.name),
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.mutedText,
                            )
                        }
                    }

                    !library.isLoading && library.items.isEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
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

                    else -> {
                        ProvideTvPivotScroll(parentFraction = 0.22f) {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(LIBRARY_GRID_COLUMNS),
                                state = gridState,
                                contentPadding = PaddingValues(
                                    start = 20.dp,
                                    end = 12.dp,
                                    top = 8.dp,
                                    bottom = 48.dp,
                                ),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .focusRestorer(),
                            ) {
                                itemsIndexed(
                                    items = library.items,
                                    key = { _, card -> card.id },
                                    contentType = { _, card -> card.aspect },
                                ) { index, card ->
                                    TvMediaCard(
                                        card = card,
                                        onClick = { dispatch(AppEvent.CardClick(card)) },
                                        onLongClick = { dispatch(AppEvent.CardLongPress(card)) },
                                        forcePoster = true,
                                        modifier = if (index % LIBRARY_GRID_COLUMNS == 0) {
                                            Modifier.focusProperties { left = railFocus }
                                        } else {
                                            Modifier
                                        },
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
            }

            TvAlphabetJumpBar(
                activeLetter = library.startsWith,
                onSelectLetter = { letter -> dispatch(AppEvent.LibraryJumpLetter(letter)) },
            )
        }
    }
}

@Composable
private fun TvAlphabetJumpBar(
    activeLetter: String?,
    onSelectLetter: (String) -> Unit,
) {
    val colors = ButterfinTheme.colors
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
                val shape = RoundedCornerShape(6.dp)
                Surface(
                    selected = activeLetter == letter,
                    onClick = { onSelectLetter(letter) },
                    shape = SelectableSurfaceDefaults.shape(shape = shape),
                    colors = SelectableSurfaceDefaults.colors(
                        containerColor = Color.Transparent,
                        contentColor = colors.mutedText,
                        focusedContainerColor = colors.accent,
                        focusedContentColor = colors.onAccent,
                        selectedContainerColor = colors.accent.copy(alpha = 0.25f),
                        selectedContentColor = colors.accent,
                        focusedSelectedContainerColor = colors.accent,
                        focusedSelectedContentColor = colors.onAccent,
                    ),
                    scale = SelectableSurfaceDefaults.scale(
                        focusedScale = 1.08f,
                        focusedSelectedScale = 1.08f,
                    ),
                    border = SelectableSurfaceDefaults.border(
                        focusedBorder = Border(BorderStroke(1.5.dp, Color.White), shape = shape),
                        focusedSelectedBorder = Border(BorderStroke(1.5.dp, Color.White), shape = shape),
                    ),
                    glow = SelectableSurfaceDefaults.glow(),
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
