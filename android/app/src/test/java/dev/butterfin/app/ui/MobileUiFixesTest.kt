package dev.butterfin.app.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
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
import dev.butterfin.app.preparePausedMedia
import dev.butterfin.app.prepareReadyPlayingMedia
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.testAudioTrack
import dev.butterfin.app.testPlaybackPlan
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
import uniffi.butterfin_core.AdjacentEpisode
import uniffi.butterfin_core.MediaSegment
import uniffi.butterfin_core.MediaSegmentKind
import uniffi.butterfin_core.PlaybackPlan
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w960dp-h540dp-land-xhdpi")
class MobileUiFixesTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @OptIn(UnstableApi::class)
    @Test
    fun mobilePlayerShowsCenterTransportSingleRowSwitchersAndPassThroughScrim() {
        val events = mutableListOf<AppEvent>()
        val prevLabel = composeRule.activity.getString(R.string.player_previous_episode)
        val seekBackLabel = composeRule.activity.getString(R.string.player_seek_back, 10)
        val pauseLabel = composeRule.activity.getString(R.string.action_pause)
        val seekForwardLabel = composeRule.activity.getString(R.string.player_seek_forward, 30)
        val nextLabel = composeRule.activity.getString(R.string.player_next_episode)
        val plan =
            mobilePlayerPlan(
                previousEpisode = sampleAdjacentEpisode(id = "ep-1", number = 1u, title = "Pilot"),
                nextEpisode = sampleAdjacentEpisode(id = "ep-3", number = 3u, title = "Finale"),
            )
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                Box(modifier = Modifier.size(width = 800.dp, height = 360.dp)) {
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
        composeRule.onNodeWithTag(MOBILE_PLAYER_HUD_SCRIM_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG).assertIsDisplayed()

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
            mobilePlayerPlan(
                previousEpisode = sampleAdjacentEpisode(id = "ep-1", number = 1u, title = "Pilot"),
                nextEpisode = sampleAdjacentEpisode(id = "ep-3", number = 3u, title = "Finale"),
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
            mobilePlayerPlan(
                previousEpisode = sampleAdjacentEpisode(id = "ep-1", number = 1u, title = "Pilot"),
                nextEpisode = sampleAdjacentEpisode(id = "ep-3", number = 3u, title = "Finale"),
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

        composeRule.runOnIdle { controllerRef.hideHud() }
        composeRule.mainClock.advanceTimeBy(300L)
        composeRule.waitForIdle()
        val hiddenSubtitleBounds = composeRule.onNodeWithText("Clear subtitle line").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(hiddenSubtitleBounds.bottom.value > shownSubtitleBounds.bottom.value)

        composeRule.runOnIdle {
            controllerRef.subtitleCues.cues = emptyList()
            controllerRef.bumpHud()
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle { controllerRef.toggleStatsForNerds() }
        composeRule.waitForIdle()
        val statsBounds = composeRule.onNodeWithTag(PLAYER_STATS_OVERLAY_TEST_TAG).assertIsDisplayed().getUnclippedBoundsInRoot()
        val centerBounds = composeRule.onNodeWithTag(MOBILE_PLAYER_CENTER_CONTROLS_TEST_TAG).getUnclippedBoundsInRoot()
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
        assertTrue(skipWithErrorBounds.bottom.value < skipNoErrorBounds.bottom.value)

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
            mobilePlayerPlan(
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
            preparePausedMedia(controller, durationMs = durationMs, positionMs = positionMs)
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

private fun mobilePlayerPlan(
    previousEpisode: AdjacentEpisode? = null,
    nextEpisode: AdjacentEpisode? = null,
    durationMs: ULong = 7_200_000UL,
    resumePositionMs: ULong = 120_000UL,
    segments: List<MediaSegment> = emptyList(),
): PlaybackPlan =
    testPlaybackPlan(
        itemId = "ep-2",
        title = "Severance",
        resumePositionMs = resumePositionMs,
        durationMs = durationMs,
        audioTracks = listOf(testAudioTrack(isDefault = true)),
        previousEpisode = previousEpisode,
        nextEpisode = nextEpisode,
        selectedAudioIndex = 1u,
        segments = segments,
    )
