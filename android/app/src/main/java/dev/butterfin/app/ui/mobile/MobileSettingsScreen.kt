package dev.butterfin.app.ui.mobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.ui.player.SubtitleStylePreviewBox
import dev.butterfin.app.ui.player.subtitleBackgroundLabel
import dev.butterfin.app.ui.player.subtitleColorLabel
import dev.butterfin.app.ui.player.subtitleEdgeLabel
import dev.butterfin.app.ui.player.subtitlePositionLabel
import dev.butterfin.app.ui.player.subtitleSizeLabel
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.SEGMENT_SKIP_KINDS
import dev.butterfin.app.ui.shared.SEGMENT_SKIP_MODES
import dev.butterfin.app.ui.shared.accentLabel
import dev.butterfin.app.ui.shared.bitrateOptionLabel
import dev.butterfin.app.ui.shared.butterfinColors
import dev.butterfin.app.ui.shared.modeFor
import dev.butterfin.app.ui.shared.segmentKindSettingsLabel
import dev.butterfin.app.ui.shared.segmentSkipModeLabel
import dev.butterfin.app.ui.shared.withMode
import uniffi.butterfin_core.AccentPalette
import uniffi.butterfin_core.AppSettings
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.SubtitleBackground
import uniffi.butterfin_core.SubtitleColor
import uniffi.butterfin_core.SubtitleEdge
import uniffi.butterfin_core.SubtitlePosition
import uniffi.butterfin_core.SubtitleSize

@Composable
internal fun MobileSettingsScreen(
    session: SessionSummary,
    settings: AppSettings,
    bitrateOptions: List<BitrateOption>,
    seekIntervalOptions: List<UInt>,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item(key = "settings-accent") {
            MobileSettingsSection(title = stringResource(R.string.settings_accent_section)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    for (palette in AccentPalette.entries) {
                        MobileAccentSwatch(
                            palette = palette,
                            selected = settings.accent == palette,
                            onClick = { dispatch(AppEvent.SetAccent(palette)) },
                        )
                    }
                }
            }
        }

        item(key = "settings-bitrate") {
            MobileSettingsSection(title = stringResource(R.string.settings_max_bitrate_section)) {
                MobileSettingsChipRow(
                    items = bitrateOptions,
                    selectedItem = BitrateOption(settings.maxBitrateBps),
                    label = { bitrateOptionLabel(it) },
                    onSelect = { dispatch(AppEvent.SetMaxBitrate(it.maxBitrateBps)) },
                )
            }
        }

        item(key = "settings-seek-back") {
            MobileSettingsSection(title = stringResource(R.string.settings_seek_back_section)) {
                MobileSettingsChipRow(
                    items = seekIntervalOptions,
                    selectedItem = settings.seekBackSeconds,
                    label = { stringResource(R.string.settings_seconds, it.toInt()) },
                    onSelect = { dispatch(AppEvent.SetSeekBackSeconds(it)) },
                )
            }
        }

        item(key = "settings-seek-forward") {
            MobileSettingsSection(title = stringResource(R.string.settings_seek_forward_section)) {
                MobileSettingsChipRow(
                    items = seekIntervalOptions,
                    selectedItem = settings.seekForwardSeconds,
                    label = { stringResource(R.string.settings_seconds, it.toInt()) },
                    onSelect = { dispatch(AppEvent.SetSeekForwardSeconds(it)) },
                )
            }
        }

        item(key = "settings-skip-segments") {
            MobileSettingsSection(title = stringResource(R.string.settings_skip_segments_section)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (kind in SEGMENT_SKIP_KINDS) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = segmentKindSettingsLabel(kind),
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.mutedText,
                            )
                            MobileSettingsChipRow(
                                items = SEGMENT_SKIP_MODES,
                                selectedItem = settings.segmentSkipPreferences.modeFor(kind),
                                label = { segmentSkipModeLabel(it) },
                                onSelect = { mode ->
                                    dispatch(
                                        AppEvent.SetSegmentSkipPreferences(
                                            settings.segmentSkipPreferences.withMode(kind, mode),
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        item(key = "settings-subtitles") {
            val subtitleStyle = settings.subtitleStyle
            MobileSettingsSection(title = stringResource(R.string.settings_subtitles_section)) {
                SubtitleStylePreviewBox(
                    style = subtitleStyle,
                    isTv = false,
                    modifier = Modifier.fillMaxWidth(),
                )
                MobileSubtitleSettingRow(
                    label = stringResource(R.string.settings_subtitle_size_label),
                    items = SubtitleSize.entries,
                    selectedItem = subtitleStyle.size,
                    itemLabel = { subtitleSizeLabel(it) },
                    onSelect = {
                        dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(size = it)))
                    },
                )
                MobileSubtitleSettingRow(
                    label = stringResource(R.string.settings_subtitle_color_label),
                    items = SubtitleColor.entries,
                    selectedItem = subtitleStyle.color,
                    itemLabel = { subtitleColorLabel(it) },
                    onSelect = {
                        dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(color = it)))
                    },
                )
                MobileSubtitleSettingRow(
                    label = stringResource(R.string.settings_subtitle_background_label),
                    items = SubtitleBackground.entries,
                    selectedItem = subtitleStyle.background,
                    itemLabel = { subtitleBackgroundLabel(it) },
                    onSelect = {
                        dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(background = it)))
                    },
                )
                MobileSubtitleSettingRow(
                    label = stringResource(R.string.settings_subtitle_edge_label),
                    items = SubtitleEdge.entries,
                    selectedItem = subtitleStyle.edge,
                    itemLabel = { subtitleEdgeLabel(it) },
                    onSelect = {
                        dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(edge = it)))
                    },
                )
                MobileSubtitleSettingRow(
                    label = stringResource(R.string.settings_subtitle_position_label),
                    items = SubtitlePosition.entries,
                    selectedItem = subtitleStyle.position,
                    itemLabel = { subtitlePositionLabel(it) },
                    onSelect = {
                        dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(position = it)))
                    },
                )
            }
        }
        item(key = "settings-account") {
            MobileSettingsSection(title = stringResource(R.string.settings_account_section)) {
                val shape = RoundedCornerShape(12.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(colors.railSurface)
                        .border(1.dp, colors.subtleBorder.copy(alpha = 0.55f), shape)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MobileAccountField(
                        label = stringResource(R.string.settings_server_label),
                        value = session.serverName,
                    )
                    MobileAccountField(
                        label = stringResource(R.string.settings_server_url_label),
                        value = session.serverUrl,
                    )
                    MobileAccountField(
                        label = stringResource(R.string.settings_username_label),
                        value = session.username,
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = { dispatch(AppEvent.SignOut) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.settings_sign_out))
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileAccentSwatch(
    palette: AccentPalette,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val swatchColors = butterfinColors(palette)
    val label = accentLabel(palette)
    Surface(
        selected = selected,
        onClick = onClick,
        shape = CircleShape,
        color = swatchColors.accent,
        contentColor = swatchColors.onAccent,
        border = BorderStroke(
            width = if (selected) 2.5.dp else 1.dp,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.16f),
        ),
        modifier = Modifier
            .size(42.dp)
            .semantics { contentDescription = label },
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    imageVector = ButterfinIcons.Check,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun <T> MobileSettingsChipRow(
    items: List<T>,
    selectedItem: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (item in items) {
            FilterChip(
                selected = item == selectedItem,
                onClick = { onSelect(item) },
                label = { Text(label(item)) },
            )
        }
    }
}

@Composable
private fun <T> MobileSubtitleSettingRow(
    label: String,
    items: List<T>,
    selectedItem: T,
    itemLabel: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    val colors = ButterfinTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.mutedText,
        )
        MobileSettingsChipRow(
            items = items,
            selectedItem = selectedItem,
            label = itemLabel,
            onSelect = onSelect,
        )
    }
}

@Composable
private fun MobileSettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
        )
        content()
    }
}

@Composable
private fun MobileAccountField(
    label: String,
    value: String,
) {
    val colors = ButterfinTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.mutedText,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
