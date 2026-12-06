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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.LibraryState
import dev.butterfin.app.state.NavDestination
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.LibraryAlphabet
import dev.butterfin.app.ui.shared.LibraryPaginationEffect
import dev.butterfin.app.ui.shared.sortLabel
import uniffi.butterfin_core.LibrarySort
import uniffi.butterfin_core.LibrarySummary

@Composable
internal fun MobileLibraryScreen(
    libraries: List<LibrarySummary>,
    library: LibraryState,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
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
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (libraries.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(items = libraries, key = { it.id }) { lib ->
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
            items(items = LibrarySort.entries, key = { it.name }) { option ->
                FilterChip(
                    selected = library.sort == option,
                    onClick = { dispatch(AppEvent.LibrarySortChange(option)) },
                    label = { Text(sortLabel(option)) },
                )
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (library.startsWith != null) {
                item(key = "clear-letter") {
                    FilterChip(
                        selected = false,
                        onClick = { dispatch(AppEvent.LibraryJumpLetter(null)) },
                        label = { Text(stringResource(R.string.action_clear)) },
                    )
                }
            }
            items(items = LibraryAlphabet, key = { it }) { letter ->
                FilterChip(
                    selected = library.startsWith == letter,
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
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = colors.accent)
                }
            }

            library.items.isEmpty() && library.error == null -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.library_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.mutedText,
                    )
                }
            }

            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    state = gridState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = 24.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(items = library.items, key = { it.id }) { card ->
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
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            Box(
                                modifier = Modifier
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
}
