package dev.butterfin.app.ui.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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

            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                MobileFilterSection(
                    title = stringResource(R.string.library_filter_section_status),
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

                MobileFilterSection(
                    title = stringResource(R.string.library_filter_section_favorites),
                    colors = colors,
                ) {
                    FilterChip(
                        selected = draft.favoritesOnly,
                        onClick = { draft = draft.copy(favoritesOnly = !draft.favoritesOnly) },
                        label = { Text(stringResource(R.string.library_filter_favorites_only)) },
                    )
                }

                if (isLoadingFilterOptions && filterOptions == null) {
                    Text(
                        text = stringResource(R.string.library_filter_loading_options),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.mutedText,
                    )
                }

                if (filterOptions != null) {
                    MobileFacetChipSection(
                        title = stringResource(R.string.library_filter_section_genres),
                        options = filterOptions.genres,
                        selectedValues = draft.genres,
                        colors = colors,
                        labelFor = { it },
                        onToggle = { genre ->
                            draft = draft.copy(genres = draft.genres.toggleSelection(genre))
                        },
                    )
                    MobileFacetChipSection(
                        title = stringResource(R.string.library_filter_section_years),
                        options = filterOptions.years,
                        selectedValues = draft.years,
                        colors = colors,
                        labelFor = { it.toString() },
                        onToggle = { year ->
                            draft = draft.copy(years = draft.years.toggleSelection(year))
                        },
                    )
                    MobileFacetChipSection(
                        title = stringResource(R.string.library_filter_section_ratings),
                        options = filterOptions.officialRatings,
                        selectedValues = draft.officialRatings,
                        colors = colors,
                        labelFor = { it },
                        onToggle = { rating ->
                            draft =
                                draft.copy(
                                    officialRatings = draft.officialRatings.toggleSelection(rating),
                                )
                        },
                    )
                    MobileFacetChipSection(
                        title = stringResource(R.string.library_filter_section_tags),
                        options = filterOptions.tags,
                        selectedValues = draft.tags,
                        colors = colors,
                        labelFor = { it },
                        onToggle = { tag ->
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
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = colors.mutedText,
        )
        content()
    }
}

@Composable
private fun <T> MobileFacetChipSection(
    title: String,
    options: List<T>,
    selectedValues: List<T>,
    colors: ButterfinColors,
    labelFor: (T) -> String,
    onToggle: (T) -> Unit,
) {
    if (options.isEmpty()) return
    MobileFilterSection(title = title, colors = colors) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (option in options) {
                FilterChip(
                    selected = option in selectedValues,
                    onClick = { onToggle(option) },
                    label = { Text(labelFor(option)) },
                )
            }
        }
    }
}
