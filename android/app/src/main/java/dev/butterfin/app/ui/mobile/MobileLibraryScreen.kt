package dev.butterfin.app.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import uniffi.butterfin_core.LibraryKind
import uniffi.butterfin_core.LibrarySortBy
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.SortOrder
import uniffi.butterfin_core.WatchStatusFilter
import kotlin.math.abs

internal const val MOBILE_LIBRARY_FILTER_ROW_TEST_TAG = "mobile-library-filter-row"
internal const val MOBILE_LIBRARY_PULL_REFRESH_TEST_TAG = "mobile-library-pull-refresh"
internal const val MOBILE_LIBRARY_ALPHABET_BUBBLE_TEST_TAG = "mobile-library-alphabet-bubble"
internal const val MOBILE_LIBRARY_DOWNLOADED_CHIP_TEST_TAG = "mobile-library-downloaded-chip"
private val ALPHABET_RAIL_WIDTH = 28.dp
private val ALPHABET_RAIL_VERTICAL_PADDING = 4.dp
private val ALPHABET_MIN_SLOT_HEIGHT = 12.dp
private val ALPHABET_COMPACT_TEXT_THRESHOLD = 16.dp
private val ALPHABET_SCROLLABLE_SLOT_HEIGHT = 20.dp
private val ALPHABET_BUBBLE_SIZE = 72.dp
private val ALPHABET_LETTER_SHAPE = RoundedCornerShape(6.dp)
private val ALPHABET_BASE_TEXT_STYLE = TextStyle(fontSize = 11.sp, lineHeight = 12.sp)
private val ALPHABET_COMPACT_TEXT_STYLE = TextStyle(fontSize = 10.sp, lineHeight = 11.sp)

private enum class MobileLibrarySheet {
    Sort,
    Filter,
}

@Stable
private class AlphabetScrubState {
    var letter by mutableStateOf<String?>(null)
        private set

    fun update(letter: String) {
        this.letter = letter
    }

    fun clear() {
        letter = null
    }
}

internal fun alphabetLetterIndexForOffset(
    yPx: Float,
    heightPx: Int,
    letterCount: Int = LibraryAlphabet.size,
): Int {
    if (heightPx <= 0 || letterCount <= 0) return 0
    val fraction = (yPx / heightPx.toFloat()).coerceIn(0f, 1f)
    return (fraction * letterCount).toInt().coerceIn(0, letterCount - 1)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileLibraryScreen(
    library: LibraryState,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val gridState = rememberLazyGridState()
    val pullState = rememberPullToRefreshState()
    val scrubState = remember(library.libraryId) { AlphabetScrubState() }
    var activeSheet by remember(library.libraryId) { mutableStateOf<MobileLibrarySheet?>(null) }

    LaunchedEffect(
        library.libraryId,
        library.sortBy,
        library.sortOrder,
        library.filters,
        library.downloadedOnly,
    ) {
        gridState.scrollToItem(0)
    }

    LibraryPaginationEffect(
        gridState = gridState,
        itemCount = library.items.size,
        hasMore = library.nextStartIndex != null,
        isLoading = library.isLoading || library.isRefreshing,
        isLoadingMore = library.isLoadingMore,
        onLoadMore = { dispatch(AppEvent.LibraryLoadMore) },
    )

    val activePills =
        if (library.downloadedOnly) {
            emptyList()
        } else {
            buildActiveFilterPills(
                filters = library.filters,
                onUpdateFilters = { nextFilters ->
                    dispatch(AppEvent.LibraryUpdateQuery(library.sortBy, library.sortOrder, nextFilters))
                },
                includeUnwatched = false,
                includeFavorites = false,
            )
        }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LazyRow(
            modifier = Modifier.fillMaxWidth().testTag(MOBILE_LIBRARY_FILTER_ROW_TEST_TAG),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!library.downloadedOnly) {
                item(key = "sort-trigger", contentType = "control-chip") {
                    val sortActive =
                        library.sortBy != LibrarySortBy.TITLE || library.sortOrder != SortOrder.ASCENDING
                    FilterChip(
                        selected = sortActive,
                        onClick = { activeSheet = MobileLibrarySheet.Sort },
                        leadingIcon = { Icon(ButterfinIcons.Sort, null, Modifier.size(18.dp)) },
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
                        leadingIcon = { Icon(ButterfinIcons.Filter, null, Modifier.size(18.dp)) },
                        label = { Text(filterLabel) },
                    )
                }
                item(key = "quick-unwatched", contentType = "quick-chip") {
                    val isUnwatched = library.filters.watchStatus == WatchStatusFilter.UNWATCHED
                    FilterChip(
                        selected = isUnwatched,
                        onClick = {
                            val nextStatus = if (isUnwatched) WatchStatusFilter.ALL else WatchStatusFilter.UNWATCHED
                            dispatch(
                                AppEvent.LibraryUpdateQuery(
                                    sortBy = library.sortBy,
                                    sortOrder = library.sortOrder,
                                    filters = library.filters.copy(watchStatus = nextStatus),
                                ),
                            )
                        },
                        leadingIcon =
                            if (isUnwatched) {
                                { Icon(ButterfinIcons.Check, null, Modifier.size(18.dp)) }
                            } else {
                                null
                            },
                        label = { Text(stringResource(R.string.library_filter_status_unwatched)) },
                    )
                }
                item(key = "quick-favorites", contentType = "quick-chip") {
                    val isFavorites = library.filters.favoritesOnly
                    FilterChip(
                        selected = isFavorites,
                        onClick = {
                            dispatch(
                                AppEvent.LibraryUpdateQuery(
                                    sortBy = library.sortBy,
                                    sortOrder = library.sortOrder,
                                    filters = library.filters.copy(favoritesOnly = !isFavorites),
                                ),
                            )
                        },
                        leadingIcon =
                            if (isFavorites) {
                                { Icon(ButterfinIcons.Check, null, Modifier.size(18.dp)) }
                            } else {
                                null
                            },
                        label = { Text(stringResource(R.string.library_filter_section_favorites)) },
                    )
                }
            }
            if (library.kind != LibraryKind.COLLECTIONS) {
                item(key = "quick-downloaded", contentType = "quick-chip") {
                    val isDownloaded = library.downloadedOnly
                    FilterChip(
                        selected = isDownloaded,
                        onClick = { dispatch(AppEvent.LibraryToggleDownloadedOnly) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (isDownloaded) ButterfinIcons.Check else ButterfinIcons.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        label = { Text(stringResource(R.string.downloads_section_downloaded)) },
                        modifier = Modifier.testTag(MOBILE_LIBRARY_DOWNLOADED_CHIP_TEST_TAG),
                    )
                }
            }
            if (!library.downloadedOnly) {
                items(items = activePills, key = { it.key }, contentType = { "active-pill" }) { pill ->
                    FilterChip(
                        selected = true,
                        onClick = pill.onRemove,
                        label = { Text(stringResource(R.string.library_active_filter_pill, pill.label)) },
                    )
                }
            }
            if (library.activeFilterCount > 0 || library.downloadedOnly) {
                item(key = "clear-all-filters", contentType = "clear-pill") {
                    FilterChip(
                        selected = false,
                        onClick = { dispatch(AppEvent.LibraryResetFilters) },
                        label = { Text(stringResource(R.string.action_clear)) },
                    )
                }
            }
        }

        val error = library.error
        if (error != null && library.items.isNotEmpty()) {
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                PullToRefreshBox(
                    isRefreshing = library.isRefreshing,
                    onRefresh = { dispatch(AppEvent.RefreshLibrary) },
                    state = pullState,
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .testTag(MOBILE_LIBRARY_PULL_REFRESH_TEST_TAG),
                    indicator = {
                        PullToRefreshDefaults.Indicator(
                            state = pullState,
                            isRefreshing = library.isRefreshing,
                            modifier = Modifier.align(Alignment.TopCenter),
                            containerColor = colors.railSurface,
                            color = colors.accent,
                        )
                    },
                ) {
                    when {
                        library.isLoading && library.items.isEmpty() -> {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(color = colors.accent)
                            }
                        }

                        error != null && library.items.isEmpty() -> {
                            Column(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .padding(horizontal = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                            ) {
                                Text(
                                    text = error,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center,
                                )
                                OutlinedButton(onClick = { dispatch(AppEvent.RefreshLibrary) }) {
                                    Text(stringResource(R.string.action_retry))
                                }
                            }
                        }

                        library.items.isEmpty() -> {
                            Column(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .padding(horizontal = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                            ) {
                                val startsWith = library.filters.startsWith
                                val emptyMessage =
                                    when {
                                        library.downloadedOnly -> {
                                            stringResource(R.string.library_empty_downloaded)
                                        }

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
                                    textAlign = TextAlign.Center,
                                )
                                if (library.activeFilterCount > 0 || library.downloadedOnly) {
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
                                modifier = Modifier.fillMaxSize(),
                                contentPadding =
                                    PaddingValues(
                                        start = 16.dp,
                                        end = if (library.downloadedOnly) 16.dp else 4.dp,
                                        top = 8.dp,
                                        bottom = 24.dp,
                                    ),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                items(
                                    items = library.items,
                                    key = { it.id },
                                    contentType = { "poster-card" },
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

                if (!library.downloadedOnly) {
                    MobileAlphabetJumpRail(
                        activeLetter = library.filters.startsWith,
                        scrubState = scrubState,
                        onSelectLetter = { letter -> dispatch(AppEvent.LibraryJumpLetter(letter)) },
                        modifier = Modifier.width(ALPHABET_RAIL_WIDTH).fillMaxHeight(),
                    )
                }
            }

            if (!library.downloadedOnly) {
                MobileAlphabetPreviewBubble(
                    scrubState = scrubState,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
    }

    when (if (library.downloadedOnly) null else activeSheet) {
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
private fun MobileAlphabetJumpRail(
    activeLetter: String?,
    scrubState: AlphabetScrubState,
    onSelectLetter: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val currentActiveLetter = rememberUpdatedState(activeLetter)
    val currentOnSelectLetter = rememberUpdatedState(onSelectLetter)
    val railDescription = stringResource(R.string.library_alphabet_rail_desc)
    val density = LocalDensity.current
    val fontScale = density.fontScale.coerceAtLeast(1f)
    val fitAllMinHeight = ALPHABET_MIN_SLOT_HEIGHT * fontScale * LibraryAlphabet.size
    val scrollableSlotHeight = ALPHABET_SCROLLABLE_SLOT_HEIGHT * fontScale
    val compactTextThreshold = ALPHABET_COMPACT_TEXT_THRESHOLD * fontScale
    val activeHighlightColor = remember(colors.accent) { colors.accent.copy(alpha = 0.22f) }

    BoxWithConstraints(
        modifier = modifier.padding(vertical = ALPHABET_RAIL_VERTICAL_PADDING),
        contentAlignment = Alignment.Center,
    ) {
        val fitsAllLetters = maxHeight >= fitAllMinHeight
        val slotHeight = maxHeight / LibraryAlphabet.size
        val baseStyle =
            if (fitsAllLetters && slotHeight < compactTextThreshold) {
                ALPHABET_COMPACT_TEXT_STYLE
            } else {
                ALPHABET_BASE_TEXT_STYLE
            }
        val activeTextStyle =
            remember(colors.accent, baseStyle) {
                baseStyle.copy(color = colors.accent, fontWeight = FontWeight.Bold)
            }
        val inactiveTextStyle =
            remember(colors.mutedText, baseStyle) {
                baseStyle.copy(color = colors.mutedText, fontWeight = FontWeight.Medium)
            }

        if (fitsAllLetters) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .semantics { contentDescription = railDescription }
                        .pointerInput(scrubState) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (size.height <= 0) return@awaitEachGesture
                                down.consume()
                                val startY = down.position.y
                                val touchSlop = viewConfiguration.touchSlop
                                var targetLetter =
                                    LibraryAlphabet[alphabetLetterIndexForOffset(startY, size.height)]
                                var hasDragged = false
                                scrubState.update(targetLetter)
                                var pointerId = down.id
                                var completedNormally = false
                                try {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change =
                                            event.changes.firstOrNull { it.id == pointerId }
                                                ?: event.changes.firstOrNull()
                                                ?: break
                                        pointerId = change.id
                                        if (!change.pressed) {
                                            if (!change.isConsumed) {
                                                change.consume()
                                                completedNormally = true
                                            }
                                            break
                                        }
                                        val y = change.position.y
                                        val nextLetter =
                                            LibraryAlphabet[alphabetLetterIndexForOffset(y, size.height)]
                                        if (nextLetter != targetLetter || abs(y - startY) > touchSlop) {
                                            hasDragged = true
                                        }
                                        targetLetter = nextLetter
                                        scrubState.update(targetLetter)
                                        change.consume()
                                    }
                                } finally {
                                    scrubState.clear()
                                }
                                if (completedNormally) {
                                    val active = currentActiveLetter.value
                                    if (!hasDragged || targetLetter != active) {
                                        currentOnSelectLetter.value(targetLetter)
                                    }
                                }
                            }
                        },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                for (letter in LibraryAlphabet) {
                    MobileAlphabetLetterSlot(
                        letter = letter,
                        isSelected = activeLetter == letter,
                        scrubState = scrubState,
                        activeTextStyle = activeTextStyle,
                        inactiveTextStyle = inactiveTextStyle,
                        activeHighlightColor = activeHighlightColor,
                        useClickable = false,
                        onSelectLetter = onSelectLetter,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        } else {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .semantics { contentDescription = railDescription },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                for (letter in LibraryAlphabet) {
                    MobileAlphabetLetterSlot(
                        letter = letter,
                        isSelected = activeLetter == letter,
                        scrubState = null,
                        activeTextStyle = activeTextStyle,
                        inactiveTextStyle = inactiveTextStyle,
                        activeHighlightColor = activeHighlightColor,
                        useClickable = true,
                        onSelectLetter = onSelectLetter,
                        modifier = Modifier.height(scrollableSlotHeight),
                    )
                }
            }
        }
    }
}

@Composable
private fun MobileAlphabetLetterSlot(
    letter: String,
    isSelected: Boolean,
    scrubState: AlphabetScrubState?,
    activeTextStyle: TextStyle,
    inactiveTextStyle: TextStyle,
    activeHighlightColor: Color,
    useClickable: Boolean,
    onSelectLetter: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isHighlighted =
        if (scrubState != null) {
            (scrubState.letter ?: if (isSelected) letter else null) == letter
        } else {
            isSelected
        }
    val actionLabel =
        stringResource(
            if (isSelected) {
                R.string.library_alphabet_clear_letter
            } else {
                R.string.library_alphabet_jump_to_letter
            },
            letter,
        )
    val interactionModifier =
        if (useClickable) {
            Modifier
                .clickable(
                    onClickLabel = actionLabel,
                    onClick = { onSelectLetter(letter) },
                ).semantics {
                    selected = isSelected
                }
        } else {
            Modifier.semantics(mergeDescendants = true) {
                selected = isSelected
                onClick(label = actionLabel) {
                    onSelectLetter(letter)
                    true
                }
            }
        }

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp)
                .clip(ALPHABET_LETTER_SHAPE)
                .background(if (isHighlighted) activeHighlightColor else Color.Transparent)
                .then(interactionModifier),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = letter,
            style = if (isHighlighted) activeTextStyle else inactiveTextStyle,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun MobileAlphabetPreviewBubble(
    scrubState: AlphabetScrubState,
    modifier: Modifier = Modifier,
) {
    val letter = scrubState.letter ?: return
    val colors = ButterfinTheme.colors
    val density = LocalDensity.current
    val bubbleDescription = stringResource(R.string.library_alphabet_jump_to_letter, letter)
    val letterStyle =
        remember(density) {
            TextStyle(
                fontSize = with(density) { 34.dp.toSp() },
                lineHeight = with(density) { 42.dp.toSp() },
                fontWeight = FontWeight.Bold,
            )
        }

    Box(
        modifier =
            modifier
                .size(ALPHABET_BUBBLE_SIZE)
                .clip(CircleShape)
                .background(colors.railSurface.copy(alpha = 0.94f))
                .border(1.5.dp, colors.accent, CircleShape)
                .testTag(MOBILE_LIBRARY_ALPHABET_BUBBLE_TEST_TAG)
                .semantics { contentDescription = bubbleDescription },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = letter,
            color = colors.accent,
            style = letterStyle,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.fillMaxWidth(),
        )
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
        contentColor = MaterialTheme.colorScheme.onBackground,
        contentWindowInsets = mobileScaffoldWindowInsets(),
        topBar = {
            TopAppBar(
                windowInsets = mobileTopAppBarWindowInsets(),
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
                                contentType = { "poster-card" },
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
