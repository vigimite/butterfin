package dev.butterfin.app.ui.mobile

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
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
import dev.butterfin.app.ui.shared.DebugDiagnosticsLabels
import dev.butterfin.app.ui.shared.OPEN_SOURCE_ATTRIBUTIONS
import dev.butterfin.app.ui.shared.ProjectLink
import dev.butterfin.app.ui.shared.SEGMENT_SKIP_KINDS
import dev.butterfin.app.ui.shared.SEGMENT_SKIP_MODES
import dev.butterfin.app.ui.shared.SUBTITLE_MODES
import dev.butterfin.app.ui.shared.accentLabel
import dev.butterfin.app.ui.shared.bitrateOptionLabel
import dev.butterfin.app.ui.shared.butterfinColors
import dev.butterfin.app.ui.shared.formatAndroidVersion
import dev.butterfin.app.ui.shared.formatAppVersion
import dev.butterfin.app.ui.shared.formatDebugDiagnostics
import dev.butterfin.app.ui.shared.formatHdrSummary
import dev.butterfin.app.ui.shared.formatServerVersion
import dev.butterfin.app.ui.shared.libraryScanStatusText
import dev.butterfin.app.ui.shared.modeFor
import dev.butterfin.app.ui.shared.projectLinkLabel
import dev.butterfin.app.ui.shared.resolveLanguageDisplayName
import dev.butterfin.app.ui.shared.segmentKindSettingsLabel
import dev.butterfin.app.ui.shared.segmentSkipModeLabel
import dev.butterfin.app.ui.shared.subtitleModeDescription
import dev.butterfin.app.ui.shared.subtitleModeLabel
import dev.butterfin.app.ui.shared.withMode
import kotlinx.coroutines.delay
import uniffi.butterfin_core.AccentPalette
import uniffi.butterfin_core.AppSettings
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.LanguageOption
import uniffi.butterfin_core.LibrarySummary
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.SubtitleBackground
import uniffi.butterfin_core.SubtitleColor
import uniffi.butterfin_core.SubtitleEdge
import uniffi.butterfin_core.SubtitlePosition
import uniffi.butterfin_core.SubtitleSize
import java.util.Locale

private val MOBILE_LANGUAGE_ROW_SHAPE = RoundedCornerShape(10.dp)
private val MOBILE_ACCOUNT_CARD_SHAPE = RoundedCornerShape(12.dp)
private val MOBILE_REMEMBER_TRACK_OPTIONS: List<Boolean> = listOf(true, false)
private val AUTO_PLAY_OPTIONS: List<Boolean> = listOf(true, false)
private const val COPIED_FEEDBACK_DURATION_MS = 2_500L

private enum class MobileLanguagePickerKind {
    Audio,
    Subtitle,
}

@Composable
internal fun MobileSettingsScreen(
    session: SessionSummary,
    settings: AppSettings,
    bitrateOptions: List<BitrateOption>,
    seekIntervalOptions: List<UInt>,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
    languageSettings: LanguageSettingsState = LanguageSettingsState(),
    libraryScan: LibraryScanState = LibraryScanState(),
    libraries: List<LibrarySummary> = emptyList(),
    lastCrashLog: String? = null,
    aboutInfo: AppAboutInfo? = null,
) {
    val colors = ButterfinTheme.colors
    var activeLanguagePicker by remember { mutableStateOf<MobileLanguagePickerKind?>(null) }
    var showLicensesDialog by remember { mutableStateOf(false) }
    val openLanguagePicker: (MobileLanguagePickerKind) -> Unit = { kind ->
        if (languageSettings.availableLanguages.isEmpty() && !languageSettings.isLoading) {
            dispatch(AppEvent.LoadLanguageSettings)
        }
        activeLanguagePicker = kind
    }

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

        item(key = "settings-auto-play") {
            MobileSettingsSection(title = stringResource(R.string.settings_auto_play_next_section)) {
                MobileSettingsChipRow(
                    items = AUTO_PLAY_OPTIONS,
                    selectedItem = settings.autoPlayNextEpisode,
                    label = { enabled ->
                        stringResource(
                            if (enabled) R.string.settings_toggle_on else R.string.settings_toggle_off,
                        )
                    },
                    onSelect = { dispatch(AppEvent.SetAutoPlayNextEpisode(it)) },
                )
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

        item(key = "settings-audio-subtitles") {
            MobileSettingsSection(title = stringResource(R.string.settings_audio_subtitles_section)) {
                val prefs = languageSettings.preferences
                if (prefs == null) {
                    if (languageSettings.isLoading) {
                        Text(
                            text = stringResource(R.string.settings_language_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.mutedText,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                            OutlinedButton(onClick = { dispatch(AppEvent.LoadLanguageSettings) }) {
                                Text(stringResource(R.string.settings_language_retry))
                            }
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

                    if (languageSettings.error != null) {
                        Text(
                            text = languageSettings.error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    MobileLanguagePickerButton(
                        label = stringResource(R.string.settings_preferred_audio_language_label),
                        value = audioValue,
                        onClick = { openLanguagePicker(MobileLanguagePickerKind.Audio) },
                    )
                    MobileLanguagePickerButton(
                        label = stringResource(R.string.settings_preferred_subtitle_language_label),
                        value = subtitleValue,
                        onClick = { openLanguagePicker(MobileLanguagePickerKind.Subtitle) },
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.settings_subtitle_mode_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.mutedText,
                        )
                        MobileSettingsChipRow(
                            items = SUBTITLE_MODES,
                            selectedItem = prefs.subtitleMode,
                            label = { subtitleModeLabel(it) },
                            onSelect = { mode ->
                                dispatch(
                                    AppEvent.UpdateLanguagePreferences(
                                        prefs.copy(subtitleMode = mode),
                                    ),
                                )
                            },
                        )
                        Text(
                            text = subtitleModeDescription(prefs.subtitleMode),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.mutedText,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.settings_remember_tracks_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.mutedText,
                        )
                        MobileSettingsChipRow(
                            items = MOBILE_REMEMBER_TRACK_OPTIONS,
                            selectedItem = rememberTracksEnabled,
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
                        )
                    }
                }
            }
        }

        item(key = "settings-account") {
            MobileSettingsSection(title = stringResource(R.string.settings_account_section)) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(MOBILE_ACCOUNT_CARD_SHAPE)
                            .background(colors.railSurface)
                            .border(1.dp, colors.subtleBorder.copy(alpha = 0.55f), MOBILE_ACCOUNT_CARD_SHAPE)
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
                    if (libraryScan.canScan) {
                        MobileLibraryScanControls(
                            libraryScan = libraryScan,
                            libraries = libraries,
                            dispatch = dispatch,
                        )
                    }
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

        if (lastCrashLog != null) {
            item(key = "settings-crash-log") {
                MobileSettingsSection(title = stringResource(R.string.settings_diagnostics_section)) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(MOBILE_ACCOUNT_CARD_SHAPE)
                                .background(colors.railSurface)
                                .border(1.dp, colors.subtleBorder.copy(alpha = 0.55f), MOBILE_ACCOUNT_CARD_SHAPE)
                                .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_last_crash_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.mutedText,
                        )
                        SelectionContainer {
                            Text(
                                text = lastCrashLog,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = Color.White.copy(alpha = 0.9f),
                                maxLines = 18,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = { dispatch(AppEvent.ClearCrashLog) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.settings_clear_crash_log))
                        }
                    }
                }
            }
        }

        if (aboutInfo != null) {
            item(key = "settings-about") {
                MobileAboutSection(
                    aboutInfo = aboutInfo,
                    onOpenLicenses = { showLicensesDialog = true },
                )
            }
        }
    }

    val activePicker = activeLanguagePicker
    val prefs = languageSettings.preferences
    if (activePicker != null && prefs != null) {
        val isAudio = activePicker == MobileLanguagePickerKind.Audio
        MobileLanguagePickerSheet(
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
                activeLanguagePicker = null
            },
            onDismiss = { activeLanguagePicker = null },
        )
    }

    if (showLicensesDialog) {
        MobileOpenSourceLicensesDialog(
            onDismiss = { showLicensesDialog = false },
        )
    }
}

@Composable
private fun MobileLanguagePickerButton(
    label: String,
    value: String,
    onClick: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    Surface(
        onClick = onClick,
        shape = MOBILE_LANGUAGE_ROW_SHAPE,
        color = colors.railSurface,
        contentColor = Color.White,
        border = BorderStroke(1.dp, colors.subtleBorder.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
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
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = ButterfinIcons.ChevronRight,
                contentDescription = null,
                tint = colors.mutedText,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileLanguagePickerSheet(
    title: String,
    defaultOptionLabel: String,
    selectedCode: String?,
    languages: List<LanguageOption>,
    isLoading: Boolean,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var filterQuery by remember { mutableStateOf("") }
    val normalizedSelected = selectedCode?.trim()?.takeIf { it.isNotEmpty() }
    val allLanguages =
        remember(languages, normalizedSelected) {
            if (
                normalizedSelected != null &&
                languages.none { it.code.equals(normalizedSelected, ignoreCase = true) }
            ) {
                listOf(
                    LanguageOption(
                        code = normalizedSelected,
                        displayName = normalizedSelected.uppercase(Locale.ROOT),
                    ),
                ) + languages
            } else {
                languages
            }
        }
    val trimmedQuery = filterQuery.trim()
    val filteredLanguages =
        remember(allLanguages, trimmedQuery) {
            if (trimmedQuery.isEmpty()) {
                allLanguages
            } else {
                allLanguages.filter { option ->
                    option.displayName.contains(trimmedQuery, ignoreCase = true) ||
                        option.code.contains(trimmedQuery, ignoreCase = true)
                }
            }
        }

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
            )

            OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                singleLine = true,
                placeholder = {
                    Text(stringResource(R.string.settings_language_search_placeholder))
                },
                leadingIcon = {
                    Icon(
                        imageVector = ButterfinIcons.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon =
                    if (filterQuery.isNotEmpty()) {
                        {
                            TextButton(onClick = { filterQuery = "" }) {
                                Text(stringResource(R.string.action_clear))
                            }
                        }
                    } else {
                        null
                    },
                modifier = Modifier.fillMaxWidth(),
            )

            if (isLoading && languages.isEmpty()) {
                Text(
                    text = stringResource(R.string.settings_language_loading),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText,
                )
            }

            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (trimmedQuery.isEmpty()) {
                    item(key = "lang-default", contentType = "language-option") {
                        MobileLanguageOptionRow(
                            label = defaultOptionLabel,
                            selected = normalizedSelected == null,
                            onClick = { onSelect(null) },
                        )
                    }
                }

                if (trimmedQuery.isNotEmpty() && filteredLanguages.isEmpty()) {
                    item(key = "lang-empty", contentType = "language-empty") {
                        Text(
                            text = stringResource(R.string.settings_language_no_matches, trimmedQuery),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.mutedText,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                } else {
                    items(
                        items = filteredLanguages,
                        key = { option -> "lang-${option.code}" },
                        contentType = { "language-option" },
                    ) { option ->
                        MobileLanguageOptionRow(
                            label = option.displayName,
                            selected = normalizedSelected?.equals(option.code, ignoreCase = true) == true,
                            onClick = { onSelect(option.code) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileLanguageOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    Surface(
        onClick = onClick,
        shape = MOBILE_LANGUAGE_ROW_SHAPE,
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
                text = label,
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
        border =
            BorderStroke(
                width = if (selected) 2.5.dp else 1.dp,
                color = if (selected) Color.White else Color.White.copy(alpha = 0.16f),
            ),
        modifier =
            Modifier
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
    maxLines: Int = 1,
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
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MobileLibraryScanControls(
    libraryScan: LibraryScanState,
    libraries: List<LibrarySummary>,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val statusText = libraryScanStatusText(libraryScan)
    val scanBusy = libraryScan.isBusy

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
        OutlinedButton(
            onClick = { dispatch(AppEvent.TriggerLibraryScan(libraryId = null)) },
            enabled = !scanBusy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.settings_rescan_all_libraries))
        }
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
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (lib in libraries) {
                    FilterChip(
                        selected = false,
                        enabled = !scanBusy,
                        onClick = { dispatch(AppEvent.TriggerLibraryScan(libraryId = lib.id)) },
                        label = {
                            Text(stringResource(R.string.settings_rescan_library, lib.name))
                        },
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
private fun MobileAboutSection(
    aboutInfo: AppAboutInfo,
    onOpenLicenses: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val context = LocalContext.current
    var copiedFeedbackVersion by remember { mutableIntStateOf(0) }
    var showCopiedFeedback by remember { mutableStateOf(false) }

    LaunchedEffect(copiedFeedbackVersion) {
        if (copiedFeedbackVersion > 0) {
            showCopiedFeedback = true
            delay(COPIED_FEEDBACK_DURATION_MS)
            showCopiedFeedback = false
        }
    }

    val appVersionLabel = stringResource(R.string.settings_about_app_version_label)
    val coreVersionLabel = stringResource(R.string.settings_about_core_version_label)
    val serverVersionLabel = stringResource(R.string.settings_about_server_version_label)
    val deviceLabel = stringResource(R.string.settings_about_device_label)
    val androidLabel = stringResource(R.string.settings_about_android_label)
    val abiLabel = stringResource(R.string.settings_about_abi_label)
    val hdrLabel = stringResource(R.string.settings_about_hdr_label)
    val licenseLabel = stringResource(R.string.settings_about_license_label)
    val debugTag = stringResource(R.string.settings_about_debug_tag)
    val unavailableLabel = stringResource(R.string.settings_about_unavailable)
    val sdrLabel = stringResource(R.string.settings_about_hdr_sdr)
    val clipLabel = stringResource(R.string.settings_about_debug_info_clip_label)

    val diagnosticsLabels =
        DebugDiagnosticsLabels(
            appVersion = appVersionLabel,
            coreVersion = coreVersionLabel,
            serverVersion = serverVersionLabel,
            device = deviceLabel,
            android = androidLabel,
            abi = abiLabel,
            hdr = hdrLabel,
            debugTag = debugTag,
            unavailable = unavailableLabel,
            sdr = sdrLabel,
        )

    MobileSettingsSection(title = stringResource(R.string.settings_about_section)) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(MOBILE_ACCOUNT_CARD_SHAPE)
                    .background(colors.railSurface)
                    .border(1.dp, colors.subtleBorder.copy(alpha = 0.55f), MOBILE_ACCOUNT_CARD_SHAPE)
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MobileAccountField(
                label = appVersionLabel,
                value = formatAppVersion(aboutInfo, debugTag),
                maxLines = 2,
            )
            MobileAccountField(
                label = coreVersionLabel,
                value = aboutInfo.coreVersion.trim().ifEmpty { unavailableLabel },
            )
            MobileAccountField(
                label = serverVersionLabel,
                value = formatServerVersion(aboutInfo, unavailableLabel),
                maxLines = 2,
            )
            MobileAccountField(
                label = deviceLabel,
                value = aboutInfo.deviceModel.trim().ifEmpty { unavailableLabel },
                maxLines = 2,
            )
            MobileAccountField(
                label = androidLabel,
                value = formatAndroidVersion(aboutInfo.androidVersion, aboutInfo.apiLevel),
            )
            MobileAccountField(
                label = abiLabel,
                value =
                    aboutInfo.primaryAbi
                        ?.trim()
                        .orEmpty()
                        .ifEmpty { unavailableLabel },
            )
            MobileAccountField(
                label = hdrLabel,
                value = formatHdrSummary(aboutInfo.hdrCapabilities, sdrLabel),
                maxLines = 2,
            )
            MobileAccountField(
                label = licenseLabel,
                value = BUTTERFIN_LICENSE,
            )

            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(colors.subtleBorder.copy(alpha = 0.45f)),
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (link in BUTTERFIN_PROJECT_LINKS) {
                    MobileAboutLinkRow(
                        link = link,
                        onClick = { openExternalUrl(context, link.url) },
                    )
                }
            }

            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(colors.subtleBorder.copy(alpha = 0.45f)),
            )

            OutlinedButton(
                onClick = {
                    val diagnostics = formatDebugDiagnostics(aboutInfo, diagnosticsLabels)
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(ClipData.newPlainText(clipLabel, diagnostics))
                        copiedFeedbackVersion += 1
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.settings_about_copy_debug_info))
            }

            if (showCopiedFeedback) {
                Text(
                    text = stringResource(R.string.settings_about_copied_debug_info),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.accent,
                )
            }

            OutlinedButton(
                onClick = onOpenLicenses,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.settings_about_open_source_licenses))
            }
        }
    }
}

@Composable
private fun MobileAboutLinkRow(
    link: ProjectLink,
    onClick: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    Surface(
        onClick = onClick,
        shape = MOBILE_LANGUAGE_ROW_SHAPE,
        color = colors.background.copy(alpha = 0.45f),
        contentColor = Color.White,
        border = BorderStroke(1.dp, colors.subtleBorder.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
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
                    text = projectLinkLabel(link.kind),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = link.displayHost,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = ButterfinIcons.ChevronRight,
                contentDescription = null,
                tint = colors.mutedText,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun MobileOpenSourceLicensesDialog(onDismiss: () -> Unit) {
    val colors = ButterfinTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.railSurface,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Text(text = stringResource(R.string.settings_about_open_source_licenses))
        },
        text = {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                for (attribution in OPEN_SOURCE_ATTRIBUTIONS) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = attribution.name,
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White,
                        )
                        Text(
                            text = attribution.license,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.mutedText,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}

internal fun openExternalUrl(
    context: Context,
    url: String,
) {
    val intent =
        Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
    }
}
