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
import dev.butterfin.app.testMediaCard
import dev.butterfin.app.testSession
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.ContextMenuAction
import dev.butterfin.app.ui.shared.buildContextMenuActions
import dev.butterfin.app.ui.tv.TvRoot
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
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaRail
import uniffi.butterfin_core.RailKind

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class ContextMenuActionsTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun buildContextMenuActionsIncludesRemoveFromContinueWatchingOnlyForResumablePlayableItems() {
        val events = mutableListOf<AppEvent>()
        val expectedLabel = composeRule.activity.getString(R.string.action_remove_continue_watching)
        val cases =
            listOf(
                ItemContextMenu(itemId = "mov-1", title = "Arrival", kind = MediaKind.MOVIE, canResume = true) to true,
                ItemContextMenu(
                    itemId = "ep-1",
                    title = "Pilot",
                    kind = MediaKind.EPISODE,
                    seriesId = "ser-1",
                    seriesName = "Andor",
                    canResume = true,
                    showGoToSeries = true,
                ) to true,
                ItemContextMenu(itemId = "mov-2", title = "Dune", kind = MediaKind.MOVIE, canResume = false) to false,
                ItemContextMenu(
                    itemId = "ep-2",
                    title = "Episode 2",
                    kind = MediaKind.EPISODE,
                    seriesId = "ser-1",
                    canResume = false,
                    showGoToSeries = true,
                ) to false,
                ItemContextMenu(itemId = "ser-1", title = "Andor", kind = MediaKind.SERIES, canResume = true) to false,
                ItemContextMenu(
                    itemId = "sea-1",
                    title = "Season 1",
                    kind = MediaKind.SEASON,
                    seriesId = "ser-1",
                    canResume = true,
                ) to false,
                ItemContextMenu(itemId = "col-1", title = "Sci-Fi", kind = MediaKind.COLLECTION, canResume = true) to false,
            )
        var actionLists = emptyList<List<ContextMenuAction>>()

        composeRule.setContent {
            ButterfinTheme {
                actionLists = cases.map { (menu, _) -> buildContextMenuActions(menu = menu, dispatch = events::add) }
            }
        }
        composeRule.waitForIdle()

        val expectedEvents = mutableListOf<AppEvent>()
        for ((index, actions) in actionLists.withIndex()) {
            val (menu, expectRemove) = cases[index]
            val removeAction = actions.singleOrNull { it.key == "remove-continue-watching" }
            if (expectRemove) {
                val action = requireNotNull(removeAction)
                assertEquals(expectedLabel, action.label)
                assertFalse(action.accented)
                action.onSelect()
                expectedEvents.add(AppEvent.RemoveFromContinueWatching(menu.itemId))
            } else {
                assertNull(removeAction)
            }
        }
        assertEquals(expectedEvents, events)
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
        session = testSession(),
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
    testMediaCard(
        id = id,
        title = title,
        year = 2021u,
        badge = CardBadge.RemainingMinutes(45u),
        aspect = CardAspect.BACKDROP,
        progressFraction = 0.5f,
        canResume = true,
    )

private fun samplePosterCard(
    id: String,
    title: String,
): MediaCard =
    testMediaCard(
        id = id,
        title = title,
        year = 2022u,
        runtimeMinutes = 110u,
    )
