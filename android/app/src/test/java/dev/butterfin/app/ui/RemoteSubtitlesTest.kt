package dev.butterfin.app.ui

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.requestFocus
import androidx.media3.common.util.UnstableApi
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DEFAULT_REMOTE_SUBTITLE_LANGUAGE
import dev.butterfin.app.state.DetailState
import dev.butterfin.app.state.LanguageSettingsState
import dev.butterfin.app.state.RemoteSubtitleSearchState
import dev.butterfin.app.state.RemoteSubtitleSource
import dev.butterfin.app.state.canApplyDownloadedSubtitleLocally
import dev.butterfin.app.state.canDismissRemoteSubtitleSearch
import dev.butterfin.app.state.resolveDefaultRemoteSubtitleLanguage
import dev.butterfin.app.state.selectDownloadedSubtitleTrack
import dev.butterfin.app.ui.mobile.MobileDetailScreen
import dev.butterfin.app.ui.player.PLAYER_SEARCH_SUBTITLES_ROW_TEST_TAG
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.player.PlayerPicker
import dev.butterfin.app.ui.player.PlayerScreenContent
import dev.butterfin.app.ui.player.rememberPlayerController
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.DETAIL_SUBTITLES_BUTTON_TEST_TAG
import dev.butterfin.app.ui.shared.REMOTE_SUBTITLES_LANGUAGE_BUTTON_TEST_TAG
import dev.butterfin.app.ui.shared.REMOTE_SUBTITLES_LANGUAGE_PICKER_TEST_TAG
import dev.butterfin.app.ui.shared.REMOTE_SUBTITLES_OVERLAY_TEST_TAG
import dev.butterfin.app.ui.shared.REMOTE_SUBTITLES_RESULT_TAG_PREFIX
import dev.butterfin.app.ui.shared.REMOTE_SUBTITLES_RETRY_BUTTON_TEST_TAG
import dev.butterfin.app.ui.shared.RemoteSubtitlesOverlay
import dev.butterfin.app.ui.tv.TvDetailScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.butterfin_core.ItemDetail
import uniffi.butterfin_core.ItemMetadata
import uniffi.butterfin_core.ItemSubtitle
import uniffi.butterfin_core.LanguageOption
import uniffi.butterfin_core.LanguagePreferences
import uniffi.butterfin_core.MediaBadges
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaStreamInfo
import uniffi.butterfin_core.PlaybackMode
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.RemoteSubtitleResult
import uniffi.butterfin_core.SubtitleCodec
import uniffi.butterfin_core.SubtitleDelivery
import uniffi.butterfin_core.SubtitleMode
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.SubtitleTrack

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w960dp-h540dp-land-television-xhdpi")
class RemoteSubtitlesTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun selectDownloadedSubtitleTrackPrefersAddedExternalTextThenAnyAddedThenLanguageAndForced() {
        val existingTrack = sampleSubtitleTrack(index = 2u, language = "ENG", normalized = "en", delivery = SubtitleDelivery.EMBEDDED)
        val addedEmbedded = sampleSubtitleTrack(index = 3u, language = "SPA", normalized = "es", delivery = SubtitleDelivery.EMBEDDED)
        val addedExternalBitmap =
            sampleSubtitleTrack(
                index = 4u,
                language = "SPA",
                normalized = "es",
                delivery = SubtitleDelivery.EXTERNAL,
                isText = false,
            )
        val addedExternalText =
            sampleSubtitleTrack(
                index = 5u,
                language = "SPA",
                normalized = "es",
                delivery = SubtitleDelivery.EXTERNAL,
                isText = true,
            )

        val pickedExternalText =
            selectDownloadedSubtitleTrack(
                previousTrackIndices = setOf(2u),
                updatedTracks = listOf(existingTrack, addedEmbedded, addedExternalBitmap, addedExternalText),
                searchedLanguageCode = "spa",
            )
        assertEquals(5u, pickedExternalText?.index)

        val pickedAnyAdded =
            selectDownloadedSubtitleTrack(
                previousTrackIndices = setOf(2u),
                updatedTracks = listOf(existingTrack, addedEmbedded),
                searchedLanguageCode = "eng",
            )
        assertEquals(3u, pickedAnyAdded?.index)

        val existingEnglishNormal =
            sampleSubtitleTrack(
                index = 2u,
                language = "EN",
                normalized = "en",
                isForced = false,
                delivery = SubtitleDelivery.EXTERNAL,
            )
        val existingEnglishForced =
            sampleSubtitleTrack(
                index = 3u,
                language = "EN",
                normalized = "en",
                isForced = true,
                delivery = SubtitleDelivery.EXTERNAL,
            )
        val pickedFallbackForced =
            selectDownloadedSubtitleTrack(
                previousTrackIndices = setOf(2u, 3u),
                updatedTracks = listOf(existingEnglishNormal, existingEnglishForced),
                searchedLanguageCode = "eng",
                downloadedSubtitle = sampleRemoteSubtitle(id = "sub-forced", isForced = true, language = "eng"),
            )
        assertEquals(3u, pickedFallbackForced?.index)

        val noMatch =
            selectDownloadedSubtitleTrack(
                previousTrackIndices = setOf(2u),
                updatedTracks = listOf(existingTrack),
                searchedLanguageCode = "jpn",
            )
        assertNull(noMatch)

        val frenchTrack =
            sampleSubtitleTrack(
                index = 6u,
                language = "French",
                normalized = "fr",
                delivery = SubtitleDelivery.EXTERNAL,
            )
        val germanTrack =
            sampleSubtitleTrack(
                index = 7u,
                language = "Deutsch",
                normalized = "de",
                delivery = SubtitleDelivery.EXTERNAL,
            )
        val chineseTrack =
            sampleSubtitleTrack(
                index = 8u,
                language = "Chinese",
                normalized = "zh",
                delivery = SubtitleDelivery.EXTERNAL,
            )
        val pickedFrenchViaBibliographicSearch =
            selectDownloadedSubtitleTrack(
                previousTrackIndices = setOf(6u, 7u, 8u),
                updatedTracks = listOf(frenchTrack, germanTrack, chineseTrack),
                searchedLanguageCode = "fre",
            )
        assertEquals(6u, pickedFrenchViaBibliographicSearch?.index)

        val pickedGermanViaNormalizedResult =
            selectDownloadedSubtitleTrack(
                previousTrackIndices = setOf(6u, 7u, 8u),
                updatedTracks = listOf(frenchTrack, germanTrack, chineseTrack),
                searchedLanguageCode = "eng",
                downloadedSubtitle =
                    sampleRemoteSubtitle(
                        id = "sub-ger",
                        language = "ger",
                        normalizedLanguage = "de",
                    ),
            )
        assertEquals(7u, pickedGermanViaNormalizedResult?.index)

        val pickedChineseViaBibliographicResultWithoutNormalized =
            selectDownloadedSubtitleTrack(
                previousTrackIndices = setOf(6u, 7u, 8u),
                updatedTracks = listOf(frenchTrack, germanTrack, chineseTrack),
                searchedLanguageCode = "chi",
                downloadedSubtitle =
                    sampleRemoteSubtitle(
                        id = "sub-chi",
                        language = "chi",
                        normalizedLanguage = null,
                    ),
            )
        assertEquals(8u, pickedChineseViaBibliographicResultWithoutNormalized?.index)

        val externalTextTrack =
            sampleSubtitleTrack(
                index = 9u,
                language = "ENG",
                normalized = "en",
                delivery = SubtitleDelivery.EXTERNAL,
                isText = true,
            )
        val embeddedTextTrack =
            sampleSubtitleTrack(
                index = 10u,
                language = "ENG",
                normalized = "en",
                delivery = SubtitleDelivery.EMBEDDED,
                isText = true,
            )
        val burnedInTrack =
            sampleSubtitleTrack(
                index = 11u,
                language = "ENG",
                normalized = "en",
                delivery = SubtitleDelivery.BURNED_IN,
                isText = false,
            )
        assertTrue(
            canApplyDownloadedSubtitleLocally(
                resolvedPlan =
                    samplePlaybackPlan(
                        subtitleTracks = listOf(externalTextTrack),
                        selectedSubtitle = SubtitleSelection.Off,
                        mode = PlaybackMode.OnlineDirectPlay,
                    ),
                downloadedTrack = externalTextTrack,
            ),
        )
        assertFalse(
            canApplyDownloadedSubtitleLocally(
                resolvedPlan =
                    samplePlaybackPlan(
                        subtitleTracks = listOf(burnedInTrack),
                        selectedSubtitle = SubtitleSelection.Off,
                        mode = PlaybackMode.OnlineDirectPlay,
                    ),
                downloadedTrack = burnedInTrack,
            ),
        )
        assertTrue(
            canApplyDownloadedSubtitleLocally(
                resolvedPlan =
                    samplePlaybackPlan(
                        subtitleTracks = listOf(externalTextTrack),
                        selectedSubtitle = SubtitleSelection.Off,
                        mode = PlaybackMode.OnlineTranscode(isHls = true),
                    ),
                downloadedTrack = externalTextTrack,
            ),
        )
        assertTrue(
            canApplyDownloadedSubtitleLocally(
                resolvedPlan =
                    samplePlaybackPlan(
                        subtitleTracks = listOf(existingEnglishNormal, externalTextTrack),
                        selectedSubtitle = SubtitleSelection.Track(existingEnglishNormal.index),
                        mode = PlaybackMode.OnlineTranscode(isHls = true),
                    ),
                downloadedTrack = externalTextTrack,
            ),
        )
        assertFalse(
            canApplyDownloadedSubtitleLocally(
                resolvedPlan =
                    samplePlaybackPlan(
                        subtitleTracks = listOf(burnedInTrack, externalTextTrack),
                        selectedSubtitle = SubtitleSelection.Track(burnedInTrack.index),
                        mode = PlaybackMode.OnlineTranscode(isHls = true),
                    ),
                downloadedTrack = externalTextTrack,
            ),
        )
        assertFalse(
            canApplyDownloadedSubtitleLocally(
                resolvedPlan =
                    samplePlaybackPlan(
                        subtitleTracks = listOf(embeddedTextTrack, externalTextTrack),
                        selectedSubtitle = SubtitleSelection.Track(embeddedTextTrack.index),
                        mode = PlaybackMode.OnlineTranscode(isHls = true),
                    ),
                downloadedTrack = externalTextTrack,
            ),
        )
        assertFalse(
            canApplyDownloadedSubtitleLocally(
                resolvedPlan =
                    samplePlaybackPlan(
                        subtitleTracks = listOf(embeddedTextTrack),
                        selectedSubtitle = SubtitleSelection.Off,
                        mode = PlaybackMode.OnlineTranscode(isHls = true),
                    ),
                downloadedTrack = embeddedTextTrack,
            ),
        )

        assertEquals(DEFAULT_REMOTE_SUBTITLE_LANGUAGE, resolveDefaultRemoteSubtitleLanguage(null))
        assertEquals(
            DEFAULT_REMOTE_SUBTITLE_LANGUAGE,
            resolveDefaultRemoteSubtitleLanguage(
                LanguagePreferences(
                    audioLanguage = "jpn",
                    subtitleLanguage = "   ",
                    subtitleMode = SubtitleMode.DEFAULT,
                    rememberAudioSelections = true,
                    rememberSubtitleSelections = true,
                ),
            ),
        )
        assertEquals(
            "spa",
            resolveDefaultRemoteSubtitleLanguage(
                LanguagePreferences(
                    audioLanguage = "eng",
                    subtitleLanguage = " SPA ",
                    subtitleMode = SubtitleMode.ALWAYS,
                    rememberAudioSelections = true,
                    rememberSubtitleSelections = true,
                ),
            ),
        )
        assertFalse(canDismissRemoteSubtitleSearch(null))
        assertFalse(
            canDismissRemoteSubtitleSearch(
                RemoteSubtitleSearchState(
                    itemId = "mov-1",
                    itemTitle = "Arrival",
                    languageCode = "eng",
                    downloadingSubtitleId = "sub-1",
                    source = RemoteSubtitleSource.Player,
                ),
            ),
        )
        assertTrue(
            canDismissRemoteSubtitleSearch(
                RemoteSubtitleSearchState(
                    itemId = "mov-1",
                    itemTitle = "Arrival",
                    languageCode = "eng",
                    source = RemoteSubtitleSource.Detail,
                ),
            ),
        )
    }

    @Test
    fun remoteSubtitlesOverlayRendersBadgesPermissionDeniedEmptyErrorAndBlocksBackWhileDownloading() {
        val permissionTitle = composeRule.activity.getString(R.string.remote_subtitles_permission_denied_title)
        val permissionMessage = composeRule.activity.getString(R.string.remote_subtitles_permission_denied_message)
        val emptyTitle = composeRule.activity.getString(R.string.remote_subtitles_empty_title)
        val emptyMessage = composeRule.activity.getString(R.string.remote_subtitles_empty_message)
        val hashBadge = composeRule.activity.getString(R.string.remote_subtitles_badge_hash_match)
        val forcedBadge = composeRule.activity.getString(R.string.remote_subtitles_badge_forced)
        val hiBadge = composeRule.activity.getString(R.string.remote_subtitles_badge_hi)
        val downloadingLabel = composeRule.activity.getString(R.string.remote_subtitles_downloading)
        val downloadedLabel = composeRule.activity.getString(R.string.remote_subtitles_downloaded)
        var retryCount = 0
        var dismissCount = 0
        val downloadedIds = mutableListOf<String>()
        val richResult =
            sampleRemoteSubtitle(
                id = "sub-rich",
                name = "Arrival.2016.BluRay.srt",
                isHashMatch = true,
                isForced = true,
                isHearingImpaired = true,
            )
        val altResult =
            sampleRemoteSubtitle(
                id = "sub-alt",
                name = "Arrival.2016.WebDL.srt",
            )
        var overlayState by mutableStateOf(
            RemoteSubtitleSearchState(
                itemId = "mov-1",
                itemTitle = "Arrival",
                languageCode = "eng",
                results = listOf(richResult, altResult),
                hasSearched = true,
                source = RemoteSubtitleSource.Detail,
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                RemoteSubtitlesOverlay(
                    state = overlayState,
                    languageSettings = sampleLanguageSettings(),
                    isTv = true,
                    onSelectLanguage = {},
                    onRetrySearch = { retryCount += 1 },
                    onDownload = { downloadedIds.add(it.id) },
                    onDismiss = { dismissCount += 1 },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Arrival.2016.BluRay.srt").assertIsDisplayed()
        composeRule.onNodeWithText(hashBadge).assertIsDisplayed()
        composeRule.onNodeWithText(forcedBadge).assertIsDisplayed()
        composeRule.onNodeWithText(hiBadge).assertIsDisplayed()
        composeRule.onNodeWithTag("${REMOTE_SUBTITLES_RESULT_TAG_PREFIX}sub-rich").assertIsFocused()

        composeRule.runOnIdle {
            overlayState = overlayState.copy(downloadingSubtitleId = "sub-rich")
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(downloadingLabel).assertIsDisplayed()
        composeRule.onNodeWithTag("${REMOTE_SUBTITLES_RESULT_TAG_PREFIX}sub-rich").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("${REMOTE_SUBTITLES_RESULT_TAG_PREFIX}sub-rich").assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("${REMOTE_SUBTITLES_RESULT_TAG_PREFIX}sub-rich").assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("${REMOTE_SUBTITLES_RESULT_TAG_PREFIX}sub-rich").assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertTrue(downloadedIds.isEmpty())
        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(0, dismissCount)
        composeRule.onNodeWithTag("${REMOTE_SUBTITLES_RESULT_TAG_PREFIX}sub-rich").assertIsFocused()

        composeRule.runOnIdle {
            overlayState =
                overlayState.copy(
                    downloadingSubtitleId = null,
                    statusMessage = downloadedLabel,
                )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(downloadedLabel).assertIsDisplayed()
        composeRule.onNodeWithTag("${REMOTE_SUBTITLES_RESULT_TAG_PREFIX}sub-rich").assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("${REMOTE_SUBTITLES_RESULT_TAG_PREFIX}sub-alt").assertIsFocused()

        composeRule.runOnIdle {
            overlayState =
                overlayState.copy(
                    statusMessage = null,
                    error = "download failed",
                )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("download failed").assertIsDisplayed()
        composeRule.onNodeWithTag(REMOTE_SUBTITLES_RETRY_BUTTON_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag("${REMOTE_SUBTITLES_RESULT_TAG_PREFIX}sub-alt").assertIsDisplayed()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(listOf("sub-alt"), downloadedIds)

        composeRule.runOnIdle {
            overlayState =
                overlayState.copy(
                    downloadingSubtitleId = null,
                    results = emptyList(),
                    isPermissionDenied = true,
                    error = null,
                )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(permissionTitle).assertIsDisplayed()
        composeRule.onNodeWithText(permissionMessage).assertIsDisplayed()
        composeRule.onNodeWithTag(REMOTE_SUBTITLES_RETRY_BUTTON_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(REMOTE_SUBTITLES_LANGUAGE_BUTTON_TEST_TAG).assertIsFocused()

        composeRule.runOnIdle {
            overlayState =
                overlayState.copy(
                    isPermissionDenied = false,
                    error = "provider timed out",
                )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("provider timed out").assertIsDisplayed()
        composeRule.onNodeWithTag(REMOTE_SUBTITLES_RETRY_BUTTON_TEST_TAG).assertIsDisplayed().assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(REMOTE_SUBTITLES_LANGUAGE_BUTTON_TEST_TAG).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(REMOTE_SUBTITLES_RETRY_BUTTON_TEST_TAG).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(1, retryCount)

        composeRule.runOnIdle {
            overlayState =
                overlayState.copy(
                    error = null,
                    results = emptyList(),
                    hasSearched = true,
                )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(emptyTitle).assertIsDisplayed()
        composeRule.onNodeWithText(emptyMessage).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertEquals(1, dismissCount)
    }

    @Test
    fun playerSubtitlesPickerOpensRemoteSearchAndUnwindsBackThroughLanguagePickerSubtitlesPickerAndHud() {
        val events = mutableListOf<AppEvent>()
        val subtitlesLabel = composeRule.activity.getString(R.string.player_subtitles)
        val searchSubtitlesLabel = composeRule.activity.getString(R.string.player_search_subtitles)
        val subtitleOffLabel = composeRule.activity.getString(R.string.player_subtitles_off)
        val plan =
            samplePlaybackPlan(
                subtitleTracks = listOf(sampleSubtitleTrack(index = 2u, language = "ENG", normalized = "en")),
                selectedSubtitle = SubtitleSelection.Off,
            )
        var remoteSearch by mutableStateOf<RemoteSubtitleSearchState?>(null)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = { event ->
                            events.add(event)
                            when (event) {
                                is AppEvent.OpenRemoteSubtitleSearch -> {
                                    remoteSearch =
                                        RemoteSubtitleSearchState(
                                            itemId = event.itemId,
                                            itemTitle = event.itemTitle,
                                            languageCode = "eng",
                                            results =
                                                listOf(
                                                    sampleRemoteSubtitle(id = "sub-1", name = "Dune.Exact.srt", isHashMatch = true),
                                                ),
                                            hasSearched = true,
                                            source = event.source,
                                        )
                                }

                                AppEvent.DismissRemoteSubtitleSearch -> {
                                    remoteSearch = null
                                }

                                else -> Unit
                            }
                        },
                        isRemoteSubtitleSearchOpen = remoteSearch != null,
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = false,
                    reloadError = null,
                    isTv = true,
                    remoteSubtitleSearch = remoteSearch,
                    languageSettings = sampleLanguageSettings(),
                )
            }
        }
        composeRule.waitForIdle()

        val subtitlesButton = composeRule.onNodeWithContentDescription(subtitlesLabel)
        subtitlesButton.requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(subtitleOffLabel).assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText(searchSubtitlesLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(PLAYER_SEARCH_SUBTITLES_ROW_TEST_TAG).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertEquals(
            AppEvent.OpenRemoteSubtitleSearch(
                itemId = "mov-1",
                itemTitle = "Arrival",
                source = RemoteSubtitleSource.Player,
            ),
            events.last(),
        )
        assertEquals(PlayerPicker.Subtitles, controllerRef.hudState.activePicker)
        composeRule.onNodeWithTag(REMOTE_SUBTITLES_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag("${REMOTE_SUBTITLES_RESULT_TAG_PREFIX}sub-1").assertIsFocused()

        composeRule.runOnIdle { controllerRef.hideHud() }
        composeRule.waitForIdle()
        assertTrue(controllerRef.hudState.showHud)

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        val downloadEvent = events.last() as AppEvent.DownloadRemoteSubtitle
        assertEquals("sub-1", downloadEvent.subtitleId)
        assertEquals(SubtitleSelection.Off, downloadEvent.playerSubtitleSelection)

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(REMOTE_SUBTITLES_LANGUAGE_BUTTON_TEST_TAG).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(REMOTE_SUBTITLES_LANGUAGE_PICKER_TEST_TAG).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(REMOTE_SUBTITLES_LANGUAGE_PICKER_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(REMOTE_SUBTITLES_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(REMOTE_SUBTITLES_LANGUAGE_BUTTON_TEST_TAG).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(REMOTE_SUBTITLES_OVERLAY_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(PLAYER_SEARCH_SUBTITLES_ROW_TEST_TAG).assertIsDisplayed()
        assertEquals(PlayerPicker.Subtitles, controllerRef.hudState.activePicker)

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        assertNull(controllerRef.hudState.activePicker)
        composeRule.onNodeWithContentDescription(subtitlesLabel).assertIsFocused()
        assertTrue(events.none { it is AppEvent.ClosePlayback })
    }

    @Test
    fun tvDetailShowsSubtitlesButtonOnlyForPlayableMoviesAndEpisodesAndRestoresFocusOnDismiss() {
        val events = mutableListOf<AppEvent>()
        val subtitlesLabel = composeRule.activity.getString(R.string.action_download_subtitles)
        var detailState by mutableStateOf(sampleDetailState(MediaKind.SERIES))
        var remoteSearch by mutableStateOf<RemoteSubtitleSearchState?>(null)

        composeRule.setContent {
            ButterfinTheme {
                TvDetailScreen(
                    state = detailState,
                    dispatch = { event ->
                        events.add(event)
                        when (event) {
                            is AppEvent.OpenRemoteSubtitleSearch -> {
                                remoteSearch =
                                    RemoteSubtitleSearchState(
                                        itemId = event.itemId,
                                        itemTitle = event.itemTitle,
                                        languageCode = "eng",
                                        results = listOf(sampleRemoteSubtitle(id = "sub-detail")),
                                        hasSearched = true,
                                        source = event.source,
                                    )
                            }

                            AppEvent.DismissRemoteSubtitleSearch -> {
                                remoteSearch = null
                            }

                            else -> Unit
                        }
                    },
                    remoteSubtitleSearch = remoteSearch,
                    languageSettings = sampleLanguageSettings(),
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(DETAIL_SUBTITLES_BUTTON_TEST_TAG).assertDoesNotExist()

        composeRule.runOnIdle { detailState = sampleDetailState(MediaKind.MOVIE) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(DETAIL_SUBTITLES_BUTTON_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(DETAIL_SUBTITLES_BUTTON_TEST_TAG).requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(subtitlesLabel).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(
            AppEvent.OpenRemoteSubtitleSearch(
                itemId = "mov-1",
                itemTitle = "Arrival",
                source = RemoteSubtitleSource.Detail,
            ),
            events.last(),
        )
        composeRule.onNodeWithTag(REMOTE_SUBTITLES_OVERLAY_TEST_TAG).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(REMOTE_SUBTITLES_OVERLAY_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(DETAIL_SUBTITLES_BUTTON_TEST_TAG).assertIsFocused()
    }

    @Test
    fun mobileDetailShowsDownloadSubtitlesForEpisodesHidesForSeriesAndRendersBottomSheetFlow() {
        val events = mutableListOf<AppEvent>()
        val downloadedNotice = composeRule.activity.getString(R.string.remote_subtitles_downloaded)
        var detailState by mutableStateOf(sampleDetailState(MediaKind.COLLECTION))
        var remoteSearch by mutableStateOf<RemoteSubtitleSearchState?>(null)

        composeRule.setContent {
            ButterfinTheme {
                MobileDetailScreen(
                    detailState = detailState,
                    isOpeningPlayback = false,
                    transientError = null,
                    dispatch = { event ->
                        events.add(event)
                        when (event) {
                            is AppEvent.OpenRemoteSubtitleSearch -> {
                                remoteSearch =
                                    RemoteSubtitleSearchState(
                                        itemId = event.itemId,
                                        itemTitle = event.itemTitle,
                                        languageCode = "eng",
                                        results = listOf(sampleRemoteSubtitle(id = "sub-ep")),
                                        hasSearched = true,
                                        source = event.source,
                                    )
                            }

                            is AppEvent.SearchRemoteSubtitles -> {
                                remoteSearch = remoteSearch?.copy(languageCode = event.languageCode)
                            }

                            is AppEvent.DownloadRemoteSubtitle -> {
                                remoteSearch = remoteSearch?.copy(statusMessage = downloadedNotice)
                            }

                            AppEvent.DismissRemoteSubtitleSearch -> {
                                remoteSearch = null
                            }

                            else -> Unit
                        }
                    },
                    remoteSubtitleSearch = remoteSearch,
                    languageSettings = sampleLanguageSettings(),
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(DETAIL_SUBTITLES_BUTTON_TEST_TAG).assertDoesNotExist()

        composeRule.runOnIdle { detailState = sampleDetailState(MediaKind.EPISODE) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(DETAIL_SUBTITLES_BUTTON_TEST_TAG).assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(REMOTE_SUBTITLES_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(REMOTE_SUBTITLES_LANGUAGE_BUTTON_TEST_TAG).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(REMOTE_SUBTITLES_LANGUAGE_PICKER_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("Spanish").performClick()
        composeRule.waitForIdle()
        assertEquals(AppEvent.SearchRemoteSubtitles("spa"), events.last())

        composeRule.onNodeWithTag("${REMOTE_SUBTITLES_RESULT_TAG_PREFIX}sub-ep").performClick()
        composeRule.waitForIdle()
        assertEquals(AppEvent.DownloadRemoteSubtitle("sub-ep"), events.last())
        composeRule.onNodeWithText(downloadedNotice).assertIsDisplayed()
    }

    @Test
    fun playerDownloadCarriesTranscodeFallbackAndPreservesPausedStateOnSubtitleReload() {
        val events = mutableListOf<AppEvent>()
        val initialPlan =
            samplePlaybackPlan(
                subtitleTracks = listOf(sampleSubtitleTrack(index = 2u, language = "ENG", normalized = "en")),
                selectedSubtitle = SubtitleSelection.Off,
                mode = PlaybackMode.OnlineTranscode(isHls = true),
            )
        val reloadedTrack = sampleSubtitleTrack(index = 4u, language = "SPA", normalized = "es")
        var currentPlan by mutableStateOf(initialPlan)
        var isReloading by mutableStateOf(false)
        var remoteSearch by mutableStateOf<RemoteSubtitleSearchState?>(
            RemoteSubtitleSearchState(
                itemId = initialPlan.itemId,
                itemTitle = initialPlan.title,
                languageCode = "spa",
                results = listOf(sampleRemoteSubtitle(id = "sub-es", language = "spa", normalizedLanguage = "es")),
                hasSearched = true,
                source = RemoteSubtitleSource.Player,
            ),
        )
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = currentPlan,
                        isReloading = isReloading,
                        dispatch = { events.add(it) },
                        isRemoteSubtitleSearchOpen = remoteSearch != null,
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = currentPlan,
                    controller = controller,
                    isReloading = isReloading,
                    reloadError = null,
                    isTv = true,
                    remoteSubtitleSearch = remoteSearch,
                    languageSettings = sampleLanguageSettings(),
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            controllerRef.openPicker(PlayerPicker.Subtitles)
            controllerRef.player.pause()
            controllerRef.downloadRemoteSubtitle("sub-es")
        }
        composeRule.waitForIdle()

        val downloadEvent = events.last() as AppEvent.DownloadRemoteSubtitle
        assertEquals("sub-es", downloadEvent.subtitleId)
        assertTrue(downloadEvent.forceTranscode)
        assertTrue(downloadEvent.forceSafeAudio)

        composeRule.runOnIdle { isReloading = true }
        composeRule.waitForIdle()
        assertNull(controllerRef.hudState.activePicker)

        composeRule.runOnIdle {
            currentPlan =
                initialPlan.copy(
                    playSessionId = "session-2",
                    subtitleTracks = initialPlan.subtitleTracks + reloadedTrack,
                    selectedSubtitle = SubtitleSelection.Track(reloadedTrack.index),
                    resumePositionMs = 45_000UL,
                )
            isReloading = false
            remoteSearch = null
        }
        composeRule.waitForIdle()

        assertFalse(controllerRef.player.playWhenReady)
        assertEquals(SubtitleSelection.Track(4u), controllerRef.hudState.selectedSubtitle)
        assertNull(controllerRef.hudState.activePicker)
    }

    private fun sendKey(keyCode: Int) {
        composeRule.runOnUiThread {
            val activity = composeRule.activity
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }

    private fun sampleLanguageSettings(): LanguageSettingsState =
        LanguageSettingsState(
            availableLanguages =
                listOf(
                    LanguageOption(code = "eng", displayName = "English"),
                    LanguageOption(code = "spa", displayName = "Spanish"),
                    LanguageOption(code = "jpn", displayName = "Japanese"),
                ),
        )

    private fun sampleRemoteSubtitle(
        id: String,
        name: String = "Arrival.2016.eng.srt",
        language: String? = "eng",
        normalizedLanguage: String? = "en",
        isHashMatch: Boolean = false,
        isForced: Boolean = false,
        isHearingImpaired: Boolean = false,
    ): RemoteSubtitleResult =
        RemoteSubtitleResult(
            id = id,
            name = name,
            providerName = "OpenSubtitles",
            format = "srt",
            language = language,
            normalizedLanguage = normalizedLanguage,
            downloadCount = 1_240u,
            communityRating = 9.4f,
            isHashMatch = isHashMatch,
            isForced = isForced,
            isHearingImpaired = isHearingImpaired,
        )

    private fun sampleSubtitleTrack(
        index: UInt,
        language: String,
        normalized: String,
        isForced: Boolean = false,
        isText: Boolean = true,
        delivery: SubtitleDelivery = SubtitleDelivery.EXTERNAL,
    ): SubtitleTrack =
        SubtitleTrack(
            index = index,
            title = "Subtitle $index",
            language = language,
            normalizedLanguage = normalized,
            codec = "SRT",
            codecKind = SubtitleCodec.SRT,
            mimeType = "application/x-subrip",
            url = if (delivery == SubtitleDelivery.EXTERNAL) "http://127.0.0.1:1/sub-$index.srt" else null,
            isDefault = false,
            isForced = isForced,
            isText = isText,
            directPlaySupported = isText,
            delivery = delivery,
        )

    private fun sampleDetailState(kind: MediaKind): DetailState =
        DetailState(
            itemId = "mov-1",
            detail =
                ItemDetail(
                    id = "mov-1",
                    title = "Arrival",
                    subtitle = ItemSubtitle.Year(year = 2016u),
                    metadata =
                        ItemMetadata(
                            year = 2016u,
                            runtimeMinutes = 116u,
                            communityRating = 7.9f,
                            officialRating = "PG-13",
                        ),
                    overview = "Linguist communicates with visitors.",
                    tagline = null,
                    genres = listOf("Sci-Fi"),
                    directors = listOf("Denis Villeneuve"),
                    writers = emptyList(),
                    cast = emptyList(),
                    mediaBadges =
                        MediaBadges(
                            resolution = null,
                            videoRange = null,
                            audioCodec = null,
                            audioChannels = null,
                            hasSubtitles = true,
                        ),
                    mediaVersions = emptyList(),
                    kind = kind,
                    backdropUrl = null,
                    posterUrl = null,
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
            isLoading = false,
        )

    private fun samplePlaybackPlan(
        subtitleTracks: List<SubtitleTrack>,
        selectedSubtitle: SubtitleSelection,
        mode: PlaybackMode = PlaybackMode.OnlineDirectPlay,
    ): PlaybackPlan =
        PlaybackPlan(
            itemId = "mov-1",
            mediaSourceId = "src-1",
            playSessionId = "session-1",
            title = "Arrival",
            subtitle = ItemSubtitle.Year(year = 2016u),
            streamUrl = "http://127.0.0.1:1/arrival.mkv",
            authHeader = "MediaBrowser Token=\"test\"",
            mode = mode,
            resumePositionMs = 0UL,
            durationMs = 6_960_000UL,
            audioTracks = emptyList(),
            subtitleTracks = subtitleTracks,
            previousEpisode = null,
            nextEpisode = null,
            selectedAudioIndex = null,
            selectedSubtitle = selectedSubtitle,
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
}
