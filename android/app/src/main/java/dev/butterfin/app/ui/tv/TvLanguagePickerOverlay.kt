package dev.butterfin.app.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.butterfin.app.R
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.requestFocusSafely
import java.util.Locale
import uniffi.butterfin_core.LanguageOption

private val LANGUAGE_SHEET_SHAPE = RoundedCornerShape(14.dp)
private val LANGUAGE_ROW_SHAPE = RoundedCornerShape(10.dp)
internal const val LANGUAGE_PICKER_OVERLAY_TEST_TAG = "tv-language-picker-overlay"

private data class TvLanguageEntry(
    val key: String,
    val code: String?,
    val label: String,
)

@Composable
internal fun TvLanguagePickerOverlay(
    title: String,
    defaultOptionLabel: String,
    selectedCode: String?,
    languages: List<LanguageOption>,
    isLoading: Boolean,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    sheetFocus: FocusRequester = remember { FocusRequester() },
    backEnabled: Boolean = true,
) {
    val colors = ButterfinTheme.colors
    val normalizedSelected = selectedCode?.trim()?.takeIf { it.isNotEmpty() }
    val entries = remember(defaultOptionLabel, languages, normalizedSelected) {
        buildList {
            add(TvLanguageEntry(key = "lang-default", code = null, label = defaultOptionLabel))
            if (
                normalizedSelected != null &&
                languages.none { it.code.equals(normalizedSelected, ignoreCase = true) }
            ) {
                add(
                    TvLanguageEntry(
                        key = "lang-current-$normalizedSelected",
                        code = normalizedSelected,
                        label = normalizedSelected.uppercase(Locale.ROOT),
                    ),
                )
            }
            for (option in languages) {
                add(
                    TvLanguageEntry(
                        key = "lang-${option.code}",
                        code = option.code,
                        label = option.displayName,
                    ),
                )
            }
        }
    }
    val activeIndex = remember(entries, normalizedSelected) {
        if (normalizedSelected == null) {
            0
        } else {
            entries.indexOfFirst { entry ->
                entry.code?.equals(normalizedSelected, ignoreCase = true) == true
            }.coerceAtLeast(0)
        }
    }
    val activeItemFocus = remember { FocusRequester() }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = activeIndex)
    var wasSuspended by remember { mutableStateOf(false) }
    val focusedRowBorder = remember(colors.accent) {
        Border(BorderStroke(2.dp, colors.accent), shape = LANGUAGE_ROW_SHAPE)
    }
    val rowShape = SelectableSurfaceDefaults.shape(shape = LANGUAGE_ROW_SHAPE)
    val rowColors = SelectableSurfaceDefaults.colors(
        containerColor = Color.Transparent,
        contentColor = Color.White,
        focusedContainerColor = colors.cardPlaceholder,
        focusedContentColor = Color.White,
        selectedContainerColor = colors.accent.copy(alpha = 0.16f),
        selectedContentColor = colors.accent,
        focusedSelectedContainerColor = colors.cardPlaceholder,
        focusedSelectedContentColor = Color.White,
    )
    val rowScale = SelectableSurfaceDefaults.scale(
        focusedScale = 1.01f,
        focusedSelectedScale = 1.01f,
    )
    val rowBorder = SelectableSurfaceDefaults.border(
        focusedBorder = focusedRowBorder,
        focusedSelectedBorder = focusedRowBorder,
    )
    val rowGlow = SelectableSurfaceDefaults.glow()
    val sideLockedFocus = remember {
        Modifier.focusProperties {
            left = FocusRequester.Cancel
            right = FocusRequester.Cancel
        }
    }
    val firstRowFocus = remember {
        Modifier.focusProperties {
            left = FocusRequester.Cancel
            right = FocusRequester.Cancel
            up = FocusRequester.Cancel
        }
    }
    val lastRowFocus = remember {
        Modifier.focusProperties {
            left = FocusRequester.Cancel
            right = FocusRequester.Cancel
            down = FocusRequester.Cancel
        }
    }
    val singleRowFocus = remember {
        Modifier.focusProperties {
            left = FocusRequester.Cancel
            right = FocusRequester.Cancel
            up = FocusRequester.Cancel
            down = FocusRequester.Cancel
        }
    }

    BackHandler(enabled = backEnabled, onBack = onDismiss)

    LaunchedEffect(languages.isNotEmpty()) {
        if (listState.firstVisibleItemIndex != activeIndex) {
            listState.scrollToItem(activeIndex)
        }
        if (backEnabled) {
            if (!activeItemFocus.requestFocusSafely()) {
                withFrameNanos {}
                activeItemFocus.requestFocusSafely()
            }
        }
    }

    LaunchedEffect(backEnabled) {
        if (!backEnabled) {
            sheetFocus.saveFocusedChild()
            wasSuspended = true
        } else if (wasSuspended) {
            wasSuspended = false
            withFrameNanos {}
            if (!sheetFocus.restoreFocusedChild()) {
                activeItemFocus.requestFocusSafely()
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.56f))
            .padding(horizontal = 48.dp, vertical = 20.dp),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(400.dp)
                .heightIn(max = 492.dp)
                .testTag(LANGUAGE_PICKER_OVERLAY_TEST_TAG)
                .clip(LANGUAGE_SHEET_SHAPE)
                .background(colors.railSurface.copy(alpha = 0.96f))
                .border(1.dp, colors.subtleBorder.copy(alpha = 0.7f), LANGUAGE_SHEET_SHAPE)
                .focusRequester(sheetFocus)
                .focusGroup()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            ProvideTvPivotScroll(parentFraction = 0.35f) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f, fill = false),
                    contentPadding = PaddingValues(vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(
                        items = entries,
                        key = { _, entry -> entry.key },
                        contentType = { _, _ -> "language-option" },
                    ) { index, entry ->
                        val isSelected = if (normalizedSelected == null) {
                            entry.code == null
                        } else {
                            entry.code?.equals(normalizedSelected, ignoreCase = true) == true
                        }
                        val isFirst = index == 0
                        val isLast = index == entries.lastIndex
                        val focusModifier = when {
                            isFirst && isLast -> singleRowFocus
                            isFirst -> firstRowFocus
                            isLast -> lastRowFocus
                            else -> sideLockedFocus
                        }
                        Surface(
                            selected = isSelected,
                            onClick = { onSelect(entry.code) },
                            shape = rowShape,
                            colors = rowColors,
                            scale = rowScale,
                            border = rowBorder,
                            glow = rowGlow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (index == activeIndex) {
                                        Modifier.focusRequester(activeItemFocus)
                                    } else {
                                        Modifier
                                    },
                                )
                                .then(focusModifier),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = entry.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp),
                                )
                                if (isSelected) {
                                    Icon(
                                        imageVector = ButterfinIcons.Check,
                                        contentDescription = null,
                                        tint = colors.accent,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (isLoading && languages.isEmpty()) {
                Text(
                    text = stringResource(R.string.settings_language_loading),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}
