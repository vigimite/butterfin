package dev.butterfin.app.ui.mobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme

private val MOBILE_GROUP_SHAPE = RoundedCornerShape(14.dp)
private val MOBILE_SHEET_ROW_SHAPE = RoundedCornerShape(10.dp)
private val MOBILE_STEPPER_BUTTON_SHAPE = RoundedCornerShape(999.dp)

@Composable
internal fun MobileSettingsGroupCard(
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
                    .clip(MOBILE_GROUP_SHAPE)
                    .background(colors.railSurface)
                    .border(1.dp, colors.subtleBorder.copy(alpha = 0.55f), MOBILE_GROUP_SHAPE),
            content = content,
        )
    }
}

@Composable
internal fun MobileSettingsRowDivider(modifier: Modifier = Modifier) {
    val colors = ButterfinTheme.colors
    HorizontalDivider(
        color = colors.subtleBorder.copy(alpha = 0.35f),
        modifier = modifier.padding(horizontal = 16.dp),
    )
}

@Composable
internal fun MobileSettingsToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val colors = ButterfinTheme.colors
    Surface(
        onClick = { onCheckedChange(!checked) },
        color = Color.Transparent,
        contentColor = Color.White,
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
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MobileSettingsRowLabels(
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
internal fun MobileSettingsSelectRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    val colors = ButterfinTheme.colors
    val rowAlpha = if (enabled) 1f else 0.55f
    Surface(
        onClick = onClick,
        enabled = enabled,
        color = Color.Transparent,
        contentColor = Color.White,
        modifier =
            modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = rowAlpha },
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MobileSettingsRowLabels(
                title = title,
                subtitle = subtitle,
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 152.dp),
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
internal fun <T> MobileSettingsCycleRow(
    title: String,
    options: List<T>,
    selectedItem: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (options.isEmpty()) return
    val colors = ButterfinTheme.colors
    val selectedIndex = options.indexOf(selectedItem).coerceAtLeast(0)
    val canStepBack = selectedIndex > 0
    val canStepForward = selectedIndex < options.lastIndex

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { onSelect(options[selectedIndex - 1]) },
                enabled = canStepBack,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = ButterfinIcons.ChevronLeft,
                    contentDescription = stringResource(R.string.settings_previous_option, title),
                    tint = if (canStepBack) Color.White else colors.subtleBorder.copy(alpha = 0.45f),
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = label(options[selectedIndex]),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier
                        .widthIn(max = 136.dp)
                        .padding(horizontal = 4.dp),
            )
            IconButton(
                onClick = { onSelect(options[selectedIndex + 1]) },
                enabled = canStepForward,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = ButterfinIcons.ChevronRight,
                    contentDescription = stringResource(R.string.settings_next_option, title),
                    tint = if (canStepForward) Color.White else colors.subtleBorder.copy(alpha = 0.45f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
internal fun MobileSettingsStepperRow(
    title: String,
    value: String,
    decrementLabel: String,
    incrementLabel: String,
    canDecrement: Boolean,
    canIncrement: Boolean,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    resetLabel: String? = null,
    canReset: Boolean = false,
    onReset: (() -> Unit)? = null,
) {
    val colors = ButterfinTheme.colors
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MobileSettingsRowLabels(
                title = title,
                subtitle = subtitle,
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = colors.accent,
                maxLines = 1,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MobileStepperChipButton(
                label = decrementLabel,
                enabled = canDecrement,
                accented = false,
                onClick = onDecrement,
            )
            MobileStepperChipButton(
                label = incrementLabel,
                enabled = canIncrement,
                accented = false,
                onClick = onIncrement,
            )
            if (resetLabel != null && onReset != null && canReset) {
                MobileStepperChipButton(
                    label = resetLabel,
                    enabled = true,
                    accented = true,
                    onClick = onReset,
                )
            }
        }
    }
}

@Composable
private fun MobileStepperChipButton(
    label: String,
    enabled: Boolean,
    accented: Boolean,
    onClick: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val alpha = if (enabled) 1f else 0.4f
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MOBILE_STEPPER_BUTTON_SHAPE,
        color = if (accented) colors.accent.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.08f),
        contentColor = if (accented) colors.accent else Color.White,
        border = BorderStroke(1.dp, if (accented) colors.accent.copy(alpha = 0.55f) else colors.subtleBorder.copy(alpha = 0.7f)),
        modifier = Modifier.graphicsLayer { this.alpha = alpha },
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@Composable
internal fun MobileSettingsActionRow(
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
    val rowAlpha = if (enabled) 1f else 0.55f
    val titleColor =
        when {
            destructive -> MaterialTheme.colorScheme.error
            accented -> colors.accent
            else -> Color.White
        }
    Surface(
        onClick = onClick,
        enabled = enabled,
        color = Color.Transparent,
        contentColor = titleColor,
        modifier =
            modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = rowAlpha },
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MobileSettingsRowLabels(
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
private fun MobileSettingsRowLabels(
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> MobileOptionPickerSheet(
    title: String,
    options: List<T>,
    selectedOption: T?,
    key: (T) -> Any,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    description: (@Composable (T) -> String?)? = null,
    showSelectionIndicator: Boolean = true,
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(
                    items = options,
                    key = { option -> key(option) },
                    contentType = { "picker-option" },
                ) { option ->
                    val isSelected = showSelectionIndicator && option == selectedOption
                    Surface(
                        onClick = { onSelect(option) },
                        shape = MOBILE_SHEET_ROW_SHAPE,
                        color = if (isSelected) colors.accent.copy(alpha = 0.14f) else Color.Transparent,
                        contentColor = if (isSelected) colors.accent else Color.White,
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
                            Column(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = label(option),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (isSelected) colors.accent else Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val optionDescription = description?.invoke(option)
                                if (!optionDescription.isNullOrBlank()) {
                                    Text(
                                        text = optionDescription,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.mutedText,
                                        maxLines = 3,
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
