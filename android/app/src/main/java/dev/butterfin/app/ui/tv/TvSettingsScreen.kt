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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.LanguageSettingsState
import dev.butterfin.app.state.LibraryScanState
import dev.butterfin.app.ui.player.SubtitleStylePreviewBox
import dev.butterfin.app.ui.player.subtitleBackgroundLabel
import dev.butterfin.app.ui.player.subtitleColorLabel
import dev.butterfin.app.ui.player.subtitleEdgeLabel
import dev.butterfin.app.ui.player.subtitlePositionLabel
import dev.butterfin.app.ui.player.subtitleSizeLabel
import dev.butterfin.app.ui.shared.AppAboutInfo
import dev.butterfin.app.ui.shared.BUTTERFIN_LICENSE
import dev.butterfin.app.ui.shared.BUTTERFIN_PROJECT_LINKS
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.OPEN_SOURCE_ATTRIBUTIONS
import dev.butterfin.app.ui.shared.SEGMENT_SKIP_KINDS
import dev.butterfin.app.ui.shared.SEGMENT_SKIP_MODES
import dev.butterfin.app.ui.shared.SUBTITLE_MODES
import dev.butterfin.app.ui.shared.accentLabel
import dev.butterfin.app.ui.shared.bitrateOptionLabel
import dev.butterfin.app.ui.shared.butterfinAmbientBackground
import dev.butterfin.app.ui.shared.butterfinColors
import dev.butterfin.app.ui.shared.formatAndroidVersion
import dev.butterfin.app.ui.shared.formatAppVersion
import dev.butterfin.app.ui.shared.formatHdrSummary
import dev.butterfin.app.ui.shared.formatServerVersion
import dev.butterfin.app.ui.shared.libraryScanStatusText
import dev.butterfin.app.ui.shared.modeFor
import dev.butterfin.app.ui.shared.projectLinkLabel
import dev.butterfin.app.ui.shared.requestFocusSafely
import dev.butterfin.app.ui.shared.resolveLanguageDisplayName
import dev.butterfin.app.ui.shared.segmentKindSettingsLabel
import dev.butterfin.app.ui.shared.segmentSkipModeLabel
import dev.butterfin.app.ui.shared.subtitleModeDescription
import dev.butterfin.app.ui.shared.subtitleModeLabel
import dev.butterfin.app.ui.shared.withMode
import uniffi.butterfin_core.AccentPalette
import uniffi.butterfin_core.AppSettings
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.IdleTimeoutOption
import uniffi.butterfin_core.LibrarySummary
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.SubtitleBackground
import uniffi.butterfin_core.SubtitleColor
import uniffi.butterfin_core.SubtitleEdge
import uniffi.butterfin_core.SubtitlePosition
import uniffi.butterfin_core.SubtitleSize

private val LANGUAGE_BUTTON_SHAPE = RoundedCornerShape(10.dp)
private val ACCOUNT_CARD_SHAPE = RoundedCornerShape(12.dp)
private val LICENSES_DIALOG_SHAPE = RoundedCornerShape(14.dp)
private val LICENSES_ROW_SHAPE = RoundedCornerShape(10.dp)
private val LIBRARY_SCAN_CHIPS_PADDING = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
private val REMEMBER_TRACK_OPTIONS: List<Boolean> = listOf(true, false)
private val AUTO_PLAY_OPTIONS: List<Boolean> = listOf(true, false)
internal const val OPEN_SOURCE_LICENSES_OVERLAY_TEST_TAG = "tv-open-source-licenses-overlay"

private enum class TvLanguagePickerKind {
    Audio,
    Subtitle,
}

@Composable
internal fun TvSettingsScreen(
    session: SessionSummary,
    settings: AppSettings,
    bitrateOptions: List<BitrateOption>,
    seekIntervalOptions: List<UInt>,
    dispatch: (AppEvent) -> Unit,
    railFocus: FocusRequester,
    initialFocus: FocusRequester,
    idleTimeoutOptions: List<IdleTimeoutOption> = emptyList(),
    languageSettings: LanguageSettingsState = LanguageSettingsState(),
    libraryScan: LibraryScanState = LibraryScanState(),
    libraries: List<LibrarySummary> = emptyList(),
    lastCrashLog: String? = null,
    aboutInfo: AppAboutInfo? = null,
    autoFocusContent: Boolean = true,
) {
    val colors = ButterfinTheme.colors
    val audioLanguageFocus = remember { FocusRequester() }
    val subtitleLanguageFocus = remember { FocusRequester() }
    val subtitleModeFirstFocus = remember { FocusRequester() }
    val openSourceLicensesFocus = remember { FocusRequester() }
    var activeLanguagePicker by remember { mutableStateOf<TvLanguagePickerKind?>(null) }
    var showLicensesOverlay by remember { mutableStateOf(false) }

    val openLanguagePicker: (TvLanguagePickerKind) -> Unit = { kind ->
        if (languageSettings.availableLanguages.isEmpty() && !languageSettings.isLoading) {
            dispatch(AppEvent.LoadLanguageSettings)
        }
        activeLanguagePicker = kind
    }

    val dismissLanguagePicker = {
        when (activeLanguagePicker) {
            TvLanguagePickerKind.Audio -> audioLanguageFocus.requestFocusSafely()
            TvLanguagePickerKind.Subtitle -> subtitleLanguageFocus.requestFocusSafely()
            null -> Unit
        }
        activeLanguagePicker = null
    }

    val dismissLicensesOverlay = {
        openSourceLicensesFocus.requestFocusSafely()
        showLicensesOverlay = false
    }

    LaunchedEffect(Unit) {
        if (autoFocusContent) {
            initialFocus.requestFocusSafely()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ProvideTvPivotScroll(parentFraction = 0.36f) {
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .butterfinAmbientBackground(colors)
                        .focusRestorer(),
                contentPadding =
                    PaddingValues(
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
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .focusRestorer(),
                            contentPadding =
                                PaddingValues(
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
                                    modifier =
                                        if (index == 0) {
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
                        val segmentRowPadding =
                            remember {
                                PaddingValues(start = 6.dp, end = 44.dp, top = 6.dp, bottom = 6.dp)
                            }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (kind in SEGMENT_SKIP_KINDS) {
                                Row(
                                    modifier =
                                        Modifier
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

                item(key = "settings-auto-play") {
                    TvSettingsSection(title = stringResource(R.string.settings_auto_play_next_section)) {
                        TvSettingsChipRow(
                            items = AUTO_PLAY_OPTIONS,
                            selectedItem = settings.autoPlayNextEpisode,
                            key = { it },
                            label = { enabled ->
                                stringResource(
                                    if (enabled) R.string.settings_toggle_on else R.string.settings_toggle_off,
                                )
                            },
                            onSelect = { dispatch(AppEvent.SetAutoPlayNextEpisode(it)) },
                            railFocus = railFocus,
                        )
                    }
                }

                item(key = "settings-subtitles") {
                    val subtitleStyle = settings.subtitleStyle
                    TvSettingsSection(title = stringResource(R.string.settings_subtitles_section)) {
                        Row(
                            modifier =
                                Modifier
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

                item(key = "settings-audio-subtitles") {
                    TvSettingsSection(title = stringResource(R.string.settings_audio_subtitles_section)) {
                        val prefs = languageSettings.preferences
                        if (prefs == null) {
                            Column(
                                modifier = Modifier.padding(start = 32.dp, end = 44.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (languageSettings.isLoading) {
                                    Text(
                                        text = stringResource(R.string.settings_language_loading),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.mutedText,
                                    )
                                } else {
                                    Text(
                                        text =
                                            languageSettings.error
                                                ?: stringResource(R.string.settings_language_unavailable),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color =
                                            if (languageSettings.error != null) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                colors.mutedText
                                            },
                                    )
                                    TvActionButton(
                                        label = stringResource(R.string.settings_language_retry),
                                        onClick = { dispatch(AppEvent.LoadLanguageSettings) },
                                        modifier = Modifier.focusProperties { left = railFocus },
                                    )
                                }
                            }
                        } else {
                            val audioValue =
                                resolveLanguageDisplayName(
                                    code = prefs.audioLanguage,
                                    availableLanguages = languageSettings.availableLanguages,
                                    defaultLabel = stringResource(R.string.settings_language_original_default),
                                )
                            val subtitleValue =
                                resolveLanguageDisplayName(
                                    code = prefs.subtitleLanguage,
                                    availableLanguages = languageSettings.availableLanguages,
                                    defaultLabel = stringResource(R.string.settings_language_none),
                                )
                            val rememberTracksEnabled =
                                prefs.rememberAudioSelections && prefs.rememberSubtitleSelections

                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (languageSettings.error != null) {
                                    Text(
                                        text = languageSettings.error,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.padding(start = 32.dp, end = 44.dp),
                                    )
                                }
                                TvLanguagePickerButton(
                                    label = stringResource(R.string.settings_preferred_audio_language_label),
                                    value = audioValue,
                                    onClick = { openLanguagePicker(TvLanguagePickerKind.Audio) },
                                    modifier =
                                        Modifier
                                            .padding(start = 32.dp, end = 44.dp)
                                            .widthIn(max = 640.dp)
                                            .fillMaxWidth()
                                            .focusRequester(audioLanguageFocus)
                                            .focusProperties { left = railFocus },
                                )
                                TvLanguagePickerButton(
                                    label = stringResource(R.string.settings_preferred_subtitle_language_label),
                                    value = subtitleValue,
                                    onClick = { openLanguagePicker(TvLanguagePickerKind.Subtitle) },
                                    modifier =
                                        Modifier
                                            .padding(start = 32.dp, end = 44.dp)
                                            .widthIn(max = 640.dp)
                                            .fillMaxWidth()
                                            .focusRequester(subtitleLanguageFocus)
                                            .focusProperties {
                                                left = railFocus
                                                down = subtitleModeFirstFocus
                                            },
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = stringResource(R.string.settings_subtitle_mode_label),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.mutedText,
                                        modifier = Modifier.padding(start = 32.dp, end = 44.dp),
                                    )
                                    TvSettingsChipRow(
                                        items = SUBTITLE_MODES,
                                        selectedItem = prefs.subtitleMode,
                                        key = { it.name },
                                        label = { subtitleModeLabel(it) },
                                        onSelect = { mode ->
                                            dispatch(
                                                AppEvent.UpdateLanguagePreferences(
                                                    prefs.copy(subtitleMode = mode),
                                                ),
                                            )
                                        },
                                        railFocus = railFocus,
                                        firstItemFocus = subtitleModeFirstFocus,
                                    )
                                    Text(
                                        text = subtitleModeDescription(prefs.subtitleMode),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.mutedText,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(start = 32.dp, end = 44.dp),
                                    )
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = stringResource(R.string.settings_remember_tracks_label),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.mutedText,
                                        modifier = Modifier.padding(start = 32.dp, end = 44.dp),
                                    )
                                    TvSettingsChipRow(
                                        items = REMEMBER_TRACK_OPTIONS,
                                        selectedItem = rememberTracksEnabled,
                                        key = { it },
                                        label = { enabled ->
                                            stringResource(
                                                if (enabled) R.string.settings_toggle_on else R.string.settings_toggle_off,
                                            )
                                        },
                                        onSelect = { enabled ->
                                            dispatch(
                                                AppEvent.UpdateLanguagePreferences(
                                                    prefs.copy(
                                                        rememberAudioSelections = enabled,
                                                        rememberSubtitleSelections = enabled,
                                                    ),
                                                ),
                                            )
                                        },
                                        railFocus = railFocus,
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "settings-idle-screen") {
                    TvSettingsSection(title = stringResource(R.string.settings_idle_screen_section)) {
                        TvSettingsChipRow(
                            items = idleTimeoutOptions,
                            selectedItem = IdleTimeoutOption(settings.idleTimeoutMinutes),
                            key = { it.minutes?.toInt() ?: -1 },
                            label = { option ->
                                val minutes = option.minutes
                                if (minutes == null) {
                                    stringResource(R.string.settings_idle_screen_off)
                                } else {
                                    stringResource(R.string.settings_idle_screen_minutes, minutes.toInt())
                                }
                            },
                            onSelect = { dispatch(AppEvent.SetIdleTimeoutMinutes(it.minutes)) },
                            railFocus = railFocus,
                        )
                    }
                }

                item(key = "settings-account") {
                    TvSettingsSection(title = stringResource(R.string.settings_account_section)) {
                        Column(
                            modifier =
                                Modifier
                                    .padding(start = 32.dp, end = 44.dp)
                                    .widthIn(max = 640.dp)
                                    .fillMaxWidth()
                                    .clip(ACCOUNT_CARD_SHAPE)
                                    .background(colors.railSurface)
                                    .border(1.dp, colors.subtleBorder.copy(alpha = 0.55f), ACCOUNT_CARD_SHAPE)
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
                            if (libraryScan.canScan) {
                                TvLibraryScanControls(
                                    libraryScan = libraryScan,
                                    libraries = libraries,
                                    railFocus = railFocus,
                                    dispatch = dispatch,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            TvActionButton(
                                label = stringResource(R.string.settings_sign_out),
                                onClick = { dispatch(AppEvent.SignOut) },
                                modifier = Modifier.focusProperties { left = railFocus },
                            )
                        }
                    }
                }

                if (lastCrashLog != null) {
                    item(key = "settings-crash-log") {
                        TvSettingsSection(title = stringResource(R.string.settings_diagnostics_section)) {
                            Column(
                                modifier =
                                    Modifier
                                        .padding(start = 32.dp, end = 44.dp)
                                        .widthIn(max = 640.dp)
                                        .fillMaxWidth()
                                        .clip(ACCOUNT_CARD_SHAPE)
                                        .background(colors.railSurface)
                                        .border(1.dp, colors.subtleBorder.copy(alpha = 0.55f), ACCOUNT_CARD_SHAPE)
                                        .padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_last_crash_label),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.mutedText,
                                )
                                Text(
                                    text = lastCrashLog,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = Color.White.copy(alpha = 0.9f),
                                    maxLines = 18,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                TvActionButton(
                                    label = stringResource(R.string.settings_clear_crash_log),
                                    onClick = { dispatch(AppEvent.ClearCrashLog) },
                                    modifier = Modifier.focusProperties { left = railFocus },
                                )
                            }
                        }
                    }
                }

                if (aboutInfo != null) {
                    item(key = "settings-about") {
                        TvAboutSection(
                            aboutInfo = aboutInfo,
                            railFocus = railFocus,
                            licensesButtonFocus = openSourceLicensesFocus,
                            onOpenLicenses = { showLicensesOverlay = true },
                        )
                    }
                }
            }
        }

        val activePicker = activeLanguagePicker
        val prefs = languageSettings.preferences
        if (activePicker != null && prefs != null) {
            val isAudio = activePicker == TvLanguagePickerKind.Audio
            TvLanguagePickerOverlay(
                title =
                    stringResource(
                        if (isAudio) {
                            R.string.settings_language_picker_audio_title
                        } else {
                            R.string.settings_language_picker_subtitle_title
                        },
                    ),
                defaultOptionLabel =
                    stringResource(
                        if (isAudio) {
                            R.string.settings_language_original_default
                        } else {
                            R.string.settings_language_none
                        },
                    ),
                selectedCode = if (isAudio) prefs.audioLanguage else prefs.subtitleLanguage,
                languages = languageSettings.availableLanguages,
                isLoading = languageSettings.isLoading,
                onSelect = { selectedCode ->
                    val updated =
                        if (isAudio) {
                            prefs.copy(audioLanguage = selectedCode)
                        } else {
                            prefs.copy(subtitleLanguage = selectedCode)
                        }
                    dispatch(AppEvent.UpdateLanguagePreferences(updated))
                    dismissLanguagePicker()
                },
                onDismiss = dismissLanguagePicker,
            )
        }

        if (showLicensesOverlay) {
            TvOpenSourceLicensesOverlay(
                onDismiss = dismissLicensesOverlay,
            )
        }
    }
}

@Composable
private fun TvLanguagePickerButton(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val defaultBorder =
        remember(colors.subtleBorder) {
            Border(BorderStroke(1.dp, colors.subtleBorder.copy(alpha = 0.65f)), shape = LANGUAGE_BUTTON_SHAPE)
        }
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = LANGUAGE_BUTTON_SHAPE)
        }
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = LANGUAGE_BUTTON_SHAPE),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = colors.railSurface,
                contentColor = Color.White,
                focusedContainerColor = colors.cardPlaceholder,
                focusedContentColor = Color.White,
            ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
        border =
            ClickableSurfaceDefaults.border(
                border = defaultBorder,
                focusedBorder = focusedBorder,
            ),
        glow = ClickableSurfaceDefaults.glow(),
        modifier = modifier,
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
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
        colors =
            SelectableSurfaceDefaults.colors(
                containerColor = swatchColors.accent,
                contentColor = swatchColors.onAccent,
                focusedContainerColor = swatchColors.accent,
                focusedContentColor = swatchColors.onAccent,
                selectedContainerColor = swatchColors.accent,
                selectedContentColor = swatchColors.onAccent,
                focusedSelectedContainerColor = swatchColors.accent,
                focusedSelectedContentColor = swatchColors.onAccent,
            ),
        scale =
            SelectableSurfaceDefaults.scale(
                focusedScale = 1.12f,
                focusedSelectedScale = 1.12f,
            ),
        border =
            SelectableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)), shape = CircleShape),
                selectedBorder = Border(BorderStroke(2.dp, Color.White.copy(alpha = 0.78f)), shape = CircleShape),
                focusedBorder = Border(BorderStroke(2.5.dp, Color.White), shape = CircleShape),
                focusedSelectedBorder = Border(BorderStroke(2.5.dp, Color.White), shape = CircleShape),
            ),
        glow = SelectableSurfaceDefaults.glow(),
        modifier =
            modifier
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
    firstItemFocus: FocusRequester? = null,
    contentPadding: PaddingValues =
        PaddingValues(
            start = 32.dp,
            end = 44.dp,
            top = 6.dp,
            bottom = 6.dp,
        ),
) {
    val leftToRail =
        remember(railFocus) {
            Modifier.focusProperties { left = railFocus }
        }
    LazyRow(
        modifier =
            modifier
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
                modifier =
                    if (index == 0) {
                        if (firstItemFocus != null) {
                            leftToRail.focusRequester(firstItemFocus)
                        } else {
                            leftToRail
                        }
                    } else {
                        Modifier
                    },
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
        val subtitleRowPadding =
            remember {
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
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) {
    val colors = ButterfinTheme.colors
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.mutedText,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TvLibraryScanControls(
    libraryScan: LibraryScanState,
    libraries: List<LibrarySummary>,
    railFocus: FocusRequester,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val leftToRail =
        remember(railFocus) {
            Modifier.focusProperties { left = railFocus }
        }
    val statusText = libraryScanStatusText(libraryScan)
    val scanBusy = libraryScan.isBusy
    val busyAlpha = if (scanBusy) 0.55f else 1f
    val dimModifier =
        remember(busyAlpha) {
            Modifier.graphicsLayer { alpha = busyAlpha }
        }
    val firstItemModifier =
        remember(leftToRail, dimModifier) {
            leftToRail.then(dimModifier)
        }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.subtleBorder.copy(alpha = 0.45f)),
        )
        Text(
            text = stringResource(R.string.settings_library_scan_label),
            style = MaterialTheme.typography.labelMedium,
            color = colors.mutedText,
        )
        TvActionButton(
            label = stringResource(R.string.settings_rescan_all_libraries),
            onClick = {
                if (!scanBusy) {
                    dispatch(AppEvent.TriggerLibraryScan(libraryId = null))
                }
            },
            modifier = firstItemModifier,
        )
        if (statusText != null) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = colors.accent,
            )
        }
        if (libraryScan.error != null) {
            Text(
                text = libraryScan.error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (libraries.size > 1) {
            LazyRow(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .focusRestorer(),
                contentPadding = LIBRARY_SCAN_CHIPS_PADDING,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(
                    items = libraries,
                    key = { _, lib -> "scan-lib-${lib.id}" },
                    contentType = { _, _ -> "settings-scan-chip" },
                ) { index, lib ->
                    TvFilterChip(
                        label = stringResource(R.string.settings_rescan_library, lib.name),
                        selected = false,
                        onClick = {
                            if (!scanBusy) {
                                dispatch(AppEvent.TriggerLibraryScan(libraryId = lib.id))
                            }
                        },
                        modifier = if (index == 0) firstItemModifier else dimModifier,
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
    }
}

@Composable
private fun TvAboutSection(
    aboutInfo: AppAboutInfo,
    railFocus: FocusRequester,
    licensesButtonFocus: FocusRequester,
    onOpenLicenses: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val debugTag = stringResource(R.string.settings_about_debug_tag)
    val unavailableLabel = stringResource(R.string.settings_about_unavailable)
    val sdrLabel = stringResource(R.string.settings_about_hdr_sdr)
    val linkRows = remember { BUTTERFIN_PROJECT_LINKS.chunked(2) }

    TvSettingsSection(title = stringResource(R.string.settings_about_section)) {
        Column(
            modifier =
                Modifier
                    .padding(start = 32.dp, end = 44.dp)
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .clip(ACCOUNT_CARD_SHAPE)
                    .background(colors.railSurface)
                    .border(1.dp, colors.subtleBorder.copy(alpha = 0.55f), ACCOUNT_CARD_SHAPE)
                    .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                TvAccountField(
                    label = stringResource(R.string.settings_about_app_version_label),
                    value = formatAppVersion(aboutInfo, debugTag),
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                )
                TvAccountField(
                    label = stringResource(R.string.settings_about_core_version_label),
                    value = aboutInfo.coreVersion.trim().ifEmpty { unavailableLabel },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                TvAccountField(
                    label = stringResource(R.string.settings_about_server_version_label),
                    value = formatServerVersion(aboutInfo, unavailableLabel),
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                )
                TvAccountField(
                    label = stringResource(R.string.settings_about_license_label),
                    value = BUTTERFIN_LICENSE,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                TvAccountField(
                    label = stringResource(R.string.settings_about_device_label),
                    value = aboutInfo.deviceModel.trim().ifEmpty { unavailableLabel },
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                )
                TvAccountField(
                    label = stringResource(R.string.settings_about_android_label),
                    value = formatAndroidVersion(aboutInfo.androidVersion, aboutInfo.apiLevel),
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                TvAccountField(
                    label = stringResource(R.string.settings_about_abi_label),
                    value =
                        aboutInfo.primaryAbi
                            ?.trim()
                            .orEmpty()
                            .ifEmpty { unavailableLabel },
                    modifier = Modifier.weight(1f),
                )
                TvAccountField(
                    label = stringResource(R.string.settings_about_hdr_label),
                    value = formatHdrSummary(aboutInfo.hdrCapabilities, sdrLabel),
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                )
            }

            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(colors.subtleBorder.copy(alpha = 0.45f)),
            )

            for (rowLinks in linkRows) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    for (link in rowLinks) {
                        TvAccountField(
                            label = projectLinkLabel(link.kind),
                            value = link.displayHost,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                        )
                    }
                    if (rowLinks.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            TvActionButton(
                label = stringResource(R.string.settings_about_open_source_licenses),
                onClick = onOpenLicenses,
                modifier =
                    Modifier
                        .focusRequester(licensesButtonFocus)
                        .focusProperties { left = railFocus },
            )
        }
    }
}

@Composable
internal fun TvOpenSourceLicensesOverlay(onDismiss: () -> Unit) {
    val colors = ButterfinTheme.colors
    val closeFocus = remember { FocusRequester() }
    val focusedRowBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = LICENSES_ROW_SHAPE)
        }
    val rowShape = ClickableSurfaceDefaults.shape(shape = LICENSES_ROW_SHAPE)
    val rowColors =
        ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = colors.cardPlaceholder,
            focusedContentColor = Color.White,
        )
    val rowScale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f)
    val rowBorder = ClickableSurfaceDefaults.border(focusedBorder = focusedRowBorder)
    val rowGlow = ClickableSurfaceDefaults.glow()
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
        remember(closeFocus) {
            Modifier.focusProperties {
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
                down = closeFocus
            }
        }
    val singleRowFocus =
        remember(closeFocus) {
            Modifier.focusProperties {
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
                up = FocusRequester.Cancel
                down = closeFocus
            }
        }

    BackHandler(onBack = onDismiss)

    LaunchedEffect(Unit) {
        if (!closeFocus.requestFocusSafely()) {
            withFrameNanos {}
            closeFocus.requestFocusSafely()
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.60f))
                .padding(horizontal = 48.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .width(480.dp)
                    .heightIn(max = 460.dp)
                    .testTag(OPEN_SOURCE_LICENSES_OVERLAY_TEST_TAG)
                    .clip(LICENSES_DIALOG_SHAPE)
                    .background(colors.railSurface.copy(alpha = 0.96f))
                    .border(1.dp, colors.subtleBorder.copy(alpha = 0.7f), LICENSES_DIALOG_SHAPE)
                    .focusGroup()
                    .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_about_open_source_licenses),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            ProvideTvPivotScroll(parentFraction = 0.35f) {
                LazyColumn(
                    modifier =
                        Modifier
                            .weight(1f, fill = false)
                            .focusRestorer()
                            .focusGroup(),
                    contentPadding = PaddingValues(vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(
                        items = OPEN_SOURCE_ATTRIBUTIONS,
                        key = { _, item -> item.id },
                        contentType = { _, _ -> "license-row" },
                    ) { index, attribution ->
                        val isFirst = index == 0
                        val isLast = index == OPEN_SOURCE_ATTRIBUTIONS.lastIndex
                        val focusModifier =
                            when {
                                isFirst && isLast -> singleRowFocus
                                isFirst -> firstRowFocus
                                isLast -> lastRowFocus
                                else -> sideLockedFocus
                            }
                        Surface(
                            onClick = {},
                            shape = rowShape,
                            colors = rowColors,
                            scale = rowScale,
                            border = rowBorder,
                            glow = rowGlow,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .then(focusModifier),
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
                                    text = attribution.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier =
                                        Modifier
                                            .weight(1f)
                                            .padding(end = 12.dp),
                                )
                                Text(
                                    text = attribution.license,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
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
                horizontalArrangement = Arrangement.End,
            ) {
                TvActionButton(
                    label = stringResource(R.string.action_close),
                    onClick = onDismiss,
                    primary = true,
                    modifier =
                        Modifier
                            .focusRequester(closeFocus)
                            .focusProperties {
                                left = FocusRequester.Cancel
                                right = FocusRequester.Cancel
                                down = FocusRequester.Cancel
                            },
                )
            }
        }
    }
}
