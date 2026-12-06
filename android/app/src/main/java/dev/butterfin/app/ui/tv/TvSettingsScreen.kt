package dev.butterfin.app.ui.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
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
import dev.butterfin.app.ui.shared.butterfinAmbientBackground
import dev.butterfin.app.ui.shared.butterfinColors
import dev.butterfin.app.ui.shared.modeFor
import dev.butterfin.app.ui.shared.requestFocusSafely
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
internal fun TvSettingsScreen(
    session: SessionSummary,
    settings: AppSettings,
    bitrateOptions: List<BitrateOption>,
    seekIntervalOptions: List<UInt>,
    dispatch: (AppEvent) -> Unit,
    railFocus: FocusRequester,
    initialFocus: FocusRequester,
) {
    val colors = ButterfinTheme.colors

    LaunchedEffect(Unit) {
        initialFocus.requestFocusSafely()
    }

    ProvideTvPivotScroll(parentFraction = 0.22f) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .butterfinAmbientBackground(colors)
                .focusRestorer(),
            contentPadding = PaddingValues(
                top = 24.dp,
                bottom = 48.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item(key = "settings-header") {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    modifier = Modifier.padding(start = 32.dp, end = 44.dp),
                )
            }

            item(key = "settings-accent") {
                TvSettingsSection(title = stringResource(R.string.settings_accent_section)) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRestorer(),
                        contentPadding = PaddingValues(
                            start = 32.dp,
                            end = 44.dp,
                            top = 8.dp,
                            bottom = 8.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        itemsIndexed(
                            items = AccentPalette.entries,
                            key = { _, palette -> palette.name },
                        ) { index, palette ->
                            TvAccentSwatch(
                                palette = palette,
                                selected = settings.accent == palette,
                                onClick = { dispatch(AppEvent.SetAccent(palette)) },
                                modifier = if (index == 0) {
                                    Modifier
                                        .focusRequester(initialFocus)
                                        .focusProperties { left = railFocus }
                                } else {
                                    Modifier
                                },
                            )
                        }
                    }
                }
            }

            item(key = "settings-bitrate") {
                TvSettingsSection(title = stringResource(R.string.settings_max_bitrate_section)) {
                    TvSettingsChipRow(
                        items = bitrateOptions,
                        selectedItem = BitrateOption(settings.maxBitrateBps),
                        key = { it.maxBitrateBps?.toLong() ?: -1L },
                        label = { bitrateOptionLabel(it) },
                        onSelect = { dispatch(AppEvent.SetMaxBitrate(it.maxBitrateBps)) },
                        railFocus = railFocus,
                    )
                }
            }

            item(key = "settings-seek-back") {
                TvSettingsSection(title = stringResource(R.string.settings_seek_back_section)) {
                    TvSettingsChipRow(
                        items = seekIntervalOptions,
                        selectedItem = settings.seekBackSeconds,
                        key = { it.toInt() },
                        label = { stringResource(R.string.settings_seconds, it.toInt()) },
                        onSelect = { dispatch(AppEvent.SetSeekBackSeconds(it)) },
                        railFocus = railFocus,
                    )
                }
            }

            item(key = "settings-seek-forward") {
                TvSettingsSection(title = stringResource(R.string.settings_seek_forward_section)) {
                    TvSettingsChipRow(
                        items = seekIntervalOptions,
                        selectedItem = settings.seekForwardSeconds,
                        key = { it.toInt() },
                        label = { stringResource(R.string.settings_seconds, it.toInt()) },
                        onSelect = { dispatch(AppEvent.SetSeekForwardSeconds(it)) },
                        railFocus = railFocus,
                    )
                }
            }

            item(key = "settings-skip-segments") {
                TvSettingsSection(title = stringResource(R.string.settings_skip_segments_section)) {
                    val segmentRowPadding = remember {
                        PaddingValues(start = 6.dp, end = 44.dp, top = 6.dp, bottom = 6.dp)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (kind in SEGMENT_SKIP_KINDS) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 32.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = segmentKindSettingsLabel(kind),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.width(124.dp),
                                )
                                TvSettingsChipRow(
                                    items = SEGMENT_SKIP_MODES,
                                    selectedItem = settings.segmentSkipPreferences.modeFor(kind),
                                    key = { it.name },
                                    label = { segmentSkipModeLabel(it) },
                                    onSelect = { mode ->
                                        dispatch(
                                            AppEvent.SetSegmentSkipPreferences(
                                                settings.segmentSkipPreferences.withMode(kind, mode),
                                            ),
                                        )
                                    },
                                    railFocus = railFocus,
                                    contentPadding = segmentRowPadding,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "settings-subtitles") {
                val subtitleStyle = settings.subtitleStyle
                TvSettingsSection(title = stringResource(R.string.settings_subtitles_section)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 44.dp),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TvSubtitleSettingRow(
                                label = stringResource(R.string.settings_subtitle_size_label),
                                items = SubtitleSize.entries,
                                selectedItem = subtitleStyle.size,
                                key = { it.name },
                                itemLabel = { subtitleSizeLabel(it) },
                                onSelect = {
                                    dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(size = it)))
                                },
                                railFocus = railFocus,
                            )
                            TvSubtitleSettingRow(
                                label = stringResource(R.string.settings_subtitle_color_label),
                                items = SubtitleColor.entries,
                                selectedItem = subtitleStyle.color,
                                key = { it.name },
                                itemLabel = { subtitleColorLabel(it) },
                                onSelect = {
                                    dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(color = it)))
                                },
                                railFocus = railFocus,
                            )
                            TvSubtitleSettingRow(
                                label = stringResource(R.string.settings_subtitle_background_label),
                                items = SubtitleBackground.entries,
                                selectedItem = subtitleStyle.background,
                                key = { it.name },
                                itemLabel = { subtitleBackgroundLabel(it) },
                                onSelect = {
                                    dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(background = it)))
                                },
                                railFocus = railFocus,
                            )
                            TvSubtitleSettingRow(
                                label = stringResource(R.string.settings_subtitle_edge_label),
                                items = SubtitleEdge.entries,
                                selectedItem = subtitleStyle.edge,
                                key = { it.name },
                                itemLabel = { subtitleEdgeLabel(it) },
                                onSelect = {
                                    dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(edge = it)))
                                },
                                railFocus = railFocus,
                            )
                            TvSubtitleSettingRow(
                                label = stringResource(R.string.settings_subtitle_position_label),
                                items = SubtitlePosition.entries,
                                selectedItem = subtitleStyle.position,
                                key = { it.name },
                                itemLabel = { subtitlePositionLabel(it) },
                                onSelect = {
                                    dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(position = it)))
                                },
                                railFocus = railFocus,
                            )
                        }
                        SubtitleStylePreviewBox(
                            style = subtitleStyle,
                            isTv = true,
                            modifier = Modifier.width(380.dp),
                        )
                    }
                }
            }
            item(key = "settings-account") {
                TvSettingsSection(title = stringResource(R.string.settings_account_section)) {
                    val shape = RoundedCornerShape(12.dp)
                    Column(
                        modifier = Modifier
                            .padding(start = 32.dp, end = 44.dp)
                            .widthIn(max = 640.dp)
                            .fillMaxWidth()
                            .clip(shape)
                            .background(colors.railSurface)
                            .border(1.dp, colors.subtleBorder.copy(alpha = 0.55f), shape)
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TvAccountField(
                            label = stringResource(R.string.settings_server_label),
                            value = session.serverName,
                        )
                        TvAccountField(
                            label = stringResource(R.string.settings_server_url_label),
                            value = session.serverUrl,
                        )
                        TvAccountField(
                            label = stringResource(R.string.settings_username_label),
                            value = session.username,
                        )
                        Spacer(Modifier.height(4.dp))
                        TvActionButton(
                            label = stringResource(R.string.settings_sign_out),
                            onClick = { dispatch(AppEvent.SignOut) },
                            modifier = Modifier.focusProperties { left = railFocus },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvAccentSwatch(
    palette: AccentPalette,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val swatchColors = butterfinColors(palette)
    val label = accentLabel(palette)
    Surface(
        selected = selected,
        onClick = onClick,
        shape = SelectableSurfaceDefaults.shape(shape = CircleShape),
        colors = SelectableSurfaceDefaults.colors(
            containerColor = swatchColors.accent,
            contentColor = swatchColors.onAccent,
            focusedContainerColor = swatchColors.accent,
            focusedContentColor = swatchColors.onAccent,
            selectedContainerColor = swatchColors.accent,
            selectedContentColor = swatchColors.onAccent,
            focusedSelectedContainerColor = swatchColors.accent,
            focusedSelectedContentColor = swatchColors.onAccent,
        ),
        scale = SelectableSurfaceDefaults.scale(
            focusedScale = 1.12f,
            focusedSelectedScale = 1.12f,
        ),
        border = SelectableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)), shape = CircleShape),
            selectedBorder = Border(BorderStroke(2.dp, Color.White.copy(alpha = 0.78f)), shape = CircleShape),
            focusedBorder = Border(BorderStroke(2.5.dp, Color.White), shape = CircleShape),
            focusedSelectedBorder = Border(BorderStroke(2.5.dp, Color.White), shape = CircleShape),
        ),
        glow = SelectableSurfaceDefaults.glow(),
        modifier = modifier
            .size(38.dp)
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
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun <T> TvSettingsChipRow(
    items: List<T>,
    selectedItem: T,
    key: (T) -> Any,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    railFocus: FocusRequester,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(
        start = 32.dp,
        end = 44.dp,
        top = 6.dp,
        bottom = 6.dp,
    ),
) {
    val leftToRail = remember(railFocus) {
        Modifier.focusProperties { left = railFocus }
    }
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .focusRestorer(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(
            items = items,
            key = { _, item -> key(item) },
            contentType = { _, _ -> "settings-chip" },
        ) { index, item ->
            TvFilterChip(
                label = label(item),
                selected = item == selectedItem,
                onClick = { onSelect(item) },
                modifier = if (index == 0) leftToRail else Modifier,
            )
        }
    }
}

@Composable
private fun <T> TvSubtitleSettingRow(
    label: String,
    items: List<T>,
    selectedItem: T,
    key: (T) -> Any,
    itemLabel: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    railFocus: FocusRequester,
) {
    val colors = ButterfinTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.mutedText,
            modifier = Modifier.padding(start = 32.dp, end = 12.dp),
        )
        val subtitleRowPadding = remember {
            PaddingValues(start = 32.dp, end = 12.dp, top = 4.dp, bottom = 4.dp)
        }
        TvSettingsChipRow(
            items = items,
            selectedItem = selectedItem,
            key = key,
            label = itemLabel,
            onSelect = onSelect,
            railFocus = railFocus,
            contentPadding = subtitleRowPadding,
        )
    }
}

@Composable
private fun TvSettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            modifier = Modifier.padding(start = 32.dp, end = 44.dp),
        )
        content()
    }
}

@Composable
private fun TvAccountField(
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
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
