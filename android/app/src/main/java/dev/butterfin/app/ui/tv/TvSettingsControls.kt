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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.RadioButton
import androidx.tv.material3.RadioButtonDefaults
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Switch
import androidx.tv.material3.SwitchDefaults
import androidx.tv.material3.Text
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.requestFocusSafely
import android.view.KeyEvent as AndroidKeyEvent

private val SETTINGS_GROUP_SHAPE = RoundedCornerShape(14.dp)
private val SETTINGS_ROW_SHAPE = RoundedCornerShape(10.dp)
private val OPTION_PICKER_SHEET_SHAPE = RoundedCornerShape(14.dp)
private val OPTION_PICKER_ROW_SHAPE = RoundedCornerShape(10.dp)
internal const val OPTION_PICKER_OVERLAY_TEST_TAG = "tv-option-picker-overlay"

@Composable
internal fun TvSettingsGroupCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = ButterfinTheme.colors
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = colors.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(SETTINGS_GROUP_SHAPE)
                    .background(colors.railSurface)
                    .border(1.dp, colors.subtleBorder.copy(alpha = 0.55f), SETTINGS_GROUP_SHAPE)
                    .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
    }
}

@Composable
internal fun TvSettingsRowDivider(modifier: Modifier = Modifier) {
    val colors = ButterfinTheme.colors
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .height(1.dp)
                .background(colors.subtleBorder.copy(alpha = 0.35f)),
    )
}

@Composable
internal fun TvSettingsToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    val colors = ButterfinTheme.colors
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = SETTINGS_ROW_SHAPE)
        }
    val rowAlpha = if (enabled) 1f else 0.55f
    Surface(
        onClick = { if (enabled) onCheckedChange(!checked) },
        shape = ClickableSurfaceDefaults.shape(shape = SETTINGS_ROW_SHAPE),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = Color.White,
                focusedContainerColor = colors.cardPlaceholder,
                focusedContentColor = Color.White,
            ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        border = ClickableSurfaceDefaults.border(focusedBorder = focusedBorder),
        glow = ClickableSurfaceDefaults.glow(),
        modifier =
            modifier
                .fillMaxWidth()
                .semantics {
                    role = Role.Switch
                    toggleableState = ToggleableState(checked)
                },
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = rowAlpha }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TvSettingsRowLabels(
                title = title,
                subtitle = subtitle,
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(end = 16.dp),
            )
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors =
                    SwitchDefaults.colors(
                        checkedThumbColor = colors.onAccent,
                        checkedTrackColor = colors.accent,
                        checkedBorderColor = colors.accent,
                        uncheckedThumbColor = colors.mutedText,
                        uncheckedTrackColor = colors.background,
                        uncheckedBorderColor = colors.subtleBorder,
                    ),
            )
        }
    }
}

@Composable
internal fun TvSettingsSelectRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    val colors = ButterfinTheme.colors
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = SETTINGS_ROW_SHAPE)
        }
    val rowAlpha = if (enabled) 1f else 0.55f
    Surface(
        onClick = { if (enabled) onClick() },
        shape = ClickableSurfaceDefaults.shape(shape = SETTINGS_ROW_SHAPE),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = Color.White,
                focusedContainerColor = colors.cardPlaceholder,
                focusedContentColor = Color.White,
            ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        border = ClickableSurfaceDefaults.border(focusedBorder = focusedBorder),
        glow = ClickableSurfaceDefaults.glow(),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = rowAlpha }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TvSettingsRowLabels(
                title = title,
                subtitle = subtitle,
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(end = 14.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 240.dp),
                )
                Icon(
                    imageVector = ButterfinIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.mutedText,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
internal fun <T> TvSettingsCycleRow(
    title: String,
    options: List<T>,
    selectedItem: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    if (options.isEmpty()) return
    val colors = ButterfinTheme.colors
    val selectedIndex = options.indexOf(selectedItem).coerceAtLeast(0)
    val canStepBack = selectedIndex > 0
    val canStepForward = selectedIndex < options.lastIndex
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = SETTINGS_ROW_SHAPE)
        }
    Surface(
        onClick = {
            if (options.size > 1) {
                onSelect(options[(selectedIndex + 1) % options.size])
            }
        },
        shape = ClickableSurfaceDefaults.shape(shape = SETTINGS_ROW_SHAPE),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = Color.White,
                focusedContainerColor = colors.cardPlaceholder,
                focusedContentColor = Color.White,
            ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        border = ClickableSurfaceDefaults.border(focusedBorder = focusedBorder),
        glow = ClickableSurfaceDefaults.glow(),
        modifier =
            modifier
                .fillMaxWidth()
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.type != KeyEventType.KeyDown) {
                        false
                    } else {
                        when (keyEvent.nativeKeyEvent.keyCode) {
                            AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                                if (canStepForward) {
                                    onSelect(options[selectedIndex + 1])
                                }
                                true
                            }

                            AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                                if (canStepBack) {
                                    onSelect(options[selectedIndex - 1])
                                    true
                                } else {
                                    keyEvent.nativeKeyEvent.repeatCount > 0
                                }
                            }

                            else -> {
                                false
                            }
                        }
                    }
                },
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TvSettingsRowLabels(
                title = title,
                subtitle = subtitle,
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(end = 14.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = ButterfinIcons.ChevronLeft,
                    contentDescription = null,
                    tint = if (canStepBack) colors.mutedText else colors.subtleBorder.copy(alpha = 0.45f),
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = label(options[selectedIndex]),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 240.dp),
                )
                Icon(
                    imageVector = ButterfinIcons.ChevronRight,
                    contentDescription = null,
                    tint = if (canStepForward) colors.mutedText else colors.subtleBorder.copy(alpha = 0.45f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
internal fun TvSettingsStepperRow(
    title: String,
    value: String,
    canDecrement: Boolean,
    canIncrement: Boolean,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    decrementHint: String? = null,
    incrementHint: String? = null,
) {
    val colors = ButterfinTheme.colors
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = SETTINGS_ROW_SHAPE)
        }
    Surface(
        onClick = {},
        shape = ClickableSurfaceDefaults.shape(shape = SETTINGS_ROW_SHAPE),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = Color.White,
                focusedContainerColor = colors.cardPlaceholder,
                focusedContentColor = Color.White,
            ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        border = ClickableSurfaceDefaults.border(focusedBorder = focusedBorder),
        glow = ClickableSurfaceDefaults.glow(),
        modifier =
            modifier
                .fillMaxWidth()
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.type != KeyEventType.KeyDown) {
                        false
                    } else {
                        when (keyEvent.nativeKeyEvent.keyCode) {
                            AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                                if (canIncrement) {
                                    onIncrement()
                                }
                                true
                            }

                            AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                                if (canDecrement) {
                                    onDecrement()
                                    true
                                } else {
                                    keyEvent.nativeKeyEvent.repeatCount > 0
                                }
                            }

                            else -> {
                                false
                            }
                        }
                    }
                },
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TvSettingsRowLabels(
                title = title,
                subtitle = subtitle,
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(end = 14.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = ButterfinIcons.ChevronLeft,
                        contentDescription = null,
                        tint = if (canDecrement) colors.mutedText else colors.subtleBorder.copy(alpha = 0.45f),
                        modifier = Modifier.size(18.dp),
                    )
                    if (!decrementHint.isNullOrBlank()) {
                        Text(
                            text = decrementHint,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (canDecrement) colors.mutedText else colors.subtleBorder.copy(alpha = 0.45f),
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 240.dp),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!incrementHint.isNullOrBlank()) {
                        Text(
                            text = incrementHint,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (canIncrement) colors.mutedText else colors.subtleBorder.copy(alpha = 0.45f),
                            maxLines = 1,
                        )
                    }
                    Icon(
                        imageVector = ButterfinIcons.ChevronRight,
                        contentDescription = null,
                        tint = if (canIncrement) colors.mutedText else colors.subtleBorder.copy(alpha = 0.45f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun TvSettingsActionRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleColor: Color? = null,
    enabled: Boolean = true,
    accented: Boolean = false,
    destructive: Boolean = false,
    trailingIcon: ImageVector? = ButterfinIcons.ChevronRight,
) {
    val colors = ButterfinTheme.colors
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = SETTINGS_ROW_SHAPE)
        }
    val rowAlpha = if (enabled) 1f else 0.55f
    val titleColor =
        when {
            destructive -> MaterialTheme.colorScheme.error
            accented -> colors.accent
            else -> Color.White
        }
    Surface(
        onClick = { if (enabled) onClick() },
        shape = ClickableSurfaceDefaults.shape(shape = SETTINGS_ROW_SHAPE),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = titleColor,
                focusedContainerColor = colors.cardPlaceholder,
                focusedContentColor = titleColor,
            ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        border = ClickableSurfaceDefaults.border(focusedBorder = focusedBorder),
        glow = ClickableSurfaceDefaults.glow(),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = rowAlpha }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TvSettingsRowLabels(
                title = title,
                subtitle = subtitle,
                titleColor = titleColor,
                subtitleColor = subtitleColor ?: colors.mutedText,
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
            )
            if (trailingIcon != null) {
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = if (destructive) titleColor.copy(alpha = 0.8f) else colors.mutedText,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun TvSettingsRowLabels(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    titleColor: Color = Color.White,
    subtitleColor: Color = ButterfinTheme.colors.mutedText,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = titleColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = subtitleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun <T> TvOptionPickerOverlay(
    title: String,
    options: List<T>,
    selectedOption: T?,
    key: (T) -> Any,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    description: (@Composable (T) -> String?)? = null,
    showSelectionIndicator: Boolean = true,
) {
    val colors = ButterfinTheme.colors
    val confirmKeyGuard = remember { ConfirmKeyGuard() }
    val activeIndex =
        remember(options, selectedOption) {
            if (selectedOption == null) {
                0
            } else {
                options.indexOf(selectedOption).coerceAtLeast(0)
            }
        }
    val activeItemFocus = remember { FocusRequester() }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = activeIndex)
    val focusedRowBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = OPTION_PICKER_ROW_SHAPE)
        }
    val rowShape = SelectableSurfaceDefaults.shape(shape = OPTION_PICKER_ROW_SHAPE)
    val rowColors =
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
    val rowScale =
        SelectableSurfaceDefaults.scale(
            focusedScale = 1.0f,
            focusedSelectedScale = 1.0f,
        )
    val rowBorder =
        SelectableSurfaceDefaults.border(
            focusedBorder = focusedRowBorder,
            focusedSelectedBorder = focusedRowBorder,
        )
    val rowGlow = SelectableSurfaceDefaults.glow()
    val sideLockedFocus =
        remember {
            Modifier.focusProperties {
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
            }
        }
    val firstRowFocus =
        remember {
            Modifier.focusProperties {
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
                up = FocusRequester.Cancel
            }
        }
    val lastRowFocus =
        remember {
            Modifier.focusProperties {
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
                down = FocusRequester.Cancel
            }
        }
    val singleRowFocus =
        remember {
            Modifier.focusProperties {
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
                up = FocusRequester.Cancel
                down = FocusRequester.Cancel
            }
        }

    BackHandler(onBack = onDismiss)

    LaunchedEffect(options.isNotEmpty()) {
        if (options.isNotEmpty()) {
            if (listState.firstVisibleItemIndex != activeIndex) {
                listState.scrollToItem(activeIndex)
            }
            if (!activeItemFocus.requestFocusSafely()) {
                withFrameNanos {}
                activeItemFocus.requestFocusSafely()
            }
        }
    }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.56f))
                .onPreviewKeyEvent(confirmKeyGuard::handle)
                .padding(horizontal = 48.dp, vertical = 20.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .align(Alignment.CenterEnd)
                    .width(420.dp)
                    .heightIn(max = 492.dp)
                    .testTag(OPTION_PICKER_OVERLAY_TEST_TAG)
                    .clip(OPTION_PICKER_SHEET_SHAPE)
                    .background(colors.railSurface.copy(alpha = 0.96f))
                    .border(1.dp, colors.subtleBorder.copy(alpha = 0.7f), OPTION_PICKER_SHEET_SHAPE)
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
                        items = options,
                        key = { _, option -> key(option) },
                        contentType = { _, _ -> "picker-option" },
                    ) { index, option ->
                        val isSelected = showSelectionIndicator && option == selectedOption
                        val isFirst = index == 0
                        val isLast = index == options.lastIndex
                        val focusModifier =
                            when {
                                isFirst && isLast -> singleRowFocus
                                isFirst -> firstRowFocus
                                isLast -> lastRowFocus
                                else -> sideLockedFocus
                            }
                        Surface(
                            selected = isSelected,
                            onClick = { onSelect(option) },
                            shape = rowShape,
                            colors = rowColors,
                            scale = rowScale,
                            border = rowBorder,
                            glow = rowGlow,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (index == activeIndex) {
                                            Modifier.focusRequester(activeItemFocus)
                                        } else {
                                            Modifier
                                        },
                                    ).then(focusModifier),
                        ) {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier =
                                        Modifier
                                            .weight(1f)
                                            .padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = label(option),
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val optionDescription = description?.invoke(option)
                                    if (!optionDescription.isNullOrBlank()) {
                                        Text(
                                            text = optionDescription,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.mutedText,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (showSelectionIndicator) {
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = null,
                                        colors =
                                            RadioButtonDefaults.colors(
                                                selectedColor = colors.accent,
                                                unselectedColor = colors.mutedText,
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
