package dev.butterfin.app.ui.mobile

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dev.butterfin.app.R
import dev.butterfin.app.state.AccountPinFlow
import dev.butterfin.app.state.AccountPinState
import dev.butterfin.app.state.AccountPinStep
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DEFAULT_HOME_LAYOUT_PREFERENCES
import dev.butterfin.app.state.LanguageSettingsState
import dev.butterfin.app.state.LibraryScanState
import dev.butterfin.app.state.LocalNetworkPermissionStatus
import dev.butterfin.app.state.QuickConnectAuthorizeState
import dev.butterfin.app.state.ServerEndpointsEditorState
import dev.butterfin.app.state.hasDualEndpoints
import dev.butterfin.app.state.homeSectionKey
import dev.butterfin.app.state.isDefaultHomeLayout
import dev.butterfin.app.state.moveHomeSection
import dev.butterfin.app.state.reconcileHomeLayoutSections
import dev.butterfin.app.ui.player.SubtitleStylePreviewBox
import dev.butterfin.app.ui.player.subtitleBackgroundLabel
import dev.butterfin.app.ui.player.subtitleColorLabel
import dev.butterfin.app.ui.player.subtitleEdgeLabel
import dev.butterfin.app.ui.player.subtitlePositionLabel
import dev.butterfin.app.ui.player.subtitleSizeLabel
import dev.butterfin.app.ui.shared.APP_LANGUAGE_CHOICES
import dev.butterfin.app.ui.shared.AUDIO_NORMALIZATION_MODES
import dev.butterfin.app.ui.shared.AUDIO_OFFSET_MAX_MS
import dev.butterfin.app.ui.shared.AUDIO_OFFSET_MIN_MS
import dev.butterfin.app.ui.shared.AUDIO_OFFSET_STEP_MS
import dev.butterfin.app.ui.shared.AppAboutInfo
import dev.butterfin.app.ui.shared.AppLanguageChoice
import dev.butterfin.app.ui.shared.AppLocaleManager
import dev.butterfin.app.ui.shared.BUTTERFIN_LICENSE
import dev.butterfin.app.ui.shared.BUTTERFIN_PROJECT_LINKS
import dev.butterfin.app.ui.shared.ButterfinIcons
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.DATE_FORMAT_PREFERENCES
import dev.butterfin.app.ui.shared.DebugDiagnosticsLabels
import dev.butterfin.app.ui.shared.OPEN_SOURCE_ATTRIBUTIONS
import dev.butterfin.app.ui.shared.QUICK_CONNECT_AUTHORIZED_CARD_TEST_TAG
import dev.butterfin.app.ui.shared.QUICK_CONNECT_AUTHORIZE_BUTTON_TEST_TAG
import dev.butterfin.app.ui.shared.QUICK_CONNECT_CODE_FIELD_TEST_TAG
import dev.butterfin.app.ui.shared.QUICK_CONNECT_CODE_LENGTH
import dev.butterfin.app.ui.shared.SEGMENT_SKIP_KINDS
import dev.butterfin.app.ui.shared.SEGMENT_SKIP_MODES
import dev.butterfin.app.ui.shared.SERVER_LOCAL_URL_FIELD_TEST_TAG
import dev.butterfin.app.ui.shared.SERVER_REMOTE_URL_FIELD_TEST_TAG
import dev.butterfin.app.ui.shared.SUBTITLE_MODES
import dev.butterfin.app.ui.shared.ServerEndpointBadge
import dev.butterfin.app.ui.shared.SettingsCategory
import dev.butterfin.app.ui.shared.TIME_FORMAT_PREFERENCES
import dev.butterfin.app.ui.shared.URL_KEYBOARD_OPTIONS_DONE
import dev.butterfin.app.ui.shared.URL_KEYBOARD_OPTIONS_NEXT
import dev.butterfin.app.ui.shared.UserAvatar
import dev.butterfin.app.ui.shared.accentLabel
import dev.butterfin.app.ui.shared.accountPinSubtitle
import dev.butterfin.app.ui.shared.accountPinTitle
import dev.butterfin.app.ui.shared.appLanguageLabel
import dev.butterfin.app.ui.shared.appLanguageSummaryLabel
import dev.butterfin.app.ui.shared.appLocaleDisplaySubtitle
import dev.butterfin.app.ui.shared.audioNormalizationModeDescription
import dev.butterfin.app.ui.shared.audioNormalizationModeLabel
import dev.butterfin.app.ui.shared.audioSyncHintLabel
import dev.butterfin.app.ui.shared.bitrateOptionLabel
import dev.butterfin.app.ui.shared.butterfinColors
import dev.butterfin.app.ui.shared.currentDisplayLocale
import dev.butterfin.app.ui.shared.dateFormatOptionLabel
import dev.butterfin.app.ui.shared.dateFormatShortLabel
import dev.butterfin.app.ui.shared.extractQuickConnectDigits
import dev.butterfin.app.ui.shared.filterQuickConnectCodeInput
import dev.butterfin.app.ui.shared.formatAndroidVersion
import dev.butterfin.app.ui.shared.formatAppVersion
import dev.butterfin.app.ui.shared.formatCrashLogForDisplay
import dev.butterfin.app.ui.shared.formatDebugDiagnostics
import dev.butterfin.app.ui.shared.formatHdrSummary
import dev.butterfin.app.ui.shared.formatSampleCalendarDate
import dev.butterfin.app.ui.shared.formatSampleClockTime
import dev.butterfin.app.ui.shared.formatServerVersion
import dev.butterfin.app.ui.shared.formatSyncOffsetMs
import dev.butterfin.app.ui.shared.homeLayoutCustomSummary
import dev.butterfin.app.ui.shared.homeLayoutSummary
import dev.butterfin.app.ui.shared.homeSectionTitle
import dev.butterfin.app.ui.shared.libraryScanStatusText
import dev.butterfin.app.ui.shared.modeFor
import dev.butterfin.app.ui.shared.projectLinkLabel
import dev.butterfin.app.ui.shared.rememberCurrentAppLanguageTag
import dev.butterfin.app.ui.shared.requestFocusSafely
import dev.butterfin.app.ui.shared.resolveAppLanguageChoice
import dev.butterfin.app.ui.shared.resolveLanguageDisplayName
import dev.butterfin.app.ui.shared.savedServerEndpointsSummary
import dev.butterfin.app.ui.shared.segmentKindSettingsLabel
import dev.butterfin.app.ui.shared.segmentSkipModeLabel
import dev.butterfin.app.ui.shared.serverEndpointsConfigSummary
import dev.butterfin.app.ui.shared.settingsCategories
import dev.butterfin.app.ui.shared.settingsCategoryIcon
import dev.butterfin.app.ui.shared.settingsCategoryLabel
import dev.butterfin.app.ui.shared.startupBehaviorDescription
import dev.butterfin.app.ui.shared.startupBehaviorLabel
import dev.butterfin.app.ui.shared.subtitleModeDescription
import dev.butterfin.app.ui.shared.subtitleModeLabel
import dev.butterfin.app.ui.shared.timeFormatOptionLabel
import dev.butterfin.app.ui.shared.timeFormatShortLabel
import dev.butterfin.app.ui.shared.withMode
import kotlinx.coroutines.delay
import uniffi.butterfin_core.AccentPalette
import uniffi.butterfin_core.AppSettings
import uniffi.butterfin_core.AudioNormalizationMode
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.DateFormatPreference
import uniffi.butterfin_core.HomeLayoutPreferences
import uniffi.butterfin_core.LanguageOption
import uniffi.butterfin_core.LibrarySummary
import uniffi.butterfin_core.MediaSegmentKind
import uniffi.butterfin_core.SavedServer
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.StartupBehavior
import uniffi.butterfin_core.SubtitleBackground
import uniffi.butterfin_core.SubtitleColor
import uniffi.butterfin_core.SubtitleEdge
import uniffi.butterfin_core.SubtitlePosition
import uniffi.butterfin_core.SubtitleSize
import uniffi.butterfin_core.TimeFormatPreference
import java.util.Locale

private val MOBILE_CATEGORY_CARD_SHAPE = RoundedCornerShape(14.dp)
private val MOBILE_CATEGORY_ICON_SHAPE = RoundedCornerShape(10.dp)
private val MOBILE_LANGUAGE_ROW_SHAPE = RoundedCornerShape(10.dp)
private val MOBILE_HUB_PADDING = PaddingValues(16.dp)
private val MOBILE_SUBSCREEN_PADDING = PaddingValues(16.dp)
private const val COPIED_FEEDBACK_DURATION_MS = 2_500L
internal const val MOBILE_SERVER_ENDPOINTS_SHEET_TEST_TAG = "mobile-server-endpoints-sheet"
internal const val MOBILE_HOME_LAYOUT_SHEET_TEST_TAG = "mobile-home-layout-sheet"

private sealed interface MobileSettingsSheet {
    data object Bitrate : MobileSettingsSheet

    data object SeekBack : MobileSettingsSheet

    data object SeekForward : MobileSettingsSheet

    data class SkipSegment(
        val kind: MediaSegmentKind,
    ) : MobileSettingsSheet

    data object AudioLeveling : MobileSettingsSheet

    data object AudioLanguage : MobileSettingsSheet

    data object SubtitleLanguage : MobileSettingsSheet

    data object SubtitleMode : MobileSettingsSheet

    data object AppLanguage : MobileSettingsSheet

    data object TimeFormat : MobileSettingsSheet

    data object DateFormat : MobileSettingsSheet

    data object HomeLayout : MobileSettingsSheet

    data object StartupBehavior : MobileSettingsSheet

    data object RescanLibrary : MobileSettingsSheet

    data class ManageServer(
        val serverId: String,
    ) : MobileSettingsSheet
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
    homeLayout: HomeLayoutPreferences = DEFAULT_HOME_LAYOUT_PREFERENCES,
    accountPin: AccountPinState? = null,
    savedServers: List<SavedServer> = emptyList(),
    removingServerId: String? = null,
    localNetworkPermission: LocalNetworkPermissionStatus = LocalNetworkPermissionStatus.Granted,
    serverEndpointsEditor: ServerEndpointsEditorState? = null,
    quickConnectAuthorize: QuickConnectAuthorizeState = QuickConnectAuthorizeState(),
    lastCrashLog: String? = null,
    aboutInfo: AppAboutInfo? = null,
    currentAppLanguageTag: String? = rememberCurrentAppLanguageTag(),
    onSelectAppLanguage: ((String?) -> Unit)? = null,
) {
    val context = LocalContext.current
    var localAppLanguageTag by remember(currentAppLanguageTag) { mutableStateOf(currentAppLanguageTag) }
    val activeAppLanguageTag = if (onSelectAppLanguage != null) currentAppLanguageTag else localAppLanguageTag
    val handleSelectAppLanguage: (String?) -> Unit = { tag ->
        if (onSelectAppLanguage != null) {
            onSelectAppLanguage(tag)
        } else {
            localAppLanguageTag = tag
            AppLocaleManager.setAppLanguage(context, tag)
        }
    }
    val displayedServers =
        remember(savedServers, session) {
            savedServers.ifEmpty {
                listOf(
                    SavedServer(
                        serverId = session.serverId,
                        serverName = session.serverName,
                        serverUrl = session.serverUrl,
                        localUrl = session.localUrl,
                        remoteUrl = session.remoteUrl,
                        activeEndpointKind = session.activeEndpointKind,
                    ),
                )
            }
        }
    var activeCategory by rememberSaveable { mutableStateOf<SettingsCategory?>(null) }
    var activeSheet by remember { mutableStateOf<MobileSettingsSheet?>(null) }
    var pendingRemoveServer by remember { mutableStateOf<SavedServer?>(null) }
    var showLicensesDialog by remember { mutableStateOf(false) }

    LaunchedEffect(displayedServers) {
        val managing = activeSheet as? MobileSettingsSheet.ManageServer
        if (managing != null && displayedServers.none { it.serverId == managing.serverId }) {
            activeSheet = null
        }
        val removing = pendingRemoveServer
        if (removing != null && displayedServers.none { it.serverId == removing.serverId }) {
            pendingRemoveServer = null
        }
    }

    val openSheet: (MobileSettingsSheet) -> Unit = { sheet ->
        if (
            (sheet == MobileSettingsSheet.AudioLanguage || sheet == MobileSettingsSheet.SubtitleLanguage) &&
            languageSettings.availableLanguages.isEmpty() &&
            !languageSettings.isLoading
        ) {
            dispatch(AppEvent.LoadLanguageSettings)
        }
        activeSheet = sheet
    }

    val closeCategory = {
        if (
            activeCategory == SettingsCategory.QuickConnect &&
            quickConnectAuthorize != QuickConnectAuthorizeState()
        ) {
            dispatch(AppEvent.ResetQuickConnectAuthorize)
        }
        activeCategory = null
    }

    BackHandler(enabled = activeCategory != null, onBack = closeCategory)

    val currentCategory = activeCategory
    if (currentCategory == null) {
        MobileSettingsCategoryHub(
            session = session,
            settings = settings,
            savedServerCount = displayedServers.size,
            languageSettings = languageSettings,
            libraries = libraries,
            homeLayout = homeLayout,
            aboutInfo = aboutInfo,
            currentAppLanguageTag = activeAppLanguageTag,
            onSelectCategory = { activeCategory = it },
            modifier = modifier,
        )
    } else {
        MobileSettingsCategorySubScreen(
            category = currentCategory,
            session = session,
            settings = settings,
            bitrateOptions = bitrateOptions,
            seekIntervalOptions = seekIntervalOptions,
            languageSettings = languageSettings,
            libraryScan = libraryScan,
            libraries = libraries,
            homeLayout = homeLayout,
            savedServers = displayedServers,
            removingServerId = removingServerId,
            localNetworkPermission = localNetworkPermission,
            quickConnectAuthorize = quickConnectAuthorize,
            lastCrashLog = lastCrashLog,
            aboutInfo = aboutInfo,
            currentAppLanguageTag = activeAppLanguageTag,
            onBack = closeCategory,
            onOpenSheet = openSheet,
            onOpenLicenses = { showLicensesDialog = true },
            dispatch = dispatch,
            modifier = modifier,
        )
    }

    MobileSettingsSheetHost(
        activeSheet = activeSheet,
        settings = settings,
        bitrateOptions = bitrateOptions,
        seekIntervalOptions = seekIntervalOptions,
        languageSettings = languageSettings,
        libraries = libraries,
        homeLayout = homeLayout,
        savedServers = displayedServers,
        currentAppLanguageTag = activeAppLanguageTag,
        onSelectAppLanguage = handleSelectAppLanguage,
        onRequestRemoveServer = { server ->
            activeSheet = null
            pendingRemoveServer = server
        },
        dispatch = dispatch,
        onDismiss = { activeSheet = null },
    )

    val confirmRemoveServer = pendingRemoveServer
    if (confirmRemoveServer != null) {
        val isActiveServer = confirmRemoveServer.serverId == session.serverId
        val colors = ButterfinTheme.colors
        AlertDialog(
            onDismissRequest = { pendingRemoveServer = null },
            containerColor = colors.railSurface,
            titleContentColor = Color.White,
            textContentColor = colors.mutedText,
            title = {
                Text(stringResource(R.string.server_remove_confirm_title, confirmRemoveServer.serverName))
            },
            text = {
                Text(
                    stringResource(
                        if (isActiveServer) {
                            R.string.server_remove_active_confirm_message
                        } else {
                            R.string.server_remove_confirm_message
                        },
                    ),
                )
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoveServer = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRemoveServer = null
                        dispatch(AppEvent.RemoveServer(confirmRemoveServer.serverId))
                    },
                ) {
                    Text(
                        text = stringResource(R.string.action_remove),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
        )
    }

    if (showLicensesDialog) {
        MobileOpenSourceLicensesDialog(
            onDismiss = { showLicensesDialog = false },
        )
    }

    if (accountPin != null) {
        val onForgotPin: (() -> Unit)? =
            when (accountPin.step) {
                AccountPinStep.VerifyCurrent -> {
                    { dispatch(AppEvent.RecoverForgottenPin(session.accountId)) }
                }

                AccountPinStep.EnterNew,
                is AccountPinStep.ConfirmNew,
                -> null
            }
        MobilePinSheet(
            title = accountPinTitle(accountPin.flow, accountPin.step),
            subtitle = accountPinSubtitle(accountPin.flow, accountPin.step),
            username = session.username,
            avatarUrl = session.avatarUrl,
            isVerifying = accountPin.isVerifying,
            error = accountPin.error,
            errorNonce = accountPin.errorNonce,
            stepKey = accountPin.flow to accountPin.step,
            onSubmitPin = { pin -> dispatch(AppEvent.SubmitAccountPin(pin)) },
            onDismiss = { dispatch(AppEvent.DismissAccountPinFlow) },
            onForgotPin = onForgotPin,
        )
    }

    if (serverEndpointsEditor != null) {
        MobileServerEndpointsSheet(
            editor = serverEndpointsEditor,
            onSave = { localUrl, remoteUrl, verifyConnectivity ->
                dispatch(
                    AppEvent.SaveServerEndpoints(
                        localUrl = localUrl,
                        remoteUrl = remoteUrl,
                        verifyConnectivity = verifyConnectivity,
                    ),
                )
            },
            onDismiss = { dispatch(AppEvent.DismissServerEndpointsEditor) },
        )
    }
}

@Composable
private fun MobileSettingsCategoryHub(
    session: SessionSummary,
    settings: AppSettings,
    savedServerCount: Int,
    languageSettings: LanguageSettingsState,
    libraries: List<LibrarySummary>,
    homeLayout: HomeLayoutPreferences,
    aboutInfo: AppAboutInfo?,
    currentAppLanguageTag: String?,
    onSelectCategory: (SettingsCategory) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    val playbackSummary =
        stringResource(
            R.string.settings_summary_playback,
            bitrateOptionLabel(BitrateOption(settings.maxBitrateBps)),
            stringResource(
                if (settings.autoPlayNextEpisode) R.string.settings_toggle_on else R.string.settings_toggle_off,
            ),
        )
    val prefs = languageSettings.preferences
    val baseAudioSubtitlesSummary =
        if (prefs == null) {
            stringResource(R.string.settings_subtitle_mode_default)
        } else {
            val audioName =
                resolveLanguageDisplayName(
                    code = prefs.audioLanguage,
                    availableLanguages = languageSettings.availableLanguages,
                    defaultLabel = stringResource(R.string.settings_language_original_default),
                )
            val subtitleName =
                resolveLanguageDisplayName(
                    code = prefs.subtitleLanguage,
                    availableLanguages = languageSettings.availableLanguages,
                    defaultLabel = stringResource(R.string.settings_language_none),
                )
            stringResource(
                R.string.settings_summary_audio_subtitles,
                audioName,
                subtitleName,
                subtitleModeLabel(prefs.subtitleMode),
            )
        }
    val audioSubtitlesSummary =
        if (settings.audioNormalizationMode == AudioNormalizationMode.OFF) {
            baseAudioSubtitlesSummary
        } else {
            stringResource(
                R.string.settings_summary_audio_subtitles_with_leveling,
                baseAudioSubtitlesSummary,
                audioNormalizationModeLabel(settings.audioNormalizationMode),
            )
        }
    val accentSummary = accentLabel(settings.accent)
    val languageSummary = appLanguageSummaryLabel(currentAppLanguageTag)
    val metadataSeparator = stringResource(R.string.metadata_separator)
    val timeSummary =
        if (settings.timeFormat == TimeFormatPreference.SYSTEM) {
            null
        } else {
            timeFormatShortLabel(settings.timeFormat)
        }
    val dateSummary =
        if (settings.dateFormat == DateFormatPreference.SYSTEM) {
            null
        } else {
            dateFormatShortLabel(settings.dateFormat)
        }
    val homeLayoutCustomSummary =
        homeLayoutCustomSummary(homeLayout, libraries, includeDownloads = true)
    val appearanceSummary =
        listOfNotNull(accentSummary, languageSummary, timeSummary, dateSummary, homeLayoutCustomSummary)
            .joinToString(metadataSeparator)
    val accountSummary = session.username
    val serversSummary =
        if (savedServerCount > 1) {
            pluralStringResource(
                R.plurals.settings_summary_servers,
                savedServerCount,
                session.serverName,
                savedServerCount,
            )
        } else {
            session.serverName
        }
    val quickConnectSummary = stringResource(R.string.settings_summary_quick_connect)
    val aboutSummary =
        if (aboutInfo != null) {
            stringResource(R.string.settings_summary_about_version, aboutInfo.appVersionName)
        } else {
            BUTTERFIN_LICENSE
        }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = MOBILE_HUB_PADDING,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(
            items = settingsCategories(isTv = false),
            key = { it.name },
            contentType = { "settings-category" },
        ) { category ->
            val summary =
                when (category) {
                    SettingsCategory.Playback -> playbackSummary
                    SettingsCategory.AudioAndSubtitles -> audioSubtitlesSummary
                    SettingsCategory.Downloads -> mobileDownloadsSettingsSummary(settings)
                    SettingsCategory.Appearance -> appearanceSummary
                    SettingsCategory.Account -> accountSummary
                    SettingsCategory.Servers -> serversSummary
                    SettingsCategory.QuickConnect -> quickConnectSummary
                    SettingsCategory.About -> aboutSummary
                }
            Surface(
                onClick = { onSelectCategory(category) },
                shape = MOBILE_CATEGORY_CARD_SHAPE,
                color = colors.railSurface,
                contentColor = Color.White,
                border = BorderStroke(1.dp, colors.subtleBorder.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(38.dp)
                                .clip(MOBILE_CATEGORY_ICON_SHAPE)
                                .background(colors.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = settingsCategoryIcon(category),
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = settingsCategoryLabel(category),
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = summary,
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
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MobileSettingsCategorySubScreen(
    category: SettingsCategory,
    session: SessionSummary,
    settings: AppSettings,
    bitrateOptions: List<BitrateOption>,
    seekIntervalOptions: List<UInt>,
    languageSettings: LanguageSettingsState,
    libraryScan: LibraryScanState,
    libraries: List<LibrarySummary>,
    homeLayout: HomeLayoutPreferences,
    savedServers: List<SavedServer>,
    removingServerId: String?,
    localNetworkPermission: LocalNetworkPermissionStatus,
    quickConnectAuthorize: QuickConnectAuthorizeState,
    lastCrashLog: String?,
    aboutInfo: AppAboutInfo?,
    currentAppLanguageTag: String?,
    onBack: () -> Unit,
    onOpenSheet: (MobileSettingsSheet) -> Unit,
    onOpenLicenses: () -> Unit,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ButterfinTheme.colors
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MobileBackButton(onClick = onBack)
            Text(
                text = settingsCategoryLabel(category),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 4.dp, end = 16.dp),
            )
        }
        HorizontalDivider(color = colors.subtleBorder.copy(alpha = 0.4f))

        LazyColumn(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .imePadding(),
            contentPadding = MOBILE_SUBSCREEN_PADDING,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            when (category) {
                SettingsCategory.Playback -> {
                    mobilePlaybackCategoryItems(
                        settings = settings,
                        bitrateOptions = bitrateOptions,
                        seekIntervalOptions = seekIntervalOptions,
                        onOpenSheet = onOpenSheet,
                        dispatch = dispatch,
                    )
                }

                SettingsCategory.AudioAndSubtitles -> {
                    mobileAudioAndSubtitlesCategoryItems(
                        settings = settings,
                        languageSettings = languageSettings,
                        onOpenSheet = onOpenSheet,
                        dispatch = dispatch,
                    )
                }

                SettingsCategory.Downloads -> {
                    item(key = "downloads-content", contentType = "downloads-settings") {
                        MobileDownloadsSettingsContent(
                            settings = settings,
                            dispatch = dispatch,
                        )
                    }
                }

                SettingsCategory.Appearance -> {
                    mobileAppearanceCategoryItems(
                        settings = settings,
                        libraries = libraries,
                        homeLayout = homeLayout,
                        currentAppLanguageTag = currentAppLanguageTag,
                        onOpenSheet = onOpenSheet,
                        dispatch = dispatch,
                    )
                }

                SettingsCategory.Account -> {
                    mobileAccountCategoryItems(
                        session = session,
                        settings = settings,
                        onOpenSheet = onOpenSheet,
                        dispatch = dispatch,
                    )
                }

                SettingsCategory.Servers -> {
                    mobileServersCategoryItems(
                        session = session,
                        libraryScan = libraryScan,
                        libraries = libraries,
                        savedServers = savedServers,
                        removingServerId = removingServerId,
                        localNetworkPermission = localNetworkPermission,
                        onOpenSheet = onOpenSheet,
                        dispatch = dispatch,
                    )
                }

                SettingsCategory.QuickConnect -> {
                    mobileQuickConnectCategoryItems(
                        session = session,
                        quickConnectAuthorize = quickConnectAuthorize,
                        dispatch = dispatch,
                    )
                }

                SettingsCategory.About -> {
                    mobileAboutCategoryItems(
                        aboutInfo = aboutInfo,
                        lastCrashLog = lastCrashLog,
                        timeFormat = settings.timeFormat,
                        dateFormat = settings.dateFormat,
                        onOpenLicenses = onOpenLicenses,
                        dispatch = dispatch,
                    )
                }
            }
        }
    }
}

private fun LazyListScope.mobilePlaybackCategoryItems(
    settings: AppSettings,
    bitrateOptions: List<BitrateOption>,
    seekIntervalOptions: List<UInt>,
    onOpenSheet: (MobileSettingsSheet) -> Unit,
    dispatch: (AppEvent) -> Unit,
) {
    item(key = "playback-streaming", contentType = "settings-group") {
        MobileSettingsGroupCard(title = stringResource(R.string.settings_group_streaming)) {
            MobileSettingsSelectRow(
                title = stringResource(R.string.settings_max_bitrate_section),
                value = bitrateOptionLabel(BitrateOption(settings.maxBitrateBps)),
                enabled = bitrateOptions.isNotEmpty(),
                onClick = { onOpenSheet(MobileSettingsSheet.Bitrate) },
            )
        }
    }

    item(key = "playback-controls", contentType = "settings-group") {
        MobileSettingsGroupCard(title = stringResource(R.string.settings_group_controls)) {
            MobileSettingsSelectRow(
                title = stringResource(R.string.settings_seek_back_section),
                value = stringResource(R.string.settings_seconds, settings.seekBackSeconds.toInt()),
                enabled = seekIntervalOptions.isNotEmpty(),
                onClick = { onOpenSheet(MobileSettingsSheet.SeekBack) },
            )
            MobileSettingsRowDivider()
            MobileSettingsSelectRow(
                title = stringResource(R.string.settings_seek_forward_section),
                value = stringResource(R.string.settings_seconds, settings.seekForwardSeconds.toInt()),
                enabled = seekIntervalOptions.isNotEmpty(),
                onClick = { onOpenSheet(MobileSettingsSheet.SeekForward) },
            )
            MobileSettingsRowDivider()
            MobileSettingsToggleRow(
                title = stringResource(R.string.settings_auto_play_next_section),
                checked = settings.autoPlayNextEpisode,
                onCheckedChange = { enabled -> dispatch(AppEvent.SetAutoPlayNextEpisode(enabled)) },
            )
        }
    }

    item(key = "playback-skip-segments", contentType = "settings-group") {
        MobileSettingsGroupCard(title = stringResource(R.string.settings_skip_segments_section)) {
            SEGMENT_SKIP_KINDS.forEachIndexed { index, kind ->
                if (index > 0) {
                    MobileSettingsRowDivider()
                }
                MobileSettingsSelectRow(
                    title = segmentKindSettingsLabel(kind),
                    value = segmentSkipModeLabel(settings.segmentSkipPreferences.modeFor(kind)),
                    onClick = { onOpenSheet(MobileSettingsSheet.SkipSegment(kind)) },
                )
            }
        }
    }
}

private fun LazyListScope.mobileAudioAndSubtitlesCategoryItems(
    settings: AppSettings,
    languageSettings: LanguageSettingsState,
    onOpenSheet: (MobileSettingsSheet) -> Unit,
    dispatch: (AppEvent) -> Unit,
) {
    val prefs = languageSettings.preferences

    item(key = "audio-group", contentType = "settings-group") {
        val offsetMs = settings.audioOffsetMs
        MobileSettingsGroupCard(title = stringResource(R.string.settings_group_audio)) {
            MobileSettingsSelectRow(
                title = stringResource(R.string.settings_audio_leveling_label),
                subtitle = audioNormalizationModeDescription(settings.audioNormalizationMode),
                value = audioNormalizationModeLabel(settings.audioNormalizationMode),
                onClick = { onOpenSheet(MobileSettingsSheet.AudioLeveling) },
            )
            MobileSettingsRowDivider()
            MobileSettingsStepperRow(
                title = stringResource(R.string.settings_default_audio_offset_label),
                subtitle = audioSyncHintLabel(offsetMs),
                value = formatSyncOffsetMs(offsetMs),
                decrementLabel = stringResource(R.string.sync_step_decrease, AUDIO_OFFSET_STEP_MS),
                incrementLabel = stringResource(R.string.sync_step_increase, AUDIO_OFFSET_STEP_MS),
                canDecrement = offsetMs > AUDIO_OFFSET_MIN_MS,
                canIncrement = offsetMs < AUDIO_OFFSET_MAX_MS,
                onDecrement = {
                    val next = (offsetMs - AUDIO_OFFSET_STEP_MS).coerceIn(AUDIO_OFFSET_MIN_MS, AUDIO_OFFSET_MAX_MS)
                    dispatch(AppEvent.SetAudioOffsetMs(next))
                },
                onIncrement = {
                    val next = (offsetMs + AUDIO_OFFSET_STEP_MS).coerceIn(AUDIO_OFFSET_MIN_MS, AUDIO_OFFSET_MAX_MS)
                    dispatch(AppEvent.SetAudioOffsetMs(next))
                },
                resetLabel = stringResource(R.string.sync_reset),
                canReset = offsetMs != 0,
                onReset = { dispatch(AppEvent.SetAudioOffsetMs(0)) },
            )
        }
    }
    item(key = "audio-language-preferences", contentType = "settings-group") {
        val colors = ButterfinTheme.colors
        MobileSettingsGroupCard(title = stringResource(R.string.settings_group_language_preferences)) {
            if (prefs == null) {
                if (languageSettings.isLoading) {
                    Text(
                        text = stringResource(R.string.settings_language_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.mutedText,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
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
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                    MobileSettingsRowDivider()
                    MobileSettingsActionRow(
                        title = stringResource(R.string.settings_language_retry),
                        accented = true,
                        onClick = { dispatch(AppEvent.LoadLanguageSettings) },
                    )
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
                if (languageSettings.error != null) {
                    Text(
                        text = languageSettings.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
                MobileSettingsSelectRow(
                    title = stringResource(R.string.settings_preferred_audio_language_label),
                    value = audioValue,
                    onClick = { onOpenSheet(MobileSettingsSheet.AudioLanguage) },
                )
                MobileSettingsRowDivider()
                MobileSettingsSelectRow(
                    title = stringResource(R.string.settings_preferred_subtitle_language_label),
                    value = subtitleValue,
                    onClick = { onOpenSheet(MobileSettingsSheet.SubtitleLanguage) },
                )
                MobileSettingsRowDivider()
                MobileSettingsSelectRow(
                    title = stringResource(R.string.settings_subtitle_mode_label),
                    subtitle = subtitleModeDescription(prefs.subtitleMode),
                    value = subtitleModeLabel(prefs.subtitleMode),
                    onClick = { onOpenSheet(MobileSettingsSheet.SubtitleMode) },
                )
                MobileSettingsRowDivider()
                MobileSettingsToggleRow(
                    title = stringResource(R.string.settings_remember_audio_track),
                    checked = prefs.rememberAudioSelections,
                    onCheckedChange = { enabled ->
                        dispatch(
                            AppEvent.UpdateLanguagePreferences(
                                prefs.copy(rememberAudioSelections = enabled),
                            ),
                        )
                    },
                )
                MobileSettingsRowDivider()
                MobileSettingsToggleRow(
                    title = stringResource(R.string.settings_remember_subtitle_track),
                    checked = prefs.rememberSubtitleSelections,
                    onCheckedChange = { enabled ->
                        dispatch(
                            AppEvent.UpdateLanguagePreferences(
                                prefs.copy(rememberSubtitleSelections = enabled),
                            ),
                        )
                    },
                )
            }
        }
    }

    item(key = "audio-subtitle-appearance", contentType = "settings-subtitle-appearance") {
        val colors = ButterfinTheme.colors
        val subtitleStyle = settings.subtitleStyle
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_subtitles_section),
                style = MaterialTheme.typography.labelLarge,
                color = colors.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            SubtitleStylePreviewBox(
                style = subtitleStyle,
                isTv = false,
                modifier = Modifier.fillMaxWidth(),
            )
            MobileSettingsGroupCard {
                MobileSettingsCycleRow(
                    title = stringResource(R.string.settings_subtitle_size_label),
                    options = SubtitleSize.entries,
                    selectedItem = subtitleStyle.size,
                    label = { subtitleSizeLabel(it) },
                    onSelect = { size ->
                        dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(size = size)))
                    },
                )
                MobileSettingsRowDivider()
                MobileSettingsCycleRow(
                    title = stringResource(R.string.settings_subtitle_color_label),
                    options = SubtitleColor.entries,
                    selectedItem = subtitleStyle.color,
                    label = { subtitleColorLabel(it) },
                    onSelect = { color ->
                        dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(color = color)))
                    },
                )
                MobileSettingsRowDivider()
                MobileSettingsCycleRow(
                    title = stringResource(R.string.settings_subtitle_background_label),
                    options = SubtitleBackground.entries,
                    selectedItem = subtitleStyle.background,
                    label = { subtitleBackgroundLabel(it) },
                    onSelect = { background ->
                        dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(background = background)))
                    },
                )
                MobileSettingsRowDivider()
                MobileSettingsCycleRow(
                    title = stringResource(R.string.settings_subtitle_edge_label),
                    options = SubtitleEdge.entries,
                    selectedItem = subtitleStyle.edge,
                    label = { subtitleEdgeLabel(it) },
                    onSelect = { edge ->
                        dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(edge = edge)))
                    },
                )
                MobileSettingsRowDivider()
                MobileSettingsCycleRow(
                    title = stringResource(R.string.settings_subtitle_position_label),
                    options = SubtitlePosition.entries,
                    selectedItem = subtitleStyle.position,
                    label = { subtitlePositionLabel(it) },
                    onSelect = { position ->
                        dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(position = position)))
                    },
                )
            }
        }
    }
}

private fun LazyListScope.mobileAppearanceCategoryItems(
    settings: AppSettings,
    libraries: List<LibrarySummary>,
    homeLayout: HomeLayoutPreferences,
    currentAppLanguageTag: String?,
    onOpenSheet: (MobileSettingsSheet) -> Unit,
    dispatch: (AppEvent) -> Unit,
) {
    item(key = "appearance-theme", contentType = "settings-group") {
        val colors = ButterfinTheme.colors
        MobileSettingsGroupCard(title = stringResource(R.string.settings_group_theme)) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.settings_accent_section),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier =
                            Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                    )
                    Text(
                        text = accentLabel(settings.accent),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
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
    }

    item(key = "appearance-language", contentType = "settings-group") {
        MobileSettingsGroupCard(title = stringResource(R.string.settings_group_language)) {
            MobileSettingsSelectRow(
                title = stringResource(R.string.settings_app_language_label),
                value = appLanguageLabel(currentAppLanguageTag),
                onClick = { onOpenSheet(MobileSettingsSheet.AppLanguage) },
            )
        }
    }

    item(key = "appearance-date-time", contentType = "settings-group") {
        val context = LocalContext.current
        val locale = currentDisplayLocale()
        MobileSettingsGroupCard(title = stringResource(R.string.settings_group_date_time)) {
            MobileSettingsSelectRow(
                title = stringResource(R.string.settings_time_format_label),
                subtitle = formatSampleClockTime(context = context, preference = settings.timeFormat, locale = locale),
                value = timeFormatShortLabel(settings.timeFormat),
                onClick = { onOpenSheet(MobileSettingsSheet.TimeFormat) },
            )
            MobileSettingsRowDivider()
            MobileSettingsSelectRow(
                title = stringResource(R.string.settings_date_format_label),
                subtitle = formatSampleCalendarDate(preference = settings.dateFormat, locale = locale),
                value = dateFormatShortLabel(settings.dateFormat),
                onClick = { onOpenSheet(MobileSettingsSheet.DateFormat) },
            )
        }
    }

    item(key = "appearance-home-screen", contentType = "settings-group") {
        MobileSettingsGroupCard(title = stringResource(R.string.settings_group_home_screen)) {
            MobileSettingsSelectRow(
                title = stringResource(R.string.settings_home_layout_label),
                subtitle = stringResource(R.string.settings_home_layout_subtitle),
                value = homeLayoutSummary(homeLayout, libraries, includeDownloads = true),
                onClick = { onOpenSheet(MobileSettingsSheet.HomeLayout) },
            )
        }
    }
}

private fun LazyListScope.mobileAccountCategoryItems(
    session: SessionSummary,
    settings: AppSettings,
    onOpenSheet: (MobileSettingsSheet) -> Unit,
    dispatch: (AppEvent) -> Unit,
) {
    item(key = "account-profile", contentType = "settings-group") {
        MobileSettingsGroupCard(title = stringResource(R.string.settings_group_active_profile)) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UserAvatar(
                    avatarUrl = session.avatarUrl,
                    username = session.username,
                    size = 44.dp,
                    highlighted = true,
                )
                MobileMetadataField(
                    label = stringResource(R.string.settings_username_label),
                    value = session.username,
                    modifier = Modifier.weight(1f),
                )
                MobileMetadataField(
                    label = stringResource(R.string.settings_server_label),
                    value = session.serverName,
                    modifier = Modifier.weight(1f),
                )
            }
            MobileSettingsRowDivider()
            MobileSettingsActionRow(
                title = stringResource(R.string.settings_switch_profile),
                accented = true,
                onClick = { dispatch(AppEvent.OpenProfilePicker) },
            )
            MobileSettingsRowDivider()
            MobileSettingsActionRow(
                title = stringResource(R.string.settings_add_account),
                onClick = { dispatch(AppEvent.OpenAddAccount) },
            )
            MobileSettingsRowDivider()
            MobileSettingsSelectRow(
                title = stringResource(R.string.settings_startup_behavior_label),
                value = startupBehaviorLabel(settings.startupBehavior),
                onClick = { onOpenSheet(MobileSettingsSheet.StartupBehavior) },
            )
            MobileSettingsRowDivider()
            MobileSettingsActionRow(
                title = stringResource(R.string.settings_sign_out),
                destructive = true,
                onClick = { dispatch(AppEvent.SignOut) },
            )
        }
    }

    item(key = "account-profile-pin", contentType = "settings-group") {
        MobileSettingsGroupCard(title = stringResource(R.string.settings_group_profile_pin)) {
            if (!session.hasPin) {
                MobileSettingsActionRow(
                    title = stringResource(R.string.settings_set_profile_pin),
                    onClick = { dispatch(AppEvent.StartAccountPinFlow(AccountPinFlow.Set)) },
                )
            } else {
                MobileSettingsActionRow(
                    title = stringResource(R.string.settings_change_pin),
                    onClick = { dispatch(AppEvent.StartAccountPinFlow(AccountPinFlow.Change)) },
                )
                MobileSettingsRowDivider()
                MobileSettingsActionRow(
                    title = stringResource(R.string.settings_remove_pin),
                    destructive = true,
                    onClick = { dispatch(AppEvent.StartAccountPinFlow(AccountPinFlow.Remove)) },
                )
            }
        }
    }
}

private fun LazyListScope.mobileServersCategoryItems(
    session: SessionSummary,
    libraryScan: LibraryScanState,
    libraries: List<LibrarySummary>,
    savedServers: List<SavedServer>,
    removingServerId: String?,
    localNetworkPermission: LocalNetworkPermissionStatus,
    onOpenSheet: (MobileSettingsSheet) -> Unit,
    dispatch: (AppEvent) -> Unit,
) {
    val isRemovingAny = removingServerId != null

    item(key = "servers-current", contentType = "settings-group") {
        val notSetLabel = stringResource(R.string.settings_server_urls_not_set)
        MobileSettingsGroupCard(title = stringResource(R.string.settings_group_current_server)) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MobileMetadataField(
                    label = stringResource(R.string.settings_server_label),
                    value = session.serverName,
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val colors = ButterfinTheme.colors
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.settings_server_url_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        ServerEndpointBadge(kind = session.activeEndpointKind)
                    }
                    Text(
                        text = session.serverUrl,
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                MobileMetadataField(
                    label = stringResource(R.string.settings_server_local_url_label),
                    value = session.localUrl ?: notSetLabel,
                )
                MobileMetadataField(
                    label = stringResource(R.string.settings_server_remote_url_label),
                    value = session.remoteUrl ?: notSetLabel,
                )
            }
            MobileSettingsRowDivider()
            MobileSettingsSelectRow(
                title = stringResource(R.string.settings_server_urls_label),
                value = serverEndpointsConfigSummary(session),
                enabled = !isRemovingAny,
                onClick = { dispatch(AppEvent.EditServerEndpoints(session.serverId)) },
            )
            if (session.hasDualEndpoints()) {
                MobileSettingsRowDivider()
                MobileSettingsActionRow(
                    title = stringResource(R.string.settings_server_recheck_connection),
                    enabled = !isRemovingAny,
                    onClick = { dispatch(AppEvent.RecheckServerEndpoint) },
                )
            }
            if (localNetworkPermission != LocalNetworkPermissionStatus.Granted) {
                MobileSettingsRowDivider()
                MobileSettingsSelectRow(
                    title = stringResource(R.string.settings_local_network_permission_label),
                    subtitle = stringResource(R.string.settings_local_network_permission_desc),
                    value = stringResource(R.string.settings_local_network_permission_action),
                    enabled = !isRemovingAny,
                    onClick = { dispatch(AppEvent.RequestLocalNetworkPermission) },
                )
            }
        }
    }

    if (libraryScan.canScan) {
        item(key = "servers-library-maintenance", contentType = "settings-group") {
            val colors = ButterfinTheme.colors
            val statusText = libraryScanStatusText(libraryScan)
            val scanBusy = libraryScan.isBusy
            MobileSettingsGroupCard(title = stringResource(R.string.settings_group_library_maintenance)) {
                MobileSettingsActionRow(
                    title = stringResource(R.string.settings_rescan_all_libraries),
                    subtitle = statusText,
                    subtitleColor = colors.accent,
                    enabled = !scanBusy,
                    onClick = { dispatch(AppEvent.TriggerLibraryScan(libraryId = null)) },
                )
                if (libraryScan.error != null) {
                    Text(
                        text = libraryScan.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                if (libraries.size > 1) {
                    MobileSettingsRowDivider()
                    MobileSettingsSelectRow(
                        title = stringResource(R.string.settings_rescan_a_library),
                        value = stringResource(R.string.settings_choose_library),
                        enabled = !scanBusy,
                        onClick = { onOpenSheet(MobileSettingsSheet.RescanLibrary) },
                    )
                }
            }
        }
    }

    item(key = "servers-saved", contentType = "settings-group") {
        MobileSettingsGroupCard(title = stringResource(R.string.settings_group_saved_servers)) {
            savedServers.forEachIndexed { index, server ->
                if (index > 0) {
                    MobileSettingsRowDivider()
                }
                val isActive = server.serverId == session.serverId
                MobileSettingsSelectRow(
                    title = server.serverName,
                    subtitle = server.serverUrl,
                    value =
                        if (isActive) {
                            stringResource(R.string.settings_server_active_badge)
                        } else {
                            savedServerEndpointsSummary(server)
                        },
                    enabled = !isRemovingAny,
                    onClick = { onOpenSheet(MobileSettingsSheet.ManageServer(server.serverId)) },
                )
            }
            if (savedServers.isNotEmpty()) {
                MobileSettingsRowDivider()
            }
            MobileSettingsActionRow(
                title = stringResource(R.string.settings_add_server),
                accented = true,
                enabled = !isRemovingAny,
                onClick = { dispatch(AppEvent.OpenAddServer) },
            )
        }
    }
}

private fun LazyListScope.mobileQuickConnectCategoryItems(
    session: SessionSummary,
    quickConnectAuthorize: QuickConnectAuthorizeState,
    dispatch: (AppEvent) -> Unit,
) {
    item(key = "quick-connect-authorize", contentType = "settings-group") {
        MobileQuickConnectAuthorizeCard(
            session = session,
            state = quickConnectAuthorize,
            dispatch = dispatch,
        )
    }
}

@Composable
private fun MobileQuickConnectAuthorizeCard(
    session: SessionSummary,
    state: QuickConnectAuthorizeState,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    var codeInput by rememberSaveable { mutableStateOf("") }
    val codeFocusRequester = remember { FocusRequester() }

    LaunchedEffect(state.isAuthorized) {
        if (!state.isAuthorized) {
            codeFocusRequester.requestFocusSafely()
        }
    }

    val digits = extractQuickConnectDigits(codeInput)
    val canSubmit = !state.isSubmitting && digits.length == QUICK_CONNECT_CODE_LENGTH
    val submit = {
        if (canSubmit) {
            dispatch(AppEvent.AuthorizeQuickConnect(codeInput))
        }
    }

    MobileSettingsGroupCard(title = stringResource(R.string.settings_summary_quick_connect)) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UserAvatar(
                    avatarUrl = session.avatarUrl,
                    username = session.username,
                    size = 44.dp,
                    highlighted = true,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = session.username,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = session.serverName,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (state.isAuthorized) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag(QUICK_CONNECT_AUTHORIZED_CARD_TEST_TAG)
                            .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(colors.accent.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = ButterfinIcons.Check,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    Text(
                        text = stringResource(R.string.settings_quick_connect_authorized_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = stringResource(R.string.settings_quick_connect_authorized_desc, session.username),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.mutedText,
                        textAlign = TextAlign.Center,
                    )
                    Button(
                        onClick = {
                            codeInput = ""
                            dispatch(AppEvent.ResetQuickConnectAuthorize)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.settings_quick_connect_authorize_another))
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.settings_quick_connect_subtitle, session.username),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.mutedText,
                )

                OutlinedTextField(
                    value = codeInput,
                    onValueChange = { updated ->
                        val filtered = filterQuickConnectCodeInput(updated)
                        if (filtered != codeInput) {
                            codeInput = filtered
                            if (state.error != null) {
                                dispatch(AppEvent.ResetQuickConnectAuthorize)
                            }
                        }
                    },
                    label = { Text(stringResource(R.string.settings_quick_connect_code_label)) },
                    placeholder = { Text(stringResource(R.string.settings_quick_connect_code_placeholder)) },
                    singleLine = true,
                    enabled = !state.isSubmitting,
                    isError = state.error != null,
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done,
                        ),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .focusRequester(codeFocusRequester)
                            .testTag(QUICK_CONNECT_CODE_FIELD_TEST_TAG),
                )

                if (state.error != null) {
                    Text(
                        text = state.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Button(
                    onClick = submit,
                    enabled = canSubmit,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag(QUICK_CONNECT_AUTHORIZE_BUTTON_TEST_TAG),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (state.isSubmitting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                        }
                        Text(
                            text =
                                stringResource(
                                    if (state.isSubmitting) {
                                        R.string.settings_quick_connect_authorizing
                                    } else {
                                        R.string.settings_quick_connect_authorize_action
                                    },
                                ),
                        )
                    }
                }
            }
        }
    }
}

private fun LazyListScope.mobileAboutCategoryItems(
    aboutInfo: AppAboutInfo?,
    lastCrashLog: String?,
    timeFormat: TimeFormatPreference,
    dateFormat: DateFormatPreference,
    onOpenLicenses: () -> Unit,
    dispatch: (AppEvent) -> Unit,
) {
    if (aboutInfo != null) {
        item(key = "about-application", contentType = "settings-group") {
            MobileAboutApplicationCard(aboutInfo = aboutInfo)
        }

        item(key = "about-legal-support", contentType = "settings-group") {
            val context = LocalContext.current
            MobileSettingsGroupCard(title = stringResource(R.string.settings_group_legal_support)) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    MobileMetadataField(
                        label = stringResource(R.string.settings_about_license_label),
                        value = BUTTERFIN_LICENSE,
                    )
                }
                for (link in BUTTERFIN_PROJECT_LINKS) {
                    MobileSettingsRowDivider()
                    MobileSettingsActionRow(
                        title = projectLinkLabel(link.kind),
                        subtitle = link.displayHost,
                        onClick = { openExternalUrl(context, link.url) },
                    )
                }
                MobileSettingsRowDivider()
                MobileSettingsActionRow(
                    title = stringResource(R.string.settings_about_open_source_licenses),
                    onClick = onOpenLicenses,
                )
            }
        }
    }

    if (lastCrashLog != null) {
        item(key = "about-crash-log", contentType = "settings-group") {
            val colors = ButterfinTheme.colors
            val context = LocalContext.current
            val locale = currentDisplayLocale()
            val displayedCrashLog =
                remember(lastCrashLog, context, timeFormat, dateFormat, locale) {
                    formatCrashLogForDisplay(
                        rawCrashLog = lastCrashLog,
                        context = context,
                        timeFormat = timeFormat,
                        dateFormat = dateFormat,
                        locale = locale,
                    )
                }
            MobileSettingsGroupCard(title = stringResource(R.string.settings_diagnostics_section)) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_last_crash_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.mutedText,
                    )
                    SelectionContainer {
                        Text(
                            text = displayedCrashLog,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = Color.White.copy(alpha = 0.9f),
                            maxLines = 18,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                MobileSettingsRowDivider()
                MobileSettingsActionRow(
                    title = stringResource(R.string.settings_clear_crash_log),
                    destructive = true,
                    onClick = { dispatch(AppEvent.ClearCrashLog) },
                )
            }
        }
    }
}

@Composable
private fun MobileAboutApplicationCard(aboutInfo: AppAboutInfo) {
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
    val debugTag = stringResource(R.string.settings_about_debug_tag)
    val unavailableLabel = stringResource(R.string.settings_about_unavailable)
    val sdrLabel = stringResource(R.string.settings_about_hdr_sdr)
    val clipLabel = stringResource(R.string.settings_about_debug_info_clip_label)
    val copiedLabel = stringResource(R.string.settings_about_copied_debug_info)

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

    MobileSettingsGroupCard(title = stringResource(R.string.settings_group_application)) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MobileMetadataField(
                label = appVersionLabel,
                value = formatAppVersion(aboutInfo, debugTag),
                maxLines = 2,
            )
            MobileMetadataField(
                label = coreVersionLabel,
                value = aboutInfo.coreVersion.trim().ifEmpty { unavailableLabel },
            )
            MobileMetadataField(
                label = serverVersionLabel,
                value = formatServerVersion(aboutInfo, unavailableLabel),
                maxLines = 2,
            )
            MobileMetadataField(
                label = deviceLabel,
                value = aboutInfo.deviceModel.trim().ifEmpty { unavailableLabel },
                maxLines = 2,
            )
            MobileMetadataField(
                label = androidLabel,
                value = formatAndroidVersion(aboutInfo.androidVersion, aboutInfo.apiLevel),
            )
            MobileMetadataField(
                label = abiLabel,
                value =
                    aboutInfo.primaryAbi
                        ?.trim()
                        .orEmpty()
                        .ifEmpty { unavailableLabel },
            )
            MobileMetadataField(
                label = hdrLabel,
                value = formatHdrSummary(aboutInfo.hdrCapabilities, sdrLabel),
                maxLines = 2,
            )
        }
        MobileSettingsRowDivider()
        MobileSettingsActionRow(
            title = stringResource(R.string.settings_about_copy_debug_info),
            subtitle = if (showCopiedFeedback) copiedLabel else null,
            subtitleColor = colors.accent,
            accented = true,
            onClick = {
                val diagnostics = formatDebugDiagnostics(aboutInfo, diagnosticsLabels)
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                if (clipboard != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText(clipLabel, diagnostics))
                    copiedFeedbackVersion += 1
                }
            },
        )
    }
}

@Composable
private fun MobileSettingsSheetHost(
    activeSheet: MobileSettingsSheet?,
    settings: AppSettings,
    bitrateOptions: List<BitrateOption>,
    seekIntervalOptions: List<UInt>,
    languageSettings: LanguageSettingsState,
    libraries: List<LibrarySummary>,
    homeLayout: HomeLayoutPreferences,
    savedServers: List<SavedServer>,
    currentAppLanguageTag: String?,
    onSelectAppLanguage: (String?) -> Unit,
    onRequestRemoveServer: (SavedServer) -> Unit,
    dispatch: (AppEvent) -> Unit,
    onDismiss: () -> Unit,
) {
    when (activeSheet) {
        null -> Unit

        MobileSettingsSheet.Bitrate -> {
            MobileOptionPickerSheet(
                title = stringResource(R.string.settings_max_bitrate_section),
                options = bitrateOptions,
                selectedOption = BitrateOption(settings.maxBitrateBps),
                key = { it.maxBitrateBps?.toLong() ?: -1L },
                label = { bitrateOptionLabel(it) },
                onSelect = { option ->
                    dispatch(AppEvent.SetMaxBitrate(option.maxBitrateBps))
                    onDismiss()
                },
                onDismiss = onDismiss,
            )
        }

        MobileSettingsSheet.SeekBack -> {
            MobileOptionPickerSheet(
                title = stringResource(R.string.settings_seek_back_section),
                options = seekIntervalOptions,
                selectedOption = settings.seekBackSeconds,
                key = { it.toInt() },
                label = { stringResource(R.string.settings_seconds, it.toInt()) },
                onSelect = { seconds ->
                    dispatch(AppEvent.SetSeekBackSeconds(seconds))
                    onDismiss()
                },
                onDismiss = onDismiss,
            )
        }

        MobileSettingsSheet.SeekForward -> {
            MobileOptionPickerSheet(
                title = stringResource(R.string.settings_seek_forward_section),
                options = seekIntervalOptions,
                selectedOption = settings.seekForwardSeconds,
                key = { it.toInt() },
                label = { stringResource(R.string.settings_seconds, it.toInt()) },
                onSelect = { seconds ->
                    dispatch(AppEvent.SetSeekForwardSeconds(seconds))
                    onDismiss()
                },
                onDismiss = onDismiss,
            )
        }

        is MobileSettingsSheet.SkipSegment -> {
            val kind = activeSheet.kind
            MobileOptionPickerSheet(
                title = segmentKindSettingsLabel(kind),
                options = SEGMENT_SKIP_MODES,
                selectedOption = settings.segmentSkipPreferences.modeFor(kind),
                key = { it.name },
                label = { segmentSkipModeLabel(it) },
                onSelect = { mode ->
                    dispatch(
                        AppEvent.SetSegmentSkipPreferences(
                            settings.segmentSkipPreferences.withMode(kind, mode),
                        ),
                    )
                    onDismiss()
                },
                onDismiss = onDismiss,
            )
        }

        MobileSettingsSheet.AudioLeveling -> {
            MobileOptionPickerSheet(
                title = stringResource(R.string.settings_audio_leveling_label),
                options = AUDIO_NORMALIZATION_MODES,
                selectedOption = settings.audioNormalizationMode,
                key = { it.name },
                label = { audioNormalizationModeLabel(it) },
                description = { audioNormalizationModeDescription(it) },
                onSelect = { mode ->
                    dispatch(AppEvent.SetAudioNormalizationMode(mode))
                    onDismiss()
                },
                onDismiss = onDismiss,
            )
        }

        MobileSettingsSheet.AudioLanguage -> {
            val prefs = languageSettings.preferences
            if (prefs != null) {
                MobileLanguagePickerSheet(
                    title = stringResource(R.string.settings_language_picker_audio_title),
                    defaultOptionLabel = stringResource(R.string.settings_language_original_default),
                    selectedCode = prefs.audioLanguage,
                    languages = languageSettings.availableLanguages,
                    isLoading = languageSettings.isLoading,
                    onSelect = { selectedCode ->
                        dispatch(AppEvent.UpdateLanguagePreferences(prefs.copy(audioLanguage = selectedCode)))
                        onDismiss()
                    },
                    onDismiss = onDismiss,
                )
            }
        }

        MobileSettingsSheet.SubtitleLanguage -> {
            val prefs = languageSettings.preferences
            if (prefs != null) {
                MobileLanguagePickerSheet(
                    title = stringResource(R.string.settings_language_picker_subtitle_title),
                    defaultOptionLabel = stringResource(R.string.settings_language_none),
                    selectedCode = prefs.subtitleLanguage,
                    languages = languageSettings.availableLanguages,
                    isLoading = languageSettings.isLoading,
                    onSelect = { selectedCode ->
                        dispatch(AppEvent.UpdateLanguagePreferences(prefs.copy(subtitleLanguage = selectedCode)))
                        onDismiss()
                    },
                    onDismiss = onDismiss,
                )
            }
        }

        MobileSettingsSheet.SubtitleMode -> {
            val prefs = languageSettings.preferences
            if (prefs != null) {
                MobileOptionPickerSheet(
                    title = stringResource(R.string.settings_subtitle_mode_label),
                    options = SUBTITLE_MODES,
                    selectedOption = prefs.subtitleMode,
                    key = { it.name },
                    label = { subtitleModeLabel(it) },
                    description = { subtitleModeDescription(it) },
                    onSelect = { mode ->
                        dispatch(AppEvent.UpdateLanguagePreferences(prefs.copy(subtitleMode = mode)))
                        onDismiss()
                    },
                    onDismiss = onDismiss,
                )
            }
        }

        MobileSettingsSheet.AppLanguage -> {
            val displayLocale = currentDisplayLocale()
            val selectedOption = resolveAppLanguageChoice(currentAppLanguageTag)
            MobileOptionPickerSheet(
                title = stringResource(R.string.settings_app_language_label),
                options = APP_LANGUAGE_CHOICES,
                selectedOption = selectedOption,
                key = { choice ->
                    when (choice) {
                        AppLanguageChoice.SystemDefault -> "system"
                        is AppLanguageChoice.Supported -> choice.locale.languageTag
                    }
                },
                label = { choice ->
                    when (choice) {
                        AppLanguageChoice.SystemDefault -> stringResource(R.string.settings_app_language_system)
                        is AppLanguageChoice.Supported -> choice.locale.nativeName
                    }
                },
                description = { choice ->
                    when (choice) {
                        AppLanguageChoice.SystemDefault -> null
                        is AppLanguageChoice.Supported -> appLocaleDisplaySubtitle(choice.locale, displayLocale)
                    }
                },
                onSelect = { choice ->
                    onDismiss()
                    val selectedTag =
                        when (choice) {
                            AppLanguageChoice.SystemDefault -> null
                            is AppLanguageChoice.Supported -> choice.locale.languageTag
                        }
                    onSelectAppLanguage(selectedTag)
                },
                onDismiss = onDismiss,
            )
        }

        MobileSettingsSheet.TimeFormat -> {
            MobileOptionPickerSheet(
                title = stringResource(R.string.settings_time_format_label),
                options = TIME_FORMAT_PREFERENCES,
                selectedOption = settings.timeFormat,
                key = { it.name },
                label = { timeFormatOptionLabel(it) },
                onSelect = { format ->
                    dispatch(AppEvent.SetTimeFormat(format))
                    onDismiss()
                },
                onDismiss = onDismiss,
            )
        }

        MobileSettingsSheet.DateFormat -> {
            MobileOptionPickerSheet(
                title = stringResource(R.string.settings_date_format_label),
                options = DATE_FORMAT_PREFERENCES,
                selectedOption = settings.dateFormat,
                key = { it.name },
                label = { dateFormatOptionLabel(it) },
                onSelect = { format ->
                    dispatch(AppEvent.SetDateFormat(format))
                    onDismiss()
                },
                onDismiss = onDismiss,
            )
        }

        MobileSettingsSheet.HomeLayout -> {
            MobileHomeLayoutSheet(
                homeLayout = homeLayout,
                libraries = libraries,
                onSave = { preferences -> dispatch(AppEvent.SaveHomeLayout(preferences)) },
                onReset = { dispatch(AppEvent.ResetHomeLayout) },
                onDismiss = onDismiss,
            )
        }

        MobileSettingsSheet.StartupBehavior -> {
            MobileOptionPickerSheet(
                title = stringResource(R.string.settings_startup_behavior_label),
                options = StartupBehavior.entries,
                selectedOption = settings.startupBehavior,
                key = { it.name },
                label = { startupBehaviorLabel(it) },
                description = { startupBehaviorDescription(it) },
                onSelect = { behavior ->
                    dispatch(AppEvent.SetStartupBehavior(behavior))
                    onDismiss()
                },
                onDismiss = onDismiss,
            )
        }

        MobileSettingsSheet.RescanLibrary -> {
            MobileOptionPickerSheet(
                title = stringResource(R.string.settings_rescan_a_library),
                options = libraries,
                selectedOption = null,
                key = { "scan-lib-${it.id}" },
                label = { stringResource(R.string.settings_rescan_library, it.name) },
                showSelectionIndicator = false,
                onSelect = { library ->
                    dispatch(AppEvent.TriggerLibraryScan(libraryId = library.id))
                    onDismiss()
                },
                onDismiss = onDismiss,
            )
        }

        is MobileSettingsSheet.ManageServer -> {
            val server = savedServers.firstOrNull { it.serverId == activeSheet.serverId }
            if (server != null) {
                MobileManageServerSheet(
                    server = server,
                    onEditAddresses = {
                        onDismiss()
                        dispatch(AppEvent.EditServerEndpoints(server.serverId))
                    },
                    onRemove = { onRequestRemoveServer(server) },
                    onDismiss = onDismiss,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileManageServerSheet(
    server: SavedServer,
    onEditAddresses: () -> Unit,
    onRemove: () -> Unit,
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
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = server.serverName,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = server.serverUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            MobileSettingsActionRow(
                title = stringResource(R.string.settings_server_edit_addresses),
                onClick = onEditAddresses,
            )
            MobileSettingsActionRow(
                title = stringResource(R.string.server_action_remove),
                destructive = true,
                trailingIcon = ButterfinIcons.Delete,
                onClick = onRemove,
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
private fun MobileMetadataField(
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileServerEndpointsSheet(
    editor: ServerEndpointsEditorState,
    onSave: (localUrl: String, remoteUrl: String, verifyConnectivity: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val currentIsSaving by rememberUpdatedState(editor.isSaving)
    val sheetState =
        rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { target -> target != SheetValue.Hidden || !currentIsSaving },
        )
    var localUrl by rememberSaveable(editor.serverId) { mutableStateOf(editor.localUrl) }
    var remoteUrl by rememberSaveable(editor.serverId) { mutableStateOf(editor.remoteUrl) }
    var verifyConnectivity by rememberSaveable(editor.serverId) { mutableStateOf(true) }

    val submit = {
        if (!editor.isSaving) {
            onSave(localUrl, remoteUrl, verifyConnectivity)
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (!currentIsSaving) {
                onDismiss()
            }
        },
        sheetState = sheetState,
        sheetGesturesEnabled = !editor.isSaving,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !editor.isSaving),
        containerColor = colors.railSurface,
        contentColor = Color.White,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(MOBILE_SERVER_ENDPOINTS_SHEET_TEST_TAG)
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.settings_server_urls_dialog_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
                Text(
                    text = editor.serverName,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText,
                )
            }

            OutlinedTextField(
                value = localUrl,
                onValueChange = { localUrl = it },
                label = { Text(stringResource(R.string.settings_server_local_url_label)) },
                placeholder = { Text(stringResource(R.string.settings_server_local_url_placeholder)) },
                singleLine = true,
                enabled = !editor.isSaving,
                keyboardOptions = URL_KEYBOARD_OPTIONS_NEXT,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag(SERVER_LOCAL_URL_FIELD_TEST_TAG),
            )

            OutlinedTextField(
                value = remoteUrl,
                onValueChange = { remoteUrl = it },
                label = { Text(stringResource(R.string.settings_server_remote_url_label)) },
                placeholder = { Text(stringResource(R.string.settings_server_remote_url_placeholder)) },
                singleLine = true,
                enabled = !editor.isSaving,
                keyboardOptions = URL_KEYBOARD_OPTIONS_DONE,
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag(SERVER_REMOTE_URL_FIELD_TEST_TAG),
            )

            MobileSettingsToggleRow(
                title = stringResource(R.string.settings_server_urls_verify_label),
                subtitle = stringResource(R.string.settings_server_urls_verify_desc),
                checked = verifyConnectivity,
                onCheckedChange = { checked ->
                    if (!editor.isSaving) {
                        verifyConnectivity = checked
                    }
                },
            )

            if (editor.error != null) {
                Text(
                    text = editor.error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = {
                        if (!editor.isSaving) {
                            onDismiss()
                        }
                    },
                    enabled = !editor.isSaving,
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                Button(
                    onClick = submit,
                    enabled = !editor.isSaving,
                ) {
                    Text(
                        stringResource(
                            if (editor.isSaving) R.string.settings_server_urls_saving else R.string.action_save,
                        ),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileHomeLayoutSheet(
    homeLayout: HomeLayoutPreferences,
    libraries: List<LibrarySummary>,
    onSave: (HomeLayoutPreferences) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sections =
        remember(homeLayout, libraries) {
            reconcileHomeLayoutSections(homeLayout, libraries, includeDownloads = true)
        }
    val isDefault =
        remember(homeLayout, libraries) {
            isDefaultHomeLayout(homeLayout, libraries, includeDownloads = true)
        }
    val libraryNamesById =
        remember(libraries) {
            libraries.associate { it.id.trim() to it.name }
        }
    val switchColors =
        SwitchDefaults.colors(
            checkedThumbColor = colors.onAccent,
            checkedTrackColor = colors.accent,
            checkedBorderColor = colors.accent,
            uncheckedThumbColor = colors.mutedText,
            uncheckedTrackColor = colors.background,
            uncheckedBorderColor = colors.subtleBorder,
        )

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
                    .testTag(MOBILE_HOME_LAYOUT_SHEET_TEST_TAG)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_home_layout_label),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onReset,
                    enabled = !isDefault,
                ) {
                    Text(stringResource(R.string.settings_home_layout_reset))
                }
            }

            Text(
                text = stringResource(R.string.settings_home_layout_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = colors.mutedText,
            )

            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(
                    items = sections,
                    key = { _, section -> homeSectionKey(section.id) },
                    contentType = { _, _ -> "home-layout-row" },
                ) { index, section ->
                    val title = homeSectionTitle(section.id, libraryNamesById)
                    val canMoveUp = index > 0
                    val canMoveDown = index < sections.lastIndex
                    val moveUpLabel = stringResource(R.string.settings_home_layout_move_up, title)
                    val moveDownLabel = stringResource(R.string.settings_home_layout_move_down, title)
                    val toggleLabel = stringResource(R.string.settings_home_layout_toggle_visibility, title)

                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = {
                                onSave(
                                    HomeLayoutPreferences(
                                        sections = moveHomeSection(sections, index, index - 1),
                                    ),
                                )
                            },
                            enabled = canMoveUp,
                        ) {
                            Icon(
                                imageVector = ButterfinIcons.ChevronUp,
                                contentDescription = moveUpLabel,
                                tint = if (canMoveUp) Color.White else colors.subtleBorder.copy(alpha = 0.45f),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                onSave(
                                    HomeLayoutPreferences(
                                        sections = moveHomeSection(sections, index, index + 1),
                                    ),
                                )
                            },
                            enabled = canMoveDown,
                        ) {
                            Icon(
                                imageVector = ButterfinIcons.ChevronDown,
                                contentDescription = moveDownLabel,
                                tint = if (canMoveDown) Color.White else colors.subtleBorder.copy(alpha = 0.45f),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (section.visible) Color.White else colors.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .padding(horizontal = 8.dp),
                        )
                        Switch(
                            checked = section.visible,
                            onCheckedChange = { checked ->
                                val updated =
                                    sections.mapIndexed { idx, item ->
                                        if (idx == index) item.copy(visible = checked) else item
                                    }
                                onSave(HomeLayoutPreferences(sections = updated))
                            },
                            colors = switchColors,
                            modifier =
                                Modifier.semantics {
                                    contentDescription = toggleLabel
                                },
                        )
                    }
                }
            }
        }
    }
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
