package dev.butterfin.app.state

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Display
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities
import dev.butterfin.app.ButterfinRuntime
import dev.butterfin.app.CrashLog
import dev.butterfin.app.R
import dev.butterfin.app.downloads.DownloadsState
import dev.butterfin.app.remote.RemotePlaybackBridge
import dev.butterfin.app.remote.RemotePlaybackCommands
import dev.butterfin.app.remote.RemotePlaybackServiceController
import dev.butterfin.app.remote.resolveRemotePlaybackSnapshot
import dev.butterfin.app.ui.player.hasLocalAudioDecoder
import dev.butterfin.app.ui.player.isOffline
import dev.butterfin.app.ui.player.queryLocalDecoderMimeTypes
import dev.butterfin.app.ui.shared.AUDIO_OFFSET_MAX_MS
import dev.butterfin.app.ui.shared.AUDIO_OFFSET_MIN_MS
import dev.butterfin.app.ui.shared.AppAboutInfo
import dev.butterfin.app.ui.shared.AppLocaleManager
import dev.butterfin.app.ui.shared.currentAppAboutInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import uniffi.butterfin_core.AccentPalette
import uniffi.butterfin_core.AppSettings
import uniffi.butterfin_core.AudioCodec
import uniffi.butterfin_core.AudioCodecPreference
import uniffi.butterfin_core.AudioNormalizationMode
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.ButterfinClient
import uniffi.butterfin_core.ButterfinException
import uniffi.butterfin_core.CardBadge
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.DateFormatPreference
import uniffi.butterfin_core.DisplayProfile
import uniffi.butterfin_core.DownloadQuality
import uniffi.butterfin_core.DownloadStatus
import uniffi.butterfin_core.DownloadTarget
import uniffi.butterfin_core.EnqueueDownloadRequest
import uniffi.butterfin_core.EpisodeItem
import uniffi.butterfin_core.HdrCapabilities
import uniffi.butterfin_core.HomeFeed
import uniffi.butterfin_core.HomeLayoutPreferences
import uniffi.butterfin_core.HomeSectionId
import uniffi.butterfin_core.IdleBackdropItem
import uniffi.butterfin_core.IdleTimeoutOption
import uniffi.butterfin_core.InternalException
import uniffi.butterfin_core.ItemDetail
import uniffi.butterfin_core.ItemSubtitle
import uniffi.butterfin_core.LanguageOption
import uniffi.butterfin_core.LanguagePreferences
import uniffi.butterfin_core.LibraryFilters
import uniffi.butterfin_core.LibraryKind
import uniffi.butterfin_core.LibraryPageRequest
import uniffi.butterfin_core.LibrarySortBy
import uniffi.butterfin_core.LibraryViewPreferences
import uniffi.butterfin_core.MatchFrameRateMode
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaRail
import uniffi.butterfin_core.PlaybackEvent
import uniffi.butterfin_core.PlaybackOptions
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.PlaybackPreference
import uniffi.butterfin_core.PublicUser
import uniffi.butterfin_core.QuickConnectAuthorizeOutcome
import uniffi.butterfin_core.QuickConnectSession
import uniffi.butterfin_core.QuickConnectStatus
import uniffi.butterfin_core.RailKind
import uniffi.butterfin_core.SavedServer
import uniffi.butterfin_core.SearchScope
import uniffi.butterfin_core.SegmentSkipPreferences
import uniffi.butterfin_core.SeriesSubtitlePreference
import uniffi.butterfin_core.SeriesTrackPreference
import uniffi.butterfin_core.ServerPushEvent
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.SortOrder
import uniffi.butterfin_core.StartupBehavior
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.SubtitleStyle
import uniffi.butterfin_core.TimeFormatPreference
import uniffi.butterfin_core.VideoCodec
import uniffi.butterfin_core.VideoCodecPreference
import uniffi.butterfin_core.WatchStatusFilter
import uniffi.butterfin_core.bitratePresets
import uniffi.butterfin_core.coreVersion
import uniffi.butterfin_core.idleTimeoutPresets
import uniffi.butterfin_core.seekIntervalPresets
import java.io.IOException
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.SocketException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.cert.CertificateEncodingException
import java.security.cert.X509Certificate
import java.util.Locale

private const val TAG = "ButterfinViewModel"
private const val ANDROID_CA_STORE = "AndroidCAStore"
private const val REMOTE_PREFS_NAME = "butterfin_remote_prefs"
private const val KEY_NOTIFICATION_PERMISSION_PROMPTED = "notification_permission_prompted"
private const val LIBRARY_PAGE_SIZE: UInt = 120u
private const val GENRE_ITEMS_LIMIT: UInt = 120u
private const val SEARCH_LIMIT: UInt = 40u
private const val IDLE_BACKDROPS_LIMIT: UInt = 30u
private const val SEARCH_DEBOUNCE_MS: Long = 300L
private const val AUDIO_OFFSET_PERSIST_DEBOUNCE_MS: Long = 250L
private const val QUICK_CONNECT_POLL_INTERVAL_MS: Long = 2_500L
private const val QUICK_CONNECT_MAX_CONSECUTIVE_ERRORS: Int = 12
internal const val QUICK_CONNECT_MAX_POLL_ATTEMPTS: Int = 240
internal const val QUICK_CONNECT_MAX_DURATION_MS: Long = 10L * 60_000L
private const val LIBRARY_SCAN_POLL_INTERVAL_MS: Long = 2_000L
private const val LIBRARY_SCAN_SETTLE_DELAY_MS: Long = 1_500L
private const val LIBRARY_SCAN_MAX_POLL_ATTEMPTS: Int = 150
private const val LIBRARY_SCAN_MAX_CONSECUTIVE_ERRORS: Int = 3

private data class PresetOptions(
    val bitrateOptions: List<BitrateOption>,
    val seekIntervalOptions: List<UInt>,
    val idleTimeoutOptions: List<IdleTimeoutOption>,
)

private data class SettingsLocalMetadata(
    val presets: PresetOptions?,
    val hdr: HdrCapabilities?,
    val coreVersion: String?,
    val crashLog: String?,
)

private data class QuickConnectPollBudget(
    val serverUrl: String,
    val secret: String,
    val startedAtMs: Long,
    var attempts: Int = 0,
    val hadClient: Boolean,
    val initialSettings: AppSettings,
)

private data class BootstrapSnapshot(
    val hdr: HdrCapabilities? = null,
    val client: ButterfinClient? = null,
    val clientError: Throwable? = null,
    val settings: AppSettings = DEFAULT_APP_SETTINGS,
    val coldStartState: AppUiState? = null,
    val activeSession: SessionSummary? = null,
    val savedServers: List<SavedServer> = emptyList(),
    val cachedHome: HomeFeed? = null,
    val cacheError: String? = null,
    val libraryPrefs: Map<String, LibraryViewPreferences> = emptyMap(),
    val homeLayout: HomeLayoutPreferences = DEFAULT_HOME_LAYOUT_PREFERENCES,
    val accountsError: Throwable? = null,
)

private data class ReadySessionCacheSnapshot(
    val cachedHome: HomeFeed?,
    val cacheError: String?,
    val libraryPrefs: Map<String, LibraryViewPreferences>,
    val homeLayout: HomeLayoutPreferences,
    val savedServers: List<SavedServer>,
)

private data class LastReportedPlayback(
    val playSessionId: String,
    val positionMs: Long,
    val audioStreamIndex: UInt?,
    val subtitleSelection: SubtitleSelection,
)

private enum class LoadSlot {
    PROFILE_ACTION,
    DISCOVER_SERVERS,
    CONNECT_SERVER,
    QUICK_CONNECT,
    SIGN_IN,
    HOME,
    FAVORITES,
    LIBRARY,
    LIBRARY_MORE,
    LIBRARY_FILTERS,
    COLLECTION,
    GENRE,
    SERIES,
    SEASON,
    DETAIL,
    SEARCH,
    PLAYBACK,
    PLAYBACK_REPORT,
    REMOTE_SUBTITLES,
    LANGUAGE_SETTINGS,
    LIBRARY_SCAN_CHECK,
    LIBRARY_SCAN,
    SERVER_INFO,
    ACCOUNT_PIN,
    SERVER_ENDPOINTS,
    RECHECK_ENDPOINT,
    QUICK_CONNECT_AUTHORIZE,
    DOWNLOAD_PREPARE,
    DOWNLOAD_ACTION,
    ;

    fun isReadyFetchSlot(): Boolean =
        when (this) {
            HOME,
            FAVORITES,
            LIBRARY,
            LIBRARY_MORE,
            LIBRARY_FILTERS,
            COLLECTION,
            GENRE,
            SERIES,
            SEASON,
            DETAIL,
            SEARCH,
            PLAYBACK,
            REMOTE_SUBTITLES,
            LANGUAGE_SETTINGS,
            LIBRARY_SCAN_CHECK,
            LIBRARY_SCAN,
            SERVER_INFO,
            ACCOUNT_PIN,
            SERVER_ENDPOINTS,
            RECHECK_ENDPOINT,
            QUICK_CONNECT_AUTHORIZE,
            DOWNLOAD_PREPARE,
            DOWNLOAD_ACTION,
            -> true

            PROFILE_ACTION,
            DISCOVER_SERVERS,
            CONNECT_SERVER,
            QUICK_CONNECT,
            SIGN_IN,
            PLAYBACK_REPORT,
            -> false
        }
}

private enum class SignInOrigin {
    ColdStart,
    ProfilePicker,
    Ready,
}

class ButterfinViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val runtime = ButterfinRuntime.from(application)
    private var client: ButterfinClient? = null
    private var remoteGateway: RemoteControlGateway? = null
    private var presetOptions: PresetOptions? = null
    private var cachedHdrCapabilities: HdrCapabilities? = null
    private var baseAboutInfo: AppAboutInfo? = null
    private var cachedCrashLog: String? = null
    private var crashLogLoaded = false
    private var bootstrapped = false
    private var isTvProfile = false
    private var isAppForegrounded = true
    private var activeQuickConnectPoll: QuickConnectPollBudget? = null
    private var suspendedReadyState: ReadyState? = null
    private var refreshHomeOnResume = false
    private var signInOrigin = SignInOrigin.ColdStart
    private val jobs = mutableMapOf<LoadSlot, Job>()
    private var sessionGeneration = 0L
    private var isSigningOut = false
    private val settingsMutex = Mutex()
    private var pendingSettingUpdates = 0
    private var audioOffsetPersistJob: Job? = null
    private var pendingAudioOffsetMs: Int? = null
    private val languagePrefsMutex = Mutex()
    private val languagePrefsJobs = mutableListOf<Job>()
    private var pendingLanguageUpdates = 0
    private var confirmedLanguagePrefs: LanguagePreferences? = null
    private val libraryPrefsMutex = Mutex()
    private val libraryPrefsJobs = mutableMapOf<String, Job>()
    private val seriesTrackPrefsMutex = Mutex()
    private val seriesTrackPrefsJobs = mutableListOf<Job>()
    private val pendingSeriesTrackUpdates = mutableMapOf<String, Int>()
    private val confirmedSeriesTrackPrefs = mutableMapOf<String, SeriesTrackPreference?>()
    private val homeLayoutMutex = Mutex()
    private var homeLayoutJob: Job? = null
    private var confirmedHomeLayout: HomeLayoutPreferences? = null
    private val playbackReportMutex = Mutex()
    private val closedPlaySessions = LinkedHashSet<String>()
    private var lastReportedPlayback: LastReportedPlayback? = null
    private val pendingPlayedUpdates = mutableSetOf<String>()
    private val pendingFavoriteUpdates = mutableSetOf<String>()
    private val pendingResumeClears = mutableSetOf<String>()
    private var localNetworkPermissionStatus = LocalNetworkPermissionStatus.Granted
    private var autoPromptedLocalNetwork = false
    private var pendingLocalConnectUrl: String? = null
    private var pendingOpenDownloads = false
    private var notificationPermissionPromptedChecked = false
    private var lastAppliedCompletedKey: List<Pair<String, ULong>>? = null
    private var pendingCompletedHomeRefresh = false
    private var suppressCompletedRefreshCount = 0

    private val _localNetworkPermissionRequests = Channel<Boolean>(Channel.CONFLATED)
    val localNetworkPermissionRequests: Flow<Boolean> = _localNetworkPermissionRequests.receiveAsFlow()

    private val _notificationPermissionRequests = Channel<Unit>(Channel.CONFLATED)
    val notificationPermissionRequests: Flow<Unit> = _notificationPermissionRequests.receiveAsFlow()

    private val _state = MutableStateFlow<AppUiState>(AppUiState.Booting())
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    private val remotePlaybackServiceController = RemotePlaybackServiceController(application)
    private var remotePlaybackBridgeJob: Job? = null

    private val remoteCoordinator =
        RemoteControlCoordinator(
            scope = viewModelScope,
            gateway = ::currentRemoteGateway,
            isTv = { isTvProfile },
            currentGeneration = { sessionGeneration },
            onLaunchLocalPlayback = ::launchRemoteLocalPlayback,
            onSessionAuthError = ::handleSessionAuthError,
            onCommandFailed = RemotePlaybackBridge::reconcilePlayerState,
        )
    private val remotePlaybackCommands =
        object : RemotePlaybackCommands {
            override fun onPlay() = remoteCoordinator.sendPlay()

            override fun onPause(anchorPositionMs: Long) = remoteCoordinator.sendPause(anchorPositionMs)

            override fun onSeekTo(positionMs: Long) = remoteCoordinator.sendSeekTo(positionMs)

            override fun onNextTrack() = remoteCoordinator.sendNextTrack()

            override fun onPreviousTrack() = remoteCoordinator.sendPreviousTrack()

            override fun onStop() = remoteCoordinator.sendStop()
        }
    val remoteControl: StateFlow<RemoteControlState> = remoteCoordinator.remoteControl
    val remotePlaystateEvents: SharedFlow<RemotePlaystateAction> = remoteCoordinator.remotePlaystateEvents
    val downloads: StateFlow<DownloadsState> = runtime.downloadCoordinator.state

    fun dispatch(event: AppEvent) {
        when (event) {
            AppEvent.OpenProfilePicker -> {
                openProfilePicker()
            }

            AppEvent.CancelProfilePicker -> {
                cancelProfilePicker()
            }

            is AppEvent.SelectProfile -> {
                selectProfile(event.accountId)
            }

            is AppEvent.SubmitProfilePin -> {
                submitProfilePin(event.accountId, event.pin)
            }

            AppEvent.DismissProfilePin -> {
                dismissProfilePin()
            }

            is AppEvent.RecoverForgottenPin -> {
                recoverForgottenPin(event.accountId)
            }

            is AppEvent.RemoveProfile -> {
                removeProfile(event.accountId)
            }

            is AppEvent.StartAccountPinFlow -> {
                startAccountPinFlow(event.flow)
            }

            is AppEvent.SubmitAccountPin -> {
                submitAccountPin(event.pin)
            }

            AppEvent.DismissAccountPinFlow -> {
                dismissAccountPinFlow()
            }

            is AppEvent.EditServerEndpoints -> {
                openServerEndpointsEditor(event.serverId)
            }

            AppEvent.DismissServerEndpointsEditor -> {
                dismissServerEndpointsEditor()
            }

            is AppEvent.SaveServerEndpoints -> {
                saveServerEndpoints(
                    localUrl = event.localUrl,
                    remoteUrl = event.remoteUrl,
                    verifyConnectivity = event.verifyConnectivity,
                )
            }

            AppEvent.RecheckServerEndpoint -> {
                recheckServerEndpoint()
            }

            is AppEvent.RemoveServer -> {
                removeServer(event.serverId)
            }

            AppEvent.RequestLocalNetworkPermission -> {
                requestLocalNetworkPermission()
            }

            AppEvent.OpenAddAccount -> {
                openAddAccount(prefillServerUrl = true)
            }

            AppEvent.OpenAddServer -> {
                openAddAccount(prefillServerUrl = false)
            }

            AppEvent.CancelAddAccount -> {
                cancelAddAccount()
            }

            AppEvent.DiscoverServers -> {
                discoverServers(userInitiated = true)
            }

            is AppEvent.ConnectServer -> {
                connectServer(event.serverUrl)
            }

            AppEvent.SignInBack -> {
                handleSignInBack()
            }

            AppEvent.SignInChangeServer -> {
                changeServer()
            }

            is AppEvent.SignInSelectUser -> {
                selectPublicUser(event.user)
            }

            AppEvent.SignInUsePassword -> {
                usePasswordSignIn()
            }

            AppEvent.SignInBackToPicker -> {
                backToPicker()
            }

            AppEvent.StartQuickConnect -> {
                startQuickConnect()
            }

            AppEvent.CancelQuickConnect -> {
                cancelQuickConnect()
            }

            is AppEvent.AuthorizeQuickConnect -> {
                authorizeQuickConnect(event.code)
            }

            AppEvent.ResetQuickConnectAuthorize -> {
                resetQuickConnectAuthorize()
            }

            is AppEvent.SignIn -> {
                signIn(event.serverUrl, event.username, event.password)
            }

            AppEvent.SignOut -> {
                signOut()
            }

            is AppEvent.SetAccent -> {
                setAccent(event.accent)
            }

            is AppEvent.SetMaxBitrate -> {
                setMaxBitrate(event.maxBitrateBps)
            }

            is AppEvent.SetSeekBackSeconds -> {
                setSeekBackSeconds(event.seconds)
            }

            is AppEvent.SetSeekForwardSeconds -> {
                setSeekForwardSeconds(event.seconds)
            }

            is AppEvent.SetSubtitleStyle -> {
                setSubtitleStyle(event.style)
            }

            is AppEvent.SetSegmentSkipPreferences -> {
                setSegmentSkipPreferences(event.preferences)
            }

            AppEvent.LoadLanguageSettings -> {
                loadLanguageSettings(force = true)
            }

            is AppEvent.UpdateLanguagePreferences -> {
                updateLanguagePreferences(event.preferences)
            }

            is AppEvent.TriggerLibraryScan -> {
                triggerLibraryScan(event.libraryId)
            }

            AppEvent.ClearCrashLog -> {
                clearCrashLog()
            }

            is AppEvent.SetAutoPlayNextEpisode -> {
                setAutoPlayNextEpisode(event.enabled)
            }

            is AppEvent.SetIdleTimeoutMinutes -> {
                setIdleTimeoutMinutes(event.minutes)
            }

            is AppEvent.SetStartupBehavior -> {
                setStartupBehavior(event.behavior)
            }

            is AppEvent.SetMatchFrameRateMode -> {
                setMatchFrameRateMode(event.mode)
            }

            is AppEvent.SetAudioOffsetMs -> {
                setAudioOffsetMs(event.offsetMs)
            }

            is AppEvent.SetAudioNormalizationMode -> {
                setAudioNormalizationMode(event.mode)
            }

            is AppEvent.SetTimeFormat -> {
                setTimeFormat(event.format)
            }

            is AppEvent.SetDateFormat -> {
                setDateFormat(event.format)
            }

            is AppEvent.SaveHomeLayout -> {
                saveHomeLayout(event.preferences)
            }

            AppEvent.ResetHomeLayout -> {
                resetHomeLayout()
            }

            is AppEvent.SelectNav -> {
                selectNav(event.nav)
            }

            AppEvent.NavigateBack -> {
                navigateBack()
            }

            AppEvent.RefreshHome -> {
                refreshHome()
            }

            is AppEvent.FavoritesSelectSection -> {
                selectFavoritesSection(event.section)
            }

            is AppEvent.FavoritesSetUnwatchedOnly -> {
                setFavoritesUnwatchedOnly(event.unwatchedOnly)
            }

            AppEvent.RefreshFavorites -> {
                refreshFavorites()
            }

            is AppEvent.CardClick -> {
                handleCardClick(event.card)
            }

            is AppEvent.CardLongPress -> {
                openCardContextMenu(event.card, event.anchorBounds)
            }

            is AppEvent.EpisodeLongPress -> {
                openEpisodeContextMenu(
                    event.seriesId,
                    event.episode,
                    event.anchorBounds,
                )
            }

            AppEvent.DismissContextMenu -> {
                dismissContextMenu()
            }

            is AppEvent.LibraryUpdateQuery -> {
                updateLibraryQuery(event.sortBy, event.sortOrder, event.filters)
            }

            AppEvent.LibraryResetFilters -> {
                resetLibraryFilters()
            }

            AppEvent.LibraryLoadFilterOptions -> {
                loadLibraryFilterOptions()
            }

            is AppEvent.LibraryJumpLetter -> {
                jumpLibraryLetter(event.letter)
            }

            AppEvent.LibraryLoadMore -> {
                loadMoreLibraryItems()
            }

            AppEvent.RefreshLibrary -> {
                refreshLibrary()
            }

            is AppEvent.SelectSeason -> {
                selectSeason(event.seriesId, event.seasonId)
            }

            is AppEvent.SaveSeriesTrackPreference -> {
                saveSeriesTrackPreference(
                    seriesId = event.seriesId,
                    audioLanguage = event.audioLanguage,
                    subtitle = event.subtitle,
                )
            }

            is AppEvent.ClearSeriesTrackPreference -> {
                clearSeriesTrackPreference(event.seriesId)
            }

            is AppEvent.PlayItem -> {
                playItem(event.itemId, event.resume, event.mediaSourceId, event.preference)
            }

            is AppEvent.OpenSeries -> {
                openSeries(event.seriesId, event.titleHint)
            }

            is AppEvent.OpenDetail -> {
                openDetail(event.itemId, event.titleHint)
            }

            is AppEvent.OpenCollection -> {
                openCollection(event.collectionId, event.titleHint)
            }

            is AppEvent.OpenGenre -> {
                openGenre(event.genre)
            }

            is AppEvent.TogglePlayed -> {
                togglePlayed(event.itemId, event.played)
            }

            is AppEvent.ToggleFavorite -> {
                toggleFavorite(event.itemId, event.favorite)
            }

            is AppEvent.RemoveFromContinueWatching -> {
                removeFromContinueWatching(event.itemId)
            }

            is AppEvent.OpenSearch -> {
                openSearch(event.scope)
            }

            is AppEvent.SearchByPerson -> {
                searchByPerson(event.personId, event.personName)
            }

            is AppEvent.SearchScopeChange -> {
                setSearchScope(event.scope)
            }

            is AppEvent.SearchQueryChange -> {
                updateSearchQuery(event.query)
            }

            is AppEvent.SubmitSearch -> {
                runSearchNow(event.query)
            }

            is AppEvent.ReportPlayback -> {
                reportPlayback(
                    plan = event.plan,
                    positionMs = event.positionMs,
                    audioStreamIndex = event.audioStreamIndex,
                    subtitleSelection = event.subtitleSelection,
                    event = event.event,
                )
            }

            is AppEvent.ReloadPlayback -> {
                reloadPlayback(event)
            }

            is AppEvent.SwitchEpisode -> {
                switchEpisode(event)
            }

            is AppEvent.ClosePlayback -> {
                closePlayback(
                    plan = event.plan,
                    finalPositionMs = event.finalPositionMs,
                    audioStreamIndex = event.audioStreamIndex,
                    subtitleSelection = event.subtitleSelection,
                )
            }

            is AppEvent.OpenRemoteSubtitleSearch -> {
                openRemoteSubtitleSearch(
                    itemId = event.itemId,
                    itemTitle = event.itemTitle,
                    source = event.source,
                )
            }

            is AppEvent.SearchRemoteSubtitles -> {
                searchRemoteSubtitles(event.languageCode)
            }

            is AppEvent.DownloadRemoteSubtitle -> {
                downloadRemoteSubtitle(event)
            }

            AppEvent.DismissRemoteSubtitleSearch -> {
                dismissRemoteSubtitleSearch()
            }

            AppEvent.OpenRemoteDevicePicker -> remoteCoordinator.openDevicePicker()

            AppEvent.OpenRemoteControls -> remoteCoordinator.openControls()

            AppEvent.DismissRemoteSheet -> remoteCoordinator.dismissSheet()

            AppEvent.RefreshRemoteSessions -> remoteCoordinator.refreshSessions()

            is AppEvent.SelectRemoteDevice -> {
                if (!isTvProfile && event.deviceId != null) {
                    cancelSlot(LoadSlot.PLAYBACK)
                    updateReady { if (it.isOpeningPlayback) it.copy(isOpeningPlayback = false) else it }
                }
                remoteCoordinator.selectDevice(event.deviceId)
                if (!isTvProfile && event.deviceId != null && remoteControl.value.activeTarget != null) {
                    maybeRequestNotificationPermissionOnce()
                }
            }

            AppEvent.RemotePlayPause -> remoteCoordinator.sendPlayPause()

            is AppEvent.RemoteSeekBy -> remoteCoordinator.sendSeekBy(event.deltaMs)

            is AppEvent.RemoteSeekTo -> remoteCoordinator.sendSeekTo(event.positionMs)

            AppEvent.RemotePreviousTrack -> remoteCoordinator.sendPreviousTrack()

            AppEvent.RemoteNextTrack -> remoteCoordinator.sendNextTrack()

            AppEvent.RemoteStop -> remoteCoordinator.sendStop()

            is AppEvent.RemoteSelectAudioTrack -> remoteCoordinator.sendSelectAudioTrack(event.index)

            is AppEvent.RemoteSelectSubtitleTrack -> remoteCoordinator.sendSelectSubtitleTrack(event.selection)

            AppEvent.DismissRemoteControlError -> remoteCoordinator.clearError()

            AppEvent.OpenDownloads -> openDownloads()

            is AppEvent.ReorderDownloadQueue -> {
                runDownloadMutation { runtime.downloadCoordinator.reorderQueue(event.orderedDownloadIds) }
            }

            AppEvent.LibraryToggleDownloadedOnly -> toggleLibraryDownloadedOnly()

            is AppEvent.OpenDownloadSheet -> openDownloadSheet(event.target)

            AppEvent.DismissDownloadSheet -> dismissDownloadSheet()

            is AppEvent.ConfirmDownload -> confirmDownload(event.request)

            is AppEvent.SetDownloadPaused -> {
                runDownloadMutation {
                    runtime.downloadCoordinator.setPaused(event.downloadId, event.paused)
                }
            }

            is AppEvent.DeleteDownloads -> {
                runDownloadMutation {
                    runtime.downloadCoordinator.delete(event.scope)
                }
            }

            is AppEvent.SetDownloadQuality -> setDownloadQuality(event.quality)

            is AppEvent.SetDownloadWifiOnly -> setDownloadWifiOnly(event.enabled)

            is AppEvent.SetDeleteDownloadAfterWatching -> setDeleteDownloadAfterWatching(event.enabled)
        }
    }

    fun syncLocalNetworkPermission(granted: Boolean) {
        val previous = localNetworkPermissionStatus
        val next =
            when {
                granted -> LocalNetworkPermissionStatus.Granted
                previous == LocalNetworkPermissionStatus.Denied -> LocalNetworkPermissionStatus.Denied
                else -> LocalNetworkPermissionStatus.Required
            }
        localNetworkPermissionStatus = next
        if (next == LocalNetworkPermissionStatus.Granted) {
            autoPromptedLocalNetwork = false
            _localNetworkPermissionRequests.tryReceive()
        }
        applyLocalNetworkPermissionStatus(next)
        if (next == LocalNetworkPermissionStatus.Granted && previous != LocalNetworkPermissionStatus.Granted) {
            val pendingUrl = pendingLocalConnectUrl
            pendingLocalConnectUrl = null
            if (pendingUrl != null && _state.value is AppUiState.SignIn) {
                connectServer(pendingUrl)
            } else {
                val signIn = _state.value as? AppUiState.SignIn
                if (signIn != null && signIn.connection == null && !signIn.isDiscovering) {
                    discoverServers(userInitiated = false)
                }
            }
        }
    }

    fun onLocalNetworkPermissionResult(granted: Boolean) {
        val next =
            if (granted) {
                LocalNetworkPermissionStatus.Granted
            } else {
                LocalNetworkPermissionStatus.Denied
            }
        localNetworkPermissionStatus = next
        applyLocalNetworkPermissionStatus(next)
        val pendingUrl = pendingLocalConnectUrl
        pendingLocalConnectUrl = null
        if (granted) {
            if (pendingUrl != null && _state.value is AppUiState.SignIn) {
                connectServer(pendingUrl)
            } else {
                when (val current = _state.value) {
                    is AppUiState.SignIn -> {
                        if (current.connection == null && !current.isDiscovering) {
                            discoverServers(userInitiated = false)
                        }
                    }

                    is AppUiState.Ready -> {
                        if (current.ready.session.hasDualEndpoints()) {
                            recheckServerEndpoint()
                        }
                    }

                    is AppUiState.Booting,
                    is AppUiState.ProfilePicker,
                    -> Unit
                }
            }
        } else if (pendingUrl != null && _state.value is AppUiState.SignIn) {
            val localizedApp = AppLocaleManager.localizedContext(getApplication())
            updateSignIn {
                it.copy(
                    serverUrl = pendingUrl,
                    isConnecting = false,
                    error = localizedApp.getString(R.string.sign_in_local_network_permission_required),
                )
            }
        }
    }

    private fun requestLocalNetworkPermission() {
        if (localNetworkPermissionStatus == LocalNetworkPermissionStatus.Granted) {
            val signIn = _state.value as? AppUiState.SignIn
            if (signIn != null && signIn.connection == null && !signIn.isDiscovering) {
                discoverServers(userInitiated = true)
            }
            return
        }
        autoPromptedLocalNetwork = true
        _localNetworkPermissionRequests.trySend(
            localNetworkPermissionStatus == LocalNetworkPermissionStatus.Denied,
        )
    }

    private fun applyLocalNetworkPermissionStatus(status: LocalNetworkPermissionStatus) {
        when (val current = _state.value) {
            is AppUiState.SignIn -> {
                if (current.localNetworkPermission != status) {
                    _state.value = current.copy(localNetworkPermission = status)
                }
            }

            is AppUiState.Ready -> {
                if (current.ready.localNetworkPermission != status) {
                    _state.value = AppUiState.Ready(current.ready.copy(localNetworkPermission = status))
                }
            }

            is AppUiState.Booting,
            is AppUiState.ProfilePicker,
            -> Unit
        }
        suspendedReadyState = suspendedReadyState?.copy(localNetworkPermission = status)
    }

    fun onNotificationPermissionGranted() {
        if (isTvProfile) return
        RemotePlaybackBridge.requestNotificationRefresh()
    }

    private fun maybeRequestNotificationPermissionOnce() {
        if (
            isTvProfile ||
            notificationPermissionPromptedChecked ||
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
        ) {
            return
        }
        val app = getApplication<Application>()
        val alreadyGranted =
            ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        if (alreadyGranted) {
            notificationPermissionPromptedChecked = true
            return
        }
        notificationPermissionPromptedChecked = true
        viewModelScope.launch {
            val shouldPrompt =
                withContext(Dispatchers.IO) {
                    val prefs = app.getSharedPreferences(REMOTE_PREFS_NAME, Context.MODE_PRIVATE)
                    if (prefs.getBoolean(KEY_NOTIFICATION_PERMISSION_PROMPTED, false)) {
                        false
                    } else {
                        prefs.edit { putBoolean(KEY_NOTIFICATION_PERMISSION_PROMPTED, true) }
                        true
                    }
                }
            if (shouldPrompt) {
                _notificationPermissionRequests.trySend(Unit)
            }
        }
    }

    private fun startCompletedDownloadsObserver() {
        viewModelScope.launch {
            combine(
                runtime.downloadCoordinator.isHydrated,
                runtime.downloadCoordinator.state
                    .map(::completedDownloadsKey)
                    .distinctUntilChanged(),
            ) { hydrated, completedKey ->
                if (hydrated) completedKey else null
            }.distinctUntilChanged().collect { completedKey ->
                if (completedKey == null) {
                    lastAppliedCompletedKey = null
                    return@collect
                }
                val previous = lastAppliedCompletedKey
                lastAppliedCompletedKey = completedKey
                if (previous == null || previous == completedKey || suppressCompletedRefreshCount > 0) return@collect
                onCompletedDownloadsChanged()
            }
        }
    }

    private fun completedDownloadsKey(state: DownloadsState): List<Pair<String, ULong>> =
        state.items
            .asSequence()
            .filter { it.status == DownloadStatus.COMPLETED }
            .map { it.downloadId to it.resumePositionMs }
            .toList()

    private fun startRemotePlaybackBridge() {
        if (isTvProfile || remotePlaybackBridgeJob != null) return
        RemotePlaybackBridge.attachController(remotePlaybackCommands)
        remotePlaybackBridgeJob =
            viewModelScope.launch {
                combine(_state, remoteControl) { appState, remoteState ->
                    resolveRemotePlaybackSnapshot(
                        isTv = isTvProfile,
                        appState = appState,
                        remoteState = remoteState,
                    )
                }.distinctUntilChanged { old, new ->
                    old?.sameContentAs(new) ?: (new == null)
                }.collect { snapshot ->
                    remotePlaybackServiceController.sync(
                        snapshot = snapshot,
                        isForegrounded = isAppForegrounded,
                    )
                }
            }
    }

    private fun clearRemotePlaybackService() {
        if (!isTvProfile) {
            remotePlaybackServiceController.unbindAndStop()
        }
    }

    fun onAppForegrounded() {
        if (isAppForegrounded) return
        isAppForegrounded = true
        if (!isTvProfile) {
            remotePlaybackServiceController.onForegrounded()
            runtime.downloadCoordinator.onAppForegrounded()
        }
        val current = _state.value
        if (current is AppUiState.Ready) {
            if (current.ready.session.hasDualEndpoints()) {
                recheckServerEndpoint()
            }
            if (current.ready.currentDestination == AppDestination.Settings) {
                loadLibraryScanAvailability()
            }
            remoteCoordinator.onAppForegrounded(isReady = true)
        } else if (shouldResumeQuickConnectPolling(isAppForegrounded = true, state = current)) {
            resumeQuickConnectPolling()
        }
    }

    fun onAppBackgrounded() {
        if (!isAppForegrounded) return
        isAppForegrounded = false
        pauseLibraryScanPolling()
        pauseQuickConnectPolling()
        remoteCoordinator.onAppBackgrounded()
    }

    fun bootstrap(isTv: Boolean) {
        if (bootstrapped) return
        bootstrapped = true
        isTvProfile = isTv
        if (!isTvProfile) {
            startRemotePlaybackBridge()
            startCompletedDownloadsObserver()
        }

        viewModelScope.launch {
            val profile = if (isTvProfile) DisplayProfile.TV else DisplayProfile.MOBILE
            val existingClient = client
            val existingHdr = cachedHdrCapabilities
            val snapshot =
                withContext(Dispatchers.IO) {
                    val (hdr, core) =
                        if (existingClient != null) {
                            existingHdr to existingClient
                        } else {
                            try {
                                runtime.ensureClient(profile)
                            } catch (t: Throwable) {
                                return@withContext BootstrapSnapshot(
                                    clientError = t.asCoreErrorOrRethrow(),
                                )
                            }
                        }
                    val loadedSettings =
                        try {
                            core.settings()
                        } catch (t: Throwable) {
                            val e = t.asCoreErrorOrRethrow()
                            Log.w(TAG, "Failed to load persisted settings: ${e.displayMessage()}")
                            DEFAULT_APP_SETTINGS
                        }
                    val accountsTriple =
                        try {
                            Triple(
                                core.savedAccounts(),
                                core.savedServers(),
                                core.activeSession(),
                            )
                        } catch (t: Throwable) {
                            return@withContext BootstrapSnapshot(
                                hdr = hdr,
                                client = core,
                                settings = loadedSettings,
                                accountsError = t.asCoreErrorOrRethrow(),
                            )
                        }
                    val (accounts, servers, session) = accountsTriple
                    val coldStartState =
                        resolveColdStartUiState(
                            accounts = accounts,
                            servers = servers,
                            session = session,
                            settings = loadedSettings,
                        )
                    if (coldStartState != null || session == null) {
                        return@withContext BootstrapSnapshot(
                            hdr = hdr,
                            client = core,
                            settings = loadedSettings,
                            coldStartState = coldStartState,
                            activeSession = session,
                        )
                    }
                    val cacheSnapshot = readReadySessionCachesOnIo(core)
                    BootstrapSnapshot(
                        hdr = hdr,
                        client = core,
                        settings = loadedSettings,
                        activeSession = session,
                        savedServers = servers,
                        cachedHome = cacheSnapshot.cachedHome,
                        cacheError = cacheSnapshot.cacheError,
                        libraryPrefs = cacheSnapshot.libraryPrefs,
                        homeLayout = cacheSnapshot.homeLayout,
                    )
                }

            val clientError = snapshot.clientError
            if (clientError != null) {
                pendingOpenDownloads = false
                _state.value =
                    AppUiState.SignIn(
                        localNetworkPermission = localNetworkPermissionStatus,
                        error = clientError.displayMessage(),
                        settings = _state.value.settings,
                    )
                return@launch
            }
            snapshot.hdr?.let { cachedHdrCapabilities = it }
            val created = snapshot.client ?: return@launch
            client = created

            val accountsError = snapshot.accountsError
            if (accountsError != null) {
                pendingOpenDownloads = false
                signInOrigin = SignInOrigin.ColdStart
                _state.value =
                    AppUiState.SignIn(
                        localNetworkPermission = localNetworkPermissionStatus,
                        error = accountsError.displayMessage(),
                        settings = snapshot.settings,
                    )
                discoverServers()
                return@launch
            }

            val coldStartState = snapshot.coldStartState
            if (coldStartState != null) {
                suspendedReadyState = null
                refreshHomeOnResume = false
                if (coldStartState is AppUiState.SignIn) {
                    pendingOpenDownloads = false
                    signInOrigin = SignInOrigin.ColdStart
                    _state.value =
                        coldStartState.copy(
                            localNetworkPermission = localNetworkPermissionStatus,
                        )
                    discoverServers()
                } else {
                    _state.value = coldStartState
                }
                return@launch
            }
            val activeSession = snapshot.activeSession ?: return@launch

            invalidateSessionState()
            confirmedHomeLayout = snapshot.homeLayout
            _state.value =
                AppUiState.Ready(
                    buildReadyState(
                        session = activeSession,
                        activeSettings = snapshot.settings,
                        savedServers = snapshot.savedServers,
                        cachedHome = snapshot.cachedHome,
                        cacheError = snapshot.cacheError,
                        savedLibraryPrefs = snapshot.libraryPrefs,
                        savedHomeLayout = snapshot.homeLayout,
                    ),
                )
            refreshHome(
                clearError = snapshot.cacheError == null,
                recheckEndpointFirst = activeSession.hasDualEndpoints(),
            )
            syncRemoteReceiver()
            if (!isTvProfile) {
                runtime.downloadCoordinator.onAppStarted()
                consumePendingOpenDownloads()
            }
        }
    }

    suspend fun loadIdleBackdrops(): List<IdleBackdropItem> {
        val core = client ?: return emptyList()
        return try {
            withContext(Dispatchers.IO) { core.idleBackdrops(IDLE_BACKDROPS_LIMIT) }
        } catch (t: Throwable) {
            val e = t.asCoreErrorOrRethrow()
            Log.w(TAG, "Failed to load idle backdrops: ${e.displayMessage()}")
            emptyList()
        }
    }

    private fun readReadySessionCachesOnIo(core: ButterfinClient): ReadySessionCacheSnapshot {
        var cacheError: String? = null
        val cachedHome =
            try {
                core.cachedHome()
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                Log.w(TAG, "Failed to read cached home: ${e.displayMessage()}", e)
                cacheError = e.displayMessage()
                null
            }
        val libraryPrefs =
            try {
                core.libraryViewPreferences()
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                Log.w(TAG, "Failed to load persisted library view preferences: ${e.displayMessage()}")
                emptyMap()
            }
        val homeLayout =
            try {
                core.homeLayoutPreferences()
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                Log.w(TAG, "Failed to load persisted home layout preferences: ${e.displayMessage()}")
                DEFAULT_HOME_LAYOUT_PREFERENCES
            }
        val savedServers =
            try {
                core.savedServers()
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                Log.w(TAG, "Failed to load saved servers: ${e.displayMessage()}")
                emptyList()
            }
        return ReadySessionCacheSnapshot(
            cachedHome = cachedHome,
            cacheError = cacheError,
            libraryPrefs = libraryPrefs,
            homeLayout = homeLayout,
            savedServers = savedServers,
        )
    }

    private fun buildReadyState(
        session: SessionSummary,
        activeSettings: AppSettings,
        savedServers: List<SavedServer>,
        cachedHome: HomeFeed?,
        cacheError: String?,
        savedLibraryPrefs: Map<String, LibraryViewPreferences>,
        savedHomeLayout: HomeLayoutPreferences,
    ): ReadyState {
        val cachedPresets = presetOptions
        return ReadyState(
            session = session,
            settings = activeSettings,
            savedServers = savedServers,
            localNetworkPermission = localNetworkPermissionStatus,
            bitrateOptions = cachedPresets?.bitrateOptions.orEmpty(),
            seekIntervalOptions = cachedPresets?.seekIntervalOptions.orEmpty(),
            idleTimeoutOptions = cachedPresets?.idleTimeoutOptions.orEmpty(),
            home =
                HomeState(
                    libraries = cachedHome?.libraries.orEmpty(),
                    rails = cachedHome?.rails.orEmpty(),
                    isRefreshing = true,
                    error = cacheError,
                ),
            homeLayout = savedHomeLayout,
            libraryPrefsById = savedLibraryPrefs,
            lastCrashLog = if (crashLogLoaded) cachedCrashLog else null,
            aboutInfo = baseAboutInfo,
        )
    }

    private suspend fun ensureClient(): ButterfinClient {
        client?.let { return it }
        val profile = if (isTvProfile) DisplayProfile.TV else DisplayProfile.MOBILE
        val (hdr, created) = runtime.ensureClient(profile)
        cachedHdrCapabilities = hdr
        client = created
        return created
    }

    private fun launchSlot(
        slot: LoadSlot,
        block: suspend () -> Unit,
    ) {
        jobs[slot]?.cancel()
        jobs[slot] = viewModelScope.launch { block() }
    }

    private fun cancelSlot(slot: LoadSlot) {
        jobs.remove(slot)?.cancel()
    }

    private fun cancelQuickConnectSlot() {
        activeQuickConnectPoll = null
        cancelSlot(LoadSlot.QUICK_CONNECT)
    }

    private fun cancelReadyFetchSlots() {
        val slots = jobs.keys.toList()
        for (slot in slots) {
            if (slot.isReadyFetchSlot()) {
                jobs.remove(slot)?.cancel()
            }
        }
    }

    private fun cancelAllSlots(except: LoadSlot? = null) {
        val slots = jobs.keys.toList()
        for (slot in slots) {
            if (slot != except) {
                jobs.remove(slot)?.cancel()
            }
        }
    }

    private fun invalidateSessionState(
        exceptSlot: LoadSlot? = null,
        clearDownloads: Boolean = false,
    ): Long {
        sessionGeneration += 1
        confirmedLanguagePrefs = null
        confirmedHomeLayout = null
        suspendedReadyState = null
        refreshHomeOnResume = false
        activeQuickConnectPoll = null
        pendingLocalConnectUrl = null
        signInOrigin = SignInOrigin.ColdStart
        pendingPlayedUpdates.clear()
        pendingFavoriteUpdates.clear()
        pendingResumeClears.clear()
        closedPlaySessions.clear()
        lastReportedPlayback = null
        lastAppliedCompletedKey =
            if (!clearDownloads && !isTvProfile && runtime.downloadCoordinator.isHydrated.value) {
                completedDownloadsKey(downloads.value)
            } else {
                null
            }
        pendingCompletedHomeRefresh = false
        cancelAllSlots(except = exceptSlot)
        cancelAllPrefWrites()
        clearRemotePlaybackService()
        remoteCoordinator.resetForSessionChange()
        if (!isTvProfile && clearDownloads) {
            runtime.downloadCoordinator.clearForSignedOut()
        }
        return sessionGeneration
    }

    private suspend inline fun <T> withAllPrefLocks(block: () -> T): T =
        libraryPrefsMutex.withLock {
            languagePrefsMutex.withLock {
                seriesTrackPrefsMutex.withLock {
                    homeLayoutMutex.withLock {
                        block()
                    }
                }
            }
        }

    private fun cancelAllPrefWrites() {
        cancelLanguagePrefsWrites()
        cancelLibraryPrefsWrites()
        cancelSeriesTrackPrefsWrites()
        cancelHomeLayoutWrites()
    }

    private fun currentRemoteGateway(): RemoteControlGateway? =
        remoteGateway ?: client?.let { core ->
            val delegate = ButterfinRemoteControlGateway(core)
            object : RemoteControlGateway by delegate {
                override suspend fun sendRemotePlay(
                    targetDeviceId: String,
                    itemId: String,
                    startPositionMs: ULong?,
                    mediaSourceId: String?,
                ) {
                    try {
                        delegate.sendRemotePlay(targetDeviceId, itemId, startPositionMs, mediaSourceId)
                    } catch (e: ButterfinException.Network) {
                        val fallback =
                            withContext(Dispatchers.Main.immediate) {
                                val hasCompleted =
                                    !isTvProfile &&
                                        currentReady() != null &&
                                        downloads.value.byItemId[itemId]?.status == DownloadStatus.COMPLETED
                                if (!hasCompleted) return@withContext false
                                playItemLocal(
                                    itemId = itemId,
                                    resume = startPositionMs == null,
                                    mediaSourceId = mediaSourceId,
                                    preference = PlaybackPreference.PREFER_OFFLINE,
                                )
                                remoteCoordinator.selectDevice(null)
                                true
                            }
                        if (!fallback) throw e
                    }
                }
            }.also { remoteGateway = it }
        }

    private fun syncRemoteReceiver() {
        remoteCoordinator.syncReceiver(
            isReady = _state.value is AppUiState.Ready,
            isForegrounded = isAppForegrounded,
        )
    }

    private inline fun updateProfilePicker(transform: (AppUiState.ProfilePicker) -> AppUiState.ProfilePicker) {
        val current = _state.value as? AppUiState.ProfilePicker ?: return
        _state.value = transform(current)
    }

    private inline fun updateSignIn(transform: (AppUiState.SignIn) -> AppUiState.SignIn) {
        val current = _state.value as? AppUiState.SignIn ?: return
        _state.value = transform(current)
    }

    private inline fun updateReady(transform: (ReadyState) -> ReadyState) {
        val current = _state.value as? AppUiState.Ready ?: return
        _state.value = AppUiState.Ready(transform(current.ready))
    }

    private inline fun updateReadyOrSuspended(transform: (ReadyState) -> ReadyState) {
        val current = _state.value as? AppUiState.Ready
        if (current != null) {
            _state.value = AppUiState.Ready(transform(current.ready))
            return
        }
        val suspended = suspendedReadyState ?: return
        suspendedReadyState = transform(suspended)
    }

    private fun currentReady(): ReadyState? = (_state.value as? AppUiState.Ready)?.ready

    private fun localizedString(
        @StringRes resId: Int,
        vararg formatArgs: Any,
    ): String {
        val localized = AppLocaleManager.localizedContext(getApplication<Application>())
        return if (formatArgs.isEmpty()) {
            localized.getString(resId)
        } else {
            localized.getString(resId, *formatArgs)
        }
    }

    private inline fun updateSettings(transform: (AppSettings) -> AppSettings) {
        suspendedReadyState = suspendedReadyState?.let { it.copy(settings = transform(it.settings)) }
        _state.value =
            when (val current = _state.value) {
                is AppUiState.Booting -> {
                    current.copy(settings = transform(current.settings))
                }

                is AppUiState.ProfilePicker -> {
                    current.copy(settings = transform(current.settings))
                }

                is AppUiState.SignIn -> {
                    current.copy(settings = transform(current.settings))
                }

                is AppUiState.Ready -> {
                    AppUiState.Ready(
                        current.ready.copy(settings = transform(current.ready.settings)),
                    )
                }
            }
    }

    private fun setAccent(accent: AccentPalette) =
        updateSetting(
            isUnchanged = { it.accent == accent },
            optimistic = { it.copy(accent = accent) },
            persist = { it.setAccent(accent) },
        )

    private fun setMaxBitrate(maxBitrateBps: UInt?) =
        updateSetting(
            isUnchanged = { it.maxBitrateBps == maxBitrateBps },
            optimistic = { it.copy(maxBitrateBps = maxBitrateBps) },
            persist = { it.setMaxBitrate(maxBitrateBps) },
        )

    private fun setSeekBackSeconds(seconds: UInt) =
        updateSetting(
            isUnchanged = { it.seekBackSeconds == seconds },
            optimistic = { it.copy(seekBackSeconds = seconds) },
            persist = { it.setSeekBackSeconds(seconds) },
        )

    private fun setSeekForwardSeconds(seconds: UInt) =
        updateSetting(
            isUnchanged = { it.seekForwardSeconds == seconds },
            optimistic = { it.copy(seekForwardSeconds = seconds) },
            persist = { it.setSeekForwardSeconds(seconds) },
        )

    private fun setSubtitleStyle(style: SubtitleStyle) =
        updateSetting(
            isUnchanged = { it.subtitleStyle == style },
            optimistic = { it.copy(subtitleStyle = style) },
            persist = { it.setSubtitleStyle(style) },
        )

    private fun setSegmentSkipPreferences(preferences: SegmentSkipPreferences) =
        updateSetting(
            isUnchanged = { it.segmentSkipPreferences == preferences },
            optimistic = { it.copy(segmentSkipPreferences = preferences) },
            persist = { it.setSegmentSkipPreferences(preferences) },
        )

    private fun loadLanguageSettings(force: Boolean = false) {
        val core = client ?: return
        val ready = currentReady() ?: return
        val current = ready.languageSettings
        if (!force && current.isLoading) return
        val expectedGeneration = sessionGeneration
        val shouldFetchLanguages = current.availableLanguages.isEmpty()

        updateReady {
            it.copy(
                languageSettings =
                    it.languageSettings.copy(
                        isLoading = true,
                        error = null,
                    ),
            )
        }
        launchSlot(LoadSlot.LANGUAGE_SETTINGS) {
            val (prefsResult, languagesResult) =
                coroutineScope {
                    val prefsDeferred =
                        async(Dispatchers.IO) {
                            try {
                                Result.success(core.userLanguagePreferences())
                            } catch (t: Throwable) {
                                Result.failure(t.asCoreErrorOrRethrow())
                            }
                        }
                    val languagesDeferred =
                        if (shouldFetchLanguages) {
                            async(Dispatchers.IO) {
                                try {
                                    Result.success(core.availableLanguages())
                                } catch (t: Throwable) {
                                    Result.failure(t.asCoreErrorOrRethrow())
                                }
                            }
                        } else {
                            null
                        }
                    prefsDeferred.await() to languagesDeferred?.await()
                }
            if (sessionGeneration != expectedGeneration) return@launchSlot

            val prefsError = prefsResult.exceptionOrNull()
            val languagesError = languagesResult?.exceptionOrNull()
            if (prefsError != null && handleSessionAuthError(prefsError, expectedGeneration)) {
                return@launchSlot
            }
            if (languagesError != null && handleSessionAuthError(languagesError, expectedGeneration)) {
                return@launchSlot
            }

            val loadedPrefs = prefsResult.getOrNull()
            val loadedLanguages: List<LanguageOption>? = languagesResult?.getOrNull()
            val errorMessage = prefsError?.displayMessage() ?: languagesError?.displayMessage()

            if (loadedPrefs != null && pendingLanguageUpdates == 0) {
                confirmedLanguagePrefs = loadedPrefs
            }

            updateReady { state ->
                val active = state.languageSettings
                val nextPrefs =
                    if (loadedPrefs != null && pendingLanguageUpdates == 0) {
                        loadedPrefs
                    } else {
                        active.preferences
                    }
                state.copy(
                    languageSettings =
                        active.copy(
                            preferences = nextPrefs,
                            availableLanguages = loadedLanguages ?: active.availableLanguages,
                            isLoading = false,
                            error = errorMessage,
                        ),
                )
            }
        }
    }

    private fun updateLanguagePreferences(preferences: LanguagePreferences) {
        val core = client ?: return
        val ready = currentReady() ?: return
        val expectedGeneration = sessionGeneration
        if (ready.languageSettings.preferences == preferences) return

        updateReady { state ->
            state.copy(
                languageSettings =
                    state.languageSettings.copy(
                        preferences = preferences,
                        isUpdating = true,
                        error = null,
                    ),
                transientError = null,
            )
        }
        pendingLanguageUpdates += 1
        lateinit var job: Job
        job =
            viewModelScope.launch(start = CoroutineStart.LAZY) {
                var decremented = false

                fun releasePendingUpdate() {
                    if (decremented) return
                    decremented = true
                    if (sessionGeneration == expectedGeneration) {
                        pendingLanguageUpdates = (pendingLanguageUpdates - 1).coerceAtLeast(0)
                        if (pendingLanguageUpdates == 0) {
                            updateReady { state ->
                                if (!state.languageSettings.isUpdating) {
                                    state
                                } else {
                                    state.copy(
                                        languageSettings = state.languageSettings.copy(isUpdating = false),
                                    )
                                }
                            }
                        }
                    }
                }
                try {
                    languagePrefsMutex.withLock {
                        try {
                            if (sessionGeneration != expectedGeneration) return@withLock
                            val persisted =
                                withContext(Dispatchers.IO) {
                                    core.updateUserLanguagePreferences(preferences)
                                }
                            if (sessionGeneration != expectedGeneration) return@withLock
                            confirmedLanguagePrefs = persisted
                            if (pendingLanguageUpdates == 1) {
                                updateReady { state ->
                                    state.copy(
                                        languageSettings =
                                            state.languageSettings.copy(
                                                preferences = persisted,
                                                isUpdating = false,
                                                error = null,
                                            ),
                                    )
                                }
                            }
                        } catch (t: Throwable) {
                            val e = t.asCoreErrorOrRethrow()
                            if (sessionGeneration != expectedGeneration) return@withLock
                            if (handleSessionAuthError(e, expectedGeneration)) return@withLock
                            val rolledBack =
                                if (pendingLanguageUpdates == 1) {
                                    try {
                                        val reloaded = withContext(Dispatchers.IO) { core.userLanguagePreferences() }
                                        if (sessionGeneration != expectedGeneration) return@withLock
                                        confirmedLanguagePrefs = reloaded
                                        reloaded
                                    } catch (t: Throwable) {
                                        val reloadError = t.asCoreErrorOrRethrow()
                                        if (sessionGeneration != expectedGeneration) return@withLock
                                        Log.w(
                                            TAG,
                                            "Failed to reload language preferences after error: ${reloadError.displayMessage()}",
                                        )
                                        confirmedLanguagePrefs
                                    }
                                } else {
                                    null
                                }
                            if (sessionGeneration != expectedGeneration) return@withLock
                            val message = e.displayMessage()
                            updateReady { state ->
                                state.copy(
                                    languageSettings =
                                        state.languageSettings.copy(
                                            preferences =
                                                if (pendingLanguageUpdates == 1) {
                                                    rolledBack
                                                } else {
                                                    state.languageSettings.preferences
                                                },
                                            isUpdating = pendingLanguageUpdates > 1,
                                            error = message,
                                        ),
                                    transientError =
                                        if (state.currentDestination == AppDestination.Settings) {
                                            state.transientError
                                        } else {
                                            message
                                        },
                                )
                            }
                        } finally {
                            releasePendingUpdate()
                        }
                    }
                } finally {
                    languagePrefsJobs.remove(job)
                    releasePendingUpdate()
                }
            }
        languagePrefsJobs.add(job)
        job.start()
    }

    private fun cancelLanguagePrefsWrites() {
        val pending = languagePrefsJobs.toList()
        languagePrefsJobs.clear()
        pendingLanguageUpdates = 0
        pending.forEach { it.cancel() }
    }

    private fun pauseLibraryScanPolling() {
        cancelSlot(LoadSlot.LIBRARY_SCAN_CHECK)
        cancelSlot(LoadSlot.LIBRARY_SCAN)
        updateReady { ready ->
            val scan = ready.libraryScan
            if (!scan.isTriggering && !scan.isRunning && scan.progressPercent == null) {
                ready
            } else {
                ready.copy(
                    libraryScan =
                        scan.copy(
                            isTriggering = false,
                            isRunning = false,
                            progressPercent = null,
                        ),
                )
            }
        }
    }

    private fun loadLibraryScanAvailability() {
        val core = client ?: return
        val ready = currentReady() ?: return
        if (!shouldPollLibraryScan(isAppForegrounded, ready.currentDestination)) return
        if (jobs[LoadSlot.LIBRARY_SCAN]?.isActive == true) return
        val expectedGeneration = sessionGeneration

        launchSlot(LoadSlot.LIBRARY_SCAN_CHECK) {
            val canScan =
                try {
                    withContext(Dispatchers.IO) { core.canScanLibraries() }
                } catch (t: Throwable) {
                    val e = t.asCoreErrorOrRethrow()
                    if (handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                    Log.w(TAG, "Failed to check library scan permissions: ${e.displayMessage()}")
                    return@launchSlot
                }
            if (
                sessionGeneration != expectedGeneration ||
                !shouldPollLibraryScan(isAppForegrounded, currentReady()?.currentDestination)
            ) {
                return@launchSlot
            }

            if (!canScan) {
                updateReady { state ->
                    if (!state.libraryScan.canScan && !state.libraryScan.isTriggering && !state.libraryScan.isRunning) {
                        state
                    } else {
                        state.copy(libraryScan = LibraryScanState(canScan = false))
                    }
                }
                return@launchSlot
            }

            val initialStatus =
                try {
                    withContext(Dispatchers.IO) { core.libraryScanStatus() }
                } catch (t: Throwable) {
                    val e = t.asCoreErrorOrRethrow()
                    Log.w(TAG, "Failed to load library scan status: ${e.displayMessage()}")
                    null
                }
            if (
                sessionGeneration != expectedGeneration ||
                !shouldPollLibraryScan(isAppForegrounded, currentReady()?.currentDestination)
            ) {
                return@launchSlot
            }
            if (jobs[LoadSlot.LIBRARY_SCAN]?.isActive == true) return@launchSlot

            updateReady { state ->
                state.copy(
                    libraryScan =
                        state.libraryScan.copy(
                            canScan = true,
                            isTriggering = false,
                            isRunning = initialStatus?.isRunning == true,
                            progressPercent = initialStatus?.progressPercent,
                            completedRecently =
                                if (initialStatus?.isRunning == true) {
                                    false
                                } else {
                                    state.libraryScan.completedRecently
                                },
                            error = null,
                        ),
                )
            }

            if (initialStatus?.isRunning == true) {
                launchSlot(LoadSlot.LIBRARY_SCAN) {
                    pollLibraryScanUntilFinished(
                        core = core,
                        expectedGeneration = expectedGeneration,
                        sawRunningInitially = true,
                    )
                }
            }
        }
    }

    private fun applyCachedSettingsMetadata(state: ReadyState): ReadyState {
        val resolvedPresets = presetOptions
        val resolvedAbout = baseAboutInfo
        val resolvedCrashLog = cachedCrashLog
        val nextBitrates =
            if (state.bitrateOptions.isEmpty() && resolvedPresets != null) {
                resolvedPresets.bitrateOptions
            } else {
                state.bitrateOptions
            }
        val nextSeeks =
            if (state.seekIntervalOptions.isEmpty() && resolvedPresets != null) {
                resolvedPresets.seekIntervalOptions
            } else {
                state.seekIntervalOptions
            }
        val nextTimeouts =
            if (state.idleTimeoutOptions.isEmpty() && resolvedPresets != null) {
                resolvedPresets.idleTimeoutOptions
            } else {
                state.idleTimeoutOptions
            }
        val nextAbout = state.aboutInfo ?: resolvedAbout
        val nextCrashLog = if (crashLogLoaded) resolvedCrashLog else state.lastCrashLog
        if (
            nextBitrates === state.bitrateOptions &&
            nextSeeks === state.seekIntervalOptions &&
            nextTimeouts === state.idleTimeoutOptions &&
            nextAbout === state.aboutInfo &&
            nextCrashLog == state.lastCrashLog
        ) {
            return state
        }
        return state.copy(
            bitrateOptions = nextBitrates,
            seekIntervalOptions = nextSeeks,
            idleTimeoutOptions = nextTimeouts,
            aboutInfo = nextAbout,
            lastCrashLog = nextCrashLog,
        )
    }

    private fun loadSettingsMetadata() {
        val core = client ?: return
        val ready = currentReady() ?: return
        val needsLocal =
            presetOptions == null ||
                baseAboutInfo == null ||
                !crashLogLoaded ||
                ready.bitrateOptions.isEmpty() ||
                ready.aboutInfo == null
        val needsServerInfo =
            ready.aboutInfo?.let { it.serverVersion == null && it.serverProductName == null } != false
        if (!needsLocal && !needsServerInfo) return
        if (jobs[LoadSlot.SERVER_INFO]?.isActive == true) return
        val expectedGeneration = sessionGeneration
        val app = getApplication<Application>()

        launchSlot(LoadSlot.SERVER_INFO) {
            if (needsLocal) {
                val needPresets = presetOptions == null
                val needAbout = baseAboutInfo == null
                val needCrashLog = !crashLogLoaded
                if (needPresets || needAbout || needCrashLog) {
                    val existingHdr = cachedHdrCapabilities
                    val loaded =
                        withContext(Dispatchers.IO) {
                            val presets =
                                if (needPresets) {
                                    try {
                                        PresetOptions(
                                            bitrateOptions = bitratePresets(),
                                            seekIntervalOptions = seekIntervalPresets(),
                                            idleTimeoutOptions = idleTimeoutPresets(),
                                        )
                                    } catch (t: Throwable) {
                                        val e = t.asCoreErrorOrRethrow()
                                        Log.w(TAG, "Failed to load preset options: ${e.displayMessage()}")
                                        null
                                    }
                                } else {
                                    null
                                }
                            val hdr =
                                if (needAbout) {
                                    existingHdr ?: detectHdrCapabilities(app)
                                } else {
                                    null
                                }
                            val rustVersion =
                                if (needAbout) {
                                    try {
                                        coreVersion()
                                    } catch (t: Throwable) {
                                        val e = t.asCoreErrorOrRethrow()
                                        Log.w(TAG, "Failed to load Rust core version: ${e.displayMessage()}")
                                        ""
                                    }
                                } else {
                                    null
                                }
                            val crash = if (needCrashLog) CrashLog.read(app) else null
                            SettingsLocalMetadata(
                                presets = presets,
                                hdr = hdr,
                                coreVersion = rustVersion,
                                crashLog = crash,
                            )
                        }
                    if (sessionGeneration != expectedGeneration) return@launchSlot
                    if (loaded.presets != null && presetOptions == null) {
                        presetOptions = loaded.presets
                    }
                    if (loaded.hdr != null && cachedHdrCapabilities == null) {
                        cachedHdrCapabilities = loaded.hdr
                    }
                    if (loaded.coreVersion != null && baseAboutInfo == null) {
                        baseAboutInfo =
                            currentAppAboutInfo(
                                coreVersion = loaded.coreVersion,
                                hdrCapabilities = loaded.hdr ?: cachedHdrCapabilities ?: SDR_ONLY_HDR_CAPABILITIES,
                            )
                    }
                    if (needCrashLog && !crashLogLoaded) {
                        cachedCrashLog = loaded.crashLog
                        crashLogLoaded = true
                    }
                }
                updateReady(::applyCachedSettingsMetadata)
            }

            val currentAbout = currentReady()?.aboutInfo ?: return@launchSlot
            if (currentAbout.serverVersion != null || currentAbout.serverProductName != null) {
                return@launchSlot
            }
            val info =
                try {
                    withContext(Dispatchers.IO) { core.serverInfo() }
                } catch (t: Throwable) {
                    val e = t.asCoreErrorOrRethrow()
                    Log.w(TAG, "Failed to load server info: ${e.displayMessage()}")
                    return@launchSlot
                }
            if (sessionGeneration != expectedGeneration) return@launchSlot
            updateReady { state ->
                val about = state.aboutInfo ?: return@updateReady state
                state.copy(
                    aboutInfo =
                        about.copy(
                            serverProductName = info.productName.trim().ifEmpty { null },
                            serverVersion = info.version.trim().ifEmpty { null },
                        ),
                )
            }
        }
    }

    private fun triggerLibraryScan(libraryId: String?) {
        val core = client ?: return
        val ready = currentReady() ?: return
        if (!shouldPollLibraryScan(isAppForegrounded, ready.currentDestination)) return
        if (!ready.libraryScan.canScan || ready.libraryScan.isBusy) return
        val expectedGeneration = sessionGeneration
        cancelSlot(LoadSlot.LIBRARY_SCAN_CHECK)

        updateReady { state ->
            state.copy(
                libraryScan =
                    state.libraryScan.copy(
                        isTriggering = true,
                        isRunning = false,
                        progressPercent = null,
                        completedRecently = false,
                        error = null,
                    ),
            )
        }

        launchSlot(LoadSlot.LIBRARY_SCAN) {
            try {
                withContext(Dispatchers.IO) { core.triggerLibraryScan(libraryId) }
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (sessionGeneration != expectedGeneration) return@launchSlot
                if (handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                updateReady { state ->
                    state.copy(
                        libraryScan =
                            state.libraryScan.copy(
                                isTriggering = false,
                                isRunning = false,
                                progressPercent = null,
                                completedRecently = false,
                                error = e.displayMessage(),
                            ),
                    )
                }
                return@launchSlot
            }
            if (sessionGeneration != expectedGeneration) return@launchSlot
            if (!shouldPollLibraryScan(isAppForegrounded, currentReady()?.currentDestination)) {
                updateReady { state ->
                    val scan = state.libraryScan
                    if (!scan.isTriggering && !scan.isRunning && scan.progressPercent == null) {
                        state
                    } else {
                        state.copy(
                            libraryScan =
                                scan.copy(
                                    isTriggering = false,
                                    isRunning = false,
                                    progressPercent = null,
                                ),
                        )
                    }
                }
                return@launchSlot
            }

            updateReady { state ->
                state.copy(
                    libraryScan =
                        state.libraryScan.copy(
                            isTriggering = false,
                            isRunning = true,
                            progressPercent = null,
                            completedRecently = false,
                            error = null,
                        ),
                )
            }
            pollLibraryScanUntilFinished(
                core = core,
                expectedGeneration = expectedGeneration,
                sawRunningInitially = false,
            )
        }
    }

    private suspend fun pollLibraryScanUntilFinished(
        core: ButterfinClient,
        expectedGeneration: Long,
        sawRunningInitially: Boolean,
    ) {
        var sawRunning = sawRunningInitially
        var consecutiveErrors = 0
        delay(if (sawRunningInitially) LIBRARY_SCAN_POLL_INTERVAL_MS else LIBRARY_SCAN_SETTLE_DELAY_MS)
        var attempt = 0
        while (attempt < LIBRARY_SCAN_MAX_POLL_ATTEMPTS) {
            attempt += 1
            if (
                !currentCoroutineContext().isActive ||
                sessionGeneration != expectedGeneration ||
                !shouldPollLibraryScan(isAppForegrounded, currentReady()?.currentDestination)
            ) {
                return
            }
            val status =
                try {
                    withContext(Dispatchers.IO) { core.libraryScanStatus() }
                } catch (t: Throwable) {
                    val e = t.asCoreErrorOrRethrow()
                    if (sessionGeneration != expectedGeneration) return
                    if (handleSessionAuthError(e, expectedGeneration)) return
                    if (!shouldPollLibraryScan(isAppForegrounded, currentReady()?.currentDestination)) return
                    if (e is ButterfinException.Http &&
                        (e.status == 404.toUShort() || e.status == 405.toUShort()) &&
                        !sawRunning
                    ) {
                        finishLibraryScan(completedRecently = true)
                        return
                    }
                    consecutiveErrors += 1
                    Log.w(TAG, "Failed to poll library scan status: ${e.displayMessage()}")
                    if (consecutiveErrors >= LIBRARY_SCAN_MAX_CONSECUTIVE_ERRORS) {
                        updateReady { state ->
                            state.copy(
                                libraryScan =
                                    state.libraryScan.copy(
                                        isTriggering = false,
                                        isRunning = false,
                                        progressPercent = null,
                                        completedRecently = false,
                                        error = e.displayMessage(),
                                    ),
                            )
                        }
                        return
                    }
                    delay(LIBRARY_SCAN_POLL_INTERVAL_MS)
                    continue
                }
            if (
                sessionGeneration != expectedGeneration ||
                !shouldPollLibraryScan(isAppForegrounded, currentReady()?.currentDestination)
            ) {
                return
            }
            consecutiveErrors = 0
            if (status.isRunning) {
                sawRunning = true
                updateReady { state ->
                    val scan = state.libraryScan
                    if (
                        !scan.isTriggering &&
                        scan.isRunning &&
                        scan.progressPercent == status.progressPercent &&
                        scan.error == null
                    ) {
                        state
                    } else {
                        state.copy(
                            libraryScan =
                                scan.copy(
                                    isTriggering = false,
                                    isRunning = true,
                                    progressPercent = status.progressPercent,
                                    error = null,
                                ),
                        )
                    }
                }
                delay(LIBRARY_SCAN_POLL_INTERVAL_MS)
            } else {
                finishLibraryScan(completedRecently = true)
                return
            }
        }
        if (
            sessionGeneration != expectedGeneration ||
            !shouldPollLibraryScan(isAppForegrounded, currentReady()?.currentDestination)
        ) {
            return
        }
        finishLibraryScan(completedRecently = false)
    }

    private fun finishLibraryScan(completedRecently: Boolean) {
        val ready = currentReady() ?: return
        if (!shouldPollLibraryScan(isAppForegrounded, ready.currentDestination)) return
        val activeLibrary = ready.backStack.lastOrNull { it is AppDestination.Library } as? AppDestination.Library
        val reloadLibrary =
            if (activeLibrary != null) {
                ready.libraryState(activeLibrary.libraryId, activeLibrary.name)
            } else {
                cancelSlot(LoadSlot.LIBRARY)
                cancelSlot(LoadSlot.LIBRARY_MORE)
                null
            }
        val silentLibraryReload =
            activeLibrary != null &&
                ready.library?.libraryId == activeLibrary.libraryId &&
                ready.library.items.isNotEmpty()
        val reloadFavorites =
            ready.backStack.any { it == AppDestination.Favorites } &&
                !ready.favorites.isLoading &&
                pendingFavoriteUpdates.isEmpty() &&
                pendingPlayedUpdates.isEmpty()

        updateReady { state ->
            state.copy(
                libraryScan =
                    state.libraryScan.copy(
                        isTriggering = false,
                        isRunning = false,
                        progressPercent = null,
                        completedRecently = completedRecently,
                        error = null,
                    ),
                library =
                    if (activeLibrary != null) {
                        state.library?.copy(
                            filterOptions = null,
                            isRefreshing = false,
                            isLoadingMore = false,
                        )
                    } else {
                        null
                    },
                cachedLibrariesById = emptyMap(),
                favorites =
                    if (state.favorites.hasLoaded) {
                        state.favorites.copy(isStale = true)
                    } else {
                        state.favorites
                    },
            )
        }

        refreshHome()
        if (reloadLibrary != null) {
            loadLibrary(reloadLibrary, silent = silentLibraryReload)
        }
        if (reloadFavorites) {
            loadFavorites(
                unwatchedOnly = ready.favorites.unwatchedOnly,
                resetFeed = false,
                silent = ready.favorites.hasLoaded,
            )
        }
    }

    private fun clearCrashLog() {
        crashLogLoaded = true
        cachedCrashLog = null
        updateReady { if (it.lastCrashLog == null) it else it.copy(lastCrashLog = null) }
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            CrashLog.clear(app)
        }
    }

    private fun setAutoPlayNextEpisode(enabled: Boolean) =
        updateSetting(
            isUnchanged = { it.autoPlayNextEpisode == enabled },
            optimistic = { it.copy(autoPlayNextEpisode = enabled) },
            persist = { it.setAutoPlayNextEpisode(enabled) },
        )

    private fun setDownloadQuality(quality: DownloadQuality) =
        updateSetting(
            isUnchanged = { it.downloadQuality == quality },
            optimistic = { it.copy(downloadQuality = quality) },
            persist = { it.setDownloadQuality(quality) },
        )

    private fun setDownloadWifiOnly(enabled: Boolean) =
        updateSetting(
            isUnchanged = { it.downloadWifiOnly == enabled },
            optimistic = { it.copy(downloadWifiOnly = enabled) },
            persist = { it.setDownloadWifiOnly(enabled) },
            onPersisted = { runtime.downloadCoordinator.onWifiOnlySettingChanged() },
        )

    private fun setDeleteDownloadAfterWatching(enabled: Boolean) =
        updateSetting(
            isUnchanged = { it.deleteDownloadAfterWatching == enabled },
            optimistic = { it.copy(deleteDownloadAfterWatching = enabled) },
            persist = { it.setDeleteDownloadAfterWatching(enabled) },
        )

    private fun setIdleTimeoutMinutes(minutes: UInt?) =
        updateSetting(
            isUnchanged = { it.idleTimeoutMinutes == minutes },
            optimistic = { it.copy(idleTimeoutMinutes = minutes) },
            persist = { it.setIdleTimeoutMinutes(minutes) },
        )

    private fun setStartupBehavior(behavior: StartupBehavior) =
        updateSetting(
            isUnchanged = { it.startupBehavior == behavior },
            optimistic = { it.copy(startupBehavior = behavior) },
            persist = { it.setStartupBehavior(behavior) },
        )

    private fun setMatchFrameRateMode(mode: MatchFrameRateMode) =
        updateSetting(
            isUnchanged = { it.matchFrameRateMode == mode },
            optimistic = { it.copy(matchFrameRateMode = mode) },
            persist = { it.setMatchFrameRateMode(mode) },
        )

    private fun setAudioOffsetMs(offsetMs: Int) {
        val core = client ?: return
        val clamped = offsetMs.coerceIn(AUDIO_OFFSET_MIN_MS, AUDIO_OFFSET_MAX_MS)
        if (_state.value.settings.audioOffsetMs == clamped) return
        updateSettings { it.copy(audioOffsetMs = clamped) }
        val hadPendingOffset = pendingAudioOffsetMs != null
        pendingAudioOffsetMs = clamped
        if (!hadPendingOffset) {
            pendingSettingUpdates += 1
        }
        audioOffsetPersistJob?.cancel()
        audioOffsetPersistJob =
            viewModelScope.launch {
                delay(AUDIO_OFFSET_PERSIST_DEBOUNCE_MS)
                settingsMutex.withLock {
                    flushPendingAudioOffsetLocked(core)
                }
            }
    }

    private suspend fun flushPendingAudioOffsetLocked(core: ButterfinClient) {
        val targetOffset = pendingAudioOffsetMs ?: return
        pendingAudioOffsetMs = null
        audioOffsetPersistJob = null
        try {
            val persisted = withContext(Dispatchers.IO) { core.setAudioOffsetMs(targetOffset) }
            if (pendingSettingUpdates == 1 && pendingAudioOffsetMs == null) {
                updateSettings { persisted }
            }
        } catch (t: Throwable) {
            val e = t.asCoreErrorOrRethrow()
            reloadSettingsAfterError(core, e)
        } finally {
            pendingSettingUpdates -= 1
        }
    }

    private fun setAudioNormalizationMode(mode: AudioNormalizationMode) =
        updateSetting(
            isUnchanged = { it.audioNormalizationMode == mode },
            optimistic = { it.copy(audioNormalizationMode = mode) },
            persist = { it.setAudioNormalizationMode(mode) },
        )

    private fun setTimeFormat(format: TimeFormatPreference) =
        updateSetting(
            isUnchanged = { it.timeFormat == format },
            optimistic = { it.copy(timeFormat = format) },
            persist = { it.setTimeFormat(format) },
        )

    private fun setDateFormat(format: DateFormatPreference) =
        updateSetting(
            isUnchanged = { it.dateFormat == format },
            optimistic = { it.copy(dateFormat = format) },
            persist = { it.setDateFormat(format) },
        )

    private fun updateSetting(
        isUnchanged: (AppSettings) -> Boolean,
        optimistic: (AppSettings) -> AppSettings,
        persist: (ButterfinClient) -> AppSettings,
        onPersisted: ((AppSettings) -> Unit)? = null,
    ) {
        val core = client ?: return
        if (isUnchanged(_state.value.settings)) return
        updateSettings(optimistic)
        pendingSettingUpdates += 1
        viewModelScope.launch {
            settingsMutex.withLock {
                audioOffsetPersistJob?.cancel()
                audioOffsetPersistJob = null
                flushPendingAudioOffsetLocked(core)
                try {
                    val persisted = withContext(Dispatchers.IO) { persist(core) }
                    if (pendingSettingUpdates == 1) {
                        updateSettings { persisted }
                    }
                    onPersisted?.invoke(persisted)
                } catch (t: Throwable) {
                    val e = t.asCoreErrorOrRethrow()
                    reloadSettingsAfterError(core, e)
                } finally {
                    pendingSettingUpdates -= 1
                }
            }
        }
    }

    private suspend fun reloadSettingsAfterError(
        core: ButterfinClient,
        error: Throwable,
    ) {
        if (pendingSettingUpdates == 1) {
            try {
                val persisted = withContext(Dispatchers.IO) { core.settings() }
                if (pendingSettingUpdates == 1) {
                    updateSettings { persisted }
                }
            } catch (t: Throwable) {
                val reloadError = t.asCoreErrorOrRethrow()
                Log.w(TAG, "Failed to reload settings after error: ${reloadError.displayMessage()}")
            }
        }
        updateReady { it.copy(transientError = error.displayMessage()) }
    }

    private fun discoverServers(userInitiated: Boolean = false) {
        if (_state.value !is AppUiState.SignIn) return
        if (localNetworkPermissionStatus != LocalNetworkPermissionStatus.Granted) {
            updateSignIn {
                it.copy(
                    isDiscovering = false,
                    localNetworkPermission = localNetworkPermissionStatus,
                )
            }
            if (userInitiated || !autoPromptedLocalNetwork) {
                autoPromptedLocalNetwork = true
                _localNetworkPermissionRequests.trySend(
                    localNetworkPermissionStatus == LocalNetworkPermissionStatus.Denied,
                )
            }
            return
        }
        val expectedGeneration = sessionGeneration
        updateSignIn {
            it.copy(
                isDiscovering = true,
                localNetworkPermission = LocalNetworkPermissionStatus.Granted,
            )
        }
        launchSlot(LoadSlot.DISCOVER_SERVERS) {
            val found =
                try {
                    val core = ensureClient()
                    withContext(Dispatchers.IO) {
                        core.discoverServers(collectLocalIpv4BroadcastAddresses())
                    }
                } catch (t: Throwable) {
                    val e = t.asCoreErrorOrRethrow()
                    Log.w(TAG, "Failed to discover servers: ${e.displayMessage()}")
                    if (currentCoroutineContext().isActive && sessionGeneration == expectedGeneration) {
                        updateSignIn { it.copy(isDiscovering = false) }
                    }
                    return@launchSlot
                }
            if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
            updateSignIn {
                it.copy(
                    discoveredServers = found,
                    isDiscovering = false,
                )
            }
        }
    }

    private fun connectServer(serverUrl: String) {
        val current = _state.value as? AppUiState.SignIn ?: return
        if (current.isConnecting || current.isSubmitting || current.removingServerId != null) return
        cancelQuickConnectSlot()
        if (
            localNetworkPermissionStatus != LocalNetworkPermissionStatus.Granted &&
            isLikelyLocalServerInput(serverUrl)
        ) {
            pendingLocalConnectUrl = serverUrl
            updateSignIn {
                it.copy(
                    serverUrl = serverUrl,
                    error = null,
                    localNetworkPermission = localNetworkPermissionStatus,
                )
            }
            autoPromptedLocalNetwork = true
            _localNetworkPermissionRequests.trySend(
                localNetworkPermissionStatus == LocalNetworkPermissionStatus.Denied,
            )
            return
        }
        pendingLocalConnectUrl = null
        val previousServerUrl = current.serverUrl
        val previousUsername = current.username
        val expectedGeneration = sessionGeneration
        updateSignIn {
            it.copy(
                serverUrl = serverUrl,
                isConnecting = true,
                error = null,
            )
        }
        launchSlot(LoadSlot.CONNECT_SERVER) {
            try {
                val core = ensureClient()
                val info = withContext(Dispatchers.IO) { core.connectServer(serverUrl) }
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                cancelSlot(LoadSlot.DISCOVER_SERVERS)
                val preservedUsername =
                    if (
                        previousServerUrl.trim().trimEnd('/').equals(info.serverUrl, ignoreCase = true)
                    ) {
                        previousUsername
                    } else {
                        ""
                    }
                val initialMode =
                    if (info.publicUsers.isNotEmpty() || info.quickConnectEnabled) {
                        SignInAuthMode.Picker
                    } else {
                        SignInAuthMode.Password(username = preservedUsername)
                    }
                updateSignIn {
                    it.copy(
                        serverUrl = info.serverUrl,
                        username = preservedUsername,
                        isDiscovering = false,
                        isConnecting = false,
                        connection = info,
                        authMode = initialMode,
                        error = null,
                    )
                }
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                updateSignIn {
                    it.copy(
                        serverUrl = serverUrl,
                        isConnecting = false,
                        error = e.displayMessage(),
                    )
                }
            }
        }
    }

    private fun handleSignInBack() {
        val current = _state.value as? AppUiState.SignIn ?: return
        if (current.connection == null || current.isSubmitting) return
        when (current.authMode) {
            SignInAuthMode.Picker -> changeServer()
            is SignInAuthMode.QuickConnect -> cancelQuickConnect()
            is SignInAuthMode.Password -> backToPicker()
        }
    }

    private fun changeServer() {
        pendingLocalConnectUrl = null
        cancelSlot(LoadSlot.CONNECT_SERVER)
        cancelQuickConnectSlot()
        cancelSlot(LoadSlot.SIGN_IN)
        val current = _state.value as? AppUiState.SignIn ?: return
        val shouldDiscover = current.discoveredServers.isEmpty() && !current.isDiscovering
        updateSignIn {
            it.copy(
                connection = null,
                authMode = SignInAuthMode.Picker,
                isConnecting = false,
                isSubmitting = false,
                error = null,
            )
        }
        if (shouldDiscover) {
            discoverServers()
        }
    }

    private fun selectPublicUser(user: PublicUser) {
        cancelQuickConnectSlot()
        updateSignIn {
            it.copy(
                authMode =
                    SignInAuthMode.Password(
                        username = user.name,
                        selectedUser = user,
                    ),
                error = null,
            )
        }
    }

    private fun usePasswordSignIn() {
        cancelQuickConnectSlot()
        updateSignIn {
            it.copy(
                authMode =
                    SignInAuthMode.Password(
                        username = it.username,
                        selectedUser = null,
                    ),
                error = null,
            )
        }
    }

    private fun backToPicker() {
        cancelQuickConnectSlot()
        cancelSlot(LoadSlot.SIGN_IN)
        val current = _state.value as? AppUiState.SignIn ?: return
        if (current.hasAccountChoices) {
            updateSignIn {
                it.copy(
                    authMode = SignInAuthMode.Picker,
                    isSubmitting = false,
                    error = null,
                )
            }
        } else {
            changeServer()
        }
    }

    private fun startQuickConnect() {
        val current = _state.value as? AppUiState.SignIn ?: return
        val connection = current.connection ?: return
        if (!connection.quickConnectEnabled || current.isSubmitting) return
        val serverUrl = connection.serverUrl
        val expectedGeneration = sessionGeneration
        val initialSettings = _state.value.settings
        activeQuickConnectPoll = null
        updateSignIn {
            it.copy(
                authMode = SignInAuthMode.QuickConnect(isStarting = true),
                isSubmitting = false,
                error = null,
            )
        }
        launchSlot(LoadSlot.QUICK_CONNECT) {
            try {
                val hadClient = client != null
                val core = ensureClient()
                val qcSession =
                    withContext(Dispatchers.IO) {
                        core.initiateQuickConnect(serverUrl)
                    }
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                val budget =
                    QuickConnectPollBudget(
                        serverUrl = serverUrl,
                        secret = qcSession.secret,
                        startedAtMs = SystemClock.elapsedRealtime(),
                        hadClient = hadClient,
                        initialSettings = initialSettings,
                    )
                activeQuickConnectPoll = budget
                updateSignIn { state ->
                    if (state.connection?.serverUrl != serverUrl || state.authMode !is SignInAuthMode.QuickConnect) {
                        state
                    } else {
                        state.copy(
                            authMode = SignInAuthMode.QuickConnect(session = qcSession),
                            error = null,
                        )
                    }
                }
                if (!isAppForegrounded) return@launchSlot
                pollQuickConnectLoop(
                    core = core,
                    serverUrl = serverUrl,
                    qcSession = qcSession,
                    budget = budget,
                    expectedGeneration = expectedGeneration,
                    pollImmediately = false,
                )
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                failQuickConnect(serverUrl, e.displayMessage())
            }
        }
    }

    private fun pauseQuickConnectPolling() {
        val signIn = _state.value as? AppUiState.SignIn ?: return
        val mode = signIn.authMode as? SignInAuthMode.QuickConnect ?: return
        if (mode.isCompleting || mode.isStarting || mode.isExpired || mode.session == null) return
        cancelSlot(LoadSlot.QUICK_CONNECT)
    }

    private fun resumeQuickConnectPolling() {
        if (!isAppForegrounded) return
        val signIn = _state.value as? AppUiState.SignIn ?: return
        val serverUrl = signIn.connection?.serverUrl ?: return
        val mode = signIn.authMode as? SignInAuthMode.QuickConnect ?: return
        val qcSession = mode.session ?: return
        if (mode.isStarting || mode.isCompleting || mode.isExpired) return
        if (jobs[LoadSlot.QUICK_CONNECT]?.isActive == true) return
        val expectedGeneration = sessionGeneration
        val budget =
            activeQuickConnectPoll?.takeIf {
                it.serverUrl == serverUrl && it.secret == qcSession.secret
            } ?: QuickConnectPollBudget(
                serverUrl = serverUrl,
                secret = qcSession.secret,
                startedAtMs = SystemClock.elapsedRealtime(),
                hadClient = client != null,
                initialSettings = signIn.settings,
            ).also { activeQuickConnectPoll = it }
        val elapsedMs = (SystemClock.elapsedRealtime() - budget.startedAtMs).coerceAtLeast(0L)
        if (isQuickConnectPollExhausted(budget.attempts, elapsedMs)) {
            markQuickConnectExpired(serverUrl, qcSession)
            return
        }
        launchSlot(LoadSlot.QUICK_CONNECT) {
            try {
                val core = ensureClient()
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration || !isAppForegrounded) {
                    return@launchSlot
                }
                pollQuickConnectLoop(
                    core = core,
                    serverUrl = serverUrl,
                    qcSession = qcSession,
                    budget = budget,
                    expectedGeneration = expectedGeneration,
                    pollImmediately = true,
                )
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                failQuickConnect(serverUrl, e.displayMessage())
            }
        }
    }

    private fun failQuickConnect(
        serverUrl: String,
        message: String,
    ) {
        activeQuickConnectPoll = null
        updateSignIn { state ->
            if (state.connection?.serverUrl != serverUrl || state.authMode !is SignInAuthMode.QuickConnect) {
                state
            } else {
                state.copy(
                    authMode = SignInAuthMode.QuickConnect(),
                    isSubmitting = false,
                    error = message,
                )
            }
        }
    }

    private suspend fun pollQuickConnectLoop(
        core: ButterfinClient,
        serverUrl: String,
        qcSession: QuickConnectSession,
        budget: QuickConnectPollBudget,
        expectedGeneration: Long,
        pollImmediately: Boolean,
    ) {
        var firstPoll = pollImmediately
        var consecutivePollErrors = 0
        while (currentCoroutineContext().isActive && sessionGeneration == expectedGeneration && isAppForegrounded) {
            val elapsedBeforeDelayMs = (SystemClock.elapsedRealtime() - budget.startedAtMs).coerceAtLeast(0L)
            if (isQuickConnectPollExhausted(budget.attempts, elapsedBeforeDelayMs)) {
                markQuickConnectExpired(serverUrl, qcSession)
                return
            }
            if (!firstPoll) {
                delay(QUICK_CONNECT_POLL_INTERVAL_MS)
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration || !isAppForegrounded) {
                    return
                }
                val elapsedAfterDelayMs = (SystemClock.elapsedRealtime() - budget.startedAtMs).coerceAtLeast(0L)
                if (isQuickConnectPollExhausted(budget.attempts, elapsedAfterDelayMs)) {
                    markQuickConnectExpired(serverUrl, qcSession)
                    return
                }
            }
            firstPoll = false
            budget.attempts += 1
            val status =
                try {
                    withContext(Dispatchers.IO) {
                        core.pollQuickConnect(serverUrl, qcSession.secret)
                    }
                } catch (t: Throwable) {
                    val e = t.asCoreErrorOrRethrow()
                    if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return
                    val retryable =
                        (e as? ButterfinException)?.isTransientQuickConnectError() == true &&
                            ++consecutivePollErrors < QUICK_CONNECT_MAX_CONSECUTIVE_ERRORS
                    if (!retryable) {
                        activeQuickConnectPoll = null
                    }
                    updateSignIn { state ->
                        if (state.connection?.serverUrl != serverUrl || state.authMode !is SignInAuthMode.QuickConnect) {
                            state
                        } else if (retryable) {
                            state.copy(error = e.displayMessage())
                        } else {
                            state.copy(
                                authMode = SignInAuthMode.QuickConnect(),
                                isSubmitting = false,
                                error = e.displayMessage(),
                            )
                        }
                    }
                    if (!retryable) return
                    continue
                }
            if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return
            when (status) {
                QuickConnectStatus.PENDING -> {
                    consecutivePollErrors = 0
                    updateSignIn { state ->
                        if (
                            state.error != null &&
                            state.connection?.serverUrl == serverUrl &&
                            state.authMode is SignInAuthMode.QuickConnect
                        ) {
                            state.copy(error = null)
                        } else {
                            state
                        }
                    }
                }

                QuickConnectStatus.EXPIRED -> {
                    consecutivePollErrors = 0
                    markQuickConnectExpired(serverUrl, qcSession)
                    return
                }

                QuickConnectStatus.AUTHORIZED -> {
                    consecutivePollErrors = 0
                    val stillQuickConnect =
                        (_state.value as? AppUiState.SignIn)?.let {
                            it.connection?.serverUrl == serverUrl && it.authMode is SignInAuthMode.QuickConnect
                        } == true
                    if (!stillQuickConnect) return
                    activeQuickConnectPoll = null
                    updateSignIn { state ->
                        if (state.connection?.serverUrl != serverUrl || state.authMode !is SignInAuthMode.QuickConnect) {
                            state
                        } else {
                            state.copy(
                                authMode =
                                    SignInAuthMode.QuickConnect(
                                        session = qcSession,
                                        isCompleting = true,
                                    ),
                                isSubmitting = true,
                                error = null,
                            )
                        }
                    }
                    val completed =
                        withAllPrefLocks {
                            if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                                return@withAllPrefLocks null
                            }
                            val session =
                                withContext(Dispatchers.IO) {
                                    core.completeQuickConnect(serverUrl, qcSession.secret)
                                }
                            session to
                                invalidateSessionState(
                                    exceptSlot = LoadSlot.QUICK_CONNECT,
                                    clearDownloads = true,
                                )
                        } ?: return
                    val (session, nextGeneration) = completed
                    finishSignIn(
                        core = core,
                        hadClient = budget.hadClient,
                        initialSettings = budget.initialSettings,
                        session = session,
                        expectedGeneration = nextGeneration,
                        currentSlot = LoadSlot.QUICK_CONNECT,
                    )
                    return
                }
            }
        }
    }

    private fun markQuickConnectExpired(
        serverUrl: String,
        qcSession: QuickConnectSession,
    ) {
        activeQuickConnectPoll = null
        updateSignIn { state ->
            if (state.connection?.serverUrl != serverUrl || state.authMode !is SignInAuthMode.QuickConnect) {
                state
            } else {
                state.copy(
                    authMode =
                        SignInAuthMode.QuickConnect(
                            session = qcSession,
                            isExpired = true,
                        ),
                    error = null,
                )
            }
        }
    }

    private fun cancelQuickConnect() {
        cancelQuickConnectSlot()
        updateSignIn {
            it.copy(
                authMode = SignInAuthMode.Picker,
                isSubmitting = false,
                error = null,
            )
        }
    }

    private fun signIn(
        serverUrl: String,
        username: String,
        password: String,
    ) {
        val current = _state.value as? AppUiState.SignIn
        if (current?.isSubmitting == true) return
        cancelSlot(LoadSlot.DISCOVER_SERVERS)
        cancelSlot(LoadSlot.CONNECT_SERVER)
        cancelQuickConnectSlot()
        val expectedGeneration = sessionGeneration
        val initialSettings = _state.value.settings
        val base =
            current ?: AppUiState.SignIn(
                localNetworkPermission = localNetworkPermissionStatus,
                settings = initialSettings,
            )
        val updatedAuthMode =
            (base.authMode as? SignInAuthMode.Password)
                ?.copy(username = username)
                ?: base.authMode
        _state.value =
            base.copy(
                serverUrl = serverUrl,
                username = username,
                authMode = updatedAuthMode,
                isDiscovering = false,
                isConnecting = false,
                isSubmitting = true,
                error = null,
            )
        launchSlot(LoadSlot.SIGN_IN) {
            try {
                val hadClient = client != null
                val core = ensureClient()
                val signedIn =
                    withAllPrefLocks {
                        if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                            return@withAllPrefLocks null
                        }
                        val session =
                            withContext(Dispatchers.IO) {
                                core.signIn(serverUrl, username, password)
                            }
                        session to
                            invalidateSessionState(
                                exceptSlot = LoadSlot.SIGN_IN,
                                clearDownloads = true,
                            )
                    } ?: return@launchSlot
                val (session, nextGeneration) = signedIn
                finishSignIn(
                    core = core,
                    hadClient = hadClient,
                    initialSettings = initialSettings,
                    session = session,
                    expectedGeneration = nextGeneration,
                    currentSlot = LoadSlot.SIGN_IN,
                )
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                updateSignIn {
                    val passwordMode =
                        (it.authMode as? SignInAuthMode.Password)
                            ?.copy(username = username)
                            ?: it.authMode
                    it.copy(
                        serverUrl = serverUrl,
                        username = username,
                        authMode = passwordMode,
                        isSubmitting = false,
                        error = e.displayMessage(),
                    )
                }
            }
        }
    }

    private suspend fun enterReadySession(
        core: ButterfinClient,
        session: SessionSummary,
        activeSettings: AppSettings,
        currentSlot: LoadSlot?,
        expectedGeneration: Long,
        recheckEndpointFirst: Boolean = false,
    ) {
        val cacheSnapshot =
            withContext(Dispatchers.IO) {
                readReadySessionCachesOnIo(core)
            }
        if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
            return
        }
        if (currentSlot != null) {
            jobs.remove(currentSlot)
        }
        confirmedHomeLayout = cacheSnapshot.homeLayout
        _state.value =
            AppUiState.Ready(
                buildReadyState(
                    session = session,
                    activeSettings = activeSettings,
                    savedServers = cacheSnapshot.savedServers,
                    cachedHome = cacheSnapshot.cachedHome,
                    cacheError = cacheSnapshot.cacheError,
                    savedLibraryPrefs = cacheSnapshot.libraryPrefs,
                    savedHomeLayout = cacheSnapshot.homeLayout,
                ),
            )
        refreshHome(
            clearError = cacheSnapshot.cacheError == null,
            recheckEndpointFirst = recheckEndpointFirst && session.hasDualEndpoints(),
        )
        syncRemoteReceiver()
        if (!isTvProfile) {
            runtime.downloadCoordinator.onAppStarted()
            consumePendingOpenDownloads()
        }
    }

    private fun openProfilePicker() {
        if (_state.value is AppUiState.ProfilePicker || isSigningOut) return
        val core = client ?: return
        val previousReady = currentReady()
        if (previousReady?.removingServerId != null) return
        pendingLocalConnectUrl = null
        val preservedSettings = _state.value.settings
        val expectedGeneration = sessionGeneration
        launchSlot(LoadSlot.PROFILE_ACTION) {
            try {
                val (accounts, servers) =
                    withContext(Dispatchers.IO) {
                        core.savedAccounts() to core.savedServers()
                    }
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                if (accounts.isEmpty()) {
                    pendingOpenDownloads = false
                    invalidateSessionState(exceptSlot = LoadSlot.PROFILE_ACTION, clearDownloads = true)
                    _state.value =
                        AppUiState.SignIn(
                            serverUrl = previousReady?.session?.serverUrl ?: DEFAULT_SERVER_URL,
                            savedServers = servers,
                            localNetworkPermission = localNetworkPermissionStatus,
                            canCancelToProfiles = false,
                            settings = preservedSettings,
                        )
                    discoverServers()
                    return@launchSlot
                }
                cancelReadyFetchSlots()
                remoteCoordinator.disconnectReceiver()
                val latestReady = (currentReady() ?: previousReady)?.normalizedForSuspend()
                suspendedReadyState = latestReady
                _state.value =
                    AppUiState.ProfilePicker(
                        accounts = accounts,
                        servers = servers,
                        canCancel = latestReady != null,
                        settings = preservedSettings,
                    )
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { it.copy(transientError = e.displayMessage()) }
            }
        }
    }

    private fun cancelProfilePicker() {
        val current = _state.value as? AppUiState.ProfilePicker ?: return
        if (!current.canCancel || current.isBusy || current.pinPrompt?.isVerifying == true) return
        val restored = suspendedReadyState ?: return
        suspendedReadyState = null
        cancelSlot(LoadSlot.PROFILE_ACTION)
        restoreSuspendedReadyState(restored = restored, activeSettings = current.settings)
    }

    private fun selectProfile(accountId: String) {
        val current = _state.value as? AppUiState.ProfilePicker ?: return
        if (current.isBusy || current.pinPrompt?.isVerifying == true) return
        val account = current.accounts.firstOrNull { it.accountId == accountId }
        if (account != null && account.hasPin) {
            _state.value =
                current.copy(
                    error = null,
                    pinPrompt = ProfilePinPrompt(account = account),
                )
            return
        }
        switchProfileWithPin(accountId = accountId, pin = null)
    }

    private fun submitProfilePin(
        accountId: String,
        pin: String,
    ) {
        val current = _state.value as? AppUiState.ProfilePicker ?: return
        val prompt = current.pinPrompt ?: return
        if (prompt.account.accountId != accountId || prompt.isVerifying || current.isBusy) return
        switchProfileWithPin(accountId = accountId, pin = pin)
    }

    private fun dismissProfilePin() {
        val current = _state.value as? AppUiState.ProfilePicker ?: return
        val prompt = current.pinPrompt ?: return
        if (prompt.isVerifying) return
        _state.value = current.copy(pinPrompt = null)
    }

    private fun switchProfileWithPin(
        accountId: String,
        pin: String?,
    ) {
        val core = client ?: return
        val current = _state.value as? AppUiState.ProfilePicker ?: return
        val expectedGeneration = sessionGeneration
        val preservedSettings = current.settings
        _state.value =
            if (pin != null) {
                current.copy(
                    error = null,
                    pinPrompt = current.pinPrompt?.copy(isVerifying = true, error = null),
                )
            } else {
                current.copy(isBusy = true, error = null, pinPrompt = null)
            }
        launchSlot(LoadSlot.PROFILE_ACTION) {
            try {
                if (pin != null) {
                    val verified =
                        withContext(Dispatchers.IO) {
                            core.verifyAccountPin(accountId, pin)
                        }
                    if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                    if (!verified) {
                        val incorrect = localizedString(R.string.pin_error_incorrect)
                        updateProfilePicker { picker ->
                            picker.copy(
                                isBusy = false,
                                pinPrompt =
                                    picker.pinPrompt?.copy(
                                        isVerifying = false,
                                        error = incorrect,
                                        errorNonce = picker.pinPrompt.errorNonce + 1,
                                    ),
                            )
                        }
                        return@launchSlot
                    }
                }
                val switched =
                    withAllPrefLocks {
                        if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                            return@withAllPrefLocks null
                        }
                        val session =
                            withContext(Dispatchers.IO) {
                                core.switchAccountWithPin(accountId, pin)
                            }
                        session to
                            invalidateSessionState(
                                exceptSlot = LoadSlot.PROFILE_ACTION,
                                clearDownloads = true,
                            )
                    } ?: return@launchSlot
                val (session, nextGeneration) = switched
                enterReadySession(
                    core = core,
                    session = session,
                    activeSettings = preservedSettings,
                    currentSlot = LoadSlot.PROFILE_ACTION,
                    expectedGeneration = nextGeneration,
                    recheckEndpointFirst = true,
                )
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                if (pin != null) {
                    val errorMessage =
                        if (e is ButterfinException.Auth) {
                            localizedString(R.string.pin_error_incorrect)
                        } else {
                            e.displayMessage()
                        }
                    updateProfilePicker { picker ->
                        picker.copy(
                            isBusy = false,
                            pinPrompt =
                                picker.pinPrompt?.copy(
                                    isVerifying = false,
                                    error = errorMessage,
                                    errorNonce = picker.pinPrompt.errorNonce + 1,
                                ),
                        )
                    }
                } else if (e is ButterfinException.Auth) {
                    updateProfilePicker { picker ->
                        val targetAccount = picker.accounts.firstOrNull { it.accountId == accountId }
                        if (targetAccount != null) {
                            picker.copy(
                                isBusy = false,
                                error = null,
                                pinPrompt = ProfilePinPrompt(account = targetAccount.copy(hasPin = true)),
                            )
                        } else {
                            picker.copy(isBusy = false, error = e.displayMessage())
                        }
                    }
                } else {
                    updateProfilePicker { it.copy(isBusy = false, error = e.displayMessage()) }
                }
            }
        }
    }

    private fun recoverForgottenPin(accountId: String) {
        if (isSigningOut) return
        val core = client ?: return
        when (val current = _state.value) {
            is AppUiState.ProfilePicker -> {
                if (current.isBusy || current.pinPrompt?.isVerifying == true) return
                val account =
                    current.pinPrompt?.account?.takeIf { it.accountId == accountId }
                        ?: current.accounts.firstOrNull { it.accountId == accountId }
                        ?: return
                cancelSlot(LoadSlot.PROFILE_ACTION)
                signInOrigin = SignInOrigin.ProfilePicker
                openPinRecoverySignIn(
                    core = core,
                    serverUrl = account.serverUrl,
                    userId = account.userId,
                    username = account.username,
                    initialSavedServers = current.servers,
                    loadSavedServers = false,
                    preservedSettings = current.settings,
                )
            }

            is AppUiState.Ready -> {
                val ready = current.ready
                if (ready.accountPin?.isVerifying == true || ready.session.accountId != accountId) return
                cancelReadyFetchSlots()
                remoteCoordinator.disconnectReceiver()
                suspendedReadyState = ready.normalizedForSuspend()
                signInOrigin = SignInOrigin.Ready
                openPinRecoverySignIn(
                    core = core,
                    serverUrl = ready.session.serverUrl,
                    userId = ready.session.userId,
                    username = ready.session.username,
                    initialSavedServers = emptyList(),
                    loadSavedServers = true,
                    preservedSettings = ready.settings,
                )
            }

            is AppUiState.Booting,
            is AppUiState.SignIn,
            -> Unit
        }
    }

    private fun openPinRecoverySignIn(
        core: ButterfinClient,
        serverUrl: String,
        userId: String,
        username: String,
        initialSavedServers: List<SavedServer>,
        loadSavedServers: Boolean,
        preservedSettings: AppSettings,
    ) {
        val expectedGeneration = sessionGeneration
        _state.value =
            AppUiState.SignIn(
                serverUrl = serverUrl,
                username = username,
                savedServers = initialSavedServers,
                localNetworkPermission = localNetworkPermissionStatus,
                isConnecting = true,
                canCancelToProfiles = true,
                settings = preservedSettings,
            )
        launchSlot(LoadSlot.CONNECT_SERVER) {
            val (servers, connectionResult) =
                withContext(Dispatchers.IO) {
                    val loadedServers =
                        if (loadSavedServers) {
                            try {
                                core.savedServers()
                            } catch (t: Throwable) {
                                t.asCoreErrorOrRethrow()
                                emptyList()
                            }
                        } else {
                            initialSavedServers
                        }
                    val connected =
                        try {
                            Result.success(core.connectServer(serverUrl))
                        } catch (t: Throwable) {
                            Result.failure(t.asCoreErrorOrRethrow())
                        }
                    loadedServers to connected
                }
            if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
            val connectionInfo = connectionResult.getOrNull()
            if (connectionInfo != null) {
                val matchedPublicUser =
                    connectionInfo.publicUsers.firstOrNull {
                        it.id == userId || it.name.equals(username, ignoreCase = true)
                    }
                _state.value =
                    AppUiState.SignIn(
                        serverUrl = connectionInfo.serverUrl,
                        username = username,
                        savedServers = servers,
                        localNetworkPermission = localNetworkPermissionStatus,
                        connection = connectionInfo,
                        authMode =
                            SignInAuthMode.Password(
                                username = username,
                                selectedUser = matchedPublicUser,
                            ),
                        isConnecting = false,
                        canCancelToProfiles = true,
                        settings = preservedSettings,
                    )
            } else {
                val errorMessage = connectionResult.exceptionOrNull()?.displayMessage()
                _state.value =
                    AppUiState.SignIn(
                        serverUrl = serverUrl,
                        username = username,
                        savedServers = servers,
                        localNetworkPermission = localNetworkPermissionStatus,
                        isConnecting = false,
                        canCancelToProfiles = true,
                        error = errorMessage,
                        settings = preservedSettings,
                    )
                discoverServers()
            }
        }
    }

    private fun startAccountPinFlow(flow: AccountPinFlow) {
        val ready = currentReady() ?: return
        if (ready.accountPin?.isVerifying == true) return
        val initialStep =
            when (flow) {
                AccountPinFlow.Set -> AccountPinStep.EnterNew
                AccountPinFlow.Change -> AccountPinStep.VerifyCurrent
                AccountPinFlow.Remove -> AccountPinStep.VerifyCurrent
            }
        updateReady {
            it.copy(
                accountPin =
                    AccountPinState(
                        flow = flow,
                        step = initialStep,
                    ),
            )
        }
    }

    private fun dismissAccountPinFlow() {
        val pinState = currentReady()?.accountPin ?: return
        if (pinState.isVerifying) return
        cancelSlot(LoadSlot.ACCOUNT_PIN)
        updateReady { it.copy(accountPin = null) }
    }

    private fun submitAccountPin(pin: String) {
        val core = client ?: return
        val ready = currentReady() ?: return
        val pinState = ready.accountPin ?: return
        if (pinState.isVerifying) return
        val accountId = ready.session.accountId
        val expectedGeneration = sessionGeneration
        val mismatchError = localizedString(R.string.pin_error_mismatch)

        when (val outcome = resolveAccountPinStep(pinState, pin, mismatchError)) {
            is AccountPinStepOutcome.Updated -> {
                updateReady { it.copy(accountPin = outcome.nextState) }
            }

            is AccountPinStepOutcome.PersistPin -> {
                updateReady { it.copy(accountPin = pinState.copy(isVerifying = true, error = null)) }
                launchSlot(LoadSlot.ACCOUNT_PIN) {
                    try {
                        withContext(Dispatchers.IO) {
                            core.setAccountPin(accountId, outcome.pin)
                        }
                        if (!currentCoroutineContext().isActive ||
                            sessionGeneration != expectedGeneration ||
                            currentReady()?.session?.accountId != accountId
                        ) {
                            return@launchSlot
                        }
                        updateReady {
                            it.copy(
                                session = it.session.copy(hasPin = true),
                                accountPin = null,
                            )
                        }
                    } catch (t: Throwable) {
                        val e = t.asCoreErrorOrRethrow()
                        if (!currentCoroutineContext().isActive ||
                            sessionGeneration != expectedGeneration ||
                            currentReady()?.session?.accountId != accountId
                        ) {
                            return@launchSlot
                        }
                        updateReady { current ->
                            current.copy(
                                accountPin =
                                    current.accountPin?.copy(
                                        isVerifying = false,
                                        error = e.displayMessage(),
                                        errorNonce = current.accountPin.errorNonce + 1,
                                    ),
                            )
                        }
                    }
                }
            }

            is AccountPinStepOutcome.VerifyCurrentPin -> {
                updateReady { it.copy(accountPin = pinState.copy(isVerifying = true, error = null)) }
                launchSlot(LoadSlot.ACCOUNT_PIN) {
                    try {
                        when (pinState.flow) {
                            AccountPinFlow.Remove -> {
                                withContext(Dispatchers.IO) {
                                    core.clearAccountPin(accountId, outcome.pin)
                                }
                                if (!currentCoroutineContext().isActive ||
                                    sessionGeneration != expectedGeneration ||
                                    currentReady()?.session?.accountId != accountId
                                ) {
                                    return@launchSlot
                                }
                                updateReady {
                                    it.copy(
                                        session = it.session.copy(hasPin = false),
                                        accountPin = null,
                                    )
                                }
                            }

                            AccountPinFlow.Change -> {
                                val verified =
                                    withContext(Dispatchers.IO) {
                                        core.verifyAccountPin(accountId, outcome.pin)
                                    }
                                if (!currentCoroutineContext().isActive ||
                                    sessionGeneration != expectedGeneration ||
                                    currentReady()?.session?.accountId != accountId
                                ) {
                                    return@launchSlot
                                }
                                if (verified) {
                                    updateReady { current ->
                                        current.copy(
                                            accountPin =
                                                current.accountPin?.copy(
                                                    step = AccountPinStep.EnterNew,
                                                    isVerifying = false,
                                                    error = null,
                                                ),
                                        )
                                    }
                                } else {
                                    val incorrect = localizedString(R.string.pin_error_incorrect)
                                    updateReady { current ->
                                        current.copy(
                                            accountPin =
                                                current.accountPin?.copy(
                                                    isVerifying = false,
                                                    error = incorrect,
                                                    errorNonce = current.accountPin.errorNonce + 1,
                                                ),
                                        )
                                    }
                                }
                            }

                            AccountPinFlow.Set -> {
                                updateReady { current ->
                                    current.copy(
                                        accountPin =
                                            current.accountPin?.copy(
                                                step = AccountPinStep.EnterNew,
                                                isVerifying = false,
                                                error = null,
                                            ),
                                    )
                                }
                            }
                        }
                    } catch (t: Throwable) {
                        val e = t.asCoreErrorOrRethrow()
                        if (!currentCoroutineContext().isActive ||
                            sessionGeneration != expectedGeneration ||
                            currentReady()?.session?.accountId != accountId
                        ) {
                            return@launchSlot
                        }
                        val errorMessage =
                            if (e is ButterfinException.Auth) {
                                localizedString(R.string.pin_error_incorrect)
                            } else {
                                e.displayMessage()
                            }
                        updateReady { current ->
                            current.copy(
                                accountPin =
                                    current.accountPin?.copy(
                                        isVerifying = false,
                                        error = errorMessage,
                                        errorNonce = current.accountPin.errorNonce + 1,
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun removeProfile(accountId: String) {
        val core = client ?: return
        val current = _state.value as? AppUiState.ProfilePicker ?: return
        if (current.isBusy || current.pinPrompt?.isVerifying == true) return
        val expectedGeneration = sessionGeneration
        val preservedSettings = current.settings
        _state.value = current.copy(isBusy = true, error = null)
        launchSlot(LoadSlot.PROFILE_ACTION) {
            try {
                val removed =
                    withAllPrefLocks {
                        if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                            return@withAllPrefLocks null
                        }
                        val (accounts, servers) =
                            withContext(Dispatchers.IO) {
                                core.removeAccount(accountId)
                                core.savedAccounts() to core.savedServers()
                            }
                        val activeSuspendedId = suspendedReadyState?.session?.accountId
                        val activeStillPresent =
                            activeSuspendedId != null &&
                                accounts.any { it.accountId == activeSuspendedId }
                        val nextGeneration =
                            if (activeSuspendedId != null && !activeStillPresent) {
                                pendingOpenDownloads = false
                                invalidateSessionState(
                                    exceptSlot = LoadSlot.PROFILE_ACTION,
                                    clearDownloads = true,
                                )
                            } else {
                                expectedGeneration
                            }
                        Triple(accounts, servers, nextGeneration)
                    } ?: return@launchSlot
                val (accounts, servers, nextGeneration) = removed
                if (!currentCoroutineContext().isActive || sessionGeneration != nextGeneration) return@launchSlot
                val activeStillPresent =
                    suspendedReadyState?.session?.accountId?.let { suspendedId ->
                        accounts.any { it.accountId == suspendedId }
                    } == true
                if (accounts.isEmpty()) {
                    suspendedReadyState = null
                    refreshHomeOnResume = false
                    signInOrigin = SignInOrigin.ColdStart
                    _state.value =
                        AppUiState.SignIn(
                            savedServers = servers,
                            localNetworkPermission = localNetworkPermissionStatus,
                            canCancelToProfiles = false,
                            settings = preservedSettings,
                        )
                    discoverServers()
                } else {
                    _state.value =
                        AppUiState.ProfilePicker(
                            accounts = accounts,
                            servers = servers,
                            isBusy = false,
                            error = null,
                            canCancel = activeStillPresent,
                            settings = preservedSettings,
                        )
                }
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                updateProfilePicker { it.copy(isBusy = false, error = e.displayMessage()) }
            }
        }
    }

    private fun openAddAccount(prefillServerUrl: Boolean = true) {
        if (isSigningOut) return
        pendingLocalConnectUrl = null
        when (val current = _state.value) {
            is AppUiState.ProfilePicker -> {
                if (current.isBusy || current.pinPrompt?.isVerifying == true) return
                cancelSlot(LoadSlot.PROFILE_ACTION)
                signInOrigin = SignInOrigin.ProfilePicker
                _state.value =
                    AppUiState.SignIn(
                        serverUrl =
                            if (prefillServerUrl) {
                                current.servers.firstOrNull()?.serverUrl ?: DEFAULT_SERVER_URL
                            } else {
                                DEFAULT_SERVER_URL
                            },
                        savedServers = current.servers,
                        localNetworkPermission = localNetworkPermissionStatus,
                        canCancelToProfiles = true,
                        settings = current.settings,
                    )
                discoverServers()
            }

            is AppUiState.Ready -> {
                val core = client ?: return
                val ready = current.ready
                if (ready.removingServerId != null) return
                val expectedGeneration = sessionGeneration
                launchSlot(LoadSlot.PROFILE_ACTION) {
                    val servers =
                        try {
                            withContext(Dispatchers.IO) { core.savedServers() }
                        } catch (t: Throwable) {
                            val e = t.asCoreErrorOrRethrow()
                            Log.w(TAG, "Failed to load saved servers: ${e.displayMessage()}")
                            emptyList()
                        }
                    if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                        return@launchSlot
                    }
                    cancelReadyFetchSlots()
                    remoteCoordinator.disconnectReceiver()
                    val latestReady = (currentReady() ?: ready).normalizedForSuspend()
                    suspendedReadyState = latestReady
                    signInOrigin = SignInOrigin.Ready
                    _state.value =
                        AppUiState.SignIn(
                            serverUrl =
                                if (prefillServerUrl) {
                                    latestReady.session.serverUrl
                                } else {
                                    DEFAULT_SERVER_URL
                                },
                            savedServers = servers,
                            localNetworkPermission = localNetworkPermissionStatus,
                            canCancelToProfiles = true,
                            settings = latestReady.settings,
                        )
                    discoverServers()
                }
            }

            is AppUiState.Booting,
            is AppUiState.SignIn,
            -> Unit
        }
    }

    private fun cancelAddAccount() {
        val current = _state.value as? AppUiState.SignIn ?: return
        if (!canCancelSignInToProfiles(current)) return
        pendingLocalConnectUrl = null
        cancelSlot(LoadSlot.DISCOVER_SERVERS)
        cancelSlot(LoadSlot.CONNECT_SERVER)
        cancelQuickConnectSlot()
        cancelSlot(LoadSlot.SIGN_IN)
        when (signInOrigin) {
            SignInOrigin.Ready -> {
                val restored = suspendedReadyState
                suspendedReadyState = null
                signInOrigin = SignInOrigin.ColdStart
                if (restored != null) {
                    restoreSuspendedReadyState(restored = restored, activeSettings = current.settings)
                } else {
                    refreshHomeOnResume = false
                    reloadProfilePickerOrSignIn(current.settings)
                }
            }

            SignInOrigin.ProfilePicker -> {
                signInOrigin = SignInOrigin.ColdStart
                reloadProfilePickerOrSignIn(current.settings)
            }

            SignInOrigin.ColdStart -> Unit
        }
    }

    private fun restoreSuspendedReadyState(
        restored: ReadyState,
        activeSettings: AppSettings,
    ) {
        val nextReady =
            restored
                .copy(
                    settings = activeSettings,
                    localNetworkPermission = localNetworkPermissionStatus,
                ).reconcileLanguageSettings(
                    confirmedPrefs = confirmedLanguagePrefs,
                    hasPendingUpdates = pendingLanguageUpdates > 0,
                )
        _state.value = AppUiState.Ready(nextReady)
        if (isAppForegrounded) {
            remoteCoordinator.onAppForegrounded(isReady = true)
        } else {
            remoteCoordinator.disconnectReceiver()
        }
        val shouldRefreshHome = refreshHomeOnResume
        refreshHomeOnResume = false
        if (nextReady.home.rails.isEmpty() && nextReady.home.error == null) {
            refreshHome()
        } else if (shouldRefreshHome) {
            refreshHome(silent = true)
        }
        when (val dest = nextReady.currentDestination) {
            AppDestination.Settings -> {
                loadSettingsMetadata()
                if (
                    nextReady.languageSettings.preferences == null ||
                    (pendingLanguageUpdates == 0 && confirmedLanguagePrefs == null)
                ) {
                    loadLanguageSettings()
                }
                loadLibraryScanAvailability()
            }

            AppDestination.Favorites -> {
                if (!nextReady.favorites.hasLoaded || nextReady.favorites.isStale) {
                    loadFavorites(
                        unwatchedOnly = nextReady.favorites.unwatchedOnly,
                        resetFeed = false,
                    )
                }
            }

            is AppDestination.Library -> {
                val activeLib = nextReady.library?.takeIf { it.libraryId == dest.libraryId }
                if (activeLib != null && activeLib.items.isEmpty() && activeLib.error == null) {
                    loadLibrary(activeLib)
                }
                if (activeLib?.filterOptions == null) {
                    ensureLibraryFilterOptions(dest.libraryId)
                }
            }

            is AppDestination.Detail -> {
                if (nextReady.detailById[dest.itemId]?.detail == null) {
                    refreshDetailSilently(dest.itemId)
                }
            }

            is AppDestination.Series -> {
                if (nextReady.seriesById[dest.seriesId]?.overview == null) {
                    refreshSeriesSilently(dest.seriesId)
                }
            }

            is AppDestination.Collection -> {
                if (nextReady.collectionById[dest.collectionId]?.items?.isEmpty() == true) {
                    refreshCollectionSilently(dest.collectionId)
                }
            }

            is AppDestination.Genre -> {
                if (nextReady.genreByName[dest.genre]?.items?.isEmpty() == true) {
                    refreshGenreSilently(dest.genre)
                }
            }

            AppDestination.Home,
            AppDestination.Search,
            AppDestination.Downloads,
            is AppDestination.Player,
            -> Unit
        }
        if (shouldRefreshHome) {
            refreshActiveBackStack(refreshResumableLibrary = true)
        }
        consumePendingOpenDownloads()
    }

    private fun reloadProfilePickerOrSignIn(preservedSettings: AppSettings) {
        val core = client ?: return
        val expectedGeneration = sessionGeneration
        launchSlot(LoadSlot.PROFILE_ACTION) {
            try {
                val (accounts, servers) =
                    withContext(Dispatchers.IO) {
                        core.savedAccounts() to core.savedServers()
                    }
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                if (accounts.isEmpty()) {
                    suspendedReadyState = null
                    refreshHomeOnResume = false
                    _state.value =
                        AppUiState.SignIn(
                            savedServers = servers,
                            localNetworkPermission = localNetworkPermissionStatus,
                            canCancelToProfiles = false,
                            settings = preservedSettings,
                        )
                    discoverServers()
                } else {
                    val canStillCancel =
                        suspendedReadyState != null &&
                            accounts.any { it.accountId == suspendedReadyState?.session?.accountId }
                    if (!canStillCancel) {
                        suspendedReadyState = null
                        refreshHomeOnResume = false
                    }
                    _state.value =
                        AppUiState.ProfilePicker(
                            accounts = accounts,
                            servers = servers,
                            canCancel = canStillCancel,
                            settings = preservedSettings,
                        )
                }
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                updateSignIn { it.copy(error = e.displayMessage()) }
            }
        }
    }

    private fun handleSessionAuthError(
        error: Throwable,
        expectedGeneration: Long,
    ): Boolean {
        if (error !is ButterfinException.Auth) return false
        if (sessionGeneration != expectedGeneration) return true
        val ready = currentReady() ?: return true
        val core = client ?: return true
        val expiredSession = ready.session
        val preservedSettings = ready.settings
        val expiredMessage =
            localizedString(
                R.string.sign_in_session_expired,
                expiredSession.username,
            )
        pendingOpenDownloads = false
        val nextGeneration =
            invalidateSessionState(exceptSlot = LoadSlot.PROFILE_ACTION, clearDownloads = true)
        _state.value =
            AppUiState.SignIn(
                serverUrl = expiredSession.serverUrl,
                username = expiredSession.username,
                localNetworkPermission = localNetworkPermissionStatus,
                isConnecting = true,
                canCancelToProfiles = false,
                error = expiredMessage,
                settings = preservedSettings,
            )
        launchSlot(LoadSlot.PROFILE_ACTION) {
            val (accounts, servers, connectionInfo) =
                withContext(Dispatchers.IO) {
                    val loadedAccounts =
                        try {
                            core.savedAccounts()
                        } catch (t: Throwable) {
                            t.asCoreErrorOrRethrow()
                            emptyList()
                        }
                    val loadedServers =
                        try {
                            core.savedServers()
                        } catch (t: Throwable) {
                            t.asCoreErrorOrRethrow()
                            emptyList()
                        }
                    val connected =
                        try {
                            core.connectServer(expiredSession.serverUrl)
                        } catch (t: Throwable) {
                            t.asCoreErrorOrRethrow()
                            null
                        }
                    Triple(loadedAccounts, loadedServers, connected)
                }
            if (!currentCoroutineContext().isActive || sessionGeneration != nextGeneration) return@launchSlot
            val canCancelToProfiles = accounts.any { it.accountId != expiredSession.accountId }
            signInOrigin =
                if (canCancelToProfiles) {
                    SignInOrigin.ProfilePicker
                } else {
                    SignInOrigin.ColdStart
                }
            val matchedPublicUser =
                connectionInfo?.publicUsers?.firstOrNull {
                    it.id == expiredSession.userId ||
                        it.name.equals(expiredSession.username, ignoreCase = true)
                }
            val initialAuthMode =
                if (connectionInfo != null) {
                    SignInAuthMode.Password(
                        username = expiredSession.username,
                        selectedUser = matchedPublicUser,
                    )
                } else {
                    SignInAuthMode.Picker
                }
            _state.value =
                AppUiState.SignIn(
                    serverUrl = connectionInfo?.serverUrl ?: expiredSession.serverUrl,
                    username = expiredSession.username,
                    savedServers = servers,
                    localNetworkPermission = localNetworkPermissionStatus,
                    connection = connectionInfo,
                    authMode = initialAuthMode,
                    isConnecting = false,
                    canCancelToProfiles = canCancelToProfiles,
                    error = expiredMessage,
                    settings = preservedSettings,
                )
            if (connectionInfo == null) {
                discoverServers()
            }
        }
        return true
    }

    private suspend fun finishSignIn(
        core: ButterfinClient,
        hadClient: Boolean,
        initialSettings: AppSettings,
        session: SessionSummary,
        expectedGeneration: Long,
        currentSlot: LoadSlot,
    ) {
        val activeSettings =
            if (hadClient) {
                _state.value.settings
            } else {
                try {
                    withContext(Dispatchers.IO) { core.settings() }
                } catch (t: Throwable) {
                    val e = t.asCoreErrorOrRethrow()
                    Log.w(TAG, "Failed to load persisted settings during sign-in: ${e.displayMessage()}")
                    initialSettings
                }
            }
        enterReadySession(
            core = core,
            session = session,
            activeSettings = activeSettings,
            currentSlot = currentSlot,
            expectedGeneration = expectedGeneration,
        )
    }

    private fun signOut() {
        val core = client ?: return
        if (isSigningOut) return
        val previous = currentReady()?.session ?: return
        val preservedSettings = _state.value.settings
        isSigningOut = true
        pendingOpenDownloads = false
        val expectedGeneration = invalidateSessionState(exceptSlot = LoadSlot.PROFILE_ACTION)
        launchSlot(LoadSlot.PROFILE_ACTION) {
            try {
                val remaining =
                    withAllPrefLocks {
                        if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                            return@withAllPrefLocks null
                        }
                        val loaded =
                            withContext(Dispatchers.IO) {
                                core.signOut()
                                core.savedAccounts() to core.savedServers()
                            }
                        if (!isTvProfile) {
                            runtime.downloadCoordinator.clearForSignedOut()
                        }
                        cancelAllPrefWrites()
                        loaded
                    } ?: return@launchSlot
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                    return@launchSlot
                }
                val (accounts, servers) = remaining
                if (accounts.isNotEmpty()) {
                    _state.value =
                        AppUiState.ProfilePicker(
                            accounts = accounts,
                            servers = servers,
                            canCancel = false,
                            settings = preservedSettings,
                        )
                } else {
                    signInOrigin = SignInOrigin.ColdStart
                    _state.value =
                        AppUiState.SignIn(
                            serverUrl = previous.serverUrl,
                            username = previous.username,
                            savedServers = servers,
                            localNetworkPermission = localNetworkPermissionStatus,
                            canCancelToProfiles = false,
                            settings = preservedSettings,
                        )
                    discoverServers()
                }
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                    return@launchSlot
                }
                updateReady { it.copy(transientError = e.displayMessage()) }
            } finally {
                isSigningOut = false
            }
        }
    }

    private fun selectNav(nav: NavDestination) {
        cancelSlot(LoadSlot.COLLECTION)
        cancelSlot(LoadSlot.GENRE)
        cancelSlot(LoadSlot.SERIES)
        cancelSlot(LoadSlot.SEASON)
        cancelSlot(LoadSlot.DETAIL)
        cancelSlot(LoadSlot.SEARCH)
        cancelSlot(LoadSlot.PLAYBACK)
        cancelSlot(LoadSlot.REMOTE_SUBTITLES)
        cancelSlot(LoadSlot.ACCOUNT_PIN)
        cancelSlot(LoadSlot.SERVER_ENDPOINTS)
        cancelSlot(LoadSlot.QUICK_CONNECT_AUTHORIZE)
        cancelSlot(LoadSlot.DOWNLOAD_PREPARE)
        if (nav != NavDestination.Settings) {
            pauseLibraryScanPolling()
        }
        when (nav) {
            NavDestination.Home -> {
                updateReady { ready ->
                    ready
                        .copy(
                            backStack = listOf(AppDestination.Home),
                            accountPin = null,
                            serverEndpointsEditor = null,
                            quickConnectAuthorize = QuickConnectAuthorizeState(),
                            contextMenu = null,
                            remoteSubtitleSearch = null,
                            downloadSheet = null,
                            transientError = null,
                        ).pruneOffStackStates()
                }
            }

            NavDestination.Favorites -> {
                val current = currentReady()?.favorites
                val shouldLoad =
                    current == null ||
                        (!current.isLoading && (!current.hasLoaded || current.isStale || current.error != null))
                updateReady { ready ->
                    ready
                        .copy(
                            backStack = listOf(AppDestination.Favorites),
                            accountPin = null,
                            serverEndpointsEditor = null,
                            quickConnectAuthorize = QuickConnectAuthorizeState(),
                            contextMenu = null,
                            remoteSubtitleSearch = null,
                            downloadSheet = null,
                            transientError = null,
                        ).pruneOffStackStates()
                }
                if (shouldLoad) {
                    loadFavorites(
                        unwatchedOnly = current?.unwatchedOnly ?: false,
                        resetFeed = false,
                    )
                }
            }

            NavDestination.Settings -> {
                updateReady { ready ->
                    applyCachedSettingsMetadata(
                        ready
                            .copy(
                                backStack = listOf(AppDestination.Settings),
                                accountPin = null,
                                serverEndpointsEditor = null,
                                quickConnectAuthorize = QuickConnectAuthorizeState(),
                                contextMenu = null,
                                remoteSubtitleSearch = null,
                                downloadSheet = null,
                                transientError = null,
                            ).pruneOffStackStates(),
                    )
                }
                syncActiveSessionSummary()
                loadSettingsMetadata()
                loadLanguageSettings()
                loadLibraryScanAvailability()
            }

            is NavDestination.Library -> {
                val ready = currentReady() ?: return
                if (ready.library?.libraryId != nav.libraryId) {
                    cancelSlot(LoadSlot.LIBRARY)
                    cancelSlot(LoadSlot.LIBRARY_MORE)
                }
                val target = ready.libraryState(nav.libraryId, nav.name)
                updateReady { current ->
                    current
                        .copy(
                            accountPin = null,
                            serverEndpointsEditor = null,
                            quickConnectAuthorize = QuickConnectAuthorizeState(),
                            remoteSubtitleSearch = null,
                        ).openLibrary(
                            libraryId = nav.libraryId,
                            name = nav.name,
                        ).pruneOffStackStates()
                }
                if (target.items.isEmpty()) {
                    loadLibrary(target)
                }
                ensureLibraryFilterOptions(nav.libraryId)
            }
        }
    }

    private fun navigateBack() {
        val ready = currentReady() ?: return
        if (ready.backStack.size <= 1) return
        cancelSlot(LoadSlot.DOWNLOAD_PREPARE)
        when (ready.backStack.last()) {
            is AppDestination.Series -> {
                cancelSlot(LoadSlot.SERIES)
                cancelSlot(LoadSlot.SEASON)
            }

            is AppDestination.Detail -> {
                cancelSlot(LoadSlot.DETAIL)
                cancelSlot(LoadSlot.REMOTE_SUBTITLES)
            }

            is AppDestination.Collection -> {
                cancelSlot(LoadSlot.COLLECTION)
            }

            is AppDestination.Genre -> {
                cancelSlot(LoadSlot.GENRE)
            }

            is AppDestination.Player -> {
                cancelSlot(LoadSlot.PLAYBACK)
                cancelSlot(LoadSlot.REMOTE_SUBTITLES)
            }

            AppDestination.Search -> {
                cancelSlot(LoadSlot.SEARCH)
            }

            AppDestination.Home,
            AppDestination.Favorites,
            is AppDestination.Library,
            AppDestination.Downloads,
            AppDestination.Settings,
            -> Unit
        }
        val poppedPlayer = ready.backStack.last() is AppDestination.Player
        updateReady { current ->
            current
                .copy(
                    backStack = current.backStack.dropLast(1),
                    contextMenu = null,
                    remoteSubtitleSearch = null,
                    downloadSheet = null,
                    transientError = null,
                ).pruneOffStackStates()
        }
        if (poppedPlayer) {
            refreshHome()
            refreshActiveBackStack()
        }
        if (currentReady()?.currentDestination == AppDestination.Settings) {
            loadLibraryScanAvailability()
        }
    }

    private fun authorizeQuickConnect(code: String) {
        val core = client ?: return
        val ready = currentReady() ?: return
        if (ready.quickConnectAuthorize.isSubmitting) return
        val expectedGeneration = sessionGeneration
        val accountId = ready.session.accountId
        updateReady {
            it.copy(
                quickConnectAuthorize = QuickConnectAuthorizeState(isSubmitting = true),
            )
        }
        launchSlot(LoadSlot.QUICK_CONNECT_AUTHORIZE) {
            try {
                val outcome =
                    withContext(Dispatchers.IO) {
                        core.authorizeQuickConnect(code)
                    }
                if (!currentCoroutineContext().isActive ||
                    sessionGeneration != expectedGeneration ||
                    currentReady()?.session?.accountId != accountId
                ) {
                    return@launchSlot
                }
                syncActiveSessionSummaryIfDual()
                val nextState =
                    resolveQuickConnectAuthorizeState(
                        outcome = outcome,
                        invalidCodeMessage = localizedString(R.string.settings_quick_connect_error_invalid),
                        disabledMessage = localizedString(R.string.settings_quick_connect_error_disabled),
                    )
                updateReady { current ->
                    current.copy(quickConnectAuthorize = nextState)
                }
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                if (!currentCoroutineContext().isActive ||
                    sessionGeneration != expectedGeneration ||
                    currentReady()?.session?.accountId != accountId
                ) {
                    return@launchSlot
                }
                updateReady { current ->
                    current.copy(
                        quickConnectAuthorize = QuickConnectAuthorizeState(error = e.displayMessage()),
                    )
                }
            }
        }
    }

    private fun resetQuickConnectAuthorize() {
        cancelSlot(LoadSlot.QUICK_CONNECT_AUTHORIZE)
        updateReady { current ->
            if (current.quickConnectAuthorize == QuickConnectAuthorizeState()) {
                current
            } else {
                current.copy(quickConnectAuthorize = QuickConnectAuthorizeState())
            }
        }
    }

    private fun openServerEndpointsEditor(serverId: String?) {
        val ready = currentReady() ?: return
        if (ready.serverEndpointsEditor?.isSaving == true || ready.removingServerId != null) return
        val targetServer =
            if (serverId == null || serverId == ready.session.serverId) {
                val session = ready.session
                ServerEndpointsEditorState(
                    serverId = session.serverId,
                    serverName = session.serverName,
                    localUrl = session.localUrl.orEmpty(),
                    remoteUrl = session.remoteUrl.orEmpty(),
                )
            } else {
                val saved = ready.savedServers.firstOrNull { it.serverId == serverId } ?: return
                ServerEndpointsEditorState(
                    serverId = saved.serverId,
                    serverName = saved.serverName,
                    localUrl = saved.localUrl.orEmpty(),
                    remoteUrl = saved.remoteUrl.orEmpty(),
                )
            }
        updateReady {
            it.copy(
                serverEndpointsEditor = targetServer,
                transientError = null,
            )
        }
    }

    private fun dismissServerEndpointsEditor() {
        if (!canDismissServerEndpointsEditor(currentReady()?.serverEndpointsEditor)) return
        cancelSlot(LoadSlot.SERVER_ENDPOINTS)
        updateReady { ready ->
            if (ready.serverEndpointsEditor == null) {
                ready
            } else {
                ready.copy(serverEndpointsEditor = null)
            }
        }
    }

    private fun saveServerEndpoints(
        localUrl: String,
        remoteUrl: String,
        verifyConnectivity: Boolean,
    ) {
        val core = client ?: return
        val ready = currentReady() ?: return
        val editor = ready.serverEndpointsEditor ?: return
        if (editor.isSaving) return
        val app = getApplication<Application>()
        val trimmedLocal = localUrl.trim()
        val trimmedRemote = remoteUrl.trim()
        val validationError =
            resolveServerEndpointsValidationError(
                app = app,
                localUrl = trimmedLocal,
                remoteUrl = trimmedRemote,
            )
        if (validationError != null) {
            updateReady { current ->
                current.copy(
                    serverEndpointsEditor =
                        current.serverEndpointsEditor?.copy(
                            localUrl = localUrl,
                            remoteUrl = remoteUrl,
                            isSaving = false,
                            error = validationError,
                        ),
                )
            }
            return
        }

        cancelSlot(LoadSlot.RECHECK_ENDPOINT)
        val expectedGeneration = sessionGeneration
        updateReady { current ->
            current.copy(
                serverEndpointsEditor =
                    current.serverEndpointsEditor?.copy(
                        localUrl = localUrl,
                        remoteUrl = remoteUrl,
                        isSaving = true,
                        error = null,
                    ),
            )
        }

        launchSlot(LoadSlot.SERVER_ENDPOINTS) {
            try {
                val (updatedSession, updatedServers) =
                    withContext(Dispatchers.IO) {
                        core.updateServerEndpoints(
                            serverId = editor.serverId,
                            localUrl = trimmedLocal.ifEmpty { null },
                            remoteUrl = trimmedRemote.ifEmpty { null },
                            verifyConnectivity = verifyConnectivity,
                        )
                        core.activeSession() to core.savedServers()
                    }
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                    return@launchSlot
                }
                var endpointFlipped = false
                updateReady { current ->
                    val (synced, flipped) =
                        if (updatedSession != null) {
                            current.withSyncedSession(updatedSession)
                        } else {
                            current to false
                        }
                    endpointFlipped = flipped
                    synced.copy(
                        savedServers = updatedServers,
                        serverEndpointsEditor = null,
                    )
                }
                if (endpointFlipped) {
                    refreshAfterEndpointFlip()
                }
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                    return@launchSlot
                }
                val message = formatServerEndpointsError(app, e)
                updateReady { current ->
                    current.copy(
                        serverEndpointsEditor =
                            current.serverEndpointsEditor?.copy(
                                isSaving = false,
                                error = message,
                            ),
                    )
                }
            }
        }
    }

    private fun removeServer(serverId: String) {
        if (isSigningOut) return
        when (val current = _state.value) {
            is AppUiState.SignIn -> {
                if (current.isConnecting || current.isSubmitting || current.removingServerId != null) return
                pendingLocalConnectUrl = null
                val expectedGeneration = sessionGeneration
                updateSignIn {
                    it.copy(
                        removingServerId = serverId,
                        error = null,
                    )
                }
                launchSlot(LoadSlot.PROFILE_ACTION) {
                    try {
                        val core = ensureClient()
                        val (accounts, servers) =
                            withAllPrefLocks {
                                withContext(Dispatchers.IO) {
                                    core.removeServer(serverId)
                                    core.savedAccounts() to core.savedServers()
                                }
                            }
                        if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                            return@launchSlot
                        }
                        if (suspendedReadyState == null || suspendedReadyState?.session?.serverId == serverId) {
                            suspendedReadyState = null
                            pendingOpenDownloads = false
                            if (!isTvProfile) {
                                runtime.downloadCoordinator.clearForSignedOut()
                            }
                        } else {
                            suspendedReadyState = suspendedReadyState?.copy(savedServers = servers)
                        }
                        val canCancel =
                            when (signInOrigin) {
                                SignInOrigin.Ready -> suspendedReadyState != null || accounts.isNotEmpty()
                                SignInOrigin.ProfilePicker -> accounts.isNotEmpty()
                                SignInOrigin.ColdStart -> false
                            }
                        if (!canCancel) {
                            signInOrigin = SignInOrigin.ColdStart
                        }
                        updateSignIn { signIn ->
                            val clearedUrl =
                                if (signIn.savedServers.any {
                                        it.serverId == serverId &&
                                            it.serverUrl.equals(signIn.serverUrl, ignoreCase = true)
                                    }
                                ) {
                                    DEFAULT_SERVER_URL
                                } else {
                                    signIn.serverUrl
                                }
                            signIn.copy(
                                serverUrl = clearedUrl,
                                savedServers = servers,
                                removingServerId = null,
                                canCancelToProfiles = canCancel,
                                error = null,
                            )
                        }
                    } catch (t: Throwable) {
                        val e = t.asCoreErrorOrRethrow()
                        if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                            return@launchSlot
                        }
                        updateSignIn {
                            it.copy(
                                removingServerId = null,
                                error = e.displayMessage(),
                            )
                        }
                    }
                }
            }

            is AppUiState.Ready -> {
                val core = client ?: return
                val ready = current.ready
                if (ready.removingServerId != null || ready.serverEndpointsEditor?.isSaving == true) return
                val removingActiveServer = ready.session.serverId == serverId
                val preservedSettings = ready.settings
                if (removingActiveServer) {
                    isSigningOut = true
                    pendingOpenDownloads = false
                }
                val expectedGeneration =
                    if (removingActiveServer) {
                        invalidateSessionState(exceptSlot = LoadSlot.PROFILE_ACTION)
                    } else {
                        sessionGeneration
                    }
                updateReady {
                    it.copy(
                        removingServerId = serverId,
                        serverEndpointsEditor =
                            it.serverEndpointsEditor?.takeUnless { editor -> editor.serverId == serverId },
                        transientError = null,
                    )
                }
                launchSlot(LoadSlot.PROFILE_ACTION) {
                    try {
                        val remaining =
                            withAllPrefLocks {
                                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                                    return@withAllPrefLocks null
                                }
                                val loaded =
                                    withContext(Dispatchers.IO) {
                                        core.removeServer(serverId)
                                        core.savedAccounts() to core.savedServers()
                                    }
                                if (removingActiveServer) {
                                    if (!isTvProfile) {
                                        runtime.downloadCoordinator.clearForSignedOut()
                                    }
                                    cancelAllPrefWrites()
                                }
                                loaded
                            } ?: return@launchSlot
                        if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                            return@launchSlot
                        }
                        val (accounts, servers) = remaining
                        if (!removingActiveServer) {
                            updateReady { state ->
                                state.copy(
                                    savedServers = servers,
                                    removingServerId = null,
                                    transientError = null,
                                )
                            }
                        } else if (accounts.isNotEmpty()) {
                            _state.value =
                                AppUiState.ProfilePicker(
                                    accounts = accounts,
                                    servers = servers,
                                    canCancel = false,
                                    settings = preservedSettings,
                                )
                        } else {
                            signInOrigin = SignInOrigin.ColdStart
                            _state.value =
                                AppUiState.SignIn(
                                    serverUrl = DEFAULT_SERVER_URL,
                                    savedServers = servers,
                                    localNetworkPermission = localNetworkPermissionStatus,
                                    canCancelToProfiles = false,
                                    settings = preservedSettings,
                                )
                            discoverServers()
                        }
                    } catch (t: Throwable) {
                        val e = t.asCoreErrorOrRethrow()
                        if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                            return@launchSlot
                        }
                        updateReady {
                            it.copy(
                                removingServerId = null,
                                transientError = e.displayMessage(),
                            )
                        }
                    } finally {
                        if (removingActiveServer) {
                            isSigningOut = false
                        }
                    }
                }
            }

            is AppUiState.Booting,
            is AppUiState.ProfilePicker,
            -> Unit
        }
    }

    private fun recheckServerEndpoint() {
        val core = client ?: return
        val ready = currentReady() ?: return
        if (!ready.session.hasDualEndpoints()) return
        val expectedGeneration = sessionGeneration
        launchSlot(LoadSlot.RECHECK_ENDPOINT) {
            val updated =
                try {
                    withContext(Dispatchers.IO) {
                        core.recheckServerEndpoint()
                    }
                } catch (t: Throwable) {
                    val e = t.asCoreErrorOrRethrow()
                    Log.w(TAG, "Failed to recheck server endpoint: ${e.displayMessage()}")
                    return@launchSlot
                }
            if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                return@launchSlot
            }
            if (updated == null) return@launchSlot
            applySyncedSession(updated)
        }
    }

    private fun syncActiveSessionSummaryIfDual() {
        if (currentReady()?.session?.hasDualEndpoints() == true) {
            syncActiveSessionSummary()
        }
    }

    private fun syncActiveSessionSummary() {
        val core = client ?: return
        if (currentReady() == null) return
        if (jobs[LoadSlot.RECHECK_ENDPOINT]?.isActive == true) return
        val expectedGeneration = sessionGeneration
        launchSlot(LoadSlot.RECHECK_ENDPOINT) {
            val latest =
                try {
                    withContext(Dispatchers.IO) { core.activeSession() }
                } catch (t: Throwable) {
                    val e = t.asCoreErrorOrRethrow()
                    Log.w(TAG, "Failed to sync active session summary: ${e.displayMessage()}")
                    return@launchSlot
                }
            if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                return@launchSlot
            }
            if (latest == null) return@launchSlot
            applySyncedSession(latest)
        }
    }

    private fun applySyncedSession(latest: SessionSummary) {
        var endpointFlipped = false
        updateReady { current ->
            val (synced, flipped) = current.withSyncedSession(latest)
            endpointFlipped = flipped
            synced
        }
        if (endpointFlipped) {
            refreshAfterEndpointFlip()
        }
    }

    private fun refreshAfterEndpointFlip() {
        remoteCoordinator.reconnectReceiver()
        refreshHome(clearError = true)
        refreshActiveBackStack(reloadSeriesOverview = true)
        if (currentReady()?.currentDestination is AppDestination.Library) {
            refreshLibrary()
        }
    }

    private fun cancelHomeLayoutWrites() {
        homeLayoutJob?.cancel()
        homeLayoutJob = null
    }

    private fun saveHomeLayout(preferences: HomeLayoutPreferences) {
        val core = client ?: return
        val ready = currentReady() ?: return
        cancelSlot(LoadSlot.HOME)
        val reconciled =
            HomeLayoutPreferences(
                sections =
                    reconcileHomeLayoutSections(
                        preferences = preferences,
                        libraries = ready.home.libraries,
                        includeDownloads = !isTvProfile,
                    ),
            )
        if (confirmedHomeLayout == null) {
            confirmedHomeLayout = ready.homeLayout
        }
        val fallback = confirmedHomeLayout ?: ready.homeLayout
        updateReady { it.copy(homeLayout = reconciled, transientError = null) }
        persistHomeLayout(
            core = core,
            fallback = fallback,
            persist = { it.saveHomeLayoutPreferences(reconciled) },
        )
    }

    private fun resetHomeLayout() {
        val core = client ?: return
        val ready = currentReady() ?: return
        cancelSlot(LoadSlot.HOME)
        val defaults =
            HomeLayoutPreferences(
                sections =
                    defaultHomeLayoutSections(
                        libraries = ready.home.libraries,
                        includeDownloads = !isTvProfile,
                    ),
            )
        if (confirmedHomeLayout == null) {
            confirmedHomeLayout = ready.homeLayout
        }
        val fallback = confirmedHomeLayout ?: ready.homeLayout
        updateReady { it.copy(homeLayout = defaults, transientError = null) }
        persistHomeLayout(
            core = core,
            fallback = fallback,
            persist = { it.resetHomeLayoutPreferences() },
        )
    }

    private fun persistHomeLayout(
        core: ButterfinClient,
        fallback: HomeLayoutPreferences,
        persist: (ButterfinClient) -> HomeLayoutPreferences,
    ) {
        val expectedGeneration = sessionGeneration
        homeLayoutJob?.cancel()
        lateinit var job: Job
        job =
            viewModelScope.launch(start = CoroutineStart.LAZY) {
                try {
                    homeLayoutMutex.withLock {
                        if (sessionGeneration != expectedGeneration || homeLayoutJob !== job) {
                            return@withLock
                        }
                        try {
                            val persisted = withContext(Dispatchers.IO) { persist(core) }
                            if (sessionGeneration != expectedGeneration) return@withLock
                            confirmedHomeLayout = persisted
                            if (homeLayoutJob === job) {
                                updateReadyOrSuspended { it.copy(homeLayout = persisted) }
                                if (currentReady() != null) {
                                    refreshHome(clearError = true)
                                } else if (suspendedReadyState != null) {
                                    refreshHomeOnResume = true
                                }
                            }
                        } catch (t: Throwable) {
                            val e = t.asCoreErrorOrRethrow()
                            if (handleSessionAuthError(e, expectedGeneration)) return@withLock
                            if (sessionGeneration != expectedGeneration || homeLayoutJob !== job) {
                                return@withLock
                            }
                            val restored =
                                try {
                                    withContext(Dispatchers.IO) { core.homeLayoutPreferences() }
                                } catch (reloadThrowable: Throwable) {
                                    val reloadError = reloadThrowable.asCoreErrorOrRethrow()
                                    Log.w(
                                        TAG,
                                        "Failed to reload home layout preferences: ${reloadError.displayMessage()}",
                                    )
                                    confirmedHomeLayout ?: fallback
                                }
                            if (sessionGeneration != expectedGeneration || homeLayoutJob !== job) {
                                return@withLock
                            }
                            confirmedHomeLayout = restored
                            updateReadyOrSuspended {
                                it.copy(
                                    homeLayout = restored,
                                    transientError = e.displayMessage(),
                                )
                            }
                        }
                    }
                } finally {
                    if (homeLayoutJob === job) {
                        homeLayoutJob = null
                    }
                }
            }
        homeLayoutJob = job
        job.start()
    }

    private fun refreshHome(
        clearError: Boolean = true,
        silent: Boolean = false,
        recheckEndpointFirst: Boolean = false,
    ) {
        val core = client ?: return
        if (currentReady() == null) return
        val expectedGeneration = sessionGeneration
        pendingCompletedHomeRefresh = false
        launchSlot(LoadSlot.HOME) {
            if (!silent) {
                updateReady {
                    it.copy(
                        home =
                            it.home.copy(
                                isRefreshing = true,
                                error = if (clearError) null else it.home.error,
                            ),
                    )
                }
            }
            var recheckedSession: SessionSummary? = null
            try {
                val (feed, latestSession, latestHomeLayout) =
                    withContext(Dispatchers.IO) {
                        if (recheckEndpointFirst) {
                            recheckedSession =
                                try {
                                    core.recheckServerEndpoint()
                                } catch (t: Throwable) {
                                    val e = t.asCoreErrorOrRethrow()
                                    Log.w(TAG, "Failed to recheck server endpoint: ${e.displayMessage()}")
                                    null
                                }
                        }
                        val loadedFeed = core.refreshHome()
                        val currentSession =
                            try {
                                core.activeSession()
                            } catch (t: Throwable) {
                                val e = t.asCoreErrorOrRethrow()
                                Log.w(TAG, "Failed to read active session: ${e.displayMessage()}")
                                recheckedSession
                            }
                        val reconciledHomeLayout =
                            try {
                                core.homeLayoutPreferences()
                            } catch (t: Throwable) {
                                val e = t.asCoreErrorOrRethrow()
                                Log.w(TAG, "Failed to read home layout preferences: ${e.displayMessage()}")
                                null
                            }
                        Triple(loadedFeed, currentSession, reconciledHomeLayout)
                    }
                if (sessionGeneration != expectedGeneration) return@launchSlot
                val nextHomeLayout =
                    if (latestHomeLayout != null && homeLayoutJob?.isActive != true) {
                        confirmedHomeLayout = latestHomeLayout
                        latestHomeLayout
                    } else {
                        null
                    }
                updateReady { current ->
                    val (synced, _) =
                        if (latestSession != null) {
                            current.withSyncedSession(latestSession)
                        } else {
                            current to false
                        }
                    val nextHome =
                        HomeState(
                            libraries =
                                if (feed.isOffline) {
                                    feed.libraries.ifEmpty { synced.home.libraries }
                                } else {
                                    feed.libraries
                                },
                            rails = feed.rails,
                            isRefreshing = false,
                            isOffline = feed.isOffline,
                            error = null,
                        )
                    val adjustedHome =
                        if (pendingResumeClears.isEmpty()) {
                            nextHome
                        } else {
                            pendingResumeClears.fold(nextHome) { acc, pendingId ->
                                acc.withItemResumeCleared(pendingId)
                            }
                        }
                    synced.copy(
                        home = adjustedHome,
                        homeLayout = nextHomeLayout ?: synced.homeLayout,
                    )
                }
                if (sessionGeneration == expectedGeneration && pendingCompletedHomeRefresh) {
                    pendingCompletedHomeRefresh = false
                    refreshHome(clearError = false, silent = true)
                }
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                if (sessionGeneration != expectedGeneration) return@launchSlot
                val updated = recheckedSession
                if (silent) {
                    if (updated != null) {
                        updateReady { current -> current.withSyncedSession(updated).first }
                    }
                    Log.w(TAG, "Silent home refresh failed: ${e.displayMessage()}")
                } else {
                    Log.w(TAG, "Home refresh failed: ${e.displayMessage()}", e)
                    updateReady { current ->
                        val (synced, _) =
                            if (updated != null) {
                                current.withSyncedSession(updated)
                            } else {
                                current to false
                            }
                        synced.copy(
                            home =
                                synced.home.copy(
                                    isRefreshing = false,
                                    isOffline = false,
                                    error = e.displayMessage(),
                                ),
                        )
                    }
                }
            }
        }
    }

    private fun selectFavoritesSection(section: FavoritesSection) {
        updateReady { ready ->
            val target =
                if (section in ready.favorites.availableSections) {
                    section
                } else {
                    FavoritesSection.All
                }
            if (ready.favorites.selectedTab == target) {
                ready
            } else {
                ready.copy(favorites = ready.favorites.copy(selectedTab = target))
            }
        }
    }

    private fun setFavoritesUnwatchedOnly(unwatchedOnly: Boolean) {
        val current = currentReady()?.favorites ?: return
        val filterChanged = current.unwatchedOnly != unwatchedOnly
        if (!filterChanged && !current.isStale && current.error == null && current.hasLoaded) return
        loadFavorites(unwatchedOnly = unwatchedOnly, resetFeed = filterChanged)
    }

    private fun refreshFavorites() {
        val current = currentReady()?.favorites ?: return
        loadFavorites(unwatchedOnly = current.unwatchedOnly, resetFeed = false)
    }

    private fun loadFavorites(
        unwatchedOnly: Boolean,
        resetFeed: Boolean,
        silent: Boolean = false,
    ) {
        val core = client ?: return
        val expectedGeneration = sessionGeneration
        if (!silent) {
            updateReady { ready ->
                ready.copy(
                    favorites =
                        ready.favorites.copy(
                            feed = if (resetFeed) DEFAULT_FAVORITES_FEED else ready.favorites.feed,
                            unwatchedOnly = unwatchedOnly,
                            selectedTab = if (resetFeed) FavoritesSection.All else ready.favorites.selectedTab,
                            isLoading = true,
                            error = null,
                            hasLoaded = if (resetFeed) false else ready.favorites.hasLoaded,
                        ),
                )
            }
        }
        launchSlot(LoadSlot.FAVORITES) {
            try {
                val feed = withContext(Dispatchers.IO) { core.favorites(unwatchedOnly) }
                if (sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    if (ready.favorites.unwatchedOnly != unwatchedOnly) {
                        return@updateReady ready
                    }
                    val loaded = ready.favorites.withFeed(feed)
                    val hasPendingMutations =
                        pendingFavoriteUpdates.isNotEmpty() ||
                            pendingPlayedUpdates.isNotEmpty()
                    ready.copy(
                        favorites = if (hasPendingMutations) loaded.copy(isStale = true) else loaded,
                    )
                }
                syncActiveSessionSummaryIfDual()
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                if (sessionGeneration != expectedGeneration) return@launchSlot
                if (silent) {
                    Log.w(TAG, "Silent favorites refresh failed: ${e.displayMessage()}")
                } else {
                    updateReady { ready ->
                        if (ready.favorites.unwatchedOnly != unwatchedOnly) {
                            return@updateReady ready
                        }
                        ready.copy(
                            favorites =
                                ready.favorites.copy(
                                    isLoading = false,
                                    error = e.displayMessage(),
                                ),
                        )
                    }
                }
            }
        }
    }

    private fun handleCardClick(card: MediaCard) {
        when (card.clickAction) {
            CardClickAction.PLAY -> playItem(card.id, resume = true)
            CardClickAction.OPEN_DETAIL -> openDetail(card.id, card.title)
            CardClickAction.OPEN_SERIES -> openSeries(card.seriesId ?: card.id, card.title)
            CardClickAction.OPEN_COLLECTION -> openCollection(card.id, card.title)
        }
    }

    private fun openCardContextMenu(
        card: MediaCard,
        anchorBounds: AnchorBounds?,
    ) {
        updateReady { ready ->
            ready.copy(
                contextMenu =
                    ItemContextMenu(
                        itemId = card.id,
                        title = card.title,
                        subtitle = card.subtitle,
                        kind = card.kind,
                        seriesId = card.seriesId,
                        seriesName = card.seriesName,
                        imageUrl = card.imageUrl,
                        anchorBounds = anchorBounds,
                        canResume = card.canResume,
                        isPlayed = card.isPlayed,
                        isFavorite = card.isFavorite,
                        showGoToSeries = card.kind == MediaKind.EPISODE && card.seriesId != null,
                    ),
                transientError = null,
            )
        }
    }

    private fun openEpisodeContextMenu(
        seriesId: String,
        episode: EpisodeItem,
        anchorBounds: AnchorBounds?,
    ) {
        val subtitle =
            if (episode.seasonNumber != null || episode.episodeNumber != null) {
                ItemSubtitle.Episode(
                    seasonNumber = episode.seasonNumber,
                    episodeNumber = episode.episodeNumber,
                    episodeTitle = null,
                )
            } else {
                null
            }
        updateReady { ready ->
            ready.copy(
                contextMenu =
                    ItemContextMenu(
                        itemId = episode.id,
                        title = episode.title,
                        subtitle = subtitle,
                        kind = MediaKind.EPISODE,
                        seriesId = seriesId,
                        seriesName = null,
                        imageUrl = episode.imageUrl,
                        anchorBounds = anchorBounds,
                        canResume = episode.canResume,
                        isPlayed = episode.isPlayed,
                        isFavorite = episode.isFavorite,
                        showGoToSeries = false,
                    ),
                transientError = null,
            )
        }
    }

    private fun dismissContextMenu() {
        updateReady { ready ->
            if (ready.contextMenu == null) ready else ready.copy(contextMenu = null)
        }
    }

    private fun cancelLibraryPrefsWrites() {
        libraryPrefsJobs.values.forEach { it.cancel() }
        libraryPrefsJobs.clear()
    }

    private fun persistLibraryViewPreferences(
        libraryId: String,
        prefs: LibraryViewPreferences,
    ) {
        updateReady { it.withLibraryPreferences(libraryId, prefs) }
        val core = client ?: return
        val expectedGeneration = sessionGeneration
        libraryPrefsJobs[libraryId]?.cancel()
        lateinit var job: Job
        job =
            viewModelScope.launch(start = CoroutineStart.LAZY) {
                try {
                    libraryPrefsMutex.withLock {
                        if (sessionGeneration != expectedGeneration || libraryPrefsJobs[libraryId] !== job) {
                            return@withLock
                        }
                        try {
                            val persisted =
                                withContext(Dispatchers.IO) {
                                    core.saveLibraryViewPreferences(libraryId, prefs)
                                }
                            if (
                                sessionGeneration == expectedGeneration &&
                                libraryPrefsJobs[libraryId] === job &&
                                persisted != prefs
                            ) {
                                updateReady { it.withLibraryPreferences(libraryId, persisted) }
                            }
                        } catch (t: Throwable) {
                            val e = t.asCoreErrorOrRethrow()
                            Log.w(
                                TAG,
                                "Failed to persist library view preferences for $libraryId: ${e.displayMessage()}",
                            )
                        }
                    }
                } finally {
                    if (libraryPrefsJobs[libraryId] === job) {
                        libraryPrefsJobs.remove(libraryId)
                    }
                }
            }
        libraryPrefsJobs[libraryId] = job
        job.start()
    }

    private fun updateLibraryQuery(
        sortBy: LibrarySortBy,
        sortOrder: SortOrder,
        filters: LibraryFilters,
    ) {
        val lib = currentReady()?.library ?: return
        if (
            lib.matchesQuery(lib.libraryId, sortBy, sortOrder, filters, downloadedOnly = lib.downloadedOnly) &&
            !lib.isLoading &&
            lib.error == null &&
            sortBy != LibrarySortBy.RANDOM
        ) {
            return
        }
        persistLibraryViewPreferences(
            libraryId = lib.libraryId,
            prefs =
                LibraryViewPreferences(
                    sortBy = sortBy,
                    sortOrder = sortOrder,
                    filters = filters,
                ),
        )
        loadLibrary(lib, sortBy = sortBy, sortOrder = sortOrder, filters = filters)
    }

    private fun resetLibraryFilters() {
        val lib = currentReady()?.library ?: return
        if (lib.filters == DEFAULT_LIBRARY_FILTERS && !lib.downloadedOnly && !lib.isLoading && lib.error == null) return
        val nextPrefs = lib.viewPreferences.copy(filters = DEFAULT_LIBRARY_FILTERS)
        persistLibraryViewPreferences(lib.libraryId, nextPrefs)
        loadLibrary(
            lib = lib,
            sortBy = nextPrefs.sortBy,
            sortOrder = nextPrefs.sortOrder,
            filters = nextPrefs.filters,
            downloadedOnly = false,
        )
    }

    private fun toggleLibraryDownloadedOnly() {
        if (isTvProfile) return
        val lib = currentReady()?.library ?: return
        if (lib.kind == LibraryKind.COLLECTIONS) return
        loadLibrary(lib, downloadedOnly = !lib.downloadedOnly)
    }

    private fun loadLibraryFilterOptions() {
        val lib = currentReady()?.library ?: return
        if (lib.filterOptions == null && !lib.isLoadingFilterOptions) {
            ensureLibraryFilterOptions(lib.libraryId)
        }
    }

    private fun jumpLibraryLetter(letter: String?) {
        val lib = currentReady()?.library ?: return
        val next = lib.nextLetterJump(letter)
        persistLibraryViewPreferences(lib.libraryId, next)
        loadLibrary(lib, sortBy = next.sortBy, sortOrder = next.sortOrder, filters = next.filters)
    }

    private fun refreshLibrary() {
        val lib = currentReady()?.library ?: return
        if (lib.isLoading || lib.isRefreshing) return
        loadLibrary(lib, refreshing = lib.items.isNotEmpty())
    }

    private fun ensureLibraryFilterOptions(libraryId: String) {
        val active = currentReady()?.library?.takeIf { it.libraryId == libraryId }
        if (active?.filterOptions != null) {
            cancelSlot(LoadSlot.LIBRARY_FILTERS)
            if (active.isLoadingFilterOptions) {
                updateReady { ready ->
                    val current = ready.library
                    if (current == null || current.libraryId != libraryId) return@updateReady ready
                    ready.copy(library = current.copy(isLoadingFilterOptions = false))
                }
            }
            return
        }
        val core = client ?: return
        val expectedGeneration = sessionGeneration
        val libraryKind = currentReady()?.libraryKind(libraryId) ?: LibraryKind.OTHER
        updateReady { ready ->
            val current = ready.library
            if (current == null || current.libraryId != libraryId || current.filterOptions != null) {
                return@updateReady ready
            }
            ready.copy(library = current.copy(isLoadingFilterOptions = true))
        }
        launchSlot(LoadSlot.LIBRARY_FILTERS) {
            try {
                val options =
                    withContext(Dispatchers.IO) {
                        core.libraryFilters(libraryId, libraryKind)
                    }
                if (sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val current = ready.library
                    if (current == null || current.libraryId != libraryId) return@updateReady ready
                    ready.withLibraryState(
                        current.copy(
                            filterOptions = options,
                            isLoadingFilterOptions = false,
                        ),
                    )
                }
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                if (sessionGeneration != expectedGeneration) return@launchSlot
                Log.w(TAG, "Failed to load filter options for $libraryId: ${e.displayMessage()}")
                updateReady { ready ->
                    val current = ready.library
                    if (current == null || current.libraryId != libraryId) return@updateReady ready
                    ready.copy(library = current.copy(isLoadingFilterOptions = false))
                }
            }
        }
    }

    private fun loadLibrary(
        lib: LibraryState,
        sortBy: LibrarySortBy = lib.sortBy,
        sortOrder: SortOrder = lib.sortOrder,
        filters: LibraryFilters = lib.filters,
        downloadedOnly: Boolean = lib.downloadedOnly,
        silent: Boolean = false,
        refreshing: Boolean = false,
    ) {
        val core = client ?: return
        val expectedGeneration = sessionGeneration
        val libraryId = lib.libraryId
        val kind = lib.kind
        cancelSlot(LoadSlot.LIBRARY_MORE)
        if (refreshing) {
            updateReady { ready ->
                val active = ready.library
                if (active == null || !active.matchesQuery(libraryId, sortBy, sortOrder, filters, downloadedOnly)) {
                    return@updateReady ready
                }
                ready.copy(
                    library = active.copy(isLoading = false, isRefreshing = true, isLoadingMore = false, error = null),
                    cachedLibrariesById =
                        if (downloadedOnly) ready.cachedLibrariesById else ready.cachedLibrariesById - libraryId,
                )
            }
        } else if (!silent) {
            updateReady { ready ->
                val sameLibrary = ready.library?.takeIf { it.libraryId == libraryId }
                val existingOptions = sameLibrary?.filterOptions
                ready.copy(
                    library =
                        LibraryState(
                            libraryId = libraryId,
                            name = lib.name,
                            kind = kind,
                            sortBy = sortBy,
                            sortOrder = sortOrder,
                            filters = filters,
                            downloadedOnly = downloadedOnly,
                            filterOptions = existingOptions,
                            isLoadingFilterOptions = sameLibrary?.isLoadingFilterOptions == true && existingOptions == null,
                            isLoading = true,
                        ),
                    cachedLibrariesById =
                        if (downloadedOnly) ready.cachedLibrariesById else ready.cachedLibrariesById - libraryId,
                )
            }
        }
        launchSlot(LoadSlot.LIBRARY) {
            try {
                val (items, totalCount, nextStartIndex) =
                    withContext(Dispatchers.IO) {
                        if (downloadedOnly) {
                            val cards = core.downloadedLibraryCards(kind)
                            Triple<List<MediaCard>, UInt, UInt?>(cards, cards.size.toUInt(), null)
                        } else {
                            val page =
                                core.libraryPage(
                                    LibraryPageRequest(
                                        libraryId = libraryId,
                                        libraryKind = kind,
                                        sortBy = sortBy,
                                        sortOrder = sortOrder,
                                        filters = filters,
                                        startIndex = 0u,
                                        limit = LIBRARY_PAGE_SIZE,
                                    ),
                                )
                            Triple(page.items, page.totalCount, page.nextStartIndex)
                        }
                    }
                if (sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val active = ready.library
                    if (active == null || !active.matchesQuery(libraryId, sortBy, sortOrder, filters, downloadedOnly)) {
                        return@updateReady ready
                    }
                    ready.withLibraryState(
                        active.copy(
                            items = items,
                            totalCount = totalCount,
                            nextStartIndex = nextStartIndex,
                            isLoading = false,
                            isRefreshing = false,
                            isLoadingMore = false,
                            error = null,
                        ),
                    )
                }
                if (!downloadedOnly) syncActiveSessionSummaryIfDual()
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (!downloadedOnly && handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                if (sessionGeneration != expectedGeneration) return@launchSlot
                if (silent) {
                    Log.w(TAG, "Silent library refresh failed for $libraryId: ${e.displayMessage()}")
                    updateReady { ready ->
                        val active = ready.library
                        if (
                            active == null ||
                            !active.isRefreshing ||
                            !active.matchesQuery(libraryId, sortBy, sortOrder, filters, downloadedOnly)
                        ) {
                            return@updateReady ready
                        }
                        ready.copy(library = active.copy(isRefreshing = false))
                    }
                } else {
                    updateReady { ready ->
                        val active = ready.library
                        if (
                            active == null ||
                            !active.matchesQuery(libraryId, sortBy, sortOrder, filters, downloadedOnly)
                        ) {
                            return@updateReady ready
                        }
                        ready.copy(
                            library =
                                active.copy(
                                    isLoading = false,
                                    isRefreshing = false,
                                    isLoadingMore = false,
                                    error = e.displayMessage(),
                                ),
                        )
                    }
                }
            }
        }
    }

    private fun loadMoreLibraryItems() {
        val core = client ?: return
        val lib = currentReady()?.library ?: return
        val nextStart = lib.nextStartIndex ?: return
        if (lib.isLoading || lib.isRefreshing || lib.isLoadingMore) return
        val expectedGeneration = sessionGeneration

        updateReady { ready ->
            ready.copy(library = ready.library?.copy(isLoadingMore = true, error = null))
        }
        launchSlot(LoadSlot.LIBRARY_MORE) {
            try {
                val page =
                    withContext(Dispatchers.IO) {
                        core.libraryPage(
                            LibraryPageRequest(
                                libraryId = lib.libraryId,
                                libraryKind = lib.kind,
                                sortBy = lib.sortBy,
                                sortOrder = lib.sortOrder,
                                filters = lib.filters,
                                startIndex = nextStart,
                                limit = LIBRARY_PAGE_SIZE,
                            ),
                        )
                    }
                if (sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val active = ready.library
                    if (active == null || !active.matchesQuery(lib.libraryId, lib.sortBy, lib.sortOrder, lib.filters)) {
                        return@updateReady ready
                    }
                    ready.withLibraryState(
                        active.copy(
                            items = active.items + page.items,
                            totalCount = if (page.totalCount > 0u) page.totalCount else active.totalCount,
                            nextStartIndex = page.nextStartIndex,
                            isLoadingMore = false,
                            error = null,
                        ),
                    )
                }
                syncActiveSessionSummaryIfDual()
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                if (sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val active = ready.library
                    if (active == null || !active.matchesQuery(lib.libraryId, lib.sortBy, lib.sortOrder, lib.filters)) {
                        return@updateReady ready
                    }
                    ready.copy(
                        library =
                            active.copy(
                                isLoadingMore = false,
                                error = e.displayMessage(),
                            ),
                    )
                }
            }
        }
    }

    private fun openSeries(
        seriesId: String,
        titleHint: String?,
    ) {
        val core = client ?: return
        val expectedGeneration = sessionGeneration
        cancelSlot(LoadSlot.SEASON)
        updateReady { ready ->
            val existing = ready.seriesById[seriesId]
            val next =
                existing?.copy(
                    titleHint = titleHint ?: existing.titleHint,
                    isLoading = existing.overview == null,
                    error = null,
                ) ?: SeriesState(
                    seriesId = seriesId,
                    titleHint = titleHint,
                    isLoading = true,
                )
            ready.copy(
                backStack = ready.backStack + AppDestination.Series(seriesId, titleHint),
                seriesById = ready.seriesById + (seriesId to next),
                contextMenu = null,
                remoteSubtitleSearch = null,
                transientError = null,
            )
        }
        cancelSlot(LoadSlot.REMOTE_SUBTITLES)
        launchSlot(LoadSlot.SERIES) {
            try {
                seriesTrackPrefsMutex.withLock {}
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                val overview = withContext(Dispatchers.IO) { core.seriesOverview(seriesId) }
                if (sessionGeneration != expectedGeneration) return@launchSlot
                val hasPendingTrackUpdate = (pendingSeriesTrackUpdates[seriesId] ?: 0) > 0
                if (!hasPendingTrackUpdate) {
                    confirmedSeriesTrackPrefs[seriesId] = overview.savedTrackPreference
                }
                updateReady { ready ->
                    val current = ready.seriesById[seriesId] ?: return@updateReady ready
                    val mergedOverview =
                        if (hasPendingTrackUpdate) {
                            overview.copy(savedTrackPreference = current.overview?.savedTrackPreference)
                        } else {
                            overview
                        }
                    ready.copy(
                        seriesById =
                            ready.seriesById + (
                                seriesId to
                                    current.copy(
                                        overview = mergedOverview,
                                        isLoading = false,
                                        error = null,
                                    )
                            ),
                    )
                }
                syncActiveSessionSummaryIfDual()
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                if (sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val current = ready.seriesById[seriesId] ?: return@updateReady ready
                    ready.copy(
                        seriesById =
                            ready.seriesById + (
                                seriesId to
                                    current.copy(
                                        isLoading = false,
                                        error = e.displayMessage(),
                                    )
                            ),
                    )
                }
            }
        }
    }

    private fun selectSeason(
        seriesId: String,
        seasonId: String,
    ) {
        val core = client ?: return
        val currentSeries = currentReady()?.seriesById?.get(seriesId) ?: return
        val overview = currentSeries.overview ?: return
        val expectedGeneration = sessionGeneration
        cancelSlot(LoadSlot.SERIES)
        if (overview.selectedSeasonId == seasonId && !currentSeries.isLoadingSeason) return

        updateReady { ready ->
            val current = ready.seriesById[seriesId] ?: return@updateReady ready
            ready.copy(
                seriesById =
                    ready.seriesById + (
                        seriesId to
                            current.copy(
                                overview =
                                    current.overview?.copy(
                                        selectedSeasonId = seasonId,
                                        focusEpisodeId = null,
                                    ),
                                isLoadingSeason = true,
                                error = null,
                            )
                    ),
            )
        }
        launchSlot(LoadSlot.SEASON) {
            try {
                val episodes =
                    withContext(Dispatchers.IO) {
                        core.seasonEpisodes(seriesId, seasonId)
                    }
                if (sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val current = ready.seriesById[seriesId] ?: return@updateReady ready
                    val currentOverview = current.overview
                    if (currentOverview == null || currentOverview.selectedSeasonId != seasonId) {
                        return@updateReady ready
                    }
                    ready.copy(
                        seriesById =
                            ready.seriesById + (
                                seriesId to
                                    current.copy(
                                        overview =
                                            currentOverview.copy(
                                                selectedSeasonId = seasonId,
                                                focusEpisodeId = null,
                                                episodes = episodes,
                                            ),
                                        isLoadingSeason = false,
                                        error = null,
                                    )
                            ),
                    )
                }
                syncActiveSessionSummaryIfDual()
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                if (sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val current = ready.seriesById[seriesId] ?: return@updateReady ready
                    if (current.overview?.selectedSeasonId != seasonId) {
                        return@updateReady ready
                    }
                    ready.copy(
                        seriesById =
                            ready.seriesById + (
                                seriesId to
                                    current.copy(
                                        isLoadingSeason = false,
                                        error = e.displayMessage(),
                                    )
                            ),
                    )
                }
            }
        }
    }

    private fun cancelSeriesTrackPrefsWrites() {
        val pending = seriesTrackPrefsJobs.toList()
        seriesTrackPrefsJobs.clear()
        pendingSeriesTrackUpdates.clear()
        confirmedSeriesTrackPrefs.clear()
        pending.forEach { it.cancel() }
    }

    private fun seedConfirmedSeriesTrackPreference(seriesId: String) {
        if (seriesId in confirmedSeriesTrackPrefs) return
        val existing =
            (currentReady() ?: suspendedReadyState)
                ?.seriesById
                ?.get(seriesId)
                ?.overview
                ?.savedTrackPreference
        confirmedSeriesTrackPrefs[seriesId] = existing
    }

    private fun decrementPendingSeriesTrackUpdate(
        seriesId: String,
        expectedGeneration: Long,
    ) {
        if (sessionGeneration != expectedGeneration) return
        val remaining = (pendingSeriesTrackUpdates[seriesId] ?: 0) - 1
        if (remaining <= 0) {
            pendingSeriesTrackUpdates.remove(seriesId)
        } else {
            pendingSeriesTrackUpdates[seriesId] = remaining
        }
    }

    private fun saveSeriesTrackPreference(
        seriesId: String,
        audioLanguage: String?,
        subtitle: SeriesSubtitlePreference?,
    ) {
        val core = client ?: return
        val trimmedSeriesId = seriesId.trim().takeIf { it.isNotEmpty() } ?: return
        val expectedGeneration = sessionGeneration
        seedConfirmedSeriesTrackPreference(trimmedSeriesId)
        pendingSeriesTrackUpdates[trimmedSeriesId] = (pendingSeriesTrackUpdates[trimmedSeriesId] ?: 0) + 1
        lateinit var job: Job
        job =
            viewModelScope.launch(start = CoroutineStart.LAZY) {
                var decremented = false

                fun releasePendingUpdate() {
                    if (decremented) return
                    decremented = true
                    decrementPendingSeriesTrackUpdate(trimmedSeriesId, expectedGeneration)
                }
                try {
                    seriesTrackPrefsMutex.withLock {
                        try {
                            if (sessionGeneration != expectedGeneration) return@withLock
                            val saved =
                                withContext(Dispatchers.IO) {
                                    core.saveSeriesTrackPreference(trimmedSeriesId, audioLanguage, subtitle)
                                }
                            if (sessionGeneration != expectedGeneration) return@withLock
                            confirmedSeriesTrackPrefs[trimmedSeriesId] = saved
                            if ((pendingSeriesTrackUpdates[trimmedSeriesId] ?: 0) <= 1) {
                                updateReadyOrSuspended { it.withSeriesTrackPreference(trimmedSeriesId, saved) }
                            }
                        } catch (t: Throwable) {
                            val e = t.asCoreErrorOrRethrow()
                            if (sessionGeneration != expectedGeneration) return@withLock
                            Log.w(
                                TAG,
                                "Failed to save series track preference for $trimmedSeriesId: ${e.displayMessage()}",
                            )
                        } finally {
                            releasePendingUpdate()
                        }
                    }
                } finally {
                    seriesTrackPrefsJobs.remove(job)
                    releasePendingUpdate()
                }
            }
        seriesTrackPrefsJobs.add(job)
        job.start()
    }

    private fun clearSeriesTrackPreference(seriesId: String) {
        val core = client ?: return
        val trimmedSeriesId = seriesId.trim().takeIf { it.isNotEmpty() } ?: return
        val expectedGeneration = sessionGeneration
        seedConfirmedSeriesTrackPreference(trimmedSeriesId)
        pendingSeriesTrackUpdates[trimmedSeriesId] = (pendingSeriesTrackUpdates[trimmedSeriesId] ?: 0) + 1
        updateReadyOrSuspended { ready ->
            ready.withSeriesTrackPreference(trimmedSeriesId, null).copy(transientError = null)
        }
        lateinit var job: Job
        job =
            viewModelScope.launch(start = CoroutineStart.LAZY) {
                var decremented = false

                fun releasePendingUpdate() {
                    if (decremented) return
                    decremented = true
                    decrementPendingSeriesTrackUpdate(trimmedSeriesId, expectedGeneration)
                }
                try {
                    seriesTrackPrefsMutex.withLock {
                        try {
                            if (sessionGeneration != expectedGeneration) return@withLock
                            withContext(Dispatchers.IO) {
                                core.clearSeriesTrackPreference(trimmedSeriesId)
                            }
                            if (sessionGeneration != expectedGeneration) return@withLock
                            confirmedSeriesTrackPrefs[trimmedSeriesId] = null
                            if ((pendingSeriesTrackUpdates[trimmedSeriesId] ?: 0) <= 1) {
                                updateReadyOrSuspended { it.withSeriesTrackPreference(trimmedSeriesId, null) }
                            }
                        } catch (t: Throwable) {
                            val e = t.asCoreErrorOrRethrow()
                            if (sessionGeneration != expectedGeneration) return@withLock
                            val isLastPending = (pendingSeriesTrackUpdates[trimmedSeriesId] ?: 0) <= 1
                            val rollbackPreference = confirmedSeriesTrackPrefs[trimmedSeriesId]
                            updateReadyOrSuspended { ready ->
                                val restored =
                                    if (isLastPending) {
                                        ready.withSeriesTrackPreference(trimmedSeriesId, rollbackPreference)
                                    } else {
                                        ready
                                    }
                                restored.copy(transientError = e.displayMessage())
                            }
                        } finally {
                            releasePendingUpdate()
                        }
                    }
                } finally {
                    seriesTrackPrefsJobs.remove(job)
                    releasePendingUpdate()
                }
            }
        seriesTrackPrefsJobs.add(job)
        job.start()
    }

    private fun openDetail(
        itemId: String,
        titleHint: String?,
    ) {
        val core = client ?: return
        val expectedGeneration = sessionGeneration
        updateReady { ready ->
            val existing = ready.detailById[itemId]
            val next =
                existing?.copy(
                    titleHint = titleHint ?: existing.titleHint,
                    isLoading = existing.detail == null,
                    error = null,
                ) ?: DetailState(
                    itemId = itemId,
                    titleHint = titleHint,
                    isLoading = true,
                )
            ready.copy(
                backStack = ready.backStack + AppDestination.Detail(itemId, titleHint),
                detailById = ready.detailById + (itemId to next),
                contextMenu = null,
                remoteSubtitleSearch = null,
                transientError = null,
            )
        }
        cancelSlot(LoadSlot.REMOTE_SUBTITLES)
        launchSlot(LoadSlot.DETAIL) {
            try {
                val detail = withContext(Dispatchers.IO) { core.itemDetail(itemId) }
                if (sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val current = ready.detailById[itemId] ?: return@updateReady ready
                    ready.copy(
                        detailById =
                            ready.detailById + (
                                itemId to
                                    current.copy(
                                        detail = detail,
                                        isLoading = false,
                                        error = null,
                                    )
                            ),
                    )
                }
                syncActiveSessionSummaryIfDual()
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                if (sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val current = ready.detailById[itemId] ?: return@updateReady ready
                    ready.copy(
                        detailById =
                            ready.detailById + (
                                itemId to
                                    current.copy(
                                        isLoading = false,
                                        error = e.displayMessage(),
                                    )
                            ),
                    )
                }
            }
        }
    }

    private fun openCollection(
        collectionId: String,
        titleHint: String?,
    ) {
        val core = client ?: return
        val trimmedId = collectionId.trim()
        if (trimmedId.isEmpty()) return
        val expectedGeneration = sessionGeneration
        updateReady { ready ->
            val existing = ready.collectionById[trimmedId]
            val next =
                existing?.copy(
                    titleHint = titleHint ?: existing.titleHint,
                    isLoading = existing.items.isEmpty(),
                    error = null,
                ) ?: CollectionState(
                    collectionId = trimmedId,
                    titleHint = titleHint,
                    isLoading = true,
                )
            ready.copy(
                backStack = ready.backStack + AppDestination.Collection(trimmedId, titleHint),
                collectionById = ready.collectionById + (trimmedId to next),
                contextMenu = null,
                remoteSubtitleSearch = null,
                transientError = null,
            )
        }
        cancelSlot(LoadSlot.REMOTE_SUBTITLES)
        launchSlot(LoadSlot.COLLECTION) {
            try {
                val items = withContext(Dispatchers.IO) { core.collectionItems(trimmedId) }
                if (sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val current = ready.collectionById[trimmedId] ?: return@updateReady ready
                    ready.copy(
                        collectionById =
                            ready.collectionById + (
                                trimmedId to
                                    current.copy(
                                        items = items,
                                        isLoading = false,
                                        error = null,
                                    )
                            ),
                    )
                }
                syncActiveSessionSummaryIfDual()
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                if (sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val current = ready.collectionById[trimmedId] ?: return@updateReady ready
                    ready.copy(
                        collectionById =
                            ready.collectionById + (
                                trimmedId to
                                    current.copy(
                                        isLoading = false,
                                        error = e.displayMessage(),
                                    )
                            ),
                    )
                }
            }
        }
    }

    private fun openGenre(genre: String) {
        val core = client ?: return
        val trimmed = genre.trim()
        if (trimmed.isEmpty()) return
        val expectedGeneration = sessionGeneration
        updateReady { ready ->
            val existing = ready.genreByName[trimmed]
            val next =
                existing?.copy(
                    isLoading = existing.items.isEmpty(),
                    error = null,
                ) ?: GenreState(
                    genre = trimmed,
                    isLoading = true,
                )
            ready.copy(
                backStack = ready.backStack + AppDestination.Genre(trimmed),
                genreByName = ready.genreByName + (trimmed to next),
                contextMenu = null,
                remoteSubtitleSearch = null,
                transientError = null,
            )
        }
        cancelSlot(LoadSlot.REMOTE_SUBTITLES)
        launchSlot(LoadSlot.GENRE) {
            try {
                val items = withContext(Dispatchers.IO) { core.genreItems(trimmed, GENRE_ITEMS_LIMIT) }
                if (sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val current = ready.genreByName[trimmed] ?: return@updateReady ready
                    ready.copy(
                        genreByName =
                            ready.genreByName + (
                                trimmed to
                                    current.copy(
                                        items = items,
                                        isLoading = false,
                                        error = null,
                                    )
                            ),
                    )
                }
                syncActiveSessionSummaryIfDual()
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                if (sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val current = ready.genreByName[trimmed] ?: return@updateReady ready
                    ready.copy(
                        genreByName =
                            ready.genreByName + (
                                trimmed to
                                    current.copy(
                                        isLoading = false,
                                        error = e.displayMessage(),
                                    )
                            ),
                    )
                }
            }
        }
    }

    private fun togglePlayed(
        itemId: String,
        played: Boolean,
    ) {
        val core = client ?: return
        val expectedGeneration = sessionGeneration
        if (!pendingPlayedUpdates.add(itemId)) return
        val currentFavorites = currentReady()?.favorites
        val removedFavorite =
            if (played && currentFavorites?.unwatchedOnly == true) {
                currentFavorites.findCard(itemId)
            } else {
                null
            }
        val canceledFavoritesLoad = jobs[LoadSlot.FAVORITES]?.isActive == true
        if (canceledFavoritesLoad) {
            cancelSlot(LoadSlot.FAVORITES)
        }
        updateReady { ready ->
            val base =
                ready
                    .copy(contextMenu = null, transientError = null)
                    .withItemPlayed(itemId, played)
            val updated =
                if (canceledFavoritesLoad) {
                    base.copy(favorites = base.favorites.copy(isLoading = false, isStale = true))
                } else {
                    base
                }
            val currentDetail = updated.detailById[itemId]
            if (currentDetail != null) {
                updated.copy(
                    detailById =
                        updated.detailById + (
                            itemId to currentDetail.copy(isUpdatingPlayed = true, error = null)
                        ),
                )
            } else {
                updated
            }
        }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { core.setPlayed(itemId, played) }
                if (sessionGeneration != expectedGeneration) return@launch
                if (currentReady()?.detailById?.containsKey(itemId) == true) {
                    val refreshed = withContext(Dispatchers.IO) { core.itemDetail(itemId) }
                    if (sessionGeneration != expectedGeneration) return@launch
                    updateReady { ready ->
                        val current = ready.detailById[itemId] ?: return@updateReady ready
                        ready.copy(
                            detailById =
                                ready.detailById + (
                                    itemId to
                                        current.copy(
                                            detail = refreshed,
                                            isUpdatingPlayed = false,
                                            error = null,
                                        )
                                ),
                        )
                    }
                }
                pendingPlayedUpdates.remove(itemId)
                refreshHome()
                refreshActiveBackStack(excludeDetailId = itemId)
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launch
                if (sessionGeneration != expectedGeneration) return@launch
                updateReady { ready ->
                    val previousStale = ready.favorites.isStale
                    val revertedBase = ready.withItemPlayed(itemId, !played)
                    val revertedFavorites =
                        if (removedFavorite != null && revertedBase.favorites.unwatchedOnly) {
                            revertedBase.favorites
                                .restoreCard(removedFavorite)
                                .copy(isStale = previousStale)
                        } else {
                            revertedBase.favorites.copy(isStale = previousStale)
                        }
                    val reverted = revertedBase.copy(favorites = revertedFavorites)
                    val currentDetail = reverted.detailById[itemId]
                    if (currentDetail != null) {
                        reverted.copy(
                            detailById =
                                reverted.detailById + (
                                    itemId to
                                        currentDetail.copy(
                                            isUpdatingPlayed = false,
                                            error = e.displayMessage(),
                                        )
                                ),
                        )
                    } else {
                        reverted.copy(transientError = e.displayMessage())
                    }
                }
            } finally {
                if (sessionGeneration == expectedGeneration) {
                    pendingPlayedUpdates.remove(itemId)
                }
            }
        }
    }

    private fun toggleFavorite(
        itemId: String,
        favorite: Boolean,
    ) {
        val core = client ?: return
        val expectedGeneration = sessionGeneration
        if (!pendingFavoriteUpdates.add(itemId)) return
        val currentFavorites = currentReady()?.favorites
        val removedFavorite = if (!favorite) currentFavorites?.findCard(itemId) else null
        val canceledFavoritesLoad = jobs[LoadSlot.FAVORITES]?.isActive == true
        if (canceledFavoritesLoad) {
            cancelSlot(LoadSlot.FAVORITES)
        }
        updateReady { ready ->
            val base =
                ready
                    .copy(contextMenu = null, transientError = null)
                    .withItemFavorite(itemId, favorite)
            val updated =
                if (canceledFavoritesLoad) {
                    base.copy(favorites = base.favorites.copy(isLoading = false, isStale = true))
                } else {
                    base
                }
            val currentDetail = updated.detailById[itemId]
            if (currentDetail != null) {
                updated.copy(
                    detailById =
                        updated.detailById + (
                            itemId to currentDetail.copy(isUpdatingFavorite = true, error = null)
                        ),
                )
            } else {
                updated
            }
        }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { core.setFavorite(itemId, favorite) }
                if (sessionGeneration != expectedGeneration) return@launch
                updateReady { ready ->
                    val current = ready.detailById[itemId] ?: return@updateReady ready
                    ready.copy(
                        detailById =
                            ready.detailById + (
                                itemId to
                                    current.copy(
                                        isUpdatingFavorite = false,
                                        error = null,
                                    )
                            ),
                    )
                }
                pendingFavoriteUpdates.remove(itemId)
                refreshHome()
                refreshActiveBackStack(excludeDetailId = itemId)
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launch
                if (sessionGeneration != expectedGeneration) return@launch
                updateReady { ready ->
                    val previousStale = ready.favorites.isStale
                    val revertedBase = ready.withItemFavorite(itemId, !favorite)
                    val revertedFavorites =
                        if (
                            !favorite &&
                            removedFavorite != null &&
                            (!revertedBase.favorites.unwatchedOnly || !removedFavorite.card.isPlayed)
                        ) {
                            revertedBase.favorites
                                .restoreCard(removedFavorite)
                                .copy(isStale = previousStale)
                        } else {
                            revertedBase.favorites.copy(isStale = previousStale)
                        }
                    val reverted = revertedBase.copy(favorites = revertedFavorites)
                    val currentDetail = reverted.detailById[itemId]
                    if (currentDetail != null) {
                        reverted.copy(
                            detailById =
                                reverted.detailById + (
                                    itemId to
                                        currentDetail.copy(
                                            isUpdatingFavorite = false,
                                            error = e.displayMessage(),
                                        )
                                ),
                        )
                    } else {
                        reverted.copy(transientError = e.displayMessage())
                    }
                }
            } finally {
                if (sessionGeneration == expectedGeneration) {
                    pendingFavoriteUpdates.remove(itemId)
                }
            }
        }
    }

    private fun removeFromContinueWatching(itemId: String) {
        val core = client ?: return
        val ready = currentReady() ?: return
        val expectedGeneration = sessionGeneration
        if (!pendingResumeClears.add(itemId)) return
        val rollback = ready.captureResumeRollback(itemId)
        val canceledHomeLoad = jobs[LoadSlot.HOME]?.isActive == true
        if (canceledHomeLoad) {
            cancelSlot(LoadSlot.HOME)
        }
        updateReady { state ->
            val base =
                state
                    .copy(contextMenu = null, transientError = null)
                    .withItemResumeCleared(itemId)
            if (canceledHomeLoad && base.home.isRefreshing) {
                base.copy(home = base.home.copy(isRefreshing = false))
            } else {
                base
            }
        }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { core.clearResumeProgress(itemId) }
                if (sessionGeneration != expectedGeneration) return@launch
                pendingResumeClears.remove(itemId)
                updateReadyOrSuspended { state -> state.withoutCachedResumableLibraries() }
                if (currentReady() != null) {
                    refreshHome(silent = true)
                    refreshActiveBackStack(refreshResumableLibrary = true)
                } else if (suspendedReadyState != null) {
                    refreshHomeOnResume = true
                }
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launch
                if (sessionGeneration != expectedGeneration) return@launch
                Log.w(TAG, "Failed to clear resume progress for $itemId: ${e.displayMessage()}")
                val errorMessage = localizedString(R.string.home_remove_continue_watching_error)
                updateReadyOrSuspended { state ->
                    state
                        .restoreResumeProgress(rollback)
                        .copy(transientError = errorMessage)
                }
            } finally {
                if (sessionGeneration == expectedGeneration) {
                    pendingResumeClears.remove(itemId)
                }
            }
        }
    }

    private fun openSearch(scope: SearchScope) {
        pauseLibraryScanPolling()
        cancelSlot(LoadSlot.SEARCH)
        cancelSlot(LoadSlot.REMOTE_SUBTITLES)
        updateReady { ready -> ready.openSearch(scope) }
    }

    private fun searchByPerson(
        personId: String,
        personName: String,
    ) {
        val trimmedId = personId.trim()
        if (trimmedId.isEmpty()) return
        val trimmedName = personName.trim()
        pauseLibraryScanPolling()
        cancelSlot(LoadSlot.SEARCH)
        cancelSlot(LoadSlot.REMOTE_SUBTITLES)
        updateReady { ready -> ready.openPersonSearch(trimmedId, trimmedName) }
        launchSlot(LoadSlot.SEARCH) {
            executePersonSearch(trimmedId, SearchScope.ALL)
        }
    }

    private fun setSearchScope(scope: SearchScope) {
        val current = currentReady()?.search ?: return
        if (current.scope == scope) return
        cancelSlot(LoadSlot.SEARCH)
        val next = current.withScope(scope)
        updateReady { ready -> ready.copy(search = next) }
        if (!next.isSearching) return
        val personId = next.personId
        launchSlot(LoadSlot.SEARCH) {
            if (personId != null) {
                executePersonSearch(personId, scope)
            } else {
                executeSearch(next.query, scope)
            }
        }
    }

    private fun updateSearchQuery(query: String) {
        val current = currentReady()?.search ?: return
        cancelSlot(LoadSlot.SEARCH)
        val next = current.withEditedQuery(query)
        updateReady { ready -> ready.copy(search = next) }
        if (query.trim().length < 2) return
        val scope = next.scope
        launchSlot(LoadSlot.SEARCH) {
            delay(SEARCH_DEBOUNCE_MS)
            executeSearch(query, scope)
        }
    }

    private fun runSearchNow(query: String) {
        val current = currentReady()?.search ?: return
        cancelSlot(LoadSlot.SEARCH)
        val next = current.withSubmittedQuery(query)
        updateReady { ready -> ready.copy(search = next) }
        if (!next.isSearching) return
        val scope = next.scope
        launchSlot(LoadSlot.SEARCH) {
            executeSearch(query, scope)
        }
    }

    private suspend fun executeSearch(
        query: String,
        scope: SearchScope,
    ) {
        runSearch(
            matches = { it.personId == null && it.query == query && it.scope == scope },
            fetch = { core -> core.search(query, scope, SEARCH_LIMIT) },
        )
    }

    private suspend fun executePersonSearch(
        personId: String,
        scope: SearchScope,
    ) {
        runSearch(
            matches = { it.personId == personId && it.scope == scope },
            fetch = { core -> core.searchByPerson(personId, scope, SEARCH_LIMIT) },
        )
    }

    private suspend fun runSearch(
        matches: (SearchState) -> Boolean,
        fetch: suspend (ButterfinClient) -> List<MediaCard>,
    ) {
        val core = client ?: return
        val expectedGeneration = sessionGeneration
        updateReady { ready ->
            if (!matches(ready.search)) return@updateReady ready
            ready.copy(search = ready.search.copy(isSearching = true, error = null))
        }
        try {
            val results = withContext(Dispatchers.IO) { fetch(core) }
            if (sessionGeneration != expectedGeneration) return
            updateReady { ready ->
                if (!matches(ready.search)) return@updateReady ready
                ready.copy(
                    search =
                        ready.search.copy(
                            results = results,
                            isSearching = false,
                            hasSearched = true,
                            error = null,
                        ),
                )
            }
            syncActiveSessionSummaryIfDual()
        } catch (t: Throwable) {
            val e = t.asCoreErrorOrRethrow()
            if (!currentCoroutineContext().isActive) return
            if (handleSessionAuthError(e, expectedGeneration)) return
            if (sessionGeneration != expectedGeneration) return
            updateReady { ready ->
                if (!matches(ready.search)) return@updateReady ready
                ready.copy(
                    search =
                        ready.search.copy(
                            isSearching = false,
                            hasSearched = true,
                            error = e.displayMessage(),
                        ),
                )
            }
        }
    }

    private fun launchRemoteLocalPlayback(request: ServerPushEvent.RemotePlay) {
        if (_state.value !is AppUiState.Ready) return
        val audioIndex = request.audioStreamIndex?.takeIf { it >= 0 }?.toUInt()
        val subtitleSelection =
            request.subtitleStreamIndex?.let { idx ->
                if (idx < 0) SubtitleSelection.Off else SubtitleSelection.Track(idx.toUInt())
            }
        playItemLocal(
            itemId = request.itemId,
            resume = request.startPositionMs == null,
            mediaSourceId = request.mediaSourceId,
            startPositionMsOverride = request.startPositionMs,
            audioStreamIndexOverride = audioIndex,
            subtitleSelectionOverride = subtitleSelection,
            allowReplaceActive = true,
        )
    }

    private fun playItem(
        itemId: String,
        resume: Boolean,
        mediaSourceId: String? = null,
        preference: PlaybackPreference = PlaybackPreference.PREFER_OFFLINE,
    ) {
        val ready = currentReady()
        val bypassRemote =
            ready?.currentDestination == AppDestination.Downloads ||
                ready?.home?.isOffline == true
        if (!bypassRemote && remoteCoordinator.tryRoutePlayItem(itemId, resume, mediaSourceId)) {
            updateReady { it.copy(contextMenu = null, transientError = null) }
            return
        }
        playItemLocal(
            itemId = itemId,
            resume = resume,
            mediaSourceId = mediaSourceId,
            preference = preference,
        )
    }

    private fun playItemLocal(
        itemId: String,
        resume: Boolean,
        mediaSourceId: String? = null,
        startPositionMsOverride: ULong? = null,
        audioStreamIndexOverride: UInt? = null,
        subtitleSelectionOverride: SubtitleSelection? = null,
        allowReplaceActive: Boolean = false,
        preference: PlaybackPreference = PlaybackPreference.PREFER_OFFLINE,
    ) {
        val core = client ?: return
        if (!allowReplaceActive && currentReady()?.isOpeningPlayback == true) return
        val previousPlayer = currentReady()?.backStack?.lastOrNull() as? AppDestination.Player
        val expectedGeneration = sessionGeneration
        clearRemotePlaybackService()
        pauseLibraryScanPolling()
        cancelSlot(LoadSlot.REMOTE_SUBTITLES)
        cancelSlot(LoadSlot.DOWNLOAD_PREPARE)
        launchSlot(LoadSlot.PLAYBACK) {
            updateReady { ready ->
                val base =
                    if (previousPlayer != null) {
                        ready.withTopPlayerReloading(playSessionId = previousPlayer.plan.playSessionId, reloading = true)
                    } else {
                        ready.copy(isOpeningPlayback = true)
                    }
                base.copy(
                    contextMenu = null,
                    remoteSubtitleSearch = null,
                    downloadSheet = null,
                    transientError = null,
                )
            }
            try {
                seriesTrackPrefsMutex.withLock {}
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                val allowPassthrough = _state.value.settings.audioNormalizationMode == AudioNormalizationMode.OFF
                val plan =
                    withContext(Dispatchers.IO) {
                        val (audioCodecs, videoCodecs) =
                            runtime.detectDeviceCodecs(allowPassthrough = allowPassthrough)
                        core.resolvePlayback(
                            itemId,
                            PlaybackOptions(
                                resume = resume,
                                startPositionMs = startPositionMsOverride,
                                maxBitrateBps = null,
                                mediaSourceId = mediaSourceId,
                                audioStreamIndex = audioStreamIndexOverride,
                                subtitleSelection = subtitleSelectionOverride,
                                audioCodecs = audioCodecs,
                                videoCodecs = videoCodecs,
                                forceBurnInSubtitles = false,
                                forceTranscode = false,
                                preference = preference,
                            ),
                        )
                    }
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                if (previousPlayer != null) {
                    val last =
                        lastReportedPlayback?.takeIf {
                            it.playSessionId == previousPlayer.plan.playSessionId
                        }
                    reportPlaybackStoppedSilently(
                        core = core,
                        plan = previousPlayer.plan,
                        positionMs = last?.positionMs ?: previousPlayer.plan.resumePositionMs.toSafeLong(),
                        audioStreamIndex = last?.audioStreamIndex ?: previousPlayer.plan.selectedAudioIndex,
                        subtitleSelection = last?.subtitleSelection ?: previousPlayer.plan.selectedSubtitle,
                        expectedGeneration = expectedGeneration,
                    )
                    if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                        return@launchSlot
                    }
                }
                remoteCoordinator.selectDevice(null)
                updateReady { ready -> ready.withReplacedOrPushedPlayer(plan) }
                syncActiveSessionSummaryIfDual()
            } catch (cancelled: CancellationException) {
                val activePlaybackJob = jobs[LoadSlot.PLAYBACK]
                val currentJob = currentCoroutineContext()[Job]
                val isSuperseded = activePlaybackJob != null && activePlaybackJob !== currentJob
                if (sessionGeneration == expectedGeneration && !isSuperseded) {
                    updateReady { ready ->
                        ready.withTopPlayerReloading(
                            playSessionId = previousPlayer?.plan?.playSessionId ?: "",
                            reloading = false,
                        )
                    }
                }
                throw cancelled
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                Log.w(TAG, "Failed to resolve playback for $itemId: ${e.displayMessage()}", e)
                updateReady { ready ->
                    ready.withTopPlayerReloading(
                        playSessionId = previousPlayer?.plan?.playSessionId ?: "",
                        reloading = false,
                        error = e.displayMessage(),
                    )
                }
            }
        }
    }

    private fun markPlaySessionClosed(playSessionId: String) {
        if (closedPlaySessions.size >= 64) {
            closedPlaySessions.firstOrNull()?.let { oldest ->
                closedPlaySessions.remove(oldest)
            }
        }
        closedPlaySessions.add(playSessionId)
    }

    private fun reportPlayback(
        plan: PlaybackPlan,
        positionMs: Long,
        audioStreamIndex: UInt?,
        subtitleSelection: SubtitleSelection,
        event: PlaybackEvent,
    ) {
        val core = client ?: return
        if (plan.playSessionId in closedPlaySessions) return
        lastReportedPlayback =
            LastReportedPlayback(
                playSessionId = plan.playSessionId,
                positionMs = positionMs,
                audioStreamIndex = audioStreamIndex,
                subtitleSelection = subtitleSelection,
            )
        val expectedGeneration = sessionGeneration
        val job =
            viewModelScope.launch {
                playbackReportMutex.withLock {
                    if (sessionGeneration != expectedGeneration || plan.playSessionId in closedPlaySessions) {
                        return@withLock
                    }
                    try {
                        reportPlaybackToCore(
                            core = core,
                            plan = plan,
                            positionMs = positionMs,
                            audioStreamIndex = audioStreamIndex,
                            subtitleSelection = subtitleSelection,
                            event = event,
                        )
                    } catch (t: Throwable) {
                        val e = t.asCoreErrorOrRethrow()
                        Log.w(TAG, "Playback report ($event) failed for ${plan.itemId}: ${e.displayMessage()}")
                    }
                }
            }
        if (event != PlaybackEvent.STARTED) {
            jobs.put(LoadSlot.PLAYBACK_REPORT, job)?.cancel()
        }
    }

    private fun reloadPlayback(event: AppEvent.ReloadPlayback) {
        val core = client ?: return
        if (currentReady()?.currentDestination !is AppDestination.Player) return
        val expectedGeneration = sessionGeneration
        cancelSlot(LoadSlot.REMOTE_SUBTITLES)
        updateReady { ready ->
            val top = ready.backStack.lastOrNull() as? AppDestination.Player ?: return@updateReady ready
            ready.copy(
                backStack = ready.backStack.dropLast(1) + top.copy(isReloading = true),
                remoteSubtitleSearch = null,
                transientError = null,
            )
        }
        launchSlot(LoadSlot.PLAYBACK) {
            if (event.persistBitrate) {
                try {
                    val persisted =
                        settingsMutex.withLock {
                            audioOffsetPersistJob?.cancel()
                            audioOffsetPersistJob = null
                            flushPendingAudioOffsetLocked(core)
                            withContext(Dispatchers.IO) { core.setMaxBitrate(event.maxBitrateBps) }
                        }
                    if (pendingSettingUpdates == 0) {
                        updateSettings { persisted }
                    }
                } catch (t: Throwable) {
                    val e = t.asCoreErrorOrRethrow()
                    Log.w(TAG, "Failed to persist max bitrate during reload: ${e.displayMessage()}")
                }
            }
            try {
                val allowPassthrough = _state.value.settings.audioNormalizationMode == AudioNormalizationMode.OFF
                val targetMediaSourceId = event.mediaSourceId ?: event.currentPlan.mediaSourceId
                val isSwitchingMediaSource = targetMediaSourceId != event.currentPlan.mediaSourceId
                if (isSwitchingMediaSource) {
                    seriesTrackPrefsMutex.withLock {}
                    if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                        return@launchSlot
                    }
                }
                val nextPlan =
                    withContext(Dispatchers.IO) {
                        val (audioCodecs, videoCodecs) =
                            if (event.forceSafeAudio) {
                                AudioCodecPreference.SafeFallback to detectSupportedVideoCodecs()
                            } else {
                                runtime.detectDeviceCodecs(allowPassthrough = allowPassthrough)
                            }
                        core.resolvePlayback(
                            event.currentPlan.itemId,
                            PlaybackOptions(
                                resume = true,
                                startPositionMs = event.positionMs.coerceAtLeast(0L).toULong(),
                                maxBitrateBps = event.maxBitrateBps,
                                mediaSourceId = targetMediaSourceId,
                                audioStreamIndex = if (isSwitchingMediaSource) null else event.audioStreamIndex,
                                subtitleSelection = if (isSwitchingMediaSource) null else event.subtitleSelection,
                                audioCodecs = audioCodecs,
                                videoCodecs = videoCodecs,
                                forceBurnInSubtitles = event.forceBurnInSubtitles,
                                forceTranscode = event.forceTranscode,
                                preference = PlaybackPreference.FORCE_ONLINE,
                            ),
                        )
                    }
                if (sessionGeneration != expectedGeneration) return@launchSlot
                if (nextPlan.playSessionId != event.currentPlan.playSessionId) {
                    reportPlaybackStoppedSilently(
                        core = core,
                        plan = event.currentPlan,
                        positionMs = event.positionMs,
                        audioStreamIndex = event.previousAudioStreamIndex,
                        subtitleSelection = event.previousSubtitleSelection,
                        expectedGeneration = expectedGeneration,
                    )
                }
                updateReady { ready ->
                    val top = ready.backStack.lastOrNull() as? AppDestination.Player ?: return@updateReady ready
                    ready.copy(
                        backStack =
                            ready.backStack.dropLast(1) +
                                top.copy(
                                    plan = nextPlan,
                                    isReloading = false,
                                ),
                        transientError = null,
                    )
                }
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                if (sessionGeneration != expectedGeneration) return@launchSlot
                Log.w(TAG, "Failed to reload playback for ${event.currentPlan.itemId}: ${e.displayMessage()}", e)
                updateReady { ready ->
                    val top = ready.backStack.lastOrNull() as? AppDestination.Player ?: return@updateReady ready
                    ready.copy(
                        backStack = ready.backStack.dropLast(1) + top.copy(isReloading = false),
                        transientError = e.displayMessage(),
                    )
                }
            }
        }
    }

    private fun switchEpisode(event: AppEvent.SwitchEpisode) {
        val core = client ?: return
        if (currentReady()?.currentDestination !is AppDestination.Player) return
        val expectedGeneration = sessionGeneration
        cancelSlot(LoadSlot.REMOTE_SUBTITLES)
        updateReady { ready ->
            val top = ready.backStack.lastOrNull() as? AppDestination.Player ?: return@updateReady ready
            ready.copy(
                backStack = ready.backStack.dropLast(1) + top.copy(isReloading = true),
                remoteSubtitleSearch = null,
                transientError = null,
            )
        }
        launchSlot(LoadSlot.PLAYBACK) {
            reportPlaybackStoppedSilently(
                core = core,
                plan = event.currentPlan,
                positionMs = event.currentPositionMs,
                audioStreamIndex = event.audioStreamIndex,
                subtitleSelection = event.subtitleSelection,
                expectedGeneration = expectedGeneration,
            )
            try {
                seriesTrackPrefsMutex.withLock {}
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                val allowPassthrough = _state.value.settings.audioNormalizationMode == AudioNormalizationMode.OFF
                val nextPlan =
                    withContext(Dispatchers.IO) {
                        val (audioCodecs, videoCodecs) =
                            runtime.detectDeviceCodecs(allowPassthrough = allowPassthrough)
                        core.resolvePlayback(
                            event.targetEpisodeId,
                            PlaybackOptions(
                                resume = false,
                                startPositionMs = null,
                                maxBitrateBps = null,
                                mediaSourceId = null,
                                audioStreamIndex = null,
                                subtitleSelection = null,
                                audioCodecs = audioCodecs,
                                videoCodecs = videoCodecs,
                                forceBurnInSubtitles = false,
                                forceTranscode = false,
                                preference = PlaybackPreference.PREFER_OFFLINE,
                            ),
                        )
                    }
                if (sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val top = ready.backStack.lastOrNull() as? AppDestination.Player ?: return@updateReady ready
                    ready.copy(
                        backStack =
                            ready.backStack.dropLast(1) +
                                top.copy(
                                    plan = nextPlan,
                                    isReloading = false,
                                ),
                        favorites =
                            if (ready.favorites.hasLoaded) {
                                ready.favorites.copy(isStale = true)
                            } else {
                                ready.favorites
                            },
                        transientError = null,
                    )
                }
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                if (sessionGeneration != expectedGeneration) return@launchSlot
                Log.w(TAG, "Failed to switch episode to ${event.targetEpisodeId}: ${e.displayMessage()}", e)
                updateReady { ready ->
                    val top = ready.backStack.lastOrNull() as? AppDestination.Player ?: return@updateReady ready
                    ready.copy(
                        backStack = ready.backStack.dropLast(1) + top.copy(isReloading = false),
                        transientError = e.displayMessage(),
                    )
                }
            }
        }
    }

    private suspend fun reportPlaybackStoppedSilently(
        core: ButterfinClient,
        plan: PlaybackPlan,
        positionMs: Long,
        audioStreamIndex: UInt?,
        subtitleSelection: SubtitleSelection,
        expectedGeneration: Long,
    ) {
        if (plan.playSessionId in closedPlaySessions) return
        markPlaySessionClosed(plan.playSessionId)
        if (lastReportedPlayback?.playSessionId == plan.playSessionId) {
            lastReportedPlayback = null
        }
        cancelSlot(LoadSlot.PLAYBACK_REPORT)
        playbackReportMutex.withLock {
            if (sessionGeneration != expectedGeneration) return@withLock
            try {
                reportPlaybackToCore(
                    core = core,
                    plan = plan,
                    positionMs = positionMs,
                    audioStreamIndex = audioStreamIndex,
                    subtitleSelection = subtitleSelection,
                    event = PlaybackEvent.STOPPED,
                )
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                Log.w(TAG, "Playback stop report failed during transition for ${plan.itemId}: ${e.displayMessage()}")
            }
        }
    }

    private fun closePlayback(
        plan: PlaybackPlan,
        finalPositionMs: Long,
        audioStreamIndex: UInt?,
        subtitleSelection: SubtitleSelection,
    ) {
        val core = client ?: return
        val expectedGeneration = sessionGeneration
        markPlaySessionClosed(plan.playSessionId)
        if (lastReportedPlayback?.playSessionId == plan.playSessionId) {
            lastReportedPlayback = null
        }
        val matchesActivePlayer =
            currentReady()?.backStack?.any {
                it is AppDestination.Player && it.plan.playSessionId == plan.playSessionId
            } == true
        if (matchesActivePlayer) {
            cancelSlot(LoadSlot.PLAYBACK)
            cancelSlot(LoadSlot.PLAYBACK_REPORT)
            cancelSlot(LoadSlot.REMOTE_SUBTITLES)
        }
        updateReady { ready ->
            val hadMatchingPlayer =
                ready.backStack.any {
                    it is AppDestination.Player && it.plan.playSessionId == plan.playSessionId
                }
            val popped =
                if (hadMatchingPlayer) {
                    ready.backStack
                        .filterNot { it is AppDestination.Player && it.plan.playSessionId == plan.playSessionId }
                        .ifEmpty { listOf(AppDestination.Home) }
                } else {
                    ready.backStack
                }
            ready.copy(
                backStack = popped,
                remoteSubtitleSearch = if (hadMatchingPlayer) null else ready.remoteSubtitleSearch,
                favorites =
                    if (ready.favorites.hasLoaded) {
                        ready.favorites.copy(isStale = true)
                    } else {
                        ready.favorites
                    },
                transientError = if (hadMatchingPlayer) null else ready.transientError,
            )
        }
        if (currentReady()?.currentDestination == AppDestination.Settings) {
            loadLibraryScanAvailability()
        }
        viewModelScope.launch {
            suppressCompletedRefreshCount += 1
            try {
                playbackReportMutex.withLock {
                    if (sessionGeneration != expectedGeneration) return@withLock
                    try {
                        reportPlaybackToCore(
                            core = core,
                            plan = plan,
                            positionMs = finalPositionMs,
                            audioStreamIndex = audioStreamIndex,
                            subtitleSelection = subtitleSelection,
                            event = PlaybackEvent.STOPPED,
                        )
                    } catch (t: Throwable) {
                        val e = t.asCoreErrorOrRethrow()
                        Log.w(TAG, "Playback stop report failed for ${plan.itemId}: ${e.displayMessage()}")
                        if (sessionGeneration == expectedGeneration && !plan.mode.isOffline) {
                            updateReady { it.copy(transientError = e.displayMessage()) }
                        }
                    }
                }
            } finally {
                if (!isTvProfile && runtime.downloadCoordinator.isHydrated.value) {
                    lastAppliedCompletedKey = completedDownloadsKey(downloads.value)
                }
                suppressCompletedRefreshCount -= 1
            }
            if (sessionGeneration != expectedGeneration) return@launch
            refreshHome()
            refreshActiveBackStack()
        }
    }

    private suspend fun reportPlaybackToCore(
        core: ButterfinClient,
        plan: PlaybackPlan,
        positionMs: Long,
        audioStreamIndex: UInt?,
        subtitleSelection: SubtitleSelection,
        event: PlaybackEvent,
    ) {
        val outcome =
            withContext(Dispatchers.IO) {
                core.reportPlayback(
                    itemId = plan.itemId,
                    mediaSourceId = plan.mediaSourceId,
                    playSessionId = plan.playSessionId,
                    mode = plan.mode,
                    positionMs = positionMs.coerceAtLeast(0L).toULong(),
                    audioStreamIndex = audioStreamIndex,
                    subtitleSelection = subtitleSelection,
                    event = event,
                )
            }
        if (outcome.needsOfflineSync) {
            runtime.downloadCoordinator.scheduleOfflineSync()
        }
        if (outcome.autoDeletedDownload || (plan.mode.isOffline && event == PlaybackEvent.STOPPED)) {
            runtime.downloadCoordinator.refreshStateSuspending()
        }
    }

    private fun consumePendingOpenDownloads() {
        if (!isTvProfile && pendingOpenDownloads) {
            pendingOpenDownloads = false
            openDownloads()
        }
    }

    private fun onCompletedDownloadsChanged() {
        val ready = currentReady() ?: return
        val shouldRefreshHome =
            ready.home.isOffline ||
                ready.home.rails.any {
                    it.kind == RailKind.Downloads || it.kind == RailKind.ContinueWatching
                } ||
                ready.homeLayout.sections.any {
                    it.visible &&
                        (it.id == HomeSectionId.Downloads || it.id == HomeSectionId.ContinueWatching)
                } ||
                ready.homeLayout.sections.isEmpty()
        if (shouldRefreshHome) {
            if (jobs[LoadSlot.HOME]?.isActive == true) {
                pendingCompletedHomeRefresh = true
            } else {
                refreshHome(clearError = false, silent = true)
            }
        }
        val lib = ready.library
        if (lib != null && lib.downloadedOnly) {
            loadLibrary(lib, silent = true)
        }
    }

    private fun openDownloads() {
        if (isTvProfile) return
        val ready = currentReady()
        if (ready == null) {
            pendingOpenDownloads = true
            return
        }
        if (ready.backStack.any { it is AppDestination.Player }) {
            cancelSlot(LoadSlot.PLAYBACK)
            cancelSlot(LoadSlot.REMOTE_SUBTITLES)
        }
        cancelSlot(LoadSlot.DOWNLOAD_PREPARE)
        updateReady { current ->
            val nextStack =
                if (
                    current.backStack.lastOrNull() == AppDestination.Downloads &&
                    current.backStack.none { it is AppDestination.Player }
                ) {
                    current.backStack
                } else {
                    val filtered =
                        current.backStack.filterNot {
                            it == AppDestination.Downloads || it is AppDestination.Player
                        }
                    if (filtered.isEmpty()) {
                        listOf(AppDestination.Home, AppDestination.Downloads)
                    } else {
                        filtered + AppDestination.Downloads
                    }
                }
            current
                .copy(
                    backStack = nextStack,
                    isOpeningPlayback = false,
                    contextMenu = null,
                    remoteSubtitleSearch = null,
                    downloadSheet = null,
                    transientError = null,
                ).pruneOffStackStates()
        }
        runtime.downloadCoordinator.refreshState()
    }

    private fun openDownloadSheet(target: DownloadTarget) {
        if (isTvProfile) return
        val core = client ?: return
        val expectedGeneration = sessionGeneration
        updateReady { ready ->
            ready.copy(
                contextMenu = null,
                downloadSheet =
                    DownloadSheetState(
                        target = target,
                        isLoading = true,
                    ),
            )
        }
        launchSlot(LoadSlot.DOWNLOAD_PREPARE) {
            try {
                val allowPassthrough = _state.value.settings.audioNormalizationMode == AudioNormalizationMode.OFF
                val preparedData =
                    withContext(Dispatchers.IO) {
                        val (audioCodecs, videoCodecs) =
                            runtime.detectDeviceCodecs(allowPassthrough = allowPassthrough)
                        val result =
                            core.prepareDownload(
                                target = target,
                                audioCodecs = audioCodecs,
                                videoCodecs = videoCodecs,
                            )
                        val availableFreeBytes = runtime.availableDownloadStorageBytes()
                        val minFreeBytes = core.downloadMinFreeBytes().toSafeLong()
                        Triple(result, availableFreeBytes, minFreeBytes)
                    }
                if (sessionGeneration != expectedGeneration) return@launchSlot
                val (prepared, availableFreeBytes, minFreeBytes) = preparedData
                updateReady { ready ->
                    val sheet = ready.downloadSheet
                    if (sheet == null || sheet.target != target) return@updateReady ready
                    ready.copy(
                        downloadSheet =
                            DownloadSheetState(
                                target = target,
                                preparedTarget = target,
                                isLoading = false,
                                isEnqueuing = false,
                                prepare = prepared,
                                availableFreeBytes = availableFreeBytes,
                                minFreeBytes = minFreeBytes,
                                error = null,
                            ),
                    )
                }
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                if (sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val sheet = ready.downloadSheet
                    if (sheet == null || sheet.target != target) return@updateReady ready
                    ready.copy(
                        downloadSheet =
                            sheet.copy(
                                preparedTarget = null,
                                isLoading = false,
                                prepare = null,
                                error = e.displayMessage(),
                            ),
                    )
                }
            }
        }
    }

    private fun dismissDownloadSheet() {
        cancelSlot(LoadSlot.DOWNLOAD_PREPARE)
        updateReady { if (it.downloadSheet == null) it else it.copy(downloadSheet = null) }
    }

    private fun confirmDownload(request: EnqueueDownloadRequest) {
        if (isTvProfile) return
        val core = client ?: return
        val sheet = currentReady()?.downloadSheet
        if (
            sheet == null ||
            sheet.isEnqueuing ||
            sheet.isLoading ||
            sheet.preparedTarget != sheet.target
        ) {
            return
        }
        val target = sheet.target
        val expectedGeneration = sessionGeneration
        updateReady { ready ->
            val active = ready.downloadSheet
            if (active?.target != target) return@updateReady ready
            ready.copy(downloadSheet = active.copy(isEnqueuing = true, error = null))
        }
        launchSlot(LoadSlot.DOWNLOAD_ACTION) {
            try {
                val allowPassthrough = _state.value.settings.audioNormalizationMode == AudioNormalizationMode.OFF
                val enqueued =
                    withContext(Dispatchers.IO) {
                        val (audioCodecs, videoCodecs) =
                            runtime.detectDeviceCodecs(allowPassthrough = allowPassthrough)
                        core.enqueueDownload(
                            request = request,
                            audioCodecs = audioCodecs,
                            videoCodecs = videoCodecs,
                        )
                    }
                if (sessionGeneration != expectedGeneration) return@launchSlot
                runtime.downloadCoordinator.refreshAndSyncWork()
                if (enqueued.isNotEmpty()) {
                    maybeRequestNotificationPermissionOnce()
                }
                updateReady { ready ->
                    if (ready.downloadSheet?.target == target) ready.copy(downloadSheet = null) else ready
                }
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                if (sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val active = ready.downloadSheet
                    if (active?.target != target) return@updateReady ready
                    ready.copy(downloadSheet = active.copy(isEnqueuing = false, error = e.displayMessage()))
                }
            }
        }
    }

    private fun runDownloadMutation(mutation: suspend () -> Unit) {
        if (isTvProfile) return
        val expectedGeneration = sessionGeneration
        viewModelScope.launch {
            try {
                mutation()
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (sessionGeneration != expectedGeneration) return@launch
                Log.w(TAG, "Download action failed: ${e.displayMessage()}", e)
                updateReady { it.copy(transientError = e.displayMessage()) }
            }
        }
    }

    private fun openRemoteSubtitleSearch(
        itemId: String,
        itemTitle: String,
        source: RemoteSubtitleSource,
    ) {
        val trimmedId = itemId.trim()
        if (trimmedId.isEmpty()) return
        val core = client ?: return
        val ready = currentReady() ?: return
        val cachedPrefs = ready.languageSettings.preferences
        val shouldFetchLanguages = ready.languageSettings.availableLanguages.isEmpty()
        val initialLanguage = resolveDefaultRemoteSubtitleLanguage(cachedPrefs)
        updateReady { current ->
            current.copy(
                contextMenu = null,
                remoteSubtitleSearch =
                    RemoteSubtitleSearchState(
                        itemId = trimmedId,
                        itemTitle = itemTitle,
                        languageCode = initialLanguage,
                        isSearching = true,
                        source = source,
                    ),
            )
        }
        if (cachedPrefs != null) {
            if (shouldFetchLanguages) {
                loadLanguageSettings()
            }
            executeRemoteSubtitleSearch(trimmedId, initialLanguage)
            return
        }

        val expectedGeneration = sessionGeneration
        launchSlot(LoadSlot.REMOTE_SUBTITLES) {
            val (prefsResult, languagesResult) =
                coroutineScope {
                    val prefsDeferred =
                        async(Dispatchers.IO) {
                            try {
                                Result.success(core.userLanguagePreferences())
                            } catch (t: Throwable) {
                                Result.failure(t.asCoreErrorOrRethrow())
                            }
                        }
                    val languagesDeferred =
                        if (shouldFetchLanguages) {
                            async(Dispatchers.IO) {
                                try {
                                    Result.success(core.availableLanguages())
                                } catch (t: Throwable) {
                                    Result.failure(t.asCoreErrorOrRethrow())
                                }
                            }
                        } else {
                            null
                        }
                    prefsDeferred.await() to languagesDeferred?.await()
                }
            if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                return@launchSlot
            }
            val prefsError = prefsResult.exceptionOrNull()
            val languagesError = languagesResult?.exceptionOrNull()
            if (prefsError != null && handleSessionAuthError(prefsError, expectedGeneration)) {
                return@launchSlot
            }
            if (languagesError != null && handleSessionAuthError(languagesError, expectedGeneration)) {
                return@launchSlot
            }
            val loadedPrefs = prefsResult.getOrNull()
            val loadedLanguages: List<LanguageOption>? = languagesResult?.getOrNull()
            if (loadedPrefs != null && pendingLanguageUpdates == 0) {
                confirmedLanguagePrefs = loadedPrefs
            }
            val resolvedLanguage = resolveDefaultRemoteSubtitleLanguage(loadedPrefs)
            updateReady { current ->
                val nextLanguageSettings =
                    current.languageSettings.copy(
                        preferences =
                            if (loadedPrefs != null && pendingLanguageUpdates == 0) {
                                loadedPrefs
                            } else {
                                current.languageSettings.preferences
                            },
                        availableLanguages = loadedLanguages ?: current.languageSettings.availableLanguages,
                    )
                val activeSearch = current.remoteSubtitleSearch
                val nextSearch =
                    if (activeSearch != null && activeSearch.itemId == trimmedId && activeSearch.source == source) {
                        activeSearch.copy(languageCode = resolvedLanguage)
                    } else {
                        activeSearch
                    }
                current.copy(
                    languageSettings = nextLanguageSettings,
                    remoteSubtitleSearch = nextSearch,
                )
            }
            performRemoteSubtitleSearch(
                core = core,
                itemId = trimmedId,
                languageCode = resolvedLanguage,
                expectedGeneration = expectedGeneration,
            )
        }
    }

    private fun searchRemoteSubtitles(languageCode: String) {
        val normalized = languageCode.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return
        val active = currentReady()?.remoteSubtitleSearch ?: return
        if (active.downloadingSubtitleId != null) return
        updateReady { ready ->
            val current = ready.remoteSubtitleSearch ?: return@updateReady ready
            ready.copy(
                remoteSubtitleSearch =
                    current.copy(
                        languageCode = normalized,
                        results = emptyList(),
                        isSearching = true,
                        hasSearched = false,
                        error = null,
                        isPermissionDenied = false,
                        statusMessage = null,
                    ),
            )
        }
        executeRemoteSubtitleSearch(active.itemId, normalized)
    }

    private fun executeRemoteSubtitleSearch(
        itemId: String,
        languageCode: String,
    ) {
        val core = client ?: return
        val expectedGeneration = sessionGeneration
        launchSlot(LoadSlot.REMOTE_SUBTITLES) {
            performRemoteSubtitleSearch(
                core = core,
                itemId = itemId,
                languageCode = languageCode,
                expectedGeneration = expectedGeneration,
            )
        }
    }

    private suspend fun performRemoteSubtitleSearch(
        core: ButterfinClient,
        itemId: String,
        languageCode: String,
        expectedGeneration: Long,
    ) {
        try {
            val results =
                withContext(Dispatchers.IO) {
                    core.searchRemoteSubtitles(itemId, languageCode)
                }
            if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                return
            }
            updateReady { ready ->
                val current = ready.remoteSubtitleSearch ?: return@updateReady ready
                if (current.itemId != itemId || current.languageCode != languageCode) {
                    return@updateReady ready
                }
                ready.copy(
                    remoteSubtitleSearch =
                        current.copy(
                            results = results,
                            isSearching = false,
                            hasSearched = true,
                            error = null,
                            isPermissionDenied = false,
                        ),
                )
            }
            syncActiveSessionSummaryIfDual()
        } catch (t: Throwable) {
            val e = t.asCoreErrorOrRethrow()
            if (handleSessionAuthError(e, expectedGeneration)) return
            if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                return
            }
            val permissionDenied = e is ButterfinException.PermissionDenied
            updateReady { ready ->
                val current = ready.remoteSubtitleSearch ?: return@updateReady ready
                if (current.itemId != itemId || current.languageCode != languageCode) {
                    return@updateReady ready
                }
                ready.copy(
                    remoteSubtitleSearch =
                        current.copy(
                            results = emptyList(),
                            isSearching = false,
                            hasSearched = true,
                            isPermissionDenied = permissionDenied,
                            error = if (permissionDenied) null else e.displayMessage(),
                        ),
                )
            }
        }
    }

    private fun downloadRemoteSubtitle(event: AppEvent.DownloadRemoteSubtitle) {
        val core = client ?: return
        val ready = currentReady() ?: return
        val active = ready.remoteSubtitleSearch ?: return
        if (active.downloadingSubtitleId != null) return
        val trimmedSubtitleId = event.subtitleId.trim()
        if (trimmedSubtitleId.isEmpty()) return
        val expectedGeneration = sessionGeneration
        val selectedResult = active.results.firstOrNull { it.id == trimmedSubtitleId }
        val itemId = active.itemId
        val languageCode = active.languageCode
        val source = active.source

        updateReady { current ->
            val currentSearch = current.remoteSubtitleSearch ?: return@updateReady current
            current.copy(
                remoteSubtitleSearch =
                    currentSearch.copy(
                        downloadingSubtitleId = trimmedSubtitleId,
                        error = null,
                        isPermissionDenied = false,
                        statusMessage = null,
                    ),
            )
        }

        launchSlot(LoadSlot.REMOTE_SUBTITLES) {
            var markedPlayerReloading = false
            try {
                withContext(Dispatchers.IO) {
                    core.downloadRemoteSubtitle(itemId, trimmedSubtitleId)
                }
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                    return@launchSlot
                }
                syncActiveSessionSummaryIfDual()

                when (source) {
                    RemoteSubtitleSource.Player -> {
                        val topPlayer = currentReady()?.currentDestination as? AppDestination.Player
                        if (topPlayer == null || topPlayer.plan.itemId != itemId) {
                            updateReady { current -> current.copy(remoteSubtitleSearch = null) }
                            return@launchSlot
                        }
                        val currentPlan = topPlayer.plan
                        val previousTrackIndices = currentPlan.subtitleTracks.mapTo(HashSet()) { it.index }
                        val resumePositionMs =
                            (event.playerPositionMs ?: currentPlan.resumePositionMs.toLong()).coerceAtLeast(0L)
                        val audioStreamIndex = event.playerAudioStreamIndex ?: currentPlan.selectedAudioIndex
                        val previousSubtitleSelection =
                            event.playerSubtitleSelection ?: currentPlan.selectedSubtitle
                        val allowPassthrough =
                            _state.value.settings.audioNormalizationMode == AudioNormalizationMode.OFF

                        cancelSlot(LoadSlot.PLAYBACK)
                        markedPlayerReloading = true
                        updateReady { current ->
                            val top = current.backStack.lastOrNull() as? AppDestination.Player ?: return@updateReady current
                            if (top.plan.itemId != itemId) return@updateReady current
                            current.copy(
                                backStack = current.backStack.dropLast(1) + top.copy(isReloading = true),
                                transientError = null,
                            )
                        }

                        val (audioCodecs, videoCodecs) =
                            withContext(Dispatchers.IO) {
                                if (event.forceSafeAudio) {
                                    AudioCodecPreference.SafeFallback to detectSupportedVideoCodecs()
                                } else {
                                    runtime.detectDeviceCodecs(allowPassthrough = allowPassthrough)
                                }
                            }
                        val resolvedPlan =
                            withContext(Dispatchers.IO) {
                                core.resolvePlayback(
                                    currentPlan.itemId,
                                    PlaybackOptions(
                                        resume = true,
                                        startPositionMs = resumePositionMs.toULong(),
                                        maxBitrateBps = currentPlan.maxBitrateBps,
                                        mediaSourceId = currentPlan.mediaSourceId,
                                        audioStreamIndex = audioStreamIndex,
                                        subtitleSelection = previousSubtitleSelection,
                                        audioCodecs = audioCodecs,
                                        videoCodecs = videoCodecs,
                                        forceBurnInSubtitles = false,
                                        forceTranscode = event.forceTranscode,
                                        preference = PlaybackPreference.FORCE_ONLINE,
                                    ),
                                )
                            }
                        val downloadedTrack =
                            selectDownloadedSubtitleTrack(
                                previousTrackIndices = previousTrackIndices,
                                updatedTracks = resolvedPlan.subtitleTracks,
                                searchedLanguageCode = languageCode,
                                downloadedSubtitle = selectedResult,
                            )
                        val finalPlan =
                            if (downloadedTrack == null) {
                                resolvedPlan
                            } else {
                                val targetSelection = SubtitleSelection.Track(downloadedTrack.index)
                                if (canApplyDownloadedSubtitleLocally(resolvedPlan, downloadedTrack)) {
                                    resolvedPlan.copy(selectedSubtitle = targetSelection)
                                } else if (resolvedPlan.selectedSubtitle == targetSelection) {
                                    resolvedPlan
                                } else {
                                    val secondPlan =
                                        try {
                                            withContext(Dispatchers.IO) {
                                                core.resolvePlayback(
                                                    currentPlan.itemId,
                                                    PlaybackOptions(
                                                        resume = true,
                                                        startPositionMs = resumePositionMs.toULong(),
                                                        maxBitrateBps = currentPlan.maxBitrateBps,
                                                        mediaSourceId = currentPlan.mediaSourceId,
                                                        audioStreamIndex = audioStreamIndex,
                                                        subtitleSelection = targetSelection,
                                                        audioCodecs = audioCodecs,
                                                        videoCodecs = videoCodecs,
                                                        forceBurnInSubtitles = !downloadedTrack.directPlaySupported,
                                                        forceTranscode = event.forceTranscode,
                                                        preference = PlaybackPreference.FORCE_ONLINE,
                                                    ),
                                                )
                                            }
                                        } catch (t: Throwable) {
                                            if (resolvedPlan.playSessionId != currentPlan.playSessionId) {
                                                withContext(NonCancellable) {
                                                    reportPlaybackStoppedSilently(
                                                        core = core,
                                                        plan = resolvedPlan,
                                                        positionMs = resumePositionMs,
                                                        audioStreamIndex = audioStreamIndex,
                                                        subtitleSelection = resolvedPlan.selectedSubtitle,
                                                        expectedGeneration = expectedGeneration,
                                                    )
                                                }
                                            }
                                            throw t
                                        }
                                    if (
                                        resolvedPlan.playSessionId != currentPlan.playSessionId &&
                                        resolvedPlan.playSessionId != secondPlan.playSessionId
                                    ) {
                                        reportPlaybackStoppedSilently(
                                            core = core,
                                            plan = resolvedPlan,
                                            positionMs = resumePositionMs,
                                            audioStreamIndex = audioStreamIndex,
                                            subtitleSelection = resolvedPlan.selectedSubtitle,
                                            expectedGeneration = expectedGeneration,
                                        )
                                    }
                                    secondPlan
                                }
                            }
                        if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                            if (
                                sessionGeneration == expectedGeneration &&
                                finalPlan.playSessionId != currentPlan.playSessionId
                            ) {
                                withContext(NonCancellable) {
                                    reportPlaybackStoppedSilently(
                                        core = core,
                                        plan = finalPlan,
                                        positionMs = resumePositionMs,
                                        audioStreamIndex = audioStreamIndex,
                                        subtitleSelection = finalPlan.selectedSubtitle,
                                        expectedGeneration = expectedGeneration,
                                    )
                                }
                            }
                            return@launchSlot
                        }
                        val latestTop = currentReady()?.currentDestination as? AppDestination.Player
                        if (latestTop == null || latestTop.plan.itemId != itemId) {
                            if (finalPlan.playSessionId != currentPlan.playSessionId) {
                                reportPlaybackStoppedSilently(
                                    core = core,
                                    plan = finalPlan,
                                    positionMs = resumePositionMs,
                                    audioStreamIndex = audioStreamIndex,
                                    subtitleSelection = finalPlan.selectedSubtitle,
                                    expectedGeneration = expectedGeneration,
                                )
                            }
                            updateReady { current ->
                                if (current.remoteSubtitleSearch?.itemId == itemId) {
                                    current.copy(remoteSubtitleSearch = null)
                                } else {
                                    current
                                }
                            }
                            return@launchSlot
                        }
                        if (finalPlan.playSessionId != currentPlan.playSessionId) {
                            reportPlaybackStoppedSilently(
                                core = core,
                                plan = currentPlan,
                                positionMs = resumePositionMs,
                                audioStreamIndex = audioStreamIndex,
                                subtitleSelection = previousSubtitleSelection,
                                expectedGeneration = expectedGeneration,
                            )
                        }
                        if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                            if (
                                sessionGeneration == expectedGeneration &&
                                finalPlan.playSessionId != currentPlan.playSessionId
                            ) {
                                withContext(NonCancellable) {
                                    reportPlaybackStoppedSilently(
                                        core = core,
                                        plan = finalPlan,
                                        positionMs = resumePositionMs,
                                        audioStreamIndex = audioStreamIndex,
                                        subtitleSelection = finalPlan.selectedSubtitle,
                                        expectedGeneration = expectedGeneration,
                                    )
                                }
                            }
                            return@launchSlot
                        }
                        updateReady { current ->
                            val top = current.backStack.lastOrNull() as? AppDestination.Player
                            if (top == null || top.plan.itemId != itemId) {
                                return@updateReady current.copy(remoteSubtitleSearch = null)
                            }
                            current.copy(
                                backStack =
                                    current.backStack.dropLast(1) +
                                        top.copy(
                                            plan = finalPlan,
                                            isReloading = false,
                                        ),
                                remoteSubtitleSearch = null,
                                transientError = null,
                            )
                        }
                        syncActiveSessionSummaryIfDual()
                    }

                    RemoteSubtitleSource.Detail -> {
                        val confirmation = localizedString(R.string.remote_subtitles_downloaded)
                        updateReady { current ->
                            val currentSearch = current.remoteSubtitleSearch ?: return@updateReady current
                            if (currentSearch.itemId != itemId) return@updateReady current
                            current.copy(
                                remoteSubtitleSearch =
                                    currentSearch.copy(
                                        downloadingSubtitleId = null,
                                        error = null,
                                        isPermissionDenied = false,
                                        statusMessage = confirmation,
                                    ),
                            )
                        }
                        refreshDetailSilently(itemId)
                    }
                }
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (handleSessionAuthError(e, expectedGeneration)) return@launchSlot
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                    return@launchSlot
                }
                val permissionDenied = e is ButterfinException.PermissionDenied
                updateReady { current ->
                    val nextBackStack =
                        if (markedPlayerReloading) {
                            val top = current.backStack.lastOrNull() as? AppDestination.Player
                            if (top != null && top.plan.itemId == itemId && top.isReloading) {
                                current.backStack.dropLast(1) + top.copy(isReloading = false)
                            } else {
                                current.backStack
                            }
                        } else {
                            current.backStack
                        }
                    val currentSearch = current.remoteSubtitleSearch
                    current.copy(
                        backStack = nextBackStack,
                        remoteSubtitleSearch =
                            currentSearch
                                ?.takeIf { it.itemId == itemId }
                                ?.copy(
                                    results = if (permissionDenied) emptyList() else currentSearch.results,
                                    downloadingSubtitleId = null,
                                    isPermissionDenied = permissionDenied,
                                    error = if (permissionDenied) null else e.displayMessage(),
                                    statusMessage = null,
                                ) ?: currentSearch,
                    )
                }
            }
        }
    }

    private fun dismissRemoteSubtitleSearch() {
        if (!canDismissRemoteSubtitleSearch(currentReady()?.remoteSubtitleSearch)) return
        cancelSlot(LoadSlot.REMOTE_SUBTITLES)
        updateReady { ready ->
            if (ready.remoteSubtitleSearch == null) {
                ready
            } else {
                ready.copy(remoteSubtitleSearch = null)
            }
        }
    }

    private fun refreshActiveBackStack(
        excludeDetailId: String? = null,
        refreshResumableLibrary: Boolean = false,
        reloadSeriesOverview: Boolean = false,
    ) {
        val ready = currentReady() ?: return
        val topDetail =
            ready.backStack
                .asReversed()
                .filterIsInstance<AppDestination.Detail>()
                .firstOrNull { it.itemId != excludeDetailId }
        if (topDetail != null) {
            refreshDetailSilently(topDetail.itemId)
        }

        val topSeries =
            ready.backStack
                .asReversed()
                .filterIsInstance<AppDestination.Series>()
                .firstOrNull()
        if (topSeries != null) {
            refreshSeriesSilently(
                seriesId = topSeries.seriesId,
                forceOverviewReload = reloadSeriesOverview,
            )
        }

        val topCollection =
            ready.backStack
                .asReversed()
                .filterIsInstance<AppDestination.Collection>()
                .firstOrNull()
        if (topCollection != null) {
            refreshCollectionSilently(topCollection.collectionId)
        }

        val topGenre =
            ready.backStack
                .asReversed()
                .filterIsInstance<AppDestination.Genre>()
                .firstOrNull()
        if (topGenre != null) {
            refreshGenreSilently(topGenre.genre)
        }

        val activeLib = ready.library
        val shouldRefreshLibrary =
            activeLib != null &&
                !activeLib.isLoading &&
                jobs[LoadSlot.LIBRARY]?.isActive != true &&
                (
                    activeLib.downloadedOnly ||
                        (refreshResumableLibrary && activeLib.filters.watchStatus == WatchStatusFilter.RESUMABLE)
                )
        if (shouldRefreshLibrary) {
            loadLibrary(activeLib, silent = activeLib.items.isNotEmpty())
        }

        if (ready.backStack.any { it == AppDestination.Favorites } &&
            ready.favorites.isStale &&
            !ready.favorites.isLoading &&
            pendingFavoriteUpdates.isEmpty() &&
            pendingPlayedUpdates.isEmpty()
        ) {
            loadFavorites(
                unwatchedOnly = ready.favorites.unwatchedOnly,
                resetFeed = false,
                silent = true,
            )
        }
    }

    private fun refreshDetailSilently(itemId: String) {
        val core = client ?: return
        val current = currentReady()?.detailById?.get(itemId) ?: return
        if (current.isLoading || current.isUpdatingPlayed || current.isUpdatingFavorite) return
        val expectedGeneration = sessionGeneration
        launchSlot(LoadSlot.DETAIL) {
            try {
                val detail = withContext(Dispatchers.IO) { core.itemDetail(itemId) }
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val existing = ready.detailById[itemId] ?: return@updateReady ready
                    ready.copy(
                        detailById =
                            ready.detailById + (
                                itemId to
                                    existing.copy(
                                        detail = detail,
                                        isLoading = false,
                                    )
                            ),
                    )
                }
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (sessionGeneration != expectedGeneration) return@launchSlot
                Log.w(TAG, "Silent detail refresh failed for $itemId: ${e.displayMessage()}")
            }
        }
    }

    private fun refreshSeriesSilently(
        seriesId: String,
        forceOverviewReload: Boolean = false,
    ) {
        val core = client ?: return
        val current = currentReady()?.seriesById?.get(seriesId) ?: return
        if (current.isLoading || current.isLoadingSeason) return
        val expectedGeneration = sessionGeneration
        val selectedSeasonId = current.overview?.selectedSeasonId
        if (selectedSeasonId != null && !forceOverviewReload) {
            launchSlot(LoadSlot.SEASON) {
                try {
                    val episodes =
                        withContext(Dispatchers.IO) {
                            core.seasonEpisodes(seriesId, selectedSeasonId)
                        }
                    if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                    updateReady { ready ->
                        val existing = ready.seriesById[seriesId] ?: return@updateReady ready
                        val currentOverview = existing.overview
                        if (currentOverview == null || currentOverview.selectedSeasonId != selectedSeasonId) {
                            return@updateReady ready
                        }
                        ready.copy(
                            seriesById =
                                ready.seriesById + (
                                    seriesId to
                                        existing.copy(
                                            overview = currentOverview.copy(episodes = episodes),
                                        )
                                ),
                        )
                    }
                } catch (t: Throwable) {
                    val e = t.asCoreErrorOrRethrow()
                    if (sessionGeneration != expectedGeneration) return@launchSlot
                    Log.w(TAG, "Silent season refresh failed for $seriesId/$selectedSeasonId: ${e.displayMessage()}")
                }
            }
        } else {
            launchSlot(LoadSlot.SERIES) {
                try {
                    seriesTrackPrefsMutex.withLock {}
                    if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) {
                        return@launchSlot
                    }
                    val overview =
                        withContext(Dispatchers.IO) {
                            val loaded = core.seriesOverview(seriesId)
                            if (
                                selectedSeasonId != null &&
                                selectedSeasonId != loaded.selectedSeasonId &&
                                loaded.seasons.any { it.id == selectedSeasonId }
                            ) {
                                val episodes = core.seasonEpisodes(seriesId, selectedSeasonId)
                                loaded.copy(selectedSeasonId = selectedSeasonId, episodes = episodes)
                            } else {
                                loaded
                            }
                        }
                    if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                    val hasPendingTrackUpdate = (pendingSeriesTrackUpdates[seriesId] ?: 0) > 0
                    if (!hasPendingTrackUpdate) {
                        confirmedSeriesTrackPrefs[seriesId] = overview.savedTrackPreference
                    }
                    updateReady { ready ->
                        val existing = ready.seriesById[seriesId] ?: return@updateReady ready
                        val mergedOverview =
                            if (hasPendingTrackUpdate) {
                                overview.copy(savedTrackPreference = existing.overview?.savedTrackPreference)
                            } else {
                                overview
                            }
                        ready.copy(
                            seriesById =
                                ready.seriesById + (
                                    seriesId to
                                        existing.copy(
                                            overview = mergedOverview,
                                            isLoading = false,
                                        )
                                ),
                        )
                    }
                } catch (t: Throwable) {
                    val e = t.asCoreErrorOrRethrow()
                    if (sessionGeneration != expectedGeneration) return@launchSlot
                    Log.w(TAG, "Silent series refresh failed for $seriesId: ${e.displayMessage()}")
                }
            }
        }
    }

    private fun refreshCollectionSilently(collectionId: String) {
        val core = client ?: return
        val current = currentReady()?.collectionById?.get(collectionId) ?: return
        if (current.isLoading) return
        val expectedGeneration = sessionGeneration
        launchSlot(LoadSlot.COLLECTION) {
            try {
                val items = withContext(Dispatchers.IO) { core.collectionItems(collectionId) }
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val existing = ready.collectionById[collectionId] ?: return@updateReady ready
                    ready.copy(
                        collectionById =
                            ready.collectionById + (
                                collectionId to existing.copy(items = items, isLoading = false)
                            ),
                    )
                }
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (sessionGeneration != expectedGeneration) return@launchSlot
                Log.w(TAG, "Silent collection refresh failed for $collectionId: ${e.displayMessage()}")
            }
        }
    }

    private fun refreshGenreSilently(genre: String) {
        val core = client ?: return
        val current = currentReady()?.genreByName?.get(genre) ?: return
        if (current.isLoading) return
        val expectedGeneration = sessionGeneration
        launchSlot(LoadSlot.GENRE) {
            try {
                val items = withContext(Dispatchers.IO) { core.genreItems(genre, GENRE_ITEMS_LIMIT) }
                if (!currentCoroutineContext().isActive || sessionGeneration != expectedGeneration) return@launchSlot
                updateReady { ready ->
                    val existing = ready.genreByName[genre] ?: return@updateReady ready
                    ready.copy(
                        genreByName =
                            ready.genreByName + (
                                genre to existing.copy(items = items, isLoading = false)
                            ),
                    )
                }
            } catch (t: Throwable) {
                val e = t.asCoreErrorOrRethrow()
                if (sessionGeneration != expectedGeneration) return@launchSlot
                Log.w(TAG, "Silent genre refresh failed for $genre: ${e.displayMessage()}")
            }
        }
    }

    override fun onCleared() {
        isSigningOut = false
        _localNetworkPermissionRequests.close()
        _notificationPermissionRequests.close()
        remotePlaybackBridgeJob?.cancel()
        remotePlaybackBridgeJob = null
        remotePlaybackServiceController.unbindAndStop()
        RemotePlaybackBridge.detachController(remotePlaybackCommands)
        invalidateSessionState()
        audioOffsetPersistJob?.cancel()
        audioOffsetPersistJob = null
        val finalAudioOffset = pendingAudioOffsetMs
        pendingAudioOffsetMs = null
        val closing = client
        client = null
        remoteGateway = null
        if (closing != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    closing.disconnectRemoteSession()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Throwable) {
                    Log.w(TAG, "Failed to disconnect remote session on close", e)
                }
                settingsMutex.withLock {
                    if (finalAudioOffset != null) {
                        try {
                            closing.setAudioOffsetMs(finalAudioOffset)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (e: Throwable) {
                            Log.w(TAG, "Failed to flush pending audio offset on close", e)
                        }
                    }
                }
            }
        }
    }
}

private fun collectLocalIpv4BroadcastAddresses(): List<String> {
    val interfaces =
        try {
            NetworkInterface.getNetworkInterfaces() ?: return emptyList()
        } catch (e: SocketException) {
            Log.w(TAG, "Failed to enumerate network interfaces for server discovery", e)
            return emptyList()
        } catch (e: SecurityException) {
            Log.w(TAG, "Blocked from enumerating network interfaces for server discovery", e)
            return emptyList()
        }
    val broadcasts = LinkedHashSet<String>()
    while (interfaces.hasMoreElements()) {
        val iface = interfaces.nextElement()
        val addresses =
            try {
                if (iface.isUp && !iface.isLoopback && !iface.isPointToPoint) {
                    iface.interfaceAddresses.orEmpty()
                } else {
                    emptyList()
                }
            } catch (_: SocketException) {
                emptyList()
            } catch (_: SecurityException) {
                emptyList()
            }
        for (ifaceAddr in addresses) {
            val host = (ifaceAddr.broadcast as? Inet4Address)?.hostAddress
            if (!host.isNullOrBlank()) {
                broadcasts.add(host)
            }
        }
    }
    return broadcasts.toList()
}

internal fun Throwable.asCoreErrorOrRethrow(): Throwable =
    when (this) {
        is CancellationException -> {
            throw this
        }

        is ButterfinException -> {
            this
        }

        is InternalException,
        is IllegalStateException,
        is LinkageError,
        -> {
            Log.e(TAG, "Unexpected core boundary failure", this)
            this
        }

        else -> {
            throw this
        }
    }

internal fun Throwable.displayMessage(): String =
    when (this) {
        is ButterfinException.InvalidUrl -> reason.ifBlank { toString() }

        is ButterfinException.InvalidInput -> reason.ifBlank { toString() }

        is ButterfinException.Auth -> reason.ifBlank { toString() }

        is ButterfinException.PermissionDenied -> reason.ifBlank { toString() }

        is ButterfinException.Network -> reason.ifBlank { toString() }

        is ButterfinException.Decode -> reason.ifBlank { toString() }

        is ButterfinException.Storage -> reason.ifBlank { toString() }

        is ButterfinException.Http ->
            if (reason.isNotBlank()) "HTTP $status: $reason" else "HTTP $status"

        is ButterfinException.NotSignedIn -> "Not signed in"

        is ButterfinException.ServerMismatch -> "Server mismatch"

        else -> message?.takeIf { it.isNotBlank() } ?: toString()
    }

private fun ButterfinException.isTransientQuickConnectError(): Boolean =
    when (this) {
        is ButterfinException.Network,
        is ButterfinException.Http,
        -> true

        is ButterfinException.Auth,
        is ButterfinException.PermissionDenied,
        is ButterfinException.InvalidUrl,
        is ButterfinException.InvalidInput,
        is ButterfinException.Decode,
        is ButterfinException.NotSignedIn,
        is ButterfinException.Storage,
        is ButterfinException.ServerMismatch,
        -> false
    }

internal fun resolveServerEndpointsValidationError(
    app: Application,
    localUrl: String,
    remoteUrl: String,
): String? {
    val localizedApp = AppLocaleManager.localizedContext(app)
    val trimmedLocal = localUrl.trim()
    val trimmedRemote = remoteUrl.trim()
    if (trimmedLocal.isEmpty() && trimmedRemote.isEmpty()) {
        return localizedApp.getString(R.string.settings_server_urls_error_both_empty)
    }
    if (
        trimmedLocal.isNotEmpty() &&
        trimmedRemote.isNotEmpty() &&
        normalizeEndpointUrlForComparison(trimmedLocal) == normalizeEndpointUrlForComparison(trimmedRemote)
    ) {
        return localizedApp.getString(R.string.settings_server_urls_error_duplicate)
    }
    return null
}

private fun normalizeEndpointUrlForComparison(raw: String): String {
    val trimmed = raw.trim().trimEnd('/')
    val schemeIndex = trimmed.indexOf("://")
    if (schemeIndex < 0) return trimmed
    val scheme = trimmed.substring(0, schemeIndex).lowercase(Locale.ROOT)
    val rest = trimmed.substring(schemeIndex + 3)
    val suffixIndex = rest.indexOfAny(charArrayOf('/', '?', '#')).let { if (it < 0) rest.length else it }
    val authority = rest.substring(0, suffixIndex)
    val suffix = rest.substring(suffixIndex)
    val atIndex = authority.lastIndexOf('@')
    val normalizedAuthority =
        if (atIndex >= 0) {
            authority.substring(0, atIndex + 1) + authority.substring(atIndex + 1).lowercase(Locale.ROOT)
        } else {
            authority.lowercase(Locale.ROOT)
        }
    return "$scheme://$normalizedAuthority$suffix"
}

internal fun formatServerEndpointsError(
    app: Application,
    error: Throwable,
): String {
    val localizedApp = AppLocaleManager.localizedContext(app)
    return when (error) {
        is ButterfinException.ServerMismatch -> {
            val serverName = error.actualServerName.trim()
            if (serverName.isNotEmpty()) {
                localizedApp.getString(R.string.settings_server_urls_error_mismatch_named, serverName)
            } else {
                localizedApp.getString(R.string.settings_server_urls_error_mismatch)
            }
        }

        is ButterfinException.InvalidUrl -> {
            localizedApp.getString(R.string.settings_server_urls_error_invalid_url)
        }

        is ButterfinException.Network -> {
            localizedApp.getString(R.string.settings_server_urls_error_unreachable)
        }

        is ButterfinException.InvalidInput,
        is ButterfinException.Auth,
        is ButterfinException.PermissionDenied,
        is ButterfinException.NotSignedIn,
        is ButterfinException.Http,
        is ButterfinException.Decode,
        is ButterfinException.Storage,
        -> error.displayMessage()

        else -> error.displayMessage()
    }
}

internal fun shouldPollLibraryScan(
    isAppForegrounded: Boolean,
    currentDestination: AppDestination?,
): Boolean = isAppForegrounded && currentDestination == AppDestination.Settings

internal fun isQuickConnectPollExhausted(
    attempts: Int,
    elapsedMs: Long,
    maxAttempts: Int = QUICK_CONNECT_MAX_POLL_ATTEMPTS,
    maxDurationMs: Long = QUICK_CONNECT_MAX_DURATION_MS,
): Boolean = attempts >= maxAttempts || elapsedMs >= maxDurationMs

internal fun shouldResumeQuickConnectPolling(
    isAppForegrounded: Boolean,
    state: AppUiState,
): Boolean {
    if (!isAppForegrounded) return false
    val signIn = state as? AppUiState.SignIn ?: return false
    if (signIn.connection == null) return false
    val mode = signIn.authMode as? SignInAuthMode.QuickConnect ?: return false
    return mode.session != null && !mode.isStarting && !mode.isCompleting && !mode.isExpired
}

private inline fun <T> List<T>.mapPreserving(transform: (T) -> T): List<T> {
    var result: MutableList<T>? = null
    for (index in indices) {
        val item = this[index]
        val mapped = transform(item)
        if (mapped !== item) {
            if (result == null) {
                result = ArrayList(size)
                for (prefix in 0 until index) {
                    result.add(this[prefix])
                }
            }
            result.add(mapped)
        } else if (result != null) {
            result.add(item)
        }
    }
    return result ?: this
}

private inline fun <K, V> Map<K, V>.mapValuesPreserving(transform: (K, V) -> V): Map<K, V> {
    if (isEmpty()) return this
    var result: LinkedHashMap<K, V>? = null
    for ((key, value) in entries) {
        val mapped = transform(key, value)
        if (mapped !== value) {
            if (result == null) {
                result = LinkedHashMap(size)
                for ((prefixKey, prefixValue) in entries) {
                    if (prefixKey == key) break
                    result[prefixKey] = prefixValue
                }
            }
            result[key] = mapped
        } else if (result != null) {
            result[key] = value
        }
    }
    return result ?: this
}

private inline fun <T : Any> List<T>.mapNotNullPreserving(transform: (T) -> T?): List<T> {
    var result: MutableList<T>? = null
    for (index in indices) {
        val item = this[index]
        val mapped = transform(item)
        if (mapped !== item) {
            if (result == null) {
                result = ArrayList(size)
                for (prefix in 0 until index) {
                    result.add(this[prefix])
                }
            }
            if (mapped != null) {
                result.add(mapped)
            }
        } else if (result != null) {
            result.add(item)
        }
    }
    return result ?: this
}

internal fun List<MediaCard>.mapMatchingCard(
    itemId: String,
    updateCard: (MediaCard) -> MediaCard,
): List<MediaCard> =
    mapPreserving { card ->
        if (card.id == itemId) {
            val updated = updateCard(card)
            if (updated == card) card else updated
        } else {
            card
        }
    }

private fun ReadyState.pruneOffStackStates(): ReadyState {
    val activeSeriesIds = backStack.mapNotNull { (it as? AppDestination.Series)?.seriesId }.toSet()
    val activeDetailIds = backStack.mapNotNull { (it as? AppDestination.Detail)?.itemId }.toSet()
    val activeCollectionIds = backStack.mapNotNull { (it as? AppDestination.Collection)?.collectionId }.toSet()
    val activeGenres = backStack.mapNotNull { (it as? AppDestination.Genre)?.genre }.toSet()
    val nextSeries =
        if (seriesById.keys.all { it in activeSeriesIds }) {
            seriesById
        } else {
            seriesById.filterKeys { it in activeSeriesIds }
        }
    val nextDetail =
        if (detailById.keys.all { it in activeDetailIds }) {
            detailById
        } else {
            detailById.filterKeys { it in activeDetailIds }
        }
    val nextCollections =
        if (collectionById.keys.all { it in activeCollectionIds }) {
            collectionById
        } else {
            collectionById.filterKeys { it in activeCollectionIds }
        }
    val nextGenres =
        if (genreByName.keys.all { it in activeGenres }) {
            genreByName
        } else {
            genreByName.filterKeys { it in activeGenres }
        }
    if (
        nextSeries === seriesById &&
        nextDetail === detailById &&
        nextCollections === collectionById &&
        nextGenres === genreByName
    ) {
        return this
    }
    return copy(
        seriesById = nextSeries,
        detailById = nextDetail,
        collectionById = nextCollections,
        genreByName = nextGenres,
    )
}

internal fun ReadyState.normalizedForSuspend(): ReadyState {
    val nextHome = if (home.isRefreshing) home.copy(isRefreshing = false) else home
    val nextFavorites = if (favorites.isLoading) favorites.copy(isLoading = false) else favorites
    val nextLibrary =
        library?.let { lib ->
            if (lib.isLoading || lib.isRefreshing || lib.isLoadingMore || lib.isLoadingFilterOptions) {
                lib.copy(
                    isLoading = false,
                    isRefreshing = false,
                    isLoadingMore = false,
                    isLoadingFilterOptions = false,
                )
            } else {
                lib
            }
        }
    val nextSearch = if (search.isSearching) search.copy(isSearching = false) else search
    val nextLanguageSettings =
        if (languageSettings.isLoading || languageSettings.isUpdating) {
            languageSettings.copy(isLoading = false, isUpdating = false)
        } else {
            languageSettings
        }
    val nextLibraryScan =
        if (libraryScan.isTriggering || libraryScan.isRunning || libraryScan.progressPercent != null) {
            libraryScan.copy(
                isTriggering = false,
                isRunning = false,
                progressPercent = null,
            )
        } else {
            libraryScan
        }
    val nextSeries =
        seriesById.mapValuesPreserving { _, state ->
            if (state.isLoading || state.isLoadingSeason) {
                state.copy(isLoading = false, isLoadingSeason = false)
            } else {
                state
            }
        }
    val nextDetail =
        detailById.mapValuesPreserving { _, state ->
            if (state.isLoading || state.isUpdatingPlayed || state.isUpdatingFavorite) {
                state.copy(
                    isLoading = false,
                    isUpdatingPlayed = false,
                    isUpdatingFavorite = false,
                )
            } else {
                state
            }
        }
    val nextCollections =
        collectionById.mapValuesPreserving { _, state ->
            if (state.isLoading) state.copy(isLoading = false) else state
        }
    val nextGenres =
        genreByName.mapValuesPreserving { _, state ->
            if (state.isLoading) state.copy(isLoading = false) else state
        }
    val nextBackStack =
        backStack.mapPreserving { dest ->
            if (dest is AppDestination.Player && dest.isReloading) {
                dest.copy(isReloading = false)
            } else {
                dest
            }
        }
    if (
        !isOpeningPlayback &&
        accountPin == null &&
        removingServerId == null &&
        serverEndpointsEditor == null &&
        quickConnectAuthorize == QuickConnectAuthorizeState() &&
        contextMenu == null &&
        remoteSubtitleSearch == null &&
        downloadSheet == null &&
        nextHome === home &&
        nextFavorites === favorites &&
        nextLibrary === library &&
        nextSearch === search &&
        nextLanguageSettings === languageSettings &&
        nextLibraryScan === libraryScan &&
        nextSeries === seriesById &&
        nextDetail === detailById &&
        nextCollections === collectionById &&
        nextGenres === genreByName &&
        nextBackStack === backStack
    ) {
        return this
    }
    return copy(
        isOpeningPlayback = false,
        accountPin = null,
        removingServerId = null,
        serverEndpointsEditor = null,
        quickConnectAuthorize = QuickConnectAuthorizeState(),
        contextMenu = null,
        remoteSubtitleSearch = null,
        downloadSheet = null,
        home = nextHome,
        favorites = nextFavorites,
        library = nextLibrary,
        search = nextSearch,
        languageSettings = nextLanguageSettings,
        libraryScan = nextLibraryScan,
        seriesById = nextSeries,
        detailById = nextDetail,
        collectionById = nextCollections,
        genreByName = nextGenres,
        backStack = nextBackStack,
    )
}

internal fun ReadyState.reconcileLanguageSettings(
    confirmedPrefs: LanguagePreferences?,
    hasPendingUpdates: Boolean,
): ReadyState {
    val current = languageSettings
    val nextPrefs =
        if (!hasPendingUpdates && confirmedPrefs != null) {
            confirmedPrefs
        } else {
            current.preferences
        }
    val nextIsUpdating = hasPendingUpdates
    if (nextPrefs == current.preferences && nextIsUpdating == current.isUpdating) {
        return this
    }
    return copy(
        languageSettings =
            current.copy(
                preferences = nextPrefs,
                isUpdating = nextIsUpdating,
            ),
    )
}

internal fun ReadyState.withItemPlayed(
    itemId: String,
    played: Boolean,
): ReadyState {
    val updateCard: (MediaCard) -> MediaCard = { card ->
        card.copy(
            isPlayed = played,
            progressFraction = null,
            canResume = false,
            badge =
                when (card.badge) {
                    is CardBadge.RemainingMinutes,
                    CardBadge.NextUp,
                    -> null

                    is CardBadge.UnwatchedCount,
                    null,
                    -> card.badge
                },
        )
    }
    val mapped =
        mapItemState(
            itemId = itemId,
            updateCard = updateCard,
            updateEpisode = { episode ->
                episode.copy(
                    isPlayed = played,
                    progressFraction = null,
                    resumePositionMs = 0UL,
                    remainingMinutes = null,
                    canResume = false,
                )
            },
            updateDetail = { detail ->
                detail.copy(
                    isPlayed = played,
                    progressFraction = null,
                    resumePositionMs = 0UL,
                    canStartOver = false,
                )
            },
        )
    val nextFavorites =
        when {
            played && favorites.unwatchedOnly -> favorites.withoutItem(itemId)
            !played && favorites.unwatchedOnly -> favorites.mapCards(itemId, updateCard).copy(isStale = true)
            else -> favorites.mapCards(itemId, updateCard)
        }
    val hasRelatedSeriesOrEpisodes =
        favorites.hasLoaded && (
            favorites.feed.episodes.any { it.seriesId == itemId } ||
                (favorites.findCard(itemId) == null && favorites.feed.series.isNotEmpty())
        )
    val resolvedFavorites =
        if (hasRelatedSeriesOrEpisodes && !nextFavorites.isStale) {
            nextFavorites.copy(isStale = true)
        } else {
            nextFavorites
        }
    return if (resolvedFavorites === mapped.favorites) {
        mapped
    } else {
        mapped.copy(favorites = resolvedFavorites)
    }
}

internal fun ReadyState.withItemFavorite(
    itemId: String,
    favorite: Boolean,
): ReadyState {
    val mapped =
        mapItemState(
            itemId = itemId,
            updateCard = { card -> card.copy(isFavorite = favorite) },
            updateEpisode = { episode -> episode.copy(isFavorite = favorite) },
            updateDetail = { detail -> detail.copy(isFavorite = favorite) },
        )
    val nextFavorites =
        if (favorite) {
            val updated = favorites.mapCards(itemId) { card -> card.copy(isFavorite = true) }
            if (updated.isStale) updated else updated.copy(isStale = true)
        } else {
            favorites.withoutItem(itemId)
        }
    return if (nextFavorites === mapped.favorites) {
        mapped
    } else {
        mapped.copy(favorites = nextFavorites)
    }
}

internal data class RemovedContinueWatchingCard(
    val railId: String,
    val railIndex: Int,
    val cardIndex: Int,
    val card: MediaCard,
)

internal data class ResumeCardProgress(
    val progressFraction: Float?,
    val canResume: Boolean,
    val remainingBadge: CardBadge.RemainingMinutes?,
)

internal data class ResumeEpisodeProgress(
    val progressFraction: Float?,
    val resumePositionMs: ULong,
    val remainingMinutes: UInt?,
    val canResume: Boolean,
)

internal data class ResumeDetailProgress(
    val progressFraction: Float?,
    val resumePositionMs: ULong,
    val canStartOver: Boolean,
)

internal data class ResumeRollbackSnapshot(
    val itemId: String,
    val wasPlayed: Boolean,
    val removedContinueWatching: RemovedContinueWatchingCard?,
    val cardProgress: ResumeCardProgress?,
    val episodeProgress: ResumeEpisodeProgress?,
    val detailProgress: ResumeDetailProgress?,
)

private data class ItemWatchFlags(
    val isPlayed: Boolean,
    val isFavorite: Boolean,
)

internal fun ReadyState.withoutCachedResumableLibraries(): ReadyState {
    if (cachedLibrariesById.values.none { it.filters.watchStatus == WatchStatusFilter.RESUMABLE }) {
        return this
    }
    return copy(
        cachedLibrariesById =
            cachedLibrariesById.filterValues { it.filters.watchStatus != WatchStatusFilter.RESUMABLE },
    )
}

private fun ReadyState.findMatchingCard(predicate: (MediaCard) -> Boolean): MediaCard? {
    home.rails.firstNotNullOfOrNull { it.items.firstOrNull(predicate) }?.let { return it }
    library?.items?.firstOrNull(predicate)?.let { return it }
    cachedLibrariesById.values.firstNotNullOfOrNull { it.items.firstOrNull(predicate) }?.let { return it }
    val feed = favorites.feed
    feed.movies.firstOrNull(predicate)?.let { return it }
    feed.series.firstOrNull(predicate)?.let { return it }
    feed.episodes.firstOrNull(predicate)?.let { return it }
    search.results.firstOrNull(predicate)?.let { return it }
    for (state in detailById.values) {
        val detail = state.detail ?: continue
        detail.similar.firstOrNull(predicate)?.let { return it }
        detail.extras.firstOrNull(predicate)?.let { return it }
    }
    collectionById.values.firstNotNullOfOrNull { it.items.firstOrNull(predicate) }?.let { return it }
    return genreByName.values.firstNotNullOfOrNull { it.items.firstOrNull(predicate) }
}

private fun ReadyState.findItemWatchFlags(itemId: String): ItemWatchFlags? {
    detailById[itemId]?.detail?.let { return ItemWatchFlags(it.isPlayed, it.isFavorite) }
    for (state in seriesById.values) {
        val episode = state.overview?.episodes?.firstOrNull { it.id == itemId } ?: continue
        return ItemWatchFlags(episode.isPlayed, episode.isFavorite)
    }
    return findMatchingCard { it.id == itemId }?.let { ItemWatchFlags(it.isPlayed, it.isFavorite) }
}

private fun clearCardResume(card: MediaCard): MediaCard {
    val nextBadge =
        when (card.badge) {
            is CardBadge.RemainingMinutes -> null

            CardBadge.NextUp,
            is CardBadge.UnwatchedCount,
            null,
            -> card.badge
        }
    return if (card.progressFraction == null && !card.canResume && nextBadge === card.badge) {
        card
    } else {
        card.copy(
            progressFraction = null,
            canResume = false,
            badge = nextBadge,
        )
    }
}

private fun clearEpisodeResume(episode: EpisodeItem): EpisodeItem =
    if (
        episode.progressFraction == null &&
        episode.resumePositionMs == 0UL &&
        episode.remainingMinutes == null &&
        !episode.canResume
    ) {
        episode
    } else {
        episode.copy(
            progressFraction = null,
            resumePositionMs = 0UL,
            remainingMinutes = null,
            canResume = false,
        )
    }

private fun clearDetailResume(detail: ItemDetail): ItemDetail =
    if (
        detail.progressFraction == null &&
        detail.resumePositionMs == 0UL &&
        !detail.canStartOver
    ) {
        detail
    } else {
        detail.copy(
            progressFraction = null,
            resumePositionMs = 0UL,
            canStartOver = false,
        )
    }

private fun HomeState.withItemResumeCleared(itemId: String): HomeState {
    val nextRails =
        rails.mapNotNullPreserving { rail ->
            when (rail.kind) {
                RailKind.ContinueWatching -> {
                    val hasItem = rail.items.any { it.id == itemId }
                    if (!hasItem) {
                        rail
                    } else {
                        val remaining = rail.items.filterNot { it.id == itemId }
                        if (remaining.isEmpty()) null else rail.copy(items = remaining)
                    }
                }

                RailKind.Downloads,
                RailKind.Favorites,
                RailKind.Collections,
                is RailKind.Latest,
                -> {
                    val nextItems = rail.items.mapMatchingCard(itemId, ::clearCardResume)
                    if (nextItems === rail.items) rail else rail.copy(items = nextItems)
                }
            }
        }
    return if (nextRails === rails) this else copy(rails = nextRails)
}

internal fun ReadyState.withItemResumeCleared(itemId: String): ReadyState {
    val mapped =
        mapItemState(
            itemId = itemId,
            updateCard = ::clearCardResume,
            updateEpisode = ::clearEpisodeResume,
            updateDetail = ::clearDetailResume,
            updateHome = { it.withItemResumeCleared(itemId) },
        )
    val nextFavorites = mapped.favorites.mapCards(itemId, ::clearCardResume)
    return if (nextFavorites === mapped.favorites) {
        mapped
    } else {
        mapped.copy(favorites = nextFavorites)
    }
}

internal fun ReadyState.captureResumeRollback(itemId: String): ResumeRollbackSnapshot {
    var removedContinueWatching: RemovedContinueWatchingCard? = null
    for ((railIndex, rail) in home.rails.withIndex()) {
        if (rail.kind == RailKind.ContinueWatching) {
            val cardIndex = rail.items.indexOfFirst { it.id == itemId }
            if (cardIndex >= 0) {
                removedContinueWatching =
                    RemovedContinueWatchingCard(
                        railId = rail.id,
                        railIndex = railIndex,
                        cardIndex = cardIndex,
                        card = rail.items[cardIndex],
                    )
                break
            }
        }
    }

    fun MediaCard.hasResumeProgress(): Boolean = canResume || progressFraction != null || badge is CardBadge.RemainingMinutes

    val resumableCard =
        removedContinueWatching?.card?.takeIf(MediaCard::hasResumeProgress)
            ?: findMatchingCard { card -> card.id == itemId && card.hasResumeProgress() }
    val cardProgress =
        resumableCard?.let { card ->
            ResumeCardProgress(
                progressFraction = card.progressFraction,
                canResume = card.canResume,
                remainingBadge = card.badge as? CardBadge.RemainingMinutes,
            )
        }

    val matchedEpisode =
        seriesById.values.firstNotNullOfOrNull { state ->
            state.overview?.episodes?.firstOrNull { episode ->
                episode.id == itemId &&
                    (
                        episode.canResume ||
                            episode.progressFraction != null ||
                            episode.resumePositionMs > 0UL ||
                            episode.remainingMinutes != null
                    )
            }
        }
    val episodeProgress =
        matchedEpisode?.let { episode ->
            ResumeEpisodeProgress(
                progressFraction = episode.progressFraction,
                resumePositionMs = episode.resumePositionMs,
                remainingMinutes = episode.remainingMinutes,
                canResume = episode.canResume,
            )
        }

    val matchedDetail =
        detailById[itemId]
            ?.detail
            ?.takeIf { detail ->
                detail.canStartOver || detail.progressFraction != null || detail.resumePositionMs > 0UL
            }
    val detailProgress =
        matchedDetail?.let { detail ->
            ResumeDetailProgress(
                progressFraction = detail.progressFraction,
                resumePositionMs = detail.resumePositionMs,
                canStartOver = detail.canStartOver,
            )
        }

    val wasPlayed =
        resumableCard?.isPlayed
            ?: removedContinueWatching?.card?.isPlayed
            ?: matchedEpisode?.isPlayed
            ?: matchedDetail?.isPlayed
            ?: false

    return ResumeRollbackSnapshot(
        itemId = itemId,
        wasPlayed = wasPlayed,
        removedContinueWatching = removedContinueWatching,
        cardProgress = cardProgress,
        episodeProgress = episodeProgress,
        detailProgress = detailProgress,
    )
}

internal fun ReadyState.restoreResumeProgress(snapshot: ResumeRollbackSnapshot): ReadyState {
    if (
        snapshot.removedContinueWatching == null &&
        snapshot.cardProgress == null &&
        snapshot.episodeProgress == null &&
        snapshot.detailProgress == null
    ) {
        return this
    }
    val currentFlags = findItemWatchFlags(snapshot.itemId)
    if (!snapshot.wasPlayed && currentFlags?.isPlayed == true) {
        return this
    }
    val cardProgress = snapshot.cardProgress
    val restoreCard: (MediaCard) -> MediaCard = { card ->
        if (cardProgress == null) {
            card
        } else {
            card.copy(
                progressFraction = cardProgress.progressFraction,
                canResume = cardProgress.canResume,
                badge = card.badge ?: cardProgress.remainingBadge,
            )
        }
    }
    val episodeProgress = snapshot.episodeProgress
    val restoreEpisode: (EpisodeItem) -> EpisodeItem = { episode ->
        if (episodeProgress == null) {
            episode
        } else {
            episode.copy(
                progressFraction = episodeProgress.progressFraction,
                resumePositionMs = episodeProgress.resumePositionMs,
                remainingMinutes = episodeProgress.remainingMinutes,
                canResume = episodeProgress.canResume,
            )
        }
    }
    val detailProgress = snapshot.detailProgress
    val restoreDetail: (ItemDetail) -> ItemDetail = { detail ->
        if (detailProgress == null) {
            detail
        } else {
            detail.copy(
                progressFraction = detailProgress.progressFraction,
                resumePositionMs = detailProgress.resumePositionMs,
                canStartOver = detailProgress.canStartOver,
            )
        }
    }
    val mapped =
        mapItemState(
            itemId = snapshot.itemId,
            updateCard = restoreCard,
            updateEpisode = restoreEpisode,
            updateDetail = restoreDetail,
        )
    val nextFavorites = mapped.favorites.mapCards(snapshot.itemId, restoreCard)
    val nextHome =
        snapshot.removedContinueWatching?.let { removed ->
            val restoredCard =
                if (
                    currentFlags != null &&
                    (removed.card.isPlayed != currentFlags.isPlayed || removed.card.isFavorite != currentFlags.isFavorite)
                ) {
                    removed.card.copy(
                        isPlayed = currentFlags.isPlayed,
                        isFavorite = currentFlags.isFavorite,
                    )
                } else {
                    removed.card
                }
            val cwIndex = mapped.home.rails.indexOfFirst { it.kind == RailKind.ContinueWatching }
            val nextRails =
                if (cwIndex >= 0) {
                    val cwRail = mapped.home.rails[cwIndex]
                    if (cwRail.items.any { it.id == restoredCard.id }) {
                        mapped.home.rails
                    } else {
                        val restoredItems =
                            buildList(cwRail.items.size + 1) {
                                addAll(cwRail.items)
                                add(removed.cardIndex.coerceIn(0, cwRail.items.size), restoredCard)
                            }
                        mapped.home.rails.mapPreserving { rail ->
                            if (rail === cwRail) rail.copy(items = restoredItems) else rail
                        }
                    }
                } else {
                    val restoredRail =
                        MediaRail(
                            id = removed.railId,
                            kind = RailKind.ContinueWatching,
                            items = listOf(restoredCard),
                        )
                    buildList(mapped.home.rails.size + 1) {
                        addAll(mapped.home.rails)
                        add(removed.railIndex.coerceIn(0, mapped.home.rails.size), restoredRail)
                    }
                }
            if (nextRails === mapped.home.rails) mapped.home else mapped.home.copy(rails = nextRails)
        } ?: mapped.home
    return if (nextHome === mapped.home && nextFavorites === mapped.favorites) {
        mapped
    } else {
        mapped.copy(home = nextHome, favorites = nextFavorites)
    }
}

private fun ReadyState.mapItemState(
    itemId: String,
    updateCard: (MediaCard) -> MediaCard,
    updateEpisode: (EpisodeItem) -> EpisodeItem,
    updateDetail: (ItemDetail) -> ItemDetail,
    updateHome: ((HomeState) -> HomeState)? = null,
): ReadyState {
    val nextHome =
        if (updateHome != null) {
            updateHome(home)
        } else {
            val nextRails =
                home.rails.mapPreserving { rail ->
                    val nextItems = rail.items.mapMatchingCard(itemId, updateCard)
                    if (nextItems === rail.items) rail else rail.copy(items = nextItems)
                }
            if (nextRails === home.rails) home else home.copy(rails = nextRails)
        }
    val nextLibrary =
        library?.let { lib ->
            val nextItems = lib.items.mapMatchingCard(itemId, updateCard)
            if (nextItems === lib.items) lib else lib.copy(items = nextItems)
        }
    val nextCachedLibraries =
        cachedLibrariesById.mapValuesPreserving { _, lib ->
            val nextItems = lib.items.mapMatchingCard(itemId, updateCard)
            if (nextItems === lib.items) lib else lib.copy(items = nextItems)
        }
    val nextSearch =
        run {
            val nextResults = search.results.mapMatchingCard(itemId, updateCard)
            if (nextResults === search.results) search else search.copy(results = nextResults)
        }
    val nextSeries =
        seriesById.mapValuesPreserving { _, state ->
            val overview = state.overview ?: return@mapValuesPreserving state
            val nextEpisodes =
                overview.episodes.mapPreserving { episode ->
                    if (episode.id == itemId) {
                        val updated = updateEpisode(episode)
                        if (updated == episode) episode else updated
                    } else {
                        episode
                    }
                }
            if (nextEpisodes === overview.episodes) {
                state
            } else {
                state.copy(overview = overview.copy(episodes = nextEpisodes))
            }
        }
    val nextDetail =
        detailById.mapValuesPreserving { id, state ->
            val detail = state.detail ?: return@mapValuesPreserving state
            val baseUpdated =
                if (id == itemId) {
                    val updated = updateDetail(detail)
                    if (updated == detail) detail else updated
                } else {
                    detail
                }
            val nextSimilar = baseUpdated.similar.mapMatchingCard(itemId, updateCard)
            val nextExtras = baseUpdated.extras.mapMatchingCard(itemId, updateCard)
            val updated =
                if (nextSimilar === baseUpdated.similar && nextExtras === baseUpdated.extras) {
                    baseUpdated
                } else {
                    baseUpdated.copy(similar = nextSimilar, extras = nextExtras)
                }
            if (updated === detail) state else state.copy(detail = updated)
        }
    val nextCollections =
        collectionById.mapValuesPreserving { _, state ->
            val nextItems = state.items.mapMatchingCard(itemId, updateCard)
            if (nextItems === state.items) state else state.copy(items = nextItems)
        }
    val nextGenres =
        genreByName.mapValuesPreserving { _, state ->
            val nextItems = state.items.mapMatchingCard(itemId, updateCard)
            if (nextItems === state.items) state else state.copy(items = nextItems)
        }
    if (
        nextHome === home &&
        nextLibrary === library &&
        nextCachedLibraries === cachedLibrariesById &&
        nextSearch === search &&
        nextSeries === seriesById &&
        nextDetail === detailById &&
        nextCollections === collectionById &&
        nextGenres === genreByName
    ) {
        return this
    }
    return copy(
        home = nextHome,
        library = nextLibrary,
        cachedLibrariesById = nextCachedLibraries,
        search = nextSearch,
        seriesById = nextSeries,
        detailById = nextDetail,
        collectionById = nextCollections,
        genreByName = nextGenres,
    )
}

private val SDR_ONLY_HDR_CAPABILITIES =
    HdrCapabilities(
        hdr10 = false,
        hdr10Plus = false,
        hlg = false,
        dolbyVision = false,
    )

internal fun detectHdrCapabilities(
    app: Application,
    hasDolbyVisionDecoder: () -> Boolean = { MimeTypes.VIDEO_DOLBY_VISION in queryLocalDecoderMimeTypes() },
    query: (Application) -> HdrCapabilities = { target ->
        queryDisplayHdrCapabilities(target, hasDolbyVisionDecoder)
    },
): HdrCapabilities =
    try {
        query(app)
    } catch (e: RuntimeException) {
        Log.w(TAG, "Failed to detect HDR capabilities; falling back to SDR", e)
        SDR_ONLY_HDR_CAPABILITIES
    }

private fun queryDisplayHdrCapabilities(
    app: Application,
    hasDolbyVisionDecoder: () -> Boolean,
): HdrCapabilities {
    val displayManager = app.getSystemService(DisplayManager::class.java)
    val display =
        displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
            ?: return SDR_ONLY_HDR_CAPABILITIES

    val supportedTypes: IntArray =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            display.mode.supportedHdrTypes
        } else {
            @Suppress("DEPRECATION")
            display.hdrCapabilities?.supportedHdrTypes ?: IntArray(0)
        }

    return resolveHdrCapabilities(
        supportedTypes = supportedTypes,
        hasDolbyVisionDecoder = hasDolbyVisionDecoder,
    )
}

internal fun resolveHdrCapabilities(
    supportedTypes: IntArray,
    hasDolbyVisionDecoder: () -> Boolean,
): HdrCapabilities {
    val hasDolbyVisionDisplay = Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in supportedTypes
    return HdrCapabilities(
        hdr10 = Display.HdrCapabilities.HDR_TYPE_HDR10 in supportedTypes,
        hdr10Plus =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS in supportedTypes,
        hlg = Display.HdrCapabilities.HDR_TYPE_HLG in supportedTypes,
        dolbyVision = hasDolbyVisionDisplay && hasDolbyVisionDecoder(),
    )
}

internal fun detectSupportedVideoCodecs(query: () -> Set<String> = ::queryLocalDecoderMimeTypes): VideoCodecPreference =
    try {
        val decoderMimeTypes = query()
        val supported =
            VideoCodec.entries.filter { codec ->
                videoCodecMimeType(codec) in decoderMimeTypes
            }
        if (supported.isEmpty()) {
            VideoCodecPreference.SafeFallback
        } else {
            VideoCodecPreference.DeviceSupported(supported)
        }
    } catch (e: RuntimeException) {
        Log.w(TAG, "Failed to detect supported video codecs; using safe fallback", e)
        VideoCodecPreference.SafeFallback
    }

@OptIn(UnstableApi::class)
internal fun videoCodecMimeType(codec: VideoCodec): String =
    when (codec) {
        VideoCodec.H264 -> MimeTypes.VIDEO_H264
        VideoCodec.HEVC -> MimeTypes.VIDEO_H265
        VideoCodec.VP9 -> MimeTypes.VIDEO_VP9
        VideoCodec.AV1 -> MimeTypes.VIDEO_AV1
    }

@OptIn(UnstableApi::class)
internal fun detectSupportedAudioCodecs(
    app: Application,
    allowPassthrough: Boolean = true,
    query: (Application) -> AudioCodecPreference = { target ->
        queryDeviceAudioCodecs(target, allowPassthrough)
    },
): AudioCodecPreference =
    try {
        query(app)
    } catch (e: RuntimeException) {
        Log.w(TAG, "Failed to detect supported audio codecs; using safe fallback", e)
        AudioCodecPreference.SafeFallback
    }

@OptIn(UnstableApi::class)
private fun queryDeviceAudioCodecs(
    app: Application,
    allowPassthrough: Boolean,
): AudioCodecPreference {
    val decoderMimeTypes = queryLocalDecoderMimeTypes()
    val audioAttributes =
        AudioAttributes
            .Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
    val capabilities =
        if (allowPassthrough) {
            AudioCapabilities.getCapabilities(
                app,
                audioAttributes,
                null,
                emptyList(),
            )
        } else {
            null
        }

    val supported =
        AudioCodec.entries.filter { codec ->
            audioCodecMimeTypes(codec).any { mime ->
                hasLocalAudioDecoder(mime, decoderMimeTypes) ||
                    (
                        supportsCompressedPassthrough(codec) &&
                            capabilities?.isPassthroughPlaybackSupported(
                                Format.Builder().setSampleMimeType(mime).build(),
                                audioAttributes,
                            ) == true
                    )
            }
        }
    return if (supported.isEmpty()) {
        AudioCodecPreference.SafeFallback
    } else {
        AudioCodecPreference.DeviceSupported(supported)
    }
}

private fun supportsCompressedPassthrough(codec: AudioCodec): Boolean =
    when (codec) {
        AudioCodec.AC3,
        AudioCodec.EAC3,
        AudioCodec.DTS,
        AudioCodec.TRUE_HD,
        -> true

        AudioCodec.AAC,
        AudioCodec.MP3,
        AudioCodec.OPUS,
        AudioCodec.FLAC,
        AudioCodec.VORBIS,
        -> false
    }

internal fun audioCodecMimeTypes(codec: AudioCodec): List<String> =
    when (codec) {
        AudioCodec.AAC -> listOf(MimeTypes.AUDIO_AAC)
        AudioCodec.MP3 -> listOf(MimeTypes.AUDIO_MPEG)
        AudioCodec.AC3 -> listOf(MimeTypes.AUDIO_AC3)
        AudioCodec.EAC3 -> listOf(MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC)
        AudioCodec.OPUS -> listOf(MimeTypes.AUDIO_OPUS)
        AudioCodec.FLAC -> listOf(MimeTypes.AUDIO_FLAC)
        AudioCodec.VORBIS -> listOf(MimeTypes.AUDIO_VORBIS)
        AudioCodec.DTS -> listOf(MimeTypes.AUDIO_DTS)
        AudioCodec.TRUE_HD -> listOf(MimeTypes.AUDIO_TRUEHD)
    }

internal fun resolveQuickConnectAuthorizeState(
    outcome: QuickConnectAuthorizeOutcome,
    invalidCodeMessage: String,
    disabledMessage: String,
): QuickConnectAuthorizeState =
    when (outcome) {
        QuickConnectAuthorizeOutcome.AUTHORIZED -> QuickConnectAuthorizeState(isAuthorized = true)
        QuickConnectAuthorizeOutcome.INVALID_OR_EXPIRED_CODE -> QuickConnectAuthorizeState(error = invalidCodeMessage)
        QuickConnectAuthorizeOutcome.DISABLED_ON_SERVER -> QuickConnectAuthorizeState(error = disabledMessage)
    }

private fun loadAndroidCaKeyStore(): KeyStore =
    KeyStore.getInstance(ANDROID_CA_STORE).apply {
        load(null)
    }

internal fun loadPlatformTrustedRootCertsDer(keyStoreProvider: () -> KeyStore = ::loadAndroidCaKeyStore): List<ByteArray> {
    val keyStore =
        try {
            keyStoreProvider()
        } catch (e: GeneralSecurityException) {
            Log.w(TAG, "Failed to load platform trusted root certificates", e)
            return emptyList()
        } catch (e: IOException) {
            Log.w(TAG, "Failed to load platform trusted root certificates", e)
            return emptyList()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed to load platform trusted root certificates", e)
            return emptyList()
        }
    val aliases =
        try {
            keyStore.aliases() ?: return emptyList()
        } catch (e: KeyStoreException) {
            Log.w(TAG, "Failed to enumerate platform trusted root certificates", e)
            return emptyList()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed to enumerate platform trusted root certificates", e)
            return emptyList()
        }
    val certs = mutableListOf<ByteArray>()
    try {
        while (aliases.hasMoreElements()) {
            val alias = aliases.nextElement() ?: continue
            val encoded =
                try {
                    (keyStore.getCertificate(alias) as? X509Certificate)?.encoded?.takeIf { it.isNotEmpty() }
                } catch (_: KeyStoreException) {
                    null
                } catch (_: CertificateEncodingException) {
                    null
                } catch (_: RuntimeException) {
                    null
                }
            if (encoded != null) {
                certs.add(encoded)
            }
        }
    } catch (e: RuntimeException) {
        Log.w(TAG, "Failed while iterating platform trusted root certificates", e)
    }
    return certs
}
