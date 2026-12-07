package dev.butterfin.app.ui.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.ui.shared.ButterfinColors
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.defaultSortOrder
import dev.butterfin.app.ui.shared.librarySortLabel
import dev.butterfin.app.ui.shared.sortOrderLabel
import dev.butterfin.app.ui.shared.toggleSelection
import dev.butterfin.app.ui.shared.watchStatusLabel
import uniffi.butterfin_core.LibraryFilterOptions
import uniffi.butterfin_core.LibraryFilters
import uniffi.butterfin_core.LibrarySortBy
import uniffi.butterfin_core.SortOrder
import uniffi.butterfin_core.WatchStatusFilter

private val MOBILE_OPTION_ROW_SHAPE = RoundedCornerShape(10.dp)

private enum class MobileFilterFacetSection {
    Genres,
    Years,
    OfficialRatings,
    Tags,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileLibrarySortSheet(
    sortBy: LibrarySortBy,
    sortOrder: SortOrder,
    onSelect: (LibrarySortBy, SortOrder) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.railSurface,
        contentColor = Color.White,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.library_sort_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
            )

            if (sortBy != LibrarySortBy.RANDOM) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (order in SortOrder.entries) {
                        FilterChip(
                            selected = sortOrder == order,
                            onClick = { onSelect(sortBy, order) },
                            label = {
                                Text(
                                    text = sortOrderLabel(order),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (option in LibrarySortBy.entries) {
                    val selected = option == sortBy
                    Surface(
                        onClick = {
                            val nextOrder = if (option == sortBy) sortOrder else defaultSortOrder(option)
                            onSelect(option, nextOrder)
                        },
                        shape = MOBILE_OPTION_ROW_SHAPE,
                        color = if (selected) colors.accent.copy(alpha = 0.16f) else Color.Transparent,
                        contentColor = if (selected) colors.accent else Color.White,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = librarySortLabel(option),
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (selected) {
                                Icon(
                                    imageVector = ButterfinIcons.Check,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileLibraryFilterSheet(
    filters: LibraryFilters,
    filterOptions: LibraryFilterOptions?,
    isLoadingFilterOptions: Boolean,
    onApply: (LibraryFilters) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draft by remember(filters) { mutableStateOf(filters) }
    var expandedSections by remember { mutableStateOf(emptySet<MobileFilterFacetSection>()) }
    val selectedGenres = remember(draft.genres) { draft.genres.toSet() }
    val selectedYears = remember(draft.years) { draft.years.toSet() }
    val selectedRatings = remember(draft.officialRatings) { draft.officialRatings.toSet() }
    val selectedTags = remember(draft.tags) { draft.tags.toSet() }
    val onToggleSection: (MobileFilterFacetSection) -> Unit = { section ->
        expandedSections =
            if (section in expandedSections) {
                expandedSections - section
            } else {
                expandedSections + section
            }
    }
    val statusTitle = stringResource(R.string.library_filter_section_status)
    val favoritesTitle = stringResource(R.string.library_filter_section_favorites)
    val favoritesOnlyLabel = stringResource(R.string.library_filter_favorites_only)
    val loadingOptionsLabel = stringResource(R.string.library_filter_loading_options)
    val genresTitle = stringResource(R.string.library_filter_section_genres)
    val yearsTitle = stringResource(R.string.library_filter_section_years)
    val ratingsTitle = stringResource(R.string.library_filter_section_ratings)
    val tagsTitle = stringResource(R.string.library_filter_section_tags)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.railSurface,
        contentColor = Color.White,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.library_filter_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
            )

            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                contentPadding = PaddingValues(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "section-status", contentType = "status-section") {
                    MobileFilterSection(
                        title = statusTitle,
                        colors = colors,
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (status in WatchStatusFilter.entries) {
                                FilterChip(
                                    selected = draft.watchStatus == status,
                                    onClick = { draft = draft.copy(watchStatus = status) },
                                    label = { Text(watchStatusLabel(status)) },
                                )
                            }
                        }
                    }
                }

                item(key = "section-favorites", contentType = "favorites-section") {
                    MobileFilterSection(
                        title = favoritesTitle,
                        colors = colors,
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        FilterChip(
                            selected = draft.favoritesOnly,
                            onClick = { draft = draft.copy(favoritesOnly = !draft.favoritesOnly) },
                            label = { Text(favoritesOnlyLabel) },
                        )
                    }
                }

                if (isLoadingFilterOptions && filterOptions == null) {
                    item(key = "loading-options", contentType = "status-text") {
                        Text(
                            text = loadingOptionsLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.mutedText,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                }

                if (filterOptions != null) {
                    mobileExpandableFacetSection(
                        section = MobileFilterFacetSection.Genres,
                        title = genresTitle,
                        options = filterOptions.genres,
                        selectedValues = selectedGenres,
                        expandedSections = expandedSections,
                        colors = colors,
                        onToggleSection = onToggleSection,
                        onToggleValue = { genre ->
                            draft = draft.copy(genres = draft.genres.toggleSelection(genre))
                        },
                    )
                    mobileExpandableFacetSection(
                        section = MobileFilterFacetSection.Years,
                        title = yearsTitle,
                        options = filterOptions.years,
                        selectedValues = selectedYears,
                        expandedSections = expandedSections,
                        colors = colors,
                        onToggleSection = onToggleSection,
                        onToggleValue = { year ->
                            draft = draft.copy(years = draft.years.toggleSelection(year))
                        },
                    )
                    mobileExpandableFacetSection(
                        section = MobileFilterFacetSection.OfficialRatings,
                        title = ratingsTitle,
                        options = filterOptions.officialRatings,
                        selectedValues = selectedRatings,
                        expandedSections = expandedSections,
                        colors = colors,
                        onToggleSection = onToggleSection,
                        onToggleValue = { rating ->
                            draft =
                                draft.copy(
                                    officialRatings = draft.officialRatings.toggleSelection(rating),
                                )
                        },
                    )
                    mobileExpandableFacetSection(
                        section = MobileFilterFacetSection.Tags,
                        title = tagsTitle,
                        options = filterOptions.tags,
                        selectedValues = selectedTags,
                        expandedSections = expandedSections,
                        colors = colors,
                        onToggleSection = onToggleSection,
                        onToggleValue = { tag ->
                            draft = draft.copy(tags = draft.tags.toggleSelection(tag))
                        },
                    )
                }
            }

            HorizontalDivider(color = colors.subtleBorder.copy(alpha = 0.5f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onReset,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.library_filter_reset))
                }
                Button(
                    onClick = { onApply(draft) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.library_filter_apply))
                }
            }
        }
    }
}

@Composable
private fun MobileFilterSection(
    title: String,
    colors: ButterfinColors,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = colors.mutedText,
        )
        content()
    }
}

private fun <T> LazyListScope.mobileExpandableFacetSection(
    section: MobileFilterFacetSection,
    title: String,
    options: List<T>,
    selectedValues: Set<T>,
    expandedSections: Set<MobileFilterFacetSection>,
    colors: ButterfinColors,
    onToggleSection: (MobileFilterFacetSection) -> Unit,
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
            shape = MOBILE_OPTION_ROW_SHAPE,
            color = colors.background.copy(alpha = 0.5f),
            contentColor = if (selectedCount > 0) colors.accent else Color.White,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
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
                            .size(20.dp)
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
            val selected = value in selectedValues
            Surface(
                selected = selected,
                onClick = { onToggleValue(value) },
                shape = MOBILE_OPTION_ROW_SHAPE,
                color = if (selected) colors.accent.copy(alpha = 0.16f) else Color.Transparent,
                contentColor = if (selected) colors.accent else Color.White,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = value.toString(),
                        style = MaterialTheme.typography.bodyLarge,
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
                            tint = colors.accent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}
