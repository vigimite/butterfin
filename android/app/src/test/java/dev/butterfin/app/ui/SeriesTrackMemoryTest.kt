package dev.butterfin.app.ui

import android.content.Context
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.R
import dev.butterfin.app.audioTracksGroup
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.SeriesState
import dev.butterfin.app.testAudioTrack
import dev.butterfin.app.testEpisodeItem
import dev.butterfin.app.testMediaStreamInfo
import dev.butterfin.app.testPlaybackPlan
import dev.butterfin.app.testSubtitleTrack
import dev.butterfin.app.tracksOf
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.tv.TvSeriesScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.butterfin_core.AdjacentEpisode
import uniffi.butterfin_core.AudioCodec
import uniffi.butterfin_core.AudioTrack
import uniffi.butterfin_core.ItemMetadata
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.SeasonSummary
import uniffi.butterfin_core.SeriesOverview
import uniffi.butterfin_core.SeriesSubtitlePreference
import uniffi.butterfin_core.SeriesTrackPreference
import uniffi.butterfin_core.SubtitleCodec
import uniffi.butterfin_core.SubtitleDelivery
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.SubtitleTrack

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class SeriesTrackMemoryTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val englishAudio =
        testAudioTrack(
            index = 1u,
            title = "English 5.1",
            language = "ENG",
            normalizedLanguage = "en",
            codec = "AC3",
            codecKind = AudioCodec.AC3,
            channels = 6u,
            channelLayout = null,
            isDefault = true,
        )

    private val japaneseAudio =
        testAudioTrack(
            index = 2u,
            title = "Japanese 5.1",
            language = "JPN",
            normalizedLanguage = "ja",
            codec = "AC3",
            codecKind = AudioCodec.AC3,
            channels = 6u,
            channelLayout = null,
        )

    private fun englishAudioGroup(): Tracks.Group =
        singleAudioGroup(
            groupId = "audio-0",
            formatId = "2",
            mimeType = MimeTypes.AUDIO_AC3,
            language = "eng",
            channels = 6,
            selected = true,
        )

    @Test
    fun manualTrackSelectionPersistsSeriesTracksAndSkipsUntaggedMoviesAndNoOps() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val events = mutableListOf<AppEvent>()

        val untaggedAudio =
            testAudioTrack(
                index = 3u,
                title = "Commentary",
                language = null,
                normalizedLanguage = null,
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 2u,
                channelLayout = null,
            )
        val englishForcedSub =
            testSubtitleTrack(
                index = 4u,
                title = "English Forced",
                isForced = true,
                isDefault = true,
            )
        val englishFullSub = testSubtitleTrack(index = 5u, title = "English Full")
        val untaggedSub =
            testSubtitleTrack(
                index = 6u,
                title = "Unknown",
                language = "und",
                normalizedLanguage = null,
            )

        val episodePlan =
            seriesEpisodePlan(
                itemId = "ep-1",
                sessionId = "session-ep-1",
                seriesId = "ser-anime",
                audioTracks = listOf(englishAudio, japaneseAudio, untaggedAudio),
                subtitleTracks = listOf(englishForcedSub, englishFullSub, untaggedSub),
                selectedAudioIndex = 1u,
                selectedSubtitle = SubtitleSelection.Off,
            )

        val tracks =
            tracksOf(
                englishAudioGroup(),
                singleAudioGroup("audio-1", "3", MimeTypes.AUDIO_AC3, "jpn", 6),
                singleAudioGroup("audio-2", "4", MimeTypes.AUDIO_AAC, null, 2),
            )

        val controller =
            PlayerController(
                context = context,
                initialPlan = episodePlan,
                dispatch = { events.add(it) },
            )
        val detach = controller.attach()
        try {
            controller.onTracksAvailable(tracks)
            controller.selectAudioTrackWithTracks(englishAudio, tracks)
            controller.selectSubtitleTrack(SubtitleSelection.Off)
            assertTrue(events.filterIsInstance<AppEvent.SaveSeriesTrackPreference>().isEmpty())

            controller.selectAudioTrackWithTracks(japaneseAudio, tracks)
            controller.selectAudioTrackWithTracks(untaggedAudio, tracks)
            controller.selectSubtitleTrack(SubtitleSelection.Track(5u))
            controller.selectSubtitleTrack(SubtitleSelection.Track(4u))
            controller.selectSubtitleTrack(SubtitleSelection.Track(6u))
            controller.applyPlan(
                episodePlan.copy(
                    playSessionId = "session-ep-1-reloaded",
                    selectedAudioIndex = 2u,
                    selectedSubtitle = SubtitleSelection.Track(4u),
                ),
            )
            controller.selectSubtitleTrack(SubtitleSelection.Off)

            val savedEvents = events.filterIsInstance<AppEvent.SaveSeriesTrackPreference>()
            assertEquals(
                listOf(
                    AppEvent.SaveSeriesTrackPreference(
                        seriesId = "ser-anime",
                        audioLanguage = "ja",
                        subtitle = null,
                    ),
                    AppEvent.SaveSeriesTrackPreference(
                        seriesId = "ser-anime",
                        audioLanguage = null,
                        subtitle = SeriesSubtitlePreference.Track(language = "en", forced = false),
                    ),
                    AppEvent.SaveSeriesTrackPreference(
                        seriesId = "ser-anime",
                        audioLanguage = null,
                        subtitle = SeriesSubtitlePreference.Track(language = "en", forced = true),
                    ),
                    AppEvent.SaveSeriesTrackPreference(
                        seriesId = "ser-anime",
                        audioLanguage = null,
                        subtitle = SeriesSubtitlePreference.Off,
                    ),
                ),
                savedEvents,
            )
        } finally {
            detach()
        }

        val movieEvents = mutableListOf<AppEvent>()
        val moviePlan =
            episodePlan.copy(
                itemId = "mov-1",
                playSessionId = "session-mov-1",
                seriesId = null,
                selectedSubtitle = SubtitleSelection.Track(4u),
                mediaKind = MediaKind.MOVIE,
            )
        val movieController =
            PlayerController(
                context = context,
                initialPlan = moviePlan,
                dispatch = { movieEvents.add(it) },
            )
        val detachMovie = movieController.attach()
        try {
            movieController.selectAudioTrackWithTracks(japaneseAudio, tracks)
            movieController.selectSubtitleTrack(SubtitleSelection.Track(5u))
            movieController.selectSubtitleTrack(SubtitleSelection.Off)
            assertTrue(movieEvents.filterIsInstance<AppEvent.SaveSeriesTrackPreference>().isEmpty())
        } finally {
            detachMovie()
        }
    }

    @Test
    fun automaticPlanApplyFallbacksAndEpisodeAdvanceNeverPersistSeriesTrackPreferences() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val events = mutableListOf<AppEvent>()

        val dtsJapaneseAudio =
            japaneseAudio.copy(
                title = "Japanese DTS",
                codec = "DTS",
                codecKind = AudioCodec.DTS,
            )
        val bitmapSub =
            testSubtitleTrack(
                index = 4u,
                title = "English PGS",
                codec = "PGSSUB",
                codecKind = SubtitleCodec.PGS,
                isText = false,
                directPlaySupported = false,
                delivery = SubtitleDelivery.BURNED_IN,
            )

        val ep1 =
            seriesEpisodePlan(
                itemId = "ep-1",
                sessionId = "session-auto-1",
                seriesId = "ser-anime",
                audioTracks = listOf(englishAudio, dtsJapaneseAudio),
                subtitleTracks = listOf(bitmapSub),
                selectedAudioIndex = 2u,
                selectedSubtitle = SubtitleSelection.Track(4u),
                previousEpisode =
                    AdjacentEpisode(
                        id = "ep-0",
                        seasonNumber = 1u,
                        episodeNumber = 0u,
                        title = "Prologue",
                        imageUrl = null,
                    ),
                nextEpisode =
                    AdjacentEpisode(
                        id = "ep-2",
                        seasonNumber = 1u,
                        episodeNumber = 2u,
                        title = "Episode Two",
                        imageUrl = null,
                    ),
            )
        val ep2 =
            ep1.copy(
                itemId = "ep-2",
                playSessionId = "session-auto-2",
                selectedAudioIndex = 1u,
                selectedSubtitle = SubtitleSelection.Off,
            )

        val unsupportedAudioTracks =
            tracksOf(
                englishAudioGroup(),
                singleAudioGroup("audio-1", "3", MimeTypes.AUDIO_DTS, "jpn", 6, supported = false),
            )

        val controller =
            PlayerController(
                context = context,
                initialPlan = ep1,
                dispatch = { events.add(it) },
            )
        val detach = controller.attach()
        try {
            controller.onTracksAvailable(unsupportedAudioTracks)
            controller.switchToNextEpisode()
            controller.switchToPreviousEpisode()
            controller.playNextFromUpNext()
            controller.applyPlan(ep2)
            assertTrue(events.filterIsInstance<AppEvent.SaveSeriesTrackPreference>().isEmpty())
            assertTrue(events.any { it is AppEvent.SwitchEpisode })
        } finally {
            detach()
        }
    }

    @Test
    fun tvSeriesScreenResetChipVisibilityDpadNavigationDispatchAndFocusRecovery() {
        val events = mutableListOf<AppEvent>()
        val resetLabel = composeRule.activity.getString(R.string.series_reset_saved_tracks)
        var state by mutableStateOf(
            SeriesState(
                seriesId = "ser-anime",
                titleHint = "Frieren",
                overview = sampleSeriesOverview(seasonCount = 40, episodeCount = 3, savedTrackPreference = null),
                isLoading = false,
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvSeriesScreen(
                    state = state,
                    dispatch = { event ->
                        events.add(event)
                        if (event is AppEvent.ClearSeriesTrackPreference) {
                            val current = state.overview ?: return@TvSeriesScreen
                            state = state.copy(overview = current.copy(savedTrackPreference = null))
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(resetLabel).assertDoesNotExist()
        composeRule.onNodeWithText("Episode 1").assertIsDisplayed().assertIsFocused()

        composeRule.runOnIdle {
            state =
                state.copy(
                    overview =
                        state.overview?.copy(
                            savedTrackPreference =
                                SeriesTrackPreference(
                                    audioLanguage = null,
                                    subtitle = SeriesSubtitlePreference.Unset,
                                ),
                        ),
                )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(resetLabel).assertDoesNotExist()

        composeRule.runOnIdle {
            state =
                state.copy(
                    overview =
                        state.overview?.copy(
                            savedTrackPreference =
                                SeriesTrackPreference(
                                    audioLanguage = "ja",
                                    subtitle = SeriesSubtitlePreference.Off,
                                ),
                        ),
                )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(resetLabel).assertIsDisplayed()
        composeRule.onNodeWithText("Episode 1").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Season 1").assertIsSelected().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(resetLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(resetLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Season 1").assertIsFocused()

        repeat(29) {
            sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText("Season 30").assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText("Season 1").assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(resetLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Season 30").assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(resetLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertEquals(listOf<AppEvent>(AppEvent.ClearSeriesTrackPreference("ser-anime")), events)
        composeRule.onNodeWithText(resetLabel).assertDoesNotExist()
        composeRule.onNodeWithText("Season 30").assertIsFocused()
    }

    @Test
    fun tvSeriesScreenScrolledNoSeasonEpisodeRecoversFocusOnDownAndClear() {
        val events = mutableListOf<AppEvent>()
        val resetLabel = composeRule.activity.getString(R.string.series_reset_saved_tracks)
        var state by mutableStateOf(
            SeriesState(
                seriesId = "ser-flat",
                titleHint = "Flat Show",
                overview =
                    sampleSeriesOverview(
                        seriesId = "ser-flat",
                        seasonCount = 0,
                        episodeCount = 12,
                        savedTrackPreference =
                            SeriesTrackPreference(
                                audioLanguage = "ja",
                                subtitle = SeriesSubtitlePreference.Off,
                            ),
                    ),
                isLoading = false,
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvSeriesScreen(
                    state = state,
                    dispatch = { event ->
                        events.add(event)
                        if (event is AppEvent.ClearSeriesTrackPreference) {
                            val current = state.overview ?: return@TvSeriesScreen
                            state = state.copy(overview = current.copy(savedTrackPreference = null))
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Episode 1").assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(resetLabel).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Episode 1").assertIsFocused()

        repeat(8) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText("Episode 9").assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText("Episode 1").assertDoesNotExist()

        composeRule.onNodeWithText(resetLabel).requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(resetLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Episode 9").assertIsFocused()

        composeRule.onNodeWithText(resetLabel).requestFocus()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(resetLabel).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertEquals(listOf<AppEvent>(AppEvent.ClearSeriesTrackPreference("ser-flat")), events)
        composeRule.onNodeWithText(resetLabel).assertDoesNotExist()
        composeRule.onNodeWithText("Episode 9").assertIsFocused()
    }

    private fun sendKey(keyCode: Int) {
        composeRule.runOnUiThread {
            val activity = composeRule.activity
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }
}

private fun sampleSeriesOverview(
    seriesId: String = "ser-anime",
    seasonCount: Int = 1,
    episodeCount: Int = 1,
    savedTrackPreference: SeriesTrackPreference? = null,
): SeriesOverview {
    val seasons =
        (1..seasonCount).map { num ->
            SeasonSummary(
                id = "season-$num",
                name = "Season $num",
                indexNumber = num.toUInt(),
                episodeCount = episodeCount.toUInt(),
            )
        }
    val episodes =
        (1..episodeCount).map { num ->
            testEpisodeItem(
                id = "ep-$num",
                title = "Episode $num",
                episodeNumber = num.toUInt(),
                year = 2023u,
                runtimeMinutes = 24u,
                overview = "Episode $num overview.",
            )
        }
    return SeriesOverview(
        id = seriesId,
        title = "Frieren",
        metadata =
            ItemMetadata(
                year = 2023u,
                runtimeMinutes = 24u,
                communityRating = 9.0f,
                officialRating = "TV-14",
            ),
        overview = "An elf mage reflects on a decade-long journey.",
        backdropUrl = null,
        seasons = seasons,
        selectedSeasonId = seasons.firstOrNull()?.id,
        focusEpisodeId = episodes.firstOrNull()?.id,
        episodes = episodes,
        savedTrackPreference = savedTrackPreference,
    )
}

private fun seriesEpisodePlan(
    itemId: String,
    sessionId: String,
    seriesId: String?,
    audioTracks: List<AudioTrack>,
    subtitleTracks: List<SubtitleTrack>,
    selectedAudioIndex: UInt?,
    selectedSubtitle: SubtitleSelection,
    previousEpisode: AdjacentEpisode? = null,
    nextEpisode: AdjacentEpisode? = null,
): PlaybackPlan =
    testPlaybackPlan(
        itemId = itemId,
        mediaSourceId = "src-$itemId",
        playSessionId = sessionId,
        title = "Frieren",
        durationMs = 1_440_000UL,
        audioTracks = audioTracks,
        subtitleTracks = subtitleTracks,
        previousEpisode = previousEpisode,
        nextEpisode = nextEpisode,
        selectedAudioIndex = selectedAudioIndex,
        selectedSubtitle = selectedSubtitle,
        mediaInfo =
            testMediaStreamInfo(
                videoCodec = "HEVC",
                videoRange = "SDR",
                audioCodec = "AC3",
                audioChannels = 6u,
            ),
        mediaKind = if (seriesId != null) MediaKind.EPISODE else MediaKind.MOVIE,
        seriesId = seriesId,
    )

@OptIn(UnstableApi::class)
private fun singleAudioGroup(
    groupId: String,
    formatId: String,
    mimeType: String,
    language: String?,
    channels: Int,
    supported: Boolean = true,
    selected: Boolean = false,
): Tracks.Group =
    audioTracksGroup(
        groupId,
        Format
            .Builder()
            .setId(formatId)
            .setSampleMimeType(mimeType)
            .setLanguage(language)
            .setChannelCount(channels)
            .build(),
        support = intArrayOf(if (supported) C.FORMAT_HANDLED else C.FORMAT_UNSUPPORTED_SUBTYPE),
        selected = booleanArrayOf(selected),
    )
