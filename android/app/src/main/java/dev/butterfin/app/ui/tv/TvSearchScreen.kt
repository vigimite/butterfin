package dev.butterfin.app.ui.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.SearchScope
import dev.butterfin.app.state.SearchState
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.butterfinAmbientBackground
import dev.butterfin.app.ui.shared.requestFocusSafely
import uniffi.butterfin_core.LibrarySummary

@Composable
internal fun TvSearchScreen(
    state: SearchState,
    libraries: List<LibrarySummary>,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val inputFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        inputFocus.requestFocusSafely()
    }

    val placeholder = when (val scope = state.scope) {
        SearchScope.All -> stringResource(R.string.search_placeholder_all)
        is SearchScope.Library -> stringResource(R.string.search_trigger_library, scope.name)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .butterfinAmbientBackground(colors)
            .padding(top = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 44.dp)
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = { dispatch(AppEvent.NavigateBack) },
                shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = colors.railSurface,
                    contentColor = Color.White,
                    focusedContainerColor = colors.accent,
                    focusedContentColor = colors.onAccent,
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
                border = ClickableSurfaceDefaults.border(
                    border = Border(BorderStroke(1.dp, colors.subtleBorder), shape = CircleShape),
                    focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = CircleShape),
                ),
                glow = ClickableSurfaceDefaults.glow(),
                modifier = Modifier.size(44.dp),
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = ButterfinIcons.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            OutlinedTextField(
                value = state.query,
                onValueChange = { dispatch(AppEvent.SearchQueryChange(it)) },
                placeholder = { M3Text(placeholder) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { dispatch(AppEvent.SubmitSearch(state.query)) },
                ),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(inputFocus),
            )
            TvActionButton(
                label = stringResource(
                    if (state.isSearching) R.string.search_submitting else R.string.search_submit,
                ),
                onClick = { dispatch(AppEvent.SubmitSearch(state.query)) },
                enabled = !state.isSearching,
            )
        }

        if (libraries.size > 1) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRestorer(),
                contentPadding = PaddingValues(horizontal = 44.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item(key = "scope-all") {
                    TvFilterChip(
                        label = stringResource(R.string.search_scope_all),
                        selected = state.scope == SearchScope.All,
                        onClick = { dispatch(AppEvent.SearchScopeChange(SearchScope.All)) },
                    )
                }
                items(items = libraries, key = { it.id }) { library ->
                    val scope = SearchScope.Library(library.id, library.name)
                    TvFilterChip(
                        label = library.name,
                        selected = state.scope is SearchScope.Library && state.scope.libraryId == library.id,
                        onClick = { dispatch(AppEvent.SearchScopeChange(scope)) },
                    )
                }
            }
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
                            .weight(1f)
                            .focusRestorer(),
                        contentPadding = PaddingValues(
                            start = 44.dp,
                            end = 44.dp,
                            top = 10.dp,
                            bottom = 64.dp,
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

            state.hasSearched && state.query.isNotBlank() -> {
                val emptyText = when (val scope = state.scope) {
                    SearchScope.All -> stringResource(R.string.search_no_results_all, state.query.trim())
                    is SearchScope.Library -> stringResource(
                        R.string.search_no_results_library,
                        state.query.trim(),
                        scope.name,
                    )
                }
                Column(
                    modifier = Modifier.padding(horizontal = 44.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = emptyText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.mutedText,
                    )
                    if (state.scope is SearchScope.Library) {
                        TvActionButton(
                            label = stringResource(R.string.search_all_libraries),
                            onClick = { dispatch(AppEvent.SearchScopeChange(SearchScope.All)) },
                        )
                    }
                }
            }

            else -> {
                val prompt = when (val scope = state.scope) {
                    SearchScope.All -> stringResource(R.string.search_prompt_all)
                    is SearchScope.Library -> stringResource(R.string.search_prompt_library, scope.name)
                }
                Text(
                    text = prompt,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.mutedText,
                    modifier = Modifier.padding(horizontal = 44.dp),
                )
            }
        }
    }
}
