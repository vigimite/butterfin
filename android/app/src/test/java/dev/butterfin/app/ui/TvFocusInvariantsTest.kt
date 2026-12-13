package dev.butterfin.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.annotation.OptIn
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.source.SilenceMediaSource
import coil3.ImageLoader
import coil3.Uri
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import dev.butterfin.app.R
import dev.butterfin.app.state.AccountPinFlow
import dev.butterfin.app.state.AccountPinState
import dev.butterfin.app.state.AccountPinStep
import dev.butterfin.app.state.AccountPinStepOutcome
import dev.butterfin.app.state.AppDestination
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.AppUiState
import dev.butterfin.app.state.CollectionState
import dev.butterfin.app.state.DEFAULT_APP_SETTINGS
import dev.butterfin.app.state.DEFAULT_LIBRARY_FILTERS
import dev.butterfin.app.state.DEFAULT_SEGMENT_SKIP_PREFERENCES
import dev.butterfin.app.state.DetailState
import dev.butterfin.app.state.FavoritesSection
import dev.butterfin.app.state.FavoritesState
import dev.butterfin.app.state.GenreState
import dev.butterfin.app.state.HomeState
import dev.butterfin.app.state.ItemContextMenu
import dev.butterfin.app.state.LanguageSettingsState
import dev.butterfin.app.state.LibraryScanState
import dev.butterfin.app.state.LibraryState
import dev.butterfin.app.state.LocalNetworkPermissionStatus
import dev.butterfin.app.state.NavDestination
import dev.butterfin.app.state.ProfilePinPrompt
import dev.butterfin.app.state.ReadyState
import dev.butterfin.app.state.SearchState
import dev.butterfin.app.state.SeriesState
import dev.butterfin.app.state.ServerEndpointsEditorState
import dev.butterfin.app.state.SignInAuthMode
import dev.butterfin.app.state.canCancelSignInToProfiles
import dev.butterfin.app.state.resolveAccountPinStep
import dev.butterfin.app.state.resolveColdStartUiState
import dev.butterfin.app.state.withItemFavorite
import dev.butterfin.app.state.withItemPlayed
import dev.butterfin.app.ui.mobile.MOBILE_DETAIL_MORE_BUTTON_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_FAVORITES_PULL_REFRESH_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_HOME_PULL_REFRESH_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_LIBRARY_FILTER_ROW_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_LIBRARY_PULL_REFRESH_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_PIN_DOTS_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_PIN_SHEET_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_PROFILE_LOCK_BADGE_TAG_PREFIX
import dev.butterfin.app.ui.mobile.MOBILE_SERVER_ENDPOINTS_SHEET_TEST_TAG
import dev.butterfin.app.ui.mobile.MobileDetailScreen
import dev.butterfin.app.ui.mobile.MobileLibraryFilterSheet
import dev.butterfin.app.ui.mobile.MobileLibraryScreen
import dev.butterfin.app.ui.mobile.MobileMediaCard
import dev.butterfin.app.ui.mobile.MobileRoot
import dev.butterfin.app.ui.mobile.MobileSettingsScreen
import dev.butterfin.app.ui.mobile.alphabetLetterIndexForOffset
import dev.butterfin.app.ui.mobile.openExternalUrl
import dev.butterfin.app.ui.player.AudioNormalizationOutputProvider
import dev.butterfin.app.ui.player.MOBILE_GESTURE_LAYER_TEST_TAG
import dev.butterfin.app.ui.player.MOBILE_SPEED_BOOST_PILL_TEST_TAG
import dev.butterfin.app.ui.player.MOBILE_TOUCH_LOCK_BLOCKER_TEST_TAG
import dev.butterfin.app.ui.player.MOBILE_UNLOCK_PILL_TEST_TAG
import dev.butterfin.app.ui.player.PLAYER_OPTIONS_BADGE_TEST_TAG
import dev.butterfin.app.ui.player.PlaybackSpeed
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.player.PlayerPicker
import dev.butterfin.app.ui.player.PlayerScreenContent
import dev.butterfin.app.ui.player.PlayerTimelineHolder
import dev.butterfin.app.ui.player.SUBTITLE_PREVIEW_TEST_TAG
import dev.butterfin.app.ui.player.SYNC_ADJUSTER_DISMISS_SCRIM_TEST_TAG
import dev.butterfin.app.ui.player.SYNC_ADJUSTER_OVERLAY_TEST_TAG
import dev.butterfin.app.ui.player.SYNC_ADJUSTER_STEPPER_TEST_TAG
import dev.butterfin.app.ui.player.SyncAdjusterKind
import dev.butterfin.app.ui.player.TOUCH_LOCK_UNLOCK_AUTO_HIDE_MS
import dev.butterfin.app.ui.player.TrickplayScrubPreview
import dev.butterfin.app.ui.player.TrickplayTileCache
import dev.butterfin.app.ui.player.VideoAspectMode
import dev.butterfin.app.ui.player.applyFullscreenCutoutModeIfNeeded
import dev.butterfin.app.ui.player.rememberPlayerController
import dev.butterfin.app.ui.player.restoreDisplayCutoutModeIfNeeded
import dev.butterfin.app.ui.shared.AppAboutInfo
import dev.butterfin.app.ui.shared.BUTTERFIN_WEBSITE_URL
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.LibraryAlphabet
import dev.butterfin.app.ui.shared.MEDIA_ARTWORK_PLACEHOLDER_TEST_TAG
import dev.butterfin.app.ui.shared.MEDIA_ARTWORK_PLACEHOLDER_TITLE_TEST_TAG
import dev.butterfin.app.ui.shared.OPEN_SOURCE_ATTRIBUTIONS
import dev.butterfin.app.ui.shared.SERVER_ENDPOINT_BADGE_TEST_TAG
import dev.butterfin.app.ui.shared.SERVER_LOCAL_URL_FIELD_TEST_TAG
import dev.butterfin.app.ui.shared.SERVER_REMOTE_URL_FIELD_TEST_TAG
import dev.butterfin.app.ui.shared.formatQuickConnectCode
import dev.butterfin.app.ui.shared.formatTimestampMs
import dev.butterfin.app.ui.shared.resolveLanguageDisplayName
import dev.butterfin.app.ui.shared.userMonogram
import dev.butterfin.app.ui.tv.IDLE_CLOCK_TEST_TAG
import dev.butterfin.app.ui.tv.IDLE_SCREEN_TEST_TAG
import dev.butterfin.app.ui.tv.IdleTracker
import dev.butterfin.app.ui.tv.LANGUAGE_PICKER_OVERLAY_TEST_TAG
import dev.butterfin.app.ui.tv.OPEN_SOURCE_LICENSES_OVERLAY_TEST_TAG
import dev.butterfin.app.ui.tv.OPTION_PICKER_OVERLAY_TEST_TAG
import dev.butterfin.app.ui.tv.TV_PIN_DOTS_TEST_TAG
import dev.butterfin.app.ui.tv.TV_PIN_OVERLAY_TEST_TAG
import dev.butterfin.app.ui.tv.TV_PROFILE_CONTEXT_MENU_TEST_TAG
import dev.butterfin.app.ui.tv.TV_PROFILE_LOCK_BADGE_TAG_PREFIX
import dev.butterfin.app.ui.tv.TV_SERVER_ENDPOINTS_OVERLAY_TEST_TAG
import dev.butterfin.app.ui.tv.TV_SETTINGS_CATEGORY_DEBOUNCE_MS
import dev.butterfin.app.ui.tv.TV_SIGN_IN_SERVER_MENU_TEST_TAG
import dev.butterfin.app.ui.tv.TvBackdropScrim
import dev.butterfin.app.ui.tv.TvCardCaptionMode
import dev.butterfin.app.ui.tv.TvCollectionScreen
import dev.butterfin.app.ui.tv.TvDetailScreen
import dev.butterfin.app.ui.tv.TvIdleScreen
import dev.butterfin.app.ui.tv.TvLibraryScreen
import dev.butterfin.app.ui.tv.TvLibraryScrollMemory
import dev.butterfin.app.ui.tv.TvMediaCard
import dev.butterfin.app.ui.tv.TvOpenSourceLicensesOverlay
import dev.butterfin.app.ui.tv.TvRoot
import dev.butterfin.app.ui.tv.TvSeriesScreen
import dev.butterfin.app.ui.tv.TvSettingsScreen
import dev.butterfin.app.ui.tv.fallbackIdleBackdrops
import dev.butterfin.app.ui.tv.rememberTvDetailListState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowSystemClock
import uniffi.butterfin_core.AdjacentEpisode
import uniffi.butterfin_core.AudioChannelLayout
import uniffi.butterfin_core.AudioCodec
import uniffi.butterfin_core.AudioNormalizationMode
import uniffi.butterfin_core.AudioTrack
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.CardAspect
import uniffi.butterfin_core.CardBadge
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.DiscoveredServer
import uniffi.butterfin_core.EpisodeItem
import uniffi.butterfin_core.FavoritesFeed
import uniffi.butterfin_core.HdrCapabilities
import uniffi.butterfin_core.IdleBackdropItem
import uniffi.butterfin_core.IdleTimeoutOption
import uniffi.butterfin_core.ItemDetail
import uniffi.butterfin_core.ItemMetadata
import uniffi.butterfin_core.ItemSubtitle
import uniffi.butterfin_core.LanguageOption
import uniffi.butterfin_core.LanguagePreferences
import uniffi.butterfin_core.LibraryFilterOptions
import uniffi.butterfin_core.LibraryFilters
import uniffi.butterfin_core.LibraryKind
import uniffi.butterfin_core.LibrarySortBy
import uniffi.butterfin_core.LibrarySummary
import uniffi.butterfin_core.LibraryViewPreferences
import uniffi.butterfin_core.MatchFrameRateMode
import uniffi.butterfin_core.MediaBadges
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaRail
import uniffi.butterfin_core.MediaSegment
import uniffi.butterfin_core.MediaSegmentKind
import uniffi.butterfin_core.MediaStreamInfo
import uniffi.butterfin_core.MediaVersionOption
import uniffi.butterfin_core.PersonCredit
import uniffi.butterfin_core.PlaybackChapter
import uniffi.butterfin_core.PlaybackEvent
import uniffi.butterfin_core.PlaybackMode
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.PublicUser
import uniffi.butterfin_core.QuickConnectSession
import uniffi.butterfin_core.RailKind
import uniffi.butterfin_core.SavedAccount
import uniffi.butterfin_core.SavedServer
import uniffi.butterfin_core.SearchScope
import uniffi.butterfin_core.SeasonSummary
import uniffi.butterfin_core.SegmentSkipMode
import uniffi.butterfin_core.SeriesOverview
import uniffi.butterfin_core.ServerConnectionInfo
import uniffi.butterfin_core.ServerEndpointKind
import uniffi.butterfin_core.ServerInfo
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.SortOrder
import uniffi.butterfin_core.StartupBehavior
import uniffi.butterfin_core.SubtitleCodec
import uniffi.butterfin_core.SubtitleColor
import uniffi.butterfin_core.SubtitleDelivery
import uniffi.butterfin_core.SubtitleEdge
import uniffi.butterfin_core.SubtitleMode
import uniffi.butterfin_core.SubtitlePosition
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.SubtitleSize
import uniffi.butterfin_core.SubtitleTrack
import uniffi.butterfin_core.TrickplayTrack
import uniffi.butterfin_core.VideoResolutionTier
import uniffi.butterfin_core.WatchStatusFilter
import java.net.InetAddress
import java.net.ServerSocket
import java.time.Duration
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class TvFocusInvariantsTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun playerPickerClosesOnSingleBackPressAndRestoresAudioFocus() {
        val events = mutableListOf<AppEvent>()
        val audioLabel = composeRule.activity.getString(R.string.player_audio)

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = samplePlaybackPlan(),
                        isReloading = false,
                        dispatch = { events.add(it) },
                    )
                PlayerScreenContent(
                    plan = samplePlaybackPlan(),
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()

        val audioNode = composeRule.onNodeWithContentDescription(audioLabel)
        audioNode.requestFocus()
        composeRule.waitForIdle()
        val audioBounds = audioNode.getUnclippedBoundsInRoot()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("English").assertIsDisplayed().assertIsFocused()
        val germanNode = composeRule.onNodeWithText("German").assertIsDisplayed()
        assertTrue(germanNode.getUnclippedBoundsInRoot().bottom <= audioBounds.top)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("German").assertDoesNotExist()
        assertTrue(events.none { it is AppEvent.ClosePlayback })
        audioNode.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()

        assertEquals(1, events.count { it is AppEvent.ClosePlayback })
    }

    @Test
    fun playerHidesChaptersButtonWhenEmptyAndPreservesTransportToSwitcherFocus() {
        val chaptersLabel = composeRule.activity.getString(R.string.player_chapters)
        val seekForwardLabel = composeRule.activity.getString(R.string.player_seek_forward, 30)
        val qualityLabel = composeRule.activity.getString(R.string.player_quality)

        composeRule.setContent {
            ButterfinTheme {
                val plan = samplePlaybackPlan()
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = {},
                    )
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(chaptersLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(seekForwardLabel).requestFocus()
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(qualityLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(seekForwardLabel).assertIsFocused()
    }

    @Test
    fun playerChaptersPickerOpensAnchoredRestoresFocusOnBackSeeksAndUpdatesScrubPreview() {
        val events = mutableListOf<AppEvent>()
        val chaptersLabel = composeRule.activity.getString(R.string.player_chapters)
        val qualityLabel = composeRule.activity.getString(R.string.player_quality)
        val seekForwardLabel = composeRule.activity.getString(R.string.player_seek_forward, 30)
        val timelineLabel = composeRule.activity.getString(R.string.player_timeline)
        val fallbackChapterLabel = composeRule.activity.getString(R.string.player_chapter_fallback, 3)
        val chapters =
            listOf(
                PlaybackChapter(
                    index = 0u,
                    name = "Opening",
                    startPositionMs = 0UL,
                    imageUrl = null,
                ),
                PlaybackChapter(
                    index = 1u,
                    name = "The Journey",
                    startPositionMs = 60_000UL,
                    imageUrl = "http://127.0.0.1:1/chapter-1.jpg",
                ),
                PlaybackChapter(
                    index = 2u,
                    name = null,
                    startPositionMs = 180_000UL,
                    imageUrl = null,
                ),
            )
        val plan =
            samplePlaybackPlan().copy(
                resumePositionMs = 75_000UL,
                chapters = chapters,
            )
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = { events.add(it) },
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            controllerRef.player.pause()
            events.clear()
        }

        composeRule.onNodeWithText("The Journey").assertIsDisplayed()

        composeRule.onNodeWithContentDescription(seekForwardLabel).requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        val chaptersNode = composeRule.onNodeWithContentDescription(chaptersLabel)
        chaptersNode.assertIsDisplayed().assertIsFocused()
        val chaptersBounds = chaptersNode.getUnclippedBoundsInRoot()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(qualityLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        chaptersNode.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()

        chaptersNode.requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        val openingNode = composeRule.onNodeWithText("Opening").assertIsDisplayed()
        assertTrue(openingNode.getUnclippedBoundsInRoot().bottom <= chaptersBounds.top)
        composeRule
            .onAllNodesWithText("The Journey")
            .filterToOne(isFocusable())
            .assertIsDisplayed()
            .assertIsFocused()
            .assertIsSelected()
        composeRule.onNodeWithText(fallbackChapterLabel).assertIsDisplayed()
        composeRule.onNodeWithText("0:00").assertIsDisplayed()
        composeRule.onNodeWithText("1:00").assertIsDisplayed()
        composeRule.onNodeWithText("3:00").assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(fallbackChapterLabel).assertDoesNotExist()
        assertTrue(events.none { it is AppEvent.ClosePlayback })
        chaptersNode.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule
            .onAllNodesWithText(fallbackChapterLabel)
            .filterToOne(isFocusable())
            .assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertEquals(
            listOf(180_000L),
            events.filterIsInstance<AppEvent.ReportPlayback>().map { it.positionMs },
        )
        chaptersNode.assertIsFocused()
        composeRule.onNodeWithText(fallbackChapterLabel).assertIsDisplayed()

        composeRule.runOnIdle { controllerRef.beginTouchScrub(170_000L) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("2:50 (-0:10)").assertIsDisplayed()
        composeRule.onNodeWithText("The Journey").assertIsDisplayed()
    }

    @Test
    fun playerChaptersPickerOpensDirectlyAtOffScreenActiveChapterAndFocusesIt() {
        val chaptersLabel = composeRule.activity.getString(R.string.player_chapters)
        val chapters =
            (0 until 20).map { idx ->
                PlaybackChapter(
                    index = idx.toUInt(),
                    name = "Chapter Title ${idx + 1}",
                    startPositionMs = (idx * 60_000L).toULong(),
                    imageUrl = "http://127.0.0.1:1/chapter-$idx.jpg",
                )
            }
        val plan =
            samplePlaybackPlan().copy(
                resumePositionMs = (15 * 60_000L + 15_000L).toULong(),
                chapters = chapters,
            )

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = {},
                    )
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()

        val chaptersNode = composeRule.onNodeWithContentDescription(chaptersLabel)
        chaptersNode.requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule
            .onAllNodesWithText("Chapter Title 16")
            .filterToOne(isFocusable())
            .assertIsDisplayed()
            .assertIsFocused()
            .assertIsSelected()
        composeRule.onNodeWithText("Chapter Title 1").assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        chaptersNode.assertIsFocused()
    }

    @Test
    fun playerHiddenHudReopensOnDpadAndExitsOnSingleBackPress() {
        val events = mutableListOf<AppEvent>()
        val audioLabel = composeRule.activity.getString(R.string.player_audio)
        val timelineLabel = composeRule.activity.getString(R.string.player_timeline)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = samplePlaybackPlan(),
                        isReloading = false,
                        dispatch = { events.add(it) },
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = samplePlaybackPlan(),
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle { controllerRef.hideHud() }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(audioLabel).assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(audioLabel).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()

        composeRule.runOnIdle { controllerRef.hideHud() }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(audioLabel).assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(1, events.count { it is AppEvent.ClosePlayback })
    }

    @Test
    fun playerHiddenHudCenterPressPausesImmediatelyWithoutKeyUpDoubleToggle() {
        val events = mutableListOf<AppEvent>()
        val plan = samplePlaybackPlan().copy(resumePositionMs = 120_000UL)
        val audioLabel = composeRule.activity.getString(R.string.player_audio)
        val timelineLabel = composeRule.activity.getString(R.string.player_timeline)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = { events.add(it) },
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()
        prepareReadyPlayingMedia(controllerRef, durationMs = 7_200_000L, positionMs = 120_000L)

        composeRule.runOnIdle {
            events.clear()
            controllerRef.hideHud()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(audioLabel).assertDoesNotExist()

        sendKeyDown(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()
        composeRule.runOnIdle {
            assertTrue(controllerRef.hudState.showHud)
            assertFalse(controllerRef.player.playWhenReady)
            assertFalse(controllerRef.player.isPlaying)
            assertFalse(controllerRef.hudState.isPlaying)
        }

        sendKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 1)
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertFalse(controllerRef.player.playWhenReady)
            assertFalse(controllerRef.player.isPlaying)
        }

        sendKeyUp(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()
        composeRule.runOnIdle {
            assertTrue(controllerRef.hudState.showHud)
            assertFalse(controllerRef.player.playWhenReady)
            assertFalse(controllerRef.player.isPlaying)
            assertFalse(controllerRef.hudState.isPlaying)
            assertEquals(
                listOf(PlaybackEvent.PAUSED),
                events.filterIsInstance<AppEvent.ReportPlayback>().map { it.event },
            )
        }

        sendKeyDown(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        sendKeyUp(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntilPlaying(controllerRef)

        composeRule.runOnIdle {
            events.clear()
            controllerRef.hideHud()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(audioLabel).assertDoesNotExist()

        sendKeyDown(KeyEvent.KEYCODE_ENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()
        sendKeyUp(KeyEvent.KEYCODE_ENTER)
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertTrue(controllerRef.hudState.showHud)
            assertFalse(controllerRef.player.playWhenReady)
            assertFalse(controllerRef.player.isPlaying)
            assertFalse(controllerRef.hudState.isPlaying)
            assertEquals(
                listOf(PlaybackEvent.PAUSED),
                events.filterIsInstance<AppEvent.ReportPlayback>().map { it.event },
            )
        }
    }

    @Test
    fun playerHiddenHudLeftAndRightWakeHudFirstThenScrubOnSecondPress() {
        val plan = samplePlaybackPlan().copy(resumePositionMs = 120_000UL)
        val audioLabel = composeRule.activity.getString(R.string.player_audio)
        val timelineLabel = composeRule.activity.getString(R.string.player_timeline)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = {},
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()
        prepareReadyPlayingMedia(controllerRef, durationMs = 7_200_000L, positionMs = 120_000L)

        var posBeforeRight = 0L
        composeRule.runOnIdle {
            posBeforeRight = controllerRef.player.currentPosition
            controllerRef.hideHud()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(audioLabel).assertDoesNotExist()

        sendKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()
        sendKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, repeatCount = 1)
        composeRule.waitForIdle()
        sendKeyUp(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()
        composeRule.runOnIdle {
            assertTrue(controllerRef.hudState.showHud)
            assertNull(controllerRef.timeline.scrubPreviewMs)
            assertEquals(0L, controllerRef.timeline.scrubDeltaMs)
            assertEquals(0, controllerRef.timeline.scrubDirection)
            assertTrue(controllerRef.player.playWhenReady)
            assertTrue(controllerRef.player.currentPosition in posBeforeRight..(posBeforeRight + 5_000L))
        }

        sendKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        sendKeyUp(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            assertNotNull(controllerRef.timeline.scrubPreviewMs)
            assertEquals(10_000L, controllerRef.timeline.scrubDeltaMs)
            assertEquals(1, controllerRef.timeline.scrubDirection)
            assertFalse(controllerRef.player.playWhenReady)
            controllerRef.cancelScrub()
        }
        waitUntilPlaying(controllerRef)

        var posBeforeLeft = 0L
        composeRule.runOnIdle {
            posBeforeLeft = controllerRef.player.currentPosition
            controllerRef.hideHud()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(audioLabel).assertDoesNotExist()

        sendKeyDown(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()
        sendKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, repeatCount = 1)
        composeRule.waitForIdle()
        sendKeyUp(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()
        composeRule.runOnIdle {
            assertTrue(controllerRef.hudState.showHud)
            assertNull(controllerRef.timeline.scrubPreviewMs)
            assertEquals(0L, controllerRef.timeline.scrubDeltaMs)
            assertEquals(0, controllerRef.timeline.scrubDirection)
            assertTrue(controllerRef.player.playWhenReady)
            assertTrue(controllerRef.player.currentPosition in posBeforeLeft..(posBeforeLeft + 5_000L))
        }

        sendKeyDown(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        sendKeyUp(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            assertNotNull(controllerRef.timeline.scrubPreviewMs)
            assertEquals(-10_000L, controllerRef.timeline.scrubDeltaMs)
            assertEquals(-1, controllerRef.timeline.scrubDirection)
            assertFalse(controllerRef.player.playWhenReady)
            controllerRef.cancelScrub()
        }
    }

    @Test
    fun playerRendersConfiguredSeekIntervalsAndAppliesOffsetsOnHudClicks() {
        val events = mutableListOf<AppEvent>()
        val plan = samplePlaybackPlan().copy(resumePositionMs = 120_000UL)
        var seekBackSeconds by mutableStateOf(15)
        var seekForwardSeconds by mutableStateOf(45)
        val back15Label = composeRule.activity.getString(R.string.player_seek_back, 15)
        val forward45Label = composeRule.activity.getString(R.string.player_seek_forward, 45)
        val back5Label = composeRule.activity.getString(R.string.player_seek_back, 5)
        val forward60Label = composeRule.activity.getString(R.string.player_seek_forward, 60)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = { events.add(it) },
                        seekBackSeconds = seekBackSeconds,
                        seekForwardSeconds = seekForwardSeconds,
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                    seekBackSeconds = seekBackSeconds,
                    seekForwardSeconds = seekForwardSeconds,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            controllerRef.player.pause()
            events.clear()
        }

        composeRule.onNodeWithText("15").assertDoesNotExist()
        composeRule.onNodeWithContentDescription(back15Label).assertIsDisplayed().requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(forward45Label).assertIsDisplayed().requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            seekBackSeconds = 5
            seekForwardSeconds = 60
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(back15Label).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(forward45Label).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(back5Label).assertIsDisplayed().requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(forward60Label).assertIsDisplayed().requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertEquals(
            listOf(105_000L, 150_000L, 145_000L, 205_000L),
            events.filterIsInstance<AppEvent.ReportPlayback>().map { it.positionMs },
        )
    }

    @Test
    fun tvSettingsScreenSeekIntervalChipsSelectDispatchAndReturnToRail() {
        val events = mutableListOf<AppEvent>()
        var settings by mutableStateOf(DEFAULT_APP_SETTINGS)
        val playbackCategory = composeRule.activity.getString(R.string.settings_category_playback)
        val seekBackLabel = composeRule.activity.getString(R.string.settings_seek_back_section)
        val seekForwardLabel = composeRule.activity.getString(R.string.settings_seek_forward_section)
        val label10s = composeRule.activity.getString(R.string.settings_seconds, 10)
        val label15s = composeRule.activity.getString(R.string.settings_seconds, 15)
        val label30s = composeRule.activity.getString(R.string.settings_seconds, 30)
        val label45s = composeRule.activity.getString(R.string.settings_seconds, 45)
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = session,
                        settings = settings,
                        bitrateOptions = listOf(BitrateOption(null), BitrateOption(10_000_000u)),
                        seekIntervalOptions = listOf(5u, 10u, 15u, 30u, 45u),
                        dispatch = { event ->
                            events.add(event)
                            when (event) {
                                is AppEvent.SetSeekBackSeconds -> {
                                    settings = settings.copy(seekBackSeconds = event.seconds)
                                }

                                is AppEvent.SetSeekForwardSeconds -> {
                                    settings = settings.copy(seekForwardSeconds = event.seconds)
                                }

                                else -> Unit
                            }
                        },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val inOverlay = hasAnyAncestor(hasTestTag(OPTION_PICKER_OVERLAY_TEST_TAG))
        composeRule.onNodeWithText(playbackCategory).assertIsFocused().assertIsSelected()
        composeRule.onNodeWithText(label10s).assertIsDisplayed()
        composeRule.onNodeWithText(label30s).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        repeat(2) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(seekBackLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNode(hasText(label10s) and inOverlay).assertIsFocused().assertIsSelected()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(label15s) and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithText(seekBackLabel).assertIsFocused()
        composeRule.onNodeWithText(label15s).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playbackCategory).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Rail").assertIsFocused()

        composeRule.onNodeWithText(seekForwardLabel).requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(seekForwardLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(label30s) and inOverlay).assertIsFocused().assertIsSelected()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(label45s) and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithText(seekForwardLabel).assertIsFocused()
        composeRule.onNodeWithText(label45s).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playbackCategory).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Rail").assertIsFocused()

        assertEquals(
            listOf(
                AppEvent.SetSeekBackSeconds(15u),
                AppEvent.SetSeekForwardSeconds(45u),
            ),
            events,
        )
    }

    @OptIn(UnstableApi::class)
    @Test
    fun playerHiddenHudSkipPillFocusesSkipsOnSelectAndDismissesOnBackBeforeExiting() {
        val events = mutableListOf<AppEvent>()
        val recap =
            MediaSegment(
                id = "seg-recap",
                kind = MediaSegmentKind.RECAP,
                startPositionMs = 10_000UL,
                endPositionMs = 40_000UL,
            )
        val intro =
            MediaSegment(
                id = "seg-intro",
                kind = MediaSegmentKind.INTRO,
                startPositionMs = 60_000UL,
                endPositionMs = 120_000UL,
            )
        val plan =
            samplePlaybackPlan().copy(
                resumePositionMs = 15_000UL,
                segments = listOf(recap, intro),
            )
        val skipRecapLabel = composeRule.activity.getString(R.string.player_skip_recap)
        val skipIntroLabel = composeRule.activity.getString(R.string.player_skip_intro)
        val timelineLabel = composeRule.activity.getString(R.string.player_timeline)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = { events.add(it) },
                    )
                DisposableEffect(controller) {
                    controller.player.playWhenReady = false
                    controller.player.setMediaSource(SilenceMediaSource(7_200_000L * 1_000L), 15_000L)
                    controller.player.prepare()
                    onDispose {}
                }
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            controllerRef.hideHud()
            controllerRef.evaluateSegments(15_000L)
            events.clear()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(skipRecapLabel).assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(skipRecapLabel).assertDoesNotExist()
        assertFalse(controllerRef.hudState.showHud)
        assertEquals(40_000L, controllerRef.player.currentPosition)
        assertEquals(
            listOf(40_000L),
            events.filterIsInstance<AppEvent.ReportPlayback>().map { it.positionMs },
        )

        composeRule.runOnIdle {
            controllerRef.player.seekTo(70_000L)
            controllerRef.evaluateSegments(70_000L)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(skipIntroLabel).assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        assertTrue(controllerRef.hudState.showHud)
        assertNull(controllerRef.timeline.scrubPreviewMs)
        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()
        composeRule.onNodeWithText(skipIntroLabel).assertIsDisplayed()

        composeRule.runOnIdle { controllerRef.hideHud() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(skipIntroLabel).assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()
        composeRule.onNodeWithText(skipIntroLabel).assertIsDisplayed()

        composeRule.runOnIdle { controllerRef.hideHud() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(skipIntroLabel).assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(skipIntroLabel).assertDoesNotExist()
        assertTrue(events.none { it is AppEvent.ClosePlayback })

        composeRule.runOnIdle { controllerRef.evaluateSegments(75_000L) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(skipIntroLabel).assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(1, events.count { it is AppEvent.ClosePlayback })
    }

    @OptIn(UnstableApi::class)
    @Test
    fun playerVisibleHudSkipPillNavigatesFromInfoAndRestoresTimelineFocusOnSkip() {
        val events = mutableListOf<AppEvent>()
        val recap =
            MediaSegment(
                id = "seg-recap",
                kind = MediaSegmentKind.RECAP,
                startPositionMs = 10_000UL,
                endPositionMs = 40_000UL,
            )
        val plan =
            samplePlaybackPlan().copy(
                resumePositionMs = 15_000UL,
                segments = listOf(recap),
            )
        val skipRecapLabel = composeRule.activity.getString(R.string.player_skip_recap)
        val infoLabel = composeRule.activity.getString(R.string.player_stats_toggle)
        val timelineLabel = composeRule.activity.getString(R.string.player_timeline)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = { events.add(it) },
                    )
                DisposableEffect(controller) {
                    controller.player.playWhenReady = false
                    controller.player.setMediaSource(SilenceMediaSource(7_200_000L * 1_000L), 15_000L)
                    controller.player.prepare()
                    onDispose {}
                }
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            controllerRef.evaluateSegments(15_000L)
            events.clear()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()
        composeRule.onNodeWithText(skipRecapLabel).assertIsDisplayed()

        composeRule.onNodeWithContentDescription(infoLabel).requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(infoLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(skipRecapLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(skipRecapLabel).assertDoesNotExist()
        assertEquals(40_000L, controllerRef.player.currentPosition)
        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()
    }

    @Test
    fun tvSettingsScreenAutoPlayNextEpisodeChipsSelectDispatchAndReturnToRail() {
        val events = mutableListOf<AppEvent>()
        var settings by mutableStateOf(DEFAULT_APP_SETTINGS)
        val playbackCategory = composeRule.activity.getString(R.string.settings_category_playback)
        val autoPlayLabel = composeRule.activity.getString(R.string.settings_auto_play_next_section)
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = session,
                        settings = settings,
                        bitrateOptions = listOf(BitrateOption(null), BitrateOption(10_000_000u)),
                        seekIntervalOptions = listOf(5u, 10u, 15u),
                        dispatch = { event ->
                            events.add(event)
                            if (event is AppEvent.SetAutoPlayNextEpisode) {
                                settings = settings.copy(autoPlayNextEpisode = event.enabled)
                            }
                        },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        repeat(4) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }

        val autoPlayRow = composeRule.onNodeWithText(autoPlayLabel)
        autoPlayRow.assertIsFocused().assertIsOn()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        autoPlayRow.assertIsFocused().assertIsOff()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        autoPlayRow.assertIsFocused().assertIsOn()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playbackCategory).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Rail").assertIsFocused()

        assertEquals(
            listOf(
                AppEvent.SetAutoPlayNextEpisode(false),
                AppEvent.SetAutoPlayNextEpisode(true),
            ),
            events,
        )
    }

    @OptIn(UnstableApi::class)
    @Test
    fun playerHiddenHudUpNextFocusesPlayNextHandlesCenterRightCancelAndBackInvariants() {
        val events = mutableListOf<AppEvent>()
        val nextEpisode =
            AdjacentEpisode(
                id = "ep-2",
                seasonNumber = 1u,
                episodeNumber = 2u,
                title = "Half Loop",
                imageUrl = "http://127.0.0.1:1/ep2.jpg",
            )
        val outro =
            MediaSegment(
                id = "seg-outro",
                kind = MediaSegmentKind.OUTRO,
                startPositionMs = 500_000UL,
                endPositionMs = 595_000UL,
            )
        val plan =
            samplePlaybackPlan().copy(
                itemId = "ep-1",
                resumePositionMs = 520_000UL,
                durationMs = 600_000UL,
                nextEpisode = nextEpisode,
                segments = listOf(outro),
            )
        val playNextLabel = composeRule.activity.getString(R.string.player_play_next)
        val cancelLabel = composeRule.activity.getString(R.string.action_cancel)
        val skipOutroLabel = composeRule.activity.getString(R.string.player_skip_outro)
        val countdown10 = composeRule.activity.getString(R.string.player_up_next_countdown, 10)
        val episodeCode = composeRule.activity.getString(R.string.episode_season_number, 1, 2)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = { events.add(it) },
                        autoPlayNextEpisode = true,
                    )
                DisposableEffect(controller) {
                    controller.player.playWhenReady = false
                    controller.player.setMediaSource(SilenceMediaSource(600_000L * 1_000L), 520_000L)
                    controller.player.prepare()
                    onDispose {}
                }
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            controllerRef.hideHud()
            controllerRef.evaluateSegments(520_000L)
            events.clear()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(countdown10).assertIsDisplayed()
        composeRule.onNodeWithText(episodeCode).assertIsDisplayed()
        composeRule.onNodeWithText("Half Loop").assertIsDisplayed()
        composeRule.onNodeWithText(skipOutroLabel).assertDoesNotExist()
        composeRule.onNodeWithText(playNextLabel).assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        assertFalse(controllerRef.hudState.showHud)
        composeRule.onNodeWithText(cancelLabel).assertIsFocused()

        composeRule.runOnIdle { controllerRef.evaluateSegments(525_000L) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(countdown10).assertIsDisplayed()
        composeRule.onNodeWithText(cancelLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        assertFalse(controllerRef.hudState.showHud)
        composeRule.onNodeWithText(playNextLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        val switched = events.filterIsInstance<AppEvent.SwitchEpisode>()
        assertEquals(1, switched.size)
        assertEquals("ep-2", switched.single().targetEpisodeId)
        assertFalse(controllerRef.hudState.showHud)

        composeRule.runOnIdle {
            events.clear()
            controllerRef.evaluateSegments(525_000L)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playNextLabel).assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playNextLabel).assertDoesNotExist()
        composeRule.onNodeWithText(skipOutroLabel).assertDoesNotExist()
        assertTrue(events.none { it is AppEvent.ClosePlayback })

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(1, events.count { it is AppEvent.ClosePlayback })
    }

    @OptIn(UnstableApi::class)
    @Test
    fun playerEndedManualUpNextExitsOnSingleBackPress() {
        val events = mutableListOf<AppEvent>()
        val nextEpisode =
            AdjacentEpisode(
                id = "ep-2",
                seasonNumber = 1u,
                episodeNumber = 2u,
                title = "Half Loop",
                imageUrl = null,
            )
        val plan =
            samplePlaybackPlan().copy(
                itemId = "ep-1",
                resumePositionMs = 59_950UL,
                durationMs = 60_000UL,
                nextEpisode = nextEpisode,
            )
        val upNextLabel = composeRule.activity.getString(R.string.player_up_next)
        val playNextLabel = composeRule.activity.getString(R.string.player_play_next)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = { events.add(it) },
                        autoPlayNextEpisode = false,
                    )
                DisposableEffect(controller) {
                    controller.player.playWhenReady = false
                    controller.player.setMediaSource(SilenceMediaSource(60_000L * 1_000L), 59_950L)
                    controller.player.prepare()
                    onDispose {}
                }
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()

        lateinit var playbackLooper: Looper
        composeRule.runOnIdle {
            events.clear()
            playbackLooper = controllerRef.player.playbackLooper
            controllerRef.player.playWhenReady = true
        }
        val deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos()
        var ended = false
        while (!ended && System.nanoTime() < deadline) {
            shadowOf(playbackLooper).idle()
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.runOnUiThread {
                ended = controllerRef.hudState.upNextState?.isPlaybackEnded == true
            }
            if (ended) break
            ShadowSystemClock.advanceBy(Duration.ofMillis(25L))
            Thread.sleep(1L)
        }
        composeRule.waitForIdle()

        assertTrue(ended)
        assertFalse(controllerRef.hudState.showHud)
        composeRule.onNodeWithText(upNextLabel).assertIsDisplayed()
        composeRule.onNodeWithText(playNextLabel).assertIsDisplayed().assertIsFocused()
        assertTrue(events.none { it is AppEvent.SwitchEpisode || it is AppEvent.ClosePlayback })

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(1, events.count { it is AppEvent.ClosePlayback })
    }

    @OptIn(UnstableApi::class)
    @Test
    fun playerVisibleHudUpNextNavigatesFromInfoPreservesCancelOnHideAndRestoresTimelineFocus() {
        val events = mutableListOf<AppEvent>()
        val nextEpisode =
            AdjacentEpisode(
                id = "ep-2",
                seasonNumber = 1u,
                episodeNumber = 2u,
                title = "Half Loop",
                imageUrl = null,
            )
        val outro =
            MediaSegment(
                id = "seg-outro",
                kind = MediaSegmentKind.OUTRO,
                startPositionMs = 500_000UL,
                endPositionMs = 595_000UL,
            )
        val plan =
            samplePlaybackPlan().copy(
                itemId = "ep-1",
                resumePositionMs = 520_000UL,
                durationMs = 600_000UL,
                nextEpisode = nextEpisode,
                segments = listOf(outro),
            )
        val infoLabel = composeRule.activity.getString(R.string.player_stats_toggle)
        val timelineLabel = composeRule.activity.getString(R.string.player_timeline)
        val playNextLabel = composeRule.activity.getString(R.string.player_play_next)
        val cancelLabel = composeRule.activity.getString(R.string.action_cancel)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = { events.add(it) },
                        autoPlayNextEpisode = true,
                    )
                DisposableEffect(controller) {
                    controller.player.playWhenReady = false
                    controller.player.setMediaSource(SilenceMediaSource(600_000L * 1_000L), 520_000L)
                    controller.player.prepare()
                    onDispose {}
                }
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            controllerRef.evaluateSegments(520_000L)
            events.clear()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()
        composeRule.onNodeWithText(playNextLabel).assertIsDisplayed()

        composeRule.onNodeWithContentDescription(infoLabel).requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(infoLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playNextLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(cancelLabel).assertIsFocused()

        composeRule.runOnIdle { controllerRef.hideHud() }
        composeRule.waitForIdle()
        assertFalse(controllerRef.hudState.showHud)
        composeRule.onNodeWithText(cancelLabel).assertIsFocused()

        composeRule.runOnIdle { controllerRef.bumpHud() }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()

        composeRule.onNodeWithContentDescription(infoLabel).requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(cancelLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playNextLabel).assertDoesNotExist()
        assertTrue(events.none { it is AppEvent.ClosePlayback })
        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()
    }

    @Test
    fun tvSettingsScreenSkipSegmentChipsSelectDispatchAndReturnToRail() {
        val events = mutableListOf<AppEvent>()
        var settings by mutableStateOf(DEFAULT_APP_SETTINGS)
        val playbackCategory = composeRule.activity.getString(R.string.settings_category_playback)
        val introLabel = composeRule.activity.getString(R.string.settings_segment_intro)
        val outroLabel = composeRule.activity.getString(R.string.settings_segment_outro)
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = session,
                        settings = settings,
                        bitrateOptions = listOf(BitrateOption(null), BitrateOption(10_000_000u)),
                        seekIntervalOptions = listOf(5u, 10u, 15u),
                        dispatch = { event ->
                            events.add(event)
                            when (event) {
                                is AppEvent.SetSegmentSkipPreferences -> {
                                    settings = settings.copy(segmentSkipPreferences = event.preferences)
                                }

                                else -> Unit
                            }
                        },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        repeat(5) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }

        val introRow = composeRule.onNodeWithText(introLabel)
        introRow.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        introRow.assertIsFocused()
        assertEquals(SegmentSkipMode.AUTO_SKIP, settings.segmentSkipPreferences.intro)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        introRow.assertIsFocused()
        assertEquals(SegmentSkipMode.OFF, settings.segmentSkipPreferences.intro)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        introRow.assertIsFocused()
        assertEquals(SegmentSkipMode.OFF, settings.segmentSkipPreferences.intro)

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        introRow.assertIsFocused()
        assertEquals(SegmentSkipMode.AUTO_SKIP, settings.segmentSkipPreferences.intro)

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        introRow.assertIsFocused()
        assertEquals(SegmentSkipMode.ASK, settings.segmentSkipPreferences.intro)

        sendKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, repeatCount = 1)
        composeRule.waitForIdle()
        sendKeyUp(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        introRow.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playbackCategory).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Rail").assertIsFocused()

        introRow.requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(SegmentSkipMode.AUTO_SKIP, settings.segmentSkipPreferences.intro)

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(outroLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(SegmentSkipMode.OFF, settings.segmentSkipPreferences.outro)

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(SegmentSkipMode.ASK, settings.segmentSkipPreferences.outro)
        assertTrue(
            events.any {
                it ==
                    AppEvent.SetSegmentSkipPreferences(DEFAULT_SEGMENT_SKIP_PREFERENCES.copy(intro = SegmentSkipMode.AUTO_SKIP))
            },
        )
    }

    @Test
    fun tvSettingsScreenSubtitleAppearanceSelectsDispatchesPreviewAndReturnsToRail() {
        val events = mutableListOf<AppEvent>()
        var settings by mutableStateOf(DEFAULT_APP_SETTINGS)
        val audioCategory = composeRule.activity.getString(R.string.settings_audio_subtitles_section)
        val previewSample = composeRule.activity.getString(R.string.settings_subtitle_preview_sample)
        val sizeLabel = composeRule.activity.getString(R.string.settings_subtitle_size_label)
        val colorLabel = composeRule.activity.getString(R.string.settings_subtitle_color_label)
        val edgeLabel = composeRule.activity.getString(R.string.settings_subtitle_edge_label)
        val positionLabel = composeRule.activity.getString(R.string.settings_subtitle_position_label)
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = session,
                        settings = settings,
                        bitrateOptions = listOf(BitrateOption(null), BitrateOption(10_000_000u)),
                        seekIntervalOptions = listOf(5u, 10u, 15u, 30u, 45u),
                        dispatch = { event ->
                            events.add(event)
                            if (event is AppEvent.SetSubtitleStyle) {
                                settings = settings.copy(subtitleStyle = event.style)
                            }
                        },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(audioCategory).assertIsFocused().assertIsSelected()
        composeRule.mainClock.advanceTimeBy(TV_SETTINGS_CATEGORY_DEBOUNCE_MS + 20L)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(previewSample).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(sizeLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        assertEquals(SubtitleSize.EXTRA_LARGE, settings.subtitleStyle.size)

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(colorLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        assertEquals(SubtitleColor.YELLOW, settings.subtitleStyle.color)

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(edgeLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        assertEquals(SubtitleEdge.OUTLINE, settings.subtitleStyle.edge)
        composeRule.onNodeWithText(previewSample).assertIsDisplayed()
        val edgePreviewBounds = composeRule.onNodeWithTag(SUBTITLE_PREVIEW_TEST_TAG).getUnclippedBoundsInRoot()
        assertTrue(edgePreviewBounds.top >= 0.dp)
        assertTrue(edgePreviewBounds.bottom <= 540.dp)

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(positionLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        assertEquals(SubtitlePosition.RAISED, settings.subtitleStyle.position)
        composeRule.onNodeWithText(previewSample).assertIsDisplayed()
        val positionPreviewBounds = composeRule.onNodeWithTag(SUBTITLE_PREVIEW_TEST_TAG).getUnclippedBoundsInRoot()
        assertTrue(positionPreviewBounds.top >= 0.dp)
        assertTrue(positionPreviewBounds.bottom <= 540.dp)

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        assertEquals(SubtitlePosition.LOW, settings.subtitleStyle.position)
        composeRule.onNodeWithText(positionLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(audioCategory).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Rail").assertIsFocused()
        assertTrue(events.isNotEmpty())
    }

    @Test
    fun tvBrowseShellRestoresActiveRailAndGridFocusOnHorizontalNavigation() {
        val ready = sampleLibraryReadyState()

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(ready),
                    dispatch = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Movie 1").requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Movie 1").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Movie 7").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Movies").filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Movie 7").assertIsFocused()
    }

    @Test
    fun tvContextMenuIgnoresHeldLongPressReleaseAndRestoresCardFocusOnBack() {
        val events = mutableListOf<AppEvent>()
        var readyState by mutableStateOf(sampleLibraryReadyState())
        val playLabel = composeRule.activity.getString(R.string.action_play)
        val detailsLabel = composeRule.activity.getString(R.string.action_details)
        val favoriteLabel = composeRule.activity.getString(R.string.action_add_favorite)

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(readyState),
                    dispatch = { event ->
                        events.add(event)
                        when (event) {
                            is AppEvent.CardLongPress -> {
                                readyState =
                                    readyState.copy(
                                        contextMenu =
                                            ItemContextMenu(
                                                itemId = event.card.id,
                                                title = event.card.title,
                                                subtitle = event.card.subtitle,
                                                kind = event.card.kind,
                                                seriesId = event.card.seriesId,
                                                seriesName = event.card.seriesName,
                                                canResume = event.card.canResume,
                                                isPlayed = event.card.isPlayed,
                                                isFavorite = event.card.isFavorite,
                                            ),
                                    )
                            }

                            AppEvent.DismissContextMenu,
                            is AppEvent.PlayItem,
                            is AppEvent.OpenDetail,
                            is AppEvent.TogglePlayed,
                            is AppEvent.ToggleFavorite,
                            -> {
                                readyState = readyState.copy(contextMenu = null)
                            }

                            else -> Unit
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Movie 1").requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Movie 7").assertIsFocused()

        val card7 = readyState.library!!.items[6]
        composeRule.runOnIdle {
            readyState =
                readyState.copy(
                    contextMenu =
                        ItemContextMenu(
                            itemId = card7.id,
                            title = card7.title,
                            kind = card7.kind,
                            isPlayed = card7.isPlayed,
                            isFavorite = card7.isFavorite,
                        ),
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(playLabel).assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText(detailsLabel).assertIsDisplayed()
        composeRule.onNodeWithText(favoriteLabel).assertIsDisplayed()

        composeRule.runOnUiThread {
            val activity = composeRule.activity
            activity.dispatchKeyEvent(
                KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 1),
            )
            activity.dispatchKeyEvent(
                KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0),
            )
        }
        composeRule.waitForIdle()

        assertTrue(events.none { it is AppEvent.PlayItem })
        composeRule.onNodeWithText(playLabel).assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(detailsLabel).assertDoesNotExist()
        assertEquals(1, events.count { it is AppEvent.DismissContextMenu })
        composeRule.onNodeWithContentDescription("Movie 7").assertIsFocused()

        composeRule.runOnIdle {
            readyState =
                readyState.copy(
                    contextMenu =
                        ItemContextMenu(
                            itemId = card7.id,
                            title = card7.title,
                            kind = card7.kind,
                            isPlayed = card7.isPlayed,
                            isFavorite = card7.isFavorite,
                        ),
                )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertEquals(listOf(AppEvent.PlayItem("mov-7", false)), events.filterIsInstance<AppEvent.PlayItem>())
    }

    @Test
    fun tvAnchoredContextMenuDisplaysThumbnailBesideCardAndRestoresFocusOnBack() {
        val events = mutableListOf<AppEvent>()
        val baseReady = sampleLibraryReadyState()
        val itemsWithImages =
            baseReady.library!!.items.map { card ->
                card.copy(imageUrl = "http://127.0.0.1:1/${card.id}.jpg")
            }
        var readyState by mutableStateOf(
            baseReady.copy(library = baseReady.library.copy(items = itemsWithImages)),
        )
        val playLabel = composeRule.activity.getString(R.string.action_play)
        val detailsLabel = composeRule.activity.getString(R.string.action_details)

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(readyState),
                    dispatch = { event ->
                        events.add(event)
                        when (event) {
                            is AppEvent.CardLongPress -> {
                                readyState =
                                    readyState.copy(
                                        contextMenu =
                                            ItemContextMenu(
                                                itemId = event.card.id,
                                                title = event.card.title,
                                                subtitle = event.card.subtitle,
                                                kind = event.card.kind,
                                                seriesId = event.card.seriesId,
                                                seriesName = event.card.seriesName,
                                                imageUrl = event.card.imageUrl,
                                                anchorBounds = event.anchorBounds,
                                                canResume = event.card.canResume,
                                                isPlayed = event.card.isPlayed,
                                                isFavorite = event.card.isFavorite,
                                            ),
                                    )
                            }

                            AppEvent.DismissContextMenu -> {
                                readyState = readyState.copy(contextMenu = null)
                            }

                            else -> Unit
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasContentDescription("Movie 1") and isFocusable()).requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()

        val card7Node = composeRule.onNode(hasContentDescription("Movie 7") and isFocusable())
        card7Node.assertIsFocused()
        val card7BoundsDp = card7Node.getUnclippedBoundsInRoot()

        card7Node.performSemanticsAction(SemanticsActions.OnLongClick)
        composeRule.waitForIdle()

        val longPress7 = events.filterIsInstance<AppEvent.CardLongPress>().single()
        assertNotNull(longPress7.anchorBounds)
        val playNode = composeRule.onNodeWithText(playLabel).assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText(detailsLabel).assertIsDisplayed()
        val thumbnailNode =
            composeRule
                .onNode(
                    hasContentDescription("Movie 7") and !isFocusable(),
                ).assertIsDisplayed()
        assertTrue(thumbnailNode.getUnclippedBoundsInRoot().left >= card7BoundsDp.right)
        assertTrue(playNode.getUnclippedBoundsInRoot().left >= card7BoundsDp.right)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(detailsLabel).assertDoesNotExist()
        assertEquals(1, events.count { it is AppEvent.DismissContextMenu })
        card7Node.assertIsFocused()

        repeat(5) {
            sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
            composeRule.waitForIdle()
        }
        val card12Node = composeRule.onNode(hasContentDescription("Movie 12") and isFocusable())
        card12Node.assertIsFocused()
        val card12BoundsDp = card12Node.getUnclippedBoundsInRoot()

        card12Node.performSemanticsAction(SemanticsActions.OnLongClick)
        composeRule.waitForIdle()

        val flippedPlayNode = composeRule.onNodeWithText(playLabel).assertIsDisplayed().assertIsFocused()
        assertTrue(flippedPlayNode.getUnclippedBoundsInRoot().right <= card12BoundsDp.left)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()

        card12Node.assertIsFocused()
    }

    @Test
    fun tvBrowseBackFocusesSidebarThenExitsAndRightReturnsToContent() {
        val events = mutableListOf<AppEvent>()
        var exitCalls = 0
        val homeLabel = composeRule.activity.getString(R.string.nav_home)
        val favoritesLabel = composeRule.activity.getString(R.string.nav_favorites)
        val settingsLabel = composeRule.activity.getString(R.string.settings_title)
        val playbackCategory = composeRule.activity.getString(R.string.settings_category_playback)
        val maxQualityLabel = composeRule.activity.getString(R.string.settings_max_bitrate_section)
        val homeCard = sampleSearchCard("home-1", "Interstellar")
        val favoriteCard = sampleSearchCard("fav-1", "Arrival").copy(isFavorite = true)
        val baseLibrary = sampleLibraryReadyState()
        var readyState by mutableStateOf(
            baseLibrary.copy(
                backStack = listOf(AppDestination.Home),
                home =
                    baseLibrary.home.copy(
                        rails =
                            listOf(
                                MediaRail(
                                    id = "rail-home",
                                    kind = RailKind.ContinueWatching,
                                    items = listOf(homeCard),
                                ),
                            ),
                    ),
                favorites =
                    FavoritesState(
                        feed =
                            FavoritesFeed(
                                movies = listOf(favoriteCard),
                                series = emptyList(),
                                episodes = emptyList(),
                            ),
                        hasLoaded = true,
                    ),
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(readyState),
                    dispatch = { events.add(it) },
                    onExitApp = { exitCalls += 1 },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasContentDescription("Interstellar") and isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(homeLabel).filterToOne(isFocusable()).assertIsFocused()
        assertEquals(0, exitCalls)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNode(hasContentDescription("Interstellar") and isFocusable()).assertIsFocused()
        assertEquals(0, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(homeLabel).filterToOne(isFocusable()).assertIsFocused()
        assertEquals(0, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(1, exitCalls)

        composeRule.runOnIdle {
            readyState =
                readyState.copy(
                    backStack =
                        listOf(
                            AppDestination.Library(libraryId = "lib-movies", name = "Movies"),
                        ),
                )
        }
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Movie 1").assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Movie 7").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Movies").filterToOne(isFocusable()).assertIsFocused()
        assertEquals(1, exitCalls)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Movie 7").assertIsFocused()
        assertEquals(1, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Movies").filterToOne(isFocusable()).assertIsFocused()
        assertEquals(1, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(2, exitCalls)

        composeRule.runOnIdle {
            readyState = readyState.copy(backStack = listOf(AppDestination.Favorites))
        }
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNode(hasContentDescription("Arrival") and isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(favoritesLabel).filterToOne(isFocusable()).assertIsFocused()
        assertEquals(2, exitCalls)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNode(hasContentDescription("Arrival") and isFocusable()).assertIsFocused()
        assertEquals(2, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(favoritesLabel).filterToOne(isFocusable()).assertIsFocused()
        assertEquals(2, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(3, exitCalls)

        composeRule.runOnIdle {
            readyState = readyState.copy(backStack = listOf(AppDestination.Settings))
        }
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playbackCategory).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(maxQualityLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playbackCategory).assertIsFocused()
        assertEquals(3, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(settingsLabel).filterToOne(isFocusable()).assertIsFocused()
        assertEquals(3, exitCalls)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playbackCategory).assertIsFocused()
        assertEquals(3, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(settingsLabel).filterToOne(isFocusable()).assertIsFocused()
        assertEquals(3, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(4, exitCalls)
        assertTrue(events.isEmpty())
    }

    @Test
    fun tvPushedScreensAndOverlaysBackProgressesToSidebarBeforeExiting() {
        val events = mutableListOf<AppEvent>()
        var exitCalls = 0
        val base = sampleLibraryReadyState()
        val plan = samplePlaybackPlan()
        val detailState = sampleDetailState()
        val seriesState = sampleSeriesState()
        val collectionCard = sampleSearchCard("col-item-1", "Dune")
        val genreCard = sampleSearchCard("genre-item-1", "Contact")
        val playLabel = composeRule.activity.getString(R.string.action_play)
        val titleLabel = composeRule.activity.getString(R.string.library_sort_title)
        val sortTriggerLabel = composeRule.activity.getString(R.string.library_sort_button_asc, titleLabel)
        val dateAddedLabel = composeRule.activity.getString(R.string.library_sort_date_added)
        var readyState by mutableStateOf(
            base.copy(
                backStack =
                    listOf(
                        AppDestination.Library(libraryId = "lib-movies", name = "Movies"),
                        AppDestination.Search,
                        AppDestination.Genre("Sci-Fi"),
                        AppDestination.Collection(collectionId = "col-1", titleHint = "Dune Collection"),
                        AppDestination.Series(seriesId = seriesState.seriesId, titleHint = "Andor"),
                        AppDestination.Detail(itemId = detailState.itemId, titleHint = "Arrival"),
                        AppDestination.Player(plan),
                    ),
                detailById = mapOf(detailState.itemId to detailState),
                seriesById = mapOf(seriesState.seriesId to seriesState),
                collectionById =
                    mapOf(
                        "col-1" to
                            CollectionState(
                                collectionId = "col-1",
                                titleHint = "Dune Collection",
                                items = listOf(collectionCard),
                                isLoading = false,
                            ),
                    ),
                genreByName =
                    mapOf(
                        "Sci-Fi" to
                            GenreState(
                                genre = "Sci-Fi",
                                items = listOf(genreCard),
                                isLoading = false,
                            ),
                    ),
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(readyState),
                    dispatch = { event ->
                        events.add(event)
                        when (event) {
                            is AppEvent.ClosePlayback,
                            AppEvent.NavigateBack,
                            -> {
                                readyState = readyState.copy(backStack = readyState.backStack.dropLast(1))
                            }

                            AppEvent.DismissContextMenu -> {
                                readyState = readyState.copy(contextMenu = null)
                            }

                            else -> Unit
                        }
                    },
                    onExitApp = { exitCalls += 1 },
                )
            }
        }
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertTrue(events.last() is AppEvent.ClosePlayback)
        assertTrue(readyState.currentDestination is AppDestination.Detail)
        assertEquals(0, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(AppEvent.NavigateBack, events.last())
        assertTrue(readyState.currentDestination is AppDestination.Series)
        assertEquals(0, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(AppEvent.NavigateBack, events.last())
        assertTrue(readyState.currentDestination is AppDestination.Collection)
        assertEquals(0, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(AppEvent.NavigateBack, events.last())
        assertTrue(readyState.currentDestination is AppDestination.Genre)
        assertEquals(0, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(AppEvent.NavigateBack, events.last())
        assertEquals(AppDestination.Search, readyState.currentDestination)
        assertEquals(0, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(AppEvent.NavigateBack, events.last())
        assertTrue(readyState.currentDestination is AppDestination.Library)
        assertEquals(0, exitCalls)
        composeRule.onNodeWithContentDescription("Movie 1").assertIsFocused()

        composeRule.runOnIdle {
            readyState =
                readyState.copy(
                    contextMenu =
                        ItemContextMenu(
                            itemId = "mov-1",
                            title = "Movie 1",
                            kind = MediaKind.MOVIE,
                        ),
                )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playLabel).assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(AppEvent.DismissContextMenu, events.last())
        assertNull(readyState.contextMenu)
        assertEquals(0, exitCalls)
        composeRule.onNodeWithContentDescription("Movie 1").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(sortTriggerLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(dateAddedLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(dateAddedLabel).assertDoesNotExist()
        composeRule.onNodeWithText(sortTriggerLabel).assertIsFocused()
        assertEquals(0, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Movies").filterToOne(isFocusable()).assertIsFocused()
        assertEquals(0, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(1, exitCalls)
    }

    @Test
    fun tvSettingsLanguagePickerOverlayBackDismissesBeforeSidebarAndExit() {
        var exitCalls = 0
        val settingsLabel = composeRule.activity.getString(R.string.settings_title)
        val playbackCategory = composeRule.activity.getString(R.string.settings_category_playback)
        val audioCategory = composeRule.activity.getString(R.string.settings_audio_subtitles_section)
        val audioPrefLabel = composeRule.activity.getString(R.string.settings_preferred_audio_language_label)
        val ready =
            ReadyState(
                session =
                    SessionSummary(
                        accountId = "srv-1:usr-1",
                        serverId = "srv-1",
                        serverUrl = "https://jf.local",
                        localUrl = "https://jf.local",
                        remoteUrl = null,
                        activeEndpointKind = ServerEndpointKind.LOCAL,
                        serverName = "Jellyfin",
                        userId = "usr-1",
                        username = "alice",
                        avatarUrl = null,
                        hasPin = false,
                    ),
                backStack = listOf(AppDestination.Settings),
                bitrateOptions = listOf(BitrateOption(null)),
                seekIntervalOptions = listOf(10u),
                languageSettings =
                    LanguageSettingsState(
                        preferences =
                            LanguagePreferences(
                                audioLanguage = null,
                                subtitleLanguage = "ger",
                                subtitleMode = SubtitleMode.DEFAULT,
                                rememberAudioSelections = true,
                                rememberSubtitleSelections = true,
                            ),
                        availableLanguages =
                            listOf(
                                LanguageOption(code = "eng", displayName = "English"),
                                LanguageOption(code = "ger", displayName = "German"),
                            ),
                    ),
            )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(ready),
                    dispatch = {},
                    onExitApp = { exitCalls += 1 },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(playbackCategory).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(audioCategory).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()

        val audioButton = composeRule.onNodeWithText(audioPrefLabel).assertIsDisplayed()
        audioButton.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(LANGUAGE_PICKER_OVERLAY_TEST_TAG).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(LANGUAGE_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        audioButton.assertIsFocused()
        assertEquals(0, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(audioCategory).assertIsFocused()
        assertEquals(0, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(settingsLabel).filterToOne(isFocusable()).assertIsFocused()
        assertEquals(0, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(1, exitCalls)
    }

    @Test
    fun tvSeriesScreenOmitsBackButtonFocusesFirstEpisodeAndNavigatesBackWithHardwareBack() {
        val events = mutableListOf<AppEvent>()
        val backLabel = composeRule.activity.getString(R.string.action_back)
        val seriesState = sampleSeriesState()
        val ready =
            ReadyState(
                session =
                    SessionSummary(
                        accountId = "srv-1:usr-1",
                        serverId = "srv-1",
                        serverUrl = "https://jf.local",
                        localUrl = "https://jf.local",
                        remoteUrl = null,
                        activeEndpointKind = ServerEndpointKind.LOCAL,
                        serverName = "Jellyfin",
                        userId = "usr-1",
                        username = "alice",
                        avatarUrl = null,
                        hasPin = false,
                    ),
                backStack =
                    listOf(
                        AppDestination.Home,
                        AppDestination.Series(seriesId = seriesState.seriesId, titleHint = "Andor"),
                    ),
                seriesById = mapOf(seriesState.seriesId to seriesState),
            )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(ready),
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(backLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(backLabel).assertDoesNotExist()
        composeRule.onNodeWithText("Pilot").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Season 1").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Season 1").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Pilot").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.NavigateBack), events)
    }

    @Test
    fun tvSeriesScreenEmptyEpisodesFocusesSeasonAndSupportsHardwareBackWithoutSeasons() {
        val events = mutableListOf<AppEvent>()
        val backLabel = composeRule.activity.getString(R.string.action_back)
        val baseOverview = sampleSeriesState().overview!!
        val initialSeries =
            SeriesState(
                seriesId = baseOverview.id,
                overview = baseOverview.copy(episodes = emptyList()),
            )
        var ready by mutableStateOf(
            ReadyState(
                session =
                    SessionSummary(
                        accountId = "srv-1:usr-1",
                        serverId = "srv-1",
                        serverUrl = "https://jf.local",
                        localUrl = "https://jf.local",
                        remoteUrl = null,
                        activeEndpointKind = ServerEndpointKind.LOCAL,
                        serverName = "Jellyfin",
                        userId = "usr-1",
                        username = "alice",
                        avatarUrl = null,
                        hasPin = false,
                    ),
                backStack =
                    listOf(
                        AppDestination.Home,
                        AppDestination.Series(seriesId = initialSeries.seriesId, titleHint = baseOverview.title),
                    ),
                seriesById = mapOf(initialSeries.seriesId to initialSeries),
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(ready),
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(backLabel).assertDoesNotExist()
        composeRule.onNodeWithText("Season 1").assertIsFocused()

        composeRule.runOnIdle {
            val emptySeries =
                SeriesState(
                    seriesId = "series-empty",
                    overview =
                        baseOverview.copy(
                            id = "series-empty",
                            seasons = emptyList(),
                            selectedSeasonId = null,
                            episodes = emptyList(),
                        ),
                )
            ready =
                ready.copy(
                    backStack =
                        listOf(
                            AppDestination.Home,
                            AppDestination.Series(seriesId = emptySeries.seriesId, titleHint = baseOverview.title),
                        ),
                    seriesById = mapOf(emptySeries.seriesId to emptySeries),
                )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(backLabel).assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.NavigateBack), events)
    }

    @Test
    fun tvDetailScreenOmitsBackButtonSupportsCompactIconTogglesAndHardwareBack() {
        val events = mutableListOf<AppEvent>()
        val backLabel = composeRule.activity.getString(R.string.action_back)
        val playLabel = composeRule.activity.getString(R.string.action_play)
        val markWatchedLabel = composeRule.activity.getString(R.string.action_mark_watched)
        val addFavoriteLabel = composeRule.activity.getString(R.string.action_add_favorite)
        val detailState = sampleDetailState()
        var ready by mutableStateOf(
            ReadyState(
                session =
                    SessionSummary(
                        accountId = "srv-1:usr-1",
                        serverId = "srv-1",
                        serverUrl = "https://jf.local",
                        localUrl = "https://jf.local",
                        remoteUrl = null,
                        activeEndpointKind = ServerEndpointKind.LOCAL,
                        serverName = "Jellyfin",
                        userId = "usr-1",
                        username = "alice",
                        avatarUrl = null,
                        hasPin = false,
                    ),
                backStack =
                    listOf(
                        AppDestination.Home,
                        AppDestination.Detail(itemId = detailState.itemId, titleHint = "Arrival"),
                    ),
                detailById = mapOf(detailState.itemId to detailState),
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(ready),
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(backLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(backLabel).assertDoesNotExist()
        composeRule.onNodeWithText(markWatchedLabel).assertDoesNotExist()
        composeRule.onNodeWithText(addFavoriteLabel).assertDoesNotExist()
        composeRule.onNodeWithText(playLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(markWatchedLabel).assertIsFocused()
        composeRule.onNodeWithText(markWatchedLabel).assertIsDisplayed()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.TogglePlayed("mov-1", true)), events)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(addFavoriteLabel).assertIsFocused()
        composeRule.onNodeWithText(addFavoriteLabel).assertIsDisplayed()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(
            listOf<AppEvent>(
                AppEvent.TogglePlayed("mov-1", true),
                AppEvent.ToggleFavorite("mov-1", true),
            ),
            events,
        )

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Sci-Fi").assertIsFocused()
        composeRule.onNodeWithText(addFavoriteLabel).assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Sci-Fi").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playLabel).assertIsFocused()

        composeRule.runOnIdle {
            val noGenres = detailState.copy(detail = detailState.detail!!.copy(genres = emptyList()))
            ready = ready.copy(detailById = mapOf(noGenres.itemId to noGenres))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Sci-Fi").assertDoesNotExist()
        composeRule.onNodeWithText(playLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(AppEvent.NavigateBack, events.last())
    }

    @Test
    fun tvDetailScreenRendersTaglineGenresSpecBadgesCrewAndCast() {
        val playLabel = composeRule.activity.getString(R.string.action_play)
        val castHeading = composeRule.activity.getString(R.string.detail_cast)
        val badge4k = composeRule.activity.getString(R.string.badge_4k)
        val badge51 = composeRule.activity.getString(R.string.badge_channels_5_1)
        val badgeCc = composeRule.activity.getString(R.string.badge_subtitles_cc)
        val directedBy = composeRule.activity.getString(R.string.detail_directed_by, "Denis Villeneuve")
        val writtenBy = composeRule.activity.getString(R.string.detail_written_by, "Eric Heisserer")
        val separator = composeRule.activity.getString(R.string.metadata_separator)
        val baseState = sampleDetailState()
        val richState =
            baseState.copy(
                detail =
                    baseState.detail!!.copy(
                        overview =
                            "A renowned linguist is recruited by the military to translate alien communications " +
                                "after twelve mysterious spacecraft touch down across the globe. As nations teeter " +
                                "on the verge of global war, she races against time to uncover the true purpose of " +
                                "their visit while experiencing vivid visions that challenge her perception of " +
                                "memory and time.",
                    ),
            )

        composeRule.setContent {
            ButterfinTheme {
                TvDetailScreen(
                    state = richState,
                    dispatch = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Arrival").assertIsDisplayed()
        assertTrue(composeRule.onNodeWithText("Arrival").getUnclippedBoundsInRoot().top >= 0.dp)
        composeRule.onNodeWithText("Why are they here?").assertIsDisplayed()
        composeRule.onNodeWithText("Sci-Fi").assertIsDisplayed()
        composeRule.onNodeWithText("Drama").assertIsDisplayed()
        composeRule.onNodeWithText(badge4k).assertIsDisplayed()
        composeRule.onNodeWithText("HDR10").assertIsDisplayed()
        composeRule.onNodeWithText("EAC3").assertIsDisplayed()
        composeRule.onNodeWithText(badge51).assertIsDisplayed()
        composeRule.onNodeWithText(badgeCc).assertIsDisplayed()
        composeRule.onNodeWithText("$directedBy$separator$writtenBy").assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(castHeading).assertIsDisplayed()
        composeRule.onNodeWithText("AA").assertIsDisplayed()
        composeRule.onNodeWithText("Amy Adams").assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText("Louise Banks").assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playLabel).assertIsFocused()
        composeRule.onNodeWithText("Arrival").assertIsDisplayed()
        assertTrue(composeRule.onNodeWithText("Arrival").getUnclippedBoundsInRoot().top >= 0.dp)
    }

    @Test
    fun tvDetailScreenKeepsFocusAndUpdatesCaptionWhileTogglingPlayed() {
        val events = mutableListOf<AppEvent>()
        val markWatchedLabel = composeRule.activity.getString(R.string.action_mark_watched)
        val markUnwatchedLabel = composeRule.activity.getString(R.string.action_mark_unwatched)
        var state by mutableStateOf(sampleDetailState())

        composeRule.setContent {
            ButterfinTheme {
                TvDetailScreen(
                    state = state,
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(markWatchedLabel).assertIsFocused()
        composeRule.onNodeWithText(markWatchedLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.TogglePlayed("mov-1", true)), events)

        composeRule.runOnIdle {
            state =
                state.copy(
                    detail = state.detail!!.copy(isPlayed = true),
                    isUpdatingPlayed = true,
                )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(markUnwatchedLabel).assertIsFocused()
        composeRule.onNodeWithText(markUnwatchedLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(1, events.size)

        composeRule.runOnIdle {
            state = state.copy(isUpdatingPlayed = false)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(markUnwatchedLabel).assertIsFocused()
        composeRule.onNodeWithText(markUnwatchedLabel).assertIsDisplayed()
    }

    @Test
    fun tvDetailScreenErrorFallbackOmitsBackButtonAndSupportsHardwareBack() {
        val events = mutableListOf<AppEvent>()
        val backLabel = composeRule.activity.getString(R.string.action_back)
        val missingDetail =
            DetailState(
                itemId = "mov-missing",
                detail = null,
                isLoading = false,
                error = "Offline",
            )
        val ready =
            ReadyState(
                session =
                    SessionSummary(
                        accountId = "srv-1:usr-1",
                        serverId = "srv-1",
                        serverUrl = "https://jf.local",
                        localUrl = "https://jf.local",
                        remoteUrl = null,
                        activeEndpointKind = ServerEndpointKind.LOCAL,
                        serverName = "Jellyfin",
                        userId = "usr-1",
                        username = "alice",
                        avatarUrl = null,
                        hasPin = false,
                    ),
                backStack =
                    listOf(
                        AppDestination.Home,
                        AppDestination.Detail(itemId = missingDetail.itemId, titleHint = null),
                    ),
                detailById = mapOf(missingDetail.itemId to missingDetail),
            )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(ready),
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Offline").assertIsDisplayed()
        composeRule.onNodeWithText(backLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(backLabel).assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.NavigateBack), events)
    }

    @Test
    fun tvSearchScreenOmitsBackButtonKeepsInputFocusOnLeftAndSupportsHardwareBack() {
        val events = mutableListOf<AppEvent>()
        val backLabel = composeRule.activity.getString(R.string.action_back)
        val submitLabel = composeRule.activity.getString(R.string.search_submit)
        val allScopeLabel = composeRule.activity.getString(R.string.search_scope_all)
        val moviesScopeLabel = composeRule.activity.getString(R.string.search_scope_movies)
        val showsScopeLabel = composeRule.activity.getString(R.string.search_scope_shows)
        val ready =
            ReadyState(
                session =
                    SessionSummary(
                        accountId = "srv-1:usr-1",
                        serverId = "srv-1",
                        serverUrl = "https://jf.local",
                        localUrl = "https://jf.local",
                        remoteUrl = null,
                        activeEndpointKind = ServerEndpointKind.LOCAL,
                        serverName = "Jellyfin",
                        userId = "usr-1",
                        username = "alice",
                        avatarUrl = null,
                        hasPin = false,
                    ),
                backStack = listOf(AppDestination.Home, AppDestination.Search),
                search =
                    SearchState(
                        results =
                            listOf(
                                sampleSearchCard("mov-1", "Arrival"),
                                sampleSearchCard("mov-2", "Dune"),
                            ),
                        hasSearched = true,
                    ),
            )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(ready),
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(backLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(backLabel).assertDoesNotExist()
        composeRule.onNodeWithText(allScopeLabel).assertIsDisplayed()
        composeRule.onNodeWithText(moviesScopeLabel).assertIsDisplayed()
        composeRule.onNodeWithText(showsScopeLabel).assertIsDisplayed()
        composeRule
            .onNodeWithText(composeRule.activity.getString(R.string.favorites_tab_episodes))
            .assertDoesNotExist()
        assertEquals(
            listOf(SearchScope.ALL, SearchScope.MOVIES, SearchScope.SHOWS),
            SearchScope.entries,
        )
        composeRule.onNode(hasSetTextAction()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNode(hasSetTextAction()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNode(hasSetTextAction()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(allScopeLabel).assertIsFocused()

        composeRule.onNodeWithText(submitLabel).requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(submitLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(submitLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(allScopeLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.NavigateBack), events)
    }

    @Test
    fun tvDetailCastCardClickDispatchesSearchByPerson() {
        val events = mutableListOf<AppEvent>()

        composeRule.setContent {
            ButterfinTheme {
                TvDetailScreen(
                    state = sampleDetailState(),
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Amy Adams").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(
            listOf<AppEvent>(
                AppEvent.SearchByPerson(
                    personId = "act-1",
                    personName = "Amy Adams",
                ),
            ),
            events,
        )
    }

    @Test
    fun tvSearchScreenPersonSearchSkipsInputFocusAndFocusesFirstResultOnLoad() {
        val events = mutableListOf<AppEvent>()
        val results =
            listOf(
                sampleSearchCard("mov-1", "Arrival"),
                sampleSearchCard("mov-2", "Nocturnal Animals"),
            )
        var ready by mutableStateOf(
            ReadyState(
                session =
                    SessionSummary(
                        accountId = "srv-1:usr-1",
                        serverId = "srv-1",
                        serverUrl = "https://jf.local",
                        localUrl = "https://jf.local",
                        remoteUrl = null,
                        activeEndpointKind = ServerEndpointKind.LOCAL,
                        serverName = "Jellyfin",
                        userId = "usr-1",
                        username = "alice",
                        avatarUrl = null,
                        hasPin = false,
                    ),
                backStack =
                    listOf(
                        AppDestination.Home,
                        AppDestination.Detail(itemId = "mov-1", titleHint = "Arrival"),
                        AppDestination.Search,
                    ),
                search =
                    SearchState(
                        scope = SearchScope.ALL,
                        query = "Amy Adams",
                        personId = "act-1",
                        isSearching = true,
                    ),
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(ready),
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Amy Adams").assertIsDisplayed().assertIsNotFocused()

        composeRule.runOnIdle {
            ready =
                ready.copy(
                    search =
                        ready.search.copy(
                            results = results,
                            isSearching = false,
                            hasSearched = true,
                        ),
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Amy Adams").assertIsNotFocused()
        composeRule.onNodeWithContentDescription("Arrival").assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Nocturnal Animals").assertIsFocused()
        assertTrue(events.isEmpty())

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.NavigateBack), events)
    }

    @Test
    fun tvSearchScreenPersonSearchEmptyResultsSkipsInputFocusesScopeAndSupportsHardwareBack() {
        val events = mutableListOf<AppEvent>()
        val backLabel = composeRule.activity.getString(R.string.action_back)
        val allScopeLabel = composeRule.activity.getString(R.string.search_scope_all)
        var ready by mutableStateOf(
            ReadyState(
                session =
                    SessionSummary(
                        accountId = "srv-1:usr-1",
                        serverId = "srv-1",
                        serverUrl = "https://jf.local",
                        localUrl = "https://jf.local",
                        remoteUrl = null,
                        activeEndpointKind = ServerEndpointKind.LOCAL,
                        serverName = "Jellyfin",
                        userId = "usr-1",
                        username = "alice",
                        avatarUrl = null,
                        hasPin = false,
                    ),
                backStack = listOf(AppDestination.Home, AppDestination.Search),
                search =
                    SearchState(
                        scope = SearchScope.ALL,
                        query = "Amy Adams",
                        personId = "act-1",
                        isSearching = true,
                    ),
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(ready),
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(backLabel).assertDoesNotExist()
        composeRule.onNodeWithText("Amy Adams").assertIsNotFocused()

        composeRule.runOnIdle {
            ready =
                ready.copy(
                    search =
                        ready.search.copy(
                            results = emptyList(),
                            isSearching = false,
                            hasSearched = true,
                        ),
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Amy Adams").assertIsNotFocused()
        composeRule.onNodeWithText(allScopeLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.NavigateBack), events)
    }

    @Test
    fun tvSearchScreenPersonSearchErrorSkipsInputFocusesScopeAndSupportsHardwareBack() {
        val events = mutableListOf<AppEvent>()
        val backLabel = composeRule.activity.getString(R.string.action_back)
        val allScopeLabel = composeRule.activity.getString(R.string.search_scope_all)
        var ready by mutableStateOf(
            ReadyState(
                session =
                    SessionSummary(
                        accountId = "srv-1:usr-1",
                        serverId = "srv-1",
                        serverUrl = "https://jf.local",
                        localUrl = "https://jf.local",
                        remoteUrl = null,
                        activeEndpointKind = ServerEndpointKind.LOCAL,
                        serverName = "Jellyfin",
                        userId = "usr-1",
                        username = "alice",
                        avatarUrl = null,
                        hasPin = false,
                    ),
                backStack = listOf(AppDestination.Home, AppDestination.Search),
                search =
                    SearchState(
                        scope = SearchScope.ALL,
                        query = "Amy Adams",
                        personId = "act-1",
                        isSearching = true,
                    ),
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(ready),
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(backLabel).assertDoesNotExist()
        composeRule.onNodeWithText("Amy Adams").assertIsNotFocused()

        composeRule.runOnIdle {
            ready =
                ready.copy(
                    search =
                        ready.search.copy(
                            results = listOf(sampleSearchCard("mov-1", "Arrival")),
                            isSearching = false,
                            hasSearched = true,
                            error = "Offline",
                        ),
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Offline").assertIsDisplayed()
        composeRule.onNodeWithText("Amy Adams").assertIsNotFocused()
        composeRule.onNodeWithText(allScopeLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.NavigateBack), events)
    }

    @Test
    fun tvMediaCardRendersSymbolStatusBadgesAndOmitsUnwatchedCounts() {
        val watchedLabel = composeRule.activity.getString(R.string.badge_watched)
        val favoriteLabel = composeRule.activity.getString(R.string.badge_favorite)
        val remainingLabel =
            composeRule.activity.getString(
                R.string.badge_remaining,
                composeRule.activity.getString(R.string.duration_minutes, 24),
            )
        var card by mutableStateOf(
            MediaCard(
                id = "series-1",
                title = "Andor",
                subtitle = null,
                metadata = ItemMetadata(year = 2022u, runtimeMinutes = null, communityRating = null, officialRating = null),
                overview = null,
                badge = CardBadge.UnwatchedCount(9u),
                kind = MediaKind.SERIES,
                aspect = CardAspect.POSTER,
                clickAction = CardClickAction.OPEN_SERIES,
                seriesId = null,
                seriesName = null,
                imageUrl = null,
                backdropUrl = null,
                progressFraction = null,
                canResume = false,
                isPlayed = false,
                isFavorite = false,
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvMediaCard(
                    card = card,
                    onClick = {},
                    onLongClick = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("9", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText(watchedLabel, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(watchedLabel, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(favoriteLabel, useUnmergedTree = true).assertDoesNotExist()

        composeRule.runOnIdle {
            card =
                card.copy(
                    badge = CardBadge.RemainingMinutes(24u),
                    progressFraction = 0.4f,
                    isPlayed = false,
                    isFavorite = false,
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(remainingLabel, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(watchedLabel, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(favoriteLabel, useUnmergedTree = true).assertDoesNotExist()

        composeRule.runOnIdle {
            card =
                card.copy(
                    badge = CardBadge.RemainingMinutes(24u),
                    progressFraction = 0.4f,
                    isPlayed = true,
                    isFavorite = true,
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(watchedLabel, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText(watchedLabel).assertDoesNotExist()
        composeRule.onNodeWithText(remainingLabel, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText(remainingLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(watchedLabel, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(favoriteLabel, useUnmergedTree = true).assertIsDisplayed()
        composeRule
            .onNode(
                hasContentDescription(card.title) and
                    hasContentDescription(watchedLabel) and
                    hasContentDescription(favoriteLabel),
            ).assertIsDisplayed()

        composeRule.runOnIdle {
            card =
                card.copy(
                    badge = null,
                    progressFraction = null,
                    isPlayed = false,
                    isFavorite = false,
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(watchedLabel, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(favoriteLabel, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(watchedLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(favoriteLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(card.title).assertIsDisplayed()
    }

    @Test
    fun tvSeriesScreenRendersEpisodeStatusSymbolsWithoutWatchedText() {
        val watchedLabel = composeRule.activity.getString(R.string.badge_watched)
        val favoriteLabel = composeRule.activity.getString(R.string.badge_favorite)
        val baseState = sampleSeriesState()
        val overview = baseState.overview!!
        val state =
            baseState.copy(
                overview =
                    overview.copy(
                        episodes =
                            overview.episodes.mapIndexed { index, episode ->
                                if (index == 0) episode.copy(isPlayed = true, isFavorite = true) else episode
                            },
                    ),
            )

        composeRule.setContent {
            ButterfinTheme {
                TvSeriesScreen(
                    state = state,
                    dispatch = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(watchedLabel, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText(watchedLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(watchedLabel, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(favoriteLabel, useUnmergedTree = true).assertIsDisplayed()
        composeRule
            .onNode(
                hasText("Pilot") and
                    hasContentDescription(watchedLabel) and
                    hasContentDescription(favoriteLabel),
            ).assertIsDisplayed()
    }

    @Test
    fun tvSeriesScreenFocusesOffScreenTargetEpisodeRendersProgressAndPreservesFocusOnSeasonSwitch() {
        val events = mutableListOf<AppEvent>()
        val watchedLabel = composeRule.activity.getString(R.string.badge_watched)
        val favoriteLabel = composeRule.activity.getString(R.string.badge_favorite)
        val seasons =
            (1..30).map { num ->
                SeasonSummary(
                    id = "season-$num",
                    name = "Season $num",
                    indexNumber = num.toUInt(),
                    episodeCount = 10u,
                )
            }
        val season24Episodes =
            (1..10).map { num ->
                when (num) {
                    6 -> {
                        EpisodeItem(
                            id = "ep-2406",
                            title = "Season 24 Ep 6",
                            seasonNumber = 24u,
                            episodeNumber = 6u,
                            metadata = ItemMetadata(year = 2024u, runtimeMinutes = 42u, communityRating = null, officialRating = null),
                            overview = "Played episode.",
                            imageUrl = null,
                            progressFraction = 0.5f,
                            resumePositionMs = 600_000UL,
                            remainingMinutes = 20u,
                            canResume = false,
                            isPlayed = true,
                            isFavorite = false,
                        )
                    }

                    7 -> {
                        EpisodeItem(
                            id = "ep-2407",
                            title = "Season 24 Ep 7",
                            seasonNumber = 24u,
                            episodeNumber = 7u,
                            metadata = ItemMetadata(year = 2024u, runtimeMinutes = 35u, communityRating = 8.9f, officialRating = null),
                            overview = "In-progress target episode.",
                            imageUrl = null,
                            progressFraction = 0.4f,
                            resumePositionMs = 860_000UL,
                            remainingMinutes = 21u,
                            canResume = true,
                            isPlayed = false,
                            isFavorite = false,
                        )
                    }

                    8 -> {
                        EpisodeItem(
                            id = "ep-2408",
                            title = "Season 24 Ep 8",
                            seasonNumber = 24u,
                            episodeNumber = 8u,
                            metadata = ItemMetadata(year = 2024u, runtimeMinutes = 40u, communityRating = null, officialRating = null),
                            overview = "Remaining-only progress episode.",
                            imageUrl = null,
                            progressFraction = 0.25f,
                            resumePositionMs = 0UL,
                            remainingMinutes = 30u,
                            canResume = true,
                            isPlayed = false,
                            isFavorite = true,
                        )
                    }

                    else -> {
                        EpisodeItem(
                            id = "ep-240$num",
                            title = "Season 24 Ep $num",
                            seasonNumber = 24u,
                            episodeNumber = num.toUInt(),
                            metadata = ItemMetadata(year = 2024u, runtimeMinutes = 42u, communityRating = null, officialRating = null),
                            overview = "Episode $num overview.",
                            imageUrl = null,
                            progressFraction = null,
                            resumePositionMs = 0UL,
                            remainingMinutes = null,
                            canResume = false,
                            isPlayed = false,
                            isFavorite = false,
                        )
                    }
                }
            }
        val season25Episodes =
            (1..10).map { num ->
                EpisodeItem(
                    id = "ep-250$num",
                    title = "Season 25 Ep $num",
                    seasonNumber = 25u,
                    episodeNumber = num.toUInt(),
                    metadata = ItemMetadata(year = 2025u, runtimeMinutes = 42u, communityRating = null, officialRating = null),
                    overview = "Season 25 overview $num.",
                    imageUrl = null,
                    progressFraction = null,
                    resumePositionMs = 0UL,
                    remainingMinutes = null,
                    canResume = false,
                    isPlayed = false,
                    isFavorite = false,
                )
            }
        val loadedOverview =
            SeriesOverview(
                id = "series-progress",
                title = "The Expanse",
                metadata = ItemMetadata(year = 2015u, runtimeMinutes = null, communityRating = 8.5f, officialRating = "TV-14"),
                overview = "Humanity colonizes the solar system.",
                backdropUrl = null,
                seasons = seasons,
                selectedSeasonId = "season-24",
                focusEpisodeId = "ep-2407",
                episodes = season24Episodes,
            )
        var state by mutableStateOf(
            SeriesState(
                seriesId = "series-progress",
                titleHint = "The Expanse",
                overview = null,
                isLoading = true,
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvSeriesScreen(
                    state = state,
                    dispatch = { event ->
                        events.add(event)
                        if (event is AppEvent.SelectSeason && event.seasonId == "season-25") {
                            val current = state.overview ?: return@TvSeriesScreen
                            state =
                                state.copy(
                                    overview =
                                        current.copy(
                                            selectedSeasonId = "season-25",
                                            focusEpisodeId = null,
                                        ),
                                    isLoadingSeason = true,
                                )
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            state = state.copy(overview = loadedOverview, isLoading = false)
        }
        composeRule.waitForIdle()

        val resumeLabel = composeRule.activity.getString(R.string.action_resume, "14:20")
        val remaining21Label = composeRule.activity.getString(R.string.badge_remaining, "21m")
        val progressStatusLabel =
            composeRule.activity.getString(
                R.string.episode_progress_status,
                resumeLabel,
                remaining21Label,
            )
        val remaining30Label = composeRule.activity.getString(R.string.badge_remaining, "30m")
        val remaining20Label = composeRule.activity.getString(R.string.badge_remaining, "20m")

        composeRule.onNodeWithText("Season 24").assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithText("Season 1").assertDoesNotExist()
        composeRule.onNodeWithText("Season 24 Ep 7").assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText("Season 24 Ep 1").assertDoesNotExist()
        composeRule
            .onNode(
                hasText("Season 24 Ep 7") and hasText(progressStatusLabel) and hasText(remaining21Label),
            ).assertIsDisplayed()
        composeRule
            .onNode(
                hasText("Season 24 Ep 8") and hasText(remaining30Label),
            ).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule
            .onNode(
                hasText("Season 24 Ep 6") and hasContentDescription(watchedLabel),
            ).assertIsDisplayed()
            .assertIsFocused()
        composeRule.onNodeWithText(remaining20Label, useUnmergedTree = true).assertDoesNotExist()

        composeRule.runOnIdle {
            val current = state.overview!!
            state =
                state.copy(
                    overview =
                        current.copy(
                            episodes =
                                current.episodes.map { episode ->
                                    if (episode.id == "ep-2406") episode.copy(isFavorite = true) else episode
                                },
                        ),
                )
        }
        composeRule.waitForIdle()
        composeRule
            .onNode(
                hasText("Season 24 Ep 6") and
                    hasContentDescription(watchedLabel) and
                    hasContentDescription(favoriteLabel),
            ).assertIsDisplayed()
            .assertIsFocused()

        composeRule.onNodeWithText("Season 24").requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Season 24").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Season 25").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(
            listOf<AppEvent>(AppEvent.SelectSeason("series-progress", "season-25")),
            events,
        )

        composeRule.runOnIdle {
            val current = state.overview!!
            state =
                state.copy(
                    overview = current.copy(episodes = season25Episodes),
                    isLoadingSeason = false,
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Season 25").assertIsSelected().assertIsFocused()
        composeRule.onNodeWithText("Season 25 Ep 1").assertIsDisplayed()
        composeRule.onNodeWithText("Season 25 Ep 7").assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Season 25 Ep 1").assertIsFocused()
    }

    @Test
    fun tvSeriesScreenCachedToFreshOverviewScrollsToNewTargetSeasonAndEpisode() {
        val seasons =
            (1..30).map { num ->
                SeasonSummary(
                    id = "season-$num",
                    name = "Season $num",
                    indexNumber = num.toUInt(),
                    episodeCount = 10u,
                )
            }
        val season1Episodes =
            (1..10).map { num ->
                EpisodeItem(
                    id = "ep-10$num",
                    title = "Season 1 Ep $num",
                    seasonNumber = 1u,
                    episodeNumber = num.toUInt(),
                    metadata = ItemMetadata(year = 2015u, runtimeMinutes = 42u, communityRating = null, officialRating = null),
                    overview = "Season 1 episode $num.",
                    imageUrl = null,
                    progressFraction = null,
                    resumePositionMs = 0UL,
                    remainingMinutes = null,
                    canResume = false,
                    isPlayed = false,
                    isFavorite = false,
                )
            }
        val season24Episodes =
            (1..10).map { num ->
                EpisodeItem(
                    id = "ep-240$num",
                    title = "Season 24 Ep $num",
                    seasonNumber = 24u,
                    episodeNumber = num.toUInt(),
                    metadata = ItemMetadata(year = 2024u, runtimeMinutes = 42u, communityRating = null, officialRating = null),
                    overview = "Season 24 episode $num.",
                    imageUrl = null,
                    progressFraction = if (num == 7) 0.4f else null,
                    resumePositionMs = if (num == 7) 860_000UL else 0UL,
                    remainingMinutes = if (num == 7) 21u else null,
                    canResume = num == 7,
                    isPlayed = num < 7,
                    isFavorite = false,
                )
            }
        val cachedOverview =
            SeriesOverview(
                id = "series-cached",
                title = "The Expanse",
                metadata = ItemMetadata(year = 2015u, runtimeMinutes = null, communityRating = 8.5f, officialRating = "TV-14"),
                overview = "Humanity colonizes the solar system.",
                backdropUrl = null,
                seasons = seasons,
                selectedSeasonId = "season-1",
                focusEpisodeId = null,
                episodes = season1Episodes,
            )
        val freshOverview =
            cachedOverview.copy(
                selectedSeasonId = "season-24",
                focusEpisodeId = "ep-2407",
                episodes = season24Episodes,
            )
        var state by mutableStateOf(
            SeriesState(
                seriesId = "series-cached",
                titleHint = "The Expanse",
                overview = cachedOverview,
                isLoading = false,
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvSeriesScreen(
                    state = state,
                    dispatch = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Season 1").assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithText("Season 1 Ep 1").assertIsDisplayed().assertIsFocused()

        composeRule.runOnIdle {
            state = state.copy(overview = freshOverview)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Season 24").assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithText("Season 1").assertDoesNotExist()
        composeRule.onNodeWithText("Season 24 Ep 7").assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText("Season 24 Ep 1").assertDoesNotExist()
    }

    @Test
    fun tvDetailScreenRendersPosterStatusSymbolsWithoutWatchedText() {
        val watchedLabel = composeRule.activity.getString(R.string.badge_watched)
        val favoriteLabel = composeRule.activity.getString(R.string.badge_favorite)
        val baseState = sampleDetailState()
        val state =
            baseState.copy(
                detail =
                    baseState.detail!!.copy(
                        isPlayed = true,
                        isFavorite = true,
                    ),
            )

        composeRule.setContent {
            ButterfinTheme {
                TvDetailScreen(
                    state = state,
                    dispatch = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(watchedLabel, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText(watchedLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(watchedLabel, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(favoriteLabel, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(watchedLabel).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(favoriteLabel).assertIsDisplayed()
    }

    @Test
    fun tvLibrarySortOverlayRestoresFocusOnBackAndAppliesDefaultSortOrder() {
        val events = mutableListOf<AppEvent>()
        val ready = sampleLibraryReadyState()
        val titleLabel = composeRule.activity.getString(R.string.library_sort_title)
        val sortTriggerLabel = composeRule.activity.getString(R.string.library_sort_button_asc, titleLabel)
        val dateAddedLabel = composeRule.activity.getString(R.string.library_sort_date_added)
        val ascendingLabel = composeRule.activity.getString(R.string.library_sort_ascending)
        val descendingLabel = composeRule.activity.getString(R.string.library_sort_descending)

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(ready),
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Movie 1").requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(sortTriggerLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(ascendingLabel).assertIsDisplayed()
        composeRule.onNodeWithText(descendingLabel).assertIsDisplayed()
        composeRule.onNodeWithText(titleLabel).assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(titleLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(dateAddedLabel).assertDoesNotExist()
        assertTrue(events.isEmpty())
        composeRule.onNodeWithText(sortTriggerLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(titleLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(dateAddedLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(dateAddedLabel).assertDoesNotExist()
        assertEquals(
            listOf<AppEvent>(
                AppEvent.LibraryUpdateQuery(
                    sortBy = LibrarySortBy.DATE_ADDED,
                    sortOrder = SortOrder.DESCENDING,
                    filters = DEFAULT_LIBRARY_FILTERS,
                ),
            ),
            events,
        )
        composeRule.onNodeWithText(sortTriggerLabel).assertIsFocused()
    }

    @Test
    fun tvLibraryFilterOverlayStagesSelectionsAppliesOnceAndRestoresFocusOnBack() {
        val events = mutableListOf<AppEvent>()
        val baseReady = sampleLibraryReadyState()
        val ready =
            baseReady.copy(
                library =
                    baseReady.library!!.copy(
                        filterOptions =
                            LibraryFilterOptions(
                                genres = (1..16).map { "Genre $it" },
                                years = (2025 downTo 2010).map { it.toUInt() },
                                officialRatings = listOf("PG-13"),
                                tags = listOf("4k"),
                            ),
                    ),
            )
        val filterTriggerLabel = composeRule.activity.getString(R.string.library_filter_button)
        val allLabel = composeRule.activity.getString(R.string.library_filter_status_all)
        val unwatchedLabel = composeRule.activity.getString(R.string.library_filter_status_unwatched)
        val watchedLabel = composeRule.activity.getString(R.string.library_filter_status_watched)
        val favoritesOnlyLabel = composeRule.activity.getString(R.string.library_filter_favorites_only)
        val genresLabel = composeRule.activity.getString(R.string.library_filter_section_genres)
        val yearsLabel = composeRule.activity.getString(R.string.library_filter_section_years)
        val applyLabel = composeRule.activity.getString(R.string.library_filter_apply)

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(ready),
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Movie 1").requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(filterTriggerLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(allLabel).assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText(genresLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(unwatchedLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertTrue(events.isEmpty())

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(applyLabel).assertDoesNotExist()
        assertTrue(events.isEmpty())
        composeRule.onNodeWithText(filterTriggerLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(allLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(watchedLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(favoritesOnlyLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(watchedLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(unwatchedLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(genresLabel).requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        repeat(12) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText("Genre 12").assertIsDisplayed().assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertTrue(events.isEmpty())

        repeat(5) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(yearsLabel).assertIsDisplayed().assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(yearsLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("2025").assertIsDisplayed().assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertTrue(events.isEmpty())

        composeRule.onNodeWithText(applyLabel).requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(applyLabel).assertDoesNotExist()
        assertEquals(
            listOf<AppEvent>(
                AppEvent.LibraryUpdateQuery(
                    sortBy = LibrarySortBy.TITLE,
                    sortOrder = SortOrder.ASCENDING,
                    filters =
                        DEFAULT_LIBRARY_FILTERS.copy(
                            watchStatus = WatchStatusFilter.UNWATCHED,
                            genres = listOf("Genre 12"),
                            years = listOf(2025u),
                        ),
                ),
            ),
            events,
        )
        composeRule.onNodeWithText(filterTriggerLabel).assertIsFocused()
    }

    @Test
    fun libraryStateActiveFilterCountAndMatchesQueryInvariants() {
        val defaultState = LibraryState(libraryId = "lib-1", name = "Movies")
        assertEquals(0, defaultState.activeFilterCount)
        assertTrue(
            defaultState.matchesQuery(
                libraryId = "lib-1",
                sortBy = LibrarySortBy.TITLE,
                sortOrder = SortOrder.ASCENDING,
                filters = DEFAULT_LIBRARY_FILTERS,
            ),
        )
        assertFalse(
            defaultState.matchesQuery(
                libraryId = "lib-2",
                sortBy = LibrarySortBy.TITLE,
                sortOrder = SortOrder.ASCENDING,
                filters = DEFAULT_LIBRARY_FILTERS,
            ),
        )
        assertFalse(
            defaultState.matchesQuery(
                libraryId = "lib-1",
                sortBy = LibrarySortBy.DATE_ADDED,
                sortOrder = SortOrder.ASCENDING,
                filters = DEFAULT_LIBRARY_FILTERS,
            ),
        )
        assertFalse(
            defaultState.matchesQuery(
                libraryId = "lib-1",
                sortBy = LibrarySortBy.TITLE,
                sortOrder = SortOrder.DESCENDING,
                filters = DEFAULT_LIBRARY_FILTERS,
            ),
        )

        val filtered =
            LibraryFilters(
                watchStatus = WatchStatusFilter.UNWATCHED,
                favoritesOnly = true,
                genres = listOf("Sci-Fi", "Drama"),
                years = listOf(2024u),
                officialRatings = listOf("PG-13"),
                tags = listOf("4k", "space"),
                startsWith = "D",
            )
        val filteredState =
            defaultState.copy(
                sortBy = LibrarySortBy.COMMUNITY_RATING,
                sortOrder = SortOrder.DESCENDING,
                filters = filtered,
            )
        assertEquals(9, filteredState.activeFilterCount)
        assertTrue(
            filteredState.matchesQuery(
                libraryId = "lib-1",
                sortBy = LibrarySortBy.COMMUNITY_RATING,
                sortOrder = SortOrder.DESCENDING,
                filters = filtered,
            ),
        )
        assertFalse(
            filteredState.matchesQuery(
                libraryId = "lib-1",
                sortBy = LibrarySortBy.COMMUNITY_RATING,
                sortOrder = SortOrder.DESCENDING,
                filters = filtered.copy(favoritesOnly = false),
            ),
        )
        assertFalse(
            filteredState.matchesQuery(
                libraryId = "lib-1",
                sortBy = LibrarySortBy.COMMUNITY_RATING,
                sortOrder = SortOrder.DESCENDING,
                filters = filtered.copy(genres = listOf("Sci-Fi")),
            ),
        )
    }

    @Test
    fun tvLibrarySwitchPreservesSavedSortAndFiltersAndResetsCleanly() {
        val moviesPrefs =
            LibraryViewPreferences(
                sortBy = LibrarySortBy.DATE_ADDED,
                sortOrder = SortOrder.DESCENDING,
                filters =
                    DEFAULT_LIBRARY_FILTERS.copy(
                        watchStatus = WatchStatusFilter.UNWATCHED,
                        favoritesOnly = true,
                    ),
            )
        val showsPrefs =
            LibraryViewPreferences(
                sortBy = LibrarySortBy.COMMUNITY_RATING,
                sortOrder = SortOrder.DESCENDING,
                filters =
                    DEFAULT_LIBRARY_FILTERS.copy(
                        genres = listOf("Drama"),
                    ),
            )
        val baseReady = sampleLibraryReadyState()
        var readyState by mutableStateOf(
            baseReady.copy(
                library =
                    baseReady.library!!.copy(
                        sortBy = moviesPrefs.sortBy,
                        sortOrder = moviesPrefs.sortOrder,
                        filters = moviesPrefs.filters,
                    ),
                libraryPrefsById =
                    mapOf(
                        "lib-movies" to moviesPrefs,
                        "lib-shows" to showsPrefs,
                    ),
            ),
        )

        val titleAscLabel =
            composeRule.activity.getString(
                R.string.library_sort_button_asc,
                composeRule.activity.getString(R.string.library_sort_title),
            )
        val dateAddedDescLabel =
            composeRule.activity.getString(
                R.string.library_sort_button_desc,
                composeRule.activity.getString(R.string.library_sort_date_added),
            )
        val ratingDescLabel =
            composeRule.activity.getString(
                R.string.library_sort_button_desc,
                composeRule.activity.getString(R.string.library_sort_community_rating),
            )
        val filterTwoLabel = composeRule.activity.getString(R.string.library_filter_button_count, 2)
        val filterOneLabel = composeRule.activity.getString(R.string.library_filter_button_count, 1)
        val filterDefaultLabel = composeRule.activity.getString(R.string.library_filter_button)
        val clearAllLabel = composeRule.activity.getString(R.string.library_filter_clear_all)

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(readyState),
                    dispatch = { event ->
                        when (event) {
                            is AppEvent.SelectNav -> {
                                when (val nav = event.nav) {
                                    NavDestination.Home -> {
                                        readyState = readyState.copy(backStack = listOf(AppDestination.Home))
                                    }

                                    NavDestination.Favorites -> {
                                        readyState = readyState.copy(backStack = listOf(AppDestination.Favorites))
                                    }

                                    NavDestination.Settings -> {
                                        readyState = readyState.copy(backStack = listOf(AppDestination.Settings))
                                    }

                                    is NavDestination.Library -> {
                                        readyState = readyState.openLibrary(nav.libraryId, nav.name)
                                    }
                                }
                            }

                            AppEvent.LibraryResetFilters -> {
                                val lib = readyState.library
                                if (lib != null) {
                                    val nextPrefs = lib.viewPreferences.copy(filters = DEFAULT_LIBRARY_FILTERS)
                                    readyState =
                                        readyState
                                            .withLibraryPreferences(lib.libraryId, nextPrefs)
                                            .copy(library = lib.copy(filters = DEFAULT_LIBRARY_FILTERS))
                                }
                            }

                            else -> Unit
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(dateAddedDescLabel).assertIsDisplayed()
        composeRule.onNodeWithText(filterTwoLabel).assertIsDisplayed()
        composeRule.onNodeWithText(titleAscLabel).assertDoesNotExist()

        composeRule.onNodeWithContentDescription("Movie 1").requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(ratingDescLabel).assertIsDisplayed()
        composeRule.onNodeWithText(filterOneLabel).assertIsDisplayed()
        composeRule.onNodeWithText(titleAscLabel).assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(dateAddedDescLabel).assertIsDisplayed()
        composeRule.onNodeWithText(filterTwoLabel).assertIsDisplayed()
        composeRule.onNodeWithText(titleAscLabel).assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(clearAllLabel).requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(clearAllLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(dateAddedDescLabel).assertIsDisplayed()
        composeRule.onNodeWithText(filterDefaultLabel).assertIsDisplayed()

        composeRule.runOnIdle {
            readyState = readyState.openLibrary("lib-shows", "Shows")
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(ratingDescLabel).assertIsDisplayed()
        composeRule.onNodeWithText(filterOneLabel).assertIsDisplayed()

        composeRule.runOnIdle {
            readyState = readyState.openLibrary("lib-movies", "Movies")
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(dateAddedDescLabel).assertIsDisplayed()
        composeRule.onNodeWithText(filterDefaultLabel).assertIsDisplayed()
    }

    @Test
    fun trickplayScrubPreviewBoundsPortraitHeightAndDegradesToPillOnTileFailure() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val pending = HashMap<String, CompletableDeferred<ImageBitmap?>>()
        val cache =
            TrickplayTileCache(
                scope = scope,
                loadTile = { url ->
                    CompletableDeferred<ImageBitmap?>().also { pending[url] = it }.await()
                },
            )
        val timeline =
            PlayerTimelineHolder(initialPositionMs = 50_000L, initialDurationMs = 100_000L).apply {
                scrubPreviewMs = 0L
                scrubDeltaMs = 10_000L
                scrubDirection = 1
            }
        val portraitTrack =
            TrickplayTrack(
                width = 180u,
                height = 320u,
                tileWidth = 2u,
                tileHeight = 2u,
                thumbnailCount = 8u,
                intervalMs = 10_000u,
                tileCount = 2u,
                tileUrlPrefix = "https://jf.local/Videos/mov-1/Trickplay/180/",
                tileUrlSuffix = ".jpg",
            )
        val portraitTile0 = "https://jf.local/Videos/mov-1/Trickplay/180/0.jpg"
        val portraitTile1 = "https://jf.local/Videos/mov-1/Trickplay/180/1.jpg"

        try {
            composeRule.setContent {
                ButterfinTheme {
                    TrickplayScrubPreview(
                        timeline = timeline,
                        chapters = emptyList(),
                        track = portraitTrack,
                        tileCache = cache,
                        isTv = true,
                        modifier = Modifier.semantics { contentDescription = "trickplay-preview" },
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.runOnIdle {
                pending.getValue(portraitTile0).complete(
                    Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).asImageBitmap(),
                )
            }
            composeRule.waitForIdle()

            val loadedHeight =
                composeRule
                    .onNodeWithContentDescription("trickplay-preview")
                    .getUnclippedBoundsInRoot()
                    .height
            assertTrue(loadedHeight >= 136.dp)
            assertTrue(loadedHeight <= 190.dp)

            composeRule.runOnIdle { timeline.scrubPreviewMs = 40_000L }
            composeRule.waitForIdle()
            composeRule.runOnIdle {
                pending.getValue(portraitTile1).complete(null)
            }
            composeRule.waitForIdle()

            val fallbackHeight =
                composeRule
                    .onNodeWithContentDescription("trickplay-preview")
                    .getUnclippedBoundsInRoot()
                    .height
            assertTrue(fallbackHeight <= 48.dp)
            composeRule.onNodeWithText("0:40 (+0:10)").assertIsDisplayed()
        } finally {
            cache.clear()
            scope.cancel()
        }
    }

    @Test
    fun tvFavoritesScreenFiltersSectionsPreservesFocusAndReturnsToRail() {
        val events = mutableListOf<AppEvent>()
        var exitCalls = 0
        val favoritesLabel = composeRule.activity.getString(R.string.nav_favorites)
        val allLabel = composeRule.activity.getString(R.string.favorites_tab_all)
        val moviesLabel = composeRule.activity.getString(R.string.favorites_tab_movies)
        val showsLabel = composeRule.activity.getString(R.string.favorites_tab_shows)
        val episodesLabel = composeRule.activity.getString(R.string.favorites_tab_episodes)
        val unwatchedLabel = composeRule.activity.getString(R.string.favorites_filter_unwatched)
        val loadingLabel = composeRule.activity.getString(R.string.favorites_loading)
        val emptyUnwatchedLabel = composeRule.activity.getString(R.string.favorites_empty_unwatched)
        val showAllLabel = composeRule.activity.getString(R.string.favorites_show_all)
        val removeFavoriteLabel = composeRule.activity.getString(R.string.action_remove_favorite)

        val movie =
            MediaCard(
                id = "fav-mov-1",
                title = "Arrival",
                subtitle = null,
                metadata = ItemMetadata(year = 2016u, runtimeMinutes = 116u, communityRating = null, officialRating = null),
                overview = null,
                badge = null,
                kind = MediaKind.MOVIE,
                aspect = CardAspect.POSTER,
                clickAction = CardClickAction.PLAY,
                seriesId = null,
                seriesName = null,
                imageUrl = null,
                backdropUrl = null,
                progressFraction = null,
                canResume = false,
                isPlayed = false,
                isFavorite = true,
            )
        val episode =
            MediaCard(
                id = "fav-ep-1",
                title = "One Way Out",
                subtitle = null,
                metadata = ItemMetadata(year = 2022u, runtimeMinutes = 46u, communityRating = null, officialRating = null),
                overview = null,
                badge = null,
                kind = MediaKind.EPISODE,
                aspect = CardAspect.BACKDROP,
                clickAction = CardClickAction.PLAY,
                seriesId = "ser-1",
                seriesName = "Andor",
                imageUrl = null,
                backdropUrl = null,
                progressFraction = null,
                canResume = false,
                isPlayed = false,
                isFavorite = true,
            )
        val fullFeed =
            FavoritesFeed(
                movies = listOf(movie),
                series = emptyList(),
                episodes = listOf(episode),
            )
        var readyState by mutableStateOf(
            ReadyState(
                session =
                    SessionSummary(
                        accountId = "srv-1:usr-1",
                        serverId = "srv-1",
                        serverUrl = "https://jf.local",
                        localUrl = "https://jf.local",
                        remoteUrl = null,
                        activeEndpointKind = ServerEndpointKind.LOCAL,
                        serverName = "Jellyfin",
                        userId = "usr-1",
                        username = "alice",
                        avatarUrl = null,
                        hasPin = false,
                    ),
                backStack = listOf(AppDestination.Favorites),
                favorites =
                    FavoritesState(
                        feed = fullFeed,
                        hasLoaded = true,
                    ),
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(readyState),
                    dispatch = { event ->
                        events.add(event)
                        when (event) {
                            is AppEvent.FavoritesSelectSection -> {
                                readyState =
                                    readyState.copy(
                                        favorites = readyState.favorites.copy(selectedTab = event.section),
                                    )
                            }

                            is AppEvent.FavoritesSetUnwatchedOnly -> {
                                readyState =
                                    readyState.copy(
                                        favorites =
                                            if (event.unwatchedOnly) {
                                                FavoritesState(
                                                    feed = FavoritesFeed(emptyList(), emptyList(), emptyList()),
                                                    unwatchedOnly = true,
                                                    hasLoaded = true,
                                                )
                                            } else {
                                                FavoritesState(
                                                    feed = FavoritesFeed(emptyList(), emptyList(), emptyList()),
                                                    unwatchedOnly = false,
                                                    isLoading = true,
                                                    hasLoaded = false,
                                                )
                                            },
                                    )
                            }

                            is AppEvent.CardLongPress -> {
                                readyState =
                                    readyState.copy(
                                        contextMenu =
                                            ItemContextMenu(
                                                itemId = event.card.id,
                                                title = event.card.title,
                                                subtitle = event.card.subtitle,
                                                kind = event.card.kind,
                                                seriesId = event.card.seriesId,
                                                seriesName = event.card.seriesName,
                                                imageUrl = event.card.imageUrl,
                                                anchorBounds = event.anchorBounds,
                                                canResume = event.card.canResume,
                                                isPlayed = event.card.isPlayed,
                                                isFavorite = event.card.isFavorite,
                                                showGoToSeries =
                                                    event.card.kind == MediaKind.EPISODE &&
                                                        event.card.seriesId != null,
                                            ),
                                    )
                            }

                            AppEvent.DismissContextMenu -> {
                                readyState = readyState.copy(contextMenu = null)
                            }

                            is AppEvent.ToggleFavorite -> {
                                readyState =
                                    readyState
                                        .copy(contextMenu = null)
                                        .withItemFavorite(event.itemId, event.favorite)
                            }

                            is AppEvent.TogglePlayed -> {
                                readyState =
                                    readyState
                                        .copy(contextMenu = null)
                                        .withItemPlayed(event.itemId, event.played)
                            }

                            else -> Unit
                        }
                    },
                    onExitApp = { exitCalls += 1 },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onAllNodesWithText(allLabel).filterToOne(isFocusable()).assertIsSelected()
        composeRule.onAllNodesWithText(moviesLabel).filterToOne(isFocusable()).assertIsDisplayed()
        composeRule.onAllNodesWithText(episodesLabel).filterToOne(isFocusable()).assertIsDisplayed()
        composeRule.onNodeWithText(showsLabel).assertDoesNotExist()

        composeRule.onNodeWithContentDescription("Arrival").requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Arrival").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(favoritesLabel).filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Arrival").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(favoritesLabel).filterToOne(isFocusable()).assertIsFocused()
        assertEquals(0, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(1, exitCalls)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Arrival").assertIsFocused()

        composeRule.onAllNodesWithText(allLabel).filterToOne(isFocusable()).requestFocus()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(allLabel).filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(favoritesLabel).filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(allLabel).filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(episodesLabel).filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertTrue(events.contains(AppEvent.FavoritesSelectSection(FavoritesSection.Episodes)))
        composeRule
            .onAllNodesWithText(episodesLabel)
            .filterToOne(isFocusable())
            .assertIsSelected()
            .assertIsFocused()
        composeRule.onNodeWithContentDescription("One Way Out").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Arrival").assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("One Way Out").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(favoritesLabel).filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("One Way Out").assertIsFocused()

        composeRule.onAllNodesWithText(unwatchedLabel).filterToOne(isFocusable()).requestFocus()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(unwatchedLabel).filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertTrue(events.contains(AppEvent.FavoritesSetUnwatchedOnly(true)))
        composeRule.onNodeWithText(emptyUnwatchedLabel).assertIsDisplayed()
        composeRule.onNodeWithText(showAllLabel).assertIsDisplayed()
        composeRule
            .onAllNodesWithText(unwatchedLabel)
            .filterToOne(isFocusable())
            .assertIsSelected()
            .assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(showAllLabel).filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertTrue(events.contains(AppEvent.FavoritesSetUnwatchedOnly(false)))
        composeRule.onNodeWithText(loadingLabel).assertIsDisplayed()
        composeRule.onAllNodesWithText(allLabel).filterToOne(isFocusable()).assertIsFocused()

        composeRule.runOnIdle {
            readyState = readyState.copy(favorites = readyState.favorites.withFeed(fullFeed))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Arrival").assertIsDisplayed()
        composeRule.onAllNodesWithText(allLabel).filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Arrival").assertIsFocused()

        composeRule
            .onNodeWithContentDescription("Arrival")
            .performSemanticsAction(SemanticsActions.OnLongClick)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(removeFavoriteLabel).filterToOne(isFocusable()).requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertTrue(events.contains(AppEvent.ToggleFavorite("fav-mov-1", false)))
        composeRule.onNodeWithContentDescription("Arrival").assertDoesNotExist()
        composeRule.onNodeWithText(moviesLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription("One Way Out").assertIsDisplayed()
    }

    @OptIn(UnstableApi::class)
    @Test
    fun playerErrorOverlayFocusesRetryDispatchesReloadAndNavigatesBetweenInfoAndTimeline() {
        val events = mutableListOf<AppEvent>()
        val retryLabel = composeRule.activity.getString(R.string.action_retry)
        val backLabel = composeRule.activity.getString(R.string.action_back)
        val infoLabel = composeRule.activity.getString(R.string.player_stats_toggle)
        val timelineLabel = composeRule.activity.getString(R.string.player_timeline)
        var isReloading by mutableStateOf(false)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val plan = samplePlaybackPlan()
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = isReloading,
                        dispatch = { events.add(it) },
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = isReloading,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()
        prepareReadyPlayingMedia(controllerRef, durationMs = 3_600_000L, positionMs = 30_000L)
        events.clear()

        composeRule.onNodeWithContentDescription(backLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(infoLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(infoLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()

        composeRule.runOnIdle {
            controllerRef.handlePlayerError(
                PlaybackException(
                    "Stream interrupted",
                    null,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                ),
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(backLabel).assertDoesNotExist()
        composeRule.onNodeWithText("Stream interrupted").assertIsDisplayed()
        composeRule.onNodeWithText(retryLabel).assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(infoLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(infoLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(retryLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(timelineLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(retryLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(1, events.count { it is AppEvent.ReloadPlayback })

        composeRule.runOnIdle { isReloading = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(retryLabel).assertDoesNotExist()
    }

    @Test
    fun tvSettingsShowsDiagnosticsSectionWhenCrashLogPresentAndClearsOnClick() {
        val events = mutableListOf<AppEvent>()
        val aboutCategory = composeRule.activity.getString(R.string.settings_about_section)
        val diagnosticsTitle = composeRule.activity.getString(R.string.settings_diagnostics_section)
        val clearLabel = composeRule.activity.getString(R.string.settings_clear_crash_log)
        var crashLog by mutableStateOf<String?>(
            "Time: 2026-12-06T19:45:00Z\nIllegalStateException: synthetic crash",
        )
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = session,
                        settings = DEFAULT_APP_SETTINGS,
                        bitrateOptions = listOf(BitrateOption(null)),
                        seekIntervalOptions = listOf(10u),
                        dispatch = { event ->
                            events.add(event)
                            if (event == AppEvent.ClearCrashLog) {
                                crashLog = null
                            }
                        },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                        lastCrashLog = crashLog,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        repeat(6) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(aboutCategory).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(diagnosticsTitle).assertIsDisplayed()
        composeRule.onNodeWithText(clearLabel).assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(aboutCategory).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Rail").assertIsFocused()

        composeRule.onNodeWithText(clearLabel).requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertTrue(events.contains(AppEvent.ClearCrashLog))
        composeRule.onNodeWithText(diagnosticsTitle).assertDoesNotExist()
    }

    private fun sendKey(keyCode: Int) {
        composeRule.runOnUiThread {
            val activity = composeRule.activity
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }

    private fun sendKeyDown(
        keyCode: Int,
        repeatCount: Int = 0,
    ) {
        composeRule.runOnUiThread {
            composeRule.activity.dispatchKeyEvent(
                KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, repeatCount),
            )
        }
    }

    private fun sendKeyUp(keyCode: Int) {
        composeRule.runOnUiThread {
            composeRule.activity.dispatchKeyEvent(
                KeyEvent(0L, 0L, KeyEvent.ACTION_UP, keyCode, 0),
            )
        }
    }

    @OptIn(UnstableApi::class)
    private fun prepareReadyPlayingMedia(
        controller: PlayerController,
        durationMs: Long,
        positionMs: Long,
    ) {
        composeRule.runOnIdle {
            controller.player.setMediaSource(SilenceMediaSource(durationMs * 1_000L), positionMs)
            controller.player.playWhenReady = true
            controller.player.prepare()
        }
        waitUntilPlaying(controller)
    }

    private fun waitUntilPlaying(controller: PlayerController) {
        val deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos()
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            var playing = false
            composeRule.runOnUiThread {
                playing = controller.player.isPlaying && controller.hudState.isPlaying
            }
            if (playing) {
                composeRule.waitForIdle()
                return
            }
            Thread.sleep(5L)
        }
        composeRule.runOnUiThread {
            assertTrue(controller.player.isPlaying)
            assertTrue(controller.hudState.isPlaying)
        }
    }

    @Test
    fun tvSettingsScreenAudioAndSubtitlesOpensPickerRestoresFocusAndDispatchesUpdates() {
        val events = mutableListOf<AppEvent>()
        val availableLanguages =
            listOf(
                LanguageOption(code = "eng", displayName = "English"),
                LanguageOption(code = "ger", displayName = "German"),
                LanguageOption(code = "jpn", displayName = "Japanese"),
            )
        assertEquals(
            "Original / Default",
            resolveLanguageDisplayName(null, availableLanguages, "Original / Default"),
        )
        assertEquals(
            "German",
            resolveLanguageDisplayName("GER", availableLanguages, "Original / Default"),
        )
        assertEquals(
            "FRA",
            resolveLanguageDisplayName("fra", availableLanguages, "Original / Default"),
        )

        var languageSettings by mutableStateOf(
            LanguageSettingsState(
                preferences =
                    LanguagePreferences(
                        audioLanguage = null,
                        subtitleLanguage = "ger",
                        subtitleMode = SubtitleMode.DEFAULT,
                        rememberAudioSelections = true,
                        rememberSubtitleSelections = true,
                    ),
                availableLanguages = availableLanguages,
            ),
        )
        val audioCategory = composeRule.activity.getString(R.string.settings_audio_subtitles_section)
        val audioPrefLabel = composeRule.activity.getString(R.string.settings_preferred_audio_language_label)
        val originalDefaultLabel = composeRule.activity.getString(R.string.settings_language_original_default)
        val subtitleModeRowLabel = composeRule.activity.getString(R.string.settings_subtitle_mode_label)
        val smartModeLabel = composeRule.activity.getString(R.string.settings_subtitle_mode_smart)
        val smartModeDesc = composeRule.activity.getString(R.string.settings_subtitle_mode_desc_smart)
        val defaultModeDesc = composeRule.activity.getString(R.string.settings_subtitle_mode_desc_default)
        val rememberAudioLabel = composeRule.activity.getString(R.string.settings_remember_audio_track)
        val rememberSubtitleLabel = composeRule.activity.getString(R.string.settings_remember_subtitle_track)
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = session,
                        settings = DEFAULT_APP_SETTINGS,
                        bitrateOptions = listOf(BitrateOption(null)),
                        seekIntervalOptions = listOf(10u),
                        dispatch = { event ->
                            events.add(event)
                            if (event is AppEvent.UpdateLanguagePreferences) {
                                languageSettings = languageSettings.copy(preferences = event.preferences)
                            }
                        },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                        languageSettings = languageSettings,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(audioCategory).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()

        val audioButton = composeRule.onNodeWithText(audioPrefLabel).assertIsDisplayed()
        audioButton.assertIsFocused()
        composeRule.onNodeWithText(defaultModeDesc).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(audioCategory).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Rail").assertIsFocused()

        audioButton.requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        val inLangOverlay = hasAnyAncestor(hasTestTag(LANGUAGE_PICKER_OVERLAY_TEST_TAG))
        composeRule.onNodeWithTag(LANGUAGE_PICKER_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule
            .onNode(hasText(originalDefaultLabel) and inLangOverlay)
            .assertIsDisplayed()
            .assertIsFocused()
            .assertIsSelected()
        composeRule.onNode(hasText("Japanese") and inLangOverlay).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(LANGUAGE_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        audioButton.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNode(hasText("English") and inLangOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(LANGUAGE_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        audioButton.assertIsFocused()
        assertEquals("eng", languageSettings.preferences?.audioLanguage)

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        val subtitleModeRow = composeRule.onNodeWithText(subtitleModeRowLabel)
        subtitleModeRow.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        val inOptionOverlay = hasAnyAncestor(hasTestTag(OPTION_PICKER_OVERLAY_TEST_TAG))
        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNode(hasText(smartModeDesc) and inOptionOverlay).assertIsDisplayed()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(smartModeLabel) and inOptionOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        subtitleModeRow.assertIsFocused()
        composeRule.onNodeWithText(smartModeDesc).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        val rememberAudioRow = composeRule.onNodeWithText(rememberAudioLabel)
        rememberAudioRow.assertIsFocused().assertIsOn()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        rememberAudioRow.assertIsOff()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        val rememberSubtitleRow = composeRule.onNodeWithText(rememberSubtitleLabel)
        rememberSubtitleRow.assertIsFocused().assertIsOn()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        rememberSubtitleRow.assertIsOff()

        assertEquals(
            listOf(
                AppEvent.UpdateLanguagePreferences(
                    LanguagePreferences(
                        audioLanguage = "eng",
                        subtitleLanguage = "ger",
                        subtitleMode = SubtitleMode.DEFAULT,
                        rememberAudioSelections = true,
                        rememberSubtitleSelections = true,
                    ),
                ),
                AppEvent.UpdateLanguagePreferences(
                    LanguagePreferences(
                        audioLanguage = "eng",
                        subtitleLanguage = "ger",
                        subtitleMode = SubtitleMode.SMART,
                        rememberAudioSelections = true,
                        rememberSubtitleSelections = true,
                    ),
                ),
                AppEvent.UpdateLanguagePreferences(
                    LanguagePreferences(
                        audioLanguage = "eng",
                        subtitleLanguage = "ger",
                        subtitleMode = SubtitleMode.SMART,
                        rememberAudioSelections = false,
                        rememberSubtitleSelections = true,
                    ),
                ),
                AppEvent.UpdateLanguagePreferences(
                    LanguagePreferences(
                        audioLanguage = "eng",
                        subtitleLanguage = "ger",
                        subtitleMode = SubtitleMode.SMART,
                        rememberAudioSelections = false,
                        rememberSubtitleSelections = false,
                    ),
                ),
            ),
            events,
        )
    }

    @Test
    fun tvLanguagePickerDispatchesRetryWhenEmptyAndKeepsFocusWhenLanguagesLoadAsync() {
        val events = mutableListOf<AppEvent>()
        val loadedLanguages =
            listOf(
                LanguageOption(code = "eng", displayName = "English"),
                LanguageOption(code = "ger", displayName = "German"),
                LanguageOption(code = "jpn", displayName = "Japanese"),
            )
        var languageSettings by mutableStateOf(
            LanguageSettingsState(
                preferences =
                    LanguagePreferences(
                        audioLanguage = "ger",
                        subtitleLanguage = null,
                        subtitleMode = SubtitleMode.DEFAULT,
                        rememberAudioSelections = true,
                        rememberSubtitleSelections = true,
                    ),
                availableLanguages = emptyList(),
                isLoading = false,
            ),
        )
        val audioPrefLabel = composeRule.activity.getString(R.string.settings_preferred_audio_language_label)
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                TvSettingsScreen(
                    session = session,
                    settings = DEFAULT_APP_SETTINGS,
                    bitrateOptions = listOf(BitrateOption(null)),
                    seekIntervalOptions = listOf(10u),
                    dispatch = { events.add(it) },
                    railFocus = railFocus,
                    initialFocus = initialFocus,
                    languageSettings = languageSettings,
                )
            }
        }
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()

        val audioButton = composeRule.onNodeWithText(audioPrefLabel).assertIsDisplayed()
        audioButton.assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertEquals(listOf<AppEvent>(AppEvent.LoadLanguageSettings), events)
        val inOverlay = hasAnyAncestor(hasTestTag(LANGUAGE_PICKER_OVERLAY_TEST_TAG))
        composeRule
            .onNode(hasText("GER") and inOverlay)
            .assertIsDisplayed()
            .assertIsFocused()
            .assertIsSelected()

        composeRule.runOnIdle {
            languageSettings = languageSettings.copy(availableLanguages = loadedLanguages)
        }
        composeRule.waitForIdle()

        composeRule
            .onNode(hasText("German") and inOverlay)
            .assertIsDisplayed()
            .assertIsFocused()
            .assertIsSelected()
    }

    @Test
    fun tvBackFromSeriesRestoresPreviousLibraryAndHomeCardWithoutOpeningSidebar() {
        val baseReady = sampleLibraryReadyState()
        val seriesState =
            SeriesState(
                seriesId = "item-3",
                titleHint = "Movie 3",
                overview =
                    SeriesOverview(
                        id = "item-3",
                        title = "Movie 3",
                        metadata = ItemMetadata(year = 2022u, runtimeMinutes = null, communityRating = null, officialRating = null),
                        overview = null,
                        backdropUrl = null,
                        seasons = listOf(SeasonSummary(id = "sea-1", name = "Season 1", indexNumber = 1u, episodeCount = 1u)),
                        selectedSeasonId = "sea-1",
                        focusEpisodeId = "ep-1",
                        episodes =
                            listOf(
                                EpisodeItem(
                                    id = "ep-1",
                                    title = "Pilot",
                                    seasonNumber = 1u,
                                    episodeNumber = 1u,
                                    metadata =
                                        ItemMetadata(
                                            year = 2022u,
                                            runtimeMinutes = 45u,
                                            communityRating = null,
                                            officialRating = null,
                                        ),
                                    overview = null,
                                    imageUrl = null,
                                    progressFraction = null,
                                    resumePositionMs = 0UL,
                                    remainingMinutes = null,
                                    canResume = false,
                                    isPlayed = false,
                                    isFavorite = false,
                                ),
                            ),
                    ),
                isLoading = false,
            )
        var readyState by mutableStateOf(baseReady)

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(readyState),
                    dispatch = { event ->
                        when (event) {
                            is AppEvent.CardClick -> {
                                readyState =
                                    readyState.copy(
                                        backStack = readyState.backStack + AppDestination.Series(event.card.id, event.card.title),
                                        seriesById = mapOf(event.card.id to seriesState),
                                    )
                            }

                            AppEvent.NavigateBack -> {
                                readyState = readyState.copy(backStack = readyState.backStack.dropLast(1))
                            }

                            else -> Unit
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Movie 1").assertIsFocused()
        composeRule.onNodeWithContentDescription("Movies").assertIsNotFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Movie 3").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Pilot").assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Movie 3").assertIsFocused()
        composeRule.onNodeWithContentDescription("Movies").assertIsNotFocused()
    }

    @Test
    fun tvSettingsLibraryScanControlsRespectAdminVisibilityProgressAndRailFocus() {
        val events = mutableListOf<AppEvent>()
        val movies = LibrarySummary(id = "lib-movies", name = "Movies", kind = LibraryKind.MOVIES)
        val shows = LibrarySummary(id = "lib-shows", name = "Shows", kind = LibraryKind.TV_SHOWS)
        var libraryScan by mutableStateOf(LibraryScanState(canScan = false))
        var libraries by mutableStateOf(listOf(movies, shows))
        val serversCategory = composeRule.activity.getString(R.string.settings_category_servers)
        val serverUrlsLabel = composeRule.activity.getString(R.string.settings_server_urls_label)
        val rescanAllLabel = composeRule.activity.getString(R.string.settings_rescan_all_libraries)
        val rescanALibraryLabel = composeRule.activity.getString(R.string.settings_rescan_a_library)
        val rescanMoviesLabel = composeRule.activity.getString(R.string.settings_rescan_library, "Movies")
        val rescanShowsLabel = composeRule.activity.getString(R.string.settings_rescan_library, "Shows")
        val running42Label = composeRule.activity.getString(R.string.settings_library_scan_progress, 42)
        val runningLabel = composeRule.activity.getString(R.string.settings_library_scan_running)
        val completeLabel = composeRule.activity.getString(R.string.settings_library_scan_complete)
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = session,
                        settings = DEFAULT_APP_SETTINGS,
                        bitrateOptions = listOf(BitrateOption(null)),
                        seekIntervalOptions = listOf(10u),
                        dispatch = { events.add(it) },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                        libraryScan = libraryScan,
                        libraries = libraries,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        repeat(4) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(serversCategory).assertIsFocused()
        composeRule.mainClock.advanceTimeBy(TV_SETTINGS_CATEGORY_DEBOUNCE_MS + 20L)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(serverUrlsLabel).assertIsDisplayed()
        composeRule.onNodeWithText(rescanAllLabel).assertDoesNotExist()
        composeRule.onNodeWithText(rescanALibraryLabel).assertDoesNotExist()

        composeRule.runOnIdle {
            libraryScan = LibraryScanState(canScan = true)
        }
        composeRule.waitForIdle()

        val rescanAllNode = composeRule.onNodeWithText(rescanAllLabel)
        val rescanALibraryNode = composeRule.onNodeWithText(rescanALibraryLabel)
        rescanAllNode.requestFocus()
        composeRule.waitForIdle()
        rescanAllNode.assertIsDisplayed().assertIsFocused()
        rescanALibraryNode.assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(serversCategory).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Rail").assertIsFocused()

        rescanAllNode.requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        rescanALibraryNode.assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        val inOverlay = hasAnyAncestor(hasTestTag(OPTION_PICKER_OVERLAY_TEST_TAG))
        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNode(hasText(rescanMoviesLabel) and inOverlay).assertIsDisplayed().assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(rescanShowsLabel) and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        rescanALibraryNode.assertIsFocused()
        assertEquals(
            listOf(
                AppEvent.TriggerLibraryScan(libraryId = null),
                AppEvent.TriggerLibraryScan(libraryId = "lib-shows"),
            ),
            events,
        )

        events.clear()
        composeRule.runOnIdle {
            libraryScan =
                LibraryScanState(
                    canScan = true,
                    isRunning = true,
                    progressPercent = 42.4f,
                )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(running42Label).assertIsDisplayed()

        rescanAllNode.requestFocus()
        composeRule.waitForIdle()
        rescanAllNode.assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertTrue(events.isEmpty())

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(serversCategory).assertIsFocused()

        rescanALibraryNode.requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        assertTrue(events.isEmpty())

        composeRule.runOnIdle {
            libraryScan =
                LibraryScanState(
                    canScan = true,
                    isRunning = true,
                    progressPercent = null,
                )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(runningLabel).assertIsDisplayed()

        composeRule.runOnIdle {
            libraryScan =
                LibraryScanState(
                    canScan = true,
                    completedRecently = true,
                )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(completeLabel).assertIsDisplayed()

        rescanAllNode.requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.TriggerLibraryScan(libraryId = null)), events)

        composeRule.runOnIdle {
            libraryScan =
                LibraryScanState(
                    canScan = true,
                    error = "Server unreachable",
                )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Server unreachable").assertIsDisplayed()

        composeRule.runOnIdle {
            libraries = listOf(movies)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(rescanAllLabel).assertIsDisplayed()
        composeRule.onNodeWithText(rescanALibraryLabel).assertDoesNotExist()
    }

    @Test
    fun tvSignInStep1DiscoveredServerConnectsToStep2AndBackReturnsToStep1() {
        val events = mutableListOf<AppEvent>()
        val discovered =
            DiscoveredServer(
                id = "srv-1",
                name = "Living Room Jellyfin",
                url = "http://192.168.1.50:8096",
            )
        val connection =
            ServerConnectionInfo(
                info =
                    ServerInfo(
                        id = "srv-1",
                        serverName = "Living Room Jellyfin",
                        version = "10.10.7",
                        productName = "Jellyfin Server",
                        startupWizardCompleted = true,
                    ),
                serverUrl = "http://192.168.1.50:8096",
                quickConnectEnabled = true,
                publicUsers =
                    listOf(
                        PublicUser(id = "usr-1", name = "Alice", avatarUrl = null),
                        PublicUser(id = "usr-2", name = "Bob Smith", avatarUrl = null),
                    ),
            )
        var signInState by mutableStateOf(
            AppUiState.SignIn(
                discoveredServers = listOf(discovered),
            ),
        )
        val step2Header = composeRule.activity.getString(R.string.sign_in_to_server, "Living Room Jellyfin")
        val quickConnectLabel = composeRule.activity.getString(R.string.sign_in_quick_connect)
        val localServersLabel = composeRule.activity.getString(R.string.sign_in_local_servers)

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = signInState,
                    dispatch = { event ->
                        events.add(event)
                        when (event) {
                            is AppEvent.ConnectServer -> {
                                signInState =
                                    signInState.copy(
                                        serverUrl = event.serverUrl,
                                        connection = connection,
                                        authMode = SignInAuthMode.Picker,
                                    )
                            }

                            is AppEvent.SignInSelectUser -> {
                                signInState =
                                    signInState.copy(
                                        authMode =
                                            SignInAuthMode.Password(
                                                username = event.user.name,
                                                selectedUser = event.user,
                                            ),
                                    )
                            }

                            AppEvent.SignInBack -> {
                                signInState =
                                    when (signInState.authMode) {
                                        SignInAuthMode.Picker -> {
                                            signInState.copy(
                                                connection = null,
                                                authMode = SignInAuthMode.Picker,
                                            )
                                        }

                                        is SignInAuthMode.QuickConnect -> {
                                            signInState.copy(
                                                authMode = SignInAuthMode.Picker,
                                            )
                                        }

                                        is SignInAuthMode.Password -> {
                                            if (signInState.hasAccountChoices) {
                                                signInState.copy(authMode = SignInAuthMode.Picker)
                                            } else {
                                                signInState.copy(
                                                    connection = null,
                                                    authMode = SignInAuthMode.Picker,
                                                )
                                            }
                                        }
                                    }
                            }

                            else -> Unit
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(localServersLabel).assertIsDisplayed()
        composeRule.onNodeWithText("Living Room Jellyfin").assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertEquals(listOf<AppEvent>(AppEvent.ConnectServer("http://192.168.1.50:8096")), events)
        composeRule.onNodeWithText(step2Header).assertIsDisplayed()
        composeRule.onNodeWithText(quickConnectLabel).assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText("Alice").assertIsDisplayed()
        composeRule.onNodeWithText("Bob Smith").assertIsDisplayed()
        composeRule.onNodeWithText("BS").assertIsDisplayed()

        composeRule.onNodeWithText("Alice").requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertTrue(events.last() is AppEvent.SignInSelectUser)
        composeRule
            .onNodeWithText(composeRule.activity.getString(R.string.action_back))
            .assertDoesNotExist()
        composeRule
            .onNodeWithText(composeRule.activity.getString(R.string.sign_in_password_label))
            .assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()

        assertEquals(AppEvent.SignInBack, events.last())
        composeRule.onNodeWithText(quickConnectLabel).assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()

        assertEquals(AppEvent.SignInBack, events.last())
        composeRule.onNodeWithText(localServersLabel).assertIsDisplayed()
    }

    @Test
    fun tvSignInQuickConnectDisplaysFormattedCodeAndCancelsOnBack() {
        assertEquals("123 456", formatQuickConnectCode("123456"))
        assertEquals("BS", userMonogram("Bob Smith"))
        assertEquals("?", userMonogram("   "))

        val events = mutableListOf<AppEvent>()
        val connection =
            ServerConnectionInfo(
                info =
                    ServerInfo(
                        id = "srv-1",
                        serverName = "Home Jellyfin",
                        version = "10.10.7",
                        productName = "Jellyfin Server",
                        startupWizardCompleted = true,
                    ),
                serverUrl = "https://jf.local",
                quickConnectEnabled = true,
                publicUsers = emptyList(),
            )
        var signInState by mutableStateOf(
            AppUiState.SignIn(
                serverUrl = "https://jf.local",
                connection = connection,
                authMode = SignInAuthMode.Picker,
            ),
        )
        val quickConnectLabel = composeRule.activity.getString(R.string.sign_in_quick_connect)
        val instructions = composeRule.activity.getString(R.string.sign_in_quick_connect_instructions)
        val waiting = composeRule.activity.getString(R.string.sign_in_quick_connect_waiting)
        val cancelLabel = composeRule.activity.getString(R.string.action_cancel)

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = signInState,
                    dispatch = { event ->
                        events.add(event)
                        when (event) {
                            AppEvent.StartQuickConnect -> {
                                signInState =
                                    signInState.copy(
                                        authMode =
                                            SignInAuthMode.QuickConnect(
                                                session =
                                                    QuickConnectSession(
                                                        secret = "sec-1",
                                                        code = "123456",
                                                    ),
                                            ),
                                    )
                            }

                            AppEvent.SignInBack,
                            AppEvent.CancelQuickConnect,
                            -> {
                                signInState =
                                    signInState.copy(
                                        authMode = SignInAuthMode.Picker,
                                        error = null,
                                    )
                            }

                            else -> Unit
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(quickConnectLabel).assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertEquals(listOf<AppEvent>(AppEvent.StartQuickConnect), events)
        composeRule.onNodeWithText("123 456").assertIsDisplayed()
        composeRule.onNodeWithText(instructions).assertIsDisplayed()
        composeRule.onNodeWithText(waiting).assertIsDisplayed()
        composeRule.onNodeWithText(cancelLabel).assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()

        assertEquals(
            listOf<AppEvent>(AppEvent.StartQuickConnect, AppEvent.SignInBack),
            events,
        )
        composeRule.onNodeWithText("123 456").assertDoesNotExist()
        composeRule.onNodeWithText(quickConnectLabel).assertIsDisplayed().assertIsFocused()
    }

    @Test
    fun tvSignInAndBootingBackInterceptionInvariants() {
        val events = mutableListOf<AppEvent>()
        val connection =
            ServerConnectionInfo(
                info =
                    ServerInfo(
                        id = "srv-1",
                        serverName = "Home Jellyfin",
                        version = "10.10.7",
                        productName = "Jellyfin Server",
                        startupWizardCompleted = true,
                    ),
                serverUrl = "https://jf.local",
                quickConnectEnabled = true,
                publicUsers = emptyList(),
            )
        var uiState by mutableStateOf<AppUiState>(AppUiState.Booting())
        val quickConnectLabel = composeRule.activity.getString(R.string.sign_in_quick_connect)

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = uiState,
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()
        assertFalse(composeRule.activity.onBackPressedDispatcher.hasEnabledCallbacks())

        composeRule.runOnIdle { uiState = AppUiState.SignIn() }
        composeRule.waitForIdle()
        assertFalse(composeRule.activity.onBackPressedDispatcher.hasEnabledCallbacks())

        val step2 =
            AppUiState.SignIn(
                serverUrl = "https://jf.local",
                connection = connection,
                authMode = SignInAuthMode.Picker,
            )
        composeRule.runOnIdle { uiState = step2 }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(quickConnectLabel).assertIsDisplayed().assertIsFocused()
        assertTrue(composeRule.activity.onBackPressedDispatcher.hasEnabledCallbacks())

        composeRule.runOnIdle { uiState = step2.copy(isSubmitting = true) }
        composeRule.waitForIdle()
        assertTrue(composeRule.activity.onBackPressedDispatcher.hasEnabledCallbacks())

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertTrue(events.isEmpty())
    }

    @Test
    fun tvSignInRestoresFocusAfterFailedConnectAndFailedPasswordSubmit() {
        val events = mutableListOf<AppEvent>()
        val alice = PublicUser(id = "usr-1", name = "Alice", avatarUrl = null)
        val connection =
            ServerConnectionInfo(
                info =
                    ServerInfo(
                        id = "srv-1",
                        serverName = "Home Jellyfin",
                        version = "10.10.7",
                        productName = "Jellyfin Server",
                        startupWizardCompleted = true,
                    ),
                serverUrl = "https://jf.local",
                quickConnectEnabled = false,
                publicUsers = listOf(alice),
            )
        var signInState by mutableStateOf(
            AppUiState.SignIn(
                serverUrl = "https://jf.local",
                discoveredServers = emptyList(),
            ),
        )
        val connectLabel = composeRule.activity.getString(R.string.sign_in_connect)
        val passwordLabel = composeRule.activity.getString(R.string.sign_in_password_label)
        val submitLabel = composeRule.activity.getString(R.string.sign_in_submit)

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = signInState,
                    dispatch = { event ->
                        events.add(event)
                        when (event) {
                            is AppEvent.ConnectServer -> {
                                signInState =
                                    signInState.copy(
                                        serverUrl = event.serverUrl,
                                        isConnecting = true,
                                        error = null,
                                    )
                            }

                            is AppEvent.SignIn -> {
                                signInState =
                                    signInState.copy(
                                        username = event.username,
                                        isSubmitting = true,
                                        error = null,
                                    )
                            }

                            else -> Unit
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(connectLabel).assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertTrue(events.last() is AppEvent.ConnectServer)

        composeRule.runOnIdle {
            signInState =
                signInState.copy(
                    isConnecting = false,
                    error = "Connection refused",
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Connection refused").assertIsDisplayed()
        composeRule.onNodeWithText(connectLabel).assertIsDisplayed().assertIsFocused()

        composeRule.runOnIdle {
            signInState =
                signInState.copy(
                    connection = connection,
                    authMode =
                        SignInAuthMode.Password(
                            username = alice.name,
                            selectedUser = alice,
                        ),
                    error = null,
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(submitLabel).requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertTrue(events.last() is AppEvent.SignIn)

        composeRule.runOnIdle {
            signInState =
                signInState.copy(
                    isSubmitting = false,
                    error = "Invalid password",
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Invalid password").assertIsDisplayed()
        composeRule.onNodeWithText(passwordLabel).assertIsDisplayed().assertIsFocused()
    }

    @Test
    fun tvSignInQuickConnectExpiredDisplaysMessageAndFocusesNewCode() {
        val events = mutableListOf<AppEvent>()
        val connection =
            ServerConnectionInfo(
                info =
                    ServerInfo(
                        id = "srv-1",
                        serverName = "Home Jellyfin",
                        version = "10.10.7",
                        productName = "Jellyfin Server",
                        startupWizardCompleted = true,
                    ),
                serverUrl = "https://jf.local",
                quickConnectEnabled = true,
                publicUsers = emptyList(),
            )
        val expiredLabel = composeRule.activity.getString(R.string.sign_in_quick_connect_expired)
        val newCodeLabel = composeRule.activity.getString(R.string.sign_in_quick_connect_new_code)

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state =
                        AppUiState.SignIn(
                            serverUrl = "https://jf.local",
                            connection = connection,
                            authMode =
                                SignInAuthMode.QuickConnect(
                                    session =
                                        QuickConnectSession(
                                            secret = "sec-1",
                                            code = "123456",
                                        ),
                                    isExpired = true,
                                ),
                        ),
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("123 456").assertIsDisplayed()
        composeRule.onNodeWithText(expiredLabel).assertIsDisplayed()
        composeRule.onNodeWithText(newCodeLabel).assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertEquals(listOf<AppEvent>(AppEvent.StartQuickConnect), events)
    }

    @Test
    fun idleTrackerEnforcesTimeoutResetPlaybackSuspensionAndWakeKeyConsumption() {
        var nowMs = 10_000L
        val tracker = IdleTracker(clockMs = { nowMs })
        val timeoutMs = 300_000L

        assertFalse(tracker.isIdle)
        assertEquals(300_000L, tracker.evaluateIdle(timeoutMs))

        nowMs += 200_000L
        assertEquals(100_000L, tracker.evaluateIdle(timeoutMs))
        assertFalse(tracker.isIdle)

        assertFalse(tracker.onKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertFalse(tracker.onKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertEquals(300_000L, tracker.evaluateIdle(timeoutMs))

        nowMs += 300_000L
        assertNull(tracker.evaluateIdle(timeoutMs))
        assertTrue(tracker.isIdle)

        assertTrue(tracker.onKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertFalse(tracker.isIdle)
        assertTrue(
            tracker.onKeyEvent(
                KeyEvent(
                    nowMs,
                    nowMs,
                    KeyEvent.ACTION_DOWN,
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    1,
                ),
            ),
        )
        assertTrue(tracker.onKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)))

        assertFalse(tracker.onKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertFalse(tracker.onKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)))

        nowMs += 300_000L
        tracker.evaluateIdle(timeoutMs)
        assertTrue(tracker.isIdle)
        assertTrue(tracker.onKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertFalse(tracker.isIdle)
        assertFalse(tracker.onKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertFalse(tracker.onKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)))

        nowMs += 300_000L
        tracker.evaluateIdle(timeoutMs)
        assertTrue(tracker.isIdle)
        assertTrue(tracker.onKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        tracker.clearPendingWakeConsumption()
        assertFalse(tracker.onKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)))

        nowMs += 300_000L
        tracker.evaluateIdle(timeoutMs)
        assertTrue(tracker.isIdle)

        val genericWake = MotionEvent.obtain(nowMs, nowMs, MotionEvent.ACTION_SCROLL, 50f, 50f, 0)
        val genericActive = MotionEvent.obtain(nowMs + 100L, nowMs + 100L, MotionEvent.ACTION_SCROLL, 50f, 50f, 0)
        try {
            assertTrue(tracker.onGenericMotionEvent(genericWake))
            assertFalse(tracker.isIdle)
            nowMs += 100_000L
            assertFalse(tracker.onGenericMotionEvent(genericActive))
            assertEquals(300_000L, tracker.evaluateIdle(timeoutMs))
        } finally {
            genericWake.recycle()
            genericActive.recycle()
        }

        nowMs += 300_000L
        tracker.evaluateIdle(timeoutMs)
        assertTrue(tracker.isIdle)

        val touchDown = MotionEvent.obtain(nowMs, nowMs, MotionEvent.ACTION_DOWN, 100f, 100f, 0)
        val touchMove = MotionEvent.obtain(nowMs, nowMs + 10L, MotionEvent.ACTION_MOVE, 110f, 100f, 0)
        val touchUp = MotionEvent.obtain(nowMs, nowMs + 20L, MotionEvent.ACTION_UP, 110f, 100f, 0)
        val nextTouchDown = MotionEvent.obtain(nowMs + 50L, nowMs + 50L, MotionEvent.ACTION_DOWN, 110f, 100f, 0)
        try {
            assertTrue(tracker.onTouchEvent(touchDown))
            assertFalse(tracker.isIdle)
            assertTrue(tracker.onTouchEvent(touchMove))
            assertTrue(tracker.onTouchEvent(touchUp))
            assertFalse(tracker.onTouchEvent(nextTouchDown))
        } finally {
            touchDown.recycle()
            touchMove.recycle()
            touchUp.recycle()
            nextTouchDown.recycle()
        }

        tracker.setPlaybackActive(true)
        nowMs += 600_000L
        assertNull(tracker.evaluateIdle(timeoutMs))
        assertFalse(tracker.isIdle)

        tracker.setPlaybackActive(false)
        assertEquals(300_000L, tracker.evaluateIdle(timeoutMs))
        assertFalse(tracker.isIdle)

        nowMs += 300_000L
        assertNull(tracker.evaluateIdle(timeoutMs))
        assertTrue(tracker.isIdle)
        assertTrue(tracker.onKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        assertFalse(tracker.isIdle)
        assertTrue(
            tracker.onKeyEvent(
                KeyEvent(
                    nowMs,
                    nowMs,
                    KeyEvent.ACTION_DOWN,
                    KeyEvent.KEYCODE_BACK,
                    1,
                ),
            ),
        )
        assertTrue(tracker.onKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)))
        assertFalse(tracker.onKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        assertFalse(tracker.onKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)))
    }

    @Test
    fun tvRootIdleOverlayDismissesOnSignOutAndLifecyclePause() {
        var nowMs = 1_000L
        val tracker = IdleTracker(clockMs = { nowMs })
        val readyState = sampleLibraryReadyState()
        var uiState by mutableStateOf<AppUiState>(AppUiState.Ready(readyState))
        var loadCalls = 0
        val lifecycleOwner =
            object : LifecycleOwner {
                val registry =
                    LifecycleRegistry(this).apply {
                        currentState = Lifecycle.State.RESUMED
                    }
                override val lifecycle: Lifecycle
                    get() = registry
            }

        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                ButterfinTheme {
                    TvRoot(
                        state = uiState,
                        dispatch = {},
                        idleTracker = tracker,
                        loadIdleBackdrops = {
                            loadCalls += 1
                            listOf(
                                IdleBackdropItem(
                                    id = "idle-1",
                                    title = "Arrival",
                                    year = 2016u,
                                    backdropUrl = "http://127.0.0.1:1/arrival.webp",
                                    logoUrl = null,
                                ),
                            )
                        },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle { nowMs += 300_000L }
        composeRule.mainClock.advanceTimeBy(300_000L, ignoreFrameDuration = true)
        composeRule.waitForIdle()
        assertTrue(tracker.isIdle)
        composeRule.onNodeWithTag(IDLE_SCREEN_TEST_TAG).assertIsDisplayed()
        assertEquals(1, loadCalls)

        composeRule.runOnIdle { uiState = AppUiState.SignIn() }
        composeRule.waitForIdle()
        assertFalse(tracker.isIdle)
        composeRule.onNodeWithTag(IDLE_SCREEN_TEST_TAG).assertDoesNotExist()
        composeRule.runOnIdle { nowMs += 300_000L }
        composeRule.mainClock.advanceTimeBy(300_000L, ignoreFrameDuration = true)
        composeRule.waitForIdle()
        assertFalse(tracker.isIdle)
        assertEquals(1, loadCalls)

        composeRule.runOnIdle { uiState = AppUiState.Ready(readyState) }
        composeRule.waitForIdle()
        assertFalse(tracker.isIdle)
        composeRule.runOnIdle { nowMs += 300_000L }
        composeRule.mainClock.advanceTimeBy(300_000L, ignoreFrameDuration = true)
        composeRule.waitForIdle()
        assertTrue(tracker.isIdle)
        composeRule.onNodeWithTag(IDLE_SCREEN_TEST_TAG).assertIsDisplayed()
        assertEquals(2, loadCalls)

        composeRule.runOnIdle { lifecycleOwner.registry.currentState = Lifecycle.State.STARTED }
        composeRule.waitForIdle()
        assertFalse(tracker.isIdle)
        composeRule.onNodeWithTag(IDLE_SCREEN_TEST_TAG).assertDoesNotExist()
        composeRule.runOnIdle { nowMs += 300_000L }
        composeRule.mainClock.advanceTimeBy(300_000L, ignoreFrameDuration = true)
        composeRule.waitForIdle()
        assertFalse(tracker.isIdle)
        assertEquals(2, loadCalls)

        composeRule.runOnIdle { lifecycleOwner.registry.currentState = Lifecycle.State.RESUMED }
        composeRule.waitForIdle()
        assertFalse(tracker.isIdle)
        composeRule.runOnIdle { nowMs += 300_000L }
        composeRule.mainClock.advanceTimeBy(300_000L, ignoreFrameDuration = true)
        composeRule.waitForIdle()
        assertTrue(tracker.isIdle)
        composeRule.onNodeWithTag(IDLE_SCREEN_TEST_TAG).assertIsDisplayed()
        assertEquals(3, loadCalls)
    }

    @Test
    fun tvIdleOverlayBackWakeRestoresRailFocusWithoutExiting() {
        var nowMs = 1_000L
        val tracker = IdleTracker(clockMs = { nowMs })
        var exitCalls = 0

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(sampleLibraryReadyState()),
                    dispatch = {},
                    idleTracker = tracker,
                    loadIdleBackdrops = {
                        listOf(
                            IdleBackdropItem(
                                id = "idle-1",
                                title = "Arrival",
                                year = 2016u,
                                backdropUrl = "http://127.0.0.1:1/arrival.webp",
                                logoUrl = null,
                            ),
                        )
                    },
                    onExitApp = { exitCalls += 1 },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Movie 1").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Movies").filterToOne(isFocusable()).assertIsFocused()
        assertEquals(0, exitCalls)

        composeRule.runOnIdle { nowMs += 300_000L }
        composeRule.mainClock.advanceTimeBy(300_000L, ignoreFrameDuration = true)
        composeRule.waitForIdle()
        assertTrue(tracker.isIdle)
        composeRule.onNodeWithTag(IDLE_SCREEN_TEST_TAG).assertIsDisplayed()

        fun dispatchThroughIdleTracker(event: KeyEvent): Boolean {
            var consumedByIdle = false
            composeRule.runOnUiThread {
                consumedByIdle = tracker.onKeyEvent(event)
                if (!consumedByIdle) {
                    composeRule.activity.dispatchKeyEvent(event)
                }
            }
            return consumedByIdle
        }

        assertTrue(dispatchThroughIdleTracker(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        assertFalse(tracker.isIdle)
        assertTrue(dispatchThroughIdleTracker(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(IDLE_SCREEN_TEST_TAG).assertDoesNotExist()
        assertEquals(0, exitCalls)
        composeRule.onAllNodesWithText("Movies").filterToOne(isFocusable()).assertIsFocused()

        assertFalse(dispatchThroughIdleTracker(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        assertFalse(dispatchThroughIdleTracker(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)))
        composeRule.waitForIdle()
        assertEquals(1, exitCalls)
    }

    @Test
    fun tvIdleScreenDisplaysFetchedSlidesRotatesAndFallsBackCleanly() {
        val slides =
            listOf(
                IdleBackdropItem(
                    id = "mov-1",
                    title = "Dune",
                    year = 2021u,
                    backdropUrl = "http://127.0.0.1:1/dune.webp",
                    logoUrl = null,
                ),
                IdleBackdropItem(
                    id = "ser-1",
                    title = "Andor",
                    year = 2022u,
                    backdropUrl = "http://127.0.0.1:1/andor.webp",
                    logoUrl = null,
                ),
            )

        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val immediateImageLoader =
            ImageLoader
                .Builder(composeRule.activity)
                .coroutineContext(kotlinx.coroutines.Dispatchers.Main.immediate)
                .components {
                    add(
                        object : Fetcher.Factory<Uri> {
                            override fun create(
                                data: Uri,
                                options: Options,
                                imageLoader: ImageLoader,
                            ): Fetcher =
                                object : Fetcher {
                                    override suspend fun fetch(): FetchResult =
                                        ImageFetchResult(
                                            image = bitmap.asImage(),
                                            isSampled = false,
                                            dataSource = DataSource.MEMORY,
                                        )
                                }
                        },
                        Uri::class,
                    )
                }.build()

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                ButterfinTheme {
                    TvIdleScreen(
                        homeRails = emptyList(),
                        loadIdleBackdrops = { slides },
                        slideDurationMs = 1_500L,
                        imageLoader = immediateImageLoader,
                    )
                }
            }
            composeRule.mainClock.advanceTimeBy(100L)
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(IDLE_SCREEN_TEST_TAG).assertIsDisplayed()
            composeRule.onNodeWithTag(IDLE_CLOCK_TEST_TAG).assertIsDisplayed()
            composeRule.onNodeWithText("Dune").assertIsDisplayed()
            composeRule.onNodeWithText("2021").assertIsDisplayed()

            composeRule.mainClock.advanceTimeBy(3_000L)
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Andor").assertIsDisplayed()
            composeRule.onNodeWithText("2022").assertIsDisplayed()
        } finally {
            composeRule.mainClock.autoAdvance = true
            immediateImageLoader.shutdown()
        }
    }

    @Test
    fun tvIdleScreenFallsBackToUniqueHomeRailsAndMinimalAmbientMark() {
        val homeRails =
            listOf(
                MediaRail(
                    id = "continue",
                    kind = RailKind.ContinueWatching,
                    items =
                        listOf(
                            sampleSearchCard("m-1", "Arrival").copy(backdropUrl = "http://127.0.0.1:1/arrival.webp"),
                            sampleSearchCard("m-no-bd", "Missing").copy(backdropUrl = null),
                        ),
                ),
                MediaRail(
                    id = "latest",
                    kind = RailKind.Latest(libraryId = "lib-movies", libraryName = "Movies"),
                    items =
                        listOf(
                            sampleSearchCard("m-1", "Arrival").copy(backdropUrl = "http://127.0.0.1:1/arrival.webp"),
                        ),
                ),
            )
        val fallback = fallbackIdleBackdrops(homeRails)
        assertEquals(1, fallback.size)
        assertEquals("m-1", fallback[0].id)

        var useRails by mutableStateOf(true)
        composeRule.setContent {
            ButterfinTheme {
                if (useRails) {
                    TvIdleScreen(
                        homeRails = homeRails,
                        loadIdleBackdrops = { emptyList() },
                    )
                } else {
                    TvIdleScreen(
                        homeRails = emptyList(),
                        loadIdleBackdrops = { emptyList() },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Arrival").assertIsDisplayed()
        composeRule.onNodeWithTag(IDLE_CLOCK_TEST_TAG).assertIsDisplayed()

        composeRule.runOnIdle { useRails = false }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.app_name)).assertIsDisplayed()
        composeRule.onNodeWithTag(IDLE_CLOCK_TEST_TAG).assertIsDisplayed()
    }

    @Test
    fun tvRootIdleOverlayPreservesFocusConsumesWakeKeyAndRespectsOffSetting() {
        var nowMs = 1_000L
        val tracker = IdleTracker(clockMs = { nowMs })
        val events = mutableListOf<AppEvent>()
        var readyState by mutableStateOf(sampleLibraryReadyState())

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(readyState),
                    dispatch = { events.add(it) },
                    idleTracker = tracker,
                    loadIdleBackdrops = {
                        listOf(
                            IdleBackdropItem(
                                id = "idle-1",
                                title = "Blade Runner 2049",
                                year = 2017u,
                                backdropUrl = "http://127.0.0.1:1/br2049.webp",
                                logoUrl = null,
                            ),
                        )
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Movie 1").assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Movie 2").assertIsFocused()

        composeRule.runOnIdle {
            nowMs += 300_000L
        }
        composeRule.mainClock.advanceTimeBy(300_000L, ignoreFrameDuration = true)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(IDLE_SCREEN_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("Blade Runner 2049").assertIsDisplayed()

        composeRule.runOnIdle {
            assertTrue(tracker.onKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
            assertTrue(tracker.onKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)))
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(IDLE_SCREEN_TEST_TAG).assertDoesNotExist()
        assertTrue(events.isEmpty())
        composeRule.onNodeWithContentDescription("Movie 2").assertIsFocused()

        composeRule.runOnIdle {
            readyState =
                readyState.copy(
                    settings = readyState.settings.copy(idleTimeoutMinutes = null),
                )
            nowMs += 600_000L
        }
        composeRule.mainClock.advanceTimeBy(600_000L, ignoreFrameDuration = true)
        composeRule.waitForIdle()
        assertFalse(tracker.isIdle)
        composeRule.onNodeWithTag(IDLE_SCREEN_TEST_TAG).assertDoesNotExist()
    }

    @OptIn(UnstableApi::class)
    @Test
    fun tvIdleTrackerSuspendsDuringActivePlaybackAndActivatesWhenPaused() {
        var nowMs = 5_000L
        val tracker = IdleTracker(clockMs = { nowMs })
        val plan = samplePlaybackPlan()
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = {},
                        onPlaybackActiveChanged = tracker::setPlaybackActive,
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()
        prepareReadyPlayingMedia(controllerRef, durationMs = 7_200_000L, positionMs = 0L)

        composeRule.runOnIdle {
            nowMs += 600_000L
            assertNull(tracker.evaluateIdle(300_000L))
            assertFalse(tracker.isIdle)
            controllerRef.player.pause()
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            assertEquals(300_000L, tracker.evaluateIdle(300_000L))
            assertFalse(tracker.isIdle)
            nowMs += 300_000L
            assertNull(tracker.evaluateIdle(300_000L))
            assertTrue(tracker.isIdle)
        }
    }

    @Test
    fun tvSettingsScreenIdleScreenChipsSelectDispatchAndReturnToRail() {
        val events = mutableListOf<AppEvent>()
        var settings by mutableStateOf(DEFAULT_APP_SETTINGS)
        val appearanceCategory = composeRule.activity.getString(R.string.settings_category_appearance)
        val idleScreenLabel = composeRule.activity.getString(R.string.settings_idle_screen_section)
        val idleOffLabel = composeRule.activity.getString(R.string.settings_idle_screen_off)
        val idle5MinLabel = composeRule.activity.getString(R.string.settings_idle_screen_minutes, 5)
        val idle15MinLabel = composeRule.activity.getString(R.string.settings_idle_screen_minutes, 15)
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = session,
                        settings = settings,
                        bitrateOptions = listOf(BitrateOption(null)),
                        seekIntervalOptions = listOf(10u),
                        idleTimeoutOptions =
                            listOf(
                                IdleTimeoutOption(minutes = null),
                                IdleTimeoutOption(minutes = 2u),
                                IdleTimeoutOption(minutes = 5u),
                                IdleTimeoutOption(minutes = 10u),
                                IdleTimeoutOption(minutes = 15u),
                            ),
                        dispatch = { event ->
                            events.add(event)
                            if (event is AppEvent.SetIdleTimeoutMinutes) {
                                settings = settings.copy(idleTimeoutMinutes = event.minutes)
                            }
                        },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        repeat(2) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(appearanceCategory).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        repeat(2) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }

        val idleRow = composeRule.onNodeWithText(idleScreenLabel)
        idleRow.assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText(idle5MinLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        val inOverlay = hasAnyAncestor(hasTestTag(OPTION_PICKER_OVERLAY_TEST_TAG))
        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNode(hasText(idle5MinLabel) and inOverlay).assertIsFocused().assertIsSelected()

        repeat(2) {
            sendKey(KeyEvent.KEYCODE_DPAD_UP)
            composeRule.waitForIdle()
        }
        composeRule.onNode(hasText(idleOffLabel) and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        idleRow.assertIsFocused()
        composeRule.onNodeWithText(idleOffLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(appearanceCategory).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Rail").assertIsFocused()

        idleRow.requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        repeat(4) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNode(hasText(idle15MinLabel) and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(idle15MinLabel).assertIsDisplayed()

        assertEquals(
            listOf(
                AppEvent.SetIdleTimeoutMinutes(null),
                AppEvent.SetIdleTimeoutMinutes(15u),
            ),
            events,
        )
    }

    @Test
    fun tvDetailScreenSupportsClickableGenresTrailerButtonAndExtrasSimilarRails() {
        val events = mutableListOf<AppEvent>()
        val trailerLabel = composeRule.activity.getString(R.string.action_trailer)
        val extrasHeading = composeRule.activity.getString(R.string.detail_extras)
        val similarHeading = composeRule.activity.getString(R.string.detail_more_like_this)
        val extraCard =
            MediaCard(
                id = "ext-1",
                title = "Behind the Scenes",
                subtitle = null,
                metadata = ItemMetadata(year = null, runtimeMinutes = 14u, communityRating = null, officialRating = null),
                overview = null,
                badge = null,
                kind = MediaKind.OTHER,
                aspect = CardAspect.BACKDROP,
                clickAction = CardClickAction.PLAY,
                seriesId = null,
                seriesName = null,
                imageUrl = null,
                backdropUrl = null,
                progressFraction = null,
                canResume = false,
                isPlayed = false,
                isFavorite = false,
            )
        val similarCard = sampleSearchCard("mov-2", "Interstellar")
        val baseState = sampleDetailState()
        val richState =
            baseState.copy(
                detail =
                    baseState.detail!!.copy(
                        localTrailerId = "trl-1",
                        extras = listOf(extraCard),
                        similar = listOf(similarCard),
                    ),
            )

        composeRule.setContent {
            ButterfinTheme {
                TvDetailScreen(
                    state = richState,
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(trailerLabel).assertIsFocused()
        composeRule.onNodeWithText(trailerLabel).assertIsDisplayed()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.PlayItem("trl-1", false)), events)

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Sci-Fi").assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Drama").assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(AppEvent.OpenGenre("Drama"), events.last())

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Amy Adams").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(extrasHeading).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Behind the Scenes").assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(AppEvent.CardClick(extraCard), events.last())

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(similarHeading).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Interstellar").assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(AppEvent.OpenDetail("mov-2", "Interstellar"), events.last())
    }

    @Test
    fun tvCollectionAndGenreDestinationsSupportBackNavigationAndSidebarCollections() {
        val backLabel = composeRule.activity.getString(R.string.action_back)
        val collectionsLib =
            LibrarySummary(
                id = "lib-collections",
                name = "Collections",
                kind = LibraryKind.COLLECTIONS,
            )
        val boxSetCard =
            MediaCard(
                id = "col-dune",
                title = "Dune Collection",
                subtitle = null,
                metadata = ItemMetadata(year = null, runtimeMinutes = null, communityRating = null, officialRating = null),
                overview = null,
                badge = null,
                kind = MediaKind.COLLECTION,
                aspect = CardAspect.POSTER,
                clickAction = CardClickAction.OPEN_COLLECTION,
                seriesId = null,
                seriesName = null,
                imageUrl = null,
                backdropUrl = null,
                progressFraction = null,
                canResume = false,
                isPlayed = false,
                isFavorite = false,
            )
        val collectionItem = sampleSearchCard("mov-dune-1", "Dune")
        val genreItem = sampleSearchCard("mov-contact", "Contact")
        val detailState = sampleDetailState()
        val initialReady =
            ReadyState(
                session =
                    SessionSummary(
                        accountId = "srv-1:usr-1",
                        serverId = "srv-1",
                        serverUrl = "https://jf.local",
                        localUrl = "https://jf.local",
                        remoteUrl = null,
                        activeEndpointKind = ServerEndpointKind.LOCAL,
                        serverName = "Jellyfin",
                        userId = "usr-1",
                        username = "alice",
                        avatarUrl = null,
                        hasPin = false,
                    ),
                backStack = listOf(AppDestination.Library(collectionsLib.id, collectionsLib.name)),
                home = HomeState(libraries = listOf(collectionsLib)),
                library =
                    LibraryState(
                        libraryId = collectionsLib.id,
                        name = collectionsLib.name,
                        kind = LibraryKind.COLLECTIONS,
                        items = listOf(boxSetCard),
                        totalCount = 1u,
                    ),
                detailById = mapOf(detailState.itemId to detailState),
            )
        var readyState by mutableStateOf(initialReady)

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(readyState),
                    dispatch = { event ->
                        when (event) {
                            is AppEvent.CardClick -> {
                                when (event.card.clickAction) {
                                    CardClickAction.OPEN_COLLECTION -> {
                                        readyState =
                                            readyState.copy(
                                                backStack =
                                                    readyState.backStack +
                                                        AppDestination.Collection(
                                                            collectionId = event.card.id,
                                                            titleHint = event.card.title,
                                                        ),
                                                collectionById =
                                                    mapOf(
                                                        event.card.id to
                                                            CollectionState(
                                                                collectionId = event.card.id,
                                                                titleHint = event.card.title,
                                                                items = listOf(collectionItem),
                                                                isLoading = false,
                                                            ),
                                                    ),
                                            )
                                    }

                                    CardClickAction.PLAY,
                                    CardClickAction.OPEN_SERIES,
                                    -> Unit
                                }
                            }

                            is AppEvent.OpenGenre -> {
                                readyState =
                                    readyState.copy(
                                        backStack = readyState.backStack + AppDestination.Genre(event.genre),
                                        genreByName =
                                            mapOf(
                                                event.genre to
                                                    GenreState(
                                                        genre = event.genre,
                                                        items = listOf(genreItem),
                                                        isLoading = false,
                                                    ),
                                            ),
                                    )
                            }

                            AppEvent.NavigateBack -> {
                                if (readyState.backStack.size > 1) {
                                    readyState = readyState.copy(backStack = readyState.backStack.dropLast(1))
                                }
                            }

                            else -> Unit
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Collections").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Dune Collection").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(backLabel).assertDoesNotExist()
        composeRule.onNodeWithText("Dune Collection").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Dune").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Dune").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Dune Collection").assertIsFocused()

        composeRule.runOnIdle {
            readyState =
                readyState.copy(
                    backStack =
                        listOf(
                            AppDestination.Library(collectionsLib.id, collectionsLib.name),
                            AppDestination.Detail(detailState.itemId, "Arrival"),
                        ),
                )
        }
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Sci-Fi").assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(backLabel).assertDoesNotExist()
        composeRule.onNodeWithText("Sci-Fi").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Contact").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Contact").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival").assertIsDisplayed()
    }

    @Test
    fun tvDetailScreenUpFromExtrasAndSimilarWithoutCastReturnsToPlayAndAllowsLongPress() {
        val events = mutableListOf<AppEvent>()
        val playLabel = composeRule.activity.getString(R.string.action_play)
        val extraCard =
            MediaCard(
                id = "ext-1",
                title = "Behind the Scenes",
                subtitle = null,
                metadata = ItemMetadata(year = null, runtimeMinutes = 14u, communityRating = null, officialRating = null),
                overview = null,
                badge = null,
                kind = MediaKind.OTHER,
                aspect = CardAspect.BACKDROP,
                clickAction = CardClickAction.PLAY,
                seriesId = null,
                seriesName = null,
                imageUrl = null,
                backdropUrl = null,
                progressFraction = null,
                canResume = false,
                isPlayed = false,
                isFavorite = false,
            )
        val similarCard = sampleSearchCard("mov-2", "Interstellar")
        val baseDetail = sampleDetailState().detail!!
        val extrasState =
            DetailState(
                itemId = "mov-extras",
                detail =
                    baseDetail.copy(
                        id = "mov-extras",
                        cast = emptyList(),
                        extras = listOf(extraCard),
                        similar = listOf(similarCard),
                    ),
            )
        val similarOnlyState =
            DetailState(
                itemId = "mov-similar",
                detail =
                    baseDetail.copy(
                        id = "mov-similar",
                        cast = emptyList(),
                        extras = emptyList(),
                        similar = listOf(similarCard),
                    ),
            )
        var state by mutableStateOf(extrasState)

        composeRule.setContent {
            ButterfinTheme {
                TvDetailScreen(
                    state = state,
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(playLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Behind the Scenes").assertIsFocused()

        sendKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 0)
        composeRule.waitForIdle()
        sendKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 1)
        composeRule.waitForIdle()
        sendKeyUp(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(listOf("ext-1"), events.filterIsInstance<AppEvent.CardLongPress>().map { it.card.id })
        assertTrue(events.none { it is AppEvent.CardClick })

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playLabel).assertIsFocused()

        composeRule.runOnIdle { state = similarOnlyState }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Interstellar").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playLabel).assertIsFocused()
    }

    @Test
    fun tvCollectionScreenDpadLongPressKeyRepeatDispatchesCardLongPress() {
        val events = mutableListOf<AppEvent>()
        val item = sampleSearchCard("mov-dune-1", "Dune")

        composeRule.setContent {
            ButterfinTheme {
                TvCollectionScreen(
                    state =
                        CollectionState(
                            collectionId = "col-dune",
                            titleHint = "Dune Collection",
                            items = listOf(item),
                            isLoading = false,
                        ),
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Dune").assertIsFocused()

        sendKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 0)
        composeRule.waitForIdle()
        sendKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 1)
        composeRule.waitForIdle()
        sendKeyUp(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertEquals(listOf("mov-dune-1"), events.filterIsInstance<AppEvent.CardLongPress>().map { it.card.id })
        assertTrue(events.none { it is AppEvent.CardClick })
    }

    @Test
    fun tvCollectionAndGenreEmptyAndErrorFallbackOmitBackButtonAndSupportHardwareBack() {
        val events = mutableListOf<AppEvent>()
        val backLabel = composeRule.activity.getString(R.string.action_back)
        val emptyGenreLabel = composeRule.activity.getString(R.string.genre_empty, "Noir")
        val errorCollection =
            CollectionState(
                collectionId = "col-err",
                titleHint = "Broken Collection",
                isLoading = false,
                error = "Collection failed",
            )
        val emptyGenre =
            GenreState(
                genre = "Noir",
                isLoading = false,
            )
        var ready by mutableStateOf(
            ReadyState(
                session =
                    SessionSummary(
                        accountId = "srv-1:usr-1",
                        serverId = "srv-1",
                        serverUrl = "https://jf.local",
                        localUrl = "https://jf.local",
                        remoteUrl = null,
                        activeEndpointKind = ServerEndpointKind.LOCAL,
                        serverName = "Jellyfin",
                        userId = "usr-1",
                        username = "alice",
                        avatarUrl = null,
                        hasPin = false,
                    ),
                backStack =
                    listOf(
                        AppDestination.Home,
                        AppDestination.Collection(errorCollection.collectionId, errorCollection.titleHint),
                    ),
                collectionById = mapOf(errorCollection.collectionId to errorCollection),
                genreByName = mapOf(emptyGenre.genre to emptyGenre),
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(ready),
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Collection failed").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(backLabel).assertDoesNotExist()
        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.NavigateBack), events)

        composeRule.runOnIdle {
            events.clear()
            ready =
                ready.copy(
                    backStack =
                        listOf(
                            AppDestination.Home,
                            AppDestination.Genre(emptyGenre.genre),
                        ),
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(emptyGenreLabel).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(backLabel).assertDoesNotExist()
        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.NavigateBack), events)
    }

    @Test
    fun readyStateItemMutationsPropagateIntoSimilarExtrasCollectionAndGenre() {
        val similarCard = sampleSearchCard("mov-2", "Interstellar")
        val extraCard = sampleSearchCard("ext-1", "Behind the Scenes")
        val untouchedCard = sampleSearchCard("mov-3", "Tenet")
        val baseDetail =
            sampleDetailState().detail!!.copy(
                similar = listOf(similarCard, untouchedCard),
                extras = listOf(extraCard),
            )
        val ready =
            ReadyState(
                session =
                    SessionSummary(
                        accountId = "srv-1:usr-1",
                        serverId = "srv-1",
                        serverUrl = "https://jf.local",
                        localUrl = "https://jf.local",
                        remoteUrl = null,
                        activeEndpointKind = ServerEndpointKind.LOCAL,
                        serverName = "Jellyfin",
                        userId = "usr-1",
                        username = "alice",
                        avatarUrl = null,
                        hasPin = false,
                    ),
                detailById =
                    mapOf(
                        baseDetail.id to DetailState(itemId = baseDetail.id, detail = baseDetail),
                    ),
                collectionById =
                    mapOf(
                        "col-1" to
                            CollectionState(
                                collectionId = "col-1",
                                titleHint = "Sci-Fi Classics",
                                items = listOf(similarCard, untouchedCard),
                                isLoading = false,
                            ),
                    ),
                genreByName =
                    mapOf(
                        "Sci-Fi" to
                            GenreState(
                                genre = "Sci-Fi",
                                items = listOf(similarCard, extraCard, untouchedCard),
                                isLoading = false,
                            ),
                    ),
            )

        val afterPlayed = ready.withItemPlayed("mov-2", true)
        assertTrue(
            afterPlayed.detailById[baseDetail.id]!!
                .detail!!
                .similar[0]
                .isPlayed,
        )
        assertFalse(
            afterPlayed.detailById[baseDetail.id]!!
                .detail!!
                .similar[1]
                .isPlayed,
        )
        assertTrue(afterPlayed.collectionById["col-1"]!!.items[0].isPlayed)
        assertFalse(afterPlayed.collectionById["col-1"]!!.items[1].isPlayed)
        assertTrue(afterPlayed.genreByName["Sci-Fi"]!!.items[0].isPlayed)
        assertFalse(afterPlayed.genreByName["Sci-Fi"]!!.items[2].isPlayed)

        val afterFavorite = afterPlayed.withItemFavorite("ext-1", true)
        assertTrue(
            afterFavorite.detailById[baseDetail.id]!!
                .detail!!
                .extras[0]
                .isFavorite,
        )
        assertTrue(afterFavorite.genreByName["Sci-Fi"]!!.items[1].isFavorite)
        assertFalse(afterFavorite.genreByName["Sci-Fi"]!!.items[2].isFavorite)

        val afterCleared =
            afterFavorite
                .withItemPlayed("mov-2", false)
                .withItemFavorite("ext-1", false)
        assertFalse(
            afterCleared.detailById[baseDetail.id]!!
                .detail!!
                .similar[0]
                .isPlayed,
        )
        assertFalse(afterCleared.collectionById["col-1"]!!.items[0].isPlayed)
        assertFalse(afterCleared.genreByName["Sci-Fi"]!!.items[0].isPlayed)
        assertFalse(
            afterCleared.detailById[baseDetail.id]!!
                .detail!!
                .extras[0]
                .isFavorite,
        )
        assertFalse(afterCleared.genreByName["Sci-Fi"]!!.items[1].isFavorite)
    }

    @Test
    fun playerOptionsPickerOpensAnchoredUpdatesSpeedAspectBadgeTrapsFocusAndRestoresFocusOnBack() {
        val events = mutableListOf<AppEvent>()
        val subtitlesLabel = composeRule.activity.getString(R.string.player_subtitles)
        val optionsLabel = composeRule.activity.getString(R.string.player_options)
        val speed1xLabel = composeRule.activity.getString(R.string.player_speed_1_0)
        val speed15xLabel = composeRule.activity.getString(R.string.player_speed_1_5)
        val speed05xLabel = composeRule.activity.getString(R.string.player_speed_0_5)
        val aspectFitLabel = composeRule.activity.getString(R.string.player_aspect_fit)
        val aspectCropLabel = composeRule.activity.getString(R.string.player_aspect_crop)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val plan = samplePlaybackPlan()
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = { events.add(it) },
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(PLAYER_OPTIONS_BADGE_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(subtitlesLabel).requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()

        val optionsNode = composeRule.onNodeWithContentDescription(optionsLabel)
        optionsNode.assertIsDisplayed().assertIsFocused()
        val optionsBounds = optionsNode.getUnclippedBoundsInRoot()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        optionsNode.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        val speed1xChip = composeRule.onAllNodesWithText(speed1xLabel).filterToOne(isFocusable())
        speed1xChip.assertIsDisplayed().assertIsSelected().assertIsFocused()
        assertTrue(speed1xChip.getUnclippedBoundsInRoot().bottom <= optionsBounds.top)

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        speed1xChip.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(speed05xLabel).filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(speed15xLabel).filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals(PlaybackSpeed.X1_5, controllerRef.hudState.playbackSpeed)
            assertEquals(1.5f, controllerRef.player.playbackParameters.speed, 0.001f)
        }
        composeRule
            .onNodeWithTag(PLAYER_OPTIONS_BADGE_TEST_TAG)
            .assertIsDisplayed()
            .assertTextEquals(speed15xLabel)

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(aspectFitLabel).filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        val cropChip = composeRule.onAllNodesWithText(aspectCropLabel).filterToOne(isFocusable())
        cropChip.assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        cropChip.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals(VideoAspectMode.Crop, controllerRef.hudState.aspectMode)
        }

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals(VideoAspectMode.Fit, controllerRef.hudState.aspectMode)
        }

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(aspectCropLabel).assertDoesNotExist()
        assertTrue(events.none { it is AppEvent.ClosePlayback })
        optionsNode.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(1, events.count { it is AppEvent.ClosePlayback })
    }

    @OptIn(UnstableApi::class)
    @Test
    fun mobilePlayerTouchLockAndPipModeHideControlsCleanlyWhilePreservingSubtitles() {
        val backLabel = composeRule.activity.getString(R.string.action_back)
        val lockLabel = composeRule.activity.getString(R.string.player_lock_controls)
        val optionsLabel = composeRule.activity.getString(R.string.player_options)
        var inPip by mutableStateOf(false)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val plan = samplePlaybackPlan()
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = {},
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = false,
                    isInPictureInPictureMode = inPip,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            controllerRef.subtitleCues.cues = listOf(Cue.Builder().setText("Safe subtitle line").build())
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Safe subtitle line").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(backLabel).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(optionsLabel).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(lockLabel).assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(backLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(optionsLabel).assertDoesNotExist()
        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("Safe subtitle line").assertIsDisplayed()

        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(backLabel).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(optionsLabel).assertIsDisplayed()

        composeRule.runOnIdle { inPip = true }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(backLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(optionsLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(lockLabel).assertDoesNotExist()
        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithText("Safe subtitle line").assertIsDisplayed()
    }

    @OptIn(UnstableApi::class)
    @Test
    fun mobileTouchLockUnlockHandlesJitterAndBlocksOutsideTouches() {
        val lockLabel = composeRule.activity.getString(R.string.player_lock_controls)
        val optionsLabel = composeRule.activity.getString(R.string.player_options)
        val plan = samplePlaybackPlan().copy(resumePositionMs = 120_000UL)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = {},
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = false,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            controllerRef.player.playWhenReady = false
            controllerRef.player.setMediaSource(SilenceMediaSource(7_200_000L * 1_000L), 120_000L)
            controllerRef.player.prepare()
            shadowOf(Looper.getMainLooper()).idle()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(lockLabel).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(optionsLabel).assertDoesNotExist()
        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).assertIsDisplayed()

        composeRule.onNodeWithTag(MOBILE_TOUCH_LOCK_BLOCKER_TEST_TAG).performTouchInput {
            click(Offset(width * 0.25f, height * 0.4f))
            advanceEventTime(60L)
            click(Offset(width * 0.25f, height * 0.4f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(optionsLabel).assertDoesNotExist()
        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).assertIsDisplayed()
        composeRule.runOnIdle {
            assertEquals(120_000L, controllerRef.player.currentPosition)
        }

        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).performTouchInput {
            down(center)
            moveBy(Offset(4f, -3f))
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(optionsLabel).assertIsDisplayed()
    }

    @OptIn(UnstableApi::class)
    @Test
    fun mobileBrightnessOverrideSurvivesTouchLockAndRestoresOnPipAndDispose() {
        val lockLabel = composeRule.activity.getString(R.string.player_lock_controls)
        var inPip by mutableStateOf(false)
        var showPlayer by mutableStateOf(true)
        lateinit var controllerRef: PlayerController
        val initialBrightness = composeRule.activity.window.attributes.screenBrightness

        composeRule.setContent {
            ButterfinTheme {
                if (showPlayer) {
                    val plan = samplePlaybackPlan()
                    val controller =
                        rememberPlayerController(
                            plan = plan,
                            isReloading = false,
                            dispatch = {},
                        )
                    controllerRef = controller
                    PlayerScreenContent(
                        plan = plan,
                        controller = controller,
                        isReloading = false,
                        reloadError = null,
                        isTv = false,
                        isInPictureInPictureMode = inPip,
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            controllerRef.player.playWhenReady = false
            controllerRef.player.setMediaSource(SilenceMediaSource(7_200_000L * 1_000L), 0L)
            controllerRef.player.prepare()
            shadowOf(Looper.getMainLooper()).idle()
            controllerRef.hideHud()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MOBILE_GESTURE_LAYER_TEST_TAG).performTouchInput {
            down(Offset(width * 0.25f, height * 0.65f))
            moveBy(Offset(0f, -height * 0.30f))
            up()
        }
        composeRule.waitForIdle()

        val overriddenBrightness = composeRule.activity.window.attributes.screenBrightness
        assertTrue(overriddenBrightness > 0f)
        assertTrue(overriddenBrightness != initialBrightness)

        composeRule.runOnIdle { controllerRef.bumpHud() }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(lockLabel).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).assertIsDisplayed()
        assertEquals(overriddenBrightness, composeRule.activity.window.attributes.screenBrightness, 0.001f)

        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).performClick()
        composeRule.waitForIdle()

        composeRule.runOnIdle { inPip = true }
        composeRule.waitForIdle()
        assertEquals(initialBrightness, composeRule.activity.window.attributes.screenBrightness, 0.001f)

        composeRule.runOnIdle { inPip = false }
        composeRule.waitForIdle()
        assertEquals(overriddenBrightness, composeRule.activity.window.attributes.screenBrightness, 0.001f)

        composeRule.runOnIdle { showPlayer = false }
        composeRule.waitForIdle()
        assertEquals(initialBrightness, composeRule.activity.window.attributes.screenBrightness, 0.001f)
    }

    @OptIn(UnstableApi::class)
    @Test
    fun mobileMultiTouchDuringVerticalDragClearsBrightnessPill() {
        val brightnessLabel = composeRule.activity.getString(R.string.player_brightness)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val plan = samplePlaybackPlan()
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = {},
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = false,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            controllerRef.player.playWhenReady = false
            controllerRef.player.setMediaSource(SilenceMediaSource(7_200_000L * 1_000L), 0L)
            controllerRef.player.prepare()
            shadowOf(Looper.getMainLooper()).idle()
            controllerRef.hideHud()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MOBILE_GESTURE_LAYER_TEST_TAG).performTouchInput {
            down(0, Offset(width * 0.25f, height * 0.65f))
            moveBy(0, Offset(0f, -height * 0.25f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(brightnessLabel).assertIsDisplayed()

        composeRule.onNodeWithTag(MOBILE_GESTURE_LAYER_TEST_TAG).performTouchInput {
            down(1, Offset(width * 0.75f, height * 0.50f))
            up(1)
            up(0)
        }
        composeRule.mainClock.advanceTimeBy(1_000L)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(brightnessLabel).assertDoesNotExist()
    }

    @OptIn(UnstableApi::class)
    @Test
    fun mobileDoubleTapSeekStacksConfiguredIntervalsWithoutWakingHud() {
        val optionsLabel = composeRule.activity.getString(R.string.player_options)
        val back15Label = composeRule.activity.getString(R.string.player_seek_back, 15)
        val back30Label = composeRule.activity.getString(R.string.player_seek_back, 30)
        val forward45Label = composeRule.activity.getString(R.string.player_seek_forward, 45)
        val plan = samplePlaybackPlan().copy(resumePositionMs = 120_000UL)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = {},
                        seekBackSeconds = 15,
                        seekForwardSeconds = 45,
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = false,
                    seekBackSeconds = 15,
                    seekForwardSeconds = 45,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            controllerRef.player.playWhenReady = false
            controllerRef.player.setMediaSource(SilenceMediaSource(7_200_000L * 1_000L), 120_000L)
            controllerRef.player.prepare()
            shadowOf(Looper.getMainLooper()).idle()
            controllerRef.hideHud()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MOBILE_GESTURE_LAYER_TEST_TAG).performTouchInput {
            val left = Offset(width * 0.15f, height * 0.5f)
            click(left)
            advanceEventTime(80L)
            click(left)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(back15Label).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(optionsLabel).assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(105_000L, controllerRef.player.currentPosition)
        }

        ShadowSystemClock.advanceBy(Duration.ofMillis(120L))
        composeRule.onNodeWithTag(MOBILE_GESTURE_LAYER_TEST_TAG).performTouchInput {
            click(Offset(width * 0.15f, height * 0.5f))
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(back30Label).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(optionsLabel).assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(90_000L, controllerRef.player.currentPosition)
        }

        ShadowSystemClock.advanceBy(Duration.ofMillis(100L))
        composeRule.onNodeWithTag(MOBILE_GESTURE_LAYER_TEST_TAG).performTouchInput {
            val right = Offset(width * 0.85f, height * 0.5f)
            click(right)
            advanceEventTime(80L)
            click(right)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(forward45Label).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(optionsLabel).assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(135_000L, controllerRef.player.currentPosition)
        }
    }

    @OptIn(UnstableApi::class)
    @Suppress("DEPRECATION")
    @Test
    fun mobilePlayerImmersiveFullscreenHidesSystemBarsRestoresOnPipAndDisposeAndLeavesTvUntouched() {
        val window = composeRule.activity.window
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        val initialBehavior = insetsController.systemBarsBehavior
        var isTv by mutableStateOf(true)
        var inPip by mutableStateOf(false)
        var showPlayer by mutableStateOf(true)
        lateinit var controllerRef: PlayerController
        val lifecycleOwner =
            object : LifecycleOwner {
                val registry =
                    LifecycleRegistry(this).apply {
                        currentState = Lifecycle.State.RESUMED
                    }
                override val lifecycle: Lifecycle
                    get() = registry
            }

        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                ButterfinTheme {
                    if (showPlayer) {
                        val plan = samplePlaybackPlan()
                        val controller =
                            rememberPlayerController(
                                plan = plan,
                                isReloading = false,
                                dispatch = {},
                                isTv = isTv,
                            )
                        controllerRef = controller
                        PlayerScreenContent(
                            plan = plan,
                            controller = controller,
                            isReloading = false,
                            reloadError = null,
                            isTv = isTv,
                            isInPictureInPictureMode = inPip,
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        assertEquals(initialBehavior, insetsController.systemBarsBehavior)

        composeRule.runOnIdle { isTv = false }
        composeRule.waitForIdle()
        assertEquals(
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE,
            insetsController.systemBarsBehavior,
        )

        composeRule.runOnIdle {
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeRule.waitForIdle()
        assertEquals(
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE,
            insetsController.systemBarsBehavior,
        )

        composeRule.runOnIdle {
            controllerRef.beginTouchScrub(180_000L)
            assertNotNull(controllerRef.timeline.scrubPreviewMs)
            inPip = true
        }
        composeRule.waitForIdle()
        assertEquals(initialBehavior, insetsController.systemBarsBehavior)
        composeRule.runOnIdle {
            assertNull(controllerRef.timeline.scrubPreviewMs)
            assertFalse(controllerRef.hudState.showHud)
        }

        composeRule.runOnIdle { inPip = false }
        composeRule.waitForIdle()
        assertEquals(
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE,
            insetsController.systemBarsBehavior,
        )

        composeRule.runOnIdle { showPlayer = false }
        composeRule.waitForIdle()
        assertEquals(initialBehavior, insetsController.systemBarsBehavior)

        val initialCutoutMode = window.attributes.layoutInDisplayCutoutMode
        val alwaysMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        val shortEdgesMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        assertNull(applyFullscreenCutoutModeIfNeeded(window, sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM))
        assertNull(applyFullscreenCutoutModeIfNeeded(window, sdkInt = Build.VERSION_CODES.O_MR1))

        val previousApi34 = applyFullscreenCutoutModeIfNeeded(window, sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        assertNotNull(previousApi34)
        assertEquals(initialCutoutMode, previousApi34)
        assertEquals(alwaysMode, window.attributes.layoutInDisplayCutoutMode)
        restoreDisplayCutoutModeIfNeeded(window, requireNotNull(previousApi34), sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        assertEquals(initialCutoutMode, window.attributes.layoutInDisplayCutoutMode)

        val previousApi30 = applyFullscreenCutoutModeIfNeeded(window, sdkInt = Build.VERSION_CODES.R)
        assertNotNull(previousApi30)
        assertEquals(alwaysMode, window.attributes.layoutInDisplayCutoutMode)
        restoreDisplayCutoutModeIfNeeded(window, requireNotNull(previousApi30), sdkInt = Build.VERSION_CODES.R)
        assertEquals(initialCutoutMode, window.attributes.layoutInDisplayCutoutMode)

        val previousApi29 = applyFullscreenCutoutModeIfNeeded(window, sdkInt = Build.VERSION_CODES.Q)
        assertNotNull(previousApi29)
        assertEquals(shortEdgesMode, window.attributes.layoutInDisplayCutoutMode)
        restoreDisplayCutoutModeIfNeeded(window, requireNotNull(previousApi29), sdkInt = Build.VERSION_CODES.Q)
        assertEquals(initialCutoutMode, window.attributes.layoutInDisplayCutoutMode)
    }

    @OptIn(UnstableApi::class)
    @Test
    fun mobilePlayerCentersTransportAndSingleRowSwitchersInPortraitAndLandscape() {
        val seekBackLabel = composeRule.activity.getString(R.string.player_seek_back, 10)
        val playLabel = composeRule.activity.getString(R.string.action_play)
        val seekForwardLabel = composeRule.activity.getString(R.string.player_seek_forward, 30)
        val chaptersLabel = composeRule.activity.getString(R.string.player_chapters)
        val qualityLabel = composeRule.activity.getString(R.string.player_quality)
        val audioLabel = composeRule.activity.getString(R.string.player_audio)
        val subtitlesLabel = composeRule.activity.getString(R.string.player_subtitles)
        val optionsLabel = composeRule.activity.getString(R.string.player_options)
        val plan =
            samplePlaybackPlan().copy(
                chapters =
                    listOf(
                        PlaybackChapter(
                            index = 0u,
                            name = "Intro",
                            startPositionMs = 0UL,
                            imageUrl = null,
                        ),
                    ),
            )
        var containerWidth by mutableStateOf(360.dp)
        var containerHeight by mutableStateOf(520.dp)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                Box(modifier = Modifier.size(width = containerWidth, height = containerHeight)) {
                    val controller =
                        rememberPlayerController(
                            plan = plan,
                            isReloading = false,
                            dispatch = {},
                            isTv = false,
                        )
                    controllerRef = controller
                    PlayerScreenContent(
                        plan = plan,
                        controller = controller,
                        isReloading = false,
                        reloadError = null,
                        isTv = false,
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            controllerRef.player.playWhenReady = false
            controllerRef.player.setMediaSource(SilenceMediaSource(7_200_000L * 1_000L), 120_000L)
            controllerRef.player.prepare()
        }
        val readyDeadline = System.nanoTime() + Duration.ofSeconds(3).toNanos()
        while (System.nanoTime() < readyDeadline) {
            shadowOf(Looper.getMainLooper()).idle()
            var ready = false
            composeRule.runOnUiThread {
                ready = controllerRef.player.playbackState == Player.STATE_READY && !controllerRef.hudState.isBuffering
            }
            if (ready) break
            Thread.sleep(5L)
        }
        composeRule.waitForIdle()

        fun assertCenteredMobileHud(
            expectedWidthDp: Float,
            expectedHeightDp: Float,
        ) {
            val expectedCenterX = expectedWidthDp / 2f
            val expectedCenterY = expectedHeightDp / 2f
            val seekBack = composeRule.onNodeWithContentDescription(seekBackLabel).assertIsDisplayed().getUnclippedBoundsInRoot()
            val play = composeRule.onNodeWithContentDescription(playLabel).assertIsDisplayed().getUnclippedBoundsInRoot()
            val seekForward = composeRule.onNodeWithContentDescription(seekForwardLabel).assertIsDisplayed().getUnclippedBoundsInRoot()
            val chapters = composeRule.onNodeWithContentDescription(chaptersLabel).assertIsDisplayed().getUnclippedBoundsInRoot()
            val quality = composeRule.onNodeWithContentDescription(qualityLabel).assertIsDisplayed().getUnclippedBoundsInRoot()
            val audio = composeRule.onNodeWithContentDescription(audioLabel).assertIsDisplayed().getUnclippedBoundsInRoot()
            val subtitles = composeRule.onNodeWithContentDescription(subtitlesLabel).assertIsDisplayed().getUnclippedBoundsInRoot()
            val options = composeRule.onNodeWithContentDescription(optionsLabel).assertIsDisplayed().getUnclippedBoundsInRoot()

            val transportCenterX = (seekBack.left.value + seekForward.right.value) / 2f
            val playCenterX = (play.left.value + play.right.value) / 2f
            val playCenterY = (play.top.value + play.bottom.value) / 2f

            assertTrue(abs(transportCenterX - expectedCenterX) <= 1.5f)
            assertTrue(abs(playCenterX - expectedCenterX) <= 1.5f)
            assertTrue(abs(playCenterY - expectedCenterY) <= 1.5f)
            assertTrue(abs(options.right.value - (expectedWidthDp - 16f)) <= 2f)
            assertTrue(chapters.left.value > 16f)

            assertTrue(seekBack.right.value < play.left.value)
            assertTrue(play.right.value < seekForward.left.value)
            assertTrue(chapters.right.value < quality.left.value)
            assertTrue(quality.right.value < audio.left.value)
            assertTrue(audio.right.value < subtitles.left.value)
            assertTrue(subtitles.right.value < options.left.value)

            assertTrue(chapters.top.value >= play.bottom.value + 8f)
            assertTrue(abs(chapters.top.value - options.top.value) <= 1f)
        }

        assertCenteredMobileHud(360f, 520f)

        composeRule.runOnIdle {
            containerWidth = 800.dp
            containerHeight = 360.dp
        }
        composeRule.waitForIdle()

        assertCenteredMobileHud(800f, 360f)
    }

    @OptIn(UnstableApi::class)
    @Test
    fun mobileDoubleTapSeekHonorsUpToDownTimingWideZonesAndSubDoubleSlopDrift() {
        val optionsLabel = composeRule.activity.getString(R.string.player_options)
        val brightnessLabel = composeRule.activity.getString(R.string.player_brightness)
        val back15Label = composeRule.activity.getString(R.string.player_seek_back, 15)
        val back30Label = composeRule.activity.getString(R.string.player_seek_back, 30)
        val forward45Label = composeRule.activity.getString(R.string.player_seek_forward, 45)
        val touchSlop = ViewConfiguration.get(composeRule.activity).scaledTouchSlop.toFloat()
        val plan = samplePlaybackPlan().copy(resumePositionMs = 120_000UL)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = {},
                        seekBackSeconds = 15,
                        seekForwardSeconds = 45,
                        isTv = false,
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = false,
                    seekBackSeconds = 15,
                    seekForwardSeconds = 45,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            controllerRef.player.playWhenReady = false
            controllerRef.player.setMediaSource(SilenceMediaSource(7_200_000L * 1_000L), 120_000L)
            controllerRef.player.prepare()
            shadowOf(Looper.getMainLooper()).idle()
            controllerRef.hideHud()
        }
        composeRule.waitForIdle()

        val gestureLayer = composeRule.onNodeWithTag(MOBILE_GESTURE_LAYER_TEST_TAG)

        gestureLayer.performTouchInput {
            down(Offset(width * 0.35f, height * 0.5f))
        }
        ShadowSystemClock.advanceBy(Duration.ofMillis(140L))
        composeRule.mainClock.advanceTimeBy(140L)
        gestureLayer.performTouchInput {
            up()
        }
        ShadowSystemClock.advanceBy(Duration.ofMillis(210L))
        composeRule.mainClock.advanceTimeBy(210L)
        gestureLayer.performTouchInput {
            down(Offset(width * 0.35f, height * 0.5f))
        }
        ShadowSystemClock.advanceBy(Duration.ofMillis(120L))
        composeRule.mainClock.advanceTimeBy(120L)
        val tap2UpClockMs = composeRule.mainClock.currentTime
        val tap2UpElapsedMs = SystemClock.elapsedRealtime()
        gestureLayer.performTouchInput {
            up()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(back15Label).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(optionsLabel).assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(105_000L, controllerRef.player.currentPosition)
        }

        val remainingStackGapMs = (650L - (composeRule.mainClock.currentTime - tap2UpClockMs)).coerceAtLeast(0L)
        if (remainingStackGapMs > 0L) {
            composeRule.mainClock.advanceTimeBy(remainingStackGapMs)
        }
        val remainingElapsedGapMs = (650L - (SystemClock.elapsedRealtime() - tap2UpElapsedMs)).coerceAtLeast(0L)
        if (remainingElapsedGapMs > 0L) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(remainingElapsedGapMs))
        }
        gestureLayer.performTouchInput {
            down(Offset(width * 0.35f, height * 0.5f))
        }
        ShadowSystemClock.advanceBy(Duration.ofMillis(140L))
        composeRule.mainClock.advanceTimeBy(140L)
        gestureLayer.performTouchInput {
            up()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(back30Label).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(optionsLabel).assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(90_000L, controllerRef.player.currentPosition)
        }

        ShadowSystemClock.advanceBy(Duration.ofMillis(900L))
        composeRule.mainClock.advanceTimeBy(900L)
        composeRule.waitForIdle()

        val directionalDrift = touchSlop * 1.2f
        gestureLayer.performTouchInput {
            click(Offset(width * 0.65f, height * 0.5f))
        }
        ShadowSystemClock.advanceBy(Duration.ofMillis(160L))
        composeRule.mainClock.advanceTimeBy(160L)
        gestureLayer.performTouchInput {
            down(Offset(width * 0.65f, height * 0.5f))
            moveBy(Offset(directionalDrift, 0f))
            up()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(forward45Label).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(optionsLabel).assertDoesNotExist()
        composeRule.runOnIdle {
            assertFalse(controllerRef.isTouchScrubbing)
            assertNull(controllerRef.timeline.scrubPreviewMs)
            assertEquals(135_000L, controllerRef.player.currentPosition)
        }

        ShadowSystemClock.advanceBy(Duration.ofMillis(900L))
        composeRule.mainClock.advanceTimeBy(900L)
        composeRule.waitForIdle()

        gestureLayer.performTouchInput {
            click(Offset(width * 0.25f, height * 0.5f))
        }
        ShadowSystemClock.advanceBy(Duration.ofMillis(160L))
        composeRule.mainClock.advanceTimeBy(160L)
        gestureLayer.performTouchInput {
            down(Offset(width * 0.25f, height * 0.5f))
            moveBy(Offset(0f, -directionalDrift))
            up()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(back15Label).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(optionsLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(brightnessLabel).assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(120_000L, controllerRef.player.currentPosition)
        }

        ShadowSystemClock.advanceBy(Duration.ofMillis(900L))
        composeRule.mainClock.advanceTimeBy(900L)
        composeRule.waitForIdle()

        val diagonalDrift = touchSlop * 0.9f
        gestureLayer.performTouchInput {
            click(Offset(width * 0.65f, height * 0.5f))
        }
        ShadowSystemClock.advanceBy(Duration.ofMillis(160L))
        composeRule.mainClock.advanceTimeBy(160L)
        gestureLayer.performTouchInput {
            down(Offset(width * 0.65f, height * 0.5f))
            moveBy(Offset(diagonalDrift, diagonalDrift))
            up()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(forward45Label).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(optionsLabel).assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(165_000L, controllerRef.player.currentPosition)
        }

        composeRule.mainClock.advanceTimeBy(900L)
        ShadowSystemClock.advanceBy(Duration.ofMillis(900L))
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(optionsLabel).assertDoesNotExist()

        gestureLayer.performTouchInput {
            click(Offset(width * 0.25f, height * 0.5f))
        }
        ShadowSystemClock.advanceBy(Duration.ofMillis(100L))
        composeRule.mainClock.advanceTimeBy(100L)
        composeRule.runOnIdle {
            controllerRef.openPicker(PlayerPicker.Audio)
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            controllerRef.closePicker()
        }
        composeRule.waitForIdle()
        gestureLayer.performTouchInput {
            click(Offset(width * 0.25f, height * 0.5f))
        }
        ShadowSystemClock.advanceBy(Duration.ofMillis(400L))
        composeRule.mainClock.advanceTimeBy(400L)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(optionsLabel).assertIsDisplayed()
        composeRule.runOnIdle {
            assertEquals(165_000L, controllerRef.player.currentPosition)
        }

        gestureLayer.performTouchInput {
            click(Offset(width * 0.80f, height * 0.5f))
        }
        ShadowSystemClock.advanceBy(Duration.ofMillis(160L))
        composeRule.mainClock.advanceTimeBy(160L)
        gestureLayer.performTouchInput {
            click(Offset(width * 0.80f, height * 0.5f))
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(forward45Label).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(optionsLabel).assertIsDisplayed()
        composeRule.runOnIdle {
            assertEquals(210_000L, controllerRef.player.currentPosition)
        }
    }

    @OptIn(UnstableApi::class)
    @Test
    fun mobileHorizontalSwipeSeekPreviewsCommitsCancelsOnMultiTouchAndIgnoresEdgeInsets() {
        val plan = samplePlaybackPlan().copy(resumePositionMs = 120_000UL)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = {},
                        isTv = false,
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = false,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            controllerRef.player.playWhenReady = false
            controllerRef.player.setMediaSource(SilenceMediaSource(7_200_000L * 1_000L), 120_000L)
            controllerRef.player.prepare()
            shadowOf(Looper.getMainLooper()).idle()
            controllerRef.hideHud()
        }
        composeRule.waitForIdle()

        val gestureLayer = composeRule.onNodeWithTag(MOBILE_GESTURE_LAYER_TEST_TAG)

        gestureLayer.performTouchInput {
            down(Offset(16f, height * 0.5f))
            moveBy(Offset(240f, 0f))
            up()
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertFalse(controllerRef.isTouchScrubbing)
            assertNull(controllerRef.timeline.scrubPreviewMs)
            assertEquals(120_000L, controllerRef.player.currentPosition)
        }

        gestureLayer.performTouchInput {
            down(Offset(width - 16f, height * 0.5f))
            moveBy(Offset(-240f, 0f))
            up()
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertFalse(controllerRef.isTouchScrubbing)
            assertNull(controllerRef.timeline.scrubPreviewMs)
            assertEquals(120_000L, controllerRef.player.currentPosition)
        }

        gestureLayer.performTouchInput {
            down(Offset(width * 0.25f, height * 0.5f))
            moveBy(Offset(width * 0.50f, 0f))
        }
        composeRule.waitForIdle()
        val expectedPreviewLabel =
            composeRule.activity.getString(
                R.string.player_scrub_preview,
                formatTimestampMs(165_000L),
                "+",
                formatTimestampMs(45_000L),
            )
        composeRule.onNodeWithText(expectedPreviewLabel).assertIsDisplayed()
        composeRule.runOnIdle {
            assertTrue(controllerRef.isTouchScrubbing)
            assertEquals(165_000L, controllerRef.timeline.scrubPreviewMs)
            assertEquals(45_000L, controllerRef.timeline.scrubDeltaMs)
            assertEquals(1, controllerRef.timeline.scrubDirection)
            assertTrue(controllerRef.hudState.showHud)
        }

        gestureLayer.performTouchInput {
            moveBy(Offset(-width * 0.25f, 0f))
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertTrue(controllerRef.isTouchScrubbing)
            assertEquals(142_500L, controllerRef.timeline.scrubPreviewMs)
            assertEquals(22_500L, controllerRef.timeline.scrubDeltaMs)
            assertEquals(-1, controllerRef.timeline.scrubDirection)
        }

        gestureLayer.performTouchInput {
            up()
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertFalse(controllerRef.isTouchScrubbing)
            assertNull(controllerRef.timeline.scrubPreviewMs)
            assertEquals(142_500L, controllerRef.player.currentPosition)
        }

        composeRule.runOnIdle { controllerRef.hideHud() }
        composeRule.waitForIdle()

        gestureLayer.performTouchInput {
            down(0, Offset(width * 0.60f, height * 0.5f))
            moveBy(0, Offset(-width * 0.30f, 0f))
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertTrue(controllerRef.isTouchScrubbing)
            assertEquals(115_500L, controllerRef.timeline.scrubPreviewMs)
        }

        gestureLayer.performTouchInput {
            down(1, Offset(width * 0.20f, height * 0.5f))
            up(1)
            up(0)
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertFalse(controllerRef.isTouchScrubbing)
            assertNull(controllerRef.timeline.scrubPreviewMs)
            assertEquals(142_500L, controllerRef.player.currentPosition)
        }
    }

    @OptIn(UnstableApi::class)
    @Test
    fun mobileTouchLockPositionsUnlockTopEndAutoHidesRevealsOnTapAndUnlocksOnTapOrBack() {
        val lockLabel = composeRule.activity.getString(R.string.player_lock_controls)
        val optionsLabel = composeRule.activity.getString(R.string.player_options)
        val plan = samplePlaybackPlan().copy(resumePositionMs = 120_000UL)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = {},
                        isTv = false,
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = false,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            controllerRef.player.playWhenReady = false
            controllerRef.player.setMediaSource(SilenceMediaSource(7_200_000L * 1_000L), 120_000L)
            controllerRef.player.prepare()
            shadowOf(Looper.getMainLooper()).idle()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(lockLabel).performClick()
        composeRule.waitForIdle()

        val blockerBounds =
            composeRule.onNodeWithTag(MOBILE_TOUCH_LOCK_BLOCKER_TEST_TAG).assertIsDisplayed().getUnclippedBoundsInRoot()
        val unlockBounds =
            composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).assertIsDisplayed().getUnclippedBoundsInRoot()
        val rootCenterX = (blockerBounds.left.value + blockerBounds.right.value) / 2f
        val rootCenterY = (blockerBounds.top.value + blockerBounds.bottom.value) / 2f
        assertTrue(unlockBounds.left.value > rootCenterX)
        assertTrue(unlockBounds.bottom.value < rootCenterY)

        composeRule.mainClock.advanceTimeBy(TOUCH_LOCK_UNLOCK_AUTO_HIDE_MS + 100L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(MOBILE_TOUCH_LOCK_BLOCKER_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(optionsLabel).assertDoesNotExist()

        composeRule.onNodeWithTag(MOBILE_TOUCH_LOCK_BLOCKER_TEST_TAG).performTouchInput {
            down(Offset(width * 0.25f, height * 0.5f))
            moveBy(Offset(width * 0.40f, 0f))
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(optionsLabel).assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(120_000L, controllerRef.player.currentPosition)
        }

        composeRule.onNodeWithTag(MOBILE_TOUCH_LOCK_BLOCKER_TEST_TAG).performTouchInput {
            click(Offset(width * 0.5f, height * 0.5f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(optionsLabel).assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(120_000L, controllerRef.player.currentPosition)
        }

        composeRule.mainClock.advanceTimeBy(2_000L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).assertIsDisplayed()

        composeRule.onNodeWithTag(MOBILE_TOUCH_LOCK_BLOCKER_TEST_TAG).performTouchInput {
            click(Offset(width * 0.4f, height * 0.5f))
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(2_000L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).assertIsDisplayed()

        composeRule.mainClock.advanceTimeBy(1_200L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_TOUCH_LOCK_BLOCKER_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(optionsLabel).assertIsDisplayed()

        composeRule.onNodeWithContentDescription(lockLabel).performClick()
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(TOUCH_LOCK_UNLOCK_AUTO_HIDE_MS + 100L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).assertDoesNotExist()

        composeRule.onNodeWithTag(MOBILE_TOUCH_LOCK_BLOCKER_TEST_TAG).performTouchInput {
            click(Offset(width * 0.5f, height * 0.5f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).assertIsDisplayed().performTouchInput {
            down(center)
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(TOUCH_LOCK_UNLOCK_AUTO_HIDE_MS + 500L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).assertIsDisplayed().performTouchInput {
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_TOUCH_LOCK_BLOCKER_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(optionsLabel).assertIsDisplayed()
    }

    @OptIn(UnstableApi::class)
    @Test
    fun mobileActivePlaybackHorizontalSwipeSeekAndLongPressSpeedBoostCoexist() {
        val optionsLabel = composeRule.activity.getString(R.string.player_options)
        val plan = samplePlaybackPlan().copy(resumePositionMs = 120_000UL)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = {},
                        isTv = false,
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = false,
                )
            }
        }
        composeRule.waitForIdle()
        prepareReadyPlayingMedia(controllerRef, durationMs = 7_200_000L, positionMs = 120_000L)
        composeRule.runOnIdle { controllerRef.hideHud() }
        composeRule.waitForIdle()

        val gestureLayer = composeRule.onNodeWithTag(MOBILE_GESTURE_LAYER_TEST_TAG)

        gestureLayer.performTouchInput {
            click(Offset(width * 0.25f, height * 0.5f))
        }
        composeRule.mainClock.advanceTimeBy(100L)
        composeRule.runOnIdle {
            controllerRef.openPicker(PlayerPicker.Audio)
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            controllerRef.closePicker()
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(400L)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(optionsLabel).assertIsDisplayed()

        composeRule.runOnIdle { controllerRef.hideHud() }
        composeRule.waitForIdle()

        gestureLayer.performTouchInput {
            down(Offset(width * 0.5f, height * 0.5f))
        }
        composeRule.mainClock.advanceTimeBy(ViewConfiguration.getLongPressTimeout().toLong() + 50L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_SPEED_BOOST_PILL_TEST_TAG).assertIsDisplayed()
        composeRule.runOnIdle {
            assertTrue(controllerRef.isSpeedBoostActive)
            assertEquals(2.0f, controllerRef.player.playbackParameters.speed, 0.001f)
            assertFalse(controllerRef.isTouchScrubbing)
        }

        gestureLayer.performTouchInput {
            moveBy(Offset(width * 0.25f, 0f))
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertTrue(controllerRef.isSpeedBoostActive)
            assertFalse(controllerRef.isTouchScrubbing)
            assertNull(controllerRef.timeline.scrubPreviewMs)
        }

        gestureLayer.performTouchInput {
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_SPEED_BOOST_PILL_TEST_TAG).assertDoesNotExist()
        composeRule.runOnIdle {
            assertFalse(controllerRef.isSpeedBoostActive)
            assertEquals(1.0f, controllerRef.player.playbackParameters.speed, 0.001f)
        }

        var startPos = 0L
        composeRule.runOnIdle {
            controllerRef.hideHud()
            startPos = controllerRef.currentPositionMs()
        }
        composeRule.waitForIdle()

        gestureLayer.performTouchInput {
            down(Offset(width * 0.25f, height * 0.5f))
            moveBy(Offset(width * 0.50f, 0f))
        }
        composeRule.waitForIdle()
        var firstPreviewMs = 0L
        composeRule.runOnIdle {
            assertTrue(controllerRef.isTouchScrubbing)
            assertFalse(controllerRef.player.playWhenReady)
            firstPreviewMs = requireNotNull(controllerRef.timeline.scrubPreviewMs)
            assertTrue(controllerRef.timeline.scrubDeltaMs in 40_000L..50_000L)
            assertEquals(1, controllerRef.timeline.scrubDirection)
        }

        gestureLayer.performTouchInput {
            moveBy(Offset(-width * 0.25f, 0f))
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            val secondPreviewMs = requireNotNull(controllerRef.timeline.scrubPreviewMs)
            assertTrue(secondPreviewMs < firstPreviewMs)
            assertTrue(controllerRef.timeline.scrubDeltaMs in 17_500L..27_500L)
            assertEquals(-1, controllerRef.timeline.scrubDirection)
        }

        gestureLayer.performTouchInput {
            up()
        }
        waitUntilPlaying(controllerRef)
        composeRule.runOnIdle {
            assertFalse(controllerRef.isTouchScrubbing)
            assertNull(controllerRef.timeline.scrubPreviewMs)
            assertTrue(controllerRef.player.playWhenReady)
            assertTrue(controllerRef.player.currentPosition >= startPos + 17_500L)
        }
    }

    @Test
    fun tvSettingsAboutSectionDisplaysDiagnosticsNavigatesToRailAndRestoresFocusFromLicensesOverlay() {
        val aboutCategory = composeRule.activity.getString(R.string.settings_about_section)
        val licensesLabel = composeRule.activity.getString(R.string.settings_about_open_source_licenses)
        val closeLabel = composeRule.activity.getString(R.string.action_close)
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )
        val aboutInfo =
            AppAboutInfo(
                appVersionName = "0.1.0",
                appVersionCode = 1,
                gitSha = "abc1234",
                isDebug = true,
                coreVersion = "0.1.0",
                serverProductName = "Jellyfin Server",
                serverVersion = "10.10.7",
                deviceModel = "NVIDIA SHIELD Android TV",
                androidVersion = "11",
                apiLevel = 30,
                primaryAbi = "arm64-v8a",
                hdrCapabilities =
                    HdrCapabilities(
                        hdr10 = true,
                        hdr10Plus = false,
                        hlg = false,
                        dolbyVision = true,
                    ),
            )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = session,
                        settings = DEFAULT_APP_SETTINGS,
                        bitrateOptions = listOf(BitrateOption(null)),
                        seekIntervalOptions = listOf(10u),
                        dispatch = {},
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                        aboutInfo = aboutInfo,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        repeat(6) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(aboutCategory).assertIsFocused()
        composeRule.mainClock.advanceTimeBy(TV_SETTINGS_CATEGORY_DEBOUNCE_MS + 20L)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("0.1.0 (1) • abc1234 • Debug").assertIsDisplayed()
        composeRule.onNodeWithText("0.1.0").assertIsDisplayed()
        composeRule.onNodeWithText("Jellyfin Server 10.10.7").assertIsDisplayed()
        composeRule.onNodeWithText("NVIDIA SHIELD Android TV").assertIsDisplayed()
        composeRule.onNodeWithText("11 (API 30)").assertIsDisplayed()
        composeRule.onNodeWithText("arm64-v8a").assertIsDisplayed()
        composeRule.onNodeWithText("HDR10, Dolby Vision").assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("GPL-3.0-only").assertIsDisplayed()
        composeRule.onNodeWithText("butterfin.dev").assertIsDisplayed()
        composeRule.onNodeWithText("github.com/vigimite/butterfin").assertIsDisplayed()
        composeRule.onNodeWithText("butterfin.dev/privacy").assertIsDisplayed()
        composeRule.onNodeWithText("butterfin.dev/support").assertIsDisplayed()

        val licensesButton = composeRule.onNodeWithText(licensesLabel)
        licensesButton.assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(aboutCategory).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Rail").assertIsFocused()

        licensesButton.requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        val inOverlay = hasAnyAncestor(hasTestTag(OPEN_SOURCE_LICENSES_OVERLAY_TEST_TAG))
        composeRule.onNodeWithTag(OPEN_SOURCE_LICENSES_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNode(hasText("Rust") and inOverlay).assertIsDisplayed()
        composeRule.onNode(hasText("UniFFI") and inOverlay).assertIsDisplayed()
        composeRule.onNode(hasText("Coil") and inOverlay).assertIsDisplayed()
        val closeButton = composeRule.onNode(hasText(closeLabel) and inOverlay)
        closeButton.assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        closeButton.assertIsFocused()
        composeRule.onNodeWithContentDescription("Rail").assertIsNotFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        closeButton.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNode(hasText("Coil") and inOverlay).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNode(hasText("Coil") and inOverlay).assertIsFocused()
        composeRule.onNodeWithContentDescription("Rail").assertIsNotFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OPEN_SOURCE_LICENSES_OVERLAY_TEST_TAG).assertDoesNotExist()
        licensesButton.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OPEN_SOURCE_LICENSES_OVERLAY_TEST_TAG).assertIsDisplayed()
        closeButton.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OPEN_SOURCE_LICENSES_OVERLAY_TEST_TAG).assertDoesNotExist()
        licensesButton.assertIsFocused()
    }

    @Test
    fun tvOpenSourceLicensesOverlayScrollsOverflowingListBeforeMovingToClose() {
        val closeLabel = composeRule.activity.getString(R.string.action_close)

        composeRule.setContent {
            ButterfinTheme {
                Box(modifier = Modifier.size(width = 960.dp, height = 260.dp)) {
                    TvOpenSourceLicensesOverlay(
                        onDismiss = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val inOverlay = hasAnyAncestor(hasTestTag(OPEN_SOURCE_LICENSES_OVERLAY_TEST_TAG))
        val closeButton = composeRule.onNode(hasText(closeLabel) and inOverlay)
        closeButton.assertIsDisplayed().assertIsFocused()
        composeRule.onNode(hasText("Coil") and inOverlay).assertDoesNotExist()

        composeRule
            .onNode(hasText("Rust") and inOverlay)
            .assertIsDisplayed()
            .requestFocus()
        composeRule.waitForIdle()
        composeRule.onNode(hasText("Rust") and inOverlay).assertIsFocused()

        for (attribution in OPEN_SOURCE_ATTRIBUTIONS.drop(1)) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
            closeButton.assertIsNotFocused()
            composeRule
                .onNode(hasText(attribution.name) and inOverlay)
                .assertIsDisplayed()
                .assertIsFocused()
        }

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        closeButton.assertIsFocused()
    }

    @Test
    fun mobileSettingsAboutCopiesTokenFreeDiagnosticsHandlesMissingBrowserAndOpensLicensesDialog() {
        val aboutCategory = composeRule.activity.getString(R.string.settings_about_section)
        val backLabel = composeRule.activity.getString(R.string.action_back)
        val copyLabel = composeRule.activity.getString(R.string.settings_about_copy_debug_info)
        val copiedLabel = composeRule.activity.getString(R.string.settings_about_copied_debug_info)
        val licensesLabel = composeRule.activity.getString(R.string.settings_about_open_source_licenses)
        val closeLabel = composeRule.activity.getString(R.string.action_close)
        val session =
            SessionSummary(
                accountId = "srv-secret:usr-secret-999",
                serverId = "srv-secret",
                serverUrl = "https://secret.example.test:8096",
                localUrl = null,
                remoteUrl = "https://secret.example.test:8096",
                activeEndpointKind = ServerEndpointKind.REMOTE,
                serverName = "Private Home",
                userId = "usr-secret-999",
                username = "secret-alice",
                avatarUrl = null,
                hasPin = false,
            )
        val aboutInfo =
            AppAboutInfo(
                appVersionName = "0.1.0",
                appVersionCode = 1,
                gitSha = "def5678",
                isDebug = false,
                coreVersion = "0.1.0",
                serverProductName = "Jellyfin Server",
                serverVersion = "10.10.7",
                deviceModel = "Google Pixel 8",
                androidVersion = "15",
                apiLevel = 35,
                primaryAbi = "arm64-v8a",
                hdrCapabilities =
                    HdrCapabilities(
                        hdr10 = true,
                        hdr10Plus = false,
                        hlg = true,
                        dolbyVision = false,
                    ),
            )

        composeRule.setContent {
            ButterfinTheme {
                MobileSettingsScreen(
                    session = session,
                    settings = DEFAULT_APP_SETTINGS,
                    bitrateOptions = listOf(BitrateOption(null)),
                    seekIntervalOptions = listOf(10u),
                    dispatch = {},
                    aboutInfo = aboutInfo,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("About")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("v0.1.0").assertIsDisplayed()
        composeRule.onNodeWithText(aboutCategory).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(copyLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(copiedLabel).assertIsDisplayed()

        val clipboard = composeRule.activity.getSystemService(ClipboardManager::class.java)
        val copiedText =
            clipboard
                ?.primaryClip
                ?.getItemAt(0)
                ?.text
                ?.toString()
                .orEmpty()
        assertTrue(copiedText.contains("0.1.0 (1) • def5678"))
        assertTrue(copiedText.contains("Jellyfin Server 10.10.7"))
        assertTrue(copiedText.contains("Google Pixel 8"))
        assertTrue(copiedText.contains("15 (API 35)"))
        assertTrue(copiedText.contains("arm64-v8a"))
        assertTrue(copiedText.contains("HDR10, HLG"))
        assertFalse(copiedText.contains(session.serverUrl))
        assertFalse(copiedText.contains(session.username))
        assertFalse(copiedText.contains(session.userId))

        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("about-legal-support")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("butterfin.dev").performScrollTo().performClick()
        composeRule.waitForIdle()
        val launched = shadowOf(composeRule.activity).nextStartedActivity
        assertNotNull(launched)
        assertEquals(Intent.ACTION_VIEW, launched.action)
        assertEquals(BUTTERFIN_WEBSITE_URL, launched.dataString)

        val noBrowserContext =
            object : ContextWrapper(composeRule.activity) {
                override fun startActivity(intent: Intent?): Unit = throw ActivityNotFoundException("no browser")
            }
        openExternalUrl(noBrowserContext, BUTTERFIN_WEBSITE_URL)

        composeRule.onNodeWithText(licensesLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Rust").assertIsDisplayed()
        composeRule.onNodeWithText("Media3 / ExoPlayer").assertIsDisplayed()
        composeRule.onNodeWithText(closeLabel).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Media3 / ExoPlayer").assertDoesNotExist()

        composeRule.onNodeWithContentDescription(backLabel).performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("About")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("v0.1.0").assertIsDisplayed()
    }

    @Test
    fun tvSettingsCategorySwitchingUpdatesDetailImmediatelyAndOptionPickerRestoresFocus() {
        val events = mutableListOf<AppEvent>()
        var settings by mutableStateOf(DEFAULT_APP_SETTINGS)
        val playbackCategory = composeRule.activity.getString(R.string.settings_category_playback)
        val audioCategory = composeRule.activity.getString(R.string.settings_audio_subtitles_section)
        val appearanceCategory = composeRule.activity.getString(R.string.settings_category_appearance)
        val accountCategory = composeRule.activity.getString(R.string.settings_category_account)
        val serversCategory = composeRule.activity.getString(R.string.settings_category_servers)
        val aboutCategory = composeRule.activity.getString(R.string.settings_about_section)
        val maxQualityLabel = composeRule.activity.getString(R.string.settings_max_bitrate_section)
        val originalLabel = composeRule.activity.getString(R.string.quality_auto_original)
        val mbps10Label = composeRule.activity.getString(R.string.bitrate_mbps, 10)
        val accentSectionLabel = composeRule.activity.getString(R.string.settings_accent_section)
        val signOutLabel = composeRule.activity.getString(R.string.settings_sign_out)
        val serverUrlsLabel = composeRule.activity.getString(R.string.settings_server_urls_label)
        val applicationGroupLabel = composeRule.activity.getString(R.string.settings_group_application)
        val subtitleAppearanceLabel = composeRule.activity.getString(R.string.settings_subtitles_section)
        val audioLevelingLabel = composeRule.activity.getString(R.string.settings_audio_leveling_label)
        val commercialLabel = composeRule.activity.getString(R.string.settings_segment_commercial)
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )
        val aboutInfo =
            AppAboutInfo(
                appVersionName = "0.1.0",
                appVersionCode = 1,
                gitSha = "abc1234",
                isDebug = false,
                coreVersion = "0.1.0",
                serverProductName = "Jellyfin Server",
                serverVersion = "10.10.7",
                deviceModel = "Chromecast",
                androidVersion = "12",
                apiLevel = 31,
                primaryAbi = "armeabi-v7a",
                hdrCapabilities = HdrCapabilities(false, false, false, false),
            )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row(modifier = Modifier.size(width = 960.dp, height = 380.dp)) {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = session,
                        settings = settings,
                        bitrateOptions = listOf(BitrateOption(null), BitrateOption(10_000_000u)),
                        seekIntervalOptions = listOf(10u, 30u),
                        dispatch = { event ->
                            events.add(event)
                            if (event is AppEvent.SetMaxBitrate) {
                                settings = settings.copy(maxBitrateBps = event.maxBitrateBps)
                            }
                        },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                        languageSettings = LanguageSettingsState(preferences = null, isLoading = true),
                        aboutInfo = aboutInfo,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(playbackCategory).assertIsFocused().assertIsSelected()
        composeRule.onNodeWithText(maxQualityLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(audioCategory).assertIsFocused().assertIsSelected()
        composeRule.mainClock.advanceTimeBy(TV_SETTINGS_CATEGORY_DEBOUNCE_MS + 20L)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(subtitleAppearanceLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(audioLevelingLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(audioCategory).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(appearanceCategory).assertIsFocused().assertIsSelected()
        composeRule.mainClock.advanceTimeBy(TV_SETTINGS_CATEGORY_DEBOUNCE_MS + 20L)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(accentSectionLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(accountCategory).assertIsFocused().assertIsSelected()
        composeRule.mainClock.advanceTimeBy(TV_SETTINGS_CATEGORY_DEBOUNCE_MS + 20L)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(signOutLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(serversCategory).assertIsFocused().assertIsSelected()
        composeRule.mainClock.advanceTimeBy(TV_SETTINGS_CATEGORY_DEBOUNCE_MS + 20L)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(serverUrlsLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        val quickConnectCategory = composeRule.activity.getString(R.string.sign_in_quick_connect)
        composeRule.onNodeWithText(quickConnectCategory).assertIsFocused().assertIsSelected()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(aboutCategory).assertIsFocused().assertIsSelected()
        composeRule.mainClock.advanceTimeBy(TV_SETTINGS_CATEGORY_DEBOUNCE_MS + 20L)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(applicationGroupLabel).assertIsDisplayed()

        repeat(6) {
            sendKey(KeyEvent.KEYCODE_DPAD_UP)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(playbackCategory).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        val maxQualityRow = composeRule.onNodeWithText(maxQualityLabel)
        maxQualityRow.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        val inOverlay = hasAnyAncestor(hasTestTag(OPTION_PICKER_OVERLAY_TEST_TAG))
        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNode(hasText(originalLabel) and inOverlay).assertIsFocused().assertIsSelected()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(originalLabel) and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(originalLabel) and inOverlay).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        maxQualityRow.assertIsFocused()
        assertTrue(events.isEmpty())

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(mbps10Label) and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        maxQualityRow.assertIsFocused()
        composeRule.onNodeWithText(mbps10Label).assertIsDisplayed()
        assertEquals(listOf<AppEvent>(AppEvent.SetMaxBitrate(10_000_000u)), events)

        repeat(9) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        val commercialRow = composeRule.onNodeWithText(commercialLabel)
        commercialRow.assertIsDisplayed().assertIsFocused()
        maxQualityRow.assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playbackCategory).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        commercialRow.assertIsFocused()
        maxQualityRow.assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playbackCategory).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        commercialRow.assertIsFocused()
    }

    @Test
    fun mobileSettingsHubSummariesSubScreenNavigationSwitchesAndOptionSheets() {
        val events = mutableListOf<AppEvent>()
        val playbackCategory = composeRule.activity.getString(R.string.settings_category_playback)
        val audioCategory = composeRule.activity.getString(R.string.settings_audio_subtitles_section)
        val maxQualityLabel = composeRule.activity.getString(R.string.settings_max_bitrate_section)
        val autoPlayLabel = composeRule.activity.getString(R.string.settings_auto_play_next_section)
        val introLabel = composeRule.activity.getString(R.string.settings_segment_intro)
        val autoSkipLabel = composeRule.activity.getString(R.string.settings_segment_mode_auto_skip)
        val subtitleModeRowLabel = composeRule.activity.getString(R.string.settings_subtitle_mode_label)
        val audioLevelingLabel = composeRule.activity.getString(R.string.settings_audio_leveling_label)
        val dialogueBoostLabel = composeRule.activity.getString(R.string.settings_audio_leveling_dialogue_boost)
        val smartModeLabel = composeRule.activity.getString(R.string.settings_subtitle_mode_smart)
        val smartModeDesc = composeRule.activity.getString(R.string.settings_subtitle_mode_desc_smart)
        val rememberAudioLabel = composeRule.activity.getString(R.string.settings_remember_audio_track)
        val rememberSubtitleLabel = composeRule.activity.getString(R.string.settings_remember_subtitle_track)
        val sizeLabel = composeRule.activity.getString(R.string.settings_subtitle_size_label)
        val nextSizeDesc = composeRule.activity.getString(R.string.settings_next_option, sizeLabel)
        val backLabel = composeRule.activity.getString(R.string.action_back)
        val mbps10Label = composeRule.activity.getString(R.string.bitrate_mbps, 10)
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )
        var settings by mutableStateOf(DEFAULT_APP_SETTINGS)
        var languageSettings by mutableStateOf(
            LanguageSettingsState(
                preferences = null,
                availableLanguages =
                    listOf(
                        LanguageOption(code = "eng", displayName = "English"),
                        LanguageOption(code = "ger", displayName = "German"),
                    ),
            ),
        )
        val aboutInfo =
            AppAboutInfo(
                appVersionName = "0.1.0",
                appVersionCode = 1,
                gitSha = "abc1234",
                isDebug = false,
                coreVersion = "0.1.0",
                serverProductName = "Jellyfin Server",
                serverVersion = "10.10.7",
                deviceModel = "Google Pixel 8",
                androidVersion = "15",
                apiLevel = 35,
                primaryAbi = "arm64-v8a",
                hdrCapabilities = HdrCapabilities(false, false, false, false),
            )

        composeRule.setContent {
            ButterfinTheme {
                MobileSettingsScreen(
                    session = session,
                    settings = settings,
                    bitrateOptions = listOf(BitrateOption(null), BitrateOption(10_000_000u)),
                    seekIntervalOptions = listOf(10u, 30u),
                    dispatch = { event ->
                        events.add(event)
                        when (event) {
                            is AppEvent.SetMaxBitrate -> {
                                settings = settings.copy(maxBitrateBps = event.maxBitrateBps)
                            }

                            is AppEvent.SetAutoPlayNextEpisode -> {
                                settings = settings.copy(autoPlayNextEpisode = event.enabled)
                            }

                            is AppEvent.SetSegmentSkipPreferences -> {
                                settings = settings.copy(segmentSkipPreferences = event.preferences)
                            }

                            is AppEvent.SetSubtitleStyle -> {
                                settings = settings.copy(subtitleStyle = event.style)
                            }

                            is AppEvent.SetAudioNormalizationMode -> {
                                settings = settings.copy(audioNormalizationMode = event.mode)
                            }

                            is AppEvent.UpdateLanguagePreferences -> {
                                languageSettings = languageSettings.copy(preferences = event.preferences)
                            }

                            else -> Unit
                        }
                    },
                    languageSettings = languageSettings,
                    aboutInfo = aboutInfo,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Original · Auto-play: On").assertIsDisplayed()
        composeRule.onNodeWithText("Default").assertIsDisplayed()
        composeRule.onNodeWithText("Lavender").assertIsDisplayed()
        composeRule.onNodeWithText("alice").assertIsDisplayed()
        composeRule.onNodeWithText("Jellyfin").assertIsDisplayed()
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("About")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("v0.1.0").assertIsDisplayed()
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("Playback")
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            languageSettings =
                languageSettings.copy(
                    preferences =
                        LanguagePreferences(
                            audioLanguage = "eng",
                            subtitleLanguage = "ger",
                            subtitleMode = SubtitleMode.DEFAULT,
                            rememberAudioSelections = true,
                            rememberSubtitleSelections = true,
                        ),
                )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("English / German · Default").assertIsDisplayed()

        composeRule.onNodeWithText(playbackCategory).performClick()
        composeRule.waitForIdle()

        val matchFrameRateLabel = composeRule.activity.getString(R.string.settings_match_frame_rate_section)
        composeRule.onNodeWithText(matchFrameRateLabel).assertDoesNotExist()

        composeRule.onNodeWithText(maxQualityLabel).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(mbps10Label).performClick()
        composeRule.waitForIdle()

        val autoPlayRow = composeRule.onNodeWithText(autoPlayLabel)
        autoPlayRow.assertIsOn().performClick()
        composeRule.waitForIdle()
        autoPlayRow.assertIsOff()

        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("playback-skip-segments")
        composeRule.waitForIdle()
        composeRule.onNodeWithText(introLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(autoSkipLabel).performClick()
        composeRule.waitForIdle()
        assertEquals(SegmentSkipMode.AUTO_SKIP, settings.segmentSkipPreferences.intro)

        composeRule.onNodeWithContentDescription(backLabel).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("10 Mbps · Auto-play: Off").assertIsDisplayed()

        composeRule.onNodeWithText(audioCategory).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(audioLevelingLabel).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(dialogueBoostLabel).performClick()
        composeRule.waitForIdle()
        assertEquals(AudioNormalizationMode.DIALOGUE_BOOST, settings.audioNormalizationMode)

        composeRule.onNodeWithText(subtitleModeRowLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(smartModeDesc).assertIsDisplayed()
        composeRule.onNodeWithText(smartModeLabel).performClick()
        composeRule.waitForIdle()
        assertEquals(SubtitleMode.SMART, languageSettings.preferences?.subtitleMode)

        val rememberAudioRow = composeRule.onNodeWithText(rememberAudioLabel)
        rememberAudioRow.performScrollTo().assertIsOn().performClick()
        composeRule.waitForIdle()
        rememberAudioRow.assertIsOff()
        assertEquals(false, languageSettings.preferences?.rememberAudioSelections)
        assertEquals(true, languageSettings.preferences?.rememberSubtitleSelections)

        val rememberSubtitleRow = composeRule.onNodeWithText(rememberSubtitleLabel)
        rememberSubtitleRow.performScrollTo().assertIsOn().performClick()
        composeRule.waitForIdle()
        rememberSubtitleRow.assertIsOff()
        assertEquals(false, languageSettings.preferences?.rememberSubtitleSelections)

        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("audio-subtitle-appearance")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SUBTITLE_PREVIEW_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(nextSizeDesc).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(SubtitleSize.LARGE, settings.subtitleStyle.size)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("English / German · Smart · Dialogue boost").assertIsDisplayed()
        assertTrue(events.any { it == AppEvent.SetMaxBitrate(10_000_000u) })
        assertTrue(events.any { it == AppEvent.SetAudioNormalizationMode(AudioNormalizationMode.DIALOGUE_BOOST) })
    }

    @Test
    fun tvSettingsAudioAndSubtitlesAudioLevelingSelectsRestoresFocusAndDispatches() {
        val tvEvents = mutableListOf<AppEvent>()
        var tvSettings by mutableStateOf(DEFAULT_APP_SETTINGS)
        val audioCategory = composeRule.activity.getString(R.string.settings_audio_subtitles_section)
        val audioLevelingLabel = composeRule.activity.getString(R.string.settings_audio_leveling_label)
        val offLabel = composeRule.activity.getString(R.string.settings_audio_leveling_off)
        val dialogueBoostLabel = composeRule.activity.getString(R.string.settings_audio_leveling_dialogue_boost)
        val nightModeLabel = composeRule.activity.getString(R.string.settings_audio_leveling_night_mode)
        val nightModeDesc = composeRule.activity.getString(R.string.settings_audio_leveling_desc_night_mode)
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = session,
                        settings = tvSettings,
                        bitrateOptions = listOf(BitrateOption(null)),
                        seekIntervalOptions = listOf(10u),
                        dispatch = { event ->
                            tvEvents.add(event)
                            if (event is AppEvent.SetAudioNormalizationMode) {
                                tvSettings = tvSettings.copy(audioNormalizationMode = event.mode)
                            }
                        },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(audioCategory).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        val levelingRow = composeRule.onNodeWithText(audioLevelingLabel)
        levelingRow.assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        val inOverlay = hasAnyAncestor(hasTestTag(OPTION_PICKER_OVERLAY_TEST_TAG))
        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNode(hasText(offLabel) and inOverlay).assertIsFocused().assertIsSelected()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        levelingRow.assertIsFocused()
        assertTrue(tvEvents.isEmpty())

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(dialogueBoostLabel) and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        levelingRow.assertIsFocused()
        composeRule.onNodeWithText(dialogueBoostLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(nightModeLabel) and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        levelingRow.assertIsFocused()
        composeRule.onNodeWithText(nightModeLabel).assertIsDisplayed()
        composeRule.onNodeWithText(nightModeDesc).assertIsDisplayed()
        assertEquals(
            listOf(
                AppEvent.SetAudioNormalizationMode(AudioNormalizationMode.DIALOGUE_BOOST),
                AppEvent.SetAudioNormalizationMode(AudioNormalizationMode.NIGHT_MODE),
            ),
            tvEvents,
        )
    }

    @OptIn(UnstableApi::class)
    @Test
    fun playerAudioPickerAudioLevelingCyclesLiveWithoutClosingPickerAndRestoresFocus() {
        val events = mutableListOf<AppEvent>()
        val audioLabel = composeRule.activity.getString(R.string.player_audio)
        val audioLevelingLabel = composeRule.activity.getString(R.string.player_audio_leveling)
        val offLabel = composeRule.activity.getString(R.string.settings_audio_leveling_off)
        val dialogueBoostLabel = composeRule.activity.getString(R.string.settings_audio_leveling_dialogue_boost)
        val nightModeLabel = composeRule.activity.getString(R.string.settings_audio_leveling_night_mode)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val plan = samplePlaybackPlan()
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = { events.add(it) },
                        audioNormalizationMode = AudioNormalizationMode.OFF,
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()

        val audioNode = composeRule.onNodeWithContentDescription(audioLabel)
        audioNode.requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("English").assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText(audioLevelingLabel).assertIsDisplayed()
        composeRule.onNodeWithText(offLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(audioLevelingLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(dialogueBoostLabel).assertIsDisplayed()
        assertEquals(AudioNormalizationMode.DIALOGUE_BOOST, controllerRef.hudState.audioNormalizationMode)

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(nightModeLabel).assertIsDisplayed()
        assertEquals(AudioNormalizationMode.NIGHT_MODE, controllerRef.hudState.audioNormalizationMode)

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(offLabel).assertIsDisplayed()
        assertEquals(AudioNormalizationMode.OFF, controllerRef.hudState.audioNormalizationMode)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(dialogueBoostLabel).assertIsDisplayed()
        assertEquals(AudioNormalizationMode.DIALOGUE_BOOST, controllerRef.hudState.audioNormalizationMode)

        sendKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, repeatCount = 1)
        composeRule.waitForIdle()
        sendKeyUp(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(dialogueBoostLabel).assertIsDisplayed()
        assertEquals(AudioNormalizationMode.DIALOGUE_BOOST, controllerRef.hudState.audioNormalizationMode)

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(offLabel).assertIsDisplayed()
        assertEquals(AudioNormalizationMode.OFF, controllerRef.hudState.audioNormalizationMode)

        assertEquals(
            listOf(
                AppEvent.SetAudioNormalizationMode(AudioNormalizationMode.DIALOGUE_BOOST),
                AppEvent.SetAudioNormalizationMode(AudioNormalizationMode.NIGHT_MODE),
                AppEvent.SetAudioNormalizationMode(AudioNormalizationMode.OFF),
                AppEvent.SetAudioNormalizationMode(AudioNormalizationMode.DIALOGUE_BOOST),
                AppEvent.SetAudioNormalizationMode(AudioNormalizationMode.OFF),
            ),
            events.filterIsInstance<AppEvent.SetAudioNormalizationMode>(),
        )

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(audioLevelingLabel).assertDoesNotExist()
        audioNode.assertIsFocused()
    }

    @OptIn(UnstableApi::class)
    @Test
    fun playerAudioNormalizationLiveTogglePreservesActivePlaybackWithoutSpuriousReports() {
        val events = mutableListOf<AppEvent>()
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val plan = samplePlaybackPlan()
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = { events.add(it) },
                        audioNormalizationMode = AudioNormalizationMode.OFF,
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()
        prepareReadyPlayingMedia(controllerRef, durationMs = 180_000L, positionMs = 120_000L)

        composeRule.runOnIdle {
            events.clear()
            controllerRef.setAudioNormalizationMode(AudioNormalizationMode.DIALOGUE_BOOST)
        }
        waitUntilPlaying(controllerRef)
        composeRule.runOnIdle {
            assertEquals(AudioNormalizationMode.DIALOGUE_BOOST, controllerRef.hudState.audioNormalizationMode)
            assertTrue(controllerRef.player.currentPosition >= 115_000L)
            controllerRef.setAudioNormalizationMode(AudioNormalizationMode.NIGHT_MODE)
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals(AudioNormalizationMode.NIGHT_MODE, controllerRef.hudState.audioNormalizationMode)
            assertTrue(controllerRef.player.isPlaying)
            assertTrue(controllerRef.player.currentPosition >= 115_000L)
            controllerRef.setAudioNormalizationMode(AudioNormalizationMode.OFF)
        }
        waitUntilPlaying(controllerRef)
        composeRule.runOnIdle {
            assertEquals(AudioNormalizationMode.OFF, controllerRef.hudState.audioNormalizationMode)
            assertTrue(controllerRef.player.currentPosition >= 115_000L)
            val pauseOrResumeReports =
                events
                    .filterIsInstance<AppEvent.ReportPlayback>()
                    .filter { it.event == PlaybackEvent.PAUSED || it.event == PlaybackEvent.UNPAUSED }
            assertTrue("Unexpected pause/resume reports: $pauseOrResumeReports", pauseOrResumeReports.isEmpty())
        }
    }

    @OptIn(UnstableApi::class)
    @Test
    fun playerAudioNormalizationTriggersSafeAudioFallbackAndRecoversPassthroughOnOff() {
        val events = mutableListOf<AppEvent>()
        val dtsTrack =
            AudioTrack(
                index = 1u,
                title = "English DTS",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "DTS",
                codecKind = AudioCodec.DTS,
                channels = 6u,
                channelLayout = "5.1",
                isDefault = true,
            )
        val eac3Track =
            AudioTrack(
                index = 2u,
                title = "English EAC3",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "EAC3",
                codecKind = AudioCodec.EAC3,
                channels = 6u,
                channelLayout = "5.1",
                isDefault = false,
            )
        val dtsDirectPlan =
            samplePlaybackPlan().copy(
                mode = PlaybackMode.OnlineDirectPlay,
                audioTracks = listOf(dtsTrack, eac3Track),
                selectedAudioIndex = 1u,
            )
        val decoderMimes = setOf(MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_E_AC3)
        lateinit var controller: PlayerController
        composeRule.runOnUiThread {
            controller =
                PlayerController(
                    context = composeRule.activity,
                    initialPlan = dtsDirectPlan,
                    dispatch = { events.add(it) },
                    audioNormalizationMode = AudioNormalizationMode.OFF,
                    localAudioDecoderMimeTypes = { decoderMimes },
                )
        }
        try {
            composeRule.runOnUiThread {
                controller.setAudioNormalizationMode(AudioNormalizationMode.DIALOGUE_BOOST)
            }
            val setBoostIndex = events.indexOfFirst { it == AppEvent.SetAudioNormalizationMode(AudioNormalizationMode.DIALOGUE_BOOST) }
            val safeReloadIndex =
                events.indexOfFirst {
                    it is AppEvent.ReloadPlayback && it.forceSafeAudio
                }
            assertTrue(setBoostIndex >= 0)
            assertTrue(safeReloadIndex > setBoostIndex)

            val transcodedPlan =
                dtsDirectPlan.copy(
                    playSessionId = "session-2",
                    streamUrl = "http://127.0.0.1:1/master.m3u8",
                    mode = PlaybackMode.OnlineTranscode(isHls = true),
                    maxBitrateBps = null,
                )
            composeRule.runOnUiThread {
                events.clear()
                controller.applyPlan(transcodedPlan)
                controller.setAudioNormalizationMode(AudioNormalizationMode.OFF)
            }
            val setOffIndex = events.indexOfFirst { it == AppEvent.SetAudioNormalizationMode(AudioNormalizationMode.OFF) }
            val passthroughReloadIndex =
                events.indexOfFirst {
                    it is AppEvent.ReloadPlayback && !it.forceSafeAudio
                }
            assertTrue(setOffIndex >= 0)
            assertTrue(passthroughReloadIndex > setOffIndex)

            val eac3DirectPlan =
                dtsDirectPlan.copy(
                    playSessionId = "session-3",
                    selectedAudioIndex = 2u,
                )
            composeRule.runOnUiThread {
                events.clear()
                controller.applyPlan(eac3DirectPlan)
                controller.setAudioNormalizationMode(AudioNormalizationMode.DIALOGUE_BOOST)
            }
            assertTrue(events.none { it is AppEvent.ReloadPlayback })
        } finally {
            composeRule.runOnUiThread {
                controller.player.release()
            }
        }
    }

    @OptIn(UnstableApi::class)
    @Test
    fun audioNormalizationOutputProviderDisablesPassthroughWhenActiveAndRestoresWhenOff() {
        val passthroughSupport =
            AudioOutputProvider.FormatSupport
                .Builder()
                .setFormatSupportLevel(AudioOutputProvider.FORMAT_SUPPORTED_DIRECTLY)
                .build()
        val delegate =
            object : AudioOutputProvider {
                override fun getFormatSupport(formatConfig: AudioOutputProvider.FormatConfig): AudioOutputProvider.FormatSupport =
                    passthroughSupport

                override fun getOutputConfig(formatConfig: AudioOutputProvider.FormatConfig): AudioOutputProvider.OutputConfig =
                    throw UnsupportedOperationException()

                override fun getAudioOutput(outputConfig: AudioOutputProvider.OutputConfig): AudioOutput =
                    throw UnsupportedOperationException()

                override fun addListener(listener: AudioOutputProvider.Listener) = Unit

                override fun removeListener(listener: AudioOutputProvider.Listener) = Unit

                override fun release() = Unit
            }
        val provider = AudioNormalizationOutputProvider(delegate, AudioNormalizationMode.OFF)
        var supportChangedCount = 0
        val listener = AudioOutputProvider.Listener { supportChangedCount += 1 }
        provider.addListener(listener)

        val ac3Config =
            AudioOutputProvider.FormatConfig
                .Builder(
                    Format
                        .Builder()
                        .setSampleMimeType(MimeTypes.AUDIO_AC3)
                        .setChannelCount(6)
                        .setSampleRate(48_000)
                        .build(),
                ).build()
        val pcmConfig =
            AudioOutputProvider.FormatConfig
                .Builder(
                    Format
                        .Builder()
                        .setSampleMimeType(MimeTypes.AUDIO_RAW)
                        .setPcmEncoding(C.ENCODING_PCM_16BIT)
                        .setChannelCount(2)
                        .setSampleRate(48_000)
                        .build(),
                ).build()

        assertEquals(passthroughSupport, provider.getFormatSupport(ac3Config))
        assertEquals(passthroughSupport, provider.getFormatSupport(pcmConfig))

        provider.mode = AudioNormalizationMode.DIALOGUE_BOOST
        provider.notifyFormatSupportChanged()
        assertEquals(AudioOutputProvider.FormatSupport.UNSUPPORTED, provider.getFormatSupport(ac3Config))
        assertEquals(passthroughSupport, provider.getFormatSupport(pcmConfig))
        assertEquals(1, supportChangedCount)

        provider.mode = AudioNormalizationMode.NIGHT_MODE
        assertEquals(AudioOutputProvider.FormatSupport.UNSUPPORTED, provider.getFormatSupport(ac3Config))
        assertEquals(passthroughSupport, provider.getFormatSupport(pcmConfig))

        provider.mode = AudioNormalizationMode.OFF
        provider.notifyFormatSupportChanged()
        assertEquals(passthroughSupport, provider.getFormatSupport(ac3Config))
        assertEquals(2, supportChangedCount)

        provider.removeListener(listener)
        provider.notifyFormatSupportChanged()
        assertEquals(2, supportChangedCount)
    }

    @Test
    fun tvProfilePickerFocusSelectionLongPressContextMenuMultiServerPillAndBackInvariants() {
        val events = mutableListOf<AppEvent>()
        val titleLabel = composeRule.activity.getString(R.string.profile_picker_title)
        val activeLabel = composeRule.activity.getString(R.string.profile_picker_active)
        val addAccountLabel = composeRule.activity.getString(R.string.profile_picker_add_account)
        val switchActionLabel = composeRule.activity.getString(R.string.profile_picker_action_switch)
        val removeActionLabel = composeRule.activity.getString(R.string.profile_picker_action_remove)
        val alice =
            SavedAccount(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverName = "Home Jellyfin",
                serverUrl = "https://home.jf.local",
                userId = "usr-1",
                username = "Alice",
                avatarUrl = null,
                isActive = false,
                hasPin = false,
            )
        val bob =
            SavedAccount(
                accountId = "srv-1:usr-2",
                serverId = "srv-1",
                serverName = "Home Jellyfin",
                serverUrl = "https://home.jf.local",
                userId = "usr-2",
                username = "Bob",
                avatarUrl = null,
                isActive = true,
                hasPin = false,
            )
        val carol =
            SavedAccount(
                accountId = "srv-2:usr-3",
                serverId = "srv-2",
                serverName = "Studio Jellyfin",
                serverUrl = "https://studio.jf.local",
                userId = "usr-3",
                username = "Carol",
                avatarUrl = null,
                isActive = false,
                hasPin = false,
            )
        var pickerState by mutableStateOf(
            AppUiState.ProfilePicker(
                accounts = listOf(alice, bob),
                canCancel = false,
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = pickerState,
                    dispatch = { event ->
                        events.add(event)
                        if (event is AppEvent.RemoveProfile) {
                            pickerState =
                                pickerState.copy(
                                    accounts = pickerState.accounts.filterNot { it.accountId == event.accountId },
                                )
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(titleLabel).assertIsDisplayed()
        composeRule.onNodeWithText(activeLabel).assertIsDisplayed()
        composeRule.onNodeWithText("Bob").assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText("Home Jellyfin").assertDoesNotExist()
        assertFalse(composeRule.activity.onBackPressedDispatcher.hasEnabledCallbacks())

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.SelectProfile("srv-1:usr-2")), events)

        events.clear()
        composeRule.runOnIdle {
            pickerState =
                pickerState.copy(
                    accounts = listOf(alice, bob, carol),
                    canCancel = true,
                )
        }
        composeRule.waitForIdle()

        assertEquals(2, composeRule.onAllNodesWithText("Home Jellyfin").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Studio Jellyfin").assertIsDisplayed()
        assertTrue(composeRule.activity.onBackPressedDispatcher.hasEnabledCallbacks())

        val aliceNode = composeRule.onNodeWithText("Alice")
        aliceNode.requestFocus()
        composeRule.waitForIdle()
        aliceNode.assertIsFocused()
        aliceNode.performSemanticsAction(SemanticsActions.OnLongClick)
        composeRule.waitForIdle()

        val inMenu = hasAnyAncestor(hasTestTag(TV_PROFILE_CONTEXT_MENU_TEST_TAG))
        composeRule.onNodeWithTag(TV_PROFILE_CONTEXT_MENU_TEST_TAG).assertIsDisplayed()
        composeRule.onNode(hasText(switchActionLabel) and inMenu).assertIsDisplayed().assertIsFocused()
        composeRule.onNode(hasText(removeActionLabel) and inMenu).assertIsDisplayed()

        composeRule.runOnUiThread {
            val activity = composeRule.activity
            activity.dispatchKeyEvent(
                KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 1),
            )
            activity.dispatchKeyEvent(
                KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0),
            )
        }
        composeRule.waitForIdle()
        assertTrue(events.isEmpty())
        composeRule.onNode(hasText(switchActionLabel) and inMenu).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TV_PROFILE_CONTEXT_MENU_TEST_TAG).assertDoesNotExist()
        assertTrue(events.isEmpty())
        aliceNode.assertIsFocused()

        aliceNode.performSemanticsAction(SemanticsActions.OnLongClick)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(removeActionLabel) and inMenu).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(TV_PROFILE_CONTEXT_MENU_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithText("Alice").assertDoesNotExist()
        composeRule.onNodeWithText("Bob").assertIsFocused()
        assertEquals(listOf<AppEvent>(AppEvent.RemoveProfile("srv-1:usr-1")), events)

        events.clear()
        composeRule.onNodeWithText(addAccountLabel).requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.OpenAddAccount), events)

        events.clear()
        composeRule.runOnIdle { pickerState = pickerState.copy(isBusy = true) }
        composeRule.waitForIdle()
        assertTrue(composeRule.activity.onBackPressedDispatcher.hasEnabledCallbacks())
        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertTrue(events.isEmpty())

        composeRule.runOnIdle { pickerState = pickerState.copy(isBusy = false) }
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.CancelProfilePicker), events)
    }

    @Test
    fun tvLeftRailActiveProfileAvatarPreservesRailFocusAndOpensProfilePicker() {
        val events = mutableListOf<AppEvent>()
        var exitCalls = 0
        val homeLabel = composeRule.activity.getString(R.string.nav_home)
        val favoritesLabel = composeRule.activity.getString(R.string.nav_favorites)
        val settingsLabel = composeRule.activity.getString(R.string.settings_title)
        val switchProfileDesc = composeRule.activity.getString(R.string.nav_switch_profile, "Alice Smith")
        val homeCard = sampleSearchCard("home-1", "Interstellar")
        val ready =
            ReadyState(
                session =
                    SessionSummary(
                        accountId = "srv-1:usr-1",
                        serverId = "srv-1",
                        serverUrl = "https://jf.local",
                        localUrl = "https://jf.local",
                        remoteUrl = null,
                        activeEndpointKind = ServerEndpointKind.LOCAL,
                        serverName = "Jellyfin",
                        userId = "usr-1",
                        username = "Alice Smith",
                        avatarUrl = null,
                        hasPin = false,
                    ),
                backStack = listOf(AppDestination.Home),
                home =
                    HomeState(
                        libraries =
                            listOf(
                                LibrarySummary(id = "lib-movies", name = "Movies", kind = LibraryKind.MOVIES),
                            ),
                        rails =
                            listOf(
                                MediaRail(
                                    id = "rail-home",
                                    kind = RailKind.ContinueWatching,
                                    items = listOf(homeCard),
                                ),
                            ),
                    ),
            )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(ready),
                    dispatch = { events.add(it) },
                    onExitApp = { exitCalls += 1 },
                )
            }
        }
        composeRule.waitForIdle()

        val cardNode = composeRule.onNode(hasContentDescription("Interstellar") and isFocusable())
        cardNode.assertIsFocused()
        composeRule.onNodeWithText("AS").assertIsDisplayed()
        composeRule.onNodeWithText("Alice Smith").assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(homeLabel).filterToOne(isFocusable()).assertIsFocused()
        composeRule.onNodeWithText("Alice Smith").assertIsDisplayed()
        assertEquals(0, exitCalls)

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(favoritesLabel).filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Movies").filterToOne(isFocusable()).assertIsFocused()

        val profileRailNode = composeRule.onNodeWithContentDescription(switchProfileDesc)
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        profileRailNode.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(settingsLabel).filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        profileRailNode.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.OpenProfilePicker), events)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        cardNode.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(homeLabel).filterToOne(isFocusable()).assertIsFocused()
        assertEquals(0, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(1, exitCalls)
    }

    @Test
    fun tvSignInSavedServersQuickSelectDeduplicationAndCancelBackInvariant() {
        val events = mutableListOf<AppEvent>()
        val savedServersLabel = composeRule.activity.getString(R.string.sign_in_saved_servers)
        val savedHomeServer =
            SavedServer(
                serverId = "srv-1",
                serverName = "Home Jellyfin",
                serverUrl = "https://home.jf.local",
                localUrl = "https://home.jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
            )
        var signInState by mutableStateOf(
            AppUiState.SignIn(
                serverUrl = "https://home.jf.local",
                isConnecting = true,
                canCancelToProfiles = false,
                error = "Session expired",
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = signInState,
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            signInState =
                signInState.copy(
                    isConnecting = false,
                    savedServers = listOf(savedHomeServer),
                    discoveredServers =
                        listOf(
                            DiscoveredServer(
                                id = "srv-1",
                                name = "Home Jellyfin",
                                url = "https://home.jf.local",
                            ),
                            DiscoveredServer(
                                id = "srv-url-dup",
                                name = "Duplicate URL Server",
                                url = "https://HOME.jf.local/",
                            ),
                            DiscoveredServer(
                                id = "srv-2",
                                name = "Studio Jellyfin",
                                url = "http://192.168.1.90:8096",
                            ),
                        ),
                    canCancelToProfiles = true,
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(savedServersLabel).assertIsDisplayed()
        assertEquals(1, composeRule.onAllNodesWithText("Home Jellyfin").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Home Jellyfin").assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText("Duplicate URL Server").assertDoesNotExist()
        composeRule.onNodeWithText("Studio Jellyfin").assertIsDisplayed()
        assertTrue(composeRule.activity.onBackPressedDispatcher.hasEnabledCallbacks())

        composeRule.runOnIdle { signInState = signInState.copy(isConnecting = true) }
        composeRule.waitForIdle()
        assertTrue(composeRule.activity.onBackPressedDispatcher.hasEnabledCallbacks())
        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.CancelAddAccount), events)

        events.clear()
        composeRule.runOnIdle { signInState = signInState.copy(isConnecting = false, isSubmitting = true) }
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertTrue(events.isEmpty())

        composeRule.runOnIdle { signInState = signInState.copy(isSubmitting = false) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Home Jellyfin").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.ConnectServer("https://home.jf.local")), events)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(
            listOf<AppEvent>(
                AppEvent.ConnectServer("https://home.jf.local"),
                AppEvent.CancelAddAccount,
            ),
            events,
        )
    }

    @Test
    fun tvSettingsAccountAndServerStartupBehaviorPickerAndProfileActions() {
        val events = mutableListOf<AppEvent>()
        var settings by mutableStateOf(DEFAULT_APP_SETTINGS)
        val accountCategory = composeRule.activity.getString(R.string.settings_category_account)
        val switchProfileLabel = composeRule.activity.getString(R.string.settings_switch_profile)
        val addAccountLabel = composeRule.activity.getString(R.string.settings_add_account)
        val startupBehaviorLabel = composeRule.activity.getString(R.string.settings_startup_behavior_label)
        val autoSignInLabel = composeRule.activity.getString(R.string.settings_startup_auto_sign_in)
        val askProfileLabel = composeRule.activity.getString(R.string.settings_startup_ask_profile)
        val signOutLabel = composeRule.activity.getString(R.string.settings_sign_out)
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = session,
                        settings = settings,
                        bitrateOptions = listOf(BitrateOption(null)),
                        seekIntervalOptions = listOf(10u),
                        dispatch = { event ->
                            events.add(event)
                            if (event is AppEvent.SetStartupBehavior) {
                                settings = settings.copy(startupBehavior = event.behavior)
                            }
                        },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        repeat(3) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(accountCategory).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(switchProfileLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(addAccountLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        val startupRow = composeRule.onNodeWithText(startupBehaviorLabel)
        startupRow.assertIsFocused()
        composeRule.onNodeWithText(autoSignInLabel).assertIsDisplayed()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        val inOverlay = hasAnyAncestor(hasTestTag(OPTION_PICKER_OVERLAY_TEST_TAG))
        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNode(hasText(autoSignInLabel) and inOverlay).assertIsFocused().assertIsSelected()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        startupRow.assertIsFocused()
        assertEquals(
            listOf<AppEvent>(
                AppEvent.OpenProfilePicker,
                AppEvent.OpenAddAccount,
            ),
            events,
        )

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNode(hasText(autoSignInLabel) and inOverlay).assertIsFocused().assertIsSelected()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(askProfileLabel) and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        startupRow.assertIsFocused()
        composeRule.onNodeWithText(askProfileLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(signOutLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertEquals(
            listOf<AppEvent>(
                AppEvent.OpenProfilePicker,
                AppEvent.OpenAddAccount,
                AppEvent.SetStartupBehavior(StartupBehavior.SHOW_PROFILE_PICKER),
                AppEvent.SignOut,
            ),
            events,
        )
    }

    @Test
    fun mobileSettingsAccountAndServerStartupBehaviorAndProfileActions() {
        val events = mutableListOf<AppEvent>()
        var settings by mutableStateOf(DEFAULT_APP_SETTINGS)
        val accountCategory = composeRule.activity.getString(R.string.settings_category_account)
        val switchProfileLabel = composeRule.activity.getString(R.string.settings_switch_profile)
        val addAccountLabel = composeRule.activity.getString(R.string.settings_add_account)
        val startupBehaviorLabel = composeRule.activity.getString(R.string.settings_startup_behavior_label)
        val askProfileLabel = composeRule.activity.getString(R.string.settings_startup_ask_profile)
        val askProfileDesc = composeRule.activity.getString(R.string.settings_startup_ask_profile_desc)
        val signOutLabel = composeRule.activity.getString(R.string.settings_sign_out)
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )

        composeRule.setContent {
            ButterfinTheme {
                MobileSettingsScreen(
                    session = session,
                    settings = settings,
                    bitrateOptions = listOf(BitrateOption(null)),
                    seekIntervalOptions = listOf(10u),
                    dispatch = { event ->
                        events.add(event)
                        if (event is AppEvent.SetStartupBehavior) {
                            settings = settings.copy(startupBehavior = event.behavior)
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("alice").assertIsDisplayed()
        composeRule.onNodeWithText("Jellyfin").assertIsDisplayed()
        composeRule.onNodeWithText(accountCategory).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(switchProfileLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(addAccountLabel).performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(startupBehaviorLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(askProfileDesc).assertIsDisplayed()
        composeRule.onNodeWithText(askProfileLabel).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(askProfileLabel).assertIsDisplayed()

        composeRule.onNodeWithText(signOutLabel).performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(
            listOf<AppEvent>(
                AppEvent.OpenProfilePicker,
                AppEvent.OpenAddAccount,
                AppEvent.SetStartupBehavior(StartupBehavior.SHOW_PROFILE_PICKER),
                AppEvent.SignOut,
            ),
            events,
        )
    }

    @Test
    fun mobileProfilePickerSelectionMultiServerBadgeAddAccountRemoveSheetAndBack() {
        val events = mutableListOf<AppEvent>()
        val titleLabel = composeRule.activity.getString(R.string.profile_picker_title)
        val activeLabel = composeRule.activity.getString(R.string.profile_picker_active)
        val addAccountLabel = composeRule.activity.getString(R.string.profile_picker_add_account)
        val switchActionLabel = composeRule.activity.getString(R.string.profile_picker_action_switch)
        val removeActionLabel = composeRule.activity.getString(R.string.profile_picker_action_remove)
        val manageAliceDesc = composeRule.activity.getString(R.string.profile_picker_manage_profile, "Alice")
        val backLabel = composeRule.activity.getString(R.string.action_back)
        val alice =
            SavedAccount(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverName = "Home Jellyfin",
                serverUrl = "https://home.jf.local",
                userId = "usr-1",
                username = "Alice",
                avatarUrl = null,
                isActive = true,
                hasPin = false,
            )
        val bobSameServer =
            SavedAccount(
                accountId = "srv-1:usr-2",
                serverId = "srv-1",
                serverName = "Home Jellyfin",
                serverUrl = "https://home.jf.local",
                userId = "usr-2",
                username = "Bob",
                avatarUrl = null,
                isActive = false,
                hasPin = false,
            )
        val bobOtherServer =
            SavedAccount(
                accountId = "srv-2:usr-2",
                serverId = "srv-2",
                serverName = "Studio Jellyfin",
                serverUrl = "https://studio.jf.local",
                userId = "usr-2",
                username = "Bob",
                avatarUrl = null,
                isActive = false,
                hasPin = false,
            )
        var pickerState by mutableStateOf(
            AppUiState.ProfilePicker(
                accounts = listOf(alice, bobSameServer),
                canCancel = false,
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                MobileRoot(
                    state = pickerState,
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(titleLabel).assertIsDisplayed()
        composeRule.onNodeWithText(activeLabel).assertIsDisplayed()
        composeRule.onNodeWithText("Home Jellyfin").assertDoesNotExist()
        assertFalse(composeRule.activity.onBackPressedDispatcher.hasEnabledCallbacks())

        composeRule.runOnIdle {
            pickerState =
                pickerState.copy(
                    accounts = listOf(alice, bobOtherServer),
                    canCancel = true,
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Home Jellyfin").assertIsDisplayed()
        composeRule.onNodeWithText("Studio Jellyfin").assertIsDisplayed()
        assertTrue(composeRule.activity.onBackPressedDispatcher.hasEnabledCallbacks())

        composeRule.onNodeWithText("Bob").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(addAccountLabel).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(manageAliceDesc).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(switchActionLabel).assertIsDisplayed()
        composeRule.onNodeWithText(removeActionLabel).assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(backLabel).performClick()
        composeRule.waitForIdle()

        assertEquals(
            listOf<AppEvent>(
                AppEvent.SelectProfile("srv-2:usr-2"),
                AppEvent.OpenAddAccount,
                AppEvent.RemoveProfile("srv-1:usr-1"),
                AppEvent.CancelProfilePicker,
            ),
            events,
        )
    }

    @Test
    fun tvDetailScreenHidesVersionSelectorForSingleVersionAndSwitchesVersionForMultiVersion() {
        val events = mutableListOf<AppEvent>()
        val versionHeading = composeRule.activity.getString(R.string.detail_version)
        val playLabel = composeRule.activity.getString(R.string.action_play)
        val startOverLabel = composeRule.activity.getString(R.string.action_start_over)
        val trailerLabel = composeRule.activity.getString(R.string.action_trailer)
        val singleVersionState =
            sampleDetailState().let { base ->
                base.copy(
                    detail =
                        base.detail!!.copy(
                            mediaVersions = listOf(sampleMediaVersions().first()),
                        ),
                )
            }
        var state by mutableStateOf(singleVersionState)

        composeRule.setContent {
            ButterfinTheme {
                TvDetailScreen(
                    state = state,
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(versionHeading).assertDoesNotExist()
        composeRule.onNodeWithText(playLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.PlayItem("mov-1", true, null)), events)

        events.clear()
        val versions = sampleMediaVersions()
        val multiVersionState =
            sampleDetailState().let { base ->
                base.copy(
                    itemId = "mov-multi",
                    detail =
                        base.detail!!.copy(
                            id = "mov-multi",
                            canStartOver = true,
                            resumePositionMs = 120_000UL,
                            localTrailerId = "trl-multi",
                            mediaVersions = versions,
                        ),
                )
            }
        composeRule.runOnIdle { state = multiVersionState }
        composeRule.waitForIdle()

        val resumeLabel = composeRule.activity.getString(R.string.action_resume, "2:00")
        composeRule.onNodeWithText(versionHeading).assertIsDisplayed()
        composeRule.onNodeWithText("Arrival - 4K HDR").assertIsDisplayed()
        composeRule.onNodeWithText("4K · HDR10 · HEVC · 24.5 Mbps").assertIsDisplayed()
        composeRule.onNodeWithText("Arrival - 1080p SDR").assertIsDisplayed()
        composeRule.onNodeWithText("1080p · H264 · 8 Mbps").assertIsDisplayed()
        composeRule.onNodeWithText(resumeLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 4K HDR").assertIsFocused().assertIsSelected()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 1080p SDR").assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 1080p SDR").assertIsSelected()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Amy Adams").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 1080p SDR").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(resumeLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(startOverLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(trailerLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertEquals(
            listOf<AppEvent>(
                AppEvent.PlayItem("mov-multi", true, "src-1080p"),
                AppEvent.PlayItem("mov-multi", false, "src-1080p"),
                AppEvent.PlayItem("trl-multi", false, null),
            ),
            events,
        )
    }

    @Test
    fun mobileDetailScreenHidesSingleVersionAndDispatchesSelectedMediaSourceId() {
        val events = mutableListOf<AppEvent>()
        val versionHeading = composeRule.activity.getString(R.string.detail_version)
        val playLabel = composeRule.activity.getString(R.string.action_play)
        val startOverLabel = composeRule.activity.getString(R.string.action_start_over)
        var state by mutableStateOf(sampleDetailState())

        composeRule.setContent {
            ButterfinTheme {
                MobileDetailScreen(
                    detailState = state,
                    isOpeningPlayback = false,
                    transientError = null,
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(versionHeading).assertDoesNotExist()
        composeRule.onNodeWithText(playLabel).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.PlayItem("mov-1", true, null)), events)

        events.clear()
        val multiState =
            sampleDetailState().let { base ->
                base.copy(
                    itemId = "mov-mobile-multi",
                    detail =
                        base.detail!!.copy(
                            id = "mov-mobile-multi",
                            canStartOver = true,
                            resumePositionMs = 60_000UL,
                            mediaVersions = sampleMediaVersions(),
                        ),
                )
            }
        composeRule.runOnIdle { state = multiState }
        composeRule.waitForIdle()

        val resumeLabel = composeRule.activity.getString(R.string.action_resume, "1:00")
        composeRule.onNodeWithText(versionHeading).assertIsDisplayed()
        composeRule.onNodeWithText("Arrival - 4K HDR").assertIsSelected()
        composeRule.onNodeWithText("Arrival - 1080p SDR").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 1080p SDR").assertIsSelected()

        composeRule.runOnIdle {
            state = state.copy(detail = state.detail!!.copy(isFavorite = true))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 1080p SDR").assertIsSelected()

        composeRule.onNodeWithText(resumeLabel).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_DETAIL_MORE_BUTTON_TEST_TAG).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(startOverLabel).performClick()
        composeRule.waitForIdle()

        assertEquals(
            listOf<AppEvent>(
                AppEvent.PlayItem("mov-mobile-multi", true, "src-1080p"),
                AppEvent.PlayItem("mov-mobile-multi", false, "src-1080p"),
            ),
            events,
        )
    }

    @Test
    fun playerQualityPickerShowsVersionSectionOnlyWhenMultiVersionAndDispatchesVersionSwitch() {
        val events = mutableListOf<AppEvent>()
        val qualityLabel = composeRule.activity.getString(R.string.player_quality)
        val versionLabel = composeRule.activity.getString(R.string.player_version)
        val versionAndQualityLabel = composeRule.activity.getString(R.string.player_version_and_quality)
        val originalLabel = composeRule.activity.getString(R.string.quality_auto_original)
        val bitrateOptions =
            listOf(
                BitrateOption(maxBitrateBps = null),
                BitrateOption(maxBitrateBps = 10_000_000u),
            )
        var plan by mutableStateOf(
            samplePlaybackPlan().copy(
                mediaSourceId = "src-4k",
                resumePositionMs = 45_000UL,
                bitrateOptions = bitrateOptions,
                mediaVersions = listOf(sampleMediaVersions().first()),
            ),
        )
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = { events.add(it) },
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(qualityLabel).requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(qualityLabel).assertIsDisplayed()
        composeRule.onNodeWithText(versionLabel).assertDoesNotExist()
        composeRule.onNodeWithText(originalLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            plan =
                plan.copy(
                    playSessionId = "session-multi-v",
                    mediaVersions = sampleMediaVersions(),
                )
        }
        composeRule.waitForIdle()
        prepareReadyPlayingMedia(controllerRef, durationMs = 3_600_000L, positionMs = 45_000L)
        events.clear()

        composeRule.onNodeWithContentDescription(qualityLabel).requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(versionAndQualityLabel).assertIsDisplayed()
        composeRule.onNodeWithText(versionLabel).assertIsDisplayed()
        composeRule.onNodeWithText(qualityLabel).assertIsDisplayed()
        composeRule.onNodeWithText("Arrival - 4K HDR").assertIsFocused().assertIsSelected()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 4K HDR").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 1080p SDR").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(originalLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 1080p SDR").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        val reload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
        assertEquals("src-1080p", reload.mediaSourceId)
        assertTrue(reload.positionMs >= 45_000L)
        assertNull(reload.audioStreamIndex)
        assertNull(reload.subtitleSelection)
        assertFalse(reload.persistBitrate)
        assertEquals(1u, reload.previousAudioStreamIndex)
        assertEquals(SubtitleSelection.Off, reload.previousSubtitleSelection)
    }

    @Test
    fun playerQualityPickerKeepsVersionHeaderAndFirstVersionVisibleWhenSecondVersionIsActive() {
        val qualityLabel = composeRule.activity.getString(R.string.player_quality)
        val versionLabel = composeRule.activity.getString(R.string.player_version)
        val versionAndQualityLabel = composeRule.activity.getString(R.string.player_version_and_quality)
        val fullBitrateLadder =
            listOf(
                BitrateOption(maxBitrateBps = null),
                BitrateOption(maxBitrateBps = 40_000_000u),
                BitrateOption(maxBitrateBps = 20_000_000u),
                BitrateOption(maxBitrateBps = 15_000_000u),
                BitrateOption(maxBitrateBps = 10_000_000u),
                BitrateOption(maxBitrateBps = 8_000_000u),
                BitrateOption(maxBitrateBps = 4_000_000u),
                BitrateOption(maxBitrateBps = 2_000_000u),
                BitrateOption(maxBitrateBps = 1_000_000u),
            )
        val plan =
            samplePlaybackPlan().copy(
                mediaSourceId = "src-1080p",
                bitrateOptions = fullBitrateLadder,
                mediaVersions = sampleMediaVersions(),
            )

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = {},
                    )
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(qualityLabel).requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(versionAndQualityLabel).assertIsDisplayed()
        composeRule.onNodeWithText(versionLabel).assertIsDisplayed()
        composeRule.onNodeWithText("Arrival - 4K HDR").assertIsDisplayed()
        composeRule
            .onNodeWithText("Arrival - 1080p SDR")
            .assertIsDisplayed()
            .assertIsFocused()
            .assertIsSelected()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 4K HDR").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 4K HDR").assertIsFocused()
    }

    @Test
    fun tvSettingsScreenMatchFrameRateOpensPickerDispatchesAndRestoresFocusOnBack() {
        val events = mutableListOf<AppEvent>()
        var settings by mutableStateOf(DEFAULT_APP_SETTINGS)
        val playbackCategory = composeRule.activity.getString(R.string.settings_category_playback)
        val matchFrameRateLabel = composeRule.activity.getString(R.string.settings_match_frame_rate_section)
        val matchFrameRateSubtitle = composeRule.activity.getString(R.string.settings_match_frame_rate_subtitle)
        val offLabel = composeRule.activity.getString(R.string.settings_match_frame_rate_off)
        val seamlessLabel = composeRule.activity.getString(R.string.settings_match_frame_rate_seamless_only)
        val alwaysLabel = composeRule.activity.getString(R.string.settings_match_frame_rate_always)
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = session,
                        settings = settings,
                        bitrateOptions = listOf(BitrateOption(null), BitrateOption(10_000_000u)),
                        seekIntervalOptions = listOf(10u, 30u),
                        dispatch = { event ->
                            events.add(event)
                            if (event is AppEvent.SetMatchFrameRateMode) {
                                settings = settings.copy(matchFrameRateMode = event.mode)
                            }
                        },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val inOverlay = hasAnyAncestor(hasTestTag(OPTION_PICKER_OVERLAY_TEST_TAG))
        val matchFrameRateRow = composeRule.onNodeWithText(matchFrameRateLabel)
        matchFrameRateRow.assertIsDisplayed()
        composeRule.onNodeWithText(matchFrameRateSubtitle).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        matchFrameRateRow.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNode(hasText(offLabel) and inOverlay).assertIsFocused().assertIsSelected()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        matchFrameRateRow.assertIsFocused()
        assertTrue(events.isEmpty())

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(seamlessLabel) and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(alwaysLabel) and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        matchFrameRateRow.assertIsFocused()
        composeRule.onNodeWithText(alwaysLabel).assertIsDisplayed()
        assertEquals(listOf<AppEvent>(AppEvent.SetMatchFrameRateMode(MatchFrameRateMode.ALWAYS)), events)

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playbackCategory).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Rail").assertIsFocused()
    }

    @Test
    fun playerSyncAdjusterOpensFromAudioAndSubtitlePickersStepsSavesAndDismissesOnBackWithoutExiting() {
        val events = mutableListOf<AppEvent>()
        val audioLabel = composeRule.activity.getString(R.string.player_audio)
        val subtitlesLabel = composeRule.activity.getString(R.string.player_subtitles)
        val audioSyncLabel = composeRule.activity.getString(R.string.player_audio_sync)
        val subtitleSyncLabel = composeRule.activity.getString(R.string.player_subtitle_sync)
        val resetLabel = composeRule.activity.getString(R.string.sync_reset)
        val saveDefaultLabel = composeRule.activity.getString(R.string.sync_save_default)
        val inSyncLabel = composeRule.activity.getString(R.string.sync_in_sync)
        val audioDelayedLabel = composeRule.activity.getString(R.string.sync_audio_delayed)
        val subtitlesDelayedLabel = composeRule.activity.getString(R.string.sync_subtitles_delayed)
        val subtitleTrack =
            SubtitleTrack(
                index = 3u,
                title = "English SRT",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "SRT",
                codecKind = SubtitleCodec.SRT,
                isDefault = true,
                isForced = false,
                isText = true,
                delivery = SubtitleDelivery.EXTERNAL,
                url = "http://127.0.0.1:1/en.srt",
                mimeType = "application/x-subrip",
                directPlaySupported = true,
            )
        var plan by mutableStateOf(
            samplePlaybackPlan().copy(
                subtitleTracks = listOf(subtitleTrack),
                selectedSubtitle = SubtitleSelection.Off,
            ),
        )
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = { events.add(it) },
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                )
            }
        }
        composeRule.waitForIdle()

        val audioNode = composeRule.onNodeWithContentDescription(audioLabel)
        audioNode.requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("English").assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText(audioSyncLabel).assertIsDisplayed()
        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(audioSyncLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(SYNC_ADJUSTER_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(SYNC_ADJUSTER_STEPPER_TEST_TAG).assertIsFocused()
        composeRule.onNodeWithText("0 ms").assertIsDisplayed()
        composeRule.onNodeWithText(inSyncLabel).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(audioLabel).assertDoesNotExist()
        composeRule.onNodeWithText(saveDefaultLabel).assertDoesNotExist()

        sendKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT)
        sendKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, repeatCount = 1)
        sendKeyUp(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("+50 ms").assertIsDisplayed()
        composeRule.onNodeWithText(audioDelayedLabel).assertIsDisplayed()
        composeRule.onNodeWithText(saveDefaultLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(resetLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(saveDefaultLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertTrue(events.contains(AppEvent.SetAudioOffsetMs(50)))
        composeRule.onNodeWithText(saveDefaultLabel).assertDoesNotExist()
        composeRule.onNodeWithTag(SYNC_ADJUSTER_STEPPER_TEST_TAG).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(resetLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("0 ms").assertIsDisplayed()
        composeRule.onNodeWithText(inSyncLabel).assertIsDisplayed()
        composeRule.onNodeWithText(saveDefaultLabel).assertIsDisplayed()
        composeRule.onNodeWithTag(SYNC_ADJUSTER_STEPPER_TEST_TAG).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(SYNC_ADJUSTER_OVERLAY_TEST_TAG).assertDoesNotExist()
        assertTrue(events.none { it is AppEvent.ClosePlayback })

        composeRule.runOnIdle { controllerRef.bumpHud() }
        composeRule.waitForIdle()
        val subtitlesNode = composeRule.onNodeWithContentDescription(subtitlesLabel)
        subtitlesNode.requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(subtitleSyncLabel).assertIsDisplayed().assertIsNotEnabled()
        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            plan =
                plan.copy(
                    playSessionId = "session-sub-burned-in",
                    mode = PlaybackMode.OnlineTranscode(isHls = true),
                    subtitleTracks =
                        listOf(
                            subtitleTrack.copy(
                                delivery = SubtitleDelivery.BURNED_IN,
                                directPlaySupported = false,
                            ),
                        ),
                    selectedSubtitle = SubtitleSelection.Track(3u),
                )
        }
        composeRule.waitForIdle()

        subtitlesNode.requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(subtitleSyncLabel).assertIsDisplayed().assertIsNotEnabled()
        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            plan =
                plan.copy(
                    playSessionId = "session-sub-active",
                    mode = PlaybackMode.OnlineDirectPlay,
                    subtitleTracks = listOf(subtitleTrack),
                    selectedSubtitle = SubtitleSelection.Track(3u),
                )
        }
        composeRule.waitForIdle()

        subtitlesNode.requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("English SRT").assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(subtitleSyncLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(SYNC_ADJUSTER_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(SYNC_ADJUSTER_STEPPER_TEST_TAG).assertIsFocused()
        repeat(12) {
            sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("+1.2 s").assertIsDisplayed()
        composeRule.onNodeWithText(subtitlesDelayedLabel).assertIsDisplayed()
        composeRule.onNodeWithText(saveDefaultLabel).assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(SYNC_ADJUSTER_OVERLAY_TEST_TAG).assertDoesNotExist()
        assertTrue(events.none { it is AppEvent.ClosePlayback })

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(1, events.count { it is AppEvent.ClosePlayback })
    }

    @Test
    fun tvSettingsDefaultAudioOffsetStepsWithRepeatResetsAndReturnsToCategoryRail() {
        val events = mutableListOf<AppEvent>()
        var settings by mutableStateOf(DEFAULT_APP_SETTINGS)
        val audioCategory = composeRule.activity.getString(R.string.settings_audio_subtitles_section)
        val audioGroup = composeRule.activity.getString(R.string.settings_group_audio)
        val offsetLabel = composeRule.activity.getString(R.string.settings_default_audio_offset_label)
        val inSyncLabel = composeRule.activity.getString(R.string.sync_in_sync)
        val delayedLabel = composeRule.activity.getString(R.string.sync_audio_delayed)
        val earlierLabel = composeRule.activity.getString(R.string.sync_audio_earlier)
        val resetLabel = composeRule.activity.getString(R.string.sync_reset)
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = session,
                        settings = settings,
                        bitrateOptions = listOf(BitrateOption(null)),
                        seekIntervalOptions = listOf(10u),
                        dispatch = { event ->
                            events.add(event)
                            if (event is AppEvent.SetAudioOffsetMs) {
                                settings = settings.copy(audioOffsetMs = event.offsetMs)
                            }
                        },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                        languageSettings = LanguageSettingsState(preferences = null, isLoading = true),
                    )
                }
            }
        }
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(audioCategory).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(audioGroup).assertIsDisplayed()
        composeRule.onNodeWithText(offsetLabel).assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText("0 ms").assertIsDisplayed()
        composeRule.onNodeWithText(inSyncLabel).assertIsDisplayed()
        composeRule.onNodeWithText(resetLabel).assertDoesNotExist()

        sendKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT)
        sendKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, repeatCount = 1)
        sendKeyUp(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()

        assertEquals(50, settings.audioOffsetMs)
        composeRule.onNodeWithText("+50 ms").assertIsDisplayed()
        composeRule.onNodeWithText(delayedLabel).assertIsDisplayed()
        composeRule.onNodeWithText(resetLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(resetLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertEquals(0, settings.audioOffsetMs)
        composeRule.onNodeWithText(offsetLabel).assertIsFocused()
        composeRule.onNodeWithText(resetLabel).assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        assertEquals(-25, settings.audioOffsetMs)
        composeRule.onNodeWithText("-25 ms").assertIsDisplayed()
        composeRule.onNodeWithText(earlierLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(audioCategory).assertIsFocused()

        composeRule.runOnIdle {
            settings = settings.copy(audioOffsetMs = -5_000)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(offsetLabel).requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(offsetLabel).assertIsFocused()
        composeRule.onNodeWithText("-5.0 s").assertIsDisplayed()

        sendKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, repeatCount = 1)
        sendKeyUp(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        assertEquals(-5_000, settings.audioOffsetMs)
        composeRule.onNodeWithText(offsetLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(audioCategory).assertIsFocused()

        assertEquals(
            listOf<AppEvent>(
                AppEvent.SetAudioOffsetMs(25),
                AppEvent.SetAudioOffsetMs(50),
                AppEvent.SetAudioOffsetMs(0),
                AppEvent.SetAudioOffsetMs(-25),
            ),
            events,
        )
    }

    @Test
    fun mobileSyncAdjusterDismissesOnOutsideTapWithoutExitingPlayback() {
        val events = mutableListOf<AppEvent>()
        val plan = samplePlaybackPlan()
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = { events.add(it) },
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = false,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle { controllerRef.openSyncAdjuster(SyncAdjusterKind.Audio) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(SYNC_ADJUSTER_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(SYNC_ADJUSTER_DISMISS_SCRIM_TEST_TAG).performTouchInput {
            click(Offset(10f, 10f))
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(SYNC_ADJUSTER_OVERLAY_TEST_TAG).assertDoesNotExist()
        assertTrue(events.none { it is AppEvent.ClosePlayback })
    }

    @Test
    fun tvDetailScreenPinsHeroAtTopOnEntryAcrossGenresAndVersionsAndScrollsDownAndBackToZero() {
        val resumeLabel = composeRule.activity.getString(R.string.action_resume, "2:00")
        val startOverLabel = composeRule.activity.getString(R.string.action_start_over)
        lateinit var listState: LazyListState
        val extraCard =
            MediaCard(
                id = "ext-1",
                title = "Behind the Scenes",
                subtitle = null,
                metadata = ItemMetadata(year = null, runtimeMinutes = 14u, communityRating = null, officialRating = null),
                overview = null,
                badge = null,
                kind = MediaKind.OTHER,
                aspect = CardAspect.BACKDROP,
                clickAction = CardClickAction.PLAY,
                seriesId = null,
                seriesName = null,
                imageUrl = null,
                backdropUrl = null,
                progressFraction = null,
                canResume = false,
                isPlayed = false,
                isFavorite = false,
            )
        val similarCard = sampleSearchCard("mov-2", "Interstellar")
        val thirdVersion =
            MediaVersionOption(
                id = "src-720p",
                name = "Arrival - 720p",
                resolution = VideoResolutionTier.Hd720p,
                videoRange = null,
                videoCodec = "H264",
                container = "MP4",
                bitrateBps = 4_000_000u,
            )
        val longOverview =
            "A linguist works with the military to communicate with alien lifeforms after twelve mysterious " +
                "spacecraft appear around the world. As nations teeter on the verge of global war, she races " +
                "against time to decipher their nonlinear written language and understand the purpose of their " +
                "visit before irreversible choices are made. Along the way, her perception of memory, time, " +
                "and loss begins to shift in profound and unexpected ways."
        val richState =
            sampleDetailState().let { base ->
                base.copy(
                    itemId = "mov-scroll",
                    detail =
                        base.detail!!.copy(
                            id = "mov-scroll",
                            overview = longOverview,
                            genres = listOf("Sci-Fi", "Drama", "Mystery", "Thriller"),
                            canStartOver = true,
                            resumePositionMs = 120_000UL,
                            localTrailerId = "trl-1",
                            mediaVersions = sampleMediaVersions() + thirdVersion,
                            extras = listOf(extraCard),
                            similar = listOf(similarCard),
                        ),
                )
            }

        composeRule.setContent {
            ButterfinTheme {
                listState = rememberTvDetailListState(richState.itemId)
                TvDetailScreen(
                    state = richState,
                    dispatch = {},
                    listState = listState,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(resumeLabel).assertIsFocused()
        assertEquals(0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)
        assertTrue(composeRule.onNodeWithText("Arrival").getUnclippedBoundsInRoot().top >= 0.dp)

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Sci-Fi").assertIsFocused()
        assertEquals(0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Drama").assertIsFocused()
        assertEquals(0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Mystery").assertIsFocused()
        assertEquals(0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Drama").assertIsFocused()
        assertEquals(0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(resumeLabel).assertIsFocused()
        assertEquals(0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(startOverLabel).assertIsFocused()
        assertEquals(0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 4K HDR").assertIsFocused()
        assertEquals(0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 1080p SDR").assertIsFocused()
        assertEquals(0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 720p").assertIsFocused()
        assertEquals(0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 1080p SDR").assertIsFocused()
        assertEquals(0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 4K HDR").assertIsFocused()
        assertEquals(0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Amy Adams").assertIsFocused()
        assertTrue(listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Behind the Scenes").assertIsFocused()
        assertTrue(listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Interstellar").assertIsFocused()
        assertTrue(listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Behind the Scenes").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Amy Adams").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 4K HDR").assertIsFocused()
        assertEquals(0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)
        assertTrue(composeRule.onNodeWithText("Arrival").getUnclippedBoundsInRoot().top >= 0.dp)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 1080p SDR").assertIsFocused()
        assertEquals(0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(resumeLabel).assertIsFocused()
        assertEquals(0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)
    }

    @Test
    fun mobileSettingsDefaultAudioOffsetStepsResetsAndDispatchesUnderAudioAndSubtitles() {
        val events = mutableListOf<AppEvent>()
        var settings by mutableStateOf(DEFAULT_APP_SETTINGS)
        val audioCategory = composeRule.activity.getString(R.string.settings_audio_subtitles_section)
        val offsetLabel = composeRule.activity.getString(R.string.settings_default_audio_offset_label)
        val decreaseLabel = composeRule.activity.getString(R.string.sync_step_decrease, 25)
        val increaseLabel = composeRule.activity.getString(R.string.sync_step_increase, 25)
        val resetLabel = composeRule.activity.getString(R.string.sync_reset)
        val delayedLabel = composeRule.activity.getString(R.string.sync_audio_delayed)
        val earlierLabel = composeRule.activity.getString(R.string.sync_audio_earlier)
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )

        composeRule.setContent {
            ButterfinTheme {
                MobileSettingsScreen(
                    session = session,
                    settings = settings,
                    bitrateOptions = listOf(BitrateOption(null)),
                    seekIntervalOptions = listOf(10u),
                    dispatch = { event ->
                        events.add(event)
                        if (event is AppEvent.SetAudioOffsetMs) {
                            settings = settings.copy(audioOffsetMs = event.offsetMs)
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(audioCategory).performClick()
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("audio-group")
        composeRule.waitForIdle()

        composeRule.onNodeWithText(offsetLabel).assertIsDisplayed()
        composeRule.onNodeWithText(resetLabel).assertDoesNotExist()

        composeRule.onNode(hasText(increaseLabel) and hasClickAction()).performClick()
        composeRule.waitForIdle()
        assertEquals(25, settings.audioOffsetMs)
        composeRule.onAllNodesWithText("+25 ms").assertCountEquals(2)
        composeRule.onNodeWithText(delayedLabel).assertIsDisplayed()

        composeRule.onNode(hasText(increaseLabel) and hasClickAction()).performClick()
        composeRule.waitForIdle()
        assertEquals(50, settings.audioOffsetMs)
        composeRule.onNodeWithText("+50 ms").assertIsDisplayed()

        composeRule.onNodeWithText(resetLabel).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(0, settings.audioOffsetMs)
        composeRule.onNodeWithText(resetLabel).assertDoesNotExist()

        composeRule.onNode(hasText(decreaseLabel) and hasClickAction()).performClick()
        composeRule.waitForIdle()
        assertEquals(-25, settings.audioOffsetMs)
        composeRule.onAllNodesWithText("-25 ms").assertCountEquals(2)
        composeRule.onNodeWithText(earlierLabel).assertIsDisplayed()

        assertEquals(
            listOf<AppEvent>(
                AppEvent.SetAudioOffsetMs(25),
                AppEvent.SetAudioOffsetMs(50),
                AppEvent.SetAudioOffsetMs(0),
                AppEvent.SetAudioOffsetMs(-25),
            ),
            events,
        )
    }

    @Test
    fun mobileHomeAndFavoritesRemoveTopBarRefreshAndTriggerPullToRefresh() {
        val events = mutableListOf<AppEvent>()
        val refreshLabel = composeRule.activity.getString(R.string.action_refresh)
        val searchDesc = composeRule.activity.getString(R.string.search_title)
        val sampleCard = sampleSearchCard(id = "mov-1", title = "Arrival")
        val homeRail =
            MediaRail(
                id = "rail-latest",
                kind = RailKind.Latest(libraryId = "lib-movies", libraryName = "Movies"),
                items = listOf(sampleCard),
            )
        var readyState by mutableStateOf(
            sampleLibraryReadyState().copy(
                backStack = listOf(AppDestination.Home),
                home =
                    HomeState(
                        libraries = sampleLibraryReadyState().home.libraries,
                        rails = listOf(homeRail),
                    ),
                favorites =
                    FavoritesState(
                        feed =
                            FavoritesFeed(
                                movies = listOf(sampleCard),
                                series = emptyList(),
                                episodes = emptyList(),
                            ),
                        hasLoaded = true,
                    ),
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                MobileRoot(
                    state = AppUiState.Ready(readyState),
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(refreshLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(searchDesc).assertIsDisplayed()

        composeRule.onNodeWithTag(MOBILE_HOME_PULL_REFRESH_TEST_TAG).performTouchInput {
            swipeDown(
                startY = top + 24f,
                endY = bottom - 24f,
                durationMillis = 300L,
            )
        }
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.RefreshHome), events)

        events.clear()
        composeRule.runOnIdle {
            readyState = readyState.copy(backStack = listOf(AppDestination.Favorites))
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(refreshLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(searchDesc).assertIsDisplayed()

        composeRule.onNodeWithTag(MOBILE_FAVORITES_PULL_REFRESH_TEST_TAG).performTouchInput {
            swipeDown(
                startY = top + 24f,
                endY = bottom - 24f,
                durationMillis = 300L,
            )
        }
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.RefreshFavorites), events)

        events.clear()
        composeRule.runOnIdle {
            readyState =
                readyState.copy(
                    favorites =
                        FavoritesState(
                            error = "Unable to reach server",
                            hasLoaded = true,
                        ),
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(refreshLabel).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.RefreshFavorites), events)
    }

    @Test
    fun mobileLibraryTopBarSwitcherHandlesMultipleAndSingleLibraries() {
        val events = mutableListOf<AppEvent>()
        val switchDesc = composeRule.activity.getString(R.string.library_switch_action)
        val railDesc = composeRule.activity.getString(R.string.library_alphabet_rail_desc)
        val jumpToSDesc = composeRule.activity.getString(R.string.library_alphabet_jump_to_letter, "S")
        val moviesLib = LibrarySummary(id = "lib-movies", name = "Movies", kind = LibraryKind.MOVIES)
        val showsLib = LibrarySummary(id = "lib-shows", name = "Shows", kind = LibraryKind.TV_SHOWS)
        var readyState by mutableStateOf(
            sampleLibraryReadyState().copy(
                home = HomeState(libraries = listOf(moviesLib, showsLib)),
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                MobileRoot(
                    state = AppUiState.Ready(readyState),
                    dispatch = { event ->
                        events.add(event)
                        if (event is AppEvent.SelectNav && event.nav is NavDestination.Library) {
                            val nav = event.nav
                            readyState =
                                readyState.openLibrary(nav.libraryId, nav.name).let { opened ->
                                    opened.copy(
                                        library =
                                            opened.library!!.copy(
                                                items = listOf(sampleSearchCard(id = "show-1", title = "Andor")),
                                                totalCount = 1u,
                                                isLoading = false,
                                            ),
                                    )
                                }
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        val switcherNode = composeRule.onNodeWithContentDescription(switchDesc)
        switcherNode.assertIsDisplayed()
        assertTrue(switcherNode.getUnclippedBoundsInRoot().height >= 48.dp)
        composeRule.onNodeWithText("Shows").assertDoesNotExist()

        switcherNode.performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Shows").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals(
            listOf<AppEvent>(AppEvent.SelectNav(NavDestination.Library(showsLib.id, showsLib.name))),
            events,
        )
        composeRule.onNodeWithText("Andor").assertIsDisplayed()

        events.clear()
        val indexA = LibraryAlphabet.indexOf("A")
        val indexS = LibraryAlphabet.indexOf("S")
        composeRule.onNodeWithContentDescription(railDesc).performTouchInput {
            val startY = height * (indexA + 0.5f) / LibraryAlphabet.size.toFloat()
            val endY = height * (indexS + 0.5f) / LibraryAlphabet.size.toFloat()
            down(0, Offset(centerX, startY))
            moveTo(0, Offset(centerX, endY))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(jumpToSDesc).assertIsDisplayed()

        composeRule.onNodeWithContentDescription(railDesc).performTouchInput {
            up(0)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(jumpToSDesc).assertDoesNotExist()
        assertEquals(listOf<AppEvent>(AppEvent.LibraryJumpLetter("S")), events)

        composeRule.runOnIdle {
            readyState =
                readyState.copy(
                    home = HomeState(libraries = listOf(showsLib)),
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(switchDesc).assertDoesNotExist()
        composeRule.onNodeWithText("Shows").assertIsDisplayed()
    }

    @Test
    fun mobileLibraryCompactFilterRowAvoidsDuplicatePillsAndSupportsPullToRefresh() {
        val events = mutableListOf<AppEvent>()
        val unwatchedLabel = composeRule.activity.getString(R.string.library_filter_status_unwatched)
        val favoritesLabel = composeRule.activity.getString(R.string.library_filter_section_favorites)
        val watchedLabel = composeRule.activity.getString(R.string.library_filter_status_watched)
        val clearLabel = composeRule.activity.getString(R.string.action_clear)
        val unwatchedPillLabel = composeRule.activity.getString(R.string.library_active_filter_pill, unwatchedLabel)
        val favoritesPillLabel = composeRule.activity.getString(R.string.library_active_filter_pill, favoritesLabel)
        val watchedPillLabel = composeRule.activity.getString(R.string.library_active_filter_pill, watchedLabel)
        val sciFiPillLabel = composeRule.activity.getString(R.string.library_active_filter_pill, "Sci-Fi")
        val letterPillLabel = composeRule.activity.getString(R.string.library_active_filter_pill, "M")
        val filterCountLabel = composeRule.activity.getString(R.string.library_filter_button_count, 4)

        val baseReady = sampleLibraryReadyState()
        val initialFilters =
            DEFAULT_LIBRARY_FILTERS.copy(
                watchStatus = WatchStatusFilter.UNWATCHED,
                favoritesOnly = true,
                genres = listOf("Sci-Fi"),
                startsWith = "M",
            )
        var readyState by mutableStateOf(
            baseReady.copy(
                library = baseReady.library!!.copy(filters = initialFilters),
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                MobileRoot(
                    state = AppUiState.Ready(readyState),
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        val inFilterRow = hasAnyAncestor(hasTestTag(MOBILE_LIBRARY_FILTER_ROW_TEST_TAG))
        val filterTriggerNode = composeRule.onNode(inFilterRow and hasText(filterCountLabel))
        val unwatchedChipNode = composeRule.onNode(inFilterRow and hasText(unwatchedLabel))
        val favoritesChipNode = composeRule.onNode(inFilterRow and hasText(favoritesLabel))
        filterTriggerNode.assertIsDisplayed().assertIsSelected()
        unwatchedChipNode.assertIsDisplayed().assertIsSelected()
        favoritesChipNode.assertIsDisplayed().assertIsSelected()

        composeRule.onNodeWithText(unwatchedPillLabel).assertDoesNotExist()
        composeRule.onNodeWithText(favoritesPillLabel).assertDoesNotExist()

        composeRule.onNodeWithTag(MOBILE_LIBRARY_FILTER_ROW_TEST_TAG).performScrollToKey("genre-Sci-Fi")
        composeRule.waitForIdle()
        val sciFiPillNode = composeRule.onNode(inFilterRow and hasText(sciFiPillLabel))
        sciFiPillNode.assertIsDisplayed()

        val filterBounds = filterTriggerNode.getUnclippedBoundsInRoot()
        val sciFiBounds = sciFiPillNode.getUnclippedBoundsInRoot()
        assertTrue(abs((filterBounds.top - sciFiBounds.top).value) <= 1f)
        assertTrue(abs((filterBounds.bottom - sciFiBounds.bottom).value) <= 1f)
        sciFiPillNode.performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MOBILE_LIBRARY_FILTER_ROW_TEST_TAG).performScrollToKey("letter-M")
        composeRule.waitForIdle()
        composeRule.onNode(inFilterRow and hasText(letterPillLabel)).assertIsDisplayed()

        composeRule.onNodeWithTag(MOBILE_LIBRARY_FILTER_ROW_TEST_TAG).performScrollToKey("clear-all-filters")
        composeRule.waitForIdle()
        composeRule.onNode(inFilterRow and hasText(clearLabel)).assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals(
            listOf<AppEvent>(
                AppEvent.LibraryUpdateQuery(
                    sortBy = LibrarySortBy.TITLE,
                    sortOrder = SortOrder.ASCENDING,
                    filters = initialFilters.copy(genres = emptyList()),
                ),
                AppEvent.LibraryResetFilters,
            ),
            events,
        )

        composeRule.runOnIdle {
            readyState =
                readyState.copy(
                    library =
                        readyState.library!!.copy(
                            filters = DEFAULT_LIBRARY_FILTERS.copy(watchStatus = WatchStatusFilter.WATCHED),
                        ),
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MOBILE_LIBRARY_FILTER_ROW_TEST_TAG).performScrollToKey("status-WATCHED")
        composeRule.waitForIdle()
        composeRule.onNode(inFilterRow and hasText(watchedPillLabel)).assertIsDisplayed()

        events.clear()
        composeRule.onNodeWithTag(MOBILE_LIBRARY_PULL_REFRESH_TEST_TAG).performTouchInput {
            swipeDown(
                startY = top + 24f,
                endY = bottom - 24f,
                durationMillis = 300L,
            )
        }
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.RefreshLibrary), events)
    }

    @Test
    fun mobileLibraryAlphabetRailSupportsTapToggleScrubPreviewAndTightLandscape() {
        assertEquals(0, alphabetLetterIndexForOffset(-10f, 270))
        assertEquals(0, alphabetLetterIndexForOffset(0f, 270))
        assertEquals(LibraryAlphabet.indexOf("M"), alphabetLetterIndexForOffset(135f, 270))
        assertEquals(LibraryAlphabet.lastIndex, alphabetLetterIndexForOffset(270f, 270))
        assertEquals(LibraryAlphabet.lastIndex, alphabetLetterIndexForOffset(400f, 270))
        assertEquals(0, alphabetLetterIndexForOffset(50f, 0))

        val events = mutableListOf<AppEvent>()
        val railDesc = composeRule.activity.getString(R.string.library_alphabet_rail_desc)
        val jumpToSDesc = composeRule.activity.getString(R.string.library_alphabet_jump_to_letter, "S")
        var tightLandscape by mutableStateOf(false)
        var fontScaleOverride by mutableFloatStateOf(1f)
        var readyState by mutableStateOf(sampleLibraryReadyState())

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = fontScaleOverride),
            ) {
                ButterfinTheme {
                    if (tightLandscape) {
                        Box(modifier = Modifier.size(640.dp, 220.dp)) {
                            MobileLibraryScreen(
                                library = readyState.library!!,
                                dispatch = { events.add(it) },
                            )
                        }
                    } else {
                        MobileRoot(
                            state = AppUiState.Ready(readyState),
                            dispatch = { events.add(it) },
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val railBounds = composeRule.onNodeWithContentDescription(railDesc).getUnclippedBoundsInRoot()
        val thirdCardBounds = composeRule.onNodeWithText("Movie 3").getUnclippedBoundsInRoot()
        assertTrue(railBounds.left >= thirdCardBounds.right)

        composeRule.onNodeWithText("M").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.LibraryJumpLetter("M")), events)

        events.clear()
        composeRule.runOnIdle {
            readyState =
                readyState.copy(
                    library =
                        readyState.library!!.copy(
                            filters = DEFAULT_LIBRARY_FILTERS.copy(startsWith = "M"),
                        ),
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("M").assertIsSelected().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.LibraryJumpLetter("M")), events)

        events.clear()
        val indexA = LibraryAlphabet.indexOf("A")
        val indexS = LibraryAlphabet.indexOf("S")
        composeRule.onNodeWithContentDescription(railDesc).performTouchInput {
            val startY = height * (indexA + 0.5f) / LibraryAlphabet.size.toFloat()
            val endY = height * (indexS + 0.5f) / LibraryAlphabet.size.toFloat()
            down(0, Offset(centerX, startY))
            moveTo(0, Offset(centerX, endY))
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(jumpToSDesc).assertIsDisplayed()
        assertTrue(events.isEmpty())

        composeRule.onNodeWithContentDescription(railDesc).performTouchInput {
            up(0)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(jumpToSDesc).assertDoesNotExist()
        assertEquals(listOf<AppEvent>(AppEvent.LibraryJumpLetter("S")), events)

        events.clear()
        composeRule.runOnIdle {
            readyState =
                readyState.copy(
                    library =
                        readyState.library!!.copy(
                            filters = DEFAULT_LIBRARY_FILTERS.copy(startsWith = "S"),
                        ),
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(railDesc).performTouchInput {
            val startY = height * (indexA + 0.5f) / LibraryAlphabet.size.toFloat()
            val endY = height * (indexS + 0.5f) / LibraryAlphabet.size.toFloat()
            down(0, Offset(centerX, startY))
            moveTo(0, Offset(centerX, endY))
            up(0)
        }
        composeRule.waitForIdle()
        assertTrue(events.isEmpty())

        events.clear()
        composeRule.runOnIdle {
            readyState =
                readyState.copy(
                    library = readyState.library!!.copy(filters = DEFAULT_LIBRARY_FILTERS),
                )
            tightLandscape = true
        }
        composeRule.waitForIdle()

        val hashBounds = composeRule.onNodeWithText("#").getUnclippedBoundsInRoot()
        assertTrue(hashBounds.height >= 18.dp)

        composeRule.onNodeWithText("Z").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.LibraryJumpLetter("Z")), events)

        events.clear()
        composeRule.runOnIdle {
            tightLandscape = false
            fontScaleOverride = 1.6f
        }
        composeRule.waitForIdle()

        val scaledHashBounds = composeRule.onNodeWithText("#").getUnclippedBoundsInRoot()
        assertTrue(scaledHashBounds.height >= 30.dp)
        composeRule.onNodeWithText("Z").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.LibraryJumpLetter("Z")), events)
    }

    @Test
    fun tvProfilePickerPinLockBadgeKeypadRemoteDigitsErrorResetForgotAndFocusRestore() {
        val events = mutableListOf<AppEvent>()
        val lockedAlice =
            SavedAccount(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverName = "Home Jellyfin",
                serverUrl = "https://home.jf.local",
                userId = "usr-1",
                username = "Alice",
                avatarUrl = null,
                isActive = true,
                hasPin = true,
            )
        val unlockedBob =
            SavedAccount(
                accountId = "srv-1:usr-2",
                serverId = "srv-1",
                serverName = "Home Jellyfin",
                serverUrl = "https://home.jf.local",
                userId = "usr-2",
                username = "Bob",
                avatarUrl = null,
                isActive = false,
                hasPin = false,
            )
        var pickerState by mutableStateOf(
            AppUiState.ProfilePicker(
                accounts = listOf(lockedAlice, unlockedBob),
                canCancel = false,
            ),
        )
        val lockedAliceBadgeDesc = composeRule.activity.getString(R.string.profile_picker_locked_badge, "Alice")
        val incorrectError = composeRule.activity.getString(R.string.pin_error_incorrect)
        val forgotLabel = composeRule.activity.getString(R.string.pin_forgot_action)
        val clearLabel = composeRule.activity.getString(R.string.pin_key_clear)
        val zeroDots = composeRule.activity.resources.getQuantityString(R.plurals.pin_dots_progress, 4, 0, 4)
        val twoDots = composeRule.activity.resources.getQuantityString(R.plurals.pin_dots_progress, 4, 2, 4)

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = pickerState,
                    dispatch = { event ->
                        events.add(event)
                        when (event) {
                            is AppEvent.SelectProfile -> {
                                val target = pickerState.accounts.firstOrNull { it.accountId == event.accountId }
                                if (target?.hasPin == true) {
                                    pickerState = pickerState.copy(pinPrompt = ProfilePinPrompt(account = target))
                                }
                            }

                            AppEvent.DismissProfilePin -> {
                                pickerState = pickerState.copy(pinPrompt = null)
                            }

                            else -> Unit
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule
            .onNodeWithTag("$TV_PROFILE_LOCK_BADGE_TAG_PREFIX${lockedAlice.accountId}", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithContentDescription(lockedAliceBadgeDesc, useUnmergedTree = true).assertIsDisplayed()
        composeRule
            .onNodeWithTag("$TV_PROFILE_LOCK_BADGE_TAG_PREFIX${unlockedBob.accountId}", useUnmergedTree = true)
            .assertDoesNotExist()
        composeRule.onNodeWithText("Alice").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        val inOverlay = hasAnyAncestor(hasTestTag(TV_PIN_OVERLAY_TEST_TAG))
        composeRule.onNodeWithTag(TV_PIN_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNode(hasText("1") and inOverlay).assertIsFocused()

        sendKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 1)
        sendKeyUp(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(zeroDots).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNode(hasText("1") and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNode(hasText("1") and inOverlay).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNode(hasText("2") and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_3)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DEL)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TV_PIN_DOTS_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(twoDots).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_4)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_5)
        composeRule.waitForIdle()
        assertEquals(
            listOf<AppEvent>(
                AppEvent.SelectProfile(lockedAlice.accountId),
                AppEvent.SubmitProfilePin(lockedAlice.accountId, "1245"),
            ),
            events,
        )

        composeRule.runOnIdle {
            pickerState =
                pickerState.copy(
                    pinPrompt =
                        pickerState.pinPrompt?.copy(
                            error = incorrectError,
                            errorNonce = 1,
                        ),
                )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(incorrectError).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(zeroDots).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_7)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(incorrectError).assertDoesNotExist()
        sendKey(KeyEvent.KEYCODE_8)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(twoDots).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        repeat(3) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNode(hasText(clearLabel) and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(zeroDots).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNode(hasText("0") and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(forgotLabel) and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(AppEvent.RecoverForgottenPin(lockedAlice.accountId), events.last())

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TV_PIN_OVERLAY_TEST_TAG).assertDoesNotExist()
        assertEquals(AppEvent.DismissProfilePin, events.last())
        composeRule.onNodeWithText("Alice").assertIsFocused()
    }

    @Test
    fun tvSettingsProfilePinSetChangeRemoveAndFocusRestoration() {
        val events = mutableListOf<AppEvent>()
        var session by mutableStateOf(
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            ),
        )
        var accountPin by mutableStateOf<AccountPinState?>(null)
        val accountCategory = composeRule.activity.getString(R.string.settings_category_account)
        val setPinLabel = composeRule.activity.getString(R.string.settings_set_profile_pin)
        val changePinLabel = composeRule.activity.getString(R.string.settings_change_pin)
        val removePinLabel = composeRule.activity.getString(R.string.settings_remove_pin)
        val newPinTitle = composeRule.activity.getString(R.string.pin_change_new_title)
        val confirmPinTitle = composeRule.activity.getString(R.string.pin_confirm_title)
        val forgotLabel = composeRule.activity.getString(R.string.pin_forgot_action)
        val zeroDots = composeRule.activity.resources.getQuantityString(R.plurals.pin_dots_progress, 4, 0, 4)

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = session,
                        settings = DEFAULT_APP_SETTINGS,
                        bitrateOptions = listOf(BitrateOption(null)),
                        seekIntervalOptions = listOf(10u),
                        dispatch = { event ->
                            events.add(event)
                            when (event) {
                                is AppEvent.StartAccountPinFlow -> {
                                    accountPin =
                                        AccountPinState(
                                            flow = event.flow,
                                            step =
                                                when (event.flow) {
                                                    AccountPinFlow.Set -> AccountPinStep.EnterNew

                                                    AccountPinFlow.Change,
                                                    AccountPinFlow.Remove,
                                                    -> AccountPinStep.VerifyCurrent
                                                },
                                        )
                                }

                                is AppEvent.SubmitAccountPin -> {
                                    val current = accountPin
                                    if (current != null) {
                                        when (current.step) {
                                            AccountPinStep.VerifyCurrent -> {
                                                if (current.flow == AccountPinFlow.Change) {
                                                    accountPin = current.copy(step = AccountPinStep.EnterNew)
                                                } else {
                                                    session = session.copy(hasPin = false)
                                                    accountPin = null
                                                }
                                            }

                                            AccountPinStep.EnterNew -> {
                                                accountPin = current.copy(step = AccountPinStep.ConfirmNew(event.pin))
                                            }

                                            is AccountPinStep.ConfirmNew -> {
                                                session = session.copy(hasPin = true)
                                                accountPin = null
                                            }
                                        }
                                    }
                                }

                                AppEvent.DismissAccountPinFlow -> {
                                    accountPin = null
                                }

                                else -> Unit
                            }
                        },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                        accountPin = accountPin,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        repeat(3) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(accountCategory).assertIsFocused()
        composeRule.mainClock.advanceTimeBy(TV_SETTINGS_CATEGORY_DEBOUNCE_MS + 20L)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(setPinLabel).assertIsDisplayed()
        composeRule.onNodeWithText(changePinLabel).assertDoesNotExist()
        composeRule.onNodeWithText(removePinLabel).assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        repeat(4) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(setPinLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        val inOverlay = hasAnyAncestor(hasTestTag(TV_PIN_OVERLAY_TEST_TAG))
        composeRule.onNodeWithTag(TV_PIN_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText(forgotLabel).assertDoesNotExist()

        for (code in listOf(KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4)) {
            sendKey(code)
            composeRule.waitForIdle()
        }

        composeRule.onNodeWithText(confirmPinTitle).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(zeroDots).assertIsDisplayed()

        for (code in listOf(KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4)) {
            sendKey(code)
            composeRule.waitForIdle()
        }

        composeRule.onNodeWithTag(TV_PIN_OVERLAY_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithText(setPinLabel).assertDoesNotExist()
        composeRule.onNodeWithText(changePinLabel).assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText(removePinLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TV_PIN_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNode(hasText("1") and inOverlay).assertIsFocused()
        repeat(4) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNode(hasText(forgotLabel) and inOverlay).assertIsFocused()

        for (code in listOf(KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4)) {
            sendKey(code)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(newPinTitle).assertIsDisplayed()
        composeRule.onNodeWithText(forgotLabel).assertDoesNotExist()
        composeRule.onNode(hasText("1") and inOverlay).assertIsFocused()

        for (code in listOf(KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_8)) {
            sendKey(code)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(confirmPinTitle).assertIsDisplayed()
        assertEquals(AppEvent.SubmitAccountPin("5678"), events.last())

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TV_PIN_OVERLAY_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithText(changePinLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(removePinLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TV_PIN_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText(forgotLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TV_PIN_OVERLAY_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithText(removePinLabel).assertIsFocused()

        assertEquals(
            listOf<AppEvent>(
                AppEvent.StartAccountPinFlow(AccountPinFlow.Set),
                AppEvent.SubmitAccountPin("1234"),
                AppEvent.SubmitAccountPin("1234"),
                AppEvent.StartAccountPinFlow(AccountPinFlow.Change),
                AppEvent.SubmitAccountPin("1234"),
                AppEvent.SubmitAccountPin("5678"),
                AppEvent.DismissAccountPinFlow,
                AppEvent.StartAccountPinFlow(AccountPinFlow.Remove),
                AppEvent.DismissAccountPinFlow,
            ),
            events,
        )
    }

    @Test
    fun mobileProfilePickerPinBadgeSheetAndSettingsPinFlows() {
        val events = mutableListOf<AppEvent>()
        val lockedAlice =
            SavedAccount(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverName = "Home Jellyfin",
                serverUrl = "https://home.jf.local",
                userId = "usr-1",
                username = "Alice",
                avatarUrl = null,
                isActive = true,
                hasPin = true,
            )
        val unlockedBob =
            SavedAccount(
                accountId = "srv-1:usr-2",
                serverId = "srv-1",
                serverName = "Home Jellyfin",
                serverUrl = "https://home.jf.local",
                userId = "usr-2",
                username = "Bob",
                avatarUrl = null,
                isActive = false,
                hasPin = false,
            )
        var pickerState by mutableStateOf(
            AppUiState.ProfilePicker(
                accounts = listOf(lockedAlice, unlockedBob),
            ),
        )
        val lockedAliceBadgeDesc = composeRule.activity.getString(R.string.profile_picker_locked_badge, "Alice")
        val incorrectError = composeRule.activity.getString(R.string.pin_error_incorrect)
        val forgotLabel = composeRule.activity.getString(R.string.pin_forgot_action)
        val zeroDots = composeRule.activity.resources.getQuantityString(R.plurals.pin_dots_progress, 4, 0, 4)

        composeRule.setContent {
            ButterfinTheme {
                MobileRoot(
                    state = pickerState,
                    dispatch = { event ->
                        events.add(event)
                        when (event) {
                            is AppEvent.SelectProfile -> {
                                if (event.accountId == lockedAlice.accountId) {
                                    pickerState = pickerState.copy(pinPrompt = ProfilePinPrompt(account = lockedAlice))
                                }
                            }

                            AppEvent.DismissProfilePin -> {
                                pickerState = pickerState.copy(pinPrompt = null)
                            }

                            else -> Unit
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule
            .onNodeWithTag("$MOBILE_PROFILE_LOCK_BADGE_TAG_PREFIX${lockedAlice.accountId}", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithContentDescription(lockedAliceBadgeDesc, useUnmergedTree = true).assertIsDisplayed()
        composeRule
            .onNodeWithTag("$MOBILE_PROFILE_LOCK_BADGE_TAG_PREFIX${unlockedBob.accountId}", useUnmergedTree = true)
            .assertDoesNotExist()

        composeRule.onNodeWithText("Alice").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_PIN_SHEET_TEST_TAG).assertIsDisplayed()

        val inSheet = hasAnyAncestor(hasTestTag(MOBILE_PIN_SHEET_TEST_TAG))
        for (digit in listOf("9", "0", "4", "2")) {
            composeRule.onNode(hasText(digit) and inSheet).performClick()
            composeRule.waitForIdle()
        }
        assertEquals(
            listOf<AppEvent>(
                AppEvent.SelectProfile(lockedAlice.accountId),
                AppEvent.SubmitProfilePin(lockedAlice.accountId, "9042"),
            ),
            events,
        )

        composeRule.runOnIdle {
            pickerState =
                pickerState.copy(
                    pinPrompt = pickerState.pinPrompt?.copy(isVerifying = true),
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MOBILE_PIN_SHEET_TEST_TAG).performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        val sheetDialog = ShadowDialog.getLatestDialog() as? ComponentDialog
        assertNotNull(sheetDialog)
        composeRule.runOnUiThread { sheetDialog!!.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_PIN_SHEET_TEST_TAG).assertIsDisplayed()
        assertTrue(events.none { it == AppEvent.DismissProfilePin })

        composeRule.runOnIdle {
            pickerState =
                pickerState.copy(
                    pinPrompt =
                        pickerState.pinPrompt?.copy(
                            isVerifying = false,
                            error = incorrectError,
                            errorNonce = 1,
                        ),
                )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(incorrectError).assertIsDisplayed()
        composeRule.onNodeWithTag(MOBILE_PIN_DOTS_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(zeroDots).assertIsDisplayed()

        composeRule.onNode(hasText("1") and inSheet).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(incorrectError).assertDoesNotExist()

        composeRule.onNode(hasText(forgotLabel) and inSheet).performClick()
        composeRule.waitForIdle()
        assertEquals(AppEvent.RecoverForgottenPin(lockedAlice.accountId), events.last())

        composeRule.runOnUiThread { sheetDialog!!.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
        assertEquals(AppEvent.DismissProfilePin, events.last())
        composeRule.onNodeWithTag(MOBILE_PIN_SHEET_TEST_TAG).assertDoesNotExist()
    }

    @Test
    fun mobileSettingsAccountAndServerProfilePinActions() {
        val events = mutableListOf<AppEvent>()
        val accountCategory = composeRule.activity.getString(R.string.settings_category_account)
        val setPinLabel = composeRule.activity.getString(R.string.settings_set_profile_pin)
        val changePinLabel = composeRule.activity.getString(R.string.settings_change_pin)
        val removePinLabel = composeRule.activity.getString(R.string.settings_remove_pin)
        var session by mutableStateOf(
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                MobileSettingsScreen(
                    session = session,
                    settings = DEFAULT_APP_SETTINGS,
                    bitrateOptions = listOf(BitrateOption(null)),
                    seekIntervalOptions = listOf(10u),
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(accountCategory).performClick()
        composeRule.waitForIdle()

        composeRule
            .onNodeWithText(setPinLabel)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(changePinLabel).assertDoesNotExist()
        composeRule.onNodeWithText(removePinLabel).assertDoesNotExist()

        composeRule.runOnIdle {
            session = session.copy(hasPin = true)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(setPinLabel).assertDoesNotExist()
        composeRule
            .onNodeWithText(changePinLabel)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        composeRule
            .onNodeWithText(removePinLabel)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        assertEquals(
            listOf<AppEvent>(
                AppEvent.StartAccountPinFlow(AccountPinFlow.Set),
                AppEvent.StartAccountPinFlow(AccountPinFlow.Change),
                AppEvent.StartAccountPinFlow(AccountPinFlow.Remove),
            ),
            events,
        )
    }

    @Test
    fun accountPinColdStartMismatchAndRecoveryCancelInvariants() {
        val lockedAccount =
            SavedAccount(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverName = "Home Jellyfin",
                serverUrl = "https://home.jf.local",
                userId = "usr-1",
                username = "Alice",
                avatarUrl = null,
                isActive = true,
                hasPin = true,
            )
        val unlockedAccount =
            SavedAccount(
                accountId = "srv-1:usr-2",
                serverId = "srv-1",
                serverName = "Home Jellyfin",
                serverUrl = "https://home.jf.local",
                userId = "usr-2",
                username = "Bob",
                avatarUrl = null,
                isActive = false,
                hasPin = false,
            )
        val savedServer =
            SavedServer(
                serverId = "srv-1",
                serverName = "Home Jellyfin",
                serverUrl = "https://home.jf.local",
                localUrl = "https://home.jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
            )
        val lockedSession =
            SessionSummary(
                accountId = lockedAccount.accountId,
                serverId = lockedAccount.serverId,
                serverUrl = lockedAccount.serverUrl,
                localUrl = lockedAccount.serverUrl,
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = lockedAccount.serverName,
                userId = lockedAccount.userId,
                username = lockedAccount.username,
                avatarUrl = null,
                hasPin = true,
            )
        val unlockedSession =
            lockedSession.copy(
                accountId = unlockedAccount.accountId,
                userId = unlockedAccount.userId,
                username = unlockedAccount.username,
                hasPin = false,
            )

        val gatedColdStart =
            resolveColdStartUiState(
                accounts = listOf(lockedAccount, unlockedAccount),
                servers = listOf(savedServer),
                session = lockedSession,
                settings = DEFAULT_APP_SETTINGS.copy(startupBehavior = StartupBehavior.AUTO_SIGN_IN_LAST_USER),
            )
        assertTrue(gatedColdStart is AppUiState.ProfilePicker)
        val gatedPicker = gatedColdStart as AppUiState.ProfilePicker
        assertFalse(gatedPicker.canCancel)
        assertEquals(lockedAccount, gatedPicker.pinPrompt?.account)

        val unlockedColdStart =
            resolveColdStartUiState(
                accounts = listOf(lockedAccount, unlockedAccount),
                servers = listOf(savedServer),
                session = unlockedSession,
                settings = DEFAULT_APP_SETTINGS.copy(startupBehavior = StartupBehavior.AUTO_SIGN_IN_LAST_USER),
            )
        assertNull(unlockedColdStart)

        val pickerColdStart =
            resolveColdStartUiState(
                accounts = listOf(lockedAccount, unlockedAccount),
                servers = listOf(savedServer),
                session = lockedSession,
                settings = DEFAULT_APP_SETTINGS.copy(startupBehavior = StartupBehavior.SHOW_PROFILE_PICKER),
            )
        assertTrue(pickerColdStart is AppUiState.ProfilePicker)
        assertNull((pickerColdStart as AppUiState.ProfilePicker).pinPrompt)

        val entered =
            resolveAccountPinStep(
                current = AccountPinState(flow = AccountPinFlow.Set, step = AccountPinStep.EnterNew),
                enteredPin = "1234",
                mismatchError = "PINs don't match",
            )
        assertEquals(
            AccountPinStepOutcome.Updated(
                AccountPinState(
                    flow = AccountPinFlow.Set,
                    step = AccountPinStep.ConfirmNew("1234"),
                    error = null,
                    errorNonce = 0,
                ),
            ),
            entered,
        )

        val mismatched =
            resolveAccountPinStep(
                current = (entered as AccountPinStepOutcome.Updated).nextState,
                enteredPin = "4321",
                mismatchError = "PINs don't match",
            )
        assertEquals(
            AccountPinStepOutcome.Updated(
                AccountPinState(
                    flow = AccountPinFlow.Set,
                    step = AccountPinStep.EnterNew,
                    error = "PINs don't match",
                    errorNonce = 1,
                ),
            ),
            mismatched,
        )

        val matched =
            resolveAccountPinStep(
                current = entered.nextState,
                enteredPin = "1234",
                mismatchError = "PINs don't match",
            )
        assertEquals(AccountPinStepOutcome.PersistPin("1234"), matched)

        val recoveryConnecting =
            AppUiState.SignIn(
                serverUrl = lockedAccount.serverUrl,
                username = lockedAccount.username,
                isConnecting = true,
                canCancelToProfiles = true,
            )
        assertTrue(canCancelSignInToProfiles(recoveryConnecting))
        assertFalse(canCancelSignInToProfiles(recoveryConnecting.copy(isSubmitting = true)))
        assertFalse(canCancelSignInToProfiles(recoveryConnecting.copy(canCancelToProfiles = false)))
    }

    @Test
    fun tvLeftRailSearchAboveHomeDispatchesOpenSearchAndPreservesFocusInvariants() {
        val events = mutableListOf<AppEvent>()
        var exitCalls = 0
        val searchLabel = composeRule.activity.getString(R.string.search_title)
        val homeLabel = composeRule.activity.getString(R.string.nav_home)
        val favoritesLabel = composeRule.activity.getString(R.string.nav_favorites)
        val settingsLabel = composeRule.activity.getString(R.string.settings_title)
        val switchProfileDesc = composeRule.activity.getString(R.string.nav_switch_profile, "alice")
        val searchTriggerLabel = composeRule.activity.getString(R.string.search_trigger_all)
        val homeCard = sampleSearchCard("home-1", "Dune").copy(aspect = CardAspect.BACKDROP)
        val base = sampleLibraryReadyState()
        val ready =
            base.copy(
                backStack = listOf(AppDestination.Home),
                home =
                    base.home.copy(
                        rails =
                            listOf(
                                MediaRail(
                                    id = "continue-watching",
                                    kind = RailKind.ContinueWatching,
                                    items = listOf(homeCard),
                                ),
                            ),
                    ),
            )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(ready),
                    dispatch = { events.add(it) },
                    onExitApp = { exitCalls += 1 },
                )
            }
        }
        composeRule.waitForIdle()

        val cardNode = composeRule.onNode(hasContentDescription("Dune") and isFocusable())
        cardNode.assertIsFocused()
        composeRule.onNodeWithText(searchTriggerLabel).assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(homeLabel).filterToOne(isFocusable()).assertIsFocused()
        assertEquals(0, exitCalls)

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(searchLabel).filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.OpenSearch(SearchScope.ALL)), events)

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(homeLabel).filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(favoritesLabel).filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Movies").filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Shows").filterToOne(isFocusable()).assertIsFocused()

        val profileRailNode = composeRule.onNodeWithContentDescription(switchProfileDesc)
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        profileRailNode.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(settingsLabel).filterToOne(isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        profileRailNode.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(
            listOf<AppEvent>(
                AppEvent.OpenSearch(SearchScope.ALL),
                AppEvent.OpenProfilePicker,
            ),
            events,
        )

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        cardNode.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(homeLabel).filterToOne(isFocusable()).assertIsFocused()
        assertEquals(0, exitCalls)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(1, exitCalls)
    }

    @Test
    fun tvHomeRendersUnifiedContinueWatchingBadgesAndTitleOnlyPosters() {
        val continueWatchingTitle = composeRule.activity.getString(R.string.rail_continue_watching)
        val latestMoviesTitle = composeRule.activity.getString(R.string.rail_latest_in, "Movies")
        val nextUpLabel = composeRule.activity.getString(R.string.badge_next_up)
        val remainingLabel =
            composeRule.activity.getString(
                R.string.badge_remaining,
                composeRule.activity.getString(R.string.duration_minutes, 42),
            )
        val resumeMovie =
            MediaCard(
                id = "mov-dune",
                title = "Dune",
                subtitle = ItemSubtitle.Year(2021u),
                metadata = ItemMetadata(year = 2021u, runtimeMinutes = 155u, communityRating = 8.0f, officialRating = "PG-13"),
                overview = "Paul Atreides leads nomadic tribes in a battle to control the desert planet Arrakis.",
                badge = CardBadge.RemainingMinutes(42u),
                kind = MediaKind.MOVIE,
                aspect = CardAspect.BACKDROP,
                clickAction = CardClickAction.PLAY,
                seriesId = null,
                seriesName = null,
                imageUrl = null,
                backdropUrl = null,
                progressFraction = 0.45f,
                canResume = true,
                isPlayed = false,
                isFavorite = false,
            )
        val nextUpEpisode =
            MediaCard(
                id = "ep-sev-204",
                title = "Severance",
                subtitle =
                    ItemSubtitle.Episode(
                        seasonNumber = 2u,
                        episodeNumber = 4u,
                        episodeTitle = "Woe's Hollow",
                    ),
                metadata = ItemMetadata(year = 2025u, runtimeMinutes = 52u, communityRating = 8.9f, officialRating = "TV-MA"),
                overview = "The team embarks on an outdoor retreat.",
                badge = CardBadge.NextUp,
                kind = MediaKind.EPISODE,
                aspect = CardAspect.BACKDROP,
                clickAction = CardClickAction.PLAY,
                seriesId = "ser-sev",
                seriesName = "Severance",
                imageUrl = null,
                backdropUrl = null,
                progressFraction = null,
                canResume = false,
                isPlayed = false,
                isFavorite = false,
            )
        val latestMovie =
            MediaCard(
                id = "mov-contact",
                title = "Contact",
                subtitle = ItemSubtitle.Year(1997u),
                metadata = ItemMetadata(year = 1997u, runtimeMinutes = 150u, communityRating = 7.5f, officialRating = "PG"),
                overview = "Dr. Ellie Arroway discovers a signal from deep space.",
                badge = null,
                kind = MediaKind.MOVIE,
                aspect = CardAspect.POSTER,
                clickAction = CardClickAction.PLAY,
                seriesId = null,
                seriesName = null,
                imageUrl = null,
                backdropUrl = null,
                progressFraction = null,
                canResume = false,
                isPlayed = false,
                isFavorite = false,
            )
        val base = sampleLibraryReadyState()
        val ready =
            base.copy(
                backStack = listOf(AppDestination.Home),
                home =
                    base.home.copy(
                        rails =
                            listOf(
                                MediaRail(
                                    id = "continue-watching",
                                    kind = RailKind.ContinueWatching,
                                    items = listOf(resumeMovie, nextUpEpisode),
                                ),
                                MediaRail(
                                    id = "latest-movies",
                                    kind = RailKind.Latest(libraryId = "lib-movies", libraryName = "Movies"),
                                    items = listOf(latestMovie),
                                ),
                            ),
                    ),
            )

        val playedReady = ready.withItemPlayed(nextUpEpisode.id, true)
        assertNull(
            playedReady.home.rails
                .first()
                .items
                .first { it.id == nextUpEpisode.id }
                .badge,
        )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(ready),
                    dispatch = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(continueWatchingTitle).assertIsDisplayed()
        composeRule.onNodeWithText(latestMoviesTitle).assertIsDisplayed()
        composeRule.onNodeWithText(remainingLabel, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText(nextUpLabel, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("S2 E4 · Woe's Hollow", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("1997", substring = true, useUnmergedTree = true).assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()

        composeRule.onNode(hasContentDescription("Contact") and isFocusable()).assertIsFocused()
        composeRule.onNodeWithText("1997", substring = true).assertIsDisplayed()
    }

    @Test
    fun mediaArtworkPlaceholderShowsTitleOnMissingCardsAndOmitsItOnBackdrops() {
        val posterCard = sampleSearchCard("mov-1", "Arrival")
        val overlayCard =
            posterCard.copy(
                id = "ep-1",
                title = "Andor",
                kind = MediaKind.EPISODE,
                aspect = CardAspect.BACKDROP,
                badge = CardBadge.NextUp,
            )
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val loadingCard = posterCard.copy(imageUrl = "http://127.0.0.1:${server.localPort}/loading.webp")
            var mode by mutableStateOf("tv-poster")

            composeRule.setContent {
                ButterfinTheme {
                    when (mode) {
                        "tv-poster" -> {
                            TvMediaCard(
                                card = posterCard,
                                onClick = {},
                                onLongClick = {},
                            )
                        }

                        "tv-loading" -> {
                            TvMediaCard(
                                card = loadingCard,
                                onClick = {},
                                onLongClick = {},
                            )
                        }

                        "tv-overlay" -> {
                            TvMediaCard(
                                card = overlayCard,
                                onClick = {},
                                onLongClick = {},
                                captionMode = TvCardCaptionMode.Overlay,
                            )
                        }

                        "mobile-poster" -> {
                            MobileMediaCard(
                                card = posterCard,
                                onClick = {},
                                onLongClick = {},
                            )
                        }

                        else -> {
                            TvBackdropScrim(
                                backdropUrl = null,
                                contentDescription = "Arrival",
                                modifier = Modifier.size(width = 320.dp, height = 180.dp),
                            )
                        }
                    }
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(MEDIA_ARTWORK_PLACEHOLDER_TEST_TAG, useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag(MEDIA_ARTWORK_PLACEHOLDER_TITLE_TEST_TAG, useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Arrival").assertIsDisplayed()

            composeRule.runOnIdle { mode = "tv-loading" }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(MEDIA_ARTWORK_PLACEHOLDER_TEST_TAG, useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithTag(MEDIA_ARTWORK_PLACEHOLDER_TITLE_TEST_TAG, useUnmergedTree = true).assertDoesNotExist()

            composeRule.runOnIdle { mode = "tv-overlay" }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(MEDIA_ARTWORK_PLACEHOLDER_TEST_TAG, useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag(MEDIA_ARTWORK_PLACEHOLDER_TITLE_TEST_TAG, useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithContentDescription("Andor").assertIsDisplayed()

            composeRule.runOnIdle { mode = "mobile-poster" }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(MEDIA_ARTWORK_PLACEHOLDER_TEST_TAG, useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag(MEDIA_ARTWORK_PLACEHOLDER_TITLE_TEST_TAG, useUnmergedTree = true).assertIsDisplayed()

            composeRule.runOnIdle { mode = "backdrop" }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(MEDIA_ARTWORK_PLACEHOLDER_TEST_TAG, useUnmergedTree = true).assertDoesNotExist()
            composeRule.onNodeWithTag(MEDIA_ARTWORK_PLACEHOLDER_TITLE_TEST_TAG, useUnmergedTree = true).assertDoesNotExist()
        }
    }

    @Test
    fun tvSettingsCategoryFocusDebouncesDetailAndCommitsImmediatelyOnRightOrCenter() {
        val playbackCategory = composeRule.activity.getString(R.string.settings_category_playback)
        val appearanceCategory = composeRule.activity.getString(R.string.settings_category_appearance)
        val accountCategory = composeRule.activity.getString(R.string.settings_category_account)
        val maxQualityLabel = composeRule.activity.getString(R.string.settings_max_bitrate_section)
        val accentSectionLabel = composeRule.activity.getString(R.string.settings_accent_section)
        val switchProfileLabel = composeRule.activity.getString(R.string.settings_switch_profile)
        val signOutLabel = composeRule.activity.getString(R.string.settings_sign_out)
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = session,
                        settings = DEFAULT_APP_SETTINGS,
                        bitrateOptions = listOf(BitrateOption(null)),
                        seekIntervalOptions = listOf(10u),
                        dispatch = {},
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(playbackCategory).assertIsFocused().assertIsSelected()
        composeRule.onNodeWithText(maxQualityLabel).assertIsDisplayed()

        composeRule.mainClock.autoAdvance = false
        try {
            repeat(2) {
                sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
                composeRule.mainClock.advanceTimeByFrame()
            }
            composeRule.mainClock.advanceTimeBy(50L)
            composeRule.waitForIdle()
            composeRule.onNodeWithText(appearanceCategory).assertIsFocused().assertIsSelected()
            composeRule.onNodeWithText(accentSectionLabel).assertDoesNotExist()
            composeRule.onNodeWithText(maxQualityLabel).assertIsDisplayed()

            composeRule.mainClock.advanceTimeBy(TV_SETTINGS_CATEGORY_DEBOUNCE_MS)
            composeRule.waitForIdle()
            composeRule.onNodeWithText(accentSectionLabel).assertIsDisplayed()

            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(accountCategory).assertIsFocused().assertIsSelected()
            composeRule.onNodeWithText(signOutLabel).assertDoesNotExist()

            sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
            repeat(3) {
                composeRule.mainClock.advanceTimeByFrame()
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText(switchProfileLabel).assertIsDisplayed().assertIsFocused()

            sendKey(KeyEvent.KEYCODE_BACK)
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(accountCategory).assertIsFocused()

            repeat(3) {
                sendKey(KeyEvent.KEYCODE_DPAD_UP)
                composeRule.mainClock.advanceTimeByFrame()
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText(playbackCategory).assertIsFocused().assertIsSelected()
            composeRule.onNodeWithText(maxQualityLabel).assertDoesNotExist()

            sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
            repeat(3) {
                composeRule.mainClock.advanceTimeByFrame()
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText(maxQualityLabel).assertIsDisplayed().assertIsFocused()
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun tvLibraryScreenClampsInitialFocusOnSilentShrinkAndResetsOnNonEmptyQuerySwap() {
        val baseLibrary = sampleLibraryReadyState().library!!
        var library by mutableStateOf(baseLibrary)
        val scrollMemory = TvLibraryScrollMemory()
        val railFocus = FocusRequester()
        val initialFocus = FocusRequester()

        composeRule.setContent {
            ButterfinTheme {
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvLibraryScreen(
                        library = library,
                        searchScope = SearchScope.MOVIES,
                        dispatch = {},
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                        scrollMemory = scrollMemory,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Movie 1").assertIsFocused()
        composeRule.onNodeWithContentDescription("Movie 10").requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Movie 10").assertIsFocused()
        assertEquals("mov-10", scrollMemory.focusedItemId)

        val extraPage = (13..18).map { idx -> sampleSearchCard("mov-$idx", "Movie $idx") }
        composeRule.runOnIdle {
            railFocus.requestFocus()
            library =
                library.copy(
                    items = baseLibrary.items + extraPage,
                    totalCount = 18u,
                )
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle { initialFocus.requestFocus() }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Movie 10").assertIsFocused()

        composeRule.runOnIdle {
            railFocus.requestFocus()
            library =
                library.copy(
                    items = baseLibrary.items.take(5),
                    totalCount = 5u,
                )
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle { initialFocus.requestFocus() }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Movie 1").assertIsFocused()

        composeRule.onNodeWithContentDescription("Movie 4").requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Movie 4").assertIsFocused()
        assertEquals("mov-4", scrollMemory.focusedItemId)

        composeRule.runOnIdle {
            railFocus.requestFocus()
            library =
                library.copy(
                    sortOrder = SortOrder.DESCENDING,
                    items = baseLibrary.items.take(5).reversed(),
                    totalCount = 5u,
                )
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle { initialFocus.requestFocus() }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Movie 5").assertIsFocused()
    }

    @Test
    fun mobileLibraryFilterSheetExpandsCollapsedFacetsUpdatesCountsAndAppliesDraft() {
        var appliedFilters: LibraryFilters? = null
        var resetCount = 0
        val genresLabel = composeRule.activity.getString(R.string.library_filter_section_genres)
        val genresCountOne = composeRule.activity.getString(R.string.library_filter_section_count, genresLabel, 1)
        val yearsLabel = composeRule.activity.getString(R.string.library_filter_section_years)
        val applyLabel = composeRule.activity.getString(R.string.library_filter_apply)
        val resetLabel = composeRule.activity.getString(R.string.library_filter_reset)
        val options =
            LibraryFilterOptions(
                genres = (1..30).map { "Genre $it" },
                years = (2025 downTo 2006).map { it.toUInt() },
                officialRatings = listOf("PG-13", "R"),
                tags = listOf("4k", "hdr"),
            )

        composeRule.setContent {
            ButterfinTheme {
                MobileLibraryFilterSheet(
                    filters = DEFAULT_LIBRARY_FILTERS,
                    filterOptions = options,
                    isLoadingFilterOptions = false,
                    onApply = { appliedFilters = it },
                    onReset = { resetCount += 1 },
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(genresLabel).assertIsDisplayed()
        composeRule.onNodeWithText(yearsLabel).assertIsDisplayed()
        composeRule.onNodeWithText("Genre 1").assertDoesNotExist()

        composeRule.onNodeWithText(genresLabel).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Genre 1").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Genre 1").assertIsSelected()
        composeRule.onNodeWithText(genresCountOne).assertIsDisplayed()

        composeRule.onNodeWithText(applyLabel).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("Genre 1"), appliedFilters?.genres)

        composeRule.onNodeWithText(resetLabel).performClick()
        composeRule.waitForIdle()
        assertEquals(1, resetCount)
    }

    @Test
    fun favoritesStateMemoizesDerivedSectionListsAndEffectiveTab() {
        val movieCard = sampleSearchCard("mov-1", "Arrival")
        val seriesCard = sampleSearchCard("ser-1", "Andor")
        val state =
            FavoritesState(
                feed =
                    FavoritesFeed(
                        movies = listOf(movieCard),
                        series = listOf(seriesCard),
                        episodes = emptyList(),
                    ),
                selectedTab = FavoritesSection.Episodes,
                hasLoaded = true,
            )

        assertEquals(
            listOf(FavoritesSection.All, FavoritesSection.Movies, FavoritesSection.Series),
            state.availableSections,
        )
        assertSame(state.availableSections, state.availableSections)
        assertSame(state.nonEmptySections, state.nonEmptySections)
        assertEquals(FavoritesSection.All, state.effectiveTab)

        val seriesSelected = state.copy(selectedTab = FavoritesSection.Series)
        assertEquals(FavoritesSection.Series, seriesSelected.effectiveTab)
    }

    @Test
    fun tvSettingsAccountAndServerEndpointBadgeAndEditOverlayInvariant() {
        val events = mutableListOf<AppEvent>()
        var pendingSave: AppEvent.SaveServerEndpoints? = null
        var session by mutableStateOf(
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "http://192.168.1.50:8096",
                localUrl = "http://192.168.1.50:8096",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Home Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            ),
        )
        var editor by mutableStateOf<ServerEndpointsEditorState?>(null)

        val serversCategory = composeRule.activity.getString(R.string.settings_category_servers)
        val localBadge = composeRule.activity.getString(R.string.settings_endpoint_local)
        val remoteBadge = composeRule.activity.getString(R.string.settings_endpoint_remote)
        val serverUrlsLabel = composeRule.activity.getString(R.string.settings_server_urls_label)
        val bothConfiguredLabel = composeRule.activity.getString(R.string.settings_server_urls_both_configured)
        val recheckLabel = composeRule.activity.getString(R.string.settings_server_recheck_connection)
        val verifyLabel = composeRule.activity.getString(R.string.settings_server_urls_verify_label)
        val cancelLabel = composeRule.activity.getString(R.string.action_cancel)
        val saveLabel = composeRule.activity.getString(R.string.action_save)
        val savingLabel = composeRule.activity.getString(R.string.settings_server_urls_saving)
        val mismatchMessage =
            composeRule.activity.getString(R.string.settings_server_urls_error_mismatch_named, "Other Server")

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = session,
                        settings = DEFAULT_APP_SETTINGS,
                        bitrateOptions = listOf(BitrateOption(null)),
                        seekIntervalOptions = listOf(10u),
                        dispatch = { event ->
                            events.add(event)
                            when (event) {
                                is AppEvent.EditServerEndpoints -> {
                                    editor =
                                        ServerEndpointsEditorState(
                                            serverId = session.serverId,
                                            serverName = session.serverName,
                                            localUrl = session.localUrl.orEmpty(),
                                            remoteUrl = session.remoteUrl.orEmpty(),
                                        )
                                }

                                AppEvent.DismissServerEndpointsEditor -> {
                                    editor = null
                                }

                                is AppEvent.SaveServerEndpoints -> {
                                    if (event.remoteUrl.contains("wrong")) {
                                        editor = editor?.copy(error = mismatchMessage)
                                    } else {
                                        pendingSave = event
                                        editor = editor?.copy(isSaving = true, error = null)
                                    }
                                }

                                else -> Unit
                            }
                        },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                        serverEndpointsEditor = editor,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        repeat(4) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(serversCategory).assertIsFocused()
        composeRule.mainClock.advanceTimeBy(TV_SETTINGS_CATEGORY_DEBOUNCE_MS + 20L)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(SERVER_ENDPOINT_BADGE_TEST_TAG).assertIsDisplayed().assertTextEquals(localBadge)
        composeRule.onNodeWithText(recheckLabel).assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(serverUrlsLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(TV_SERVER_ENDPOINTS_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(SERVER_LOCAL_URL_FIELD_TEST_TAG).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SERVER_REMOTE_URL_FIELD_TEST_TAG).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SERVER_LOCAL_URL_FIELD_TEST_TAG).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TV_SERVER_ENDPOINTS_OVERLAY_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithText(serverUrlsLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TV_SERVER_ENDPOINTS_OVERLAY_TEST_TAG).assertIsDisplayed()

        composeRule
            .onNodeWithTag(SERVER_REMOTE_URL_FIELD_TEST_TAG)
            .performTextReplacement("https://wrong.example.com")
        composeRule.waitForIdle()
        composeRule.onNodeWithText(saveLabel).requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(mismatchMessage).assertIsDisplayed()

        composeRule
            .onNodeWithTag(SERVER_REMOTE_URL_FIELD_TEST_TAG)
            .performTextReplacement("https://jellyfin.example.com")
        composeRule.onNodeWithTag(SERVER_REMOTE_URL_FIELD_TEST_TAG).requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(verifyLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(saveLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(TV_SERVER_ENDPOINTS_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText(savingLabel).assertIsDisplayed().assertIsFocused()
        val eventsWhileSaving = events.size
        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TV_SERVER_ENDPOINTS_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText(savingLabel).assertIsFocused()
        assertEquals(eventsWhileSaving, events.size)

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(cancelLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TV_SERVER_ENDPOINTS_OVERLAY_TEST_TAG).assertIsDisplayed()
        assertEquals(eventsWhileSaving, events.size)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(savingLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(eventsWhileSaving, events.size)

        val savedEvent = checkNotNull(pendingSave)
        composeRule.runOnIdle {
            session =
                session.copy(
                    serverUrl = savedEvent.remoteUrl,
                    localUrl = savedEvent.localUrl,
                    remoteUrl = savedEvent.remoteUrl,
                    activeEndpointKind = ServerEndpointKind.REMOTE,
                )
            editor = null
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(TV_SERVER_ENDPOINTS_OVERLAY_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithText(serverUrlsLabel).assertIsFocused()
        composeRule.onNodeWithText(bothConfiguredLabel).assertIsDisplayed()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(recheckLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("servers-current")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SERVER_ENDPOINT_BADGE_TEST_TAG).assertIsDisplayed().assertTextEquals(remoteBadge)

        assertTrue(
            events.contains(
                AppEvent.SaveServerEndpoints(
                    localUrl = "http://192.168.1.50:8096",
                    remoteUrl = "https://jellyfin.example.com",
                    verifyConnectivity = false,
                ),
            ),
        )
        assertTrue(events.contains(AppEvent.RecheckServerEndpoint))
    }

    @Test
    fun mobileSettingsAccountAndServerEndpointBadgeAndEditSheetInvariant() {
        val events = mutableListOf<AppEvent>()
        var pendingSave: AppEvent.SaveServerEndpoints? = null
        var session by mutableStateOf(
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jellyfin.example.com",
                localUrl = "http://192.168.1.50:8096",
                remoteUrl = "https://jellyfin.example.com",
                activeEndpointKind = ServerEndpointKind.REMOTE,
                serverName = "Home Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            ),
        )
        var editor by mutableStateOf<ServerEndpointsEditorState?>(null)

        val serversCategory = composeRule.activity.getString(R.string.settings_category_servers)
        val localBadge = composeRule.activity.getString(R.string.settings_endpoint_local)
        val remoteBadge = composeRule.activity.getString(R.string.settings_endpoint_remote)
        val serverUrlsLabel = composeRule.activity.getString(R.string.settings_server_urls_label)
        val recheckLabel = composeRule.activity.getString(R.string.settings_server_recheck_connection)
        val cancelLabel = composeRule.activity.getString(R.string.action_cancel)
        val saveLabel = composeRule.activity.getString(R.string.action_save)
        val savingLabel = composeRule.activity.getString(R.string.settings_server_urls_saving)

        composeRule.setContent {
            ButterfinTheme {
                MobileSettingsScreen(
                    session = session,
                    settings = DEFAULT_APP_SETTINGS,
                    bitrateOptions = listOf(BitrateOption(null)),
                    seekIntervalOptions = listOf(10u),
                    dispatch = { event ->
                        events.add(event)
                        when (event) {
                            is AppEvent.EditServerEndpoints -> {
                                editor =
                                    ServerEndpointsEditorState(
                                        serverId = session.serverId,
                                        serverName = session.serverName,
                                        localUrl = session.localUrl.orEmpty(),
                                        remoteUrl = session.remoteUrl.orEmpty(),
                                    )
                            }

                            AppEvent.DismissServerEndpointsEditor -> {
                                editor = null
                            }

                            is AppEvent.SaveServerEndpoints -> {
                                pendingSave = event
                                editor = editor?.copy(isSaving = true, error = null)
                            }

                            else -> Unit
                        }
                    },
                    serverEndpointsEditor = editor,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(serversCategory).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(SERVER_ENDPOINT_BADGE_TEST_TAG).assertIsDisplayed().assertTextEquals(remoteBadge)
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("servers-current")
        composeRule.waitForIdle()
        composeRule.onNodeWithText(recheckLabel).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(serverUrlsLabel).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_SERVER_ENDPOINTS_SHEET_TEST_TAG).assertIsDisplayed()

        composeRule
            .onNodeWithTag(SERVER_LOCAL_URL_FIELD_TEST_TAG)
            .performTextReplacement("http://192.168.1.99:8096")
        composeRule.waitForIdle()
        composeRule.onNodeWithText(saveLabel).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MOBILE_SERVER_ENDPOINTS_SHEET_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText(cancelLabel).assertIsNotEnabled()
        composeRule.onNodeWithText(savingLabel).assertIsNotEnabled()
        composeRule.onNodeWithTag(MOBILE_SERVER_ENDPOINTS_SHEET_TEST_TAG).performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        val sheetDialog = ShadowDialog.getLatestDialog() as? ComponentDialog
        assertNotNull(sheetDialog)
        composeRule.runOnUiThread { sheetDialog!!.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_SERVER_ENDPOINTS_SHEET_TEST_TAG).assertIsDisplayed()
        assertTrue(events.none { it == AppEvent.DismissServerEndpointsEditor })

        val savedEvent = checkNotNull(pendingSave)
        composeRule.runOnIdle {
            session =
                session.copy(
                    serverUrl = savedEvent.localUrl,
                    localUrl = savedEvent.localUrl,
                    remoteUrl = savedEvent.remoteUrl,
                    activeEndpointKind = ServerEndpointKind.LOCAL,
                )
            editor = null
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MOBILE_SERVER_ENDPOINTS_SHEET_TEST_TAG).assertDoesNotExist()
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("servers-current")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SERVER_ENDPOINT_BADGE_TEST_TAG).assertIsDisplayed().assertTextEquals(localBadge)
        assertTrue(events.contains(AppEvent.RecheckServerEndpoint))
        assertTrue(
            events.contains(
                AppEvent.SaveServerEndpoints(
                    localUrl = "http://192.168.1.99:8096",
                    remoteUrl = "https://jellyfin.example.com",
                    verifyConnectivity = true,
                ),
            ),
        )
    }

    @Test
    fun mobileSignInAndSettingsManageSavedServersAndLocalNetworkPermission() {
        val events = mutableListOf<AppEvent>()
        val homeServer =
            SavedServer(
                serverId = "srv-1",
                serverName = "Home Jellyfin",
                serverUrl = "http://192.168.1.50:8096",
                localUrl = "http://192.168.1.50:8096",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
            )
        val remoteServer =
            SavedServer(
                serverId = "srv-2",
                serverName = "Friend Server",
                serverUrl = "https://friend.example.com",
                localUrl = null,
                remoteUrl = "https://friend.example.com",
                activeEndpointKind = ServerEndpointKind.REMOTE,
            )
        var uiState by mutableStateOf<AppUiState>(
            AppUiState.SignIn(
                savedServers = listOf(homeServer, remoteServer),
                localNetworkPermission = LocalNetworkPermissionStatus.Denied,
            ),
        )

        val allowLocalLabel = composeRule.activity.getString(R.string.sign_in_allow_local_network)
        val removeFriendDesc = composeRule.activity.getString(R.string.sign_in_remove_server, "Friend Server")
        val removeLabel = composeRule.activity.getString(R.string.action_remove)

        composeRule.setContent {
            ButterfinTheme {
                MobileRoot(
                    state = uiState,
                    dispatch = { event -> events.add(event) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(allowLocalLabel).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(removeFriendDesc).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(removeLabel).performClick()
        composeRule.waitForIdle()

        assertEquals(
            listOf<AppEvent>(
                AppEvent.RequestLocalNetworkPermission,
                AppEvent.RemoveServer("srv-2"),
            ),
            events,
        )
    }

    @Test
    fun tvSettingsServersCategoryManagesSavedServersAndSignInRemovesSavedServer() {
        val events = mutableListOf<AppEvent>()
        val homeServer =
            SavedServer(
                serverId = "srv-1",
                serverName = "Home Jellyfin",
                serverUrl = "http://192.168.1.50:8096",
                localUrl = "http://192.168.1.50:8096",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
            )
        val friendServer =
            SavedServer(
                serverId = "srv-2",
                serverName = "Friend Server",
                serverUrl = "https://friend.example.com",
                localUrl = null,
                remoteUrl = "https://friend.example.com",
                activeEndpointKind = ServerEndpointKind.REMOTE,
            )
        val session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "http://192.168.1.50:8096",
                localUrl = "http://192.168.1.50:8096",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Home Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            )
        val serversCategory = composeRule.activity.getString(R.string.settings_category_servers)
        val editAddressesLabel = composeRule.activity.getString(R.string.settings_server_edit_addresses)
        val removeServerLabel = composeRule.activity.getString(R.string.server_action_remove)
        val removeLabel = composeRule.activity.getString(R.string.action_remove)
        val addServerLabel = composeRule.activity.getString(R.string.settings_add_server)

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                Row {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .focusRequester(railFocus)
                                .focusable()
                                .semantics { contentDescription = "Rail" },
                    )
                    TvSettingsScreen(
                        session = session,
                        settings = DEFAULT_APP_SETTINGS,
                        bitrateOptions = listOf(BitrateOption(null)),
                        seekIntervalOptions = listOf(10u),
                        savedServers = listOf(homeServer, friendServer),
                        localNetworkPermission = LocalNetworkPermissionStatus.Denied,
                        dispatch = { events.add(it) },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        repeat(4) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(serversCategory).assertIsFocused()
        composeRule.mainClock.advanceTimeBy(TV_SETTINGS_CATEGORY_DEBOUNCE_MS + 20L)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Friend Server").requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(editAddressesLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Friend Server").requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(removeServerLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(removeLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(addServerLabel).requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertEquals(
            listOf<AppEvent>(
                AppEvent.EditServerEndpoints("srv-2"),
                AppEvent.RemoveServer("srv-2"),
                AppEvent.OpenAddServer,
            ),
            events,
        )
    }

    @Test
    fun tvSignInLongPressSavedServerRemovesServerAfterConfirmation() {
        val events = mutableListOf<AppEvent>()
        val saved =
            SavedServer(
                serverId = "srv-2",
                serverName = "Friend Server",
                serverUrl = "https://friend.example.com",
                localUrl = null,
                remoteUrl = "https://friend.example.com",
                activeEndpointKind = ServerEndpointKind.REMOTE,
            )
        val allowLocalLabel = composeRule.activity.getString(R.string.sign_in_allow_local_network)
        val connectLabel = composeRule.activity.getString(R.string.sign_in_connect)
        val removeServerLabel = composeRule.activity.getString(R.string.server_action_remove)
        val removeLabel = composeRule.activity.getString(R.string.action_remove)
        var signInState by mutableStateOf(
            AppUiState.SignIn(
                savedServers = listOf(saved),
                localNetworkPermission = LocalNetworkPermissionStatus.Denied,
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = signInState,
                    dispatch = { event ->
                        events.add(event)
                        if (event is AppEvent.RemoveServer) {
                            signInState = signInState.copy(removingServerId = event.serverId)
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(allowLocalLabel).assertIsDisplayed()
        composeRule.onNodeWithText("Friend Server").performSemanticsAction(SemanticsActions.OnLongClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TV_SIGN_IN_SERVER_MENU_TEST_TAG).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(removeServerLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(removeLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            signInState = signInState.copy(savedServers = emptyList(), removingServerId = null)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(connectLabel).assertIsFocused()
        assertEquals(listOf<AppEvent>(AppEvent.RemoveServer("srv-2")), events)
    }
}

private fun sampleMediaVersions(): List<MediaVersionOption> =
    listOf(
        MediaVersionOption(
            id = "src-4k",
            name = "Arrival - 4K HDR",
            resolution = VideoResolutionTier.Uhd4k,
            videoRange = "HDR10",
            videoCodec = "HEVC",
            container = "MKV",
            bitrateBps = 24_500_000u,
        ),
        MediaVersionOption(
            id = "src-1080p",
            name = "Arrival - 1080p SDR",
            resolution = VideoResolutionTier.Hd1080p,
            videoRange = null,
            videoCodec = "H264",
            container = "MP4",
            bitrateBps = 8_000_000u,
        ),
    )

private fun samplePlaybackPlan(): PlaybackPlan =
    PlaybackPlan(
        itemId = "mov-1",
        mediaSourceId = "src-1",
        playSessionId = "session-1",
        title = "Harry Potter",
        subtitle = null,
        streamUrl = "http://127.0.0.1:1/video.mkv",
        authHeader = "MediaBrowser Token=\"test\"",
        mode = PlaybackMode.OnlineDirectPlay,
        resumePositionMs = 0UL,
        durationMs = 7_200_000UL,
        audioTracks =
            listOf(
                AudioTrack(
                    index = 1u,
                    title = "English",
                    language = "ENG",
                    normalizedLanguage = "en",
                    codec = "AAC",
                    codecKind = AudioCodec.AAC,
                    channels = 2u,
                    channelLayout = "stereo",
                    isDefault = true,
                ),
                AudioTrack(
                    index = 2u,
                    title = "German",
                    language = "GER",
                    normalizedLanguage = "de",
                    codec = "AAC",
                    codecKind = AudioCodec.AAC,
                    channels = 2u,
                    channelLayout = "stereo",
                    isDefault = false,
                ),
            ),
        subtitleTracks = emptyList(),
        previousEpisode = null,
        nextEpisode = null,
        selectedAudioIndex = 1u,
        selectedSubtitle = SubtitleSelection.Off,
        maxBitrateBps = null,
        bitrateOptions = emptyList(),
        mediaVersions = emptyList(),
        mediaInfo =
            MediaStreamInfo(
                container = "MKV",
                sourceBitrateBps = 8_000_000u,
                videoCodec = "H264",
                videoWidth = 1920u,
                videoHeight = 1080u,
                videoFps = 24f,
                videoRange = null,
                audioCodec = "AAC",
                audioChannels = 2u,
                audioLanguage = "ENG",
            ),
        trickplay = null,
        chapters = emptyList(),
        segments = emptyList(),
    )

private fun sampleLibraryReadyState(): ReadyState {
    val movies = LibrarySummary(id = "lib-movies", name = "Movies", kind = LibraryKind.MOVIES)
    val shows = LibrarySummary(id = "lib-shows", name = "Shows", kind = LibraryKind.TV_SHOWS)
    val items =
        (1..12).map { idx ->
            MediaCard(
                id = "mov-$idx",
                title = "Movie $idx",
                subtitle = null,
                metadata = ItemMetadata(year = 2020u, runtimeMinutes = 120u, communityRating = null, officialRating = null),
                overview = null,
                badge = null,
                kind = MediaKind.MOVIE,
                aspect = CardAspect.POSTER,
                clickAction = CardClickAction.PLAY,
                seriesId = null,
                seriesName = null,
                imageUrl = null,
                backdropUrl = null,
                progressFraction = null,
                canResume = false,
                isPlayed = false,
                isFavorite = false,
            )
        }
    return ReadyState(
        session =
            SessionSummary(
                accountId = "srv-1:usr-1",
                serverId = "srv-1",
                serverUrl = "https://jf.local",
                localUrl = "https://jf.local",
                remoteUrl = null,
                activeEndpointKind = ServerEndpointKind.LOCAL,
                serverName = "Jellyfin",
                userId = "usr-1",
                username = "alice",
                avatarUrl = null,
                hasPin = false,
            ),
        backStack =
            listOf(
                AppDestination.Home,
                AppDestination.Library(libraryId = movies.id, name = movies.name),
            ),
        home = HomeState(libraries = listOf(movies, shows)),
        library =
            LibraryState(
                libraryId = movies.id,
                name = movies.name,
                items = items,
                totalCount = items.size.toUInt(),
            ),
    )
}

private fun sampleSeriesState(): SeriesState =
    SeriesState(
        seriesId = "series-1",
        overview =
            SeriesOverview(
                id = "series-1",
                title = "Andor",
                metadata = ItemMetadata(year = 2022u, runtimeMinutes = null, communityRating = 8.4f, officialRating = "TV-14"),
                overview = "Rebellion takes shape.",
                backdropUrl = null,
                seasons =
                    listOf(
                        SeasonSummary(id = "season-1", name = "Season 1", indexNumber = 1u, episodeCount = 2u),
                        SeasonSummary(id = "season-2", name = "Season 2", indexNumber = 2u, episodeCount = 2u),
                    ),
                selectedSeasonId = "season-1",
                focusEpisodeId = "ep-1",
                episodes =
                    listOf(
                        EpisodeItem(
                            id = "ep-1",
                            title = "Pilot",
                            seasonNumber = 1u,
                            episodeNumber = 1u,
                            metadata = ItemMetadata(year = 2022u, runtimeMinutes = 42u, communityRating = null, officialRating = null),
                            overview = "Opening chapter.",
                            imageUrl = null,
                            progressFraction = null,
                            resumePositionMs = 0UL,
                            remainingMinutes = null,
                            canResume = false,
                            isPlayed = false,
                            isFavorite = false,
                        ),
                        EpisodeItem(
                            id = "ep-2",
                            title = "Second Chapter",
                            seasonNumber = 1u,
                            episodeNumber = 2u,
                            metadata = ItemMetadata(year = 2022u, runtimeMinutes = 40u, communityRating = null, officialRating = null),
                            overview = "Follow-up chapter.",
                            imageUrl = null,
                            progressFraction = null,
                            resumePositionMs = 0UL,
                            remainingMinutes = null,
                            canResume = false,
                            isPlayed = false,
                            isFavorite = false,
                        ),
                    ),
            ),
    )

private fun sampleSearchCard(
    id: String,
    title: String,
): MediaCard =
    MediaCard(
        id = id,
        title = title,
        subtitle = null,
        metadata =
            ItemMetadata(
                year = 2016u,
                runtimeMinutes = 116u,
                communityRating = null,
                officialRating = null,
            ),
        overview = null,
        badge = null,
        kind = MediaKind.MOVIE,
        aspect = CardAspect.POSTER,
        clickAction = CardClickAction.PLAY,
        seriesId = null,
        seriesName = null,
        imageUrl = null,
        backdropUrl = null,
        progressFraction = null,
        canResume = false,
        isPlayed = false,
        isFavorite = false,
    )

private fun sampleDetailState(): DetailState =
    DetailState(
        itemId = "mov-1",
        detail =
            ItemDetail(
                id = "mov-1",
                title = "Arrival",
                subtitle = null,
                metadata = ItemMetadata(year = 2016u, runtimeMinutes = 116u, communityRating = 7.9f, officialRating = "PG-13"),
                overview = "A linguist works with the military to communicate with alien lifeforms.",
                tagline = "Why are they here?",
                genres = listOf("Sci-Fi", "Drama"),
                directors = listOf("Denis Villeneuve"),
                writers = listOf("Eric Heisserer"),
                cast =
                    listOf(
                        PersonCredit(
                            id = "act-1",
                            name = "Amy Adams",
                            role = "Louise Banks",
                            imageUrl = null,
                            initials = "AA",
                        ),
                        PersonCredit(
                            id = "act-2",
                            name = "Jeremy Renner",
                            role = "Ian Donnelly",
                            imageUrl = null,
                            initials = "JR",
                        ),
                    ),
                mediaBadges =
                    MediaBadges(
                        resolution = VideoResolutionTier.Uhd4k,
                        videoRange = "HDR10",
                        audioCodec = "EAC3",
                        audioChannels = AudioChannelLayout.Surround51,
                        hasSubtitles = true,
                    ),
                mediaVersions = emptyList(),
                kind = MediaKind.MOVIE,
                backdropUrl = null,
                posterUrl = "http://127.0.0.1:1/poster.jpg",
                seriesId = null,
                seriesName = null,
                progressFraction = null,
                canStartOver = false,
                isPlayed = false,
                isFavorite = false,
                resumePositionMs = 0UL,
                similar = emptyList(),
                extras = emptyList(),
                localTrailerId = null,
            ),
    )
