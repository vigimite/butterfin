package dev.butterfin.app.ui

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.requestFocus
import dev.butterfin.app.R
import dev.butterfin.app.state.AppDestination
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.AppUiState
import dev.butterfin.app.state.HomeState
import dev.butterfin.app.state.ItemContextMenu
import dev.butterfin.app.state.ReadyState
import dev.butterfin.app.state.withItemResumeCleared
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.ContextMenuAction
import dev.butterfin.app.ui.shared.buildContextMenuActions
import dev.butterfin.app.ui.tv.TvContextMenuOverlay
import dev.butterfin.app.ui.tv.TvRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaRail
import uniffi.butterfin_core.RailKind
import uniffi.butterfin_core.ServerEndpointKind
import uniffi.butterfin_core.SessionSummary

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class ContextMenuActionsTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun buildContextMenuActionsIncludesRemoveFromContinueWatchingOnlyForResumablePlayableItems() {
        val events = mutableListOf<AppEvent>()
        var resumableMovieActions = emptyList<ContextMenuAction>()
        var resumableEpisodeActions = emptyList<ContextMenuAction>()
        var unwatchedMovieActions = emptyList<ContextMenuAction>()
        var nextUpEpisodeActions = emptyList<ContextMenuAction>()
        var seriesActions = emptyList<ContextMenuAction>()
        var seasonActions = emptyList<ContextMenuAction>()
        var collectionActions = emptyList<ContextMenuAction>()

        val expectedLabel = composeRule.activity.getString(R.string.action_remove_continue_watching)

        composeRule.setContent {
            ButterfinTheme {
                resumableMovieActions =
                    buildContextMenuActions(
                        menu =
                            ItemContextMenu(
                                itemId = "mov-1",
                                title = "Arrival",
                                kind = MediaKind.MOVIE,
                                canResume = true,
                            ),
                        dispatch = events::add,
                    )
                resumableEpisodeActions =
                    buildContextMenuActions(
                        menu =
                            ItemContextMenu(
                                itemId = "ep-1",
                                title = "Pilot",
                                kind = MediaKind.EPISODE,
                                seriesId = "ser-1",
                                seriesName = "Andor",
                                canResume = true,
                                showGoToSeries = true,
                            ),
                        dispatch = events::add,
                    )
                unwatchedMovieActions =
                    buildContextMenuActions(
                        menu =
                            ItemContextMenu(
                                itemId = "mov-2",
                                title = "Dune",
                                kind = MediaKind.MOVIE,
                                canResume = false,
                            ),
                        dispatch = events::add,
                    )
                nextUpEpisodeActions =
                    buildContextMenuActions(
                        menu =
                            ItemContextMenu(
                                itemId = "ep-2",
                                title = "Episode 2",
                                kind = MediaKind.EPISODE,
                                seriesId = "ser-1",
                                canResume = false,
                                showGoToSeries = true,
                            ),
                        dispatch = events::add,
                    )
                seriesActions =
                    buildContextMenuActions(
                        menu =
                            ItemContextMenu(
                                itemId = "ser-1",
                                title = "Andor",
                                kind = MediaKind.SERIES,
                                canResume = true,
                            ),
                        dispatch = events::add,
                    )
                seasonActions =
                    buildContextMenuActions(
                        menu =
                            ItemContextMenu(
                                itemId = "sea-1",
                                title = "Season 1",
                                kind = MediaKind.SEASON,
                                seriesId = "ser-1",
                                canResume = true,
                            ),
                        dispatch = events::add,
                    )
                collectionActions =
                    buildContextMenuActions(
                        menu =
                            ItemContextMenu(
                                itemId = "col-1",
                                title = "Sci-Fi",
                                kind = MediaKind.COLLECTION,
                                canResume = true,
                            ),
                        dispatch = events::add,
                    )
            }
        }
        composeRule.waitForIdle()

        val movieRemove = resumableMovieActions.single { it.key == "remove-continue-watching" }
        assertEquals(expectedLabel, movieRemove.label)
        assertFalse(movieRemove.accented)

        val episodeRemove = resumableEpisodeActions.single { it.key == "remove-continue-watching" }
        assertEquals(expectedLabel, episodeRemove.label)

        movieRemove.onSelect()
        episodeRemove.onSelect()
        assertEquals(
            listOf(
                AppEvent.RemoveFromContinueWatching("mov-1"),
                AppEvent.RemoveFromContinueWatching("ep-1"),
            ),
            events,
        )

        assertTrue(unwatchedMovieActions.none { it.key == "remove-continue-watching" })
        assertTrue(nextUpEpisodeActions.none { it.key == "remove-continue-watching" })
        assertTrue(seriesActions.none { it.key == "remove-continue-watching" })
        assertTrue(seasonActions.none { it.key == "remove-continue-watching" })
        assertTrue(collectionActions.none { it.key == "remove-continue-watching" })
    }

    @Test
    fun tvContextMenuOverlayDispatchesRemoveFromContinueWatchingWhenSelected() {
        val events = mutableListOf<AppEvent>()
        val removeLabel = composeRule.activity.getString(R.string.action_remove_continue_watching)

        composeRule.setContent {
            ButterfinTheme {
                TvContextMenuOverlay(
                    menu =
                        ItemContextMenu(
                            itemId = "mov-42",
                            title = "Arrival",
                            kind = MediaKind.MOVIE,
                            canResume = true,
                        ),
                    dispatch = events::add,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(removeLabel).assertIsDisplayed().requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertEquals(listOf(AppEvent.RemoveFromContinueWatching("mov-42")), events)
    }

    @Test
    fun tvHomeRemovingMiddleContinueWatchingCardFocusesAdjacentSibling() {
        val removeLabel = composeRule.activity.getString(R.string.action_remove_continue_watching)
        var readyState by mutableStateOf(
            sampleHomeReadyState(
                continueWatching =
                    listOf(
                        sampleResumeCard("cw-1", "Movie 1"),
                        sampleResumeCard("cw-2", "Movie 2"),
                        sampleResumeCard("cw-3", "Movie 3"),
                    ),
                latest =
                    listOf(
                        samplePosterCard("lat-1", "Latest 1"),
                        samplePosterCard("lat-2", "Latest 2"),
                    ),
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(readyState),
                    dispatch = { event ->
                        readyState = reduceHomeMenuEvent(readyState, event)
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasContentDescription("Movie 1") and isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        composeRule.waitForIdle()
        val movie2Node = composeRule.onNode(hasContentDescription("Movie 2") and isFocusable())
        movie2Node.assertIsFocused()

        movie2Node.performSemanticsAction(SemanticsActions.OnLongClick)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(removeLabel).assertIsDisplayed().requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        val updatedCwRail = readyState.home.rails[0]
        assertEquals(listOf("cw-1", "cw-3"), updatedCwRail.items.map { it.id })
        composeRule.onNode(hasContentDescription("Movie 3") and isFocusable()).assertIsFocused()
    }

    @Test
    fun tvHomeRemovingLastContinueWatchingCardFocusesVisibleCardInScrolledLatestRail() {
        val removeLabel = composeRule.activity.getString(R.string.action_remove_continue_watching)
        var readyState by mutableStateOf(
            sampleHomeReadyState(
                continueWatching = listOf(sampleResumeCard("cw-1", "Only Resume")),
                latest = (1..12).map { idx -> samplePosterCard("lat-$idx", "Latest $idx") },
            ),
        )

        composeRule.setContent {
            ButterfinTheme {
                TvRoot(
                    state = AppUiState.Ready(readyState),
                    dispatch = { event ->
                        readyState = reduceHomeMenuEvent(readyState, event)
                    },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasContentDescription("Only Resume") and isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        composeRule.waitForIdle()
        composeRule.onNode(hasContentDescription("Latest 1") and isFocusable()).assertIsFocused()

        repeat(8) {
            sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
            composeRule.waitForIdle()
        }
        composeRule.onNode(hasContentDescription("Latest 9") and isFocusable()).assertIsFocused()

        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        composeRule.waitForIdle()
        val onlyResumeNode = composeRule.onNode(hasContentDescription("Only Resume") and isFocusable())
        onlyResumeNode.assertIsFocused()

        onlyResumeNode.performSemanticsAction(SemanticsActions.OnLongClick)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(removeLabel).assertIsDisplayed().requestFocus()
        composeRule.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        composeRule.waitForIdle()

        assertTrue(readyState.home.rails.none { it.kind == RailKind.ContinueWatching })
        val focusedNode = composeRule.onNode(isFocused()).assertIsDisplayed().fetchSemanticsNode()
        val focusedLabel = focusedNode.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
        assertTrue(
            "Expected focus on a visible scrolled Latest card, but got $focusedLabel",
            focusedLabel != null && focusedLabel.startsWith("Latest ") && focusedLabel != "Latest 1",
        )
    }

    private fun sendKey(keyCode: Int) {
        composeRule.runOnUiThread {
            val activity = composeRule.activity
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }
}

private fun reduceHomeMenuEvent(
    current: ReadyState,
    event: AppEvent,
): ReadyState =
    when (event) {
        is AppEvent.CardLongPress -> {
            current.copy(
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

        is AppEvent.RemoveFromContinueWatching -> {
            current.copy(contextMenu = null).withItemResumeCleared(event.itemId)
        }

        AppEvent.DismissContextMenu -> {
            current.copy(contextMenu = null)
        }

        else -> {
            current
        }
    }

private fun sampleHomeReadyState(
    continueWatching: List<MediaCard>,
    latest: List<MediaCard>,
): ReadyState =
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
        backStack = listOf(AppDestination.Home),
        home =
            HomeState(
                rails =
                    listOf(
                        MediaRail(
                            id = "continue-watching",
                            kind = RailKind.ContinueWatching,
                            items = continueWatching,
                        ),
                        MediaRail(
                            id = "latest-movies",
                            kind = RailKind.Latest(libraryId = "lib-movies", libraryName = "Movies"),
                            items = latest,
                        ),
                    ),
            ),
    )

private fun sampleResumeCard(
    id: String,
    title: String,
): MediaCard =
    MediaCard(
        id = id,
        title = title,
        subtitle = null,
        metadata =
            ItemMetadata(
                year = 2021u,
                runtimeMinutes = 120u,
                communityRating = null,
                officialRating = null,
            ),
        overview = null,
        badge = CardBadge.RemainingMinutes(45u),
        kind = MediaKind.MOVIE,
        aspect = CardAspect.BACKDROP,
        clickAction = CardClickAction.PLAY,
        seriesId = null,
        seriesName = null,
        imageUrl = null,
        backdropUrl = null,
        progressFraction = 0.5f,
        canResume = true,
        isPlayed = false,
        isFavorite = false,
    )

private fun samplePosterCard(
    id: String,
    title: String,
): MediaCard =
    MediaCard(
        id = id,
        title = title,
        subtitle = null,
        metadata =
            ItemMetadata(
                year = 2022u,
                runtimeMinutes = 110u,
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
