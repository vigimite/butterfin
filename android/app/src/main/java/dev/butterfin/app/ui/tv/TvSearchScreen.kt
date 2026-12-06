package dev.butterfin.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.SearchState
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.butterfinAmbientBackground
import dev.butterfin.app.ui.shared.requestFocusSafely
import dev.butterfin.app.ui.shared.searchScopeLabel
import dev.butterfin.app.ui.shared.searchScopePlaceholder
import uniffi.butterfin_core.SearchScope
import android.view.KeyEvent as AndroidKeyEvent

@Composable
internal fun TvSearchScreen(
    state: SearchState,
    dispatch: (AppEvent) -> Unit,
    selectedItemId: String? = null,
) {
    val colors = ButterfinTheme.colors
    val inputFocus = remember { FocusRequester() }
    val selectedScopeFocus = remember { FocusRequester() }
    val firstResultFocus = remember { FocusRequester() }
    var pendingPersonFocus by remember(state.personId) { mutableStateOf(state.personId != null) }

    LaunchedEffect(Unit) {
        if (state.personId == null) {
            inputFocus.requestFocusSafely()
        }
    }

    LaunchedEffect(
        state.personId,
        state.isSearching,
        state.results.firstOrNull()?.id,
        state.error,
    ) {
        if (!pendingPersonFocus || state.personId == null) return@LaunchedEffect
        val target =
            when {
                state.error != null -> selectedScopeFocus
                state.results.isNotEmpty() -> firstResultFocus
                !state.isSearching -> selectedScopeFocus
                else -> return@LaunchedEffect
            }
        if (target === firstResultFocus) {
            withFrameNanos {}
        }
        if (!target.requestFocusSafely()) {
            withFrameNanos {}
            target.requestFocusSafely()
        }
        pendingPersonFocus = false
    }

    val placeholder = searchScopePlaceholder(state.scope)

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .butterfinAmbientBackground(colors)
                .padding(top = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 44.dp)
                    .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TvSearchInput(
                query = state.query,
                placeholder = placeholder,
                onQueryChange = { dispatch(AppEvent.SearchQueryChange(it)) },
                onSearch = { dispatch(AppEvent.SubmitSearch(state.query)) },
                focusRequester = inputFocus,
                downFocus = selectedScopeFocus,
                modifier = Modifier.width(460.dp),
            )
            TvActionButton(
                label =
                    stringResource(
                        if (state.isSearching) R.string.search_submitting else R.string.search_submit,
                    ),
                onClick = { dispatch(AppEvent.SubmitSearch(state.query)) },
                enabled = !state.isSearching,
                modifier =
                    Modifier.focusProperties {
                        up = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                        down = selectedScopeFocus
                    },
            )
        }

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 44.dp)
                    .focusRestorer(selectedScopeFocus)
                    .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (scope in SearchScope.entries) {
                TvFilterChip(
                    label = searchScopeLabel(scope),
                    selected = state.scope == scope,
                    onClick = { dispatch(AppEvent.SearchScopeChange(scope)) },
                    modifier =
                        if (state.scope == scope) {
                            Modifier.focusRequester(selectedScopeFocus)
                        } else {
                            Modifier
                        },
                )
            }
        }

        when {
            state.error != null -> {
                Text(
                    text = state.error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier =
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(horizontal = 44.dp),
                )
            }

            state.isSearching && state.results.isEmpty() -> {
                Box(
                    modifier =
                        Modifier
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
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .focusRestorer(firstResultFocus),
                        contentPadding =
                            PaddingValues(
                                start = 44.dp,
                                end = 44.dp,
                                top = 10.dp,
                                bottom = 64.dp,
                            ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        itemsIndexed(
                            items = state.results,
                            key = { _, card -> card.id },
                            contentType = { _, card -> card.aspect },
                        ) { index, card ->
                            TvMediaCard(
                                card = card,
                                highlighted = selectedItemId == card.id,
                                onClick = { dispatch(AppEvent.CardClick(card)) },
                                onLongClick = { anchor -> dispatch(AppEvent.CardLongPress(card, anchor)) },
                                forcePoster = true,
                                focusRequester = if (index == 0) firstResultFocus else null,
                            )
                        }
                    }
                }
            }

            state.hasSearched && state.query.isNotBlank() -> {
                val emptyText =
                    when (state.scope) {
                        SearchScope.ALL -> {
                            stringResource(R.string.search_no_results_all, state.query.trim())
                        }

                        SearchScope.MOVIES,
                        SearchScope.SHOWS,
                        SearchScope.EPISODES,
                        -> {
                            stringResource(
                                R.string.search_no_results_scope,
                                state.query.trim(),
                                searchScopeLabel(state.scope),
                            )
                        }
                    }
                Column(
                    modifier =
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(horizontal = 44.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = emptyText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.mutedText,
                    )
                    if (state.scope != SearchScope.ALL) {
                        TvActionButton(
                            label = stringResource(R.string.search_all),
                            onClick = { dispatch(AppEvent.SearchScopeChange(SearchScope.ALL)) },
                        )
                    }
                }
            }

            else -> {
                val prompt =
                    when (state.scope) {
                        SearchScope.ALL -> {
                            stringResource(R.string.search_prompt_all)
                        }

                        SearchScope.MOVIES,
                        SearchScope.SHOWS,
                        SearchScope.EPISODES,
                        -> {
                            stringResource(
                                R.string.search_prompt_scope,
                                searchScopeLabel(state.scope),
                            )
                        }
                    }
                Text(
                    text = prompt,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.mutedText,
                    modifier =
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(horizontal = 44.dp, vertical = 24.dp),
                )
            }
        }
    }
}

@Composable
private fun TvSearchInput(
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    focusRequester: FocusRequester,
    downFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val shape = RoundedCornerShape(999.dp)
    var isFocused by remember { mutableStateOf(false) }

    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.labelLarge.copy(color = Color.White),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier =
            modifier
                .height(40.dp)
                .focusRequester(focusRequester)
                .focusProperties {
                    left = FocusRequester.Cancel
                    up = FocusRequester.Cancel
                    down = downFocus
                }.onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.type == KeyEventType.KeyDown &&
                        keyEvent.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN
                    ) {
                        downFocus.requestFocusSafely()
                    } else {
                        false
                    }
                }.onFocusChanged { isFocused = it.isFocused },
        decorationBox = { innerTextField ->
            Row(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .clip(shape)
                        .background(
                            if (isFocused) {
                                colors.cardPlaceholder
                            } else {
                                colors.railSurface.copy(alpha = 0.86f)
                            },
                        ).border(
                            width = if (isFocused) 2.dp else 1.dp,
                            color = if (isFocused) colors.accent else colors.subtleBorder.copy(alpha = 0.85f),
                            shape = shape,
                        ).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = ButterfinIcons.Search,
                    contentDescription = null,
                    tint = if (isFocused) Color.White else colors.mutedText,
                    modifier = Modifier.size(18.dp),
                )
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
            }
        },
    )
}
