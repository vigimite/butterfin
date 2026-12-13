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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Switch
import androidx.tv.material3.SwitchDefaults
import androidx.tv.material3.Text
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
import dev.butterfin.app.ui.shared.OPEN_SOURCE_ATTRIBUTIONS
import dev.butterfin.app.ui.shared.PIN_KEYPAD_COLUMNS
import dev.butterfin.app.ui.shared.PIN_KEYPAD_KEYS
import dev.butterfin.app.ui.shared.PIN_KEYPAD_ROWS
import dev.butterfin.app.ui.shared.PIN_ZERO_KEY_INDEX
import dev.butterfin.app.ui.shared.PinKey
import dev.butterfin.app.ui.shared.QUICK_CONNECT_AUTHORIZED_CARD_TEST_TAG
import dev.butterfin.app.ui.shared.QUICK_CONNECT_AUTHORIZE_BUTTON_TEST_TAG
import dev.butterfin.app.ui.shared.QUICK_CONNECT_CODE_LENGTH
import dev.butterfin.app.ui.shared.SEGMENT_SKIP_KINDS
import dev.butterfin.app.ui.shared.SEGMENT_SKIP_MODES
import dev.butterfin.app.ui.shared.SERVER_LOCAL_URL_FIELD_TEST_TAG
import dev.butterfin.app.ui.shared.SERVER_REMOTE_URL_FIELD_TEST_TAG
import dev.butterfin.app.ui.shared.SUBTITLE_MODES
import dev.butterfin.app.ui.shared.ServerEndpointBadge
import dev.butterfin.app.ui.shared.SettingsCategory
import dev.butterfin.app.ui.shared.TIME_FORMAT_PREFERENCES
import dev.butterfin.app.ui.shared.TV_QUICK_CONNECT_CODE_SLOTS_TEST_TAG
import dev.butterfin.app.ui.shared.URL_KEYBOARD_OPTIONS_DONE
import dev.butterfin.app.ui.shared.URL_KEYBOARD_OPTIONS_NEXT
import dev.butterfin.app.ui.shared.UserAvatar
import dev.butterfin.app.ui.shared.accentLabel
import dev.butterfin.app.ui.shared.accountPinSubtitle
import dev.butterfin.app.ui.shared.accountPinTitle
import dev.butterfin.app.ui.shared.appLanguageLabel
import dev.butterfin.app.ui.shared.appLocaleDisplaySubtitle
import dev.butterfin.app.ui.shared.applyPinKey
import dev.butterfin.app.ui.shared.audioNormalizationModeDescription
import dev.butterfin.app.ui.shared.audioNormalizationModeLabel
import dev.butterfin.app.ui.shared.audioSyncHintLabel
import dev.butterfin.app.ui.shared.bitrateOptionLabel
import dev.butterfin.app.ui.shared.butterfinAmbientBackground
import dev.butterfin.app.ui.shared.butterfinColors
import dev.butterfin.app.ui.shared.currentDisplayLocale
import dev.butterfin.app.ui.shared.dateFormatOptionLabel
import dev.butterfin.app.ui.shared.formatAndroidVersion
import dev.butterfin.app.ui.shared.formatAppVersion
import dev.butterfin.app.ui.shared.formatCrashLogForDisplay
import dev.butterfin.app.ui.shared.formatHdrSummary
import dev.butterfin.app.ui.shared.formatServerVersion
import dev.butterfin.app.ui.shared.formatSyncOffsetMs
import dev.butterfin.app.ui.shared.homeLayoutSummary
import dev.butterfin.app.ui.shared.homeSectionTitle
import dev.butterfin.app.ui.shared.idleTimeoutLabel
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
import dev.butterfin.app.ui.shared.withMode
import kotlinx.coroutines.delay
import uniffi.butterfin_core.AccentPalette
import uniffi.butterfin_core.AppSettings
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.DateFormatPreference
import uniffi.butterfin_core.HomeLayoutPreferences
import uniffi.butterfin_core.IdleTimeoutOption
import uniffi.butterfin_core.LibrarySummary
import uniffi.butterfin_core.MatchFrameRateMode
import uniffi.butterfin_core.SavedServer
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.StartupBehavior
import uniffi.butterfin_core.SubtitleBackground
import uniffi.butterfin_core.SubtitleColor
import uniffi.butterfin_core.SubtitleEdge
import uniffi.butterfin_core.SubtitlePosition
import uniffi.butterfin_core.SubtitleSize
import uniffi.butterfin_core.TimeFormatPreference
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.material3.Text as M3Text

private val CATEGORY_ITEM_SHAPE = RoundedCornerShape(10.dp)
private val CATEGORY_INDICATOR_SHAPE = RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp)
private val LICENSES_DIALOG_SHAPE = RoundedCornerShape(14.dp)
private val LICENSES_ROW_SHAPE = RoundedCornerShape(10.dp)
private val SERVER_ENDPOINTS_DIALOG_SHAPE = RoundedCornerShape(14.dp)
private val HOME_LAYOUT_DIALOG_SHAPE = RoundedCornerShape(14.dp)
private val HOME_LAYOUT_ROW_SHAPE = RoundedCornerShape(10.dp)
private val HOME_LAYOUT_ICON_BUTTON_SHAPE = RoundedCornerShape(8.dp)
private val TV_QUICK_CONNECT_SLOT_SHAPE = RoundedCornerShape(10.dp)
private val TV_QUICK_CONNECT_KEY_SHAPE = RoundedCornerShape(10.dp)
private val ACCENT_SWATCH_DEFAULT_BORDER =
    Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)), shape = CircleShape)
private val ACCENT_SWATCH_SELECTED_BORDER =
    Border(BorderStroke(2.dp, Color.White.copy(alpha = 0.78f)), shape = CircleShape)
private val ACCENT_SWATCH_FOCUSED_BORDER =
    Border(BorderStroke(2.5.dp, Color.White), shape = CircleShape)
private val ACCENT_SWATCH_ROW_PADDING = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
private val DETAIL_CONTENT_PADDING = PaddingValues(start = 24.dp, end = 40.dp, top = 24.dp, bottom = 36.dp)
private val MATCH_FRAME_RATE_MODES: List<MatchFrameRateMode> =
    listOf(
        MatchFrameRateMode.OFF,
        MatchFrameRateMode.SEAMLESS_ONLY,
        MatchFrameRateMode.ALWAYS,
    )
internal const val OPEN_SOURCE_LICENSES_OVERLAY_TEST_TAG = "tv-open-source-licenses-overlay"
internal const val TV_SERVER_ENDPOINTS_OVERLAY_TEST_TAG = "tv-server-endpoints-overlay"
internal const val TV_HOME_LAYOUT_OVERLAY_TEST_TAG = "tv-home-layout-overlay"
internal const val TV_SETTINGS_CATEGORY_DEBOUNCE_MS = 100L

private sealed interface TvSettingsOverlay {
    data object Bitrate : TvSettingsOverlay

    data object MatchFrameRate : TvSettingsOverlay

    data object SeekBack : TvSettingsOverlay

    data object SeekForward : TvSettingsOverlay

    data object AudioLeveling : TvSettingsOverlay

    data object AudioLanguage : TvSettingsOverlay

    data object SubtitleLanguage : TvSettingsOverlay

    data object SubtitleMode : TvSettingsOverlay

    data object AppLanguage : TvSettingsOverlay

    data object IdleTimeout : TvSettingsOverlay

    data object TimeFormat : TvSettingsOverlay

    data object DateFormat : TvSettingsOverlay

    data object HomeLayout : TvSettingsOverlay

    data object StartupBehavior : TvSettingsOverlay

    data object RescanLibrary : TvSettingsOverlay

    data class ManageServer(
        val serverId: String,
    ) : TvSettingsOverlay

    data object Licenses : TvSettingsOverlay
}

@Stable
private class TvSettingsFocusTargets {
    val bitrate: FocusRequester = FocusRequester()
    val matchFrameRate: FocusRequester = FocusRequester()
    val seekBack: FocusRequester = FocusRequester()
    val seekForward: FocusRequester = FocusRequester()
    val audioLeveling: FocusRequester = FocusRequester()
    val audioLanguage: FocusRequester = FocusRequester()
    val subtitleLanguage: FocusRequester = FocusRequester()
    val subtitleMode: FocusRequester = FocusRequester()
    val audioOffset: FocusRequester = FocusRequester()
    val appLanguage: FocusRequester = FocusRequester()
    val idleTimeout: FocusRequester = FocusRequester()
    val timeFormat: FocusRequester = FocusRequester()
    val dateFormat: FocusRequester = FocusRequester()
    val homeLayout: FocusRequester = FocusRequester()
    val startupBehavior: FocusRequester = FocusRequester()
    val setPin: FocusRequester = FocusRequester()
    val changePin: FocusRequester = FocusRequester()
    val removePin: FocusRequester = FocusRequester()
    val rescanLibrary: FocusRequester = FocusRequester()
    val serverUrls: FocusRequester = FocusRequester()
    val openSourceLicenses: FocusRequester = FocusRequester()
    val savedServerRows: MutableMap<String, FocusRequester> = mutableMapOf()

    fun savedServerRow(serverId: String): FocusRequester = savedServerRows.getOrPut(serverId) { FocusRequester() }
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
    homeLayout: HomeLayoutPreferences = DEFAULT_HOME_LAYOUT_PREFERENCES,
    accountPin: AccountPinState? = null,
    savedServers: List<SavedServer> = emptyList(),
    removingServerId: String? = null,
    localNetworkPermission: LocalNetworkPermissionStatus = LocalNetworkPermissionStatus.Granted,
    serverEndpointsEditor: ServerEndpointsEditorState? = null,
    quickConnectAuthorize: QuickConnectAuthorizeState = QuickConnectAuthorizeState(),
    lastCrashLog: String? = null,
    aboutInfo: AppAboutInfo? = null,
    autoFocusContent: Boolean = true,
    currentAppLanguageTag: String? = rememberCurrentAppLanguageTag(),
    onSelectAppLanguage: ((String?) -> Unit)? = null,
) {
    val colors = ButterfinTheme.colors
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
    var pendingCategory by rememberSaveable { mutableStateOf(SettingsCategory.Playback) }
    var selectedCategory by rememberSaveable { mutableStateOf(SettingsCategory.Playback) }
    var previousSelectedCategory by remember { mutableStateOf(selectedCategory) }
    var pendingFocusDetailCategory by remember { mutableStateOf<SettingsCategory?>(null) }
    var isDetailPaneFocused by remember { mutableStateOf(false) }
    var activeOverlay by remember { mutableStateOf<TvSettingsOverlay?>(null) }
    var lastPinFlow by remember { mutableStateOf<AccountPinFlow?>(null) }
    var lastEditedServerEndpointsId by remember { mutableStateOf<String?>(null) }
    var wasRemovingServer by remember { mutableStateOf(false) }

    val detailPaneFocus = remember(selectedCategory) { FocusRequester() }
    val hasFocusableDetailFor: (SettingsCategory) -> Boolean = { category ->
        category != SettingsCategory.About || aboutInfo != null || lastCrashLog != null
    }
    val hasFocusableDetail = hasFocusableDetailFor(selectedCategory)
    val focusTargets = remember { TvSettingsFocusTargets() }
    val initialCategory = remember { selectedCategory }
    val categoryRequesters =
        remember(initialFocus, initialCategory) {
            settingsCategories(isTv = true).associateWith { category ->
                if (category == initialCategory) {
                    initialFocus
                } else {
                    FocusRequester()
                }
            }
        }
    val activeCategoryFocus = categoryRequesters.getValue(pendingCategory)

    LaunchedEffect(displayedServers) {
        val validIds = displayedServers.mapTo(HashSet()) { it.serverId }
        focusTargets.savedServerRows.keys.retainAll(validIds)
    }

    LaunchedEffect(pendingCategory, selectedCategory) {
        if (pendingCategory != selectedCategory) {
            delay(TV_SETTINGS_CATEGORY_DEBOUNCE_MS)
            selectedCategory = pendingCategory
        }
    }

    LaunchedEffect(selectedCategory) {
        if (
            previousSelectedCategory == SettingsCategory.QuickConnect &&
            selectedCategory != SettingsCategory.QuickConnect &&
            quickConnectAuthorize != QuickConnectAuthorizeState()
        ) {
            dispatch(AppEvent.ResetQuickConnectAuthorize)
        }
        previousSelectedCategory = selectedCategory
    }

    LaunchedEffect(selectedCategory, pendingFocusDetailCategory, detailPaneFocus) {
        val targetCategory = pendingFocusDetailCategory
        if (targetCategory != null && targetCategory == selectedCategory) {
            pendingFocusDetailCategory = null
            if (hasFocusableDetailFor(selectedCategory)) {
                requestFocusWithRetry(detailPaneFocus)
            }
        }
    }
    val hasVisibleOverlay =
        when (val overlay = activeOverlay) {
            null -> false

            TvSettingsOverlay.Bitrate -> bitrateOptions.isNotEmpty()

            TvSettingsOverlay.MatchFrameRate -> true

            TvSettingsOverlay.SeekBack,
            TvSettingsOverlay.SeekForward,
            -> seekIntervalOptions.isNotEmpty()

            TvSettingsOverlay.AudioLeveling -> true

            TvSettingsOverlay.AudioLanguage,
            TvSettingsOverlay.SubtitleLanguage,
            TvSettingsOverlay.SubtitleMode,
            -> languageSettings.preferences != null

            TvSettingsOverlay.IdleTimeout -> idleTimeoutOptions.isNotEmpty()

            TvSettingsOverlay.AppLanguage,
            TvSettingsOverlay.TimeFormat,
            TvSettingsOverlay.DateFormat,
            TvSettingsOverlay.HomeLayout,
            -> true

            TvSettingsOverlay.StartupBehavior -> true

            TvSettingsOverlay.RescanLibrary -> libraryScan.canScan && libraries.size > 1

            is TvSettingsOverlay.ManageServer ->
                displayedServers.any { it.serverId == overlay.serverId }

            TvSettingsOverlay.Licenses -> true
        }

    LaunchedEffect(activeOverlay, hasVisibleOverlay) {
        if (activeOverlay != null && !hasVisibleOverlay) {
            activeOverlay = null
            activeCategoryFocus.requestFocusSafely()
        }
    }

    val openOverlay: (TvSettingsOverlay) -> Unit = { overlay ->
        if (
            (overlay == TvSettingsOverlay.AudioLanguage || overlay == TvSettingsOverlay.SubtitleLanguage) &&
            languageSettings.availableLanguages.isEmpty() &&
            !languageSettings.isLoading
        ) {
            dispatch(AppEvent.LoadLanguageSettings)
        }
        activeOverlay = overlay
    }

    val dismissOverlay = {
        val targetFocus =
            when (val overlay = activeOverlay) {
                TvSettingsOverlay.Bitrate -> focusTargets.bitrate

                TvSettingsOverlay.MatchFrameRate -> focusTargets.matchFrameRate

                TvSettingsOverlay.SeekBack -> focusTargets.seekBack

                TvSettingsOverlay.SeekForward -> focusTargets.seekForward

                TvSettingsOverlay.AudioLeveling -> focusTargets.audioLeveling

                TvSettingsOverlay.AudioLanguage -> focusTargets.audioLanguage

                TvSettingsOverlay.SubtitleLanguage -> focusTargets.subtitleLanguage

                TvSettingsOverlay.SubtitleMode -> focusTargets.subtitleMode

                TvSettingsOverlay.AppLanguage -> focusTargets.appLanguage

                TvSettingsOverlay.IdleTimeout -> focusTargets.idleTimeout

                TvSettingsOverlay.TimeFormat -> focusTargets.timeFormat

                TvSettingsOverlay.DateFormat -> focusTargets.dateFormat

                TvSettingsOverlay.HomeLayout -> focusTargets.homeLayout

                TvSettingsOverlay.StartupBehavior -> focusTargets.startupBehavior

                TvSettingsOverlay.RescanLibrary -> focusTargets.rescanLibrary

                is TvSettingsOverlay.ManageServer ->
                    focusTargets.savedServerRows[overlay.serverId] ?: focusTargets.serverUrls

                TvSettingsOverlay.Licenses -> focusTargets.openSourceLicenses

                null -> null
            }
        val restored = targetFocus?.requestFocusSafely() == true
        if (!restored) {
            activeCategoryFocus.requestFocusSafely()
        }
        activeOverlay = null
    }

    LaunchedEffect(accountPin != null) {
        if (accountPin != null) {
            lastPinFlow = accountPin.flow
        } else {
            val closedFlow = lastPinFlow
            if (closedFlow != null) {
                lastPinFlow = null
                val targetFocus =
                    when (closedFlow) {
                        AccountPinFlow.Set,
                        AccountPinFlow.Change,
                        -> if (session.hasPin) focusTargets.changePin else focusTargets.setPin

                        AccountPinFlow.Remove -> if (session.hasPin) focusTargets.removePin else focusTargets.setPin
                    }
                if (!requestFocusWithRetry(targetFocus)) {
                    activeCategoryFocus.requestFocusSafely()
                }
            }
        }
    }

    LaunchedEffect(serverEndpointsEditor?.serverId) {
        val editingServerId = serverEndpointsEditor?.serverId
        if (editingServerId != null) {
            lastEditedServerEndpointsId = editingServerId
        } else {
            val closedServerId = lastEditedServerEndpointsId
            if (closedServerId != null) {
                lastEditedServerEndpointsId = null
                val preferredFocus =
                    if (closedServerId != session.serverId) {
                        focusTargets.savedServerRows[closedServerId] ?: focusTargets.serverUrls
                    } else {
                        focusTargets.serverUrls
                    }
                if (!requestFocusWithRetry(preferredFocus) && !requestFocusWithRetry(focusTargets.serverUrls)) {
                    activeCategoryFocus.requestFocusSafely()
                }
            }
        }
    }

    LaunchedEffect(removingServerId) {
        if (removingServerId != null) {
            wasRemovingServer = true
        } else if (wasRemovingServer) {
            wasRemovingServer = false
            if (
                selectedCategory == SettingsCategory.Servers &&
                !hasVisibleOverlay &&
                accountPin == null &&
                serverEndpointsEditor == null
            ) {
                if (!requestFocusWithRetry(focusTargets.serverUrls)) {
                    activeCategoryFocus.requestFocusSafely()
                }
            }
        }
    }

    BackHandler(
        enabled =
            isDetailPaneFocused &&
                !hasVisibleOverlay &&
                accountPin == null &&
                serverEndpointsEditor == null,
    ) {
        isDetailPaneFocused = false
        activeCategoryFocus.requestFocusSafely()
    }

    LaunchedEffect(Unit) {
        if (autoFocusContent && accountPin == null && serverEndpointsEditor == null) {
            initialFocus.requestFocusSafely()
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .butterfinAmbientBackground(colors),
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            TvSettingsCategoryRail(
                selectedCategory = pendingCategory,
                committedCategory = selectedCategory,
                categoryRequesters = categoryRequesters,
                activeCategoryFocus = activeCategoryFocus,
                railFocus = railFocus,
                detailPaneFocus = detailPaneFocus,
                hasFocusableDetail = hasFocusableDetail,
                onCategoryFocused = { category ->
                    pendingCategory = category
                    pendingFocusDetailCategory = null
                    isDetailPaneFocused = false
                },
                onCategoryCommitAndEnterDetail = { category ->
                    pendingCategory = category
                    selectedCategory = category
                    isDetailPaneFocused = false
                    pendingFocusDetailCategory = if (hasFocusableDetailFor(category)) category else null
                },
                onCategoryActivated = { category ->
                    pendingCategory = category
                    if (selectedCategory == category) {
                        pendingFocusDetailCategory = null
                        if (hasFocusableDetailFor(category) && !detailPaneFocus.restoreFocusedChild()) {
                            detailPaneFocus.requestFocusSafely()
                        }
                    } else {
                        selectedCategory = category
                        isDetailPaneFocused = false
                        pendingFocusDetailCategory = if (hasFocusableDetailFor(category)) category else null
                    }
                },
            )

            Box(
                modifier =
                    Modifier
                        .fillMaxHeight()
                        .padding(vertical = 24.dp)
                        .width(1.dp)
                        .background(colors.subtleBorder.copy(alpha = 0.45f)),
            )

            TvSettingsDetailPane(
                selectedCategory = selectedCategory,
                session = session,
                settings = settings,
                bitrateOptions = bitrateOptions,
                seekIntervalOptions = seekIntervalOptions,
                idleTimeoutOptions = idleTimeoutOptions,
                languageSettings = languageSettings,
                libraryScan = libraryScan,
                libraries = libraries,
                homeLayout = homeLayout,
                savedServers = displayedServers,
                removingServerId = removingServerId,
                localNetworkPermission = localNetworkPermission,
                quickConnectAuthorize = quickConnectAuthorize,
                isDetailPaneFocused = isDetailPaneFocused,
                lastCrashLog = lastCrashLog,
                aboutInfo = aboutInfo,
                currentAppLanguageTag = activeAppLanguageTag,
                activeCategoryFocus = activeCategoryFocus,
                detailPaneFocus = detailPaneFocus,
                focusTargets = focusTargets,
                onDetailFocusChanged = { hasFocus ->
                    isDetailPaneFocused = hasFocus
                },
                onOpenOverlay = openOverlay,
                dispatch = dispatch,
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(),
            )
        }

        if (hasVisibleOverlay) {
            TvSettingsOverlayHost(
                activeOverlay = activeOverlay,
                session = session,
                settings = settings,
                bitrateOptions = bitrateOptions,
                seekIntervalOptions = seekIntervalOptions,
                idleTimeoutOptions = idleTimeoutOptions,
                languageSettings = languageSettings,
                libraries = libraries,
                homeLayout = homeLayout,
                savedServers = displayedServers,
                currentAppLanguageTag = activeAppLanguageTag,
                onSelectAppLanguage = handleSelectAppLanguage,
                dispatch = dispatch,
                onDismiss = dismissOverlay,
                onCloseWithoutFocusRestore = { activeOverlay = null },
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
            TvPinOverlay(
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
            TvServerEndpointsOverlay(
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
}

@Composable
private fun TvSettingsCategoryRail(
    selectedCategory: SettingsCategory,
    committedCategory: SettingsCategory,
    categoryRequesters: Map<SettingsCategory, FocusRequester>,
    activeCategoryFocus: FocusRequester,
    railFocus: FocusRequester,
    detailPaneFocus: FocusRequester,
    hasFocusableDetail: Boolean,
    onCategoryFocused: (SettingsCategory) -> Unit,
    onCategoryCommitAndEnterDetail: (SettingsCategory) -> Unit,
    onCategoryActivated: (SettingsCategory) -> Unit,
) {
    val colors = ButterfinTheme.colors
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = CATEGORY_ITEM_SHAPE)
        }
    val itemShape = SelectableSurfaceDefaults.shape(shape = CATEGORY_ITEM_SHAPE)
    val itemColors =
        SelectableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = colors.mutedText,
            selectedContainerColor = colors.accent.copy(alpha = 0.16f),
            selectedContentColor = colors.accent,
            focusedContainerColor = colors.accent.copy(alpha = 0.24f),
            focusedContentColor = Color.White,
            focusedSelectedContainerColor = colors.accent.copy(alpha = 0.30f),
            focusedSelectedContentColor = Color.White,
        )
    val itemScale =
        SelectableSurfaceDefaults.scale(
            focusedScale = 1.0f,
            focusedSelectedScale = 1.0f,
        )
    val itemBorder =
        SelectableSurfaceDefaults.border(
            focusedBorder = focusedBorder,
            focusedSelectedBorder = focusedBorder,
        )
    val itemGlow = SelectableSurfaceDefaults.glow()

    Column(
        modifier =
            Modifier
                .width(252.dp)
                .fillMaxHeight()
                .padding(start = 24.dp, end = 16.dp, top = 24.dp, bottom = 24.dp),
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.headlineMedium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp, bottom = 18.dp),
        )

        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .focusRestorer(activeCategoryFocus)
                    .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val categories = settingsCategories(isTv = true)
            categories.forEachIndexed { index, category ->
                key(category) {
                    val isSelected = category == selectedCategory
                    val isFirst = index == 0
                    val isLast = index == categories.lastIndex
                    val label = settingsCategoryLabel(category)
                    Surface(
                        selected = isSelected,
                        onClick = { onCategoryActivated(category) },
                        shape = itemShape,
                        colors = itemColors,
                        scale = itemScale,
                        border = itemBorder,
                        glow = itemGlow,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .focusRequester(categoryRequesters.getValue(category))
                                .onPreviewKeyEvent { keyEvent ->
                                    if (
                                        keyEvent.type == KeyEventType.KeyDown &&
                                        keyEvent.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT &&
                                        category != committedCategory
                                    ) {
                                        onCategoryCommitAndEnterDetail(category)
                                        true
                                    } else {
                                        false
                                    }
                                }.onFocusChanged { focusState ->
                                    if (focusState.isFocused) {
                                        onCategoryFocused(category)
                                    }
                                }.focusProperties {
                                    left = railFocus
                                    right = if (hasFocusableDetail) detailPaneFocus else FocusRequester.Cancel
                                    if (isFirst) up = FocusRequester.Cancel
                                    if (isLast) down = FocusRequester.Cancel
                                },
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (isSelected) {
                                Box(
                                    modifier =
                                        Modifier
                                            .align(Alignment.CenterStart)
                                            .width(3.dp)
                                            .height(20.dp)
                                            .clip(CATEGORY_INDICATOR_SHAPE)
                                            .background(colors.accent),
                                )
                            }
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .padding(start = 14.dp, end = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = settingsCategoryIcon(category),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvSettingsDetailPane(
    selectedCategory: SettingsCategory,
    session: SessionSummary,
    settings: AppSettings,
    bitrateOptions: List<BitrateOption>,
    seekIntervalOptions: List<UInt>,
    idleTimeoutOptions: List<IdleTimeoutOption>,
    languageSettings: LanguageSettingsState,
    libraryScan: LibraryScanState,
    libraries: List<LibrarySummary>,
    homeLayout: HomeLayoutPreferences,
    savedServers: List<SavedServer>,
    removingServerId: String?,
    localNetworkPermission: LocalNetworkPermissionStatus,
    quickConnectAuthorize: QuickConnectAuthorizeState,
    isDetailPaneFocused: Boolean,
    lastCrashLog: String?,
    aboutInfo: AppAboutInfo?,
    currentAppLanguageTag: String?,
    activeCategoryFocus: FocusRequester,
    detailPaneFocus: FocusRequester,
    focusTargets: TvSettingsFocusTargets,
    onDetailFocusChanged: (Boolean) -> Unit,
    onOpenOverlay: (TvSettingsOverlay) -> Unit,
    dispatch: (AppEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val leftToCategory =
        remember(activeCategoryFocus) {
            Modifier.focusProperties { left = activeCategoryFocus }
        }

    Box(
        modifier =
            modifier.onFocusChanged { onDetailFocusChanged(it.hasFocus) },
    ) {
        key(selectedCategory) {
            ProvideTvPivotScroll(parentFraction = 0.36f) {
                LazyColumn(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .focusRequester(detailPaneFocus)
                            .focusProperties {
                                onEnter = {
                                    if (requestedFocusDirection == FocusDirection.Right) {
                                        detailPaneFocus.restoreFocusedChild()
                                    }
                                }
                                onExit = {
                                    detailPaneFocus.saveFocusedChild()
                                }
                            },
                    contentPadding = DETAIL_CONTENT_PADDING,
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    when (selectedCategory) {
                        SettingsCategory.Playback -> {
                            tvPlaybackCategoryItems(
                                settings = settings,
                                bitrateOptions = bitrateOptions,
                                seekIntervalOptions = seekIntervalOptions,
                                leftToCategory = leftToCategory,
                                focusTargets = focusTargets,
                                onOpenOverlay = onOpenOverlay,
                                dispatch = dispatch,
                            )
                        }

                        SettingsCategory.AudioAndSubtitles -> {
                            tvAudioAndSubtitlesCategoryItems(
                                settings = settings,
                                languageSettings = languageSettings,
                                leftToCategory = leftToCategory,
                                focusTargets = focusTargets,
                                onOpenOverlay = onOpenOverlay,
                                dispatch = dispatch,
                            )
                        }

                        SettingsCategory.Downloads -> Unit

                        SettingsCategory.Appearance -> {
                            tvAppearanceCategoryItems(
                                settings = settings,
                                idleTimeoutOptions = idleTimeoutOptions,
                                libraries = libraries,
                                homeLayout = homeLayout,
                                currentAppLanguageTag = currentAppLanguageTag,
                                leftToCategory = leftToCategory,
                                focusTargets = focusTargets,
                                onOpenOverlay = onOpenOverlay,
                                dispatch = dispatch,
                            )
                        }

                        SettingsCategory.Account -> {
                            tvAccountCategoryItems(
                                session = session,
                                settings = settings,
                                leftToCategory = leftToCategory,
                                focusTargets = focusTargets,
                                onOpenOverlay = onOpenOverlay,
                                dispatch = dispatch,
                            )
                        }

                        SettingsCategory.Servers -> {
                            tvServersCategoryItems(
                                session = session,
                                libraryScan = libraryScan,
                                libraries = libraries,
                                savedServers = savedServers,
                                removingServerId = removingServerId,
                                localNetworkPermission = localNetworkPermission,
                                leftToCategory = leftToCategory,
                                focusTargets = focusTargets,
                                onOpenOverlay = onOpenOverlay,
                                dispatch = dispatch,
                            )
                        }

                        SettingsCategory.QuickConnect -> {
                            tvQuickConnectCategoryItems(
                                session = session,
                                quickConnectAuthorize = quickConnectAuthorize,
                                isDetailPaneFocused = isDetailPaneFocused,
                                activeCategoryFocus = activeCategoryFocus,
                                dispatch = dispatch,
                            )
                        }

                        SettingsCategory.About -> {
                            tvAboutCategoryItems(
                                aboutInfo = aboutInfo,
                                lastCrashLog = lastCrashLog,
                                timeFormat = settings.timeFormat,
                                dateFormat = settings.dateFormat,
                                leftToCategory = leftToCategory,
                                focusTargets = focusTargets,
                                onOpenOverlay = onOpenOverlay,
                                dispatch = dispatch,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.tvPlaybackCategoryItems(
    settings: AppSettings,
    bitrateOptions: List<BitrateOption>,
    seekIntervalOptions: List<UInt>,
    leftToCategory: Modifier,
    focusTargets: TvSettingsFocusTargets,
    onOpenOverlay: (TvSettingsOverlay) -> Unit,
    dispatch: (AppEvent) -> Unit,
) {
    item(key = "playback-streaming", contentType = "settings-group") {
        TvSettingsGroupCard(title = stringResource(R.string.settings_group_streaming_display)) {
            TvSettingsSelectRow(
                title = stringResource(R.string.settings_max_bitrate_section),
                value = bitrateOptionLabel(BitrateOption(settings.maxBitrateBps)),
                onClick = { onOpenOverlay(TvSettingsOverlay.Bitrate) },
                enabled = bitrateOptions.isNotEmpty(),
                modifier = leftToCategory.focusRequester(focusTargets.bitrate),
            )
            TvSettingsRowDivider()
            TvSettingsSelectRow(
                title = stringResource(R.string.settings_match_frame_rate_section),
                subtitle = stringResource(R.string.settings_match_frame_rate_subtitle),
                value = matchFrameRateModeLabel(settings.matchFrameRateMode),
                onClick = { onOpenOverlay(TvSettingsOverlay.MatchFrameRate) },
                modifier = leftToCategory.focusRequester(focusTargets.matchFrameRate),
            )
        }
    }

    item(key = "playback-controls", contentType = "settings-group") {
        TvSettingsGroupCard(title = stringResource(R.string.settings_group_controls)) {
            TvSettingsSelectRow(
                title = stringResource(R.string.settings_seek_back_section),
                value = stringResource(R.string.settings_seconds, settings.seekBackSeconds.toInt()),
                onClick = { onOpenOverlay(TvSettingsOverlay.SeekBack) },
                enabled = seekIntervalOptions.isNotEmpty(),
                modifier =
                    leftToCategory
                        .focusRequester(focusTargets.seekBack),
            )
            TvSettingsRowDivider()
            TvSettingsSelectRow(
                title = stringResource(R.string.settings_seek_forward_section),
                value = stringResource(R.string.settings_seconds, settings.seekForwardSeconds.toInt()),
                onClick = { onOpenOverlay(TvSettingsOverlay.SeekForward) },
                enabled = seekIntervalOptions.isNotEmpty(),
                modifier =
                    leftToCategory
                        .focusRequester(focusTargets.seekForward),
            )
            TvSettingsRowDivider()
            TvSettingsToggleRow(
                title = stringResource(R.string.settings_auto_play_next_section),
                checked = settings.autoPlayNextEpisode,
                onCheckedChange = { enabled -> dispatch(AppEvent.SetAutoPlayNextEpisode(enabled)) },
                modifier = leftToCategory,
            )
        }
    }

    item(key = "playback-skip-segments", contentType = "settings-group") {
        TvSettingsGroupCard(title = stringResource(R.string.settings_skip_segments_section)) {
            SEGMENT_SKIP_KINDS.forEachIndexed { index, kind ->
                key(kind) {
                    if (index > 0) {
                        TvSettingsRowDivider()
                    }
                    TvSettingsCycleRow(
                        title = segmentKindSettingsLabel(kind),
                        options = SEGMENT_SKIP_MODES,
                        selectedItem = settings.segmentSkipPreferences.modeFor(kind),
                        label = { mode -> segmentSkipModeLabel(mode) },
                        onSelect = { mode ->
                            dispatch(
                                AppEvent.SetSegmentSkipPreferences(
                                    settings.segmentSkipPreferences.withMode(kind, mode),
                                ),
                            )
                        },
                        modifier = leftToCategory,
                    )
                }
            }
        }
    }
}

private fun LazyListScope.tvAudioAndSubtitlesCategoryItems(
    settings: AppSettings,
    languageSettings: LanguageSettingsState,
    leftToCategory: Modifier,
    focusTargets: TvSettingsFocusTargets,
    onOpenOverlay: (TvSettingsOverlay) -> Unit,
    dispatch: (AppEvent) -> Unit,
) {
    val prefs = languageSettings.preferences

    item(key = "audio-group", contentType = "settings-group") {
        var localOffsetMs by remember(settings.audioOffsetMs) { mutableIntStateOf(settings.audioOffsetMs) }
        val offsetMs = localOffsetMs
        TvSettingsGroupCard(title = stringResource(R.string.settings_group_audio)) {
            TvSettingsSelectRow(
                title = stringResource(R.string.settings_audio_leveling_label),
                subtitle = audioNormalizationModeDescription(settings.audioNormalizationMode),
                value = audioNormalizationModeLabel(settings.audioNormalizationMode),
                onClick = { onOpenOverlay(TvSettingsOverlay.AudioLeveling) },
                modifier = leftToCategory.focusRequester(focusTargets.audioLeveling),
            )
            TvSettingsRowDivider()
            TvSettingsStepperRow(
                title = stringResource(R.string.settings_default_audio_offset_label),
                subtitle = audioSyncHintLabel(offsetMs),
                value = formatSyncOffsetMs(offsetMs),
                decrementHint = stringResource(R.string.sync_step_decrease, AUDIO_OFFSET_STEP_MS),
                incrementHint = stringResource(R.string.sync_step_increase, AUDIO_OFFSET_STEP_MS),
                canDecrement = offsetMs > AUDIO_OFFSET_MIN_MS,
                canIncrement = offsetMs < AUDIO_OFFSET_MAX_MS,
                onDecrement = {
                    val next = (localOffsetMs - AUDIO_OFFSET_STEP_MS).coerceIn(AUDIO_OFFSET_MIN_MS, AUDIO_OFFSET_MAX_MS)
                    if (next != localOffsetMs) {
                        localOffsetMs = next
                        dispatch(AppEvent.SetAudioOffsetMs(next))
                    }
                },
                onIncrement = {
                    val next = (localOffsetMs + AUDIO_OFFSET_STEP_MS).coerceIn(AUDIO_OFFSET_MIN_MS, AUDIO_OFFSET_MAX_MS)
                    if (next != localOffsetMs) {
                        localOffsetMs = next
                        dispatch(AppEvent.SetAudioOffsetMs(next))
                    }
                },
                modifier = leftToCategory.focusRequester(focusTargets.audioOffset),
            )
            if (offsetMs != 0) {
                TvSettingsRowDivider()
                TvSettingsActionRow(
                    title = stringResource(R.string.sync_reset),
                    subtitle = stringResource(R.string.sync_offset_zero),
                    onClick = {
                        focusTargets.audioOffset.requestFocusSafely()
                        localOffsetMs = 0
                        dispatch(AppEvent.SetAudioOffsetMs(0))
                    },
                    accented = true,
                    trailingIcon = null,
                    modifier = leftToCategory,
                )
            }
        }
    }
    item(key = "audio-language-preferences", contentType = "settings-group") {
        val colors = ButterfinTheme.colors
        TvSettingsGroupCard(title = stringResource(R.string.settings_group_language_preferences)) {
            if (prefs == null) {
                if (languageSettings.isLoading) {
                    Text(
                        text = stringResource(R.string.settings_language_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.mutedText,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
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
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                    TvSettingsRowDivider()
                    TvSettingsActionRow(
                        title = stringResource(R.string.settings_language_retry),
                        onClick = { dispatch(AppEvent.LoadLanguageSettings) },
                        accented = true,
                        modifier = leftToCategory,
                    )
                }
            } else {
                val audioDefaultLabel = stringResource(R.string.settings_language_original_default)
                val subtitleDefaultLabel = stringResource(R.string.settings_language_none)
                val audioValue =
                    remember(prefs.audioLanguage, languageSettings.availableLanguages, audioDefaultLabel) {
                        resolveLanguageDisplayName(
                            code = prefs.audioLanguage,
                            availableLanguages = languageSettings.availableLanguages,
                            defaultLabel = audioDefaultLabel,
                        )
                    }
                val subtitleValue =
                    remember(prefs.subtitleLanguage, languageSettings.availableLanguages, subtitleDefaultLabel) {
                        resolveLanguageDisplayName(
                            code = prefs.subtitleLanguage,
                            availableLanguages = languageSettings.availableLanguages,
                            defaultLabel = subtitleDefaultLabel,
                        )
                    }
                if (languageSettings.error != null) {
                    Text(
                        text = languageSettings.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
                TvSettingsSelectRow(
                    title = stringResource(R.string.settings_preferred_audio_language_label),
                    value = audioValue,
                    onClick = { onOpenOverlay(TvSettingsOverlay.AudioLanguage) },
                    modifier = leftToCategory.focusRequester(focusTargets.audioLanguage),
                )
                TvSettingsRowDivider()
                TvSettingsSelectRow(
                    title = stringResource(R.string.settings_preferred_subtitle_language_label),
                    value = subtitleValue,
                    onClick = { onOpenOverlay(TvSettingsOverlay.SubtitleLanguage) },
                    modifier = leftToCategory.focusRequester(focusTargets.subtitleLanguage),
                )
                TvSettingsRowDivider()
                TvSettingsSelectRow(
                    title = stringResource(R.string.settings_subtitle_mode_label),
                    subtitle = subtitleModeDescription(prefs.subtitleMode),
                    value = subtitleModeLabel(prefs.subtitleMode),
                    onClick = { onOpenOverlay(TvSettingsOverlay.SubtitleMode) },
                    modifier = leftToCategory.focusRequester(focusTargets.subtitleMode),
                )
                TvSettingsRowDivider()
                TvSettingsToggleRow(
                    title = stringResource(R.string.settings_remember_audio_track),
                    checked = prefs.rememberAudioSelections,
                    onCheckedChange = { enabled ->
                        dispatch(
                            AppEvent.UpdateLanguagePreferences(
                                prefs.copy(rememberAudioSelections = enabled),
                            ),
                        )
                    },
                    modifier = leftToCategory,
                )
                TvSettingsRowDivider()
                TvSettingsToggleRow(
                    title = stringResource(R.string.settings_remember_subtitle_track),
                    checked = prefs.rememberSubtitleSelections,
                    onCheckedChange = { enabled ->
                        dispatch(
                            AppEvent.UpdateLanguagePreferences(
                                prefs.copy(rememberSubtitleSelections = enabled),
                            ),
                        )
                    },
                    modifier = leftToCategory,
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
                isTv = true,
                modifier = Modifier.fillMaxWidth(),
            )
            TvSettingsGroupCard {
                TvSettingsCycleRow(
                    title = stringResource(R.string.settings_subtitle_size_label),
                    options = SubtitleSize.entries,
                    selectedItem = subtitleStyle.size,
                    label = { subtitleSizeLabel(it) },
                    onSelect = { size ->
                        dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(size = size)))
                    },
                    modifier = leftToCategory,
                )
                TvSettingsRowDivider()
                TvSettingsCycleRow(
                    title = stringResource(R.string.settings_subtitle_color_label),
                    options = SubtitleColor.entries,
                    selectedItem = subtitleStyle.color,
                    label = { subtitleColorLabel(it) },
                    onSelect = { color ->
                        dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(color = color)))
                    },
                    modifier = leftToCategory,
                )
                TvSettingsRowDivider()
                TvSettingsCycleRow(
                    title = stringResource(R.string.settings_subtitle_background_label),
                    options = SubtitleBackground.entries,
                    selectedItem = subtitleStyle.background,
                    label = { subtitleBackgroundLabel(it) },
                    onSelect = { background ->
                        dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(background = background)))
                    },
                    modifier = leftToCategory,
                )
                TvSettingsRowDivider()
                TvSettingsCycleRow(
                    title = stringResource(R.string.settings_subtitle_edge_label),
                    options = SubtitleEdge.entries,
                    selectedItem = subtitleStyle.edge,
                    label = { subtitleEdgeLabel(it) },
                    onSelect = { edge ->
                        dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(edge = edge)))
                    },
                    modifier = leftToCategory,
                )
                TvSettingsRowDivider()
                TvSettingsCycleRow(
                    title = stringResource(R.string.settings_subtitle_position_label),
                    options = SubtitlePosition.entries,
                    selectedItem = subtitleStyle.position,
                    label = { subtitlePositionLabel(it) },
                    onSelect = { position ->
                        dispatch(AppEvent.SetSubtitleStyle(subtitleStyle.copy(position = position)))
                    },
                    modifier = leftToCategory,
                )
            }
        }
    }
}

private fun LazyListScope.tvAppearanceCategoryItems(
    settings: AppSettings,
    idleTimeoutOptions: List<IdleTimeoutOption>,
    libraries: List<LibrarySummary>,
    homeLayout: HomeLayoutPreferences,
    currentAppLanguageTag: String?,
    leftToCategory: Modifier,
    focusTargets: TvSettingsFocusTargets,
    onOpenOverlay: (TvSettingsOverlay) -> Unit,
    dispatch: (AppEvent) -> Unit,
) {
    item(key = "appearance-theme", contentType = "settings-group") {
        val colors = ButterfinTheme.colors
        TvSettingsGroupCard(title = stringResource(R.string.settings_group_theme)) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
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
                LazyRow(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .focusRestorer(),
                    contentPadding = ACCENT_SWATCH_ROW_PADDING,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(
                        items = AccentPalette.entries,
                        key = { _, palette -> palette.name },
                        contentType = { _, _ -> "accent-swatch" },
                    ) { index, palette ->
                        TvAccentSwatch(
                            palette = palette,
                            selected = settings.accent == palette,
                            onClick = { dispatch(AppEvent.SetAccent(palette)) },
                            modifier = if (index == 0) leftToCategory else Modifier,
                        )
                    }
                }
            }
        }
    }

    item(key = "appearance-language", contentType = "settings-group") {
        TvSettingsGroupCard(title = stringResource(R.string.settings_group_language)) {
            TvSettingsSelectRow(
                title = stringResource(R.string.settings_app_language_label),
                value = appLanguageLabel(currentAppLanguageTag),
                onClick = { onOpenOverlay(TvSettingsOverlay.AppLanguage) },
                modifier = leftToCategory.focusRequester(focusTargets.appLanguage),
            )
        }
    }

    if (idleTimeoutOptions.isNotEmpty()) {
        item(key = "appearance-screen", contentType = "settings-group") {
            TvSettingsGroupCard(title = stringResource(R.string.settings_group_screen)) {
                TvSettingsSelectRow(
                    title = stringResource(R.string.settings_idle_screen_section),
                    value = idleTimeoutLabel(settings.idleTimeoutMinutes),
                    onClick = { onOpenOverlay(TvSettingsOverlay.IdleTimeout) },
                    modifier = leftToCategory.focusRequester(focusTargets.idleTimeout),
                )
            }
        }
    }

    item(key = "appearance-date-time", contentType = "settings-group") {
        TvSettingsGroupCard(title = stringResource(R.string.settings_group_date_time)) {
            TvSettingsSelectRow(
                title = stringResource(R.string.settings_time_format_label),
                value = timeFormatOptionLabel(settings.timeFormat),
                onClick = { onOpenOverlay(TvSettingsOverlay.TimeFormat) },
                modifier = leftToCategory.focusRequester(focusTargets.timeFormat),
            )
            TvSettingsRowDivider()
            TvSettingsSelectRow(
                title = stringResource(R.string.settings_date_format_label),
                value = dateFormatOptionLabel(settings.dateFormat),
                onClick = { onOpenOverlay(TvSettingsOverlay.DateFormat) },
                modifier = leftToCategory.focusRequester(focusTargets.dateFormat),
            )
        }
    }

    item(key = "appearance-home-screen", contentType = "settings-group") {
        TvSettingsGroupCard(title = stringResource(R.string.settings_group_home_screen)) {
            TvSettingsSelectRow(
                title = stringResource(R.string.settings_home_layout_label),
                subtitle = stringResource(R.string.settings_home_layout_subtitle),
                value = homeLayoutSummary(homeLayout, libraries),
                onClick = { onOpenOverlay(TvSettingsOverlay.HomeLayout) },
                modifier = leftToCategory.focusRequester(focusTargets.homeLayout),
            )
        }
    }
}

private fun LazyListScope.tvAccountCategoryItems(
    session: SessionSummary,
    settings: AppSettings,
    leftToCategory: Modifier,
    focusTargets: TvSettingsFocusTargets,
    onOpenOverlay: (TvSettingsOverlay) -> Unit,
    dispatch: (AppEvent) -> Unit,
) {
    item(key = "account-profile", contentType = "settings-group") {
        TvSettingsGroupCard(title = stringResource(R.string.settings_group_active_profile)) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UserAvatar(
                    avatarUrl = session.avatarUrl,
                    username = session.username,
                    size = 40.dp,
                    highlighted = true,
                )
                TvMetadataField(
                    label = stringResource(R.string.settings_username_label),
                    value = session.username,
                    modifier = Modifier.weight(1f),
                )
                TvMetadataField(
                    label = stringResource(R.string.settings_server_label),
                    value = session.serverName,
                    modifier = Modifier.weight(1f),
                )
            }
            TvSettingsRowDivider()
            TvSettingsActionRow(
                title = stringResource(R.string.settings_switch_profile),
                onClick = { dispatch(AppEvent.OpenProfilePicker) },
                accented = true,
                modifier = leftToCategory,
            )
            TvSettingsRowDivider()
            TvSettingsActionRow(
                title = stringResource(R.string.settings_add_account),
                onClick = { dispatch(AppEvent.OpenAddAccount) },
                modifier = leftToCategory,
            )
            TvSettingsRowDivider()
            TvSettingsSelectRow(
                title = stringResource(R.string.settings_startup_behavior_label),
                value = startupBehaviorLabel(settings.startupBehavior),
                onClick = { onOpenOverlay(TvSettingsOverlay.StartupBehavior) },
                modifier = leftToCategory.focusRequester(focusTargets.startupBehavior),
            )
            TvSettingsRowDivider()
            TvSettingsActionRow(
                title = stringResource(R.string.settings_sign_out),
                onClick = { dispatch(AppEvent.SignOut) },
                destructive = true,
                modifier = leftToCategory,
            )
        }
    }

    item(key = "account-profile-pin", contentType = "settings-group") {
        TvSettingsGroupCard(title = stringResource(R.string.settings_group_profile_pin)) {
            if (!session.hasPin) {
                TvSettingsActionRow(
                    title = stringResource(R.string.settings_set_profile_pin),
                    onClick = { dispatch(AppEvent.StartAccountPinFlow(AccountPinFlow.Set)) },
                    modifier = leftToCategory.focusRequester(focusTargets.setPin),
                )
            } else {
                TvSettingsActionRow(
                    title = stringResource(R.string.settings_change_pin),
                    onClick = { dispatch(AppEvent.StartAccountPinFlow(AccountPinFlow.Change)) },
                    modifier = leftToCategory.focusRequester(focusTargets.changePin),
                )
                TvSettingsRowDivider()
                TvSettingsActionRow(
                    title = stringResource(R.string.settings_remove_pin),
                    onClick = { dispatch(AppEvent.StartAccountPinFlow(AccountPinFlow.Remove)) },
                    destructive = true,
                    modifier = leftToCategory.focusRequester(focusTargets.removePin),
                )
            }
        }
    }
}

private fun LazyListScope.tvServersCategoryItems(
    session: SessionSummary,
    libraryScan: LibraryScanState,
    libraries: List<LibrarySummary>,
    savedServers: List<SavedServer>,
    removingServerId: String?,
    localNetworkPermission: LocalNetworkPermissionStatus,
    leftToCategory: Modifier,
    focusTargets: TvSettingsFocusTargets,
    onOpenOverlay: (TvSettingsOverlay) -> Unit,
    dispatch: (AppEvent) -> Unit,
) {
    val isRemovingAny = removingServerId != null

    item(key = "servers-current", contentType = "settings-group") {
        val notSetLabel = stringResource(R.string.settings_server_urls_not_set)
        TvSettingsGroupCard(title = stringResource(R.string.settings_group_current_server)) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvMetadataField(
                    label = stringResource(R.string.settings_server_label),
                    value = session.serverName,
                    modifier = Modifier.weight(1f),
                )
                Column(
                    modifier = Modifier.weight(1.4f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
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
            }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TvMetadataField(
                    label = stringResource(R.string.settings_server_local_url_label),
                    value = session.localUrl ?: notSetLabel,
                    modifier = Modifier.weight(1f),
                )
                TvMetadataField(
                    label = stringResource(R.string.settings_server_remote_url_label),
                    value = session.remoteUrl ?: notSetLabel,
                    modifier = Modifier.weight(1f),
                )
            }
            TvSettingsRowDivider()
            TvSettingsSelectRow(
                title = stringResource(R.string.settings_server_urls_label),
                value = serverEndpointsConfigSummary(session),
                enabled = !isRemovingAny,
                onClick = { dispatch(AppEvent.EditServerEndpoints(session.serverId)) },
                modifier = leftToCategory.focusRequester(focusTargets.serverUrls),
            )
            if (session.hasDualEndpoints()) {
                TvSettingsRowDivider()
                TvSettingsActionRow(
                    title = stringResource(R.string.settings_server_recheck_connection),
                    enabled = !isRemovingAny,
                    onClick = { dispatch(AppEvent.RecheckServerEndpoint) },
                    modifier = leftToCategory,
                )
            }
            if (localNetworkPermission != LocalNetworkPermissionStatus.Granted) {
                TvSettingsRowDivider()
                TvSettingsSelectRow(
                    title = stringResource(R.string.settings_local_network_permission_label),
                    subtitle = stringResource(R.string.settings_local_network_permission_desc),
                    value = stringResource(R.string.settings_local_network_permission_action),
                    enabled = !isRemovingAny,
                    onClick = { dispatch(AppEvent.RequestLocalNetworkPermission) },
                    modifier = leftToCategory,
                )
            }
        }
    }

    if (libraryScan.canScan) {
        item(key = "servers-library-maintenance", contentType = "settings-group") {
            val colors = ButterfinTheme.colors
            val statusText = libraryScanStatusText(libraryScan)
            val scanBusy = libraryScan.isBusy
            TvSettingsGroupCard(title = stringResource(R.string.settings_group_library_maintenance)) {
                TvSettingsActionRow(
                    title = stringResource(R.string.settings_rescan_all_libraries),
                    subtitle = statusText,
                    subtitleColor = colors.accent,
                    enabled = !scanBusy,
                    onClick = { dispatch(AppEvent.TriggerLibraryScan(libraryId = null)) },
                    modifier = leftToCategory,
                )
                if (libraryScan.error != null) {
                    Text(
                        text = libraryScan.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
                if (libraries.size > 1) {
                    TvSettingsRowDivider()
                    TvSettingsSelectRow(
                        title = stringResource(R.string.settings_rescan_a_library),
                        value = stringResource(R.string.settings_choose_library),
                        enabled = !scanBusy,
                        onClick = { onOpenOverlay(TvSettingsOverlay.RescanLibrary) },
                        modifier = leftToCategory.focusRequester(focusTargets.rescanLibrary),
                    )
                }
            }
        }
    }

    item(key = "servers-saved", contentType = "settings-group") {
        TvSettingsGroupCard(title = stringResource(R.string.settings_group_saved_servers)) {
            savedServers.forEachIndexed { index, server ->
                if (index > 0) {
                    TvSettingsRowDivider()
                }
                val isActive = server.serverId == session.serverId
                TvSettingsSelectRow(
                    title = server.serverName,
                    subtitle = server.serverUrl,
                    value =
                        if (isActive) {
                            stringResource(R.string.settings_server_active_badge)
                        } else {
                            savedServerEndpointsSummary(server)
                        },
                    enabled = !isRemovingAny,
                    onClick = { onOpenOverlay(TvSettingsOverlay.ManageServer(server.serverId)) },
                    modifier = leftToCategory.focusRequester(focusTargets.savedServerRow(server.serverId)),
                )
            }
            if (savedServers.isNotEmpty()) {
                TvSettingsRowDivider()
            }
            TvSettingsActionRow(
                title = stringResource(R.string.settings_add_server),
                accented = true,
                enabled = !isRemovingAny,
                onClick = { dispatch(AppEvent.OpenAddServer) },
                modifier = leftToCategory,
            )
        }
    }
}

private fun LazyListScope.tvQuickConnectCategoryItems(
    session: SessionSummary,
    quickConnectAuthorize: QuickConnectAuthorizeState,
    isDetailPaneFocused: Boolean,
    activeCategoryFocus: FocusRequester,
    dispatch: (AppEvent) -> Unit,
) {
    item(key = "quick-connect-authorize", contentType = "settings-group") {
        TvQuickConnectAuthorizeCard(
            session = session,
            state = quickConnectAuthorize,
            isDetailPaneFocused = isDetailPaneFocused,
            activeCategoryFocus = activeCategoryFocus,
            dispatch = dispatch,
        )
    }
}

@Composable
private fun TvQuickConnectAuthorizeCard(
    session: SessionSummary,
    state: QuickConnectAuthorizeState,
    isDetailPaneFocused: Boolean,
    activeCategoryFocus: FocusRequester,
    dispatch: (AppEvent) -> Unit,
) {
    val colors = ButterfinTheme.colors
    var digits by remember { mutableStateOf("") }
    val keyRequesters = remember { List(PIN_KEYPAD_KEYS.size) { FocusRequester() } }
    val authorizeButtonFocus = remember { FocusRequester() }
    val authorizeAnotherFocus = remember { FocusRequester() }
    var lastAuthorized by remember { mutableStateOf(state.isAuthorized) }
    var pendingFocusTransitionToAuthorized by remember { mutableStateOf<Boolean?>(null) }

    if (state.isAuthorized != lastAuthorized) {
        lastAuthorized = state.isAuthorized
        if (!state.isAuthorized) {
            digits = ""
        }
        if (isDetailPaneFocused) {
            pendingFocusTransitionToAuthorized = state.isAuthorized
        }
    }

    LaunchedEffect(pendingFocusTransitionToAuthorized) {
        val targetAuthorized = pendingFocusTransitionToAuthorized ?: return@LaunchedEffect
        pendingFocusTransitionToAuthorized = null
        if (targetAuthorized) {
            requestFocusWithRetry(authorizeAnotherFocus)
        } else {
            requestFocusWithRetry(keyRequesters[0])
        }
    }

    val handleKey: (PinKey) -> Unit = { key ->
        if (!state.isSubmitting && !state.isAuthorized) {
            val next = applyPinKey(digits, key, maxLength = QUICK_CONNECT_CODE_LENGTH)
            if (next != digits) {
                digits = next
                if (state.error != null) {
                    dispatch(AppEvent.ResetQuickConnectAuthorize)
                }
            }
        }
    }

    val canSubmit = !state.isSubmitting && digits.length == QUICK_CONNECT_CODE_LENGTH
    val keypadAlpha = if (state.isSubmitting) 0.55f else 1f
    val keyShape = ClickableSurfaceDefaults.shape(shape = TV_QUICK_CONNECT_KEY_SHAPE)
    val keyColors =
        ClickableSurfaceDefaults.colors(
            containerColor = colors.cardPlaceholder.copy(alpha = 0.72f),
            contentColor = Color.White,
            focusedContainerColor = colors.accent.copy(alpha = 0.28f),
            focusedContentColor = Color.White,
        )
    val keyScale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f)
    val restingKeyBorder =
        remember(colors.subtleBorder) {
            Border(
                BorderStroke(1.dp, colors.subtleBorder.copy(alpha = 0.65f)),
                shape = TV_QUICK_CONNECT_KEY_SHAPE,
            )
        }
    val focusedKeyBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = TV_QUICK_CONNECT_KEY_SHAPE)
        }
    val keyBorder =
        ClickableSurfaceDefaults.border(
            border = restingKeyBorder,
            focusedBorder = focusedKeyBorder,
        )
    val keyGlow = ClickableSurfaceDefaults.glow()

    val keyFocusModifiers =
        remember(keyRequesters, activeCategoryFocus, authorizeButtonFocus) {
            List(PIN_KEYPAD_KEYS.size) { index ->
                val row = index / PIN_KEYPAD_COLUMNS
                val col = index % PIN_KEYPAD_COLUMNS
                Modifier
                    .focusRequester(keyRequesters[index])
                    .focusProperties {
                        up =
                            if (row > 0) {
                                keyRequesters[(row - 1) * PIN_KEYPAD_COLUMNS + col]
                            } else {
                                FocusRequester.Cancel
                            }
                        down =
                            if (row < PIN_KEYPAD_ROWS - 1) {
                                keyRequesters[(row + 1) * PIN_KEYPAD_COLUMNS + col]
                            } else {
                                authorizeButtonFocus
                            }
                        left =
                            if (col > 0) {
                                keyRequesters[row * PIN_KEYPAD_COLUMNS + (col - 1)]
                            } else {
                                activeCategoryFocus
                            }
                        right =
                            if (col < PIN_KEYPAD_COLUMNS - 1) {
                                keyRequesters[row * PIN_KEYPAD_COLUMNS + (col + 1)]
                            } else {
                                FocusRequester.Cancel
                            }
                    }
            }
        }

    TvSettingsGroupCard(title = stringResource(R.string.settings_summary_quick_connect)) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .onPreviewKeyEvent { keyEvent ->
                        if (state.isAuthorized || state.isSubmitting) {
                            return@onPreviewKeyEvent false
                        }
                        val mapped =
                            mapHardwarePinKey(keyEvent.nativeKeyEvent.keyCode)
                                ?: return@onPreviewKeyEvent false
                        when (keyEvent.type) {
                            KeyEventType.KeyDown -> {
                                if (keyEvent.nativeKeyEvent.repeatCount == 0) {
                                    handleKey(mapped)
                                }
                                true
                            }

                            KeyEventType.KeyUp -> {
                                true
                            }

                            else -> {
                                false
                            }
                        }
                    }.padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UserAvatar(
                    avatarUrl = session.avatarUrl,
                    username = session.username,
                    size = 40.dp,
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
                        text = stringResource(R.string.settings_quick_connect_subtitle, session.username),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.mutedText,
                        maxLines = 2,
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
                            .padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(colors.accent.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = ButterfinIcons.Check,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(28.dp),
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
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.mutedText,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    TvActionButton(
                        label = stringResource(R.string.settings_quick_connect_authorize_another),
                        onClick = {
                            digits = ""
                            dispatch(AppEvent.ResetQuickConnectAuthorize)
                        },
                        primary = true,
                        modifier =
                            Modifier
                                .focusRequester(authorizeAnotherFocus)
                                .focusProperties {
                                    left = activeCategoryFocus
                                    up = FocusRequester.Cancel
                                    down = FocusRequester.Cancel
                                    right = FocusRequester.Cancel
                                },
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TvQuickConnectCodeSlots(
                        digits = digits,
                        hasError = state.error != null,
                    )

                    Box(
                        modifier = Modifier.heightIn(min = 20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            state.isSubmitting -> {
                                Text(
                                    text = stringResource(R.string.settings_quick_connect_authorizing),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.accent,
                                    maxLines = 1,
                                )
                            }

                            state.error != null -> {
                                Text(
                                    text = state.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.width(312.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (row in 0 until PIN_KEYPAD_ROWS) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                for (col in 0 until PIN_KEYPAD_COLUMNS) {
                                    val index = row * PIN_KEYPAD_COLUMNS + col
                                    val key = PIN_KEYPAD_KEYS[index]
                                    Surface(
                                        onClick = { handleKey(key) },
                                        shape = keyShape,
                                        colors = keyColors,
                                        scale = keyScale,
                                        border = keyBorder,
                                        glow = keyGlow,
                                        modifier =
                                            Modifier
                                                .weight(1f)
                                                .height(44.dp)
                                                .then(keyFocusModifiers[index]),
                                    ) {
                                        Box(
                                            modifier =
                                                Modifier
                                                    .fillMaxSize()
                                                    .graphicsLayer { alpha = keypadAlpha },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            TvPinKeyContent(
                                                key = key,
                                                digitStyle = MaterialTheme.typography.titleMedium,
                                                backspaceIconSize = 18.dp,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(2.dp))

                    TvActionButton(
                        label =
                            stringResource(
                                if (state.isSubmitting) {
                                    R.string.settings_quick_connect_authorizing
                                } else {
                                    R.string.settings_quick_connect_authorize_action
                                },
                            ),
                        onClick = {
                            if (canSubmit) {
                                dispatch(AppEvent.AuthorizeQuickConnect(digits))
                            }
                        },
                        primary = true,
                        contentAlpha = if (canSubmit) 1f else 0.45f,
                        modifier =
                            Modifier
                                .testTag(QUICK_CONNECT_AUTHORIZE_BUTTON_TEST_TAG)
                                .focusRequester(authorizeButtonFocus)
                                .focusProperties {
                                    up = keyRequesters[PIN_ZERO_KEY_INDEX]
                                    down = FocusRequester.Cancel
                                    left = activeCategoryFocus
                                    right = FocusRequester.Cancel
                                },
                    )
                }
            }
        }
    }
}

@Composable
private fun TvQuickConnectCodeSlots(
    digits: String,
    hasError: Boolean,
) {
    val colors = ButterfinTheme.colors
    val errorColor = MaterialTheme.colorScheme.error
    val description = stringResource(R.string.settings_quick_connect_code_slots_description, digits.length)
    Row(
        modifier =
            Modifier
                .testTag(TV_QUICK_CONNECT_CODE_SLOTS_TEST_TAG)
                .semantics(mergeDescendants = true) {
                    contentDescription = description
                },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (index in 0 until QUICK_CONNECT_CODE_LENGTH) {
            if (index == 3) {
                Spacer(Modifier.width(6.dp))
            }
            val digitChar = digits.getOrNull(index)
            val isNext = index == digits.length
            val borderColor =
                when {
                    hasError -> errorColor
                    isNext -> colors.accent
                    digitChar != null -> colors.accent.copy(alpha = 0.55f)
                    else -> colors.subtleBorder.copy(alpha = 0.6f)
                }
            val borderWidth = if (isNext && !hasError) 2.dp else 1.dp
            Box(
                modifier =
                    Modifier
                        .size(width = 42.dp, height = 48.dp)
                        .clip(TV_QUICK_CONNECT_SLOT_SHAPE)
                        .background(colors.cardPlaceholder.copy(alpha = 0.72f))
                        .border(borderWidth, borderColor, TV_QUICK_CONNECT_SLOT_SHAPE),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = digitChar?.toString().orEmpty(),
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun LazyListScope.tvAboutCategoryItems(
    aboutInfo: AppAboutInfo?,
    lastCrashLog: String?,
    timeFormat: TimeFormatPreference,
    dateFormat: DateFormatPreference,
    leftToCategory: Modifier,
    focusTargets: TvSettingsFocusTargets,
    onOpenOverlay: (TvSettingsOverlay) -> Unit,
    dispatch: (AppEvent) -> Unit,
) {
    if (aboutInfo != null) {
        item(key = "about-application", contentType = "settings-group") {
            val debugTag = stringResource(R.string.settings_about_debug_tag)
            val unavailableLabel = stringResource(R.string.settings_about_unavailable)
            val sdrLabel = stringResource(R.string.settings_about_hdr_sdr)
            TvSettingsGroupCard(title = stringResource(R.string.settings_group_application)) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        TvMetadataField(
                            label = stringResource(R.string.settings_about_app_version_label),
                            value = formatAppVersion(aboutInfo, debugTag),
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                        )
                        TvMetadataField(
                            label = stringResource(R.string.settings_about_core_version_label),
                            value = aboutInfo.coreVersion.trim().ifEmpty { unavailableLabel },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        TvMetadataField(
                            label = stringResource(R.string.settings_about_server_version_label),
                            value = formatServerVersion(aboutInfo, unavailableLabel),
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                        )
                        TvMetadataField(
                            label = stringResource(R.string.settings_about_device_label),
                            value = aboutInfo.deviceModel.trim().ifEmpty { unavailableLabel },
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        TvMetadataField(
                            label = stringResource(R.string.settings_about_android_label),
                            value = formatAndroidVersion(aboutInfo.androidVersion, aboutInfo.apiLevel),
                            modifier = Modifier.weight(1f),
                        )
                        TvMetadataField(
                            label = stringResource(R.string.settings_about_abi_label),
                            value =
                                aboutInfo.primaryAbi
                                    ?.trim()
                                    .orEmpty()
                                    .ifEmpty { unavailableLabel },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    TvMetadataField(
                        label = stringResource(R.string.settings_about_hdr_label),
                        value = formatHdrSummary(aboutInfo.hdrCapabilities, sdrLabel),
                        maxLines = 2,
                    )
                }
            }
        }

        item(key = "about-legal-support", contentType = "settings-group") {
            val linkRows = remember { BUTTERFIN_PROJECT_LINKS.chunked(2) }
            TvSettingsGroupCard(title = stringResource(R.string.settings_group_legal_support)) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TvMetadataField(
                        label = stringResource(R.string.settings_about_license_label),
                        value = BUTTERFIN_LICENSE,
                    )
                    for (rowLinks in linkRows) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            for (link in rowLinks) {
                                TvMetadataField(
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
                }
                TvSettingsRowDivider()
                TvSettingsActionRow(
                    title = stringResource(R.string.settings_about_open_source_licenses),
                    onClick = { onOpenOverlay(TvSettingsOverlay.Licenses) },
                    modifier = leftToCategory.focusRequester(focusTargets.openSourceLicenses),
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
            TvSettingsGroupCard(title = stringResource(R.string.settings_diagnostics_section)) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_last_crash_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.mutedText,
                    )
                    Text(
                        text = displayedCrashLog,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = Color.White.copy(alpha = 0.9f),
                        maxLines = 18,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TvSettingsRowDivider()
                TvSettingsActionRow(
                    title = stringResource(R.string.settings_clear_crash_log),
                    onClick = { dispatch(AppEvent.ClearCrashLog) },
                    destructive = true,
                    modifier = leftToCategory,
                )
            }
        }
    }
}

@Composable
private fun TvSettingsOverlayHost(
    activeOverlay: TvSettingsOverlay?,
    session: SessionSummary,
    settings: AppSettings,
    bitrateOptions: List<BitrateOption>,
    seekIntervalOptions: List<UInt>,
    idleTimeoutOptions: List<IdleTimeoutOption>,
    languageSettings: LanguageSettingsState,
    libraries: List<LibrarySummary>,
    homeLayout: HomeLayoutPreferences,
    savedServers: List<SavedServer>,
    currentAppLanguageTag: String?,
    onSelectAppLanguage: (String?) -> Unit,
    dispatch: (AppEvent) -> Unit,
    onDismiss: () -> Unit,
    onCloseWithoutFocusRestore: () -> Unit,
) {
    when (activeOverlay) {
        null -> Unit

        TvSettingsOverlay.Bitrate -> {
            TvOptionPickerOverlay(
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

        TvSettingsOverlay.MatchFrameRate -> {
            TvOptionPickerOverlay(
                title = stringResource(R.string.settings_match_frame_rate_section),
                options = MATCH_FRAME_RATE_MODES,
                selectedOption = settings.matchFrameRateMode,
                key = { it.name },
                label = { matchFrameRateModeLabel(it) },
                description = { matchFrameRateModeDescription(it) },
                onSelect = { mode ->
                    dispatch(AppEvent.SetMatchFrameRateMode(mode))
                    onDismiss()
                },
                onDismiss = onDismiss,
            )
        }

        TvSettingsOverlay.SeekBack -> {
            TvOptionPickerOverlay(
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

        TvSettingsOverlay.SeekForward -> {
            TvOptionPickerOverlay(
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

        TvSettingsOverlay.AudioLeveling -> {
            TvOptionPickerOverlay(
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

        TvSettingsOverlay.AudioLanguage -> {
            val prefs = languageSettings.preferences
            if (prefs != null) {
                TvLanguagePickerOverlay(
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

        TvSettingsOverlay.SubtitleLanguage -> {
            val prefs = languageSettings.preferences
            if (prefs != null) {
                TvLanguagePickerOverlay(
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

        TvSettingsOverlay.SubtitleMode -> {
            val prefs = languageSettings.preferences
            if (prefs != null) {
                TvOptionPickerOverlay(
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

        TvSettingsOverlay.AppLanguage -> {
            val displayLocale = currentDisplayLocale()
            val selectedOption = resolveAppLanguageChoice(currentAppLanguageTag)
            TvOptionPickerOverlay(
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

        TvSettingsOverlay.IdleTimeout -> {
            TvOptionPickerOverlay(
                title = stringResource(R.string.settings_idle_screen_section),
                options = idleTimeoutOptions,
                selectedOption = IdleTimeoutOption(settings.idleTimeoutMinutes),
                key = { it.minutes?.toInt() ?: -1 },
                label = { idleTimeoutLabel(it.minutes) },
                onSelect = { option ->
                    dispatch(AppEvent.SetIdleTimeoutMinutes(option.minutes))
                    onDismiss()
                },
                onDismiss = onDismiss,
            )
        }

        TvSettingsOverlay.TimeFormat -> {
            TvOptionPickerOverlay(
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

        TvSettingsOverlay.DateFormat -> {
            TvOptionPickerOverlay(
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

        TvSettingsOverlay.HomeLayout -> {
            TvHomeLayoutOverlay(
                homeLayout = homeLayout,
                libraries = libraries,
                onSave = { preferences -> dispatch(AppEvent.SaveHomeLayout(preferences)) },
                onReset = { dispatch(AppEvent.ResetHomeLayout) },
                onDismiss = onDismiss,
            )
        }

        TvSettingsOverlay.StartupBehavior -> {
            TvOptionPickerOverlay(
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

        TvSettingsOverlay.RescanLibrary -> {
            TvOptionPickerOverlay(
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

        is TvSettingsOverlay.ManageServer -> {
            val server = savedServers.firstOrNull { it.serverId == activeOverlay.serverId }
            if (server != null) {
                TvManageServerOverlay(
                    server = server,
                    isActiveServer = server.serverId == session.serverId,
                    onEditAddresses = {
                        onCloseWithoutFocusRestore()
                        dispatch(AppEvent.EditServerEndpoints(server.serverId))
                    },
                    onRemove = {
                        onDismiss()
                        dispatch(AppEvent.RemoveServer(server.serverId))
                    },
                    onDismiss = onDismiss,
                )
            }
        }

        TvSettingsOverlay.Licenses -> {
            TvOpenSourceLicensesOverlay(onDismiss = onDismiss)
        }
    }
}

@Composable
private fun TvManageServerOverlay(
    server: SavedServer,
    isActiveServer: Boolean,
    onEditAddresses: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    var confirmingRemove by remember(server.serverId) { mutableStateOf(false) }
    val firstOptionFocus = remember(server.serverId, confirmingRemove) { FocusRequester() }
    val rowShape = ClickableSurfaceDefaults.shape(shape = LICENSES_ROW_SHAPE)
    val rowColors =
        ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = colors.cardPlaceholder,
            focusedContentColor = Color.White,
        )
    val destructiveRowColors =
        ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.error,
            focusedContainerColor = colors.cardPlaceholder,
            focusedContentColor = MaterialTheme.colorScheme.error,
        )
    val rowScale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f)
    val focusedBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = LICENSES_ROW_SHAPE)
        }
    val rowBorder = ClickableSurfaceDefaults.border(focusedBorder = focusedBorder)
    val rowGlow = ClickableSurfaceDefaults.glow()

    BackHandler {
        if (confirmingRemove) {
            confirmingRemove = false
        } else {
            onDismiss()
        }
    }

    LaunchedEffect(server.serverId, confirmingRemove) {
        withFrameNanos {}
        firstOptionFocus.requestFocusSafely()
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.56f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .width(400.dp)
                    .clip(LICENSES_DIALOG_SHAPE)
                    .background(colors.railSurface.copy(alpha = 0.96f))
                    .border(1.dp, colors.subtleBorder.copy(alpha = 0.7f), LICENSES_DIALOG_SHAPE)
                    .focusGroup()
                    .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!confirmingRemove) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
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

                Surface(
                    onClick = onEditAddresses,
                    shape = rowShape,
                    colors = rowColors,
                    scale = rowScale,
                    border = rowBorder,
                    glow = rowGlow,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .focusRequester(firstOptionFocus)
                            .focusProperties {
                                left = FocusRequester.Cancel
                                right = FocusRequester.Cancel
                                up = FocusRequester.Cancel
                            },
                ) {
                    Text(
                        text = stringResource(R.string.settings_server_edit_addresses),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }

                Surface(
                    onClick = { confirmingRemove = true },
                    shape = rowShape,
                    colors = destructiveRowColors,
                    scale = rowScale,
                    border = rowBorder,
                    glow = rowGlow,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .focusProperties {
                                left = FocusRequester.Cancel
                                right = FocusRequester.Cancel
                                down = FocusRequester.Cancel
                            },
                ) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = ButterfinIcons.Delete,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.server_action_remove),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.server_remove_confirm_title, server.serverName),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
                Text(
                    text =
                        stringResource(
                            if (isActiveServer) {
                                R.string.server_remove_active_confirm_message
                            } else {
                                R.string.server_remove_confirm_message
                            },
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.mutedText,
                )

                Surface(
                    onClick = { confirmingRemove = false },
                    shape = rowShape,
                    colors = rowColors,
                    scale = rowScale,
                    border = rowBorder,
                    glow = rowGlow,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .focusRequester(firstOptionFocus)
                            .focusProperties {
                                left = FocusRequester.Cancel
                                right = FocusRequester.Cancel
                                up = FocusRequester.Cancel
                            },
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }

                Surface(
                    onClick = onRemove,
                    shape = rowShape,
                    colors = destructiveRowColors,
                    scale = rowScale,
                    border = rowBorder,
                    glow = rowGlow,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .focusProperties {
                                left = FocusRequester.Cancel
                                right = FocusRequester.Cancel
                                down = FocusRequester.Cancel
                            },
                ) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = ButterfinIcons.Delete,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.action_remove),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun matchFrameRateModeLabel(mode: MatchFrameRateMode): String =
    stringResource(
        when (mode) {
            MatchFrameRateMode.OFF -> R.string.settings_match_frame_rate_off
            MatchFrameRateMode.SEAMLESS_ONLY -> R.string.settings_match_frame_rate_seamless_only
            MatchFrameRateMode.ALWAYS -> R.string.settings_match_frame_rate_always
        },
    )

@Composable
private fun matchFrameRateModeDescription(mode: MatchFrameRateMode): String =
    stringResource(
        when (mode) {
            MatchFrameRateMode.OFF -> R.string.settings_match_frame_rate_desc_off
            MatchFrameRateMode.SEAMLESS_ONLY -> R.string.settings_match_frame_rate_desc_seamless_only
            MatchFrameRateMode.ALWAYS -> R.string.settings_match_frame_rate_desc_always
        },
    )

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
                border = ACCENT_SWATCH_DEFAULT_BORDER,
                selectedBorder = ACCENT_SWATCH_SELECTED_BORDER,
                focusedBorder = ACCENT_SWATCH_FOCUSED_BORDER,
                focusedSelectedBorder = ACCENT_SWATCH_FOCUSED_BORDER,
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
private fun TvMetadataField(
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
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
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
    val rowScale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f)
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

@Composable
private fun TvServerEndpointsOverlay(
    editor: ServerEndpointsEditorState,
    onSave: (localUrl: String, remoteUrl: String, verifyConnectivity: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    var localUrl by remember(editor.serverId) { mutableStateOf(editor.localUrl) }
    var remoteUrl by remember(editor.serverId) { mutableStateOf(editor.remoteUrl) }
    var verifyConnectivity by remember(editor.serverId) { mutableStateOf(true) }

    val localFocus = remember { FocusRequester() }
    val remoteFocus = remember { FocusRequester() }
    val verifyFocus = remember { FocusRequester() }
    val cancelFocus = remember { FocusRequester() }
    val saveFocus = remember { FocusRequester() }

    val submit = {
        if (!editor.isSaving) {
            saveFocus.requestFocusSafely()
            onSave(localUrl, remoteUrl, verifyConnectivity)
        }
    }
    val savingAlpha = if (editor.isSaving) 0.55f else 1f

    BackHandler(enabled = true) {
        if (!editor.isSaving) {
            onDismiss()
        }
    }

    LaunchedEffect(editor.serverId) {
        requestFocusWithRetry(localFocus)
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
                    .width(520.dp)
                    .testTag(TV_SERVER_ENDPOINTS_OVERLAY_TEST_TAG)
                    .clip(SERVER_ENDPOINTS_DIALOG_SHAPE)
                    .background(colors.railSurface.copy(alpha = 0.96f))
                    .border(1.dp, colors.subtleBorder.copy(alpha = 0.7f), SERVER_ENDPOINTS_DIALOG_SHAPE)
                    .focusGroup()
                    .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.settings_server_urls_dialog_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = editor.serverName,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            OutlinedTextField(
                value = localUrl,
                onValueChange = { localUrl = it },
                label = { M3Text(stringResource(R.string.settings_server_local_url_label)) },
                placeholder = { M3Text(stringResource(R.string.settings_server_local_url_placeholder)) },
                singleLine = true,
                enabled = !editor.isSaving,
                keyboardOptions = URL_KEYBOARD_OPTIONS_NEXT,
                keyboardActions = KeyboardActions(onNext = { remoteFocus.requestFocusSafely() }),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag(SERVER_LOCAL_URL_FIELD_TEST_TAG)
                        .focusRequester(localFocus)
                        .focusProperties {
                            up = FocusRequester.Cancel
                            left = FocusRequester.Cancel
                            right = FocusRequester.Cancel
                            down = remoteFocus
                        }.onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type == KeyEventType.KeyDown) {
                                when (keyEvent.nativeKeyEvent.keyCode) {
                                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                                        remoteFocus.requestFocusSafely()
                                        true
                                    }

                                    AndroidKeyEvent.KEYCODE_DPAD_UP -> true

                                    else -> false
                                }
                            } else {
                                false
                            }
                        },
            )

            OutlinedTextField(
                value = remoteUrl,
                onValueChange = { remoteUrl = it },
                label = { M3Text(stringResource(R.string.settings_server_remote_url_label)) },
                placeholder = { M3Text(stringResource(R.string.settings_server_remote_url_placeholder)) },
                singleLine = true,
                enabled = !editor.isSaving,
                keyboardOptions = URL_KEYBOARD_OPTIONS_DONE,
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag(SERVER_REMOTE_URL_FIELD_TEST_TAG)
                        .focusRequester(remoteFocus)
                        .focusProperties {
                            up = localFocus
                            left = FocusRequester.Cancel
                            right = FocusRequester.Cancel
                            down = verifyFocus
                        }.onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type == KeyEventType.KeyDown) {
                                when (keyEvent.nativeKeyEvent.keyCode) {
                                    AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                                        localFocus.requestFocusSafely()
                                        true
                                    }

                                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                                        verifyFocus.requestFocusSafely()
                                        true
                                    }

                                    else -> false
                                }
                            } else {
                                false
                            }
                        },
            )

            TvSettingsToggleRow(
                title = stringResource(R.string.settings_server_urls_verify_label),
                subtitle = stringResource(R.string.settings_server_urls_verify_desc),
                checked = verifyConnectivity,
                onCheckedChange = { verifyConnectivity = it },
                enabled = !editor.isSaving,
                modifier =
                    Modifier
                        .focusRequester(verifyFocus)
                        .focusProperties {
                            up = if (editor.isSaving) FocusRequester.Cancel else remoteFocus
                            left = FocusRequester.Cancel
                            right = FocusRequester.Cancel
                            down = saveFocus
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
            ) {
                TvActionButton(
                    label = stringResource(R.string.action_cancel),
                    onClick = {
                        if (!editor.isSaving) {
                            onDismiss()
                        }
                    },
                    primary = false,
                    contentAlpha = savingAlpha,
                    modifier =
                        Modifier
                            .focusRequester(cancelFocus)
                            .focusProperties {
                                up = verifyFocus
                                left = FocusRequester.Cancel
                                right = saveFocus
                                down = FocusRequester.Cancel
                            },
                )
                TvActionButton(
                    label =
                        stringResource(
                            if (editor.isSaving) R.string.settings_server_urls_saving else R.string.action_save,
                        ),
                    onClick = submit,
                    primary = true,
                    contentAlpha = savingAlpha,
                    modifier =
                        Modifier
                            .focusRequester(saveFocus)
                            .focusProperties {
                                up = verifyFocus
                                left = cancelFocus
                                right = FocusRequester.Cancel
                                down = FocusRequester.Cancel
                            },
                )
            }
        }
    }
}

@Stable
private class HomeLayoutRowFocus {
    val toggle: FocusRequester = FocusRequester()
    val moveUp: FocusRequester = FocusRequester()
    val moveDown: FocusRequester = FocusRequester()
}

private data class PendingHomeLayoutReorderFocus(
    val sectionKey: String,
    val isMoveUp: Boolean,
)

@Composable
internal fun TvHomeLayoutOverlay(
    homeLayout: HomeLayoutPreferences,
    libraries: List<LibrarySummary>,
    onSave: (HomeLayoutPreferences) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ButterfinTheme.colors
    val confirmKeyGuard = remember { ConfirmKeyGuard() }
    val sections =
        remember(homeLayout, libraries) {
            reconcileHomeLayoutSections(homeLayout, libraries)
        }
    val isDefault =
        remember(homeLayout, libraries) {
            isDefaultHomeLayout(homeLayout, libraries)
        }
    val libraryNamesById =
        remember(libraries) {
            libraries.associate { it.id.trim() to it.name }
        }
    val rowFocusByKey = remember { mutableMapOf<String, HomeLayoutRowFocus>() }
    val resetFocus = remember { FocusRequester() }
    val doneFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    var pendingReorderFocus by remember { mutableStateOf<PendingHomeLayoutReorderFocus?>(null) }

    val focusedRowBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = HOME_LAYOUT_ROW_SHAPE)
        }
    val toggleShape = ClickableSurfaceDefaults.shape(shape = HOME_LAYOUT_ROW_SHAPE)
    val toggleColors =
        ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = colors.cardPlaceholder,
            focusedContentColor = Color.White,
        )
    val toggleScale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f)
    val toggleBorder = ClickableSurfaceDefaults.border(focusedBorder = focusedRowBorder)
    val toggleGlow = ClickableSurfaceDefaults.glow()

    val focusedIconBorder =
        remember(colors.accent) {
            Border(BorderStroke(2.dp, colors.accent), shape = HOME_LAYOUT_ICON_BUTTON_SHAPE)
        }
    val restingIconBorder =
        remember(colors.subtleBorder) {
            Border(BorderStroke(1.dp, colors.subtleBorder.copy(alpha = 0.55f)), shape = HOME_LAYOUT_ICON_BUTTON_SHAPE)
        }
    val iconShape = ClickableSurfaceDefaults.shape(shape = HOME_LAYOUT_ICON_BUTTON_SHAPE)
    val iconColors =
        ClickableSurfaceDefaults.colors(
            containerColor = colors.cardPlaceholder.copy(alpha = 0.45f),
            contentColor = Color.White,
            focusedContainerColor = colors.accent.copy(alpha = 0.28f),
            focusedContentColor = Color.White,
        )
    val iconScale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f)
    val iconBorder =
        ClickableSurfaceDefaults.border(
            border = restingIconBorder,
            focusedBorder = focusedIconBorder,
        )
    val iconGlow = ClickableSurfaceDefaults.glow()
    val switchColors =
        SwitchDefaults.colors(
            checkedThumbColor = colors.onAccent,
            checkedTrackColor = colors.accent,
            checkedBorderColor = colors.accent,
            uncheckedThumbColor = colors.mutedText,
            uncheckedTrackColor = colors.background,
            uncheckedBorderColor = colors.subtleBorder,
        )

    BackHandler(onBack = onDismiss)

    LaunchedEffect(Unit) {
        val firstKey = sections.firstOrNull()?.let { homeSectionKey(it.id) }
        val initialTarget =
            if (firstKey != null) {
                rowFocusByKey.getOrPut(firstKey) { HomeLayoutRowFocus() }.toggle
            } else {
                doneFocus
            }
        requestFocusWithRetry(initialTarget)
    }

    LaunchedEffect(sections, pendingReorderFocus) {
        val pending = pendingReorderFocus ?: return@LaunchedEffect
        val targetIndex = sections.indexOfFirst { homeSectionKey(it.id) == pending.sectionKey }
        if (targetIndex >= 0) {
            withFrameNanos {}
            val layoutInfo = listState.layoutInfo
            val visibleStart = layoutInfo.viewportStartOffset + layoutInfo.beforeContentPadding
            val visibleEnd = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
            val itemInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIndex }
            val isFullyVisible =
                itemInfo != null &&
                    itemInfo.offset >= visibleStart &&
                    itemInfo.offset + itemInfo.size <= visibleEnd
            if (!isFullyVisible) {
                listState.scrollToItem(targetIndex)
            }
            val rowFocus = rowFocusByKey.getOrPut(pending.sectionKey) { HomeLayoutRowFocus() }
            requestFocusWithRetry(if (pending.isMoveUp) rowFocus.moveUp else rowFocus.moveDown)
        }
        if (pendingReorderFocus == pending) {
            pendingReorderFocus = null
        }
    }

    val resetAlpha = if (isDefault) 0.45f else 1f

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.60f))
                .onPreviewKeyEvent(confirmKeyGuard::handle)
                .padding(horizontal = 48.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .width(580.dp)
                    .heightIn(max = 480.dp)
                    .testTag(TV_HOME_LAYOUT_OVERLAY_TEST_TAG)
                    .clip(HOME_LAYOUT_DIALOG_SHAPE)
                    .background(colors.railSurface.copy(alpha = 0.96f))
                    .border(1.dp, colors.subtleBorder.copy(alpha = 0.7f), HOME_LAYOUT_DIALOG_SHAPE)
                    .focusGroup()
                    .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.settings_home_layout_label),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.settings_home_layout_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            ProvideTvPivotScroll(parentFraction = 0.35f) {
                LazyColumn(
                    state = listState,
                    modifier =
                        Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth()
                            .focusGroup(),
                    contentPadding = PaddingValues(vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(
                        items = sections,
                        key = { _, section -> homeSectionKey(section.id) },
                        contentType = { _, _ -> "home-layout-row" },
                    ) { index, section ->
                        val sectionKey = homeSectionKey(section.id)
                        val rowFocus =
                            remember(sectionKey) {
                                rowFocusByKey.getOrPut(sectionKey) { HomeLayoutRowFocus() }
                            }
                        val title = homeSectionTitle(section.id, libraryNamesById)
                        val isFirst = index == 0
                        val isLast = index == sections.lastIndex
                        val canMoveUp = index > 0
                        val canMoveDown = index < sections.lastIndex
                        val moveUpDescription = stringResource(R.string.settings_home_layout_move_up, title)
                        val moveDownDescription = stringResource(R.string.settings_home_layout_move_down, title)
                        val upAlpha = if (canMoveUp) 1f else 0.35f
                        val downAlpha = if (canMoveDown) 1f else 0.35f

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                onClick = {
                                    val updated =
                                        sections.mapIndexed { idx, item ->
                                            if (idx == index) item.copy(visible = !item.visible) else item
                                        }
                                    onSave(HomeLayoutPreferences(sections = updated))
                                },
                                shape = toggleShape,
                                colors = toggleColors,
                                scale = toggleScale,
                                border = toggleBorder,
                                glow = toggleGlow,
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .focusRequester(rowFocus.toggle)
                                        .focusProperties {
                                            left = FocusRequester.Cancel
                                            right = rowFocus.moveUp
                                            if (isFirst) up = FocusRequester.Cancel
                                            if (isLast) down = resetFocus
                                        }.semantics {
                                            role = Role.Switch
                                            toggleableState = ToggleableState(section.visible)
                                        },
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
                                        text = title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (section.visible) Color.White else colors.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier =
                                            Modifier
                                                .weight(1f)
                                                .padding(end = 12.dp),
                                    )
                                    Switch(
                                        checked = section.visible,
                                        onCheckedChange = null,
                                        colors = switchColors,
                                    )
                                }
                            }

                            Surface(
                                onClick = {
                                    if (canMoveUp) {
                                        pendingReorderFocus =
                                            PendingHomeLayoutReorderFocus(
                                                sectionKey = sectionKey,
                                                isMoveUp = true,
                                            )
                                        onSave(
                                            HomeLayoutPreferences(
                                                sections = moveHomeSection(sections, index, index - 1),
                                            ),
                                        )
                                    }
                                },
                                shape = iconShape,
                                colors = iconColors,
                                scale = iconScale,
                                border = iconBorder,
                                glow = iconGlow,
                                modifier =
                                    Modifier
                                        .size(36.dp)
                                        .focusRequester(rowFocus.moveUp)
                                        .focusProperties {
                                            left = rowFocus.toggle
                                            right = rowFocus.moveDown
                                            if (isFirst) up = FocusRequester.Cancel
                                            if (isLast) down = doneFocus
                                        }.semantics {
                                            contentDescription = moveUpDescription
                                        },
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .fillMaxSize()
                                            .graphicsLayer { alpha = upAlpha },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = ButterfinIcons.ChevronUp,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }

                            Surface(
                                onClick = {
                                    if (canMoveDown) {
                                        pendingReorderFocus =
                                            PendingHomeLayoutReorderFocus(
                                                sectionKey = sectionKey,
                                                isMoveUp = false,
                                            )
                                        onSave(
                                            HomeLayoutPreferences(
                                                sections = moveHomeSection(sections, index, index + 1),
                                            ),
                                        )
                                    }
                                },
                                shape = iconShape,
                                colors = iconColors,
                                scale = iconScale,
                                border = iconBorder,
                                glow = iconGlow,
                                modifier =
                                    Modifier
                                        .size(36.dp)
                                        .focusRequester(rowFocus.moveDown)
                                        .focusProperties {
                                            left = rowFocus.moveUp
                                            right = FocusRequester.Cancel
                                            if (isFirst) up = FocusRequester.Cancel
                                            if (isLast) down = doneFocus
                                        }.semantics {
                                            contentDescription = moveDownDescription
                                        },
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .fillMaxSize()
                                            .graphicsLayer { alpha = downAlpha },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = ButterfinIcons.ChevronDown,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvActionButton(
                    label = stringResource(R.string.settings_home_layout_reset),
                    onClick = {
                        if (!isDefault) {
                            onReset()
                        }
                    },
                    primary = false,
                    contentAlpha = resetAlpha,
                    modifier =
                        Modifier
                            .focusRequester(resetFocus)
                            .focusProperties {
                                left = FocusRequester.Cancel
                                right = doneFocus
                                down = FocusRequester.Cancel
                            },
                )
                TvActionButton(
                    label = stringResource(R.string.action_done),
                    onClick = onDismiss,
                    primary = true,
                    modifier =
                        Modifier
                            .focusRequester(doneFocus)
                            .focusProperties {
                                left = resetFocus
                                right = FocusRequester.Cancel
                                down = FocusRequester.Cancel
                            },
                )
            }
        }
    }
}
