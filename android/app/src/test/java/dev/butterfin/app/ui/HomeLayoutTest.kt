package dev.butterfin.app.ui

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.unit.dp
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DEFAULT_APP_SETTINGS
import dev.butterfin.app.state.DEFAULT_HOME_LAYOUT_PREFERENCES
import dev.butterfin.app.state.HomeState
import dev.butterfin.app.state.defaultHomeLayoutSections
import dev.butterfin.app.state.isDefaultHomeLayout
import dev.butterfin.app.state.moveHomeSection
import dev.butterfin.app.state.reconcileHomeLayoutSections
import dev.butterfin.app.ui.mobile.MOBILE_HOME_CARD_TAG_PREFIX
import dev.butterfin.app.ui.mobile.MOBILE_HOME_LAYOUT_SHEET_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_HOME_LIST_TEST_TAG
import dev.butterfin.app.ui.mobile.MobileHomeScreen
import dev.butterfin.app.ui.mobile.MobileSettingsScreen
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.tv.TV_HOME_LAYOUT_OVERLAY_TEST_TAG
import dev.butterfin.app.ui.tv.TvHomeLayoutOverlay
import dev.butterfin.app.ui.tv.TvHomeScreen
import dev.butterfin.app.ui.tv.TvSettingsScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.CardAspect
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.HomeLayoutPreferences
import uniffi.butterfin_core.HomeSectionConfig
import uniffi.butterfin_core.HomeSectionId
import uniffi.butterfin_core.ItemMetadata
import uniffi.butterfin_core.LibraryKind
import uniffi.butterfin_core.LibrarySummary
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaRail
import uniffi.butterfin_core.RailKind
import uniffi.butterfin_core.ServerEndpointKind
import uniffi.butterfin_core.SessionSummary

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w960dp-h540dp-land-television-xhdpi")
class HomeLayoutTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun reconcileHomeLayoutSectionsHandlesDefaultsReorderingDeduplicationAndLibraryChanges() {
        val libraries =
            listOf(
                LibrarySummary(id = "lib-movies", name = "Movies", kind = LibraryKind.MOVIES),
                LibrarySummary(id = "lib-shows", name = "TV Shows", kind = LibraryKind.TV_SHOWS),
                LibrarySummary(id = "lib-collections", name = "Collections", kind = LibraryKind.COLLECTIONS),
                LibrarySummary(id = "lib-docs", name = "Documentaries", kind = LibraryKind.OTHER),
            )

        val defaults = defaultHomeLayoutSections(libraries)
        assertEquals(
            listOf(
                HomeSectionConfig(id = HomeSectionId.ContinueWatching, visible = true),
                HomeSectionConfig(id = HomeSectionId.LatestLibrary("lib-movies"), visible = true),
                HomeSectionConfig(id = HomeSectionId.LatestLibrary("lib-shows"), visible = true),
                HomeSectionConfig(id = HomeSectionId.LatestLibrary("lib-docs"), visible = true),
                HomeSectionConfig(id = HomeSectionId.Favorites, visible = false),
                HomeSectionConfig(id = HomeSectionId.Collections, visible = false),
            ),
            defaults,
        )

        val saved =
            HomeLayoutPreferences(
                sections =
                    listOf(
                        HomeSectionConfig(id = HomeSectionId.Favorites, visible = true),
                        HomeSectionConfig(id = HomeSectionId.LatestLibrary("lib-shows"), visible = true),
                        HomeSectionConfig(id = HomeSectionId.LatestLibrary("lib-deleted"), visible = true),
                        HomeSectionConfig(id = HomeSectionId.LatestLibrary("lib-shows"), visible = false),
                        HomeSectionConfig(id = HomeSectionId.LatestLibrary("lib-movies"), visible = false),
                    ),
            )
        assertEquals(
            listOf(
                HomeSectionConfig(id = HomeSectionId.Favorites, visible = true),
                HomeSectionConfig(id = HomeSectionId.LatestLibrary("lib-shows"), visible = true),
                HomeSectionConfig(id = HomeSectionId.LatestLibrary("lib-movies"), visible = false),
                HomeSectionConfig(id = HomeSectionId.LatestLibrary("lib-docs"), visible = true),
                HomeSectionConfig(id = HomeSectionId.ContinueWatching, visible = true),
                HomeSectionConfig(id = HomeSectionId.Collections, visible = false),
            ),
            reconcileHomeLayoutSections(saved, libraries),
        )

        val moved = moveHomeSection(defaults, fromIndex = 2, toIndex = 1)
        assertEquals(HomeSectionId.LatestLibrary("lib-shows"), moved[1].id)
        assertEquals(HomeSectionId.LatestLibrary("lib-movies"), moved[2].id)
        assertEquals(defaults, moveHomeSection(defaults, fromIndex = 0, toIndex = -1))
    }

    @Test
    fun emptyLibrariesPreserveSavedLatestLibraryEntriesWithoutPruningOrFalseDefault() {
        val saved =
            HomeLayoutPreferences(
                sections =
                    listOf(
                        HomeSectionConfig(id = HomeSectionId.ContinueWatching, visible = true),
                        HomeSectionConfig(id = HomeSectionId.LatestLibrary("lib-shows"), visible = true),
                        HomeSectionConfig(id = HomeSectionId.LatestLibrary("lib-movies"), visible = false),
                        HomeSectionConfig(id = HomeSectionId.Favorites, visible = true),
                    ),
            )

        assertEquals(
            listOf(
                HomeSectionConfig(id = HomeSectionId.ContinueWatching, visible = true),
                HomeSectionConfig(id = HomeSectionId.LatestLibrary("lib-shows"), visible = true),
                HomeSectionConfig(id = HomeSectionId.LatestLibrary("lib-movies"), visible = false),
                HomeSectionConfig(id = HomeSectionId.Favorites, visible = true),
                HomeSectionConfig(id = HomeSectionId.Collections, visible = false),
            ),
            reconcileHomeLayoutSections(saved, emptyList()),
        )
        assertFalse(isDefaultHomeLayout(saved, emptyList()))
        assertTrue(isDefaultHomeLayout(DEFAULT_HOME_LAYOUT_PREFERENCES, emptyList()))

        var homeLayout by mutableStateOf(saved)
        val appearanceCategory = composeRule.activity.getString(R.string.settings_category_appearance)
        val customVisibleSummary =
            composeRule.activity.resources.getQuantityString(
                R.plurals.settings_home_layout_summary_visible,
                3,
                3,
                5,
            )
        val continueWatchingLabel = composeRule.activity.getString(R.string.rail_continue_watching)

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                TvSettingsScreen(
                    session = sampleSession(),
                    settings = DEFAULT_APP_SETTINGS,
                    bitrateOptions = listOf(BitrateOption(null)),
                    seekIntervalOptions = listOf(10u),
                    libraries = emptyList(),
                    homeLayout = homeLayout,
                    dispatch = { event ->
                        if (event is AppEvent.SaveHomeLayout) {
                            homeLayout = event.preferences
                        }
                    },
                    railFocus = railFocus,
                    initialFocus = initialFocus,
                )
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
        repeat(4) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(customVisibleSummary).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        val inOverlay = hasAnyAncestor(hasTestTag(TV_HOME_LAYOUT_OVERLAY_TEST_TAG))
        composeRule.onNode(hasText(continueWatchingLabel) and inOverlay).assertIsFocused()
        composeRule.onNode(hasText("lib-shows", substring = true) and inOverlay).assertDoesNotExist()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(
            listOf(
                HomeSectionConfig(id = HomeSectionId.ContinueWatching, visible = false),
                HomeSectionConfig(id = HomeSectionId.LatestLibrary("lib-shows"), visible = true),
                HomeSectionConfig(id = HomeSectionId.LatestLibrary("lib-movies"), visible = false),
                HomeSectionConfig(id = HomeSectionId.Favorites, visible = true),
                HomeSectionConfig(id = HomeSectionId.Collections, visible = false),
            ),
            homeLayout.sections,
        )
    }

    @Test
    fun tvHomeScreenRendersFavoritesCollectionsAndReorderedRails() {
        val events = mutableListOf<AppEvent>()
        val collectionsLabel = composeRule.activity.getString(R.string.home_rail_collections)
        val latestShowsLabel = composeRule.activity.getString(R.string.rail_latest_in, "TV Shows")
        val favoritesLabel = composeRule.activity.getString(R.string.nav_favorites)
        val collectionCard = sampleCard(id = "col-1", title = "Sci-Fi Saga", kind = MediaKind.COLLECTION)
        val showCard = sampleCard(id = "ser-1", title = "Severance", kind = MediaKind.SERIES)
        val favoriteCard = sampleCard(id = "mov-1", title = "Arrival", kind = MediaKind.MOVIE)

        val homeState =
            HomeState(
                libraries = sampleLibraries(),
                rails =
                    listOf(
                        MediaRail(
                            id = "collections",
                            kind = RailKind.Collections,
                            items = listOf(collectionCard),
                        ),
                        MediaRail(
                            id = "latest-lib-shows",
                            kind = RailKind.Latest(libraryId = "lib-shows", libraryName = "TV Shows"),
                            items = listOf(showCard),
                        ),
                        MediaRail(
                            id = "favorites",
                            kind = RailKind.Favorites,
                            items = listOf(favoriteCard),
                        ),
                    ),
            )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                TvHomeScreen(
                    home = homeState,
                    dispatch = { events.add(it) },
                    railFocus = railFocus,
                    initialFocus = initialFocus,
                )
            }
        }
        composeRule.waitForIdle()

        val collectionsTop =
            composeRule
                .onNodeWithText(collectionsLabel)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
                .top
        val latestShowsTop =
            composeRule
                .onNodeWithText(latestShowsLabel)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
                .top
        assertTrue(collectionsTop < latestShowsTop)

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.CardClick(collectionCard)), events)

        repeat(2) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(favoritesLabel).assertIsDisplayed()
        composeRule
            .onNode(hasContentDescription("Arrival") and isFocusable())
            .assertIsDisplayed()
            .assertIsFocused()
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-rUS-w411dp-h915dp-port-xhdpi")
    fun mobileHomeScreenRendersFavoritesCollectionsAndReorderedRails() {
        val favoritesLabel = composeRule.activity.getString(R.string.nav_favorites)
        val collectionsLabel = composeRule.activity.getString(R.string.home_rail_collections)
        val latestMoviesLabel = composeRule.activity.getString(R.string.rail_latest_in, "Movies")

        val homeState =
            HomeState(
                libraries = sampleLibraries(),
                rails =
                    listOf(
                        MediaRail(
                            id = "favorites",
                            kind = RailKind.Favorites,
                            items = listOf(sampleCard(id = "mov-fav", title = "Arrival", kind = MediaKind.MOVIE)),
                        ),
                        MediaRail(
                            id = "collections",
                            kind = RailKind.Collections,
                            items =
                                listOf(
                                    sampleCard(
                                        id = "col-1",
                                        title = "Dune Collection",
                                        kind = MediaKind.COLLECTION,
                                    ),
                                ),
                        ),
                        MediaRail(
                            id = "latest-lib-movies",
                            kind = RailKind.Latest(libraryId = "lib-movies", libraryName = "Movies"),
                            items = listOf(sampleCard(id = "mov-1", title = "Blade Runner", kind = MediaKind.MOVIE)),
                        ),
                    ),
            )

        composeRule.setContent {
            ButterfinTheme {
                MobileHomeScreen(
                    home = homeState,
                    dispatch = {},
                )
            }
        }
        composeRule.waitForIdle()

        val favoritesTop =
            composeRule
                .onNodeWithText(favoritesLabel)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
                .top
        val collectionsTopBeforeScroll =
            composeRule
                .onNodeWithText(collectionsLabel)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
                .top
        assertTrue(favoritesTop < collectionsTopBeforeScroll)
        composeRule.onNodeWithTag("${MOBILE_HOME_CARD_TAG_PREFIX}favorites-mov-fav").assertIsDisplayed()

        composeRule.onNodeWithTag(MOBILE_HOME_LIST_TEST_TAG).performScrollToKey("latest-lib-movies")
        composeRule.waitForIdle()

        val collectionsTopAfterScroll =
            composeRule
                .onNodeWithText(collectionsLabel)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
                .top
        val latestMoviesTop =
            composeRule
                .onNodeWithText(latestMoviesLabel)
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
                .top
        assertTrue(collectionsTopAfterScroll < latestMoviesTop)
        composeRule.onNodeWithTag("${MOBILE_HOME_CARD_TAG_PREFIX}collections-col-1").assertIsDisplayed()
        composeRule.onNodeWithTag("${MOBILE_HOME_CARD_TAG_PREFIX}latest-lib-movies-mov-1").assertIsDisplayed()
    }

    @Test
    fun tvHomeScreenShowsAllRowsHiddenCopyAndFocusesEmptyStateAction() {
        val events = mutableListOf<AppEvent>()
        val allHiddenCopy = composeRule.activity.getString(R.string.home_all_rows_hidden)
        val noLibrariesCopy = composeRule.activity.getString(R.string.home_no_libraries)
        val refreshLabel = composeRule.activity.getString(R.string.action_refresh)
        var homeState by mutableStateOf(
            HomeState(
                libraries = sampleLibraries(),
                rails = emptyList(),
                isRefreshing = false,
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                val railFocus = remember { FocusRequester() }
                val initialFocus = remember { FocusRequester() }
                TvHomeScreen(
                    home = homeState,
                    dispatch = { events.add(it) },
                    railFocus = railFocus,
                    initialFocus = initialFocus,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(allHiddenCopy).assertIsDisplayed()
        composeRule.onNodeWithText(noLibrariesCopy).assertDoesNotExist()
        composeRule.onNodeWithText(refreshLabel).assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        assertEquals(listOf<AppEvent>(AppEvent.RefreshHome), events)

        composeRule.runOnIdle {
            homeState = HomeState(libraries = emptyList(), rails = emptyList(), isRefreshing = false)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(noLibrariesCopy).assertIsDisplayed()
        composeRule.onNodeWithText(allHiddenCopy).assertDoesNotExist()
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-rUS-w411dp-h915dp-port-xhdpi")
    fun mobileHomeScreenDistinguishesAllRowsHiddenFromNoLibraries() {
        val allHiddenCopy = composeRule.activity.getString(R.string.home_all_rows_hidden)
        val noLibrariesCopy = composeRule.activity.getString(R.string.home_no_libraries)
        var homeState by mutableStateOf(
            HomeState(
                libraries = sampleLibraries(),
                rails = emptyList(),
                isRefreshing = false,
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                MobileHomeScreen(
                    home = homeState,
                    dispatch = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(allHiddenCopy).assertIsDisplayed()
        composeRule.onNodeWithText(noLibrariesCopy).assertDoesNotExist()

        composeRule.runOnIdle {
            homeState = HomeState(libraries = emptyList(), rails = emptyList(), isRefreshing = false)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(noLibrariesCopy).assertIsDisplayed()
        composeRule.onNodeWithText(allHiddenCopy).assertDoesNotExist()
    }

    @Test
    fun tvSettingsHomeLayoutOverlayTogglesReordersResetsAndRestoresFocusOnDismiss() {
        val events = mutableListOf<AppEvent>()
        val libraries = sampleLibraries()
        var homeLayout by mutableStateOf(DEFAULT_HOME_LAYOUT_PREFERENCES)

        val appearanceCategory = composeRule.activity.getString(R.string.settings_category_appearance)
        val homeScreenGroup = composeRule.activity.getString(R.string.settings_group_home_screen)
        val homeLayoutLabel = composeRule.activity.getString(R.string.settings_home_layout_label)
        val defaultSummary = composeRule.activity.getString(R.string.settings_home_layout_summary_default)
        val continueWatchingLabel = composeRule.activity.getString(R.string.rail_continue_watching)
        val latestShowsLabel = composeRule.activity.getString(R.string.rail_latest_in, "TV Shows")
        val favoritesLabel = composeRule.activity.getString(R.string.nav_favorites)
        val moveShowsUpDesc = composeRule.activity.getString(R.string.settings_home_layout_move_up, latestShowsLabel)
        val resetLabel = composeRule.activity.getString(R.string.settings_home_layout_reset)
        val doneLabel = composeRule.activity.getString(R.string.action_done)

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
                        libraries = libraries,
                        homeLayout = homeLayout,
                        dispatch = { event ->
                            events.add(event)
                            when (event) {
                                is AppEvent.SaveHomeLayout -> {
                                    homeLayout = event.preferences
                                }

                                AppEvent.ResetHomeLayout -> {
                                    homeLayout = DEFAULT_HOME_LAYOUT_PREFERENCES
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

        repeat(2) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText(appearanceCategory).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        repeat(4) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }

        composeRule.onNodeWithText(homeScreenGroup).assertIsDisplayed()
        val homeLayoutRow = composeRule.onNodeWithText(homeLayoutLabel)
        homeLayoutRow.assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithText(defaultSummary).assertIsDisplayed()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        val inOverlay = hasAnyAncestor(hasTestTag(TV_HOME_LAYOUT_OVERLAY_TEST_TAG))
        composeRule.onNodeWithTag(TV_HOME_LAYOUT_OVERLAY_TEST_TAG).assertIsDisplayed()

        val continueWatchingToggle = composeRule.onNode(hasText(continueWatchingLabel) and inOverlay)
        continueWatchingToggle.assertIsDisplayed().assertIsFocused().assertIsOn()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        continueWatchingToggle.assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        continueWatchingToggle.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        continueWatchingToggle.assertIsOff()

        repeat(2) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        val latestShowsToggle = composeRule.onNode(hasText(latestShowsLabel) and inOverlay)
        latestShowsToggle.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        val moveShowsUpButton = composeRule.onNode(hasContentDescription(moveShowsUpDesc) and inOverlay)
        moveShowsUpButton.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        moveShowsUpButton.assertIsFocused()
        assertEquals(HomeSectionId.LatestLibrary("lib-shows"), homeLayout.sections[1].id)

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        moveShowsUpButton.assertIsFocused()
        assertEquals(HomeSectionId.LatestLibrary("lib-shows"), homeLayout.sections[0].id)

        val savesBeforeEdgeClick = events.size
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        moveShowsUpButton.assertIsFocused()
        assertEquals(savesBeforeEdgeClick, events.size)

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        moveShowsUpButton.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
        composeRule.waitForIdle()
        latestShowsToggle.assertIsFocused()

        repeat(3) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        val favoritesToggle = composeRule.onNode(hasText(favoritesLabel) and inOverlay)
        favoritesToggle.assertIsFocused().assertIsOff()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        favoritesToggle.assertIsOn()

        repeat(2) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        val resetButton = composeRule.onNode(hasText(resetLabel) and inOverlay)
        resetButton.assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        resetButton.assertIsFocused()
        assertEquals(DEFAULT_HOME_LAYOUT_PREFERENCES, homeLayout)
        assertEquals(AppEvent.ResetHomeLayout, events.last())

        sendKey(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TV_HOME_LAYOUT_OVERLAY_TEST_TAG).assertDoesNotExist()
        homeLayoutRow.assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TV_HOME_LAYOUT_OVERLAY_TEST_TAG).assertIsDisplayed()
        repeat(5) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(doneLabel) and inOverlay).assertIsFocused()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TV_HOME_LAYOUT_OVERLAY_TEST_TAG).assertDoesNotExist()
        homeLayoutRow.assertIsFocused()
    }

    @Test
    fun tvHomeLayoutOverlayRetainsFocusAcrossScrolledReorder() {
        val manyLibraries =
            (1..10).map { index ->
                LibrarySummary(
                    id = "lib-$index",
                    name = "Library $index",
                    kind = LibraryKind.MOVIES,
                )
            }
        var homeLayout by mutableStateOf(DEFAULT_HOME_LAYOUT_PREFERENCES)
        val targetLibraryLabel = composeRule.activity.getString(R.string.rail_latest_in, "Library 9")
        val moveUpDesc = composeRule.activity.getString(R.string.settings_home_layout_move_up, targetLibraryLabel)
        val moveDownDesc =
            composeRule.activity.getString(R.string.settings_home_layout_move_down, targetLibraryLabel)

        composeRule.setContent {
            ButterfinTheme {
                TvHomeLayoutOverlay(
                    homeLayout = homeLayout,
                    libraries = manyLibraries,
                    onSave = { homeLayout = it },
                    onReset = { homeLayout = DEFAULT_HOME_LAYOUT_PREFERENCES },
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        val inOverlay = hasAnyAncestor(hasTestTag(TV_HOME_LAYOUT_OVERLAY_TEST_TAG))
        repeat(9) {
            sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            composeRule.waitForIdle()
        }
        composeRule.onNode(hasText(targetLibraryLabel) and inOverlay).assertIsDisplayed().assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        val moveUpButton = composeRule.onNode(hasContentDescription(moveUpDesc) and inOverlay)
        moveUpButton.assertIsDisplayed().assertIsFocused()

        for (step in 1..7) {
            sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
            composeRule.waitForIdle()
            assertEquals(HomeSectionId.LatestLibrary("lib-9"), homeLayout.sections[9 - step].id)
            moveUpButton.assertIsDisplayed().assertIsFocused()
        }

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        val moveDownButton = composeRule.onNode(hasContentDescription(moveDownDesc) and inOverlay)
        moveDownButton.assertIsDisplayed().assertIsFocused()

        for (step in 1..7) {
            sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
            composeRule.waitForIdle()
            assertEquals(HomeSectionId.LatestLibrary("lib-9"), homeLayout.sections[2 + step].id)
            moveDownButton.assertIsDisplayed().assertIsFocused()
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-rUS-w411dp-h915dp-port-xhdpi")
    fun mobileSettingsHomeLayoutSheetTogglesReordersResetsAndUpdatesSummary() {
        val events = mutableListOf<AppEvent>()
        val libraries = sampleLibraries()
        var homeLayout by mutableStateOf(DEFAULT_HOME_LAYOUT_PREFERENCES)

        val appearanceCategory = composeRule.activity.getString(R.string.settings_category_appearance)
        val homeScreenGroup = composeRule.activity.getString(R.string.settings_group_home_screen)
        val homeLayoutLabel = composeRule.activity.getString(R.string.settings_home_layout_label)
        val defaultSummary = composeRule.activity.getString(R.string.settings_home_layout_summary_default)
        val latestShowsLabel = composeRule.activity.getString(R.string.rail_latest_in, "TV Shows")
        val latestMoviesLabel = composeRule.activity.getString(R.string.rail_latest_in, "Movies")
        val favoritesLabel = composeRule.activity.getString(R.string.nav_favorites)
        val toggleFavoritesDesc =
            composeRule.activity.getString(R.string.settings_home_layout_toggle_visibility, favoritesLabel)
        val moveShowsUpDesc = composeRule.activity.getString(R.string.settings_home_layout_move_up, latestShowsLabel)
        val moveMoviesDownDesc =
            composeRule.activity.getString(R.string.settings_home_layout_move_down, latestMoviesLabel)
        val resetLabel = composeRule.activity.getString(R.string.settings_home_layout_reset)
        val backLabel = composeRule.activity.getString(R.string.action_back)
        val customVisibleSummary =
            composeRule.activity.resources.getQuantityString(
                R.plurals.settings_home_layout_summary_visible,
                5,
                5,
                6,
            )

        composeRule.setContent {
            ButterfinTheme {
                MobileSettingsScreen(
                    session = sampleSession(),
                    settings = DEFAULT_APP_SETTINGS,
                    bitrateOptions = listOf(BitrateOption(null)),
                    seekIntervalOptions = listOf(10u),
                    libraries = libraries,
                    homeLayout = homeLayout,
                    dispatch = { event ->
                        events.add(event)
                        when (event) {
                            is AppEvent.SaveHomeLayout -> {
                                homeLayout = event.preferences
                            }

                            AppEvent.ResetHomeLayout -> {
                                homeLayout = DEFAULT_HOME_LAYOUT_PREFERENCES
                            }

                            else -> Unit
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Lavender").assertIsDisplayed()
        composeRule.onNodeWithText(appearanceCategory).performClick()
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("appearance-home-screen")
        composeRule.waitForIdle()
        composeRule.onNodeWithText(homeScreenGroup).assertIsDisplayed()
        composeRule.onNodeWithText(defaultSummary).assertIsDisplayed()
        composeRule.onNodeWithText(homeLayoutLabel).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(MOBILE_HOME_LAYOUT_SHEET_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText(resetLabel).assertIsNotEnabled()

        composeRule.onNodeWithContentDescription(toggleFavoritesDesc).assertIsOff().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(toggleFavoritesDesc).assertIsOn()
        composeRule.onNodeWithText(resetLabel).assertIsEnabled()

        composeRule.onNodeWithContentDescription(moveShowsUpDesc).performClick()
        composeRule.waitForIdle()
        assertEquals(HomeSectionId.Downloads, homeLayout.sections[1].id)
        assertEquals(HomeSectionId.LatestLibrary("lib-shows"), homeLayout.sections[2].id)
        assertEquals(HomeSectionId.LatestLibrary("lib-movies"), homeLayout.sections[3].id)

        composeRule.onNodeWithContentDescription(moveMoviesDownDesc).performClick()
        composeRule.waitForIdle()
        assertEquals(HomeSectionId.Favorites, homeLayout.sections[3].id)
        assertEquals(HomeSectionId.LatestLibrary("lib-movies"), homeLayout.sections[4].id)

        val sheetDialog = ShadowDialog.getLatestDialog() as? ComponentDialog
        assertNotNull(sheetDialog)
        composeRule.runOnUiThread { sheetDialog!!.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_HOME_LAYOUT_SHEET_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithText(customVisibleSummary).assertIsDisplayed()

        composeRule.onNodeWithContentDescription(backLabel).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Lavender · $customVisibleSummary").assertIsDisplayed()

        composeRule.onNodeWithText(appearanceCategory).performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("appearance-home-screen")
        composeRule.waitForIdle()
        composeRule.onNodeWithText(homeLayoutLabel).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(resetLabel).performClick()
        composeRule.waitForIdle()
        assertEquals(DEFAULT_HOME_LAYOUT_PREFERENCES, homeLayout)
        assertEquals(AppEvent.ResetHomeLayout, events.last())
        composeRule.onNodeWithText(resetLabel).assertIsNotEnabled()
    }

    private fun sendKey(keyCode: Int) {
        composeRule.runOnUiThread {
            val activity = composeRule.activity
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }

    private fun sampleLibraries(): List<LibrarySummary> =
        listOf(
            LibrarySummary(id = "lib-movies", name = "Movies", kind = LibraryKind.MOVIES),
            LibrarySummary(id = "lib-shows", name = "TV Shows", kind = LibraryKind.TV_SHOWS),
            LibrarySummary(id = "lib-collections", name = "Collections", kind = LibraryKind.COLLECTIONS),
        )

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

    private fun sampleCard(
        id: String,
        title: String,
        kind: MediaKind,
    ): MediaCard =
        MediaCard(
            id = id,
            title = title,
            subtitle = null,
            metadata = ItemMetadata(year = 2024u, runtimeMinutes = null, communityRating = null, officialRating = null),
            overview = null,
            badge = null,
            kind = kind,
            aspect = CardAspect.POSTER,
            clickAction =
                when (kind) {
                    MediaKind.COLLECTION -> CardClickAction.OPEN_COLLECTION

                    MediaKind.SERIES -> CardClickAction.OPEN_SERIES

                    MediaKind.MOVIE,
                    MediaKind.SEASON,
                    MediaKind.EPISODE,
                    MediaKind.OTHER,
                    -> CardClickAction.PLAY
                },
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
