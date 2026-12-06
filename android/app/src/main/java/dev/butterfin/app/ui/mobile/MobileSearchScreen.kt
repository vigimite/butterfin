package dev.butterfin.app.ui.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.SearchScope
import dev.butterfin.app.state.SearchState
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.butterfinAmbientBackground
import dev.butterfin.app.ui.shared.requestFocusSafely
import uniffi.butterfin_core.LibrarySummary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileSearchScreen(
    search: SearchState,
    libraries: List<LibrarySummary>,
    isOpeningPlayback: Boolean,
    transientError: String?,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val inputFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        inputFocus.requestFocusSafely()
    }

    val placeholder = when (val scope = search.scope) {
        SearchScope.All -> stringResource(R.string.search_placeholder_all)
        is SearchScope.Library -> stringResource(R.string.search_trigger_library, scope.name)
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .butterfinAmbientBackground(colors),
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                ),
                navigationIcon = {
                    IconButton(onClick = { dispatch(AppEvent.NavigateBack) }) {
                        Icon(
                            imageVector = ButterfinIcons.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.search_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            OutlinedTextField(
                value = search.query,
                onValueChange = { dispatch(AppEvent.SearchQueryChange(it)) },
                placeholder = { Text(placeholder) },
                leadingIcon = {
                    Icon(
                        imageVector = ButterfinIcons.Search,
                        contentDescription = null,
                    )
                },
                trailingIcon = if (search.query.isNotEmpty()) {
                    {
                        TextButton(onClick = { dispatch(AppEvent.SearchQueryChange("")) }) {
                            Text(stringResource(R.string.action_clear))
                        }
                    }
                } else {
                    null
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { dispatch(AppEvent.SubmitSearch(search.query)) },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .focusRequester(inputFocus),
            )

            if (libraries.size > 1) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "scope-all") {
                        FilterChip(
                            selected = search.scope == SearchScope.All,
                            onClick = { dispatch(AppEvent.SearchScopeChange(SearchScope.All)) },
                            label = { Text(stringResource(R.string.search_scope_all)) },
                        )
                    }
                    items(items = libraries, key = { it.id }) { library ->
                        val scope = SearchScope.Library(library.id, library.name)
                        FilterChip(
                            selected = search.scope is SearchScope.Library && search.scope.libraryId == library.id,
                            onClick = { dispatch(AppEvent.SearchScopeChange(scope)) },
                            label = { Text(library.name) },
                        )
                    }
                }
            }

            if (search.isSearching || isOpeningPlayback) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.accent,
                    trackColor = colors.railSurface,
                )
            }

            if (transientError != null) {
                Text(
                    text = transientError,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when {
                    search.error != null -> {
                        Text(
                            text = search.error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp),
                        )
                    }

                    search.isSearching && search.results.isEmpty() -> {
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center),
                            color = colors.accent,
                        )
                    }

                    search.results.isNotEmpty() -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 8.dp,
                                bottom = 24.dp,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            items(
                                items = search.results,
                                key = { it.id },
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

                    search.hasSearched && search.query.isNotBlank() -> {
                        val emptyText = when (val scope = search.scope) {
                            SearchScope.All -> stringResource(
                                R.string.search_no_results_all,
                                search.query.trim(),
                            )
                            is SearchScope.Library -> stringResource(
                                R.string.search_no_results_library,
                                search.query.trim(),
                                scope.name,
                            )
                        }
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = emptyText,
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.mutedText,
                                textAlign = TextAlign.Center,
                            )
                            if (search.scope is SearchScope.Library) {
                                FilledTonalButton(
                                    onClick = { dispatch(AppEvent.SearchScopeChange(SearchScope.All)) },
                                ) {
                                    Text(stringResource(R.string.search_all_libraries))
                                }
                            }
                        }
                    }

                    else -> {
                        val prompt = when (val scope = search.scope) {
                            SearchScope.All -> stringResource(R.string.search_prompt_all)
                            is SearchScope.Library -> stringResource(
                                R.string.search_prompt_library,
                                scope.name,
                            )
                        }
                        Text(
                            text = prompt,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.mutedText,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp),
                        )
                    }
                }
            }
        }
    }
}
