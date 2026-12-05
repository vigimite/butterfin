package dev.butterfin.app.ui.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.LibraryState
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.LibraryAlphabet
import dev.butterfin.app.ui.shared.LibraryPaginationEffect
import dev.butterfin.app.ui.shared.sortLabel
import uniffi.butterfin_core.LibrarySort

@Composable
internal fun TvLibraryScreen(
    library: LibraryState,
    dispatch: (AppEvent) -> Unit,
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
            .background(colors.background),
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
                Text(
                    text = "${library.totalCount} items",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.mutedText,
                    maxLines = 1,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val activeLetter = library.startsWith
                if (activeLetter != null) {
                    TvFilterChip(
                        label = "$activeLetter ×",
                        selected = true,
                        onClick = { dispatch(AppEvent.LibraryJumpLetter(null)) },
                    )
                }
                for (option in LibrarySort.entries) {
                    TvFilterChip(
                        label = sortLabel(option),
                        selected = library.sort == option,
                        onClick = { dispatch(AppEvent.LibrarySortChange(option)) },
                    )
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
                                text = "Loading ${library.name}...",
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.mutedText,
                            )
                        }
                    }

                    !library.isLoading && library.items.isEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            val emptyMessage = if (library.startsWith != null) {
                                "No items starting with ${library.startsWith}."
                            } else {
                                "No items in ${library.name}."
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
                                columns = GridCells.Fixed(6),
                                state = gridState,
                                contentPadding = PaddingValues(
                                    start = 20.dp,
                                    end = 12.dp,
                                    top = 8.dp,
                                    bottom = 48.dp,
                                ),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                items(
                                    items = library.items,
                                    key = { card -> card.id },
                                    contentType = { card -> card.aspect },
                                ) { card ->
                                    TvMediaCard(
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
                                            Text(
                                                text = "Loading more...",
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
                .focusRestorer()
                .focusGroup(),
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
