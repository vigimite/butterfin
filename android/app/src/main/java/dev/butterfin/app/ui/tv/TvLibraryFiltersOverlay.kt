package dev.butterfin.app.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceBorder
import androidx.tv.material3.ClickableSurfaceColors
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ClickableSurfaceGlow
import androidx.tv.material3.ClickableSurfaceScale
import androidx.tv.material3.ClickableSurfaceShape
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.SelectableSurfaceBorder
import androidx.tv.material3.SelectableSurfaceColors
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.SelectableSurfaceGlow
import androidx.tv.material3.SelectableSurfaceScale
import androidx.tv.material3.SelectableSurfaceShape
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.butterfin.app.R
import dev.butterfin.app.ui.shared.ButterfinColors
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.defaultSortOrder
import dev.butterfin.app.ui.shared.librarySortLabel
import dev.butterfin.app.ui.shared.requestFocusSafely
import dev.butterfin.app.ui.shared.sortOrderLabel
import dev.butterfin.app.ui.shared.toggleSelection
import dev.butterfin.app.ui.shared.watchStatusLabel
import uniffi.butterfin_core.LibraryFilterOptions
import uniffi.butterfin_core.LibraryFilters
import uniffi.butterfin_core.LibrarySortBy
import uniffi.butterfin_core.SortOrder
import uniffi.butterfin_core.WatchStatusFilter

private val OVERLAY_SHEET_SHAPE = RoundedCornerShape(14.dp)
private val OVERLAY_ROW_SHAPE = RoundedCornerShape(10.dp)
private val OVERLAY_CHIP_SHAPE = RoundedCornerShape(999.dp)
private val CHIP_FOCUSED_SELECTED_BORDER = Border(BorderStroke(2.dp, Color.White), shape = OVERLAY_CHIP_SHAPE)

private enum class TvFilterFacetSection {
    Genres,
    Years,
    OfficialRatings,
    Tags,
}

@Immutable
private data class TvOverlayRowStyle(
    val shape: SelectableSurfaceShape,
    val colors: SelectableSurfaceColors,
    val scale: SelectableSurfaceScale,
    val border: SelectableSurfaceBorder,
    val glow: SelectableSurfaceGlow,
)

@Immutable
private data class TvOverlayHeaderStyle(
    val shape: ClickableSurfaceShape,
    val defaultColors: ClickableSurfaceColors,
    val activeColors: ClickableSurfaceColors,
    val scale: ClickableSurfaceScale,
    val border: ClickableSurfaceBorder,
    val glow: ClickableSurfaceGlow,
)

@Composable
private fun rememberTvOverlayRowStyle(colors: ButterfinColors): TvOverlayRowStyle {
    val focusedRowBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = OVERLAY_ROW_SHAPE)
        }
    val shape = SelectableSurfaceDefaults.shape(shape = OVERLAY_ROW_SHAPE)
    val surfaceColors =
        SelectableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = colors.cardPlaceholder,
            focusedContentColor = Color.White,
            selectedContainerColor = colors.accent.copy(alpha = 0.16f),
            selectedContentColor = colors.accent,
            focusedSelectedContainerColor = colors.cardPlaceholder,
            focusedSelectedContentColor = Color.White,
        )
    val scale =
        SelectableSurfaceDefaults.scale(
            focusedScale = 1.01f,
            focusedSelectedScale = 1.01f,
        )
    val border =
        SelectableSurfaceDefaults.border(
            focusedBorder = focusedRowBorder,
            focusedSelectedBorder = focusedRowBorder,
        )
    val glow = SelectableSurfaceDefaults.glow()
    return remember(shape, surfaceColors, scale, border, glow) {
        TvOverlayRowStyle(
            shape = shape,
            colors = surfaceColors,
            scale = scale,
            border = border,
            glow = glow,
        )
    }
}

@Composable
private fun rememberTvOverlayHeaderStyle(colors: ButterfinColors): TvOverlayHeaderStyle {
    val focusedRowBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = OVERLAY_ROW_SHAPE)
        }
    val shape = ClickableSurfaceDefaults.shape(shape = OVERLAY_ROW_SHAPE)
    val defaultColors =
        ClickableSurfaceDefaults.colors(
            containerColor = colors.background.copy(alpha = 0.5f),
            contentColor = Color.White,
            focusedContainerColor = colors.cardPlaceholder,
            focusedContentColor = Color.White,
        )
    val activeColors =
        ClickableSurfaceDefaults.colors(
            containerColor = colors.background.copy(alpha = 0.5f),
            contentColor = colors.accent,
            focusedContainerColor = colors.cardPlaceholder,
            focusedContentColor = Color.White,
        )
    val scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f)
    val border = ClickableSurfaceDefaults.border(focusedBorder = focusedRowBorder)
    val glow = ClickableSurfaceDefaults.glow()
    return remember(shape, defaultColors, activeColors, scale, border, glow) {
        TvOverlayHeaderStyle(
            shape = shape,
            defaultColors = defaultColors,
            activeColors = activeColors,
            scale = scale,
            border = border,
            glow = glow,
        )
    }
}

@Composable
internal fun TvLibrarySortOverlay(
    sortBy: LibrarySortBy,
    sortOrder: SortOrder,
    onSelect: (LibrarySortBy, SortOrder) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    sheetFocus: FocusRequester = remember { FocusRequester() },
) {
    val colors = ButterfinTheme.colors
    val sortEntries = LibrarySortBy.entries
    val showDirection = sortBy != LibrarySortBy.RANDOM
    val activeIndex = sortEntries.indexOf(sortBy).coerceAtLeast(0)
    val activeSortFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val rowStyle = rememberTvOverlayRowStyle(colors)

    LaunchedEffect(Unit) {
        listState.scrollToItem(activeIndex)
        withFrameNanos {}
        activeSortFocus.requestFocusSafely()
    }

    TvSideSheetOverlay(
        title = stringResource(R.string.library_sort_sheet_title),
        width = 380.dp,
        sheetFocus = sheetFocus,
        onDismiss = onDismiss,
        modifier = modifier,
    ) {
        if (showDirection) {
            TvTwoColumnPillRow(
                leftLabel = sortOrderLabel(SortOrder.ASCENDING),
                leftSelected = sortOrder == SortOrder.ASCENDING,
                onLeftClick = { onSelect(sortBy, SortOrder.ASCENDING) },
                rightLabel = sortOrderLabel(SortOrder.DESCENDING),
                rightSelected = sortOrder == SortOrder.DESCENDING,
                onRightClick = { onSelect(sortBy, SortOrder.DESCENDING) },
                colors = colors,
                trapTop = true,
            )
        }

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(
                items = sortEntries,
                key = { _, option -> option.name },
                contentType = { _, _ -> "sort-row" },
            ) { index, option ->
                val isFirst = index == 0
                val isLast = index == sortEntries.lastIndex
                TvOverlaySelectableRow(
                    label = librarySortLabel(option),
                    selected = option == sortBy,
                    accentColor = colors.accent,
                    rowStyle = rowStyle,
                    onClick = {
                        val nextOrder = if (option == sortBy) sortOrder else defaultSortOrder(option)
                        onSelect(option, nextOrder)
                    },
                    modifier =
                        Modifier
                            .then(
                                if (index == activeIndex) {
                                    Modifier.focusRequester(activeSortFocus)
                                } else {
                                    Modifier
                                },
                            ).focusProperties {
                                left = FocusRequester.Cancel
                                right = FocusRequester.Cancel
                                if (isFirst && !showDirection) up = FocusRequester.Cancel
                                if (isLast) down = FocusRequester.Cancel
                            },
                )
            }
        }
    }
}

@Composable
internal fun TvLibraryFilterOverlay(
    filters: LibraryFilters,
    filterOptions: LibraryFilterOptions?,
    isLoadingFilterOptions: Boolean,
    onApply: (LibraryFilters) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    sheetFocus: FocusRequester = remember { FocusRequester() },
) {
    val colors = ButterfinTheme.colors
    var draft by remember(filters) { mutableStateOf(filters) }
    var expandedSections by remember { mutableStateOf(emptySet<TvFilterFacetSection>()) }
    val statusAllFocus = remember { FocusRequester() }
    val resetFocus = remember { FocusRequester() }
    val applyFocus = remember { FocusRequester() }
    val rowStyle = rememberTvOverlayRowStyle(colors)
    val headerStyle = rememberTvOverlayHeaderStyle(colors)
    val selectedGenres = remember(draft.genres) { draft.genres.toSet() }
    val selectedYears = remember(draft.years) { draft.years.toSet() }
    val selectedRatings = remember(draft.officialRatings) { draft.officialRatings.toSet() }
    val selectedTags = remember(draft.tags) { draft.tags.toSet() }
    val horizontalTrap =
        remember {
            Modifier.focusProperties {
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
            }
        }
    val indentedHorizontalTrap =
        remember(horizontalTrap) {
            horizontalTrap.padding(start = 12.dp)
        }
    val headerModifier =
        remember(horizontalTrap) {
            horizontalTrap.padding(top = 2.dp)
        }
    val onToggleSection: (TvFilterFacetSection) -> Unit = { section ->
        expandedSections =
            if (section in expandedSections) {
                expandedSections - section
            } else {
                expandedSections + section
            }
    }

    LaunchedEffect(Unit) {
        withFrameNanos {}
        statusAllFocus.requestFocusSafely()
    }

    val statusTitle = stringResource(R.string.library_filter_section_status)
    val favoritesTitle = stringResource(R.string.library_filter_section_favorites)
    val favoritesOnlyLabel = stringResource(R.string.library_filter_favorites_only)
    val genresTitle = stringResource(R.string.library_filter_section_genres)
    val yearsTitle = stringResource(R.string.library_filter_section_years)
    val ratingsTitle = stringResource(R.string.library_filter_section_ratings)
    val tagsTitle = stringResource(R.string.library_filter_section_tags)
    val loadingOptionsLabel = stringResource(R.string.library_filter_loading_options)

    TvSideSheetOverlay(
        title = stringResource(R.string.library_filter_sheet_title),
        width = 420.dp,
        sheetFocus = sheetFocus,
        onDismiss = onDismiss,
        modifier = modifier,
        contentSpacing = 10.dp,
    ) {
        ProvideTvPivotScroll(parentFraction = 0.35f) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "header-status", contentType = "section-label") {
                    TvOverlaySectionLabel(text = statusTitle, colors = colors)
                }
                item(key = "status-row-top", contentType = "status-grid-row") {
                    TvTwoColumnPillRow(
                        leftLabel = watchStatusLabel(WatchStatusFilter.ALL),
                        leftSelected = draft.watchStatus == WatchStatusFilter.ALL,
                        onLeftClick = { draft = draft.copy(watchStatus = WatchStatusFilter.ALL) },
                        rightLabel = watchStatusLabel(WatchStatusFilter.UNWATCHED),
                        rightSelected = draft.watchStatus == WatchStatusFilter.UNWATCHED,
                        onRightClick = { draft = draft.copy(watchStatus = WatchStatusFilter.UNWATCHED) },
                        colors = colors,
                        trapTop = true,
                        leftFocus = statusAllFocus,
                    )
                }
                item(key = "status-row-bottom", contentType = "status-grid-row") {
                    TvTwoColumnPillRow(
                        leftLabel = watchStatusLabel(WatchStatusFilter.WATCHED),
                        leftSelected = draft.watchStatus == WatchStatusFilter.WATCHED,
                        onLeftClick = { draft = draft.copy(watchStatus = WatchStatusFilter.WATCHED) },
                        rightLabel = watchStatusLabel(WatchStatusFilter.RESUMABLE),
                        rightSelected = draft.watchStatus == WatchStatusFilter.RESUMABLE,
                        onRightClick = { draft = draft.copy(watchStatus = WatchStatusFilter.RESUMABLE) },
                        colors = colors,
                    )
                }

                item(key = "header-favorites", contentType = "section-label") {
                    TvOverlaySectionLabel(
                        text = favoritesTitle,
                        colors = colors,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                item(key = "favorites-only", contentType = "option-row") {
                    TvOverlaySelectableRow(
                        label = favoritesOnlyLabel,
                        selected = draft.favoritesOnly,
                        accentColor = colors.accent,
                        rowStyle = rowStyle,
                        onClick = { draft = draft.copy(favoritesOnly = !draft.favoritesOnly) },
                        modifier = horizontalTrap,
                    )
                }

                if (isLoadingFilterOptions && filterOptions == null) {
                    item(key = "loading-options", contentType = "status-text") {
                        Text(
                            text = loadingOptionsLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.mutedText,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                        )
                    }
                }

                if (filterOptions != null) {
                    tvExpandableFacetSection(
                        section = TvFilterFacetSection.Genres,
                        title = genresTitle,
                        options = filterOptions.genres,
                        selectedValues = selectedGenres,
                        expandedSections = expandedSections,
                        colors = colors,
                        headerStyle = headerStyle,
                        rowStyle = rowStyle,
                        headerModifier = headerModifier,
                        optionRowModifier = indentedHorizontalTrap,
                        onToggleSection = onToggleSection,
                        onToggleValue = { draft = draft.copy(genres = draft.genres.toggleSelection(it)) },
                    )
                    tvExpandableFacetSection(
                        section = TvFilterFacetSection.Years,
                        title = yearsTitle,
                        options = filterOptions.years,
                        selectedValues = selectedYears,
                        expandedSections = expandedSections,
                        colors = colors,
                        headerStyle = headerStyle,
                        rowStyle = rowStyle,
                        headerModifier = headerModifier,
                        optionRowModifier = indentedHorizontalTrap,
                        onToggleSection = onToggleSection,
                        onToggleValue = { draft = draft.copy(years = draft.years.toggleSelection(it)) },
                    )
                    tvExpandableFacetSection(
                        section = TvFilterFacetSection.OfficialRatings,
                        title = ratingsTitle,
                        options = filterOptions.officialRatings,
                        selectedValues = selectedRatings,
                        expandedSections = expandedSections,
                        colors = colors,
                        headerStyle = headerStyle,
                        rowStyle = rowStyle,
                        headerModifier = headerModifier,
                        optionRowModifier = indentedHorizontalTrap,
                        onToggleSection = onToggleSection,
                        onToggleValue = {
                            draft = draft.copy(officialRatings = draft.officialRatings.toggleSelection(it))
                        },
                    )
                    tvExpandableFacetSection(
                        section = TvFilterFacetSection.Tags,
                        title = tagsTitle,
                        options = filterOptions.tags,
                        selectedValues = selectedTags,
                        expandedSections = expandedSections,
                        colors = colors,
                        headerStyle = headerStyle,
                        rowStyle = rowStyle,
                        headerModifier = headerModifier,
                        optionRowModifier = indentedHorizontalTrap,
                        onToggleSection = onToggleSection,
                        onToggleValue = { draft = draft.copy(tags = draft.tags.toggleSelection(it)) },
                    )
                }
            }
        }

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.subtleBorder.copy(alpha = 0.45f)),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TvActionButton(
                label = stringResource(R.string.library_filter_reset),
                onClick = onReset,
                primary = false,
                modifier =
                    Modifier
                        .weight(1f)
                        .focusRequester(resetFocus)
                        .focusProperties {
                            left = FocusRequester.Cancel
                            right = applyFocus
                            down = FocusRequester.Cancel
                        },
            )
            TvActionButton(
                label = stringResource(R.string.library_filter_apply),
                onClick = { onApply(draft) },
                primary = true,
                modifier =
                    Modifier
                        .weight(1f)
                        .focusRequester(applyFocus)
                        .focusProperties {
                            left = resetFocus
                            right = FocusRequester.Cancel
                            down = FocusRequester.Cancel
                        },
            )
        }
    }
}

@Composable
private fun TvSideSheetOverlay(
    title: String,
    width: Dp,
    sheetFocus: FocusRequester,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    contentSpacing: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = ButterfinTheme.colors

    BackHandler(onBack = onDismiss)

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.56f))
                .padding(horizontal = 48.dp, vertical = 20.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .align(Alignment.CenterEnd)
                    .width(width)
                    .heightIn(max = 492.dp)
                    .clip(OVERLAY_SHEET_SHAPE)
                    .background(colors.railSurface.copy(alpha = 0.96f))
                    .border(1.dp, colors.subtleBorder.copy(alpha = 0.7f), OVERLAY_SHEET_SHAPE)
                    .focusRequester(sheetFocus)
                    .focusGroup()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(contentSpacing),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
            )
            content()
        }
    }
}

@Composable
private fun TvTwoColumnPillRow(
    leftLabel: String,
    leftSelected: Boolean,
    onLeftClick: () -> Unit,
    rightLabel: String,
    rightSelected: Boolean,
    onRightClick: () -> Unit,
    colors: ButterfinColors,
    trapTop: Boolean = false,
    leftFocus: FocusRequester = remember { FocusRequester() },
    rightFocus: FocusRequester = remember { FocusRequester() },
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TvOverlayPillButton(
            label = leftLabel,
            selected = leftSelected,
            colors = colors,
            onClick = onLeftClick,
            modifier =
                Modifier
                    .weight(1f)
                    .focusRequester(leftFocus)
                    .focusProperties {
                        left = FocusRequester.Cancel
                        right = rightFocus
                        if (trapTop) up = FocusRequester.Cancel
                    },
        )
        TvOverlayPillButton(
            label = rightLabel,
            selected = rightSelected,
            colors = colors,
            onClick = onRightClick,
            modifier =
                Modifier
                    .weight(1f)
                    .focusRequester(rightFocus)
                    .focusProperties {
                        left = leftFocus
                        right = FocusRequester.Cancel
                        if (trapTop) up = FocusRequester.Cancel
                    },
        )
    }
}

private fun <T> LazyListScope.tvExpandableFacetSection(
    section: TvFilterFacetSection,
    title: String,
    options: List<T>,
    selectedValues: Set<T>,
    expandedSections: Set<TvFilterFacetSection>,
    colors: ButterfinColors,
    headerStyle: TvOverlayHeaderStyle,
    rowStyle: TvOverlayRowStyle,
    headerModifier: Modifier,
    optionRowModifier: Modifier,
    onToggleSection: (TvFilterFacetSection) -> Unit,
    onToggleValue: (T) -> Unit,
) {
    if (options.isEmpty()) return
    val expanded = section in expandedSections
    val selectedCount = if (selectedValues.isEmpty()) 0 else options.count { it in selectedValues }
    item(
        key = "facet-${section.name}",
        contentType = "facet-header",
    ) {
        val headerLabel =
            if (selectedCount > 0) {
                stringResource(R.string.library_filter_section_count, title, selectedCount)
            } else {
                title
            }
        Surface(
            onClick = { onToggleSection(section) },
            shape = headerStyle.shape,
            colors = if (selectedCount > 0) headerStyle.activeColors else headerStyle.defaultColors,
            scale = headerStyle.scale,
            border = headerStyle.border,
            glow = headerStyle.glow,
            modifier = headerModifier.fillMaxWidth(),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = headerLabel,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = ButterfinIcons.ChevronRight,
                    contentDescription = null,
                    tint = if (selectedCount > 0) colors.accent else colors.mutedText,
                    modifier =
                        Modifier
                            .size(18.dp)
                            .graphicsLayer { rotationZ = if (expanded) 90f else 0f },
                )
            }
        }
    }

    if (expanded) {
        items(
            items = options,
            key = { value -> "${section.name}-$value" },
            contentType = { "facet-option" },
        ) { value ->
            TvOverlaySelectableRow(
                label = value.toString(),
                selected = value in selectedValues,
                accentColor = colors.accent,
                rowStyle = rowStyle,
                onClick = { onToggleValue(value) },
                modifier = optionRowModifier,
            )
        }
    }
}

@Composable
private fun TvOverlayPillButton(
    label: String,
    selected: Boolean,
    colors: ButterfinColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val defaultBorder =
        remember(colors.subtleBorder) {
            Border(BorderStroke(1.dp, colors.subtleBorder), shape = OVERLAY_CHIP_SHAPE)
        }
    val selectedBorder =
        remember(colors.accent) {
            Border(BorderStroke(1.dp, colors.accent), shape = OVERLAY_CHIP_SHAPE)
        }
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = OVERLAY_CHIP_SHAPE)
        }
    Surface(
        selected = selected,
        onClick = onClick,
        shape = SelectableSurfaceDefaults.shape(shape = OVERLAY_CHIP_SHAPE),
        colors =
            SelectableSurfaceDefaults.colors(
                containerColor = colors.background.copy(alpha = 0.65f),
                contentColor = colors.mutedText,
                focusedContainerColor = colors.cardPlaceholder,
                focusedContentColor = Color.White,
                selectedContainerColor = colors.accent.copy(alpha = 0.22f),
                selectedContentColor = colors.accent,
                focusedSelectedContainerColor = colors.accent,
                focusedSelectedContentColor = colors.onAccent,
            ),
        scale =
            SelectableSurfaceDefaults.scale(
                focusedScale = 1.02f,
                focusedSelectedScale = 1.02f,
            ),
        border =
            SelectableSurfaceDefaults.border(
                border = defaultBorder,
                selectedBorder = selectedBorder,
                focusedBorder = focusedBorder,
                focusedSelectedBorder = CHIP_FOCUSED_SELECTED_BORDER,
            ),
        glow = SelectableSurfaceDefaults.glow(),
        modifier = modifier,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TvOverlaySectionLabel(
    text: String,
    colors: ButterfinColors,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = colors.mutedText,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

@Composable
private fun TvOverlaySelectableRow(
    label: String,
    selected: Boolean,
    accentColor: Color,
    rowStyle: TvOverlayRowStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        selected = selected,
        onClick = onClick,
        shape = rowStyle.shape,
        colors = rowStyle.colors,
        scale = rowStyle.scale,
        border = rowStyle.border,
        glow = rowStyle.glow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
            )
            if (selected) {
                Icon(
                    imageVector = ButterfinIcons.Check,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
