package dev.butterfin.app.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.source.BaseMediaSource
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.media3.exoplayer.upstream.Allocator
import dev.butterfin.app.R
import dev.butterfin.app.state.AppDestination
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.AppUiState
import dev.butterfin.app.state.CollectionState
import dev.butterfin.app.state.GenreState
import dev.butterfin.app.state.HomeState
import dev.butterfin.app.state.LibraryState
import dev.butterfin.app.state.ReadyState
import dev.butterfin.app.state.SearchState
import dev.butterfin.app.ui.mobile.MOBILE_LIBRARY_ALPHABET_BUBBLE_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_LIBRARY_PULL_REFRESH_TEST_TAG
import dev.butterfin.app.ui.mobile.MobileLibraryScreen
import dev.butterfin.app.ui.mobile.MobileMediaCard
import dev.butterfin.app.ui.mobile.MobileRoot
import dev.butterfin.app.ui.player.MOBILE_GESTURE_LAYER_TEST_TAG
import dev.butterfin.app.ui.player.MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG
import dev.butterfin.app.ui.player.MOBILE_PLAYER_HUD_SCRIM_TEST_TAG
import dev.butterfin.app.ui.player.MOBILE_UNLOCK_PILL_TEST_TAG
import dev.butterfin.app.ui.player.PLAYER_BOTTOM_HUD_TEST_TAG
import dev.butterfin.app.ui.player.PLAYER_BUFFERING_INDICATOR_TEST_TAG
import dev.butterfin.app.ui.player.PLAYER_STATS_OVERLAY_TEST_TAG
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.player.PlayerPicker
import dev.butterfin.app.ui.player.PlayerScreenContent
import dev.butterfin.app.ui.player.rememberPlayerController
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.LibraryAlphabet
import dev.butterfin.app.ui.shared.butterfinColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import uniffi.butterfin_core.AccentPalette
import uniffi.butterfin_core.AdjacentEpisode
import uniffi.butterfin_core.AudioCodec
import uniffi.butterfin_core.AudioTrack
import uniffi.butterfin_core.CardAspect
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.ItemMetadata
import uniffi.butterfin_core.ItemSubtitle
import uniffi.butterfin_core.LibraryKind
import uniffi.butterfin_core.LibrarySummary
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaRail
import uniffi.butterfin_core.MediaSegment
import uniffi.butterfin_core.MediaSegmentKind
import uniffi.butterfin_core.MediaStreamInfo
import uniffi.butterfin_core.PlayMethod
import uniffi.butterfin_core.PlaybackChapter
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.RailKind
import uniffi.butterfin_core.SavedAccount
import uniffi.butterfin_core.ServerEndpointKind
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.SubtitleSelection
import java.time.Duration
import kotlin.math.abs
import androidx.tv.material3.MaterialTheme as TvMaterialTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w960dp-h540dp-land-xhdpi")
class MobileUiFixesTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun butterfinThemeProvidesWhiteContentColorsAndPreservesTvTheme() {
        var accent by mutableStateOf(AccentPalette.LAVENDER)
        var capturedOnBackground = Color.Unspecified
        var capturedOnSurface = Color.Unspecified
        var capturedContentColor = Color.Unspecified
        var capturedTransparentScaffoldColor = Color.Unspecified
        var capturedExplicitScaffoldColor = Color.Unspecified
        var capturedTvPrimary = Color.Unspecified
        var capturedTvBackground = Color.Unspecified
        var capturedTvSurface = Color.Unspecified
        var capturedTvBorder = Color.Unspecified

        composeRule.setContent {
            ButterfinTheme(colors = butterfinColors(accent)) {
                capturedOnBackground = MaterialTheme.colorScheme.onBackground
                capturedOnSurface = MaterialTheme.colorScheme.onSurface
                capturedContentColor = LocalContentColor.current
                capturedTvPrimary = TvMaterialTheme.colorScheme.primary
                capturedTvBackground = TvMaterialTheme.colorScheme.background
                capturedTvSurface = TvMaterialTheme.colorScheme.surface
                capturedTvBorder = TvMaterialTheme.colorScheme.border

                Scaffold(containerColor = Color.Transparent) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        capturedTransparentScaffoldColor = LocalContentColor.current
                    }
                }
                CompositionLocalProvider(LocalContentColor provides Color.Black) {
                    Scaffold(
                        containerColor = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                    ) { innerPadding ->
                        Box(modifier = Modifier.padding(innerPadding)) {
                            capturedExplicitScaffoldColor = LocalContentColor.current
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()

        for (palette in AccentPalette.entries) {
            composeRule.runOnIdle { accent = palette }
            composeRule.waitForIdle()
            val expected = butterfinColors(palette)
            assertEquals(Color.White, capturedOnBackground)
            assertEquals(Color.White, capturedOnSurface)
            assertEquals(Color.White, capturedContentColor)
            assertEquals(Color.White, capturedTransparentScaffoldColor)
            assertEquals(Color.White, capturedExplicitScaffoldColor)
            assertEquals(expected.accent, capturedTvPrimary)
            assertEquals(expected.background, capturedTvBackground)
            assertEquals(expected.railSurface, capturedTvSurface)
            assertEquals(expected.subtleBorder, capturedTvBorder)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-rUS-w411dp-h915dp-port-xhdpi")
    fun mobileCardAndTransparentScaffoldScreensRenderWhiteTitles() {
        val appName = composeRule.activity.getString(R.string.app_name)
        val searchTitle = composeRule.activity.getString(R.string.search_title)
        val latestMoviesLabel = composeRule.activity.getString(R.string.rail_latest_in, "Movies")
        val moviesLib = LibrarySummary(id = "lib-movies", name = "Movies", kind = LibraryKind.MOVIES)
        val homeCard = sampleMediaCard(id = "home-1", title = "Arrival", year = 2016u)
        val libraryCard = sampleMediaCard(id = "lib-1", title = "Dune", year = 2021u)
        val searchCard = sampleMediaCard(id = "search-1", title = "Blade Runner", year = 1982u)
        val collectionCard = sampleMediaCard(id = "col-item-1", title = "The Fellowship", year = 2001u)
        val genreCard = sampleMediaCard(id = "genre-item-1", title = "Interstellar", year = 2014u)
        val baseReady =
            ReadyState(
                session = sampleSession(),
                backStack = listOf(AppDestination.Home),
                home =
                    HomeState(
                        libraries = listOf(moviesLib),
                        rails =
                            listOf(
                                MediaRail(
                                    id = "latest-movies",
                                    kind = RailKind.Latest(libraryId = moviesLib.id, libraryName = "Movies"),
                                    items = listOf(homeCard),
                                ),
                            ),
                    ),
                library =
                    LibraryState(
                        libraryId = moviesLib.id,
                        name = moviesLib.name,
                        items = listOf(libraryCard),
                        totalCount = 1u,
                    ),
                search =
                    SearchState(
                        query = "Blade",
                        results = listOf(searchCard),
                        hasSearched = true,
                    ),
                collectionById =
                    mapOf(
                        "col-1" to
                            CollectionState(
                                collectionId = "col-1",
                                titleHint = "Middle-earth",
                                items = listOf(collectionCard),
                            ),
                    ),
                genreByName =
                    mapOf(
                        "Sci-Fi" to
                            GenreState(
                                genre = "Sci-Fi",
                                items = listOf(genreCard),
                            ),
                    ),
            )
        var screenState by mutableStateOf<AppUiState?>(null)

        composeRule.setContent {
            ButterfinTheme {
                val active = screenState
                if (active == null) {
                    CompositionLocalProvider(LocalContentColor provides Color.Black) {
                        MobileMediaCard(
                            card = homeCard,
                            onClick = {},
                            onLongClick = {},
                        )
                    }
                } else {
                    MobileRoot(
                        state = active,
                        dispatch = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        assertTextColor("Arrival", Color.White)
        composeRule.onNodeWithText("2016").assertIsDisplayed()

        composeRule.runOnIdle { screenState = AppUiState.Ready(baseReady) }
        composeRule.waitForIdle()
        assertTextColor(latestMoviesLabel, Color.White)
        assertAllTextColor("Arrival", Color.White)

        composeRule.runOnIdle {
            screenState =
                AppUiState.Ready(
                    baseReady.copy(
                        backStack = listOf(AppDestination.Library(moviesLib.id, moviesLib.name)),
                    ),
                )
        }
        composeRule.waitForIdle()
        assertTextColor("Movies", Color.White)
        assertTextColor("Dune", Color.White)

        composeRule.runOnIdle {
            screenState =
                AppUiState.Ready(
                    baseReady.copy(
                        backStack = listOf(AppDestination.Home, AppDestination.Search),
                    ),
                )
        }
        composeRule.waitForIdle()
        assertTextColor(searchTitle, Color.White)
        assertTextColor("Blade Runner", Color.White)

        composeRule.runOnIdle {
            screenState =
                AppUiState.Ready(
                    baseReady.copy(
                        backStack = listOf(AppDestination.Home, AppDestination.Collection("col-1", "Middle-earth")),
                    ),
                )
        }
        composeRule.waitForIdle()
        assertTextColor("Middle-earth", Color.White)
        assertTextColor("The Fellowship", Color.White)

        composeRule.runOnIdle {
            screenState =
                AppUiState.Ready(
                    baseReady.copy(
                        backStack = listOf(AppDestination.Home, AppDestination.Genre("Sci-Fi")),
                    ),
                )
        }
        composeRule.waitForIdle()
        assertTextColor("Sci-Fi", Color.White)
        assertTextColor("Interstellar", Color.White)

        composeRule.runOnIdle {
            screenState =
                AppUiState.ProfilePicker(
                    accounts =
                        listOf(
                            SavedAccount(
                                accountId = "srv-1:usr-1",
                                serverId = "srv-1",
                                serverName = "Jellyfin",
                                serverUrl = "https://jf.local",
                                userId = "usr-1",
                                username = "Alice",
                                avatarUrl = null,
                                isActive = true,
                                hasPin = false,
                            ),
                        ),
                )
        }
        composeRule.waitForIdle()
        assertTextColor("Alice", Color.White)

        composeRule.runOnIdle { screenState = AppUiState.SignIn() }
        composeRule.waitForIdle()
        assertTextColor(appName, Color.White)
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-rUS-w411dp-h915dp-port-xhdpi")
    fun mobileLibraryAlphabetPreviewBubbleRendersCenteredSteadyAndUnclippedAtLargeFontScale() {
        val events = mutableListOf<AppEvent>()
        val railDesc = composeRule.activity.getString(R.string.library_alphabet_rail_desc)
        val jumpToSDesc = composeRule.activity.getString(R.string.library_alphabet_jump_to_letter, "S")
        val jumpToDDesc = composeRule.activity.getString(R.string.library_alphabet_jump_to_letter, "D")
        val library =
            LibraryState(
                libraryId = "lib-movies",
                name = "Movies",
                items = (1..9).map { idx -> sampleMediaCard(id = "mov-$idx", title = "Movie $idx", year = 2020u) },
                totalCount = 9u,
            )
        var fontScaleOverride by mutableFloatStateOf(1f)

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = fontScaleOverride),
            ) {
                ButterfinTheme {
                    MobileLibraryScreen(
                        library = library,
                        dispatch = { events.add(it) },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val pullRefreshBounds = composeRule.onNodeWithTag(MOBILE_LIBRARY_PULL_REFRESH_TEST_TAG).getUnclippedBoundsInRoot()
        val railBounds = composeRule.onNodeWithContentDescription(railDesc).getUnclippedBoundsInRoot()
        val expectedCenterX = (pullRefreshBounds.left.value + railBounds.right.value) / 2f
        val expectedCenterY = (pullRefreshBounds.top.value + pullRefreshBounds.bottom.value) / 2f

        val indexA = LibraryAlphabet.indexOf("A")
        val indexS = LibraryAlphabet.indexOf("S")
        val indexD = LibraryAlphabet.indexOf("D")
        composeRule.onNodeWithContentDescription(railDesc).performTouchInput {
            val startY = height * (indexA + 0.5f) / LibraryAlphabet.size.toFloat()
            val sY = height * (indexS + 0.5f) / LibraryAlphabet.size.toFloat()
            down(0, Offset(centerX, startY))
            moveTo(0, Offset(centerX, sY))
        }
        composeRule.waitForIdle()

        val bubbleNode = composeRule.onNodeWithTag(MOBILE_LIBRARY_ALPHABET_BUBBLE_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(jumpToSDesc).assertIsDisplayed()
        val sBubbleBounds = bubbleNode.getUnclippedBoundsInRoot()
        val sBubbleCenterX = (sBubbleBounds.left.value + sBubbleBounds.right.value) / 2f
        val sBubbleCenterY = (sBubbleBounds.top.value + sBubbleBounds.bottom.value) / 2f
        assertTrue(abs(sBubbleBounds.width.value - 72f) <= 1f)
        assertTrue(abs(sBubbleBounds.height.value - 72f) <= 1f)
        assertTrue(abs(sBubbleCenterX - expectedCenterX) <= 2f)
        assertTrue(abs(sBubbleCenterY - expectedCenterY) <= 2f)
        assertTrue(railBounds.left.value - sBubbleBounds.right.value >= 100f)

        composeRule.onNodeWithContentDescription(railDesc).performTouchInput {
            val dY = height * (indexD + 0.5f) / LibraryAlphabet.size.toFloat()
            moveTo(0, Offset(centerX, dY))
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(jumpToDDesc).assertIsDisplayed()
        val dBubbleBounds = composeRule.onNodeWithTag(MOBILE_LIBRARY_ALPHABET_BUBBLE_TEST_TAG).getUnclippedBoundsInRoot()
        assertTrue(abs(dBubbleBounds.left.value - sBubbleBounds.left.value) <= 1f)
        assertTrue(abs(dBubbleBounds.top.value - sBubbleBounds.top.value) <= 1f)

        composeRule.onNodeWithContentDescription(railDesc).performTouchInput {
            up(0)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MOBILE_LIBRARY_ALPHABET_BUBBLE_TEST_TAG).assertDoesNotExist()
        assertEquals(listOf<AppEvent>(AppEvent.LibraryJumpLetter("D")), events)

        composeRule.runOnIdle { fontScaleOverride = 2.0f }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(railDesc).performTouchInput {
            val sY = height * (indexS + 0.5f) / LibraryAlphabet.size.toFloat()
            down(0, Offset(centerX, sY))
        }
        composeRule.waitForIdle()

        val scaledBubbleBounds =
            composeRule.onNodeWithTag(MOBILE_LIBRARY_ALPHABET_BUBBLE_TEST_TAG).assertIsDisplayed().getUnclippedBoundsInRoot()
        val scaledLetterMatcher = hasText("S") and hasAnyAncestor(hasTestTag(MOBILE_LIBRARY_ALPHABET_BUBBLE_TEST_TAG))
        val scaledLetterNode = composeRule.onNode(scaledLetterMatcher, useUnmergedTree = true).assertIsDisplayed()
        val scaledLetterBounds = scaledLetterNode.getUnclippedBoundsInRoot()
        val scaledLayout = getTextLayoutResult(scaledLetterNode.fetchSemanticsNode())
        val renderedFontDp =
            with(scaledLayout.layoutInput.density) {
                scaledLayout.layoutInput.style.fontSize
                    .toDp()
            }
        assertFalse(scaledLayout.hasVisualOverflow)
        assertTrue(abs(renderedFontDp.value - 34f) <= 1f)
        assertTrue(scaledLetterBounds.width.value <= scaledBubbleBounds.width.value)
        assertTrue(scaledLetterBounds.height.value <= scaledBubbleBounds.height.value)

        composeRule.onNodeWithContentDescription(railDesc).performTouchInput {
            up(0)
        }
        composeRule.waitForIdle()
    }

    @OptIn(UnstableApi::class)
    @Test
    fun mobilePlayerShowsCenterTransportSingleRowSwitchersAndPassThroughScrim() {
        val events = mutableListOf<AppEvent>()
        val prevLabel = composeRule.activity.getString(R.string.player_previous_episode)
        val seekBackLabel = composeRule.activity.getString(R.string.player_seek_back, 10)
        val playLabel = composeRule.activity.getString(R.string.action_play)
        val pauseLabel = composeRule.activity.getString(R.string.action_pause)
        val seekForwardLabel = composeRule.activity.getString(R.string.player_seek_forward, 30)
        val nextLabel = composeRule.activity.getString(R.string.player_next_episode)
        val timelineLabel = composeRule.activity.getString(R.string.player_timeline)
        val chaptersLabel = composeRule.activity.getString(R.string.player_chapters)
        val qualityLabel = composeRule.activity.getString(R.string.player_quality)
        val audioLabel = composeRule.activity.getString(R.string.player_audio)
        val subtitlesLabel = composeRule.activity.getString(R.string.player_subtitles)
        val optionsLabel = composeRule.activity.getString(R.string.player_options)
        val plan =
            samplePlaybackPlan(
                previousEpisode = sampleAdjacentEpisode(id = "ep-1", number = 1u, title = "Pilot"),
                nextEpisode = sampleAdjacentEpisode(id = "ep-3", number = 3u, title = "Finale"),
                withChapters = true,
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
                            dispatch = { events.add(it) },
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
        prepareReadyPausedMedia(controllerRef, durationMs = 7_200_000L, positionMs = 120_000L)

        val inCenterOverlay = hasAnyAncestor(hasTestTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG))
        val inBottomHud = hasAnyAncestor(hasTestTag(PLAYER_BOTTOM_HUD_TEST_TAG))

        fun assertMobilePlayerLayout(
            expectedWidthDp: Float,
            expectedHeightDp: Float,
        ) {
            val expectedCenterX = expectedWidthDp / 2f
            val expectedCenterY = expectedHeightDp / 2f

            composeRule.onNodeWithTag(MOBILE_PLAYER_HUD_SCRIM_TEST_TAG).assertIsDisplayed()
            composeRule.onNodeWithTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG).assertIsDisplayed()

            val prev = boundsOf(prevLabel, inCenterOverlay)
            val seekBack = boundsOf(seekBackLabel, inCenterOverlay)
            val play = boundsOf(playLabel, inCenterOverlay)
            val seekForward = boundsOf(seekForwardLabel, inCenterOverlay)
            val next = boundsOf(nextLabel, inCenterOverlay)

            composeRule.onNode(hasContentDescription(prevLabel) and inBottomHud).assertDoesNotExist()
            composeRule.onNode(hasContentDescription(seekBackLabel) and inBottomHud).assertDoesNotExist()
            composeRule.onNode(hasContentDescription(playLabel) and inBottomHud).assertDoesNotExist()
            composeRule.onNode(hasContentDescription(seekForwardLabel) and inBottomHud).assertDoesNotExist()
            composeRule.onNode(hasContentDescription(nextLabel) and inBottomHud).assertDoesNotExist()

            assertTrue(abs(prev.width.value - 44f) <= 1f)
            assertTrue(abs(seekBack.width.value - 48f) <= 1f)
            assertTrue(abs(play.width.value - 64f) <= 1f)
            assertTrue(abs(play.height.value - 64f) <= 1f)
            assertTrue(abs(seekForward.width.value - 48f) <= 1f)
            assertTrue(abs(next.width.value - 44f) <= 1f)

            val playCenterX = (play.left.value + play.right.value) / 2f
            val playCenterY = (play.top.value + play.bottom.value) / 2f
            assertTrue(abs(playCenterX - expectedCenterX) <= 1.5f)
            assertTrue(abs(playCenterY - expectedCenterY) <= 1.5f)

            assertTrue(prev.right.value < seekBack.left.value)
            assertTrue(seekBack.right.value < play.left.value)
            assertTrue(play.right.value < seekForward.left.value)
            assertTrue(seekForward.right.value < next.left.value)

            val timeline = boundsOf(timelineLabel, inBottomHud)
            val chapters = boundsOf(chaptersLabel, inBottomHud)
            val quality = boundsOf(qualityLabel, inBottomHud)
            val audio = boundsOf(audioLabel, inBottomHud)
            val subtitles = boundsOf(subtitlesLabel, inBottomHud)
            val options = boundsOf(optionsLabel, inBottomHud)

            assertTrue(timeline.top.value >= play.bottom.value)
            assertTrue(chapters.top.value >= timeline.bottom.value)
            assertTrue(abs(chapters.top.value - options.top.value) <= 1f)
            val switcherCenterX = (chapters.left.value + options.right.value) / 2f
            assertTrue(abs(switcherCenterX - expectedCenterX) <= 1.5f)
            assertTrue(chapters.right.value < quality.left.value)
            assertTrue(quality.right.value < audio.left.value)
            assertTrue(audio.right.value < subtitles.left.value)
            assertTrue(subtitles.right.value < options.left.value)
        }

        assertMobilePlayerLayout(360f, 520f)

        composeRule.runOnIdle {
            containerWidth = 800.dp
            containerHeight = 360.dp
        }
        composeRule.waitForIdle()
        assertMobilePlayerLayout(800f, 360f)

        composeRule.onNodeWithContentDescription(seekForwardLabel).performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { assertEquals(150_000L, controllerRef.player.currentPosition) }

        composeRule.onNodeWithContentDescription(seekBackLabel).performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { assertEquals(140_000L, controllerRef.player.currentPosition) }

        composeRule.onNodeWithContentDescription(nextLabel).performClick()
        composeRule.waitForIdle()
        assertEquals("ep-3", events.filterIsInstance<AppEvent.SwitchEpisode>().last().targetEpisodeId)

        composeRule.onNodeWithContentDescription(prevLabel).performClick()
        composeRule.waitForIdle()
        assertEquals("ep-1", events.filterIsInstance<AppEvent.SwitchEpisode>().last().targetEpisodeId)

        prepareReadyPlayingMedia(controllerRef, durationMs = 7_200_000L, positionMs = 120_000L)
        composeRule.runOnIdle { controllerRef.bumpHud() }
        composeRule.waitForIdle()
        composeRule.onNode(hasContentDescription(pauseLabel) and inCenterOverlay).assertIsDisplayed()

        composeRule.onNodeWithTag(MOBILE_GESTURE_LAYER_TEST_TAG).performTouchInput {
            click(Offset(width * 0.50f, height * 0.28f))
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MOBILE_PLAYER_HUD_SCRIM_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(PLAYER_BOTTOM_HUD_TEST_TAG).assertDoesNotExist()
    }

    @OptIn(UnstableApi::class)
    @Test
    fun mobilePlayerBufferingAllowsPauseResumeWhileBufferingDisablesDuringReloadAndHidesOnTouchLock() {
        val prevLabel = composeRule.activity.getString(R.string.player_previous_episode)
        val playLabel = composeRule.activity.getString(R.string.action_play)
        val pauseLabel = composeRule.activity.getString(R.string.action_pause)
        val seekBackLabel = composeRule.activity.getString(R.string.player_seek_back, 10)
        val seekForwardLabel = composeRule.activity.getString(R.string.player_seek_forward, 30)
        val nextLabel = composeRule.activity.getString(R.string.player_next_episode)
        val lockLabel = composeRule.activity.getString(R.string.player_lock_controls)
        val plan =
            samplePlaybackPlan(
                previousEpisode = sampleAdjacentEpisode(id = "ep-1", number = 1u, title = "Pilot"),
                nextEpisode = sampleAdjacentEpisode(id = "ep-3", number = 3u, title = "Finale"),
                withChapters = true,
            )
        var isReloading by mutableStateOf(false)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = isReloading,
                        dispatch = {},
                        isTv = false,
                    )
                controllerRef = controller
                PlayerScreenContent(
                    plan = plan,
                    controller = controller,
                    isReloading = isReloading,
                    reloadError = null,
                    isTv = false,
                )
            }
        }
        composeRule.waitForIdle()
        prepareReadyPausedMedia(controllerRef, durationMs = 7_200_000L, positionMs = 120_000L)
        prepareStalledBufferingMedia(controllerRef, playWhenReady = true)

        val inCenterOverlay = hasAnyAncestor(hasTestTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG))
        composeRule.onAllNodesWithTag(PLAYER_BUFFERING_INDICATOR_TEST_TAG).assertCountEquals(1)
        val bufferingSpinnerBounds =
            composeRule
                .onNode(hasTestTag(PLAYER_BUFFERING_INDICATOR_TEST_TAG) and inCenterOverlay)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
        val seekBackBounds = boundsOf(seekBackLabel, inCenterOverlay)
        val seekForwardBounds = boundsOf(seekForwardLabel, inCenterOverlay)
        assertTrue(bufferingSpinnerBounds.left.value > seekBackBounds.right.value)
        assertTrue(bufferingSpinnerBounds.right.value < seekForwardBounds.left.value)

        composeRule.onNode(hasContentDescription(pauseLabel) and inCenterOverlay).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { assertFalse(controllerRef.player.playWhenReady) }
        composeRule.onAllNodesWithTag(PLAYER_BUFFERING_INDICATOR_TEST_TAG).assertCountEquals(1)
        composeRule.onNode(hasContentDescription(playLabel) and inCenterOverlay).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { assertTrue(controllerRef.player.playWhenReady) }

        composeRule.runOnIdle { controllerRef.hideHud() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(MOBILE_PLAYER_HUD_SCRIM_TEST_TAG).assertDoesNotExist()
        composeRule.onAllNodesWithTag(PLAYER_BUFFERING_INDICATOR_TEST_TAG).assertCountEquals(1)
        composeRule.onNodeWithTag(PLAYER_BUFFERING_INDICATOR_TEST_TAG).assertIsDisplayed()

        composeRule.runOnIdle { controllerRef.bumpHud() }
        prepareReadyPausedMedia(controllerRef, durationMs = 7_200_000L, positionMs = 120_000L)
        composeRule.onAllNodesWithTag(PLAYER_BUFFERING_INDICATOR_TEST_TAG).assertCountEquals(0)
        composeRule.onNode(hasContentDescription(playLabel) and inCenterOverlay).assertIsDisplayed()

        composeRule.runOnIdle { isReloading = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(playLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(pauseLabel).assertDoesNotExist()
        composeRule.onNode(hasContentDescription(prevLabel) and inCenterOverlay).assertIsNotEnabled()
        composeRule.onNode(hasContentDescription(seekBackLabel) and inCenterOverlay).assertIsNotEnabled()
        composeRule.onNode(hasContentDescription(seekForwardLabel) and inCenterOverlay).assertIsNotEnabled()
        composeRule.onNode(hasContentDescription(nextLabel) and inCenterOverlay).assertIsNotEnabled()
        composeRule.onAllNodesWithTag(PLAYER_BUFFERING_INDICATOR_TEST_TAG).assertCountEquals(1)
        composeRule.onNode(hasTestTag(PLAYER_BUFFERING_INDICATOR_TEST_TAG) and inCenterOverlay).assertIsDisplayed()

        composeRule.runOnIdle { isReloading = false }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(PLAYER_BUFFERING_INDICATOR_TEST_TAG).assertCountEquals(0)
        composeRule.onNode(hasContentDescription(playLabel) and inCenterOverlay).assertIsDisplayed()

        composeRule.onNodeWithContentDescription(lockLabel).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_PLAYER_HUD_SCRIM_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(PLAYER_BOTTOM_HUD_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).assertIsDisplayed()

        composeRule.runOnIdle { isReloading = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(MOBILE_PLAYER_HUD_SCRIM_TEST_TAG).assertDoesNotExist()
        composeRule.onAllNodesWithTag(PLAYER_BUFFERING_INDICATOR_TEST_TAG).assertCountEquals(1)

        composeRule.runOnIdle { isReloading = false }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_UNLOCK_PILL_TEST_TAG).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_PLAYER_HUD_SCRIM_TEST_TAG).assertIsDisplayed()
        composeRule.onNode(hasContentDescription(playLabel) and inCenterOverlay).assertIsDisplayed()
    }

    @OptIn(UnstableApi::class)
    @Test
    fun mobilePlayerLandscapeCoordinatesUpNextScrubbingPickersSubtitlesStatsAndReloadError() {
        val playLabel = composeRule.activity.getString(R.string.action_play)
        val playNextLabel = composeRule.activity.getString(R.string.player_play_next)
        val skipIntroLabel = composeRule.activity.getString(R.string.player_skip_intro)
        val plan =
            samplePlaybackPlan(
                previousEpisode = sampleAdjacentEpisode(id = "ep-1", number = 1u, title = "Pilot"),
                nextEpisode = sampleAdjacentEpisode(id = "ep-3", number = 3u, title = "Finale"),
                withChapters = true,
                durationMs = 600_000UL,
                segments =
                    listOf(
                        MediaSegment(
                            id = "seg-intro",
                            kind = MediaSegmentKind.INTRO,
                            startPositionMs = 10_000UL,
                            endPositionMs = 40_000UL,
                        ),
                        MediaSegment(
                            id = "seg-outro",
                            kind = MediaSegmentKind.OUTRO,
                            startPositionMs = 500_000UL,
                            endPositionMs = 600_000UL,
                        ),
                    ),
            )
        var reloadError by mutableStateOf<String?>(null)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                Box(modifier = Modifier.size(width = 800.dp, height = 360.dp)) {
                    val controller =
                        rememberPlayerController(
                            plan = plan,
                            isReloading = false,
                            dispatch = {},
                            autoPlayNextEpisode = true,
                            isTv = false,
                        )
                    controllerRef = controller
                    PlayerScreenContent(
                        plan = plan,
                        controller = controller,
                        isReloading = false,
                        reloadError = reloadError,
                        isTv = false,
                    )
                }
            }
        }
        composeRule.waitForIdle()
        prepareReadyPausedMedia(controllerRef, durationMs = 600_000L, positionMs = 20_000L)

        val inCenterOverlay = hasAnyAncestor(hasTestTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG))
        val playBounds = boundsOf(playLabel, inCenterOverlay)

        composeRule.runOnIdle {
            controllerRef.subtitleCues.cues = listOf(Cue.Builder().setText("Clear subtitle line").build())
        }
        composeRule.mainClock.advanceTimeBy(300L)
        composeRule.waitForIdle()
        val shownSubtitleBounds = composeRule.onNodeWithText("Clear subtitle line").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(shownSubtitleBounds.top.value >= playBounds.bottom.value)
        assertTrue(abs((360f - shownSubtitleBounds.bottom.value) - 119f) <= 2f)

        composeRule.runOnIdle { controllerRef.hideHud() }
        composeRule.mainClock.advanceTimeBy(300L)
        composeRule.waitForIdle()
        val hiddenSubtitleBounds = composeRule.onNodeWithText("Clear subtitle line").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(abs((hiddenSubtitleBounds.bottom.value - shownSubtitleBounds.bottom.value) - 90f) <= 2f)

        composeRule.runOnIdle {
            controllerRef.subtitleCues.cues = emptyList()
            controllerRef.bumpHud()
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle { controllerRef.toggleStatsForNerds() }
        composeRule.waitForIdle()
        val statsBounds = composeRule.onNodeWithTag(PLAYER_STATS_OVERLAY_TEST_TAG).assertIsDisplayed().getUnclippedBoundsInRoot()
        val centerBounds = composeRule.onNodeWithTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG).getUnclippedBoundsInRoot()
        assertTrue(abs(statsBounds.width.value - 220f) <= 1f)
        assertTrue(statsBounds.left.value > centerBounds.right.value)
        composeRule.runOnIdle { controllerRef.toggleStatsForNerds() }
        composeRule.waitForIdle()

        composeRule.runOnIdle { controllerRef.evaluateSegments(20_000L) }
        composeRule.waitForIdle()
        val skipNoErrorBounds = composeRule.onNodeWithText(skipIntroLabel).assertIsDisplayed().getUnclippedBoundsInRoot()

        composeRule.runOnIdle { reloadError = "Retrying stream…" }
        composeRule.waitForIdle()
        val reloadBannerBounds = composeRule.onNodeWithText("Retrying stream…").assertIsDisplayed().getUnclippedBoundsInRoot()
        val skipWithErrorBounds = composeRule.onNodeWithText(skipIntroLabel).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(skipWithErrorBounds.bottom.value <= reloadBannerBounds.top.value)
        assertTrue(abs((skipNoErrorBounds.bottom.value - skipWithErrorBounds.bottom.value) - 44f) <= 2f)

        composeRule.runOnIdle { reloadError = null }
        composeRule.waitForIdle()

        composeRule.runOnIdle { controllerRef.beginTouchScrub(240_000L) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(MOBILE_PLAYER_HUD_SCRIM_TEST_TAG).assertIsDisplayed()

        composeRule.runOnIdle { controllerRef.cancelScrub() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG).assertIsDisplayed()

        composeRule.runOnIdle { controllerRef.openPicker(PlayerPicker.Audio) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_PLAYER_HUD_SCRIM_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG).assertDoesNotExist()

        composeRule.runOnIdle { controllerRef.closePicker() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_PLAYER_HUD_SCRIM_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG).assertIsDisplayed()

        composeRule.runOnIdle { controllerRef.evaluateSegments(520_000L) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playNextLabel).assertDoesNotExist()
        composeRule.onNodeWithTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG).assertIsDisplayed()

        composeRule.runOnIdle { controllerRef.hideHud() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithText(playNextLabel).assertIsDisplayed()

        composeRule.runOnIdle { controllerRef.bumpHud() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playNextLabel).assertDoesNotExist()
        composeRule.onNodeWithTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG).assertIsDisplayed()
    }

    @OptIn(UnstableApi::class)
    @Test
    fun mobilePlayerEndedUpNextSuppressesCenterTransportUntilCancelled() {
        val playNextLabel = composeRule.activity.getString(R.string.player_play_next)
        val cancelLabel = composeRule.activity.getString(R.string.action_cancel)
        val plan =
            samplePlaybackPlan(
                nextEpisode = sampleAdjacentEpisode(id = "ep-3", number = 3u, title = "Finale"),
                durationMs = 60_000UL,
                resumePositionMs = 59_950UL,
            )
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                Box(modifier = Modifier.size(width = 800.dp, height = 360.dp)) {
                    val controller =
                        rememberPlayerController(
                            plan = plan,
                            isReloading = false,
                            dispatch = {},
                            autoPlayNextEpisode = false,
                            isTv = false,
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
                        isTv = false,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        lateinit var playbackLooper: Looper
        composeRule.runOnIdle {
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

        composeRule.runOnIdle { controllerRef.bumpHud() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playNextLabel).assertIsDisplayed()
        composeRule.onNodeWithTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG).assertDoesNotExist()

        composeRule.onNodeWithText(cancelLabel).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(playNextLabel).assertDoesNotExist()
        composeRule.onNodeWithTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG).assertIsDisplayed()
    }

    @OptIn(UnstableApi::class)
    @Test
    fun mobilePlayerKeepsCenterPlayCenteredWithSingleAdjacentEpisode() {
        val prevLabel = composeRule.activity.getString(R.string.player_previous_episode)
        val playLabel = composeRule.activity.getString(R.string.action_play)
        val nextLabel = composeRule.activity.getString(R.string.player_next_episode)
        val plan =
            samplePlaybackPlan(
                previousEpisode = null,
                nextEpisode = sampleAdjacentEpisode(id = "ep-2", number = 2u, title = "Episode 2"),
            )
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                Box(modifier = Modifier.size(width = 360.dp, height = 520.dp)) {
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
        prepareReadyPausedMedia(controllerRef, durationMs = 7_200_000L, positionMs = 120_000L)

        composeRule.onNodeWithContentDescription(prevLabel).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(nextLabel).assertIsDisplayed()
        val playBounds = composeRule.onNodeWithContentDescription(playLabel).assertIsDisplayed().getUnclippedBoundsInRoot()
        val playCenterX = (playBounds.left.value + playBounds.right.value) / 2f
        assertTrue(abs(playCenterX - 180f) <= 1.5f)
    }

    @OptIn(UnstableApi::class)
    @Test
    fun tvPlayerBottomHudStaysUnchangedWithoutMobileCenterControlsOrScrim() {
        val seekBackLabel = composeRule.activity.getString(R.string.player_seek_back, 10)
        val playLabel = composeRule.activity.getString(R.string.action_play)
        val seekForwardLabel = composeRule.activity.getString(R.string.player_seek_forward, 30)
        val chaptersLabel = composeRule.activity.getString(R.string.player_chapters)
        val optionsLabel = composeRule.activity.getString(R.string.player_options)
        val plan = samplePlaybackPlan(withChapters = true)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                val controller =
                    rememberPlayerController(
                        plan = plan,
                        isReloading = false,
                        dispatch = {},
                        isTv = true,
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
        prepareReadyPausedMedia(controllerRef, durationMs = 7_200_000L, positionMs = 120_000L)

        composeRule.onNodeWithTag(MOBILE_PLAYER_HUD_SCRIM_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG).assertDoesNotExist()

        val inBottomHud = hasAnyAncestor(hasTestTag(PLAYER_BOTTOM_HUD_TEST_TAG))
        val seekBack = boundsOf(seekBackLabel, inBottomHud)
        val play = boundsOf(playLabel, inBottomHud)
        val seekForward = boundsOf(seekForwardLabel, inBottomHud)
        val chapters = boundsOf(chaptersLabel, inBottomHud)
        val options = boundsOf(optionsLabel, inBottomHud)

        val playCenterY = (play.top.value + play.bottom.value) / 2f
        val chaptersCenterY = (chapters.top.value + chapters.bottom.value) / 2f
        assertTrue(abs(playCenterY - chaptersCenterY) <= 4f)
        assertTrue(seekBack.right.value < play.left.value)
        assertTrue(play.right.value < seekForward.left.value)
        assertTrue(seekForward.right.value < chapters.left.value)
        assertTrue(chapters.right.value < options.left.value)
    }

    private fun assertTextColor(
        text: String,
        expectedColor: Color,
    ) {
        val node =
            composeRule
                .onNodeWithText(text, useUnmergedTree = true)
                .assertIsDisplayed()
                .fetchSemanticsNode()
        val layout = getTextLayoutResult(node)
        assertEquals(expectedColor, layout.layoutInput.style.color)
    }

    private fun assertAllTextColor(
        text: String,
        expectedColor: Color,
    ) {
        val nodes =
            composeRule
                .onAllNodesWithText(text, useUnmergedTree = true)
                .fetchSemanticsNodes()
        assertTrue(nodes.isNotEmpty())
        for (node in nodes) {
            val layout = getTextLayoutResult(node)
            assertEquals(expectedColor, layout.layoutInput.style.color)
        }
    }

    private fun getTextLayoutResult(node: SemanticsNode): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val action = node.config[SemanticsActions.GetTextLayoutResult]
        assertTrue(action.action?.invoke(results) == true)
        assertTrue(results.isNotEmpty())
        return results.first()
    }

    private fun boundsOf(
        label: String,
        ancestor: SemanticsMatcher,
    ): DpRect =
        composeRule
            .onNode(hasContentDescription(label) and ancestor)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()

    @OptIn(UnstableApi::class)
    private fun prepareReadyPausedMedia(
        controller: PlayerController,
        durationMs: Long,
        positionMs: Long,
    ) {
        composeRule.runOnIdle {
            controller.player.playWhenReady = false
            controller.player.setMediaSource(SilenceMediaSource(durationMs * 1_000L), positionMs)
            controller.player.prepare()
        }
        val deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos()
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            var ready = false
            composeRule.runOnUiThread {
                ready = controller.player.playbackState == Player.STATE_READY && !controller.hudState.isBuffering
            }
            if (ready) {
                composeRule.waitForIdle()
                return
            }
            Thread.sleep(5L)
        }
        composeRule.runOnUiThread {
            assertEquals(Player.STATE_READY, controller.player.playbackState)
            assertFalse(controller.hudState.isBuffering)
        }
    }

    @OptIn(UnstableApi::class)
    private fun prepareStalledBufferingMedia(
        controller: PlayerController,
        playWhenReady: Boolean,
    ) {
        composeRule.runOnIdle {
            controller.player.playWhenReady = playWhenReady
            controller.player.setMediaSource(StalledBufferingMediaSource())
            controller.player.prepare()
        }
        val deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos()
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            var buffering = false
            composeRule.runOnUiThread {
                buffering =
                    controller.player.playbackState == Player.STATE_BUFFERING &&
                    controller.hudState.isBuffering &&
                    controller.hudState.playWhenReady == playWhenReady
            }
            if (buffering) {
                composeRule.waitForIdle()
                return
            }
            Thread.sleep(5L)
        }
        composeRule.runOnUiThread {
            assertEquals(Player.STATE_BUFFERING, controller.player.playbackState)
            assertTrue(controller.hudState.isBuffering)
            assertEquals(playWhenReady, controller.hudState.playWhenReady)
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
}

@OptIn(UnstableApi::class)
private class StalledBufferingMediaSource : BaseMediaSource() {
    private val mediaItem = MediaItem.fromUri("https://example.invalid/buffering.mkv")

    override fun getMediaItem(): MediaItem = mediaItem

    override fun prepareSourceInternal(mediaTransferListener: TransferListener?) = Unit

    override fun maybeThrowSourceInfoRefreshError() = Unit

    override fun createPeriod(
        id: MediaSource.MediaPeriodId,
        allocator: Allocator,
        startPositionUs: Long,
    ): MediaPeriod = error("Not reached while buffering")

    override fun releasePeriod(mediaPeriod: MediaPeriod) = Unit

    override fun releaseSourceInternal() = Unit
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

private fun sampleMediaCard(
    id: String,
    title: String,
    year: UInt,
): MediaCard =
    MediaCard(
        id = id,
        title = title,
        subtitle = ItemSubtitle.Year(year),
        metadata =
            ItemMetadata(
                year = year,
                runtimeMinutes = 120u,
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

private fun sampleAdjacentEpisode(
    id: String,
    number: UInt,
    title: String,
): AdjacentEpisode =
    AdjacentEpisode(
        id = id,
        seasonNumber = 1u,
        episodeNumber = number,
        title = title,
        imageUrl = null,
    )

private fun samplePlaybackPlan(
    previousEpisode: AdjacentEpisode? = null,
    nextEpisode: AdjacentEpisode? = null,
    withChapters: Boolean = false,
    durationMs: ULong = 7_200_000UL,
    resumePositionMs: ULong = 120_000UL,
    segments: List<MediaSegment> = emptyList(),
): PlaybackPlan =
    PlaybackPlan(
        itemId = "ep-2",
        mediaSourceId = "src-1",
        playSessionId = "session-1",
        title = "Severance",
        subtitle = null,
        streamUrl = "http://127.0.0.1:1/video.mkv",
        authHeader = "MediaBrowser Token=\"test\"",
        playMethod = PlayMethod.DIRECT_PLAY,
        isHls = false,
        resumePositionMs = resumePositionMs,
        durationMs = durationMs,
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
            ),
        subtitleTracks = emptyList(),
        previousEpisode = previousEpisode,
        nextEpisode = nextEpisode,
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
        chapters =
            if (withChapters) {
                listOf(
                    PlaybackChapter(
                        index = 0u,
                        name = "Opening",
                        startPositionMs = 0UL,
                        imageUrl = null,
                    ),
                )
            } else {
                emptyList()
            },
        segments = segments,
    )
