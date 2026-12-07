package dev.butterfin.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import dev.butterfin.app.R
import dev.butterfin.app.state.AppDestination
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.AppUiState
import dev.butterfin.app.state.FavoritesState
import dev.butterfin.app.state.HomeState
import dev.butterfin.app.state.LibraryState
import dev.butterfin.app.state.NavDestination
import dev.butterfin.app.state.ReadyState
import dev.butterfin.app.ui.mobile.MOBILE_HOME_CARD_TAG_PREFIX
import dev.butterfin.app.ui.mobile.MOBILE_HOME_EMPTY_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_HOME_HERO_INDICATOR_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_HOME_HERO_PAGER_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_HOME_HERO_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_HOME_LIST_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_HOME_PULL_REFRESH_INDICATOR_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_HOME_RAIL_CHEVRON_TAG_PREFIX
import dev.butterfin.app.ui.mobile.MOBILE_HOME_RAIL_HEADER_TAG_PREFIX
import dev.butterfin.app.ui.mobile.MOBILE_HOME_TOP_BAR_OVERLAY_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_HOME_TOP_BAR_SCROLLED_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_HOME_TOP_BAR_TEST_TAG
import dev.butterfin.app.ui.mobile.MobileHomeScreen
import dev.butterfin.app.ui.mobile.MobileRoot
import dev.butterfin.app.ui.mobile.buildMobileHomeHeroItems
import dev.butterfin.app.ui.mobile.computeMobileHomeHeroMetrics
import dev.butterfin.app.ui.mobile.resolveRailHeaderDestination
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.MEDIA_ARTWORK_PLACEHOLDER_TITLE_TEST_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.butterfin_core.CardAspect
import uniffi.butterfin_core.CardBadge
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.ItemMetadata
import uniffi.butterfin_core.ItemSubtitle
import uniffi.butterfin_core.LibraryKind
import uniffi.butterfin_core.LibrarySummary
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaRail
import uniffi.butterfin_core.RailKind
import uniffi.butterfin_core.ServerEndpointKind
import uniffi.butterfin_core.SessionSummary
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h915dp-port-xhdpi")
class MobileHomeRedesignTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun buildMobileHomeHeroItemsInterleavesPrioritizesArtworkDeduplicatesCapsAndFallsBack() {
        val cwCard = heroCard(id = "cw-1", title = "Andor", backdropUrl = "https://jf.local/cw.webp")
        val movNoArt = heroCard(id = "mov-no-art", title = "No Art Movie", backdropUrl = null, imageUrl = null)
        val mov1 = heroCard(id = "mov-1", title = "Arrival", backdropUrl = "https://jf.local/m1.webp")
        val mov2 = heroCard(id = "mov-2", title = "Blade Runner", backdropUrl = null, imageUrl = "https://jf.local/m2.webp")
        val mov3 = heroCard(id = "mov-3", title = "Dune", backdropUrl = "https://jf.local/m3.webp")
        val mov4 = heroCard(id = "mov-4", title = "Interstellar", backdropUrl = "https://jf.local/m4.webp")
        val showDup = heroCard(id = "mov-1", title = "Arrival Dup", backdropUrl = "https://jf.local/dup.webp")
        val show1 = heroCard(id = "show-1", title = "Severance", kind = MediaKind.SERIES, backdropUrl = "https://jf.local/s1.webp")
        val show2 = heroCard(id = "show-2", title = "Silo", kind = MediaKind.SERIES, backdropUrl = "https://jf.local/s2.webp")
        val show3 = heroCard(id = "show-3", title = "Fallout", kind = MediaKind.SERIES, backdropUrl = "https://jf.local/s3.webp")
        val fav1 = heroCard(id = "fav-1", title = "Heat", backdropUrl = "https://jf.local/f1.webp")
        val col1 = heroCard(id = "col-1", title = "Sci-Fi Saga", kind = MediaKind.COLLECTION, backdropUrl = "https://jf.local/c1.webp")

        val primaryRails =
            listOf(
                MediaRail(id = "continue-watching", kind = RailKind.ContinueWatching, items = listOf(cwCard)),
                MediaRail(
                    id = "latest-movies",
                    kind = RailKind.Latest(libraryId = "lib-movies", libraryName = "Movies"),
                    items = listOf(movNoArt, mov1, mov2, mov3, mov4),
                ),
                MediaRail(
                    id = "latest-shows",
                    kind = RailKind.Latest(libraryId = "lib-shows", libraryName = "TV Shows"),
                    items = listOf(showDup, show1, show2, show3),
                ),
                MediaRail(id = "favorites", kind = RailKind.Favorites, items = listOf(fav1)),
            )

        val primaryHero = buildMobileHomeHeroItems(primaryRails)
        assertEquals(listOf("mov-1", "show-1", "mov-2", "show-2", "mov-3"), primaryHero.map { it.id })
        assertTrue(primaryHero.none { it.id == "cw-1" })

        val artworkFallbackRails =
            listOf(
                MediaRail(
                    id = "latest-movies",
                    kind = RailKind.Latest(libraryId = "lib-movies", libraryName = "Movies"),
                    items = listOf(movNoArt, mov1),
                ),
            )
        assertEquals(listOf("mov-1", "mov-no-art"), buildMobileHomeHeroItems(artworkFallbackRails).map { it.id })

        val favoritesFallbackRails =
            listOf(
                MediaRail(id = "continue-watching", kind = RailKind.ContinueWatching, items = listOf(cwCard)),
                MediaRail(id = "favorites", kind = RailKind.Favorites, items = listOf(fav1)),
            )
        assertEquals(listOf("fav-1"), buildMobileHomeHeroItems(favoritesFallbackRails).map { it.id })

        val continueWatchingFallbackRails =
            listOf(
                MediaRail(id = "continue-watching", kind = RailKind.ContinueWatching, items = listOf(cwCard)),
                MediaRail(id = "collections", kind = RailKind.Collections, items = listOf(col1)),
            )
        assertEquals(listOf("cw-1"), buildMobileHomeHeroItems(continueWatchingFallbackRails).map { it.id })

        val collectionsOnlyRails =
            listOf(
                MediaRail(id = "collections", kind = RailKind.Collections, items = listOf(col1)),
            )
        assertTrue(buildMobileHomeHeroItems(collectionsOnlyRails).isEmpty())
        assertTrue(buildMobileHomeHeroItems(emptyList()).isEmpty())
    }

    @Test
    fun mobileHomeHeroMetricsAndResponsiveLayoutAdaptToPortraitAndLandscape() {
        val standardPortrait = computeMobileHomeHeroMetrics(viewportWidth = 411.dp, viewportHeight = 915.dp)
        assertFalse(standardPortrait.isCompactLandscape)
        assertEquals(457.5.dp, standardPortrait.height)

        val shortPortrait = computeMobileHomeHeroMetrics(viewportWidth = 360.dp, viewportHeight = 640.dp)
        assertFalse(shortPortrait.isCompactLandscape)
        assertEquals(380.dp, shortPortrait.height)

        val tallPortrait = computeMobileHomeHeroMetrics(viewportWidth = 600.dp, viewportHeight = 1200.dp)
        assertFalse(tallPortrait.isCompactLandscape)
        assertEquals(480.dp, tallPortrait.height)

        val standardLandscape = computeMobileHomeHeroMetrics(viewportWidth = 800.dp, viewportHeight = 360.dp)
        assertTrue(standardLandscape.isCompactLandscape)
        assertEquals(234f, standardLandscape.height.value, 0.01f)

        val shortLandscape = computeMobileHomeHeroMetrics(viewportWidth = 700.dp, viewportHeight = 300.dp)
        assertTrue(shortLandscape.isCompactLandscape)
        assertEquals(220.dp, shortLandscape.height)

        val tallLandscape = computeMobileHomeHeroMetrics(viewportWidth = 1200.dp, viewportHeight = 600.dp)
        assertTrue(tallLandscape.isCompactLandscape)
        assertEquals(270.dp, tallLandscape.height)

        val insetLandscape =
            computeMobileHomeHeroMetrics(
                viewportWidth = 800.dp,
                viewportHeight = 256.dp,
                topBarInset = 96.dp,
            )
        assertTrue(insetLandscape.isCompactLandscape)
        assertEquals(228.dp, insetLandscape.height)

        val playLabel = composeRule.activity.getString(R.string.action_play)
        val detailsLabel = composeRule.activity.getString(R.string.action_details)
        val overviewText = "A linguist works with the military to communicate with alien visitors."
        val singleMovie =
            heroCard(
                id = "mov-1",
                title = "Arrival",
                overview = overviewText,
                backdropUrl = "https://jf.local/arrival.webp",
            )
        val secondMovie =
            heroCard(
                id = "mov-2",
                title = "Dune",
                overview = "Paul Atreides travels to Arrakis.",
                backdropUrl = "https://jf.local/dune.webp",
            )
        var viewportWidth by mutableStateOf(411.dp)
        var viewportHeight by mutableStateOf(835.dp)
        var topBarInset by mutableStateOf(64.dp)
        var heroCards by mutableStateOf(listOf(singleMovie, secondMovie))

        composeRule.setContent {
            ButterfinTheme {
                Box(modifier = Modifier.size(width = viewportWidth, height = viewportHeight)) {
                    MobileHomeScreen(
                        home =
                            HomeState(
                                libraries = sampleHomeLibraries(),
                                rails =
                                    listOf(
                                        MediaRail(
                                            id = "latest-movies",
                                            kind = RailKind.Latest(libraryId = "lib-movies", libraryName = "Movies"),
                                            items = heroCards,
                                        ),
                                    ),
                            ),
                        topBarInset = topBarInset,
                        dispatch = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val portraitHeroBounds =
            composeRule
                .onNodeWithTag(MOBILE_HOME_HERO_TEST_TAG)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
        assertTrue(portraitHeroBounds.height.value in 380f..480f)
        composeRule.onNodeWithText(overviewText).assertIsDisplayed()
        composeRule.onNodeWithTag(MOBILE_HOME_HERO_INDICATOR_TEST_TAG).assertIsDisplayed()

        val inHero = hasAnyAncestor(hasTestTag(MOBILE_HOME_HERO_TEST_TAG))
        val heroMergedNode = composeRule.onNode(hasText("Arrival") and inHero).fetchSemanticsNode()
        val heroTexts =
            heroMergedNode.config
                .getOrNull(SemanticsProperties.Text)
                .orEmpty()
                .map { it.text }
        val heroDescriptions = heroMergedNode.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        assertEquals(1, heroTexts.count { it == "Arrival" })
        assertTrue(heroDescriptions.none { it == "Arrival" })

        composeRule.runOnIdle { heroCards = listOf(singleMovie) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_HOME_HERO_INDICATOR_TEST_TAG).assertDoesNotExist()

        composeRule.runOnIdle {
            viewportWidth = 800.dp
            viewportHeight = 256.dp
            topBarInset = 96.dp
            heroCards = listOf(singleMovie, secondMovie)
        }
        composeRule.waitForIdle()

        val landscapeHeroBounds =
            composeRule
                .onNodeWithTag(MOBILE_HOME_HERO_TEST_TAG)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
        assertTrue(landscapeHeroBounds.height.value in 220f..270f)
        composeRule.onNodeWithText(overviewText).assertDoesNotExist()
        val heroTitleBounds =
            composeRule
                .onNode(hasText("Arrival") and inHero, useUnmergedTree = true)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
        val playBounds =
            composeRule
                .onNode(hasText(playLabel) and inHero)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
        val detailsBounds =
            composeRule
                .onNode(hasText(detailsLabel) and inHero)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
        val indicatorBounds =
            composeRule
                .onNodeWithTag(MOBILE_HOME_HERO_INDICATOR_TEST_TAG)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
        assertTrue(heroTitleBounds.top.value >= 96f)
        assertTrue(playBounds.height.value >= 40f)
        assertTrue(detailsBounds.height.value >= 40f)
        assertTrue(playBounds.top.value >= 96f)
        assertTrue(detailsBounds.top.value >= 96f)
        assertTrue(playBounds.bottom.value <= indicatorBounds.top.value)
        assertTrue(detailsBounds.bottom.value <= indicatorBounds.top.value)
    }

    @Test
    fun mobileHomeHeroDispatchesPlayResumeEpisodesOpenDetailsTapLongPressAndSwipe() {
        val events = mutableListOf<AppEvent>()
        val playLabel = composeRule.activity.getString(R.string.action_play)
        val resumeLabel = composeRule.activity.getString(R.string.action_resume_plain)
        val episodesLabel = composeRule.activity.getString(R.string.action_episodes)
        val openLabel = composeRule.activity.getString(R.string.action_open)
        val detailsLabel = composeRule.activity.getString(R.string.action_details)
        val pageOneDesc = composeRule.activity.getString(R.string.home_hero_page_indicator, 1, 4)
        val pageTwoDesc = composeRule.activity.getString(R.string.home_hero_page_indicator, 2, 4)

        val freshMovie =
            heroCard(
                id = "mov-fresh",
                title = "Arrival",
                canResume = false,
                backdropUrl = "https://jf.local/m1.webp",
            )
        val resumableMovie =
            heroCard(
                id = "mov-resume",
                title = "Dune",
                canResume = true,
                backdropUrl = "https://jf.local/m2.webp",
            )
        val seriesCard =
            heroCard(
                id = "ser-1",
                title = "Severance",
                kind = MediaKind.SERIES,
                clickAction = CardClickAction.OPEN_SERIES,
                backdropUrl = "https://jf.local/s1.webp",
            )
        val collectionCard =
            heroCard(
                id = "col-1",
                title = "Middle-earth",
                kind = MediaKind.COLLECTION,
                clickAction = CardClickAction.OPEN_COLLECTION,
                backdropUrl = "https://jf.local/c1.webp",
            )

        var isOpeningPlayback by mutableStateOf(false)
        composeRule.setContent {
            ButterfinTheme {
                MobileHomeScreen(
                    home =
                        HomeState(
                            libraries = sampleHomeLibraries(),
                            rails =
                                listOf(
                                    MediaRail(
                                        id = "latest-movies",
                                        kind = RailKind.Latest(libraryId = "lib-movies", libraryName = "Movies"),
                                        items = listOf(freshMovie, resumableMovie, seriesCard, collectionCard),
                                    ),
                                ),
                        ),
                    isOpeningPlayback = isOpeningPlayback,
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        val inHero = hasAnyAncestor(hasTestTag(MOBILE_HOME_HERO_TEST_TAG))
        composeRule.onNodeWithTag(MOBILE_HOME_HERO_INDICATOR_TEST_TAG).assert(hasContentDescription(pageOneDesc))

        events.clear()
        composeRule.onNode(hasText(playLabel) and inHero).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.PlayItem("mov-fresh", resume = false)), events)

        events.clear()
        composeRule.onNode(hasText(detailsLabel) and inHero).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.OpenDetail("mov-fresh", "Arrival")), events)

        events.clear()
        composeRule.onNodeWithTag(MOBILE_HOME_HERO_PAGER_TEST_TAG).performTouchInput {
            click(Offset(centerX, top + 60f))
        }
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.OpenDetail("mov-fresh", "Arrival")), events)

        events.clear()
        composeRule.onNodeWithTag(MOBILE_HOME_HERO_PAGER_TEST_TAG).performTouchInput {
            longClick(Offset(centerX, top + 60f))
        }
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.CardLongPress(freshMovie)), events)

        composeRule.runOnIdle { isOpeningPlayback = true }
        composeRule.waitForIdle()
        composeRule.onNode(hasText(playLabel) and inHero).assertIsNotEnabled()
        composeRule.runOnIdle { isOpeningPlayback = false }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MOBILE_HOME_HERO_PAGER_TEST_TAG).performTouchInput {
            swipeLeft()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_HOME_HERO_INDICATOR_TEST_TAG).assert(hasContentDescription(pageTwoDesc))
        events.clear()
        composeRule.onNode(hasText(resumeLabel) and inHero).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.PlayItem("mov-resume", resume = true)), events)

        composeRule.onNodeWithTag(MOBILE_HOME_HERO_PAGER_TEST_TAG).performTouchInput {
            swipeLeft()
        }
        composeRule.waitForIdle()
        events.clear()
        composeRule.onNode(hasText(episodesLabel) and inHero).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.OpenSeries("ser-1", "Severance")), events)

        composeRule.onNodeWithTag(MOBILE_HOME_HERO_PAGER_TEST_TAG).performTouchInput {
            swipeLeft()
        }
        composeRule.waitForIdle()
        events.clear()
        composeRule.onNode(hasText(openLabel) and inHero).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.CardClick(collectionCard)), events)

        events.clear()
        composeRule.onNodeWithTag(MOBILE_HOME_HERO_PAGER_TEST_TAG).performTouchInput {
            click(Offset(centerX, top + 60f))
        }
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.CardClick(collectionCard)), events)
    }

    @Test
    fun mobileHomeFloatingTopBarTransitionsOnScrollOffsetsRefreshAndPadsEmptyState() {
        val libraries = sampleHomeLibraries()
        val rails =
            listOf(
                MediaRail(
                    id = "continue-watching",
                    kind = RailKind.ContinueWatching,
                    items = listOf(continueWatchingCard()),
                ),
                MediaRail(
                    id = "latest-movies",
                    kind = RailKind.Latest(libraryId = "lib-movies", libraryName = "Movies"),
                    items = listOf(heroCard(id = "mov-1", title = "Arrival", backdropUrl = "https://jf.local/m1.webp")),
                ),
                MediaRail(
                    id = "latest-shows",
                    kind = RailKind.Latest(libraryId = "lib-shows", libraryName = "TV Shows"),
                    items = listOf(heroCard(id = "ser-1", title = "Severance", kind = MediaKind.SERIES)),
                ),
                MediaRail(
                    id = "favorites",
                    kind = RailKind.Favorites,
                    items = listOf(heroCard(id = "fav-1", title = "Heat")),
                ),
                MediaRail(
                    id = "collections",
                    kind = RailKind.Collections,
                    items = listOf(heroCard(id = "col-1", title = "Sci-Fi Saga", kind = MediaKind.COLLECTION)),
                ),
            )
        var readyState by mutableStateOf(
            ReadyState(
                session = sampleHomeSession(),
                backStack = listOf(AppDestination.Home),
                home = HomeState(libraries = libraries, rails = rails, isRefreshing = true),
                favorites = FavoritesState(hasLoaded = true),
                library = LibraryState(libraryId = "lib-movies", name = "Movies"),
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                MobileRoot(
                    state = AppUiState.Ready(readyState),
                    dispatch = {},
                )
            }
        }
        composeRule.waitForIdle()

        val topBarBounds =
            composeRule
                .onNodeWithTag(MOBILE_HOME_TOP_BAR_TEST_TAG)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
        val heroBounds =
            composeRule
                .onNodeWithTag(MOBILE_HOME_HERO_TEST_TAG)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
        assertTrue(abs(heroBounds.top.value) <= 1f)
        assertTrue(topBarBounds.bottom.value > 0f)
        composeRule.onNodeWithTag(MOBILE_HOME_TOP_BAR_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(MOBILE_HOME_TOP_BAR_SCROLLED_TEST_TAG).assertDoesNotExist()

        val indicatorBounds =
            composeRule
                .onNodeWithTag(MOBILE_HOME_PULL_REFRESH_INDICATOR_TEST_TAG)
                .getUnclippedBoundsInRoot()
        assertTrue(indicatorBounds.top.value >= topBarBounds.bottom.value - 1f)

        composeRule.runOnIdle {
            readyState = readyState.copy(home = readyState.home.copy(isRefreshing = false))
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MOBILE_HOME_LIST_TEST_TAG).performScrollToKey("collections")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_HOME_TOP_BAR_SCROLLED_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(MOBILE_HOME_TOP_BAR_OVERLAY_TEST_TAG).assertDoesNotExist()

        composeRule.runOnIdle {
            readyState =
                readyState.copy(
                    home = HomeState(libraries = libraries, rails = emptyList(), isRefreshing = false),
                    transientError = "Server unreachable",
                )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_HOME_HERO_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(MOBILE_HOME_TOP_BAR_SCROLLED_TEST_TAG).assertIsDisplayed()
        val errorBounds =
            composeRule
                .onNodeWithText("Server unreachable")
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
        val emptyBounds =
            composeRule
                .onNodeWithTag(MOBILE_HOME_EMPTY_TEST_TAG)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
        assertTrue(errorBounds.top.value >= topBarBounds.bottom.value)
        assertTrue(emptyBounds.top.value >= errorBounds.bottom.value)

        for (tab in listOf(
            AppDestination.Favorites,
            AppDestination.Library("lib-movies", "Movies"),
            AppDestination.Settings,
        )) {
            composeRule.runOnIdle {
                readyState = readyState.copy(backStack = listOf(tab))
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(MOBILE_HOME_TOP_BAR_TEST_TAG).assertDoesNotExist()
            composeRule.onNodeWithTag(MOBILE_HOME_TOP_BAR_OVERLAY_TEST_TAG).assertDoesNotExist()
            composeRule.onNodeWithTag(MOBILE_HOME_TOP_BAR_SCROLLED_TEST_TAG).assertDoesNotExist()
        }
    }

    @Test
    fun mobileHomeContinueWatchingOverlayCardsAndPosterDimensionsRenderCleanly() {
        val events = mutableListOf<AppEvent>()
        val cwCard = continueWatchingCard()
        val posterCard = heroCard(id = "mov-1", title = "Arrival", backdropUrl = "https://jf.local/m1.webp")
        val episodeSubtitle =
            composeRule.activity.getString(
                R.string.episode_subtitle_with_title,
                composeRule.activity.getString(R.string.episode_season_number, 1, 2),
                "The Next Episode",
            )

        composeRule.setContent {
            ButterfinTheme {
                MobileHomeScreen(
                    home =
                        HomeState(
                            libraries = sampleHomeLibraries(),
                            rails =
                                listOf(
                                    MediaRail(
                                        id = "continue-watching",
                                        kind = RailKind.ContinueWatching,
                                        items = listOf(cwCard),
                                    ),
                                    MediaRail(
                                        id = "latest-movies",
                                        kind = RailKind.Latest(libraryId = "lib-movies", libraryName = "Movies"),
                                        items = listOf(posterCard),
                                    ),
                                ),
                        ),
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        val cwTag = "${MOBILE_HOME_CARD_TAG_PREFIX}continue-watching-${cwCard.id}"
        val cwNode = composeRule.onNodeWithTag(cwTag).assertIsDisplayed()
        val cwBounds = cwNode.getUnclippedBoundsInRoot()
        assertTrue(abs(cwBounds.width.value - 264f) <= 1f)
        assertTrue(abs(cwBounds.height.value - 148f) <= 1f)

        val cwMergedNode = cwNode.fetchSemanticsNode()
        val cwTexts =
            cwMergedNode.config
                .getOrNull(SemanticsProperties.Text)
                .orEmpty()
                .map { it.text }
        val cwDescriptions = cwMergedNode.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        assertEquals(1, cwTexts.count { it == "Andor" })
        assertTrue(cwDescriptions.none { it == "Andor" })

        val inCwCard = hasAnyAncestor(hasTestTag(cwTag))
        val cwTitleBounds =
            composeRule
                .onNode(hasText("Andor") and inCwCard, useUnmergedTree = true)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
        val cwSubtitleBounds =
            composeRule
                .onNode(hasText(episodeSubtitle) and inCwCard, useUnmergedTree = true)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
        assertTrue(cwTitleBounds.top.value >= cwBounds.top.value)
        assertTrue(cwSubtitleBounds.bottom.value <= cwBounds.bottom.value)
        composeRule
            .onNode(hasTestTag(MEDIA_ARTWORK_PLACEHOLDER_TITLE_TEST_TAG) and inCwCard, useUnmergedTree = true)
            .assertDoesNotExist()

        events.clear()
        cwNode.performClick()
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.CardClick(cwCard)), events)

        events.clear()
        cwNode.performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.CardLongPress(cwCard)), events)

        composeRule.onNodeWithTag(MOBILE_HOME_LIST_TEST_TAG).performScrollToKey("latest-movies")
        composeRule.waitForIdle()
        val posterBounds =
            composeRule
                .onNodeWithTag("${MOBILE_HOME_CARD_TAG_PREFIX}latest-movies-${posterCard.id}")
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
        assertTrue(abs(posterBounds.width.value - 132f) <= 1f)
        assertTrue(posterBounds.height.value > 198f)
    }

    @Test
    fun mobileHomeTappableRailHeadersNavigateAndRespectLegacyFallback() {
        val libraries = sampleHomeLibraries()
        assertEquals(
            NavDestination.Library("lib-movies", "Movies"),
            resolveRailHeaderDestination(RailKind.Latest(libraryId = "lib-movies", libraryName = "Old Movies"), libraries),
        )
        assertEquals(
            NavDestination.Library("lib-shows", "TV Shows"),
            resolveRailHeaderDestination(RailKind.Latest(libraryId = "", libraryName = "tv shows"), libraries),
        )
        assertNull(
            resolveRailHeaderDestination(RailKind.Latest(libraryId = "", libraryName = "Orphan"), libraries),
        )
        assertEquals(
            NavDestination.Favorites,
            resolveRailHeaderDestination(RailKind.Favorites, libraries),
        )
        assertNull(resolveRailHeaderDestination(RailKind.ContinueWatching, libraries))
        assertNull(resolveRailHeaderDestination(RailKind.Collections, libraries))

        val events = mutableListOf<AppEvent>()
        val buttonRoleMatcher =
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
        val homeState =
            HomeState(
                libraries = libraries,
                rails =
                    listOf(
                        MediaRail(
                            id = "continue-watching",
                            kind = RailKind.ContinueWatching,
                            items = listOf(continueWatchingCard()),
                        ),
                        MediaRail(
                            id = "latest-movies",
                            kind = RailKind.Latest(libraryId = "lib-movies", libraryName = "Movies"),
                            items = listOf(heroCard(id = "mov-1", title = "Arrival")),
                        ),
                        MediaRail(
                            id = "latest-shows-legacy",
                            kind = RailKind.Latest(libraryId = "", libraryName = "TV Shows"),
                            items = listOf(heroCard(id = "ser-1", title = "Severance", kind = MediaKind.SERIES)),
                        ),
                        MediaRail(
                            id = "latest-orphan",
                            kind = RailKind.Latest(libraryId = "", libraryName = "Orphan"),
                            items = listOf(heroCard(id = "orph-1", title = "Mystery")),
                        ),
                        MediaRail(
                            id = "favorites",
                            kind = RailKind.Favorites,
                            items = listOf(heroCard(id = "fav-1", title = "Heat")),
                        ),
                        MediaRail(
                            id = "collections",
                            kind = RailKind.Collections,
                            items = listOf(heroCard(id = "col-1", title = "Sci-Fi Saga", kind = MediaKind.COLLECTION)),
                        ),
                    ),
            )

        composeRule.setContent {
            ButterfinTheme {
                MobileHomeScreen(
                    home = homeState,
                    dispatch = { events.add(it) },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MOBILE_HOME_LIST_TEST_TAG).performScrollToKey("continue-watching")
        composeRule.waitForIdle()
        composeRule
            .onNodeWithTag("${MOBILE_HOME_RAIL_HEADER_TAG_PREFIX}continue-watching")
            .assertIsDisplayed()
            .assertHasNoClickAction()
        composeRule.onNodeWithTag("${MOBILE_HOME_RAIL_CHEVRON_TAG_PREFIX}continue-watching").assertDoesNotExist()

        composeRule.onNodeWithTag(MOBILE_HOME_LIST_TEST_TAG).performScrollToKey("latest-movies")
        composeRule.waitForIdle()
        composeRule
            .onNodeWithTag("${MOBILE_HOME_RAIL_HEADER_TAG_PREFIX}latest-movies")
            .assertIsDisplayed()
            .assert(buttonRoleMatcher)
            .performClick()
        composeRule.waitForIdle()
        composeRule
            .onNodeWithTag("${MOBILE_HOME_RAIL_CHEVRON_TAG_PREFIX}latest-movies", useUnmergedTree = true)
            .assertIsDisplayed()
        assertEquals(AppEvent.SelectNav(NavDestination.Library("lib-movies", "Movies")), events.last())

        composeRule.onNodeWithTag(MOBILE_HOME_LIST_TEST_TAG).performScrollToKey("latest-shows-legacy")
        composeRule.waitForIdle()
        composeRule
            .onNodeWithTag("${MOBILE_HOME_RAIL_HEADER_TAG_PREFIX}latest-shows-legacy")
            .assertIsDisplayed()
            .assert(buttonRoleMatcher)
            .performClick()
        composeRule.waitForIdle()
        composeRule
            .onNodeWithTag("${MOBILE_HOME_RAIL_CHEVRON_TAG_PREFIX}latest-shows-legacy", useUnmergedTree = true)
            .assertIsDisplayed()
        assertEquals(AppEvent.SelectNav(NavDestination.Library("lib-shows", "TV Shows")), events.last())

        composeRule.onNodeWithTag(MOBILE_HOME_LIST_TEST_TAG).performScrollToKey("latest-orphan")
        composeRule.waitForIdle()
        composeRule
            .onNodeWithTag("${MOBILE_HOME_RAIL_HEADER_TAG_PREFIX}latest-orphan")
            .assertIsDisplayed()
            .assertHasNoClickAction()
        composeRule.onNodeWithTag("${MOBILE_HOME_RAIL_CHEVRON_TAG_PREFIX}latest-orphan").assertDoesNotExist()

        composeRule.onNodeWithTag(MOBILE_HOME_LIST_TEST_TAG).performScrollToKey("favorites")
        composeRule.waitForIdle()
        composeRule
            .onNodeWithTag("${MOBILE_HOME_RAIL_HEADER_TAG_PREFIX}favorites")
            .assertIsDisplayed()
            .assert(buttonRoleMatcher)
            .performClick()
        composeRule.waitForIdle()
        composeRule
            .onNodeWithTag("${MOBILE_HOME_RAIL_CHEVRON_TAG_PREFIX}favorites", useUnmergedTree = true)
            .assertIsDisplayed()
        assertEquals(AppEvent.SelectNav(NavDestination.Favorites), events.last())

        composeRule.onNodeWithTag(MOBILE_HOME_LIST_TEST_TAG).performScrollToKey("collections")
        composeRule.waitForIdle()
        composeRule
            .onNodeWithTag("${MOBILE_HOME_RAIL_HEADER_TAG_PREFIX}collections")
            .assertIsDisplayed()
            .assertHasNoClickAction()
        composeRule.onNodeWithTag("${MOBILE_HOME_RAIL_CHEVRON_TAG_PREFIX}collections").assertDoesNotExist()
    }
}

private fun sampleHomeSession(): SessionSummary =
    SessionSummary(
        accountId = "srv-1:usr-1",
        serverId = "srv-1",
        serverUrl = "https://jf.local",
        localUrl = "https://jf.local",
        remoteUrl = null,
        activeEndpointKind = ServerEndpointKind.LOCAL,
        serverName = "Home Jellyfin",
        userId = "usr-1",
        username = "alice",
        avatarUrl = null,
        hasPin = false,
    )

private fun sampleHomeLibraries(): List<LibrarySummary> =
    listOf(
        LibrarySummary(id = "lib-movies", name = "Movies", kind = LibraryKind.MOVIES),
        LibrarySummary(id = "lib-shows", name = "TV Shows", kind = LibraryKind.TV_SHOWS),
    )

private fun heroCard(
    id: String,
    title: String,
    kind: MediaKind = MediaKind.MOVIE,
    clickAction: CardClickAction =
        when (kind) {
            MediaKind.SERIES,
            MediaKind.SEASON,
            -> CardClickAction.OPEN_SERIES

            MediaKind.COLLECTION -> CardClickAction.OPEN_COLLECTION

            MediaKind.MOVIE,
            MediaKind.EPISODE,
            MediaKind.OTHER,
            -> CardClickAction.PLAY
        },
    overview: String? = null,
    backdropUrl: String? = null,
    imageUrl: String? = null,
    canResume: Boolean = false,
): MediaCard =
    MediaCard(
        id = id,
        title = title,
        subtitle = ItemSubtitle.Year(2024u),
        metadata =
            ItemMetadata(
                year = 2024u,
                runtimeMinutes = 118u,
                communityRating = 8.2f,
                officialRating = "PG-13",
            ),
        overview = overview,
        badge = null,
        kind = kind,
        aspect = CardAspect.POSTER,
        clickAction = clickAction,
        seriesId = null,
        seriesName = null,
        imageUrl = imageUrl,
        backdropUrl = backdropUrl,
        progressFraction = if (canResume) 0.35f else null,
        canResume = canResume,
        isPlayed = false,
        isFavorite = false,
    )

private fun continueWatchingCard(): MediaCard =
    MediaCard(
        id = "ep-1",
        title = "Andor",
        subtitle =
            ItemSubtitle.Episode(
                seasonNumber = 1u,
                episodeNumber = 2u,
                episodeTitle = "The Next Episode",
            ),
        metadata =
            ItemMetadata(
                year = null,
                runtimeMinutes = 48u,
                communityRating = 8.6f,
                officialRating = "TV-14",
            ),
        overview = "Cassian navigates Ferrix.",
        badge = CardBadge.RemainingMinutes(24u),
        kind = MediaKind.EPISODE,
        aspect = CardAspect.BACKDROP,
        clickAction = CardClickAction.PLAY,
        seriesId = "ser-andor",
        seriesName = "Andor",
        imageUrl = null,
        backdropUrl = null,
        progressFraction = 0.45f,
        canResume = true,
        isPlayed = false,
        isFavorite = false,
    )
