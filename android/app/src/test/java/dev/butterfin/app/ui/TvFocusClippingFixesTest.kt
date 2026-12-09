package dev.butterfin.app.ui

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.AppUiState
import dev.butterfin.app.state.DEFAULT_APP_SETTINGS
import dev.butterfin.app.state.DEFAULT_LIBRARY_FILTERS
import dev.butterfin.app.state.DetailState
import dev.butterfin.app.state.LanguageSettingsState
import dev.butterfin.app.state.LibraryScanState
import dev.butterfin.app.state.LibraryState
import dev.butterfin.app.state.ServerEndpointsEditorState
import dev.butterfin.app.state.SignInAuthMode
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.SERVER_LOCAL_URL_FIELD_TEST_TAG
import dev.butterfin.app.ui.shared.SERVER_REMOTE_URL_FIELD_TEST_TAG
import dev.butterfin.app.ui.shared.formatTimestampMs
import dev.butterfin.app.ui.tv.OPTION_PICKER_OVERLAY_TEST_TAG
import dev.butterfin.app.ui.tv.TV_PIN_OVERLAY_TEST_TAG
import dev.butterfin.app.ui.tv.TV_SERVER_ENDPOINTS_OVERLAY_TEST_TAG
import dev.butterfin.app.ui.tv.TV_SETTINGS_CATEGORY_DEBOUNCE_MS
import dev.butterfin.app.ui.tv.TvDetailScreen
import dev.butterfin.app.ui.tv.TvLibraryFilterOverlay
import dev.butterfin.app.ui.tv.TvLibraryScreen
import dev.butterfin.app.ui.tv.TvPinOverlay
import dev.butterfin.app.ui.tv.TvSettingsScreen
import dev.butterfin.app.ui.tv.TvSignInScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.butterfin_core.AudioChannelLayout
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.ItemDetail
import uniffi.butterfin_core.ItemMetadata
import uniffi.butterfin_core.LanguageOption
import uniffi.butterfin_core.LanguagePreferences
import uniffi.butterfin_core.LibraryFilterOptions
import uniffi.butterfin_core.LibraryKind
import uniffi.butterfin_core.LibrarySummary
import uniffi.butterfin_core.MediaBadges
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaVersionOption
import uniffi.butterfin_core.PersonCredit
import uniffi.butterfin_core.PublicUser
import uniffi.butterfin_core.SearchScope
import uniffi.butterfin_core.ServerConnectionInfo
import uniffi.butterfin_core.ServerEndpointKind
import uniffi.butterfin_core.ServerInfo
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.SubtitleMode
import uniffi.butterfin_core.VideoResolutionTier

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w960dp-h540dp-land-television-xhdpi")
class TvFocusClippingFixesTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun subtitleModeDescriptionsOmitModeTitlePrefixesAndRenderInTvSettings() {
        val resourcesByMode =
            SubtitleMode.entries.map { mode ->
                when (mode) {
                    SubtitleMode.DEFAULT -> {
                        R.string.settings_subtitle_mode_default to R.string.settings_subtitle_mode_desc_default
                    }

                    SubtitleMode.SMART -> {
                        R.string.settings_subtitle_mode_smart to R.string.settings_subtitle_mode_desc_smart
                    }

                    SubtitleMode.ONLY_FORCED -> {
                        R.string.settings_subtitle_mode_only_forced to R.string.settings_subtitle_mode_desc_only_forced
                    }

                    SubtitleMode.ALWAYS -> {
                        R.string.settings_subtitle_mode_always to R.string.settings_subtitle_mode_desc_always
                    }

                    SubtitleMode.NONE -> {
                        R.string.settings_subtitle_mode_none to R.string.settings_subtitle_mode_desc_none
                    }
                }
            }
        assertEquals(5, resourcesByMode.size)

        for ((labelRes, descRes) in resourcesByMode) {
            val label = composeRule.activity.getString(labelRes)
            val description = composeRule.activity.getString(descRes)
            assertTrue(description.isNotBlank())
            assertFalse(description.startsWith("$label:", ignoreCase = true))
            assertFalse(description.startsWith("$label :", ignoreCase = true))
            assertFalse(description.equals(label, ignoreCase = true))
        }

        val audioCategory = composeRule.activity.getString(R.string.settings_audio_subtitles_section)
        val subtitleModeRowLabel = composeRule.activity.getString(R.string.settings_subtitle_mode_label)
        val defaultModeDesc = composeRule.activity.getString(R.string.settings_subtitle_mode_desc_default)
        val smartModeDesc = composeRule.activity.getString(R.string.settings_subtitle_mode_desc_smart)
        val languageSettings =
            LanguageSettingsState(
                preferences =
                    LanguagePreferences(
                        audioLanguage = null,
                        subtitleLanguage = "eng",
                        subtitleMode = SubtitleMode.DEFAULT,
                        rememberAudioSelections = true,
                        rememberSubtitleSelections = true,
                    ),
                availableLanguages = listOf(LanguageOption(code = "eng", displayName = "English")),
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
                        session = sampleSession(),
                        settings = DEFAULT_APP_SETTINGS,
                        bitrateOptions = listOf(BitrateOption(null)),
                        seekIntervalOptions = listOf(10u),
                        dispatch = {},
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
        repeat(4) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(subtitleModeRowLabel).assertIsFocused()
        composeRule.onNodeWithText(defaultModeDesc).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        val inOverlay = hasAnyAncestor(hasTestTag(OPTION_PICKER_OVERLAY_TEST_TAG))
        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNode(hasText(defaultModeDesc) and inOverlay).assertIsDisplayed().assertIsFocused()
        composeRule.onNode(hasText(smartModeDesc) and inOverlay).assertIsDisplayed()
    }

    @Test
    fun busyLibraryScanSettingsRowsKeepAlignedBoundsAndFocusTraversal() {
        val events = mutableListOf<AppEvent>()
        val serversCategory = composeRule.activity.getString(R.string.settings_category_servers)
        val serverUrlsLabel = composeRule.activity.getString(R.string.settings_server_urls_label)
        val rescanAllLabel = composeRule.activity.getString(R.string.settings_rescan_all_libraries)
        val rescanALibraryLabel = composeRule.activity.getString(R.string.settings_rescan_a_library)
        val libraries =
            listOf(
                LibrarySummary(id = "lib-movies", name = "Movies", kind = LibraryKind.MOVIES),
                LibrarySummary(id = "lib-shows", name = "Shows", kind = LibraryKind.TV_SHOWS),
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
                        session = sampleSession(),
                        settings = DEFAULT_APP_SETTINGS,
                        bitrateOptions = listOf(BitrateOption(null)),
                        seekIntervalOptions = listOf(10u),
                        dispatch = { events.add(it) },
                        railFocus = railFocus,
                        initialFocus = initialFocus,
                        libraryScan =
                            LibraryScanState(
                                canScan = true,
                                isRunning = true,
                                progressPercent = 42.4f,
                            ),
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

        val rescanAllNode = composeRule.onNodeWithText(rescanAllLabel)
        val rescanALibraryNode = composeRule.onNodeWithText(rescanALibraryLabel)
        val serverUrlsNode = composeRule.onNodeWithText(serverUrlsLabel)

        rescanAllNode.requestFocus()
        composeRule.waitForIdle()
        rescanAllNode.assertIsDisplayed().assertIsFocused()
        rescanALibraryNode.assertIsDisplayed()
        serverUrlsNode.assertIsDisplayed()

        val rescanAllFocusedBounds = rescanAllNode.getUnclippedBoundsInRoot()
        val rescanALibraryUnfocusedBounds = rescanALibraryNode.getUnclippedBoundsInRoot()
        val serverUrlsBounds = serverUrlsNode.getUnclippedBoundsInRoot()

        assertEquals(serverUrlsBounds.left.value, rescanAllFocusedBounds.left.value, 0.5f)
        assertEquals(serverUrlsBounds.right.value, rescanAllFocusedBounds.right.value, 0.5f)
        assertEquals(rescanALibraryUnfocusedBounds.left.value, rescanAllFocusedBounds.left.value, 0.5f)
        assertEquals(rescanALibraryUnfocusedBounds.right.value, rescanAllFocusedBounds.right.value, 0.5f)

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertTrue(events.isEmpty())

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        rescanALibraryNode.assertIsFocused()

        val rescanAllUnfocusedBounds = rescanAllNode.getUnclippedBoundsInRoot()
        val rescanALibraryFocusedBounds = rescanALibraryNode.getUnclippedBoundsInRoot()
        assertEquals(rescanAllUnfocusedBounds.left.value, rescanAllFocusedBounds.left.value, 0.5f)
        assertEquals(rescanAllUnfocusedBounds.right.value, rescanAllFocusedBounds.right.value, 0.5f)
        assertEquals(rescanALibraryUnfocusedBounds.left.value, rescanALibraryFocusedBounds.left.value, 0.5f)
        assertEquals(rescanALibraryUnfocusedBounds.right.value, rescanALibraryFocusedBounds.right.value, 0.5f)

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OPTION_PICKER_OVERLAY_TEST_TAG).assertDoesNotExist()
        assertTrue(events.isEmpty())

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(serversCategory).assertIsFocused()
    }

    @Test
    fun tvServerEndpointsOverlaySavingStateKeepsDimmedControlsFocusableAndUnclipped() {
        val events = mutableListOf<AppEvent>()
        val verifyLabel = composeRule.activity.getString(R.string.settings_server_urls_verify_label)
        val saveLabel = composeRule.activity.getString(R.string.action_save)
        val savingLabel = composeRule.activity.getString(R.string.settings_server_urls_saving)
        val cancelLabel = composeRule.activity.getString(R.string.action_cancel)
        var editor by mutableStateOf<ServerEndpointsEditorState?>(
            ServerEndpointsEditorState(
                serverId = "srv-1",
                serverName = "Jellyfin",
                localUrl = "http://192.168.1.50:8096",
                remoteUrl = "https://jellyfin.example.com",
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                TvSettingsScreen(
                    session = sampleSession(),
                    settings = DEFAULT_APP_SETTINGS,
                    bitrateOptions = listOf(BitrateOption(null)),
                    seekIntervalOptions = listOf(10u),
                    serverEndpointsEditor = editor,
                    dispatch = { event ->
                        events.add(event)
                        if (event is AppEvent.SaveServerEndpoints) {
                            editor = editor?.copy(isSaving = true)
                        }
                    },
                    railFocus = railFocus,
                    initialFocus = initialFocus,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(TV_SERVER_ENDPOINTS_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(SERVER_LOCAL_URL_FIELD_TEST_TAG).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SERVER_REMOTE_URL_FIELD_TEST_TAG).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(verifyLabel).assertIsFocused().assertIsOn()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(saveLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        val eventsAtSave = events.size
        val overlayBounds = composeRule.onNodeWithTag(TV_SERVER_ENDPOINTS_OVERLAY_TEST_TAG).getUnclippedBoundsInRoot()
        val savingNode = composeRule.onNodeWithText(savingLabel).assertIsDisplayed().assertIsFocused()
        val savingBounds = savingNode.getUnclippedBoundsInRoot()
        assertTrue(savingBounds.left >= overlayBounds.left)
        assertTrue(savingBounds.right <= overlayBounds.right)
        assertTrue(savingBounds.top >= overlayBounds.top)
        assertTrue(savingBounds.bottom <= overlayBounds.bottom)

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        val cancelNode = composeRule.onNodeWithText(cancelLabel).assertIsDisplayed().assertIsFocused()
        val cancelBounds = cancelNode.getUnclippedBoundsInRoot()
        assertTrue(cancelBounds.left >= overlayBounds.left)
        assertTrue(cancelBounds.right <= savingBounds.left)

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TV_SERVER_ENDPOINTS_OVERLAY_TEST_TAG).assertIsDisplayed()
        assertEquals(eventsAtSave, events.size)

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        val verifyNode = composeRule.onNodeWithText(verifyLabel).assertIsDisplayed().assertIsFocused()
        val verifyBounds = verifyNode.getUnclippedBoundsInRoot()
        assertTrue(verifyBounds.left >= overlayBounds.left)
        assertTrue(verifyBounds.right <= overlayBounds.right)

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        verifyNode.assertIsOn()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        savingNode.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TV_SERVER_ENDPOINTS_OVERLAY_TEST_TAG).assertIsDisplayed()
        assertEquals(eventsAtSave, events.size)
    }

    @Test
    fun tvPinOverlayVerifyingStateKeepsKeypadFocusTraversalAndUnclippedBounds() {
        val submittedPins = mutableListOf<String>()
        var dismissed = false
        var forgotCalled = false
        val verifyingLabel = composeRule.activity.getString(R.string.pin_verifying)
        val backspaceDesc = composeRule.activity.getString(R.string.pin_key_backspace)
        val forgotLabel = composeRule.activity.getString(R.string.pin_forgot_action)
        val zeroDots = composeRule.activity.resources.getQuantityString(R.plurals.pin_dots_progress, 4, 0, 4)

        composeRule.setContent {
            ButterfinTheme {
                TvPinOverlay(
                    title = "Enter PIN",
                    subtitle = "Unlock Alice",
                    username = "Alice",
                    isVerifying = true,
                    onSubmitPin = { submittedPins.add(it) },
                    onDismiss = { dismissed = true },
                    onForgotPin = { forgotCalled = true },
                )
            }
        }
        composeRule.waitForIdle()

        val inOverlay = hasAnyAncestor(hasTestTag(TV_PIN_OVERLAY_TEST_TAG))
        val overlayBounds = composeRule.onNodeWithTag(TV_PIN_OVERLAY_TEST_TAG).assertIsDisplayed().getUnclippedBoundsInRoot()
        composeRule.onNodeWithText(verifyingLabel).assertIsDisplayed()

        val key1Node = composeRule.onNode(hasText("1") and inOverlay).assertIsDisplayed().assertIsFocused()
        val key1Bounds = key1Node.getUnclippedBoundsInRoot()
        assertTrue(key1Bounds.left >= overlayBounds.left + 12.dp)
        assertTrue(key1Bounds.top >= overlayBounds.top + 12.dp)

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(zeroDots).assertIsDisplayed()
        assertTrue(submittedPins.isEmpty())

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNode(hasText("2") and inOverlay).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        val key3Bounds = composeRule.onNode(hasText("3") and inOverlay).assertIsFocused().getUnclippedBoundsInRoot()
        assertTrue(key3Bounds.right <= overlayBounds.right - 12.dp)

        repeat(3) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNode(hasContentDescription(backspaceDesc) and inOverlay).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(forgotLabel) and inOverlay).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertFalse(forgotCalled)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertFalse(dismissed)
    }

    @Test
    fun tvDetailScreenActionVersionAndGenreRowsKeepScrollAxisClearanceAndFocusTraversal() {
        val events = mutableListOf<AppEvent>()
        val resumeMs = 60_000UL
        val resumeLabel = composeRule.activity.getString(R.string.action_resume, formatTimestampMs(resumeMs.toLong()))
        val startOverLabel = composeRule.activity.getString(R.string.action_start_over)
        val detailState = sampleDetailStateWithVersions(resumePositionMs = resumeMs)

        composeRule.setContent {
            ButterfinTheme {
                TvDetailScreen(
                    state = detailState,
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        val titleBounds = composeRule.onNodeWithText("Arrival").assertIsDisplayed().getUnclippedBoundsInRoot()
        val resumeNode = composeRule.onNodeWithText(resumeLabel).assertIsDisplayed().assertIsFocused()
        val startOverNode = composeRule.onNodeWithText(startOverLabel).assertIsDisplayed()
        val sciFiNode = composeRule.onNodeWithText("Sci-Fi").assertIsDisplayed()
        val version4kNode = composeRule.onNodeWithText("Arrival - 4K HDR").assertIsDisplayed()

        val actionRowBounds = findHorizontalScrollAncestorBounds(resumeNode.fetchSemanticsNode())
        val genreRowBounds = findHorizontalScrollAncestorBounds(sciFiNode.fetchSemanticsNode())
        val versionRowBounds = findHorizontalScrollAncestorBounds(version4kNode.fetchSemanticsNode())

        val resumeFocusedBounds = resumeNode.getUnclippedBoundsInRoot()
        assertTrue(resumeFocusedBounds.left >= actionRowBounds.left + 2.dp)
        assertTrue(resumeFocusedBounds.top >= actionRowBounds.top + 1.dp)

        val sciFiUnfocusedBounds = sciFiNode.getUnclippedBoundsInRoot()
        assertEquals(titleBounds.left.value, sciFiUnfocusedBounds.left.value, 0.5f)
        assertTrue(sciFiUnfocusedBounds.left - genreRowBounds.left >= 7.5.dp)
        assertTrue(sciFiUnfocusedBounds.top - genreRowBounds.top >= 3.5.dp)

        val version4kUnfocusedBounds = version4kNode.getUnclippedBoundsInRoot()
        assertEquals(titleBounds.left.value, version4kUnfocusedBounds.left.value, 0.5f)
        assertTrue(version4kUnfocusedBounds.left - versionRowBounds.left >= 9.5.dp)
        assertTrue(version4kUnfocusedBounds.top - versionRowBounds.top >= 3.5.dp)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        startOverNode.assertIsFocused()
        val resumeUnfocusedBounds = resumeNode.getUnclippedBoundsInRoot()
        assertEquals(titleBounds.left.value, resumeUnfocusedBounds.left.value, 0.5f)
        assertTrue(resumeUnfocusedBounds.left - actionRowBounds.left >= 9.5.dp)
        assertTrue(resumeUnfocusedBounds.top - actionRowBounds.top >= 5.5.dp)

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        resumeNode.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        sciFiNode.assertIsFocused()
        val sciFiFocusedBounds = sciFiNode.getUnclippedBoundsInRoot()
        assertTrue(sciFiFocusedBounds.left >= genreRowBounds.left + 2.dp)
        assertTrue(sciFiFocusedBounds.top >= genreRowBounds.top + 1.dp)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Drama").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        resumeNode.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        version4kNode.assertIsFocused()
        val version4kFocusedBounds = version4kNode.getUnclippedBoundsInRoot()
        assertTrue(version4kFocusedBounds.left >= versionRowBounds.left + 2.dp)
        assertTrue(version4kFocusedBounds.top >= versionRowBounds.top + 1.dp)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arrival - 1080p SDR").assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        resumeNode.assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(
            listOf<AppEvent>(
                AppEvent.PlayItem(
                    itemId = "mov-1",
                    resume = true,
                    mediaSourceId = "src-1080p",
                ),
            ),
            events,
        )
    }

    @Test
    fun tvDetailScreenWideLabelsKeepFlushRestingAlignmentAndUnclippedFocusedBounds() {
        val longSeriesName = "The Extraordinarily Long Science Fiction Anthology Chronicles"
        val wideVersionName = "The Extraordinarily Long Science Fiction Anthology - 4K HDR Remux Director's Cut"
        val playLabel = composeRule.activity.getString(R.string.action_play)
        val goToSeriesLabel = composeRule.activity.getString(R.string.action_go_to_series, longSeriesName)
        val episodeState =
            sampleDetailStateWithVersions(resumePositionMs = 0UL).let { base ->
                base.copy(
                    itemId = "ep-1",
                    detail =
                        base.detail!!.copy(
                            id = "ep-1",
                            title = "The Pilot Episode",
                            kind = MediaKind.EPISODE,
                            seriesId = "ser-long",
                            seriesName = longSeriesName,
                            canStartOver = false,
                            genres = listOf("Action & Adventure", "Science Fiction"),
                            mediaVersions =
                                listOf(
                                    MediaVersionOption(
                                        id = "src-wide",
                                        name = wideVersionName,
                                        resolution = VideoResolutionTier.Uhd4k,
                                        videoRange = "HDR10",
                                        videoCodec = "HEVC",
                                        container = "MKV",
                                        bitrateBps = 48_000_000u,
                                    ),
                                    MediaVersionOption(
                                        id = "src-1080p",
                                        name = "1080p SDR",
                                        resolution = VideoResolutionTier.Hd1080p,
                                        videoRange = null,
                                        videoCodec = "H264",
                                        container = "MP4",
                                        bitrateBps = 8_000_000u,
                                    ),
                                ),
                        ),
                )
            }

        composeRule.setContent {
            ButterfinTheme {
                TvDetailScreen(
                    state = episodeState,
                    dispatch = {},
                )
            }
        }
        composeRule.waitForIdle()

        val titleBounds = composeRule.onNodeWithText("The Pilot Episode").assertIsDisplayed().getUnclippedBoundsInRoot()
        val playNode = composeRule.onNodeWithText(playLabel).assertIsDisplayed().assertIsFocused()
        val goToSeriesNode = composeRule.onNodeWithText(goToSeriesLabel).assertIsDisplayed()
        val genreNode = composeRule.onNodeWithText("Action & Adventure").assertIsDisplayed()
        val versionNode = composeRule.onNodeWithText(wideVersionName).assertIsDisplayed()

        val actionRowBounds = findHorizontalScrollAncestorBounds(playNode.fetchSemanticsNode())
        val genreRowBounds = findHorizontalScrollAncestorBounds(genreNode.fetchSemanticsNode())
        val versionRowBounds = findHorizontalScrollAncestorBounds(versionNode.fetchSemanticsNode())

        val goToSeriesUnfocusedBounds = goToSeriesNode.getUnclippedBoundsInRoot()
        assertTrue(goToSeriesUnfocusedBounds.right - goToSeriesUnfocusedBounds.left <= 280.5.dp)

        val genreUnfocusedBounds = genreNode.getUnclippedBoundsInRoot()
        assertEquals(titleBounds.left.value, genreUnfocusedBounds.left.value, 0.5f)
        assertTrue(genreUnfocusedBounds.left - genreRowBounds.left >= 7.5.dp)

        val versionUnfocusedBounds = versionNode.getUnclippedBoundsInRoot()
        assertEquals(titleBounds.left.value, versionUnfocusedBounds.left.value, 0.5f)
        assertTrue(versionUnfocusedBounds.right - versionUnfocusedBounds.left <= 280.5.dp)
        assertTrue(versionUnfocusedBounds.left - versionRowBounds.left >= 9.5.dp)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        goToSeriesNode.assertIsFocused()
        val playUnfocusedBounds = playNode.getUnclippedBoundsInRoot()
        assertEquals(titleBounds.left.value, playUnfocusedBounds.left.value, 0.5f)
        val goToSeriesFocusedBounds = goToSeriesNode.getUnclippedBoundsInRoot()
        assertTrue(goToSeriesFocusedBounds.left >= actionRowBounds.left + 2.dp)
        assertTrue(goToSeriesFocusedBounds.right <= actionRowBounds.right - 2.dp)
        assertTrue(goToSeriesFocusedBounds.top >= actionRowBounds.top + 1.dp)

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        genreNode.assertIsFocused()
        val genreFocusedBounds = genreNode.getUnclippedBoundsInRoot()
        assertTrue(genreFocusedBounds.left >= genreRowBounds.left + 2.dp)
        assertTrue(genreFocusedBounds.top >= genreRowBounds.top + 1.dp)

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        playNode.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        versionNode.assertIsFocused()
        val versionFocusedBounds = versionNode.getUnclippedBoundsInRoot()
        assertTrue(versionFocusedBounds.left >= versionRowBounds.left + 2.dp)
        assertTrue(versionFocusedBounds.top >= versionRowBounds.top + 1.dp)
    }

    @Test
    fun tvLibraryActiveFilterPillsKeepFlushRestingAlignmentAndScrollAxisClearance() {
        val activePillLabel = composeRule.activity.getString(R.string.library_active_filter_pill, "Action & Adventure")
        val library =
            LibraryState(
                libraryId = "lib-movies",
                name = "Movies",
                kind = LibraryKind.MOVIES,
                filters = DEFAULT_LIBRARY_FILTERS.copy(genres = listOf("Action & Adventure")),
            )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                TvLibraryScreen(
                    library = library,
                    searchScope = SearchScope.MOVIES,
                    dispatch = {},
                    railFocus = railFocus,
                    initialFocus = initialFocus,
                )
            }
        }
        composeRule.waitForIdle()

        val titleBounds = composeRule.onNodeWithText("Movies").assertIsDisplayed().getUnclippedBoundsInRoot()
        val pillNode = composeRule.onNodeWithText(activePillLabel).assertIsDisplayed()
        val pillRowBounds = findHorizontalScrollAncestorBounds(pillNode.fetchSemanticsNode())

        val pillUnfocusedBounds = pillNode.getUnclippedBoundsInRoot()
        assertEquals(titleBounds.left.value, pillUnfocusedBounds.left.value, 0.5f)
        assertTrue(pillUnfocusedBounds.left - pillRowBounds.left >= 7.5.dp)
        assertTrue(pillUnfocusedBounds.top - pillRowBounds.top >= 3.5.dp)

        pillNode.requestFocus()
        composeRule.waitForIdle()
        pillNode.assertIsFocused()
        val pillFocusedBounds = pillNode.getUnclippedBoundsInRoot()
        assertTrue(pillFocusedBounds.left >= pillRowBounds.left + 2.dp)
        assertTrue(pillFocusedBounds.top >= pillRowBounds.top + 1.dp)
    }

    @Test
    fun tvSignInAccountPickerGridKeepsVerticalAndHorizontalClearance() {
        val signInState =
            AppUiState.SignIn(
                serverUrl = "http://192.168.1.50:8096",
                connection =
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
                        quickConnectEnabled = false,
                        publicUsers =
                            listOf(
                                PublicUser(id = "usr-1", name = "Alice", avatarUrl = null),
                                PublicUser(id = "usr-2", name = "Bob", avatarUrl = null),
                            ),
                    ),
                authMode = SignInAuthMode.Picker,
            )

        composeRule.setContent {
            ButterfinTheme {
                TvSignInScreen(
                    state = signInState,
                    dispatch = {},
                )
            }
        }
        composeRule.waitForIdle()

        val aliceNode = composeRule.onNodeWithText("Alice").assertIsDisplayed().assertIsFocused()
        val bobNode = composeRule.onNodeWithText("Bob").assertIsDisplayed()
        val gridBounds = findVerticalScrollAncestorBounds(aliceNode.fetchSemanticsNode())

        val aliceFocusedBounds = aliceNode.getUnclippedBoundsInRoot()
        val bobUnfocusedBounds = bobNode.getUnclippedBoundsInRoot()
        assertTrue(aliceFocusedBounds.left >= gridBounds.left + 2.dp)
        assertTrue(aliceFocusedBounds.top >= gridBounds.top + 2.dp)
        assertTrue(bobUnfocusedBounds.top - gridBounds.top >= 9.5.dp)

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        bobNode.assertIsFocused()
        val aliceUnfocusedBounds = aliceNode.getUnclippedBoundsInRoot()
        assertTrue(aliceUnfocusedBounds.left - gridBounds.left >= 7.5.dp)
        assertTrue(aliceUnfocusedBounds.top - gridBounds.top >= 9.5.dp)
    }

    @Test
    fun tvLibraryFilterOverlayKeepsVerticalClearanceAndFocusTraversal() {
        val statusTitle = composeRule.activity.getString(R.string.library_filter_section_status)
        val allLabel = composeRule.activity.getString(R.string.library_filter_status_all)
        val unwatchedLabel = composeRule.activity.getString(R.string.library_filter_status_unwatched)
        val resumableLabel = composeRule.activity.getString(R.string.library_filter_status_resumable)
        val favoritesOnlyLabel = composeRule.activity.getString(R.string.library_filter_favorites_only)

        composeRule.setContent {
            ButterfinTheme {
                TvLibraryFilterOverlay(
                    filters = DEFAULT_LIBRARY_FILTERS,
                    filterOptions =
                        LibraryFilterOptions(
                            genres = listOf("Sci-Fi", "Drama"),
                            years = listOf(2024u),
                            officialRatings = listOf("PG-13"),
                            tags = listOf("4k"),
                        ),
                    isLoadingFilterOptions = false,
                    onApply = {},
                    onReset = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        val statusNode = composeRule.onNodeWithText(statusTitle).assertIsDisplayed()
        val allNode = composeRule.onNodeWithText(allLabel).assertIsDisplayed().assertIsFocused()
        val favoritesOnlyNode = composeRule.onNodeWithText(favoritesOnlyLabel).assertIsDisplayed()
        val listBounds = findVerticalScrollAncestorBounds(statusNode.fetchSemanticsNode())

        val statusBounds = statusNode.getUnclippedBoundsInRoot()
        assertTrue(statusBounds.top - listBounds.top >= 5.5.dp)

        val allFocusedBounds = allNode.getUnclippedBoundsInRoot()
        assertTrue(allFocusedBounds.top >= listBounds.top + 4.dp)
        assertTrue(allFocusedBounds.bottom <= listBounds.bottom - 2.dp)

        val favoritesUnfocusedBounds = favoritesOnlyNode.getUnclippedBoundsInRoot()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(unwatchedLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(resumableLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        favoritesOnlyNode.assertIsFocused()
        val favoritesFocusedBounds = favoritesOnlyNode.getUnclippedBoundsInRoot()
        assertEquals(favoritesUnfocusedBounds.left.value, favoritesFocusedBounds.left.value, 0.5f)
        assertEquals(favoritesUnfocusedBounds.right.value, favoritesFocusedBounds.right.value, 0.5f)
    }

    private fun findHorizontalScrollAncestorBounds(node: SemanticsNode): DpRect =
        findScrollAncestorBounds(node, SemanticsProperties.HorizontalScrollAxisRange)

    private fun findVerticalScrollAncestorBounds(node: SemanticsNode): DpRect =
        findScrollAncestorBounds(node, SemanticsProperties.VerticalScrollAxisRange)

    private fun findScrollAncestorBounds(
        node: SemanticsNode,
        property: SemanticsPropertyKey<*>,
    ): DpRect {
        var current = node.parent
        while (current != null) {
            if (property in current.config) {
                val rect = current.boundsInRoot
                return with(composeRule.density) {
                    DpRect(
                        left = rect.left.toDp(),
                        top = rect.top.toDp(),
                        right = rect.right.toDp(),
                        bottom = rect.bottom.toDp(),
                    )
                }
            }
            current = current.parent
        }
        error("Expected scrollable ancestor for ${property.name}")
    }

    private fun sendKey(keyCode: Int) {
        composeRule.runOnUiThread {
            val activity = composeRule.activity
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }

    private fun sampleSession(): SessionSummary =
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

    private fun sampleDetailStateWithVersions(resumePositionMs: ULong): DetailState =
        DetailState(
            itemId = "mov-1",
            detail =
                ItemDetail(
                    id = "mov-1",
                    title = "Arrival",
                    subtitle = null,
                    metadata =
                        ItemMetadata(
                            year = 2016u,
                            runtimeMinutes = 116u,
                            communityRating = 7.9f,
                            officialRating = "PG-13",
                        ),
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
                        ),
                    mediaBadges =
                        MediaBadges(
                            resolution = VideoResolutionTier.Uhd4k,
                            videoRange = "HDR10",
                            audioCodec = "EAC3",
                            audioChannels = AudioChannelLayout.Surround51,
                            hasSubtitles = true,
                        ),
                    mediaVersions =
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
                        ),
                    kind = MediaKind.MOVIE,
                    backdropUrl = null,
                    posterUrl = "http://127.0.0.1:1/poster.jpg",
                    seriesId = null,
                    seriesName = null,
                    progressFraction = 0.25f,
                    canStartOver = true,
                    isPlayed = false,
                    isFavorite = false,
                    resumePositionMs = resumePositionMs,
                    similar = emptyList(),
                    extras = emptyList(),
                    localTrailerId = null,
                ),
        )
}
