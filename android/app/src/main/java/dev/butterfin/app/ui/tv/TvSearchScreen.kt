package dev.butterfin.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.SearchState
import dev.butterfin.app.ui.shared.ButterfinTheme

@Composable
internal fun TvSearchScreen(
    state: SearchState,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(top = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 44.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = { dispatch(AppEvent.SearchQueryChange(it)) },
                placeholder = { M3Text("Search movies, shows, and episodes") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { dispatch(AppEvent.SubmitSearch(state.query)) },
                ),
                modifier = Modifier.weight(1f),
            )
            TvActionButton(
                label = if (state.isSearching) "Searching..." else "Search",
                onClick = { dispatch(AppEvent.SubmitSearch(state.query)) },
                enabled = !state.isSearching,
            )
        }

        when {
            state.error != null -> {
                Text(
                    text = state.error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 44.dp),
                )
            }

            state.isSearching && state.results.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = colors.accent)
                }
            }

            state.results.isNotEmpty() -> {
                ProvideTvPivotScroll(parentFraction = 0.22f) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(6),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(
                            start = 32.dp,
                            end = 32.dp,
                            top = 10.dp,
                            bottom = 48.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(
                            items = state.results,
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
                    }
                }
            }

            state.hasSearched -> {
                Text(
                    text = "No results for \"${state.query.trim()}\".",
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.mutedText,
                    modifier = Modifier.padding(horizontal = 44.dp),
                )
            }

            else -> {
                Text(
                    text = "Type a title to search your Jellyfin libraries.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.mutedText,
                    modifier = Modifier.padding(horizontal = 44.dp),
                )
            }
        }
    }
}
