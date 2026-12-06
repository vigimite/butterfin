package dev.butterfin.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import android.view.KeyEvent as AndroidKeyEvent
import androidx.annotation.OptIn
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.ui.player.DEFAULT_SEEK_BACK_SECONDS
import dev.butterfin.app.ui.player.DEFAULT_SEEK_FORWARD_SECONDS
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.player.PlayerPicker
import dev.butterfin.app.ui.player.ScrubAccelerator
import dev.butterfin.app.ui.player.TrickplayTileCache
import dev.butterfin.app.ui.player.resolveTrickplayFrame
import java.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import uniffi.butterfin_core.MediaStreamInfo
import uniffi.butterfin_core.PlayMethod
import uniffi.butterfin_core.PlaybackEvent
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.TrickplayTrack

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayerScrubTest {
    private val allowedLadderMs = setOf(
        10_000L,
        15_000L,
        20_000L,
        30_000L,
        45_000L,
        60_000L,
        90_000L,
        120_000L,
        180_000L,
        240_000L,
        300_000L,
    )

    @Test
    fun scrubAcceleratorAlwaysReturnsTenSecondsOnSingleTapOrZeroElapsed() {
        val durations = listOf(0L, 120_000L, 480_000L, 2_700_000L, 9_000_000L)
        for (duration in durations) {
            assertEquals(10_000L, ScrubAccelerator.stepMs(0L, 1, duration))
            assertEquals(10_000L, ScrubAccelerator.stepMs(5_000L, 1, duration))
            assertEquals(10_000L, ScrubAccelerator.stepMs(0L, 25, duration))
        }
    }

    @Test
    fun scrubAcceleratorRampsMonotonicallyWithinAllowedLadder() {
        val durationMs = 9_000_000L
        var prevByTime = 10_000L
        for (elapsed in 0L..10_000L step 250L) {
            val step = ScrubAccelerator.stepMs(elapsed, 20, durationMs)
            assertTrue(step in allowedLadderMs)
            assertTrue(step >= prevByTime)
            prevByTime = step
        }

        var prevByRepeats = 10_000L
        for (streak in 1..80) {
            val step = ScrubAccelerator.stepMs(2_000L, streak, durationMs)
            assertTrue(step in allowedLadderMs)
            assertTrue(step >= prevByRepeats)
            prevByRepeats = step
        }
    }

    @Test
    fun scrubAcceleratorAppliesDurationAwareCaps() {
        val threeMinMax = ScrubAccelerator.stepMs(15_000L, 100, 180_000L)
        assertTrue(threeMinMax in allowedLadderMs)
        assertTrue(threeMinMax <= 15_000L)

        val eightMinMax = ScrubAccelerator.stepMs(15_000L, 100, 480_000L)
        assertTrue(eightMinMax in allowedLadderMs)
        assertTrue(eightMinMax <= 30_000L)

        val fortyFiveMinMax = ScrubAccelerator.stepMs(15_000L, 100, 2_700_000L)
        assertTrue(fortyFiveMinMax in allowedLadderMs)
        assertTrue(fortyFiveMinMax in 90_000L..120_000L)

        val twoAndHalfHourMax = ScrubAccelerator.stepMs(15_000L, 100, 9_000_000L)
        assertEquals(300_000L, twoAndHalfHourMax)

        val unknownDurationMax = ScrubAccelerator.stepMs(15_000L, 100, 0L)
        assertEquals(60_000L, unknownDurationMax)
    }

    @Test
    fun tvStepScrubPausesWithoutPausedReportAndCommitSeeksAndResumes() {
        val events = mutableListOf<AppEvent>()
        val controller = createController(resumePositionMs = 60_000L, durationMs = 7_200_000L, events = events)
        val detach = controller.attach()
        try {
            prepareReadyPlayingMedia(controller, durationMs = 7_200_000L, positionMs = 60_000L)
            events.clear()

            assertTrue(controller.player.playWhenReady)
            assertTrue(controller.player.isPlaying)

            controller.stepScrub(1)
            shadowOf(Looper.getMainLooper()).idle()

            assertFalse(controller.player.playWhenReady)
            assertFalse(controller.hudState.isPlaying)
            assertEquals(70_000L, controller.hudState.scrubPreviewMs)
            assertEquals(10_000L, controller.hudState.scrubDeltaMs)
            assertEquals(1, controller.hudState.scrubDirection)
            assertTrue(
                events.filterIsInstance<AppEvent.ReportPlayback>()
                    .none { it.event == PlaybackEvent.PAUSED },
            )

            assertTrue(controller.commitPendingScrub())
            waitUntilPlaying(controller)

            assertTrue(controller.player.playWhenReady)
            assertNull(controller.hudState.scrubPreviewMs)
            assertEquals(0, controller.hudState.scrubDirection)
            assertTrue(controller.player.currentPosition in 70_000L..75_000L)
            val reports = events.filterIsInstance<AppEvent.ReportPlayback>()
            assertEquals(listOf(PlaybackEvent.PROGRESS), reports.map { it.event })
            assertEquals(70_000L, reports.single().positionMs)
        } finally {
            detach()
        }
    }

    @Test
    fun tvStepScrubCancelResumesWithoutSeeking() {
        val events = mutableListOf<AppEvent>()
        val controller = createController(resumePositionMs = 120_000L, durationMs = 7_200_000L, events = events)
        val detach = controller.attach()
        try {
            prepareReadyPlayingMedia(controller, durationMs = 7_200_000L, positionMs = 120_000L)
            events.clear()

            controller.stepScrub(1)
            controller.stepScrub(1)
            shadowOf(Looper.getMainLooper()).idle()

            assertFalse(controller.player.playWhenReady)
            assertEquals(140_000L, controller.hudState.scrubPreviewMs)

            controller.cancelScrub()
            waitUntilPlaying(controller)

            assertTrue(controller.player.playWhenReady)
            assertNull(controller.hudState.scrubPreviewMs)
            assertEquals(0L, controller.hudState.scrubDeltaMs)
            assertEquals(0, controller.hudState.scrubDirection)
            assertTrue(controller.player.currentPosition < 130_000L)
            assertTrue(events.filterIsInstance<AppEvent.ReportPlayback>().isEmpty())
        } finally {
            detach()
        }
    }

    @Test
    fun touchScrubPausesDuringDragResumesOnCommitAndResumesWithoutSeekingOnCancel() {
        val events = mutableListOf<AppEvent>()
        val controller = createController(resumePositionMs = 30_000L, durationMs = 600_000L, events = events)
        val detach = controller.attach()
        try {
            prepareReadyPlayingMedia(controller, durationMs = 600_000L, positionMs = 30_000L)
            events.clear()

            controller.beginTouchScrub(150_000L)
            assertFalse(controller.player.playWhenReady)
            assertTrue(controller.isTouchScrubbing)
            assertEquals(150_000L, controller.hudState.scrubPreviewMs)
            assertEquals(1, controller.hudState.scrubDirection)

            controller.updateTouchScrub(240_000L)
            assertFalse(controller.player.playWhenReady)
            assertEquals(240_000L, controller.hudState.scrubPreviewMs)
            assertEquals(1, controller.hudState.scrubDirection)

            controller.updateTouchScrub(200_000L)
            assertEquals(-1, controller.hudState.scrubDirection)
            controller.updateTouchScrub(240_000L)
            assertEquals(1, controller.hudState.scrubDirection)
            assertTrue(
                events.filterIsInstance<AppEvent.ReportPlayback>()
                    .none { it.event == PlaybackEvent.PAUSED },
            )

            assertTrue(controller.commitPendingScrub())
            waitUntilPlaying(controller)

            assertTrue(controller.player.playWhenReady)
            assertFalse(controller.isTouchScrubbing)
            assertNull(controller.hudState.scrubPreviewMs)
            assertTrue(controller.player.currentPosition in 240_000L..245_000L)
            val reports = events.filterIsInstance<AppEvent.ReportPlayback>()
            assertEquals(listOf(PlaybackEvent.PROGRESS), reports.map { it.event })
            assertEquals(240_000L, reports.single().positionMs)

            events.clear()
            val posBeforeCancel = controller.player.currentPosition
            controller.beginTouchScrub(400_000L)
            assertFalse(controller.player.playWhenReady)

            controller.cancelScrub()
            waitUntilPlaying(controller)

            assertTrue(controller.player.playWhenReady)
            assertFalse(controller.isTouchScrubbing)
            assertNull(controller.hudState.scrubPreviewMs)
            assertTrue(controller.player.currentPosition < posBeforeCancel + 10_000L)
            assertTrue(events.filterIsInstance<AppEvent.ReportPlayback>().isEmpty())

            controller.updateTouchScrub(500_000L)
            assertFalse(controller.isTouchScrubbing)
            assertNull(controller.hudState.scrubPreviewMs)
        } finally {
            detach()
        }
    }

    @Test
    fun scrubbingWhileAlreadyPausedRemainsPausedAfterCommitAndCancel() {
        val events = mutableListOf<AppEvent>()
        val controller = createController(resumePositionMs = 60_000L, durationMs = 3_600_000L, events = events)
        val detach = controller.attach()
        try {
            controller.player.pause()
            events.clear()
            assertFalse(controller.player.playWhenReady)

            controller.stepScrub(1)
            assertFalse(controller.player.playWhenReady)
            assertTrue(controller.commitPendingScrub())

            assertFalse(controller.player.playWhenReady)
            assertEquals(70_000L, controller.player.currentPosition)
            val reports = events.filterIsInstance<AppEvent.ReportPlayback>()
            assertTrue(reports.any { it.event == PlaybackEvent.PAUSED && it.positionMs == 70_000L })

            controller.stepScrub(1)
            controller.cancelScrub()

            assertFalse(controller.player.playWhenReady)
            assertEquals(70_000L, controller.player.currentPosition)
        } finally {
            detach()
        }
    }

    @Test
    fun directionReversalAndStreakGapResetStepSizeBackToTenSeconds() {
        val controller = createController(resumePositionMs = 3_000_000L, durationMs = 9_000_000L)
        val detach = controller.attach()
        try {
            var lastPreview = 3_000_000L
            var sawAcceleratedStep = false
            for (i in 0 until 25) {
                if (i > 0) {
                    ShadowSystemClock.advanceBy(Duration.ofMillis(120L))
                }
                controller.stepScrub(1)
                val preview = controller.hudState.scrubPreviewMs!!
                if (preview - lastPreview > 10_000L) {
                    sawAcceleratedStep = true
                }
                lastPreview = preview
            }
            assertTrue(sawAcceleratedStep)

            ShadowSystemClock.advanceBy(Duration.ofMillis(120L))
            controller.stepScrub(-1)
            val afterReversal = controller.hudState.scrubPreviewMs!!
            assertEquals(lastPreview - 10_000L, afterReversal)

            var prevReverse = afterReversal
            var sawReverseAccel = false
            repeat(20) {
                ShadowSystemClock.advanceBy(Duration.ofMillis(120L))
                controller.stepScrub(-1)
                val preview = controller.hudState.scrubPreviewMs!!
                if (prevReverse - preview > 10_000L) {
                    sawReverseAccel = true
                }
                prevReverse = preview
            }
            assertTrue(sawReverseAccel)

            ShadowSystemClock.advanceBy(Duration.ofMillis(700L))
            controller.stepScrub(-1)
            assertEquals(prevReverse - 10_000L, controller.hudState.scrubPreviewMs)
        } finally {
            detach()
        }
    }

    @Test
    fun scrubInterruptionsEmitSymmetricalReportsAndPreserveResumeIntent() {
        val events = mutableListOf<AppEvent>()
        val controller = createController(resumePositionMs = 60_000L, durationMs = 3_600_000L, events = events)
        val detach = controller.attach()
        try {
            prepareReadyPlayingMedia(controller, durationMs = 3_600_000L, positionMs = 60_000L)
            events.clear()

            controller.stepScrub(1)
            assertFalse(controller.player.playWhenReady)

            controller.setExternallyPaused(true)
            assertFalse(controller.player.playWhenReady)
            assertNull(controller.hudState.scrubPreviewMs)

            controller.setExternallyPaused(false)
            waitUntilPlaying(controller)
            assertEquals(
                listOf(PlaybackEvent.PAUSED, PlaybackEvent.UNPAUSED),
                events.filterIsInstance<AppEvent.ReportPlayback>().map { it.event },
            )

            events.clear()
            controller.stepScrub(1)
            controller.seekBy(30_000L)
            waitUntilPlaying(controller)
            assertNull(controller.hudState.scrubPreviewMs)
            assertEquals(
                listOf(PlaybackEvent.PROGRESS),
                events.filterIsInstance<AppEvent.ReportPlayback>().map { it.event },
            )

            events.clear()
            controller.stepScrub(1)
            controller.pauseIfPlaying()
            assertFalse(controller.player.playWhenReady)
            assertNull(controller.hudState.scrubPreviewMs)
            assertEquals(
                listOf(PlaybackEvent.PAUSED),
                events.filterIsInstance<AppEvent.ReportPlayback>().map { it.event },
            )

            controller.stepScrub(1)
            controller.togglePlayPause()
            waitUntilPlaying(controller)
            assertNull(controller.hudState.scrubPreviewMs)

            controller.stepScrub(1)
            controller.togglePlayPause()
            assertFalse(controller.player.playWhenReady)
            assertNull(controller.hudState.scrubPreviewMs)
        } finally {
            detach()
        }
    }

    @Test
    fun remoteRewindAndFastForwardUseConfiguredSeekIntervals() {
        val events = mutableListOf<AppEvent>()
        val controller = createController(
            resumePositionMs = 120_000L,
            durationMs = 3_600_000L,
            events = events,
            seekBackSeconds = 15,
            seekForwardSeconds = 45,
        )
        val detach = controller.attach()
        try {
            controller.player.pause()
            events.clear()

            assertTrue(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_MEDIA_REWIND)),
                ),
            )
            assertEquals(105_000L, controller.player.currentPosition)

            assertTrue(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD)),
                ),
            )
            assertEquals(150_000L, controller.player.currentPosition)

            controller.updateSeekIntervals(seekBackSeconds = 5, seekForwardSeconds = 60)

            assertTrue(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_MEDIA_REWIND)),
                ),
            )
            assertEquals(145_000L, controller.player.currentPosition)

            assertTrue(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD)),
                ),
            )
            assertEquals(205_000L, controller.player.currentPosition)

            assertEquals(
                listOf(105_000L, 150_000L, 145_000L, 205_000L),
                events.filterIsInstance<AppEvent.ReportPlayback>().map { it.positionMs },
            )
        } finally {
            detach()
        }
    }

    @Test
    fun hiddenHudWakeKeySwallowGuardHandlesConfirmKeysBufferingAndResets() {
        val controller = createController(resumePositionMs = 60_000L, durationMs = 3_600_000L)
        val detach = controller.attach()
        try {
            controller.player.setMediaSource(SilenceMediaSource(3_600_000L * 1_000L), 60_000L)
            controller.player.playWhenReady = true
            assertTrue(controller.player.playWhenReady)
            assertFalse(controller.player.isPlaying)

            controller.hideHud()
            assertFalse(controller.hudState.showHud)

            assertTrue(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER)),
                ),
            )
            assertFalse(controller.player.playWhenReady)
            assertTrue(controller.hudState.showHud)
            assertTrue(
                controller.handleKeyEvent(
                    KeyEvent(
                        AndroidKeyEvent(0L, 0L, AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER, 1),
                    ),
                ),
            )
            assertFalse(controller.player.playWhenReady)
            assertTrue(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER)),
                ),
            )
            assertFalse(controller.player.playWhenReady)
            assertFalse(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER)),
                ),
            )

            controller.hideHud()
            assertTrue(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_BUTTON_A)),
                ),
            )
            assertTrue(controller.player.playWhenReady)
            assertTrue(controller.hudState.showHud)
            assertTrue(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_BUTTON_A)),
                ),
            )
            assertTrue(controller.player.playWhenReady)

            controller.hideHud()
            assertTrue(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_RIGHT)),
                ),
            )
            assertTrue(controller.hudState.showHud)
            assertNull(controller.hudState.scrubPreviewMs)
            assertFalse(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_VOLUME_UP)),
                ),
            )
            assertFalse(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_UP)),
                ),
            )
            assertTrue(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_RIGHT)),
                ),
            )
            assertFalse(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_RIGHT)),
                ),
            )

            controller.hideHud()
            assertTrue(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_CENTER)),
                ),
            )
            assertFalse(controller.player.playWhenReady)
            assertTrue(controller.hudState.showHud)
            assertFalse(
                controller.handleKeyEvent(
                    KeyEvent(
                        AndroidKeyEvent(0L, 0L, AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_CENTER, 0),
                    ),
                ),
            )
            assertFalse(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_CENTER)),
                ),
            )

            controller.hideHud()
            assertTrue(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_UP)),
                ),
            )
            controller.openPicker(PlayerPicker.Audio)
            assertFalse(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_UP)),
                ),
            )
            controller.closePicker()

            controller.hideHud()
            assertTrue(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_DOWN)),
                ),
            )
            controller.applyPlan(controller.activePlan.copy(playSessionId = "session-swallow-reset"))
            assertFalse(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN)),
                ),
            )

            controller.hideHud()
            assertTrue(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_LEFT)),
                ),
            )
            controller.finish()
            assertFalse(
                controller.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_LEFT)),
                ),
            )
        } finally {
            detach()
        }

        val exitController = createController(resumePositionMs = 60_000L, durationMs = 3_600_000L)
        val detachExit = exitController.attach()
        try {
            exitController.hideHud()
            assertTrue(
                exitController.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_LEFT)),
                ),
            )
            assertNotNull(exitController.stopForExit())
            assertFalse(
                exitController.handleKeyEvent(
                    KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_LEFT)),
                ),
            )
        } finally {
            detachExit()
        }
    }

    @Test
    fun trickplayFrameMathComputesSheetRowColClampingAndPrefetch() {
        val track = TrickplayTrack(
            width = 320u,
            height = 180u,
            tileWidth = 4u,
            tileHeight = 3u,
            thumbnailCount = 26u,
            intervalMs = 10_000u,
            tileUrls = listOf(
                "https://jf.local/Videos/mov-1/Trickplay/320/0.jpg?mediaSourceId=src-1",
                "https://jf.local/Videos/mov-1/Trickplay/320/1.jpg?mediaSourceId=src-1",
                "https://jf.local/Videos/mov-1/Trickplay/320/2.jpg?mediaSourceId=src-1",
            ),
        )

        val clampedStart = resolveTrickplayFrame(track, positionMs = -5_000L, scrubDirection = -1)
        assertNotNull(clampedStart)
        assertEquals(0, clampedStart!!.tileIndex)
        assertEquals(track.tileUrls[0], clampedStart.tileUrl)
        assertEquals(IntOffset(0, 0), clampedStart.srcOffset)
        assertEquals(IntSize(320, 180), clampedStart.srcSize)
        assertNull(clampedStart.nextTileUrl)

        val midSheet = resolveTrickplayFrame(track, positionMs = 55_000L, scrubDirection = 1)
        assertNotNull(midSheet)
        assertEquals(0, midSheet!!.tileIndex)
        assertEquals(IntOffset(320, 180), midSheet.srcOffset)
        assertNull(midSheet.nextTileUrl)

        val secondHalfForward = resolveTrickplayFrame(track, positionMs = 60_000L, scrubDirection = 1)
        assertNotNull(secondHalfForward)
        assertEquals(0, secondHalfForward!!.tileIndex)
        assertEquals(IntOffset(640, 180), secondHalfForward.srcOffset)
        assertEquals(track.tileUrls[1], secondHalfForward.nextTileUrl)

        val crossedBoundaryBack = resolveTrickplayFrame(track, positionMs = 120_000L, scrubDirection = -1)
        assertNotNull(crossedBoundaryBack)
        assertEquals(1, crossedBoundaryBack!!.tileIndex)
        assertEquals(track.tileUrls[1], crossedBoundaryBack.tileUrl)
        assertEquals(IntOffset(0, 0), crossedBoundaryBack.srcOffset)
        assertEquals(track.tileUrls[0], crossedBoundaryBack.nextTileUrl)

        val secondHalfBack = resolveTrickplayFrame(track, positionMs = 180_000L, scrubDirection = -1)
        assertNotNull(secondHalfBack)
        assertEquals(1, secondHalfBack!!.tileIndex)
        assertNull(secondHalfBack.nextTileUrl)

        val neutralDirection = resolveTrickplayFrame(track, positionMs = 230_000L, scrubDirection = 0)
        assertNotNull(neutralDirection)
        assertEquals(1, neutralDirection!!.tileIndex)
        assertEquals(IntOffset(960, 360), neutralDirection.srcOffset)
        assertNull(neutralDirection.nextTileUrl)

        val clampedEnd = resolveTrickplayFrame(track, positionMs = 9_999_999L, scrubDirection = 1)
        assertNotNull(clampedEnd)
        assertEquals(2, clampedEnd!!.tileIndex)
        assertEquals(track.tileUrls[2], clampedEnd.tileUrl)
        assertEquals(IntOffset(320, 0), clampedEnd.srcOffset)
        assertNull(clampedEnd.nextTileUrl)
    }

    @Test
    fun trickplayFrameMathRejectsInvalidOrEmptyTracks() {
        val valid = TrickplayTrack(
            width = 320u,
            height = 180u,
            tileWidth = 2u,
            tileHeight = 2u,
            thumbnailCount = 4u,
            intervalMs = 10_000u,
            tileUrls = listOf("https://jf.local/0.jpg"),
        )
        assertNull(resolveTrickplayFrame(valid.copy(tileUrls = emptyList()), 0L))
        assertNull(resolveTrickplayFrame(valid.copy(width = 0u), 0L))
        assertNull(resolveTrickplayFrame(valid.copy(height = 0u), 0L))
        assertNull(resolveTrickplayFrame(valid.copy(tileWidth = 0u), 0L))
        assertNull(resolveTrickplayFrame(valid.copy(tileHeight = 0u), 0L))
        assertNull(resolveTrickplayFrame(valid.copy(thumbnailCount = 0u), 0L))
        assertNull(resolveTrickplayFrame(valid.copy(intervalMs = 0u), 0L))
        assertNull(resolveTrickplayFrame(valid.copy(thumbnailCount = 10u), 80_000L))
        assertNull(
            resolveTrickplayFrame(
                valid.copy(
                    width = Int.MAX_VALUE.toUInt(),
                    tileWidth = 2u,
                    tileHeight = 1u,
                    thumbnailCount = 2u,
                ),
                positionMs = 10_000L,
            ),
        )
    }

    @Test
    fun trickplayTileCacheEnforcesLruBoundProtectsActiveCancelsStaleRecordsFailuresAndDisposes() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val pending = HashMap<String, CompletableDeferred<ImageBitmap?>>()
        val requestOrder = mutableListOf<String>()
        val loadCounts = HashMap<String, Int>()
        val cancelled = mutableSetOf<String>()

        fun dummyBitmap(): ImageBitmap =
            Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).asImageBitmap()

        val cache = TrickplayTileCache(
            scope = scope,
            loadTile = { url ->
                requestOrder.add(url)
                loadCounts[url] = (loadCounts[url] ?: 0) + 1
                val deferred = CompletableDeferred<ImageBitmap?>()
                pending[url] = deferred
                try {
                    deferred.await()
                } catch (e: CancellationException) {
                    cancelled.add(url)
                    throw e
                }
            },
        )

        try {
            cache.ensureLoaded("t0", "t1")
            assertEquals(listOf("t0", "t1"), requestOrder)

            val b0 = dummyBitmap()
            val b1 = dummyBitmap()
            pending.getValue("t0").complete(b0)
            pending.getValue("t1").complete(b1)
            assertEquals(b0, cache.bitmapFor("t0"))
            assertEquals(b1, cache.bitmapFor("t1"))

            cache.ensureLoaded("t2", null)
            val b2 = dummyBitmap()
            pending.getValue("t2").complete(b2)
            assertNotNull(cache.bitmapFor("t0"))
            assertNotNull(cache.bitmapFor("t1"))
            assertNotNull(cache.bitmapFor("t2"))

            cache.ensureLoaded("t0", "t3")
            val b3 = dummyBitmap()
            pending.getValue("t3").complete(b3)
            assertEquals(b0, cache.bitmapFor("t0"))
            assertNull(cache.bitmapFor("t1"))
            assertEquals(b2, cache.bitmapFor("t2"))
            assertEquals(b3, cache.bitmapFor("t3"))

            cache.ensureLoaded("t4", "t5")
            cache.ensureLoaded("t6", null)
            assertTrue("t4" in cancelled)
            assertTrue("t5" in cancelled)
            assertFalse(cache.hasFailed("t4"))
            assertFalse(cache.hasFailed("t5"))

            pending.getValue("t6").complete(null)
            assertTrue(cache.hasFailed("t6"))
            assertNull(cache.bitmapFor("t6"))
            cache.ensureLoaded("t6", null)
            assertEquals(1, loadCounts["t6"])

            cache.ensureLoaded("t7", null)
            cache.clear()
            assertTrue("t7" in cancelled)
            assertNull(cache.bitmapFor("t0"))
            assertNull(cache.bitmapFor("t2"))
            assertNull(cache.bitmapFor("t3"))
            assertFalse(cache.hasFailed("t6"))

            cache.ensureLoaded("t8", null)
            assertNull(loadCounts["t8"])
        } finally {
            scope.cancel()
        }
    }

    private fun createController(
        resumePositionMs: Long,
        durationMs: Long,
        events: MutableList<AppEvent> = mutableListOf(),
        seekBackSeconds: Int = DEFAULT_SEEK_BACK_SECONDS,
        seekForwardSeconds: Int = DEFAULT_SEEK_FORWARD_SECONDS,
    ): PlayerController {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return PlayerController(
            context = context,
            initialPlan = scrubTestPlan(resumePositionMs = resumePositionMs, durationMs = durationMs),
            dispatch = { events.add(it) },
            seekBackSeconds = seekBackSeconds,
            seekForwardSeconds = seekForwardSeconds,
        )
    }

    private fun prepareReadyPlayingMedia(
        controller: PlayerController,
        durationMs: Long,
        positionMs: Long,
    ) {
        controller.player.setMediaSource(SilenceMediaSource(durationMs * 1_000L), positionMs)
        controller.player.playWhenReady = true
        controller.player.prepare()
        waitUntilPlaying(controller)
    }

    private fun waitUntilPlaying(controller: PlayerController) {
        val deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos()
        while (!(controller.player.isPlaying && controller.hudState.isPlaying) && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5L)
        }
        assertTrue(controller.player.isPlaying)
        assertTrue(controller.hudState.isPlaying)
    }
}

private fun scrubTestPlan(
    resumePositionMs: Long,
    durationMs: Long,
): PlaybackPlan = PlaybackPlan(
    itemId = "mov-scrub",
    mediaSourceId = "src-scrub",
    playSessionId = "session-scrub",
    title = "Scrub Test",
    subtitle = null,
    streamUrl = "http://127.0.0.1:1/video.mkv",
    authHeader = "MediaBrowser Token=\"test\"",
    playMethod = PlayMethod.DIRECT_PLAY,
    isHls = false,
    resumePositionMs = resumePositionMs.toULong(),
    durationMs = durationMs.toULong(),
    audioTracks = emptyList(),
    subtitleTracks = emptyList(),
    previousEpisode = null,
    nextEpisode = null,
    selectedAudioIndex = null,
    selectedSubtitleIndex = -1,
    maxBitrateBps = null,
    bitrateOptions = emptyList(),
    mediaInfo = MediaStreamInfo(
        container = "mkv",
        sourceBitrateBps = 8_000_000u,
        videoCodec = "h264",
        videoWidth = 1920u,
        videoHeight = 1080u,
        videoFps = 24f,
        videoRange = "SDR",
        audioCodec = "aac",
        audioChannels = 2u,
        audioLanguage = "eng",
    ),
    trickplay = null,
)
