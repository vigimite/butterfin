package dev.butterfin.app.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.Looper
import android.util.Rational
import androidx.annotation.OptIn
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.PlayerPipState
import dev.butterfin.app.computePipAspectRatio
import dev.butterfin.app.isPipEligible
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DEFAULT_SEGMENT_SKIP_PREFERENCES
import dev.butterfin.app.ui.player.DEFAULT_MAX_CACHED_TILES
import dev.butterfin.app.ui.player.DEFAULT_SEEK_BACK_SECONDS
import dev.butterfin.app.ui.player.DEFAULT_SEEK_FORWARD_SECONDS
import dev.butterfin.app.ui.player.DisplayModeCandidate
import dev.butterfin.app.ui.player.DisplayModeHost
import dev.butterfin.app.ui.player.DisplayRefreshRateController
import dev.butterfin.app.ui.player.DoubleTapSeekAccumulator
import dev.butterfin.app.ui.player.HORIZONTAL_SEEK_FULL_WIDTH_SPAN_MS
import dev.butterfin.app.ui.player.LOW_RAM_MAX_CACHED_TILES
import dev.butterfin.app.ui.player.MAX_TRICKPLAY_TEXTURE_DIMENSION_PX
import dev.butterfin.app.ui.player.PlaybackSpeed
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.player.PlayerPicker
import dev.butterfin.app.ui.player.ScrubAccelerator
import dev.butterfin.app.ui.player.TRICKPLAY_FETCH_DEBOUNCE_MS
import dev.butterfin.app.ui.player.TRICKPLAY_IDLE_EVICT_DELAY_MS
import dev.butterfin.app.ui.player.TapSeekZone
import dev.butterfin.app.ui.player.TrickplayTileCache
import dev.butterfin.app.ui.player.UP_NEXT_ENDED_COUNTDOWN_SECONDS
import dev.butterfin.app.ui.player.UP_NEXT_MAX_COUNTDOWN_SECONDS
import dev.butterfin.app.ui.player.UpNextState
import dev.butterfin.app.ui.player.VerticalDragZone
import dev.butterfin.app.ui.player.VideoAspectMode
import dev.butterfin.app.ui.player.applyMediaVolume
import dev.butterfin.app.ui.player.applyWindowBrightness
import dev.butterfin.app.ui.player.classifyTapSeekZone
import dev.butterfin.app.ui.player.classifyVerticalDragZone
import dev.butterfin.app.ui.player.computeAdjustedFraction
import dev.butterfin.app.ui.player.computeHorizontalSeekTargetMs
import dev.butterfin.app.ui.player.findActiveSegment
import dev.butterfin.app.ui.player.isEndOfEpisodeOutro
import dev.butterfin.app.ui.player.isWithinHorizontalSeekBounds
import dev.butterfin.app.ui.player.quantizeWindowBrightness
import dev.butterfin.app.ui.player.resolveActiveChapterIndex
import dev.butterfin.app.ui.player.resolveMaxTrickplayCachedTiles
import dev.butterfin.app.ui.player.resolveTrickplayFrame
import dev.butterfin.app.ui.player.resolveTrickplaySheetDecodeBounds
import dev.butterfin.app.ui.player.resolveTrickplaySourceRect
import dev.butterfin.app.ui.player.shouldFallbackToTranscode
import dev.butterfin.app.ui.player.shouldShowUpNextDuringPlayback
import dev.butterfin.app.ui.player.upNextFallbackWindowMs
import dev.butterfin.app.ui.player.upNextInitialCountdownSeconds
import dev.butterfin.app.ui.player.upNextRemainingSeconds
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
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import uniffi.butterfin_core.AdjacentEpisode
import uniffi.butterfin_core.MatchFrameRateMode
import uniffi.butterfin_core.MediaSegment
import uniffi.butterfin_core.MediaSegmentKind
import uniffi.butterfin_core.MediaStreamInfo
import uniffi.butterfin_core.PlayMethod
import uniffi.butterfin_core.PlaybackChapter
import uniffi.butterfin_core.PlaybackEvent
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.SegmentSkipMode
import uniffi.butterfin_core.SegmentSkipPreferences
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.TrickplayTrack
import java.time.Duration
import android.view.KeyEvent as AndroidKeyEvent

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayerScrubTest {
    private val allowedLadderMs =
        setOf(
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
            assertTrue(controller.hudState.isScrubbing)
            assertEquals(70_000L, controller.timeline.scrubPreviewMs)
            assertEquals(10_000L, controller.timeline.scrubDeltaMs)
            assertEquals(1, controller.timeline.scrubDirection)
            assertTrue(
                events
                    .filterIsInstance<AppEvent.ReportPlayback>()
                    .none { it.event == PlaybackEvent.PAUSED },
            )

            assertTrue(controller.commitPendingScrub())
            waitUntilPlaying(controller)

            assertTrue(controller.player.playWhenReady)
            assertFalse(controller.hudState.isScrubbing)
            assertNull(controller.timeline.scrubPreviewMs)
            assertEquals(0, controller.timeline.scrubDirection)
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
            assertEquals(140_000L, controller.timeline.scrubPreviewMs)

            controller.cancelScrub()
            waitUntilPlaying(controller)

            assertTrue(controller.player.playWhenReady)
            assertNull(controller.timeline.scrubPreviewMs)
            assertEquals(0L, controller.timeline.scrubDeltaMs)
            assertEquals(0, controller.timeline.scrubDirection)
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
            assertEquals(150_000L, controller.timeline.scrubPreviewMs)
            assertEquals(1, controller.timeline.scrubDirection)

            controller.updateTouchScrub(240_000L)
            assertFalse(controller.player.playWhenReady)
            assertEquals(240_000L, controller.timeline.scrubPreviewMs)
            assertEquals(1, controller.timeline.scrubDirection)

            controller.updateTouchScrub(200_000L)
            assertEquals(-1, controller.timeline.scrubDirection)
            controller.updateTouchScrub(240_000L)
            assertEquals(1, controller.timeline.scrubDirection)
            assertTrue(
                events
                    .filterIsInstance<AppEvent.ReportPlayback>()
                    .none { it.event == PlaybackEvent.PAUSED },
            )

            assertTrue(controller.commitPendingScrub())
            waitUntilPlaying(controller)

            assertTrue(controller.player.playWhenReady)
            assertFalse(controller.isTouchScrubbing)
            assertNull(controller.timeline.scrubPreviewMs)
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
            assertNull(controller.timeline.scrubPreviewMs)
            assertTrue(controller.player.currentPosition < posBeforeCancel + 10_000L)
            assertTrue(events.filterIsInstance<AppEvent.ReportPlayback>().isEmpty())

            controller.updateTouchScrub(500_000L)
            assertFalse(controller.isTouchScrubbing)
            assertNull(controller.timeline.scrubPreviewMs)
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
                val preview = controller.timeline.scrubPreviewMs!!
                if (preview - lastPreview > 10_000L) {
                    sawAcceleratedStep = true
                }
                lastPreview = preview
            }
            assertTrue(sawAcceleratedStep)

            ShadowSystemClock.advanceBy(Duration.ofMillis(120L))
            controller.stepScrub(-1)
            val afterReversal = controller.timeline.scrubPreviewMs!!
            assertEquals(lastPreview - 10_000L, afterReversal)

            var prevReverse = afterReversal
            var sawReverseAccel = false
            repeat(20) {
                ShadowSystemClock.advanceBy(Duration.ofMillis(120L))
                controller.stepScrub(-1)
                val preview = controller.timeline.scrubPreviewMs!!
                if (prevReverse - preview > 10_000L) {
                    sawReverseAccel = true
                }
                prevReverse = preview
            }
            assertTrue(sawReverseAccel)

            ShadowSystemClock.advanceBy(Duration.ofMillis(700L))
            controller.stepScrub(-1)
            assertEquals(prevReverse - 10_000L, controller.timeline.scrubPreviewMs)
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

            events.clear()
            controller.stepScrub(1)
            controller.seekBy(30_000L)
            waitUntilPlaying(controller)
            assertNull(controller.timeline.scrubPreviewMs)
            assertEquals(
                listOf(PlaybackEvent.PROGRESS),
                events.filterIsInstance<AppEvent.ReportPlayback>().map { it.event },
            )

            events.clear()
            controller.stepScrub(1)
            controller.pauseIfPlaying()
            assertFalse(controller.player.playWhenReady)
            assertNull(controller.timeline.scrubPreviewMs)
            assertEquals(
                listOf(PlaybackEvent.PAUSED),
                events.filterIsInstance<AppEvent.ReportPlayback>().map { it.event },
            )

            controller.stepScrub(1)
            controller.togglePlayPause()
            waitUntilPlaying(controller)
            assertNull(controller.timeline.scrubPreviewMs)

            controller.stepScrub(1)
            controller.togglePlayPause()
            assertFalse(controller.player.playWhenReady)
            assertNull(controller.timeline.scrubPreviewMs)
        } finally {
            detach()
        }
    }

    @Test
    fun remoteRewindAndFastForwardUseConfiguredSeekIntervals() {
        val events = mutableListOf<AppEvent>()
        val controller =
            createController(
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
            assertNull(controller.timeline.scrubPreviewMs)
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
    }

    @Test
    fun trickplayFrameMathComputesSheetRowColClampingAndPrefetch() {
        val track =
            TrickplayTrack(
                width = 320u,
                height = 180u,
                tileWidth = 4u,
                tileHeight = 3u,
                thumbnailCount = 26u,
                intervalMs = 10_000u,
                tileCount = 3u,
                tileUrlPrefix = "https://jf.local/Videos/mov-1/Trickplay/320/",
                tileUrlSuffix = ".jpg?mediaSourceId=src-1",
            )
        val tile0 = "https://jf.local/Videos/mov-1/Trickplay/320/0.jpg?mediaSourceId=src-1"
        val tile1 = "https://jf.local/Videos/mov-1/Trickplay/320/1.jpg?mediaSourceId=src-1"
        val tile2 = "https://jf.local/Videos/mov-1/Trickplay/320/2.jpg?mediaSourceId=src-1"

        val clampedStart = resolveTrickplayFrame(track, positionMs = -5_000L, scrubDirection = -1)
        assertNotNull(clampedStart)
        assertEquals(0, clampedStart!!.tileIndex)
        assertEquals(tile0, clampedStart.tileUrl)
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
        assertEquals(tile1, secondHalfForward.nextTileUrl)

        val crossedBoundaryBack = resolveTrickplayFrame(track, positionMs = 120_000L, scrubDirection = -1)
        assertNotNull(crossedBoundaryBack)
        assertEquals(1, crossedBoundaryBack!!.tileIndex)
        assertEquals(tile1, crossedBoundaryBack.tileUrl)
        assertEquals(IntOffset(0, 0), crossedBoundaryBack.srcOffset)
        assertEquals(tile0, crossedBoundaryBack.nextTileUrl)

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
        assertEquals(tile2, clampedEnd.tileUrl)
        assertEquals(IntOffset(320, 0), clampedEnd.srcOffset)
        assertNull(clampedEnd.nextTileUrl)
    }

    @Test
    fun trickplayFrameMathRejectsInvalidOrEmptyTracks() {
        val valid =
            TrickplayTrack(
                width = 320u,
                height = 180u,
                tileWidth = 2u,
                tileHeight = 2u,
                thumbnailCount = 4u,
                intervalMs = 10_000u,
                tileCount = 1u,
                tileUrlPrefix = "https://jf.local/",
                tileUrlSuffix = ".jpg",
            )
        assertNull(resolveTrickplayFrame(valid.copy(tileCount = 0u), 0L))
        assertNull(resolveTrickplayFrame(valid.copy(tileUrlPrefix = "   "), 0L))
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

        fun dummyBitmap(): ImageBitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).asImageBitmap()

        val cache =
            TrickplayTileCache(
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

    @Test
    fun trickplayTileCacheLowRamLimitDebouncesRapidCrossingsAndEvictsAfterIdleGrace() {
        assertEquals(LOW_RAM_MAX_CACHED_TILES, resolveMaxTrickplayCachedTiles(isLowRamDevice = true, memoryClassMb = 256))
        assertEquals(LOW_RAM_MAX_CACHED_TILES, resolveMaxTrickplayCachedTiles(isLowRamDevice = false, memoryClassMb = 192))
        assertEquals(DEFAULT_MAX_CACHED_TILES, resolveMaxTrickplayCachedTiles(isLowRamDevice = false, memoryClassMb = 256))
        assertEquals(DEFAULT_MAX_CACHED_TILES, resolveMaxTrickplayCachedTiles(isLowRamDevice = false, memoryClassMb = 0))

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val pending = HashMap<String, CompletableDeferred<ImageBitmap?>>()
        val loadCounts = HashMap<String, Int>()
        val cancelled = mutableSetOf<String>()
        val delayRequests = mutableListOf<Pair<Long, CompletableDeferred<Unit>>>()

        fun dummyBitmap(): ImageBitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).asImageBitmap()

        val cache =
            TrickplayTileCache(
                scope = scope,
                loadTile = { url ->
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
                maxCachedTiles = LOW_RAM_MAX_CACHED_TILES,
                fetchDebounceMs = TRICKPLAY_FETCH_DEBOUNCE_MS,
                idleEvictDelayMs = TRICKPLAY_IDLE_EVICT_DELAY_MS,
                delayMs = { ms ->
                    val gate = CompletableDeferred<Unit>()
                    delayRequests.add(ms to gate)
                    gate.await()
                },
            )

        try {
            cache.onPreviewVisible()
            cache.ensureLoaded("t0", "t1")
            assertEquals(1, loadCounts["t0"])
            assertNull(loadCounts["t1"])
            assertEquals(listOf(TRICKPLAY_FETCH_DEBOUNCE_MS), delayRequests.map { it.first })

            val b0 = dummyBitmap()
            pending.getValue("t0").complete(b0)
            assertEquals(b0, cache.bitmapFor("t0"))

            delayRequests.removeAt(0).second.complete(Unit)
            assertEquals(1, loadCounts["t1"])
            val b1 = dummyBitmap()
            pending.getValue("t1").complete(b1)
            assertEquals(b1, cache.bitmapFor("t1"))

            cache.ensureLoaded("t2", "t3")
            cache.ensureLoaded("t4", null)
            assertNull(loadCounts["t2"])
            assertNull(loadCounts["t3"])
            assertNull(loadCounts["t4"])

            delayRequests.last().second.complete(Unit)
            delayRequests.clear()
            assertNull(loadCounts["t2"])
            assertNull(loadCounts["t3"])
            assertEquals(1, loadCounts["t4"])
            val b4 = dummyBitmap()
            pending.getValue("t4").complete(b4)
            assertNull(cache.bitmapFor("t0"))
            assertEquals(b1, cache.bitmapFor("t1"))
            assertEquals(b4, cache.bitmapFor("t4"))

            cache.ensureLoaded("t5", null)
            delayRequests.removeAt(0).second.complete(Unit)
            assertEquals(1, loadCounts["t5"])

            cache.onPreviewHidden()
            assertTrue("t5" in cancelled)
            assertFalse(cache.hasFailed("t5"))
            assertEquals(b1, cache.bitmapFor("t1"))
            assertEquals(b4, cache.bitmapFor("t4"))
            assertEquals(listOf(TRICKPLAY_IDLE_EVICT_DELAY_MS), delayRequests.map { it.first })

            val firstIdleGate = delayRequests.removeAt(0).second
            cache.onPreviewVisible()
            firstIdleGate.complete(Unit)
            assertEquals(b1, cache.bitmapFor("t1"))
            assertEquals(b4, cache.bitmapFor("t4"))

            cache.onPreviewHidden()
            assertEquals(listOf(TRICKPLAY_IDLE_EVICT_DELAY_MS), delayRequests.map { it.first })
            delayRequests.removeAt(0).second.complete(Unit)
            assertNull(cache.bitmapFor("t1"))
            assertNull(cache.bitmapFor("t4"))

            cache.onPreviewVisible()
            cache.ensureLoaded("t6", null)
            assertEquals(1, loadCounts["t6"])
            val b6 = dummyBitmap()
            pending.getValue("t6").complete(b6)
            assertEquals(b6, cache.bitmapFor("t6"))
        } finally {
            cache.clear()
            scope.cancel()
        }

        val swallowScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val swallowPending = HashMap<String, CompletableDeferred<ImageBitmap?>>()
        val swallowCache =
            TrickplayTileCache(
                scope = swallowScope,
                loadTile = { url ->
                    val deferred = CompletableDeferred<ImageBitmap?>()
                    swallowPending[url] = deferred
                    try {
                        deferred.await()
                    } catch (_: CancellationException) {
                        if (url == "stale-bitmap") dummyBitmap() else null
                    }
                },
            )
        try {
            swallowCache.onPreviewVisible()
            swallowCache.ensureLoaded("stale-bitmap", "stale-null")
            swallowCache.onPreviewHidden()
            assertNull(swallowCache.bitmapFor("stale-bitmap"))
            assertFalse(swallowCache.hasFailed("stale-null"))
        } finally {
            swallowCache.clear()
            swallowScope.cancel()
        }
    }

    @Test
    fun trickplaySheetDecodeBoundsAndSourceRectCapOversizedSheetsToGpuTextureLimit() {
        val standardTrack =
            TrickplayTrack(
                width = 320u,
                height = 180u,
                tileWidth = 10u,
                tileHeight = 10u,
                thumbnailCount = 100u,
                intervalMs = 10_000u,
                tileCount = 1u,
                tileUrlPrefix = "https://jf.local/320/",
                tileUrlSuffix = ".jpg",
            )
        val standardBounds = resolveTrickplaySheetDecodeBounds(standardTrack)
        assertEquals(IntSize(MAX_TRICKPLAY_TEXTURE_DIMENSION_PX, MAX_TRICKPLAY_TEXTURE_DIMENSION_PX), standardBounds)

        val oversizedTrack =
            standardTrack.copy(
                width = 640u,
                height = 360u,
                tileWidth = 10u,
                tileHeight = 10u,
            )
        val oversizedBounds = resolveTrickplaySheetDecodeBounds(oversizedTrack)
        assertEquals(IntSize(3200, 1800), oversizedBounds)
        assertTrue(oversizedBounds.width <= MAX_TRICKPLAY_TEXTURE_DIMENSION_PX)
        assertTrue(oversizedBounds.height <= MAX_TRICKPLAY_TEXTURE_DIMENSION_PX)

        val oddOversizedTrack =
            standardTrack.copy(
                width = 427u,
                height = 241u,
                tileWidth = 11u,
                tileHeight = 11u,
                thumbnailCount = 121u,
            )
        val oddOversizedBounds = resolveTrickplaySheetDecodeBounds(oddOversizedTrack)
        assertEquals(IntSize(2348, 1325), oddOversizedBounds)
        assertEquals(2, (427 * 11) / oddOversizedBounds.width)
        assertEquals(2, (241 * 11) / oddOversizedBounds.height)

        val hugeTrack =
            standardTrack.copy(
                width = 640u,
                height = 360u,
                tileWidth = 15u,
                tileHeight = 15u,
                thumbnailCount = 225u,
            )
        val hugeBounds = resolveTrickplaySheetDecodeBounds(hugeTrack)
        assertEquals(IntSize(2400, 1350), hugeBounds)
        assertTrue(hugeBounds.width <= MAX_TRICKPLAY_TEXTURE_DIMENSION_PX)
        assertTrue(hugeBounds.height <= MAX_TRICKPLAY_TEXTURE_DIMENSION_PX)

        val oversizedSpec = resolveTrickplayFrame(oversizedTrack, positionMs = 450_000L)!!
        assertEquals(IntOffset(3200, 1440), oversizedSpec.srcOffset)
        assertEquals(IntSize(640, 360), oversizedSpec.srcSize)

        val scaledRect =
            resolveTrickplaySourceRect(
                spec = oversizedSpec,
                track = oversizedTrack,
                sheetWidthPx = 3200,
                sheetHeightPx = 1800,
            )
        assertNotNull(scaledRect)
        assertEquals(IntOffset(1600, 720), scaledRect!!.offset)
        assertEquals(IntSize(320, 180), scaledRect.size)

        val oversizedPartialTrack =
            oversizedTrack.copy(
                thumbnailCount = 125u,
                tileCount = 2u,
            )
        val oversizedPartialSpec = resolveTrickplayFrame(oversizedPartialTrack, positionMs = 1_170_000L)!!
        assertEquals(1, oversizedPartialSpec.tileIndex)
        assertEquals(IntOffset(4480, 360), oversizedPartialSpec.srcOffset)
        val oversizedPartialRect =
            resolveTrickplaySourceRect(
                spec = oversizedPartialSpec,
                track = oversizedPartialTrack,
                sheetWidthPx = 3200,
                sheetHeightPx = 540,
            )
        assertNotNull(oversizedPartialRect)
        assertEquals(IntOffset(2240, 180), oversizedPartialRect!!.offset)
        assertEquals(IntSize(320, 180), oversizedPartialRect.size)

        val oversizedSingleFrameLastTrack =
            oversizedTrack.copy(
                thumbnailCount = 101u,
                tileCount = 2u,
            )
        val oversizedSingleFrameSpec = resolveTrickplayFrame(oversizedSingleFrameLastTrack, positionMs = 1_000_000L)!!
        val oversizedSingleFrameRect =
            resolveTrickplaySourceRect(
                spec = oversizedSingleFrameSpec,
                track = oversizedSingleFrameLastTrack,
                sheetWidthPx = 640,
                sheetHeightPx = 360,
            )
        assertNotNull(oversizedSingleFrameRect)
        assertEquals(IntOffset(0, 0), oversizedSingleFrameRect!!.offset)
        assertEquals(IntSize(640, 360), oversizedSingleFrameRect.size)

        val standardSingleFrameLastTrack =
            standardTrack.copy(
                thumbnailCount = 101u,
                tileCount = 2u,
            )
        val standardSingleFrameSpec = resolveTrickplayFrame(standardSingleFrameLastTrack, positionMs = 1_000_000L)!!
        assertEquals(1, standardSingleFrameSpec.tileIndex)
        val standardSingleFrameRect =
            resolveTrickplaySourceRect(
                spec = standardSingleFrameSpec,
                track = standardSingleFrameLastTrack,
                sheetWidthPx = 320,
                sheetHeightPx = 180,
            )
        assertNotNull(standardSingleFrameRect)
        assertEquals(IntOffset(0, 0), standardSingleFrameRect!!.offset)
        assertEquals(IntSize(320, 180), standardSingleFrameRect.size)

        val standardSpec = resolveTrickplayFrame(standardTrack, positionMs = 150_000L)!!
        val partialSheetRect =
            resolveTrickplaySourceRect(
                spec = standardSpec,
                track = standardTrack,
                sheetWidthPx = 3200,
                sheetHeightPx = 360,
            )
        assertNotNull(partialSheetRect)
        assertEquals(standardSpec.srcOffset, partialSheetRect!!.offset)
        assertEquals(standardSpec.srcSize, partialSheetRect.size)
    }

    @Test
    fun resolveActiveChapterIndexMatchesLastChapterAtOrBeforePosition() {
        val chapters =
            listOf(
                PlaybackChapter(index = 0u, name = "Prologue", startPositionMs = 10_000UL, imageUrl = null),
                PlaybackChapter(index = 1u, name = "Title Card", startPositionMs = 60_000UL, imageUrl = null),
                PlaybackChapter(index = 2u, name = "Act I", startPositionMs = 60_000UL, imageUrl = null),
                PlaybackChapter(index = 3u, name = null, startPositionMs = 180_000UL, imageUrl = null),
            )

        assertEquals(-1, resolveActiveChapterIndex(emptyList(), 0L))
        assertEquals(-1, resolveActiveChapterIndex(chapters, -1L))
        assertEquals(-1, resolveActiveChapterIndex(chapters, 9_999L))
        assertEquals(0, resolveActiveChapterIndex(chapters, 10_000L))
        assertEquals(0, resolveActiveChapterIndex(chapters, 59_999L))
        assertEquals(2, resolveActiveChapterIndex(chapters, 60_000L))
        assertEquals(2, resolveActiveChapterIndex(chapters, 179_999L))
        assertEquals(3, resolveActiveChapterIndex(chapters, 180_000L))
        assertEquals(3, resolveActiveChapterIndex(chapters, 999_999L))
    }

    @Test
    fun seekToChapterClosesPickerCancelsScrubPreservesPlayStateAndReportsProgress() {
        val chapters =
            listOf(
                PlaybackChapter(index = 0u, name = "Opening", startPositionMs = 0UL, imageUrl = null),
                PlaybackChapter(index = 1u, name = "Middle", startPositionMs = 180_000UL, imageUrl = null),
                PlaybackChapter(index = 2u, name = "Climax", startPositionMs = 360_000UL, imageUrl = null),
                PlaybackChapter(index = 3u, name = "Beyond End", startPositionMs = 999_000UL, imageUrl = null),
            )
        val events = mutableListOf<AppEvent>()
        val controller =
            createController(
                resumePositionMs = 30_000L,
                durationMs = 600_000L,
                events = events,
                chapters = chapters,
            )
        val detach = controller.attach()
        try {
            prepareReadyPlayingMedia(controller, durationMs = 600_000L, positionMs = 30_000L)
            events.clear()

            controller.openPicker(PlayerPicker.Chapters)
            assertEquals(PlayerPicker.Chapters, controller.hudState.activePicker)
            controller.seekToChapter(chapters[1])
            waitUntilPlaying(controller)

            assertNull(controller.hudState.activePicker)
            assertNull(controller.timeline.scrubPreviewMs)
            assertTrue(controller.hudState.showHud)
            assertTrue(controller.player.playWhenReady)
            assertTrue(controller.player.currentPosition in 180_000L..185_000L)
            val playingReports = events.filterIsInstance<AppEvent.ReportPlayback>()
            assertEquals(listOf(PlaybackEvent.PROGRESS), playingReports.map { it.event })
            assertEquals(180_000L, playingReports.single().positionMs)

            events.clear()
            controller.stepScrub(1)
            assertFalse(controller.player.playWhenReady)
            assertNotNull(controller.timeline.scrubPreviewMs)
            controller.seekToChapter(chapters[0])
            waitUntilPlaying(controller)

            assertNull(controller.timeline.scrubPreviewMs)
            assertEquals(0L, controller.timeline.scrubDeltaMs)
            assertEquals(0, controller.timeline.scrubDirection)
            assertTrue(controller.player.playWhenReady)
            assertTrue(controller.player.currentPosition < 5_000L)
            val scrubInterruptReports = events.filterIsInstance<AppEvent.ReportPlayback>()
            assertEquals(listOf(PlaybackEvent.PROGRESS), scrubInterruptReports.map { it.event })
            assertEquals(0L, scrubInterruptReports.single().positionMs)

            controller.player.pause()
            waitUntilPaused(controller)
            events.clear()
            controller.stepScrub(1)
            controller.seekToChapter(chapters[2])
            shadowOf(Looper.getMainLooper()).idle()

            assertFalse(controller.player.playWhenReady)
            assertNull(controller.timeline.scrubPreviewMs)
            assertEquals(360_000L, controller.timeline.positionMs)
            assertEquals(360_000L, controller.player.currentPosition)
            val pausedReports = events.filterIsInstance<AppEvent.ReportPlayback>()
            assertEquals(listOf(PlaybackEvent.PAUSED), pausedReports.map { it.event })
            assertEquals(360_000L, pausedReports.single().positionMs)

            events.clear()
            controller.seekToChapter(chapters[3])
            assertEquals(600_000L, controller.timeline.positionMs)
            val clampedReports = events.filterIsInstance<AppEvent.ReportPlayback>()
            assertEquals(listOf(PlaybackEvent.PAUSED), clampedReports.map { it.event })
            assertEquals(600_000L, clampedReports.single().positionMs)
        } finally {
            detach()
        }
    }

    @Test
    fun findActiveSegmentHonorsBoundsMarginHandledIdsAndOffMode() {
        val intro =
            MediaSegment(
                id = "seg-intro",
                kind = MediaSegmentKind.INTRO,
                startPositionMs = 10_000UL,
                endPositionMs = 90_000UL,
            )
        val commercial =
            MediaSegment(
                id = "seg-ad",
                kind = MediaSegmentKind.COMMERCIAL,
                startPositionMs = 15_000UL,
                endPositionMs = 45_000UL,
            )
        val tiny =
            MediaSegment(
                id = "seg-tiny",
                kind = MediaSegmentKind.RECAP,
                startPositionMs = 1_000UL,
                endPositionMs = 2_000UL,
            )
        val segments = listOf(tiny, intro, commercial)

        assertNull(findActiveSegment(segments, 1_500L, emptySet(), DEFAULT_SEGMENT_SKIP_PREFERENCES))
        assertNull(findActiveSegment(segments, 9_999L, emptySet(), DEFAULT_SEGMENT_SKIP_PREFERENCES))
        assertEquals(intro, findActiveSegment(segments, 10_000L, emptySet(), DEFAULT_SEGMENT_SKIP_PREFERENCES))
        assertEquals(intro, findActiveSegment(segments, 88_999L, emptySet(), DEFAULT_SEGMENT_SKIP_PREFERENCES))
        assertNull(findActiveSegment(segments, 89_000L, emptySet(), DEFAULT_SEGMENT_SKIP_PREFERENCES))
        assertNull(findActiveSegment(segments, 90_000L, emptySet(), DEFAULT_SEGMENT_SKIP_PREFERENCES))

        assertEquals(
            commercial,
            findActiveSegment(segments, 20_000L, setOf("seg-intro"), DEFAULT_SEGMENT_SKIP_PREFERENCES),
        )
        assertNull(findActiveSegment(segments, 60_000L, setOf("seg-intro"), DEFAULT_SEGMENT_SKIP_PREFERENCES))

        val introOff = DEFAULT_SEGMENT_SKIP_PREFERENCES.copy(intro = SegmentSkipMode.OFF)
        assertEquals(commercial, findActiveSegment(segments, 20_000L, emptySet(), introOff))
        assertNull(findActiveSegment(segments, 60_000L, emptySet(), introOff))
    }

    @Test
    fun autoSkipFiresOnceShowsNoticeAndDoesNotRetriggerAfterRewind() {
        val events = mutableListOf<AppEvent>()
        val intro =
            MediaSegment(
                id = "seg-intro",
                kind = MediaSegmentKind.INTRO,
                startPositionMs = 10_000UL,
                endPositionMs = 90_000UL,
            )
        val preferences = DEFAULT_SEGMENT_SKIP_PREFERENCES.copy(intro = SegmentSkipMode.AUTO_SKIP)
        val controller =
            createController(
                resumePositionMs = 15_000L,
                durationMs = 600_000L,
                events = events,
                segments = listOf(intro),
                segmentSkipPreferences = preferences,
            )
        val detach = controller.attach()
        try {
            prepareReadyPlayingMedia(controller, durationMs = 600_000L, positionMs = 15_000L)

            assertTrue(controller.player.currentPosition in 90_000L..95_000L)
            assertNull(controller.hudState.activeSegment)
            assertEquals(MediaSegmentKind.INTRO, controller.hudState.autoSkippedNotice)
            assertTrue(
                events
                    .filterIsInstance<AppEvent.ReportPlayback>()
                    .any { it.event == PlaybackEvent.PROGRESS && it.positionMs == 90_000L },
            )

            val gen = controller.autoSkippedNoticeGeneration
            controller.clearAutoSkippedNotice(gen)
            assertNull(controller.hudState.autoSkippedNotice)

            events.clear()
            controller.beginTouchScrub(20_000L)
            assertTrue(controller.commitPendingScrub())
            waitUntilPlaying(controller)
            controller.evaluateSegments()

            assertTrue(controller.player.currentPosition in 20_000L..25_000L)
            assertNull(controller.hudState.activeSegment)
            assertNull(controller.hudState.autoSkippedNotice)
        } finally {
            detach()
        }
    }

    @Test
    fun askModeSuppressesDuringScrubAndPickerSkipsDismissesAndResetsOnNewPlan() {
        val events = mutableListOf<AppEvent>()
        val intro =
            MediaSegment(
                id = "seg-intro",
                kind = MediaSegmentKind.INTRO,
                startPositionMs = 10_000UL,
                endPositionMs = 90_000UL,
            )
        val outro =
            MediaSegment(
                id = "seg-outro",
                kind = MediaSegmentKind.OUTRO,
                startPositionMs = 500_000UL,
                endPositionMs = 580_000UL,
            )
        val controller =
            createController(
                resumePositionMs = 20_000L,
                durationMs = 600_000L,
                events = events,
                segments = listOf(intro, outro),
            )
        val detach = controller.attach()
        try {
            preparePausedMedia(controller, durationMs = 600_000L, positionMs = 20_000L)
            events.clear()

            controller.evaluateSegments(20_000L)
            assertEquals(intro, controller.hudState.activeSegment)

            controller.stepScrub(1)
            assertNull(controller.hudState.activeSegment)
            controller.cancelScrub()
            assertEquals(intro, controller.hudState.activeSegment)

            controller.openPicker(PlayerPicker.Audio)
            assertNull(controller.hudState.activeSegment)
            controller.closePicker()
            assertEquals(intro, controller.hudState.activeSegment)

            controller.skipActiveSegment()
            assertNull(controller.hudState.activeSegment)
            assertEquals(90_000L, controller.player.currentPosition)
            assertEquals(
                listOf(90_000L),
                events.filterIsInstance<AppEvent.ReportPlayback>().map { it.positionMs },
            )
            controller.evaluateSegments(25_000L)
            assertNull(controller.hudState.activeSegment)

            controller.evaluateSegments(520_000L)
            assertEquals(outro, controller.hudState.activeSegment)
            controller.dismissActiveSegment()
            assertNull(controller.hudState.activeSegment)
            controller.evaluateSegments(525_000L)
            assertNull(controller.hudState.activeSegment)

            controller.updateSegmentSkipPreferences(
                DEFAULT_SEGMENT_SKIP_PREFERENCES.copy(intro = SegmentSkipMode.OFF),
            )
            controller.applyPlan(
                scrubTestPlan(
                    resumePositionMs = 20_000L,
                    durationMs = 600_000L,
                    segments = listOf(intro),
                ).copy(playSessionId = "session-2"),
            )
            preparePausedMedia(controller, durationMs = 600_000L, positionMs = 20_000L)
            controller.evaluateSegments(20_000L)
            assertNull(controller.hudState.activeSegment)

            controller.updateSegmentSkipPreferences(DEFAULT_SEGMENT_SKIP_PREFERENCES)
            assertEquals(intro, controller.hudState.activeSegment)
        } finally {
            detach()
        }
    }

    @Test
    fun autoSkipStaysSuppressedWhilePausedAndTriggersOnResume() {
        val events = mutableListOf<AppEvent>()
        val intro =
            MediaSegment(
                id = "seg-intro",
                kind = MediaSegmentKind.INTRO,
                startPositionMs = 10_000UL,
                endPositionMs = 90_000UL,
            )
        val preferences = DEFAULT_SEGMENT_SKIP_PREFERENCES.copy(intro = SegmentSkipMode.AUTO_SKIP)
        val controller =
            createController(
                resumePositionMs = 15_000L,
                durationMs = 600_000L,
                events = events,
                segments = listOf(intro),
                segmentSkipPreferences = preferences,
            )
        val detach = controller.attach()
        try {
            preparePausedMedia(controller, durationMs = 600_000L, positionMs = 15_000L)
            events.clear()

            assertFalse(controller.evaluateSegments())
            assertEquals(15_000L, controller.player.currentPosition)
            assertNull(controller.hudState.activeSegment)
            assertNull(controller.hudState.autoSkippedNotice)
            assertTrue(events.filterIsInstance<AppEvent.ReportPlayback>().isEmpty())

            controller.player.play()
            waitUntilPlaying(controller)

            assertTrue(controller.player.currentPosition in 90_000L..95_000L)
            assertNull(controller.hudState.activeSegment)
            assertEquals(MediaSegmentKind.INTRO, controller.hudState.autoSkippedNotice)
            assertTrue(
                events
                    .filterIsInstance<AppEvent.ReportPlayback>()
                    .any { it.event == PlaybackEvent.PROGRESS && it.positionMs == 90_000L },
            )
        } finally {
            detach()
        }
    }

    @Test
    fun hiddenHudSkipAndAutoSkipBufferingDoNotWakeHudOrEmitPauseEvents() {
        val events = mutableListOf<AppEvent>()
        val intro =
            MediaSegment(
                id = "seg-intro",
                kind = MediaSegmentKind.INTRO,
                startPositionMs = 10_000UL,
                endPositionMs = 90_000UL,
            )
        val recap =
            MediaSegment(
                id = "seg-recap",
                kind = MediaSegmentKind.RECAP,
                startPositionMs = 120_000UL,
                endPositionMs = 150_000UL,
            )
        val preferences =
            DEFAULT_SEGMENT_SKIP_PREFERENCES.copy(
                intro = SegmentSkipMode.AUTO_SKIP,
                recap = SegmentSkipMode.ASK,
            )
        val controller =
            createController(
                resumePositionMs = 2_000L,
                durationMs = 600_000L,
                events = events,
                segments = listOf(intro, recap),
                segmentSkipPreferences = preferences,
            )
        val detach = controller.attach()
        try {
            prepareReadyPlayingMedia(controller, durationMs = 600_000L, positionMs = 2_000L)
            controller.hideHud()
            assertFalse(controller.hudState.showHud)
            events.clear()

            assertTrue(controller.evaluateSegments(15_000L))
            settleSeekPlayback(controller)

            assertFalse(controller.hudState.showHud)
            assertTrue(controller.player.currentPosition in 90_000L..95_000L)
            assertEquals(MediaSegmentKind.INTRO, controller.hudState.autoSkippedNotice)
            val autoSkipReports = events.filterIsInstance<AppEvent.ReportPlayback>()
            assertEquals(listOf(PlaybackEvent.PROGRESS), autoSkipReports.map { it.event })
            assertEquals(listOf(90_000L), autoSkipReports.map { it.positionMs })

            events.clear()
            assertFalse(controller.evaluateSegments(125_000L))
            assertEquals(recap, controller.hudState.activeSegment)

            controller.skipActiveSegment()
            settleSeekPlayback(controller)

            assertFalse(controller.hudState.showHud)
            assertTrue(controller.player.currentPosition in 150_000L..155_000L)
            assertNull(controller.hudState.activeSegment)
            val manualSkipReports = events.filterIsInstance<AppEvent.ReportPlayback>()
            assertEquals(listOf(PlaybackEvent.PROGRESS), manualSkipReports.map { it.event })
            assertEquals(listOf(150_000L), manualSkipReports.map { it.positionMs })
        } finally {
            detach()
        }
    }

    @Test
    fun upNextHelpersHonorOutroToleranceMinimumDurationFallbackAndCountdownMath() {
        val next = sampleNextEpisode()
        val endOutro =
            MediaSegment(
                id = "seg-outro-end",
                kind = MediaSegmentKind.OUTRO,
                startPositionMs = 500_000UL,
                endPositionMs = 585_000UL,
            )
        val postCreditsOutro =
            MediaSegment(
                id = "seg-outro-mid",
                kind = MediaSegmentKind.OUTRO,
                startPositionMs = 500_000UL,
                endPositionMs = 584_999UL,
            )
        val introNearEnd =
            MediaSegment(
                id = "seg-intro",
                kind = MediaSegmentKind.INTRO,
                startPositionMs = 500_000UL,
                endPositionMs = 595_000UL,
            )

        assertTrue(isEndOfEpisodeOutro(endOutro, 600_000L))
        assertFalse(isEndOfEpisodeOutro(postCreditsOutro, 600_000L))
        assertFalse(isEndOfEpisodeOutro(introNearEnd, 600_000L))
        assertFalse(isEndOfEpisodeOutro(endOutro, 0L))

        assertFalse(
            shouldShowUpNextDuringPlayback(
                nextEpisode = null,
                positionMs = 590_000L,
                durationMs = 600_000L,
                segments = listOf(endOutro),
                handledSegmentIds = emptySet(),
                isDismissed = false,
            ),
        )
        assertFalse(
            shouldShowUpNextDuringPlayback(
                nextEpisode = next,
                positionMs = 590_000L,
                durationMs = 600_000L,
                segments = listOf(endOutro),
                handledSegmentIds = emptySet(),
                isDismissed = true,
            ),
        )
        assertFalse(
            shouldShowUpNextDuringPlayback(
                nextEpisode = next,
                positionMs = 55_000L,
                durationMs = 59_999L,
                segments = emptyList(),
                handledSegmentIds = emptySet(),
                isDismissed = false,
            ),
        )
        assertFalse(
            shouldShowUpNextDuringPlayback(
                nextEpisode = next,
                positionMs = 39_999L,
                durationMs = 60_000L,
                segments = emptyList(),
                handledSegmentIds = emptySet(),
                isDismissed = false,
            ),
        )
        assertTrue(
            shouldShowUpNextDuringPlayback(
                nextEpisode = next,
                positionMs = 40_000L,
                durationMs = 60_000L,
                segments = emptyList(),
                handledSegmentIds = emptySet(),
                isDismissed = false,
            ),
        )
        assertFalse(
            shouldShowUpNextDuringPlayback(
                nextEpisode = next,
                positionMs = 520_000L,
                durationMs = 600_000L,
                segments = listOf(postCreditsOutro),
                handledSegmentIds = emptySet(),
                isDismissed = false,
            ),
        )
        assertTrue(
            shouldShowUpNextDuringPlayback(
                nextEpisode = next,
                positionMs = 500_000L,
                durationMs = 600_000L,
                segments = listOf(endOutro),
                handledSegmentIds = emptySet(),
                isDismissed = false,
            ),
        )
        assertFalse(
            shouldShowUpNextDuringPlayback(
                nextEpisode = next,
                positionMs = 500_000L,
                durationMs = 600_000L,
                segments = listOf(endOutro),
                handledSegmentIds = setOf(endOutro.id),
                isDismissed = false,
            ),
        )

        assertEquals(20_000L, upNextFallbackWindowMs(60_000L))
        assertEquals(30_000L, upNextFallbackWindowMs(600_000L))
        assertEquals(35_000L, upNextFallbackWindowMs(2_400_000L))
        assertEquals(40_000L, upNextFallbackWindowMs(3_000_000L))

        assertTrue(
            shouldShowUpNextDuringPlayback(
                nextEpisode = next,
                positionMs = 2_665_000L,
                durationMs = 2_700_000L,
                segments = emptyList(),
                handledSegmentIds = emptySet(),
                isDismissed = false,
            ),
        )
        assertFalse(
            shouldShowUpNextDuringPlayback(
                nextEpisode = next,
                positionMs = 2_664_999L,
                durationMs = 2_700_000L,
                segments = emptyList(),
                handledSegmentIds = emptySet(),
                isDismissed = false,
            ),
        )

        assertEquals(UP_NEXT_MAX_COUNTDOWN_SECONDS, upNextInitialCountdownSeconds(90_000L))
        assertEquals(UP_NEXT_MAX_COUNTDOWN_SECONDS, upNextInitialCountdownSeconds(35_000L))
        assertEquals(7, upNextInitialCountdownSeconds(7_000L))
        assertEquals(UP_NEXT_ENDED_COUNTDOWN_SECONDS, upNextInitialCountdownSeconds(2_000L))
        assertEquals(20, upNextRemainingSeconds(20_000L))
        assertEquals(20, upNextRemainingSeconds(19_001L))
        assertEquals(19, upNextRemainingSeconds(19_000L))
        assertEquals(1, upNextRemainingSeconds(1L))
        assertEquals(1, upNextRemainingSeconds(0L))
    }

    @Test
    fun upNextOutroSuppressesSkipCreditsDismissalHoldsAndAutoSkipTransitionsCleanly() {
        val next = sampleNextEpisode()
        val events = mutableListOf<AppEvent>()
        val midOutro =
            MediaSegment(
                id = "seg-mid-outro",
                kind = MediaSegmentKind.OUTRO,
                startPositionMs = 400_000UL,
                endPositionMs = 450_000UL,
            )
        val endOutro =
            MediaSegment(
                id = "seg-end-outro",
                kind = MediaSegmentKind.OUTRO,
                startPositionMs = 500_000UL,
                endPositionMs = 590_000UL,
            )
        val controller =
            createController(
                resumePositionMs = 410_000L,
                durationMs = 600_000L,
                events = events,
                segments = listOf(midOutro, endOutro),
                nextEpisode = next,
            )
        val detach = controller.attach()
        try {
            preparePausedMedia(controller, durationMs = 600_000L, positionMs = 410_000L)
            events.clear()

            controller.evaluateSegments(410_000L)
            assertEquals(midOutro, controller.hudState.activeSegment)
            assertNull(controller.hudState.upNextState)

            controller.evaluateSegments(520_000L)
            assertNull(controller.hudState.activeSegment)
            assertEquals(
                UpNextState(
                    episode = next,
                    remainingSeconds = UP_NEXT_MAX_COUNTDOWN_SECONDS,
                    isPlaybackEnded = false,
                ),
                controller.hudState.upNextState,
            )

            controller.stepScrub(-1)
            assertNull(controller.hudState.upNextState)
            controller.cancelScrub()

            controller.evaluateSegments(300_000L)
            assertNull(controller.hudState.upNextState)

            controller.evaluateSegments(520_000L)
            assertNotNull(controller.hudState.upNextState)

            controller.dismissUpNext()
            assertNull(controller.hudState.upNextState)
            assertTrue(events.none { it is AppEvent.ClosePlayback })

            controller.evaluateSegments(525_000L)
            assertNull(controller.hudState.upNextState)
            assertNull(controller.hudState.activeSegment)

            controller.applyPlan(
                scrubTestPlan(
                    resumePositionMs = 520_000L,
                    durationMs = 600_000L,
                    segments = listOf(endOutro),
                    nextEpisode = next,
                ).copy(playSessionId = "session-next"),
            )
            preparePausedMedia(controller, durationMs = 600_000L, positionMs = 520_000L)
            controller.evaluateSegments(520_000L)
            assertEquals(
                UpNextState(
                    episode = next,
                    remainingSeconds = UP_NEXT_MAX_COUNTDOWN_SECONDS,
                    isPlaybackEnded = false,
                ),
                controller.hudState.upNextState,
            )
        } finally {
            detach()
        }

        val autoSkipEvents = mutableListOf<AppEvent>()
        val autoSkipController =
            createController(
                resumePositionMs = 505_000L,
                durationMs = 600_000L,
                events = autoSkipEvents,
                segments = listOf(endOutro),
                segmentSkipPreferences = DEFAULT_SEGMENT_SKIP_PREFERENCES.copy(outro = SegmentSkipMode.AUTO_SKIP),
                nextEpisode = next,
            )
        val detachAutoSkip = autoSkipController.attach()
        try {
            prepareReadyPlayingMedia(autoSkipController, durationMs = 600_000L, positionMs = 505_000L)

            assertTrue(autoSkipController.player.currentPosition in 590_000L..595_000L)
            assertNull(autoSkipController.hudState.activeSegment)
            assertNull(autoSkipController.hudState.autoSkippedNotice)
            assertEquals(next, autoSkipController.hudState.upNextState?.episode)
            assertEquals(10, autoSkipController.hudState.upNextState?.remainingSeconds)
            assertFalse(autoSkipController.hudState.upNextState!!.isPlaybackEnded)
        } finally {
            detachAutoSkip()
        }

        val offOutroEvents = mutableListOf<AppEvent>()
        val offOutroController =
            createController(
                resumePositionMs = 520_000L,
                durationMs = 600_000L,
                events = offOutroEvents,
                segments = listOf(endOutro),
                segmentSkipPreferences = DEFAULT_SEGMENT_SKIP_PREFERENCES.copy(outro = SegmentSkipMode.OFF),
                nextEpisode = next,
            )
        val detachOffOutro = offOutroController.attach()
        try {
            preparePausedMedia(offOutroController, durationMs = 600_000L, positionMs = 520_000L)
            offOutroController.evaluateSegments(520_000L)
            assertNull(offOutroController.hudState.activeSegment)
            assertEquals(
                UpNextState(
                    episode = next,
                    remainingSeconds = UP_NEXT_MAX_COUNTDOWN_SECONDS,
                    isPlaybackEnded = false,
                ),
                offOutroController.hudState.upNextState,
            )
        } finally {
            detachOffOutro()
        }

        val eofOutro =
            MediaSegment(
                id = "seg-eof-outro",
                kind = MediaSegmentKind.OUTRO,
                startPositionMs = 500_000UL,
                endPositionMs = 600_000UL,
            )
        val eofEvents = mutableListOf<AppEvent>()
        val eofAutoSkipController =
            createController(
                resumePositionMs = 505_000L,
                durationMs = 600_000L,
                events = eofEvents,
                segments = listOf(eofOutro),
                segmentSkipPreferences = DEFAULT_SEGMENT_SKIP_PREFERENCES.copy(outro = SegmentSkipMode.AUTO_SKIP),
                nextEpisode = next,
            )
        val detachEofAutoSkip = eofAutoSkipController.attach()
        try {
            playToEnd(eofAutoSkipController, durationMs = 600_000L, startPositionMs = 505_000L)
            assertTrue(eofEvents.none { it is AppEvent.SwitchEpisode || it is AppEvent.ClosePlayback })
            assertNull(eofAutoSkipController.hudState.activeSegment)
            assertNull(eofAutoSkipController.hudState.autoSkippedNotice)
            assertEquals(
                UpNextState(
                    episode = next,
                    remainingSeconds = UP_NEXT_ENDED_COUNTDOWN_SECONDS,
                    isPlaybackEnded = true,
                ),
                eofAutoSkipController.hudState.upNextState,
            )
        } finally {
            detachEofAutoSkip()
        }
    }

    @Test
    fun upNextStateEndedCoversCountdownAutoAdvanceBriefCountdownManualModeAndDismissal() {
        val next = sampleNextEpisode()

        val smoothEvents = mutableListOf<AppEvent>()
        val smoothController =
            createController(
                resumePositionMs = 2_665_000L,
                durationMs = 2_700_000L,
                events = smoothEvents,
                nextEpisode = next,
                autoPlayNextEpisode = true,
            )
        val detachSmooth = smoothController.attach()
        try {
            prepareReadyPlayingMedia(smoothController, durationMs = 2_700_000L, positionMs = 2_665_000L)
            smoothEvents.clear()
            smoothController.evaluateSegments(2_665_000L)
            assertEquals(
                UpNextState(
                    episode = next,
                    remainingSeconds = UP_NEXT_MAX_COUNTDOWN_SECONDS,
                    isPlaybackEnded = false,
                ),
                smoothController.hudState.upNextState,
            )
            repeat(UP_NEXT_MAX_COUNTDOWN_SECONDS - 1) {
                smoothController.tickUpNextCountdown()
            }
            assertEquals(1, smoothController.hudState.upNextState?.remainingSeconds)
            assertTrue(smoothEvents.none { it is AppEvent.SwitchEpisode })
            smoothController.tickUpNextCountdown()
            val switched = smoothEvents.filterIsInstance<AppEvent.SwitchEpisode>()
            assertEquals(1, switched.size)
            assertEquals(next.id, switched.single().targetEpisodeId)
        } finally {
            detachSmooth()
        }

        val scrubbedEvents = mutableListOf<AppEvent>()
        val scrubbedController =
            createController(
                resumePositionMs = 10_000L,
                durationMs = 60_000L,
                events = scrubbedEvents,
                nextEpisode = next,
                autoPlayNextEpisode = true,
            )
        val detachScrubbed = scrubbedController.attach()
        try {
            prepareReadyPlayingMedia(scrubbedController, durationMs = 60_000L, positionMs = 10_000L)
            scrubbedEvents.clear()
            scrubbedController.beginTouchScrub(60_000L)
            assertTrue(scrubbedController.commitPendingScrub())
            waitUntilEnded(scrubbedController)
            assertTrue(scrubbedEvents.none { it is AppEvent.SwitchEpisode })
            assertFalse(scrubbedController.hudState.showHud)
            assertEquals(
                UpNextState(
                    episode = next,
                    remainingSeconds = UP_NEXT_ENDED_COUNTDOWN_SECONDS,
                    isPlaybackEnded = true,
                ),
                scrubbedController.hudState.upNextState,
            )

            repeat(UP_NEXT_ENDED_COUNTDOWN_SECONDS - 1) {
                scrubbedController.tickUpNextCountdown()
            }
            assertEquals(1, scrubbedController.hudState.upNextState?.remainingSeconds)
            assertTrue(scrubbedEvents.none { it is AppEvent.SwitchEpisode })

            scrubbedController.setLifecycleStarted(false)
            scrubbedController.tickUpNextCountdown()
            assertEquals(1, scrubbedController.hudState.upNextState?.remainingSeconds)
            assertTrue(scrubbedEvents.none { it is AppEvent.SwitchEpisode })

            scrubbedController.setLifecycleStarted(true)
            scrubbedController.tickUpNextCountdown()
            val switched = scrubbedEvents.filterIsInstance<AppEvent.SwitchEpisode>()
            assertEquals(1, switched.size)
            assertEquals(next.id, switched.single().targetEpisodeId)
            assertEquals(60_000L, switched.single().currentPositionMs)
        } finally {
            detachScrubbed()
        }

        val reloadingEvents = mutableListOf<AppEvent>()
        val reloadingController =
            createController(
                resumePositionMs = 50_000L,
                durationMs = 60_000L,
                events = reloadingEvents,
                nextEpisode = next,
                autoPlayNextEpisode = true,
            )
        val detachReloading = reloadingController.attach()
        try {
            reloadingController.evaluateSegments(50_000L)
            assertNotNull(reloadingController.hudState.upNextState)

            reloadingController.setReloading(true)
            assertNull(reloadingController.hudState.upNextState)
            assertNull(reloadingController.hudState.activeSegment)

            reloadingController.evaluateSegments(50_000L)
            assertNull(reloadingController.hudState.upNextState)

            playToEnd(reloadingController, durationMs = 60_000L, startPositionMs = 59_850L)
            assertTrue(reloadingEvents.none { it is AppEvent.SwitchEpisode || it is AppEvent.ClosePlayback })
            assertNull(reloadingController.hudState.upNextState)

            reloadingController.setReloading(false)
            assertEquals(
                UpNextState(
                    episode = next,
                    remainingSeconds = UP_NEXT_ENDED_COUNTDOWN_SECONDS,
                    isPlaybackEnded = true,
                ),
                reloadingController.hudState.upNextState,
            )
        } finally {
            detachReloading()
        }

        val manualEvents = mutableListOf<AppEvent>()
        val manualController =
            createController(
                resumePositionMs = 50_000L,
                durationMs = 60_000L,
                events = manualEvents,
                nextEpisode = next,
                autoPlayNextEpisode = false,
            )
        val detachManual = manualController.attach()
        try {
            playToEnd(manualController, durationMs = 60_000L, startPositionMs = 59_850L)
            assertTrue(manualEvents.none { it is AppEvent.SwitchEpisode || it is AppEvent.ClosePlayback })
            assertEquals(
                UpNextState(episode = next, remainingSeconds = null, isPlaybackEnded = true),
                manualController.hudState.upNextState,
            )
            manualController.tickUpNextCountdown()
            assertTrue(manualEvents.none { it is AppEvent.SwitchEpisode })

            manualController.playNextFromUpNext()
            val switched = manualEvents.filterIsInstance<AppEvent.SwitchEpisode>()
            assertEquals(1, switched.size)
            assertEquals(next.id, switched.single().targetEpisodeId)
            assertEquals(60_000L, switched.single().currentPositionMs)
        } finally {
            detachManual()
        }

        val manualDismissEvents = mutableListOf<AppEvent>()
        val manualDismissController =
            createController(
                resumePositionMs = 50_000L,
                durationMs = 60_000L,
                events = manualDismissEvents,
                nextEpisode = next,
                autoPlayNextEpisode = false,
            )
        val detachManualDismiss = manualDismissController.attach()
        try {
            playToEnd(manualDismissController, durationMs = 60_000L, startPositionMs = 59_850L)
            manualDismissController.dismissUpNext()
            assertEquals(1, manualDismissEvents.count { it is AppEvent.ClosePlayback })
            assertTrue(manualDismissEvents.none { it is AppEvent.SwitchEpisode })
        } finally {
            detachManualDismiss()
        }

        val dismissedEvents = mutableListOf<AppEvent>()
        val dismissedController =
            createController(
                resumePositionMs = 50_000L,
                durationMs = 60_000L,
                events = dismissedEvents,
                nextEpisode = next,
                autoPlayNextEpisode = true,
            )
        val detachDismissed = dismissedController.attach()
        try {
            dismissedController.evaluateSegments(50_000L)
            dismissedController.dismissUpNext()
            assertTrue(dismissedEvents.none { it is AppEvent.ClosePlayback })
            playToEnd(dismissedController, durationMs = 60_000L, startPositionMs = 59_850L)
            assertEquals(1, dismissedEvents.count { it is AppEvent.ClosePlayback })
            assertTrue(dismissedEvents.none { it is AppEvent.SwitchEpisode })
        } finally {
            detachDismissed()
        }

        val noNextEvents = mutableListOf<AppEvent>()
        val noNextController =
            createController(
                resumePositionMs = 50_000L,
                durationMs = 60_000L,
                events = noNextEvents,
                nextEpisode = null,
                autoPlayNextEpisode = true,
            )
        val detachNoNext = noNextController.attach()
        try {
            playToEnd(noNextController, durationMs = 60_000L, startPositionMs = 59_850L)
            assertEquals(1, noNextEvents.count { it is AppEvent.ClosePlayback })
            assertTrue(noNextEvents.none { it is AppEvent.SwitchEpisode })
        } finally {
            detachNoNext()
        }
    }

    @Test
    fun directPlayDecoderErrorFallsBackToTranscodeOnceAndNetworkErrorSupportsRetry() {
        val events = mutableListOf<AppEvent>()
        val controller =
            createController(
                resumePositionMs = 180_000L,
                durationMs = 3_600_000L,
                events = events,
            )
        val detach = controller.attach()
        try {
            val decoderError =
                PlaybackException(
                    "Decoder failed",
                    null,
                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                )
            assertTrue(shouldFallbackToTranscode(decoderError))

            controller.handlePlayerError(decoderError)
            val fallbackReload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertTrue(fallbackReload.forceTranscode)
            assertTrue(fallbackReload.forceSafeAudio)
            assertEquals(180_000L, fallbackReload.positionMs)
            assertTrue(controller.hudState.isBuffering)
            assertNull(controller.hudState.playbackError)
            assertEquals(decoderError.errorCodeName, controller.hudState.telemetry.directPlayFallbackReason)

            events.clear()
            val transcodePlan =
                scrubTestPlan(
                    resumePositionMs = 180_000L,
                    durationMs = 3_600_000L,
                ).copy(
                    playSessionId = "session-transcode",
                    playMethod = PlayMethod.TRANSCODE,
                    isHls = true,
                    streamUrl = "http://127.0.0.1:1/master.m3u8",
                )
            controller.applyPlan(transcodePlan)
            assertNull(controller.hudState.playbackError)
            assertEquals(decoderError.errorCodeName, controller.hudState.telemetry.directPlayFallbackReason)

            controller.handlePlayerError(decoderError)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertFalse(controller.hudState.isBuffering)
            assertEquals("Decoder failed", controller.hudState.playbackError)

            controller.togglePlayPause()
            val retryReload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertTrue(retryReload.forceTranscode)
            assertTrue(retryReload.forceSafeAudio)
            assertEquals(180_000L, retryReload.positionMs)
        } finally {
            detach()
        }

        val networkEvents = mutableListOf<AppEvent>()
        val networkController =
            createController(
                resumePositionMs = 90_000L,
                durationMs = 3_600_000L,
                events = networkEvents,
            )
        val detachNetwork = networkController.attach()
        try {
            val ioError =
                PlaybackException(
                    "Connection refused",
                    null,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                )
            assertFalse(shouldFallbackToTranscode(ioError))

            networkController.handlePlayerError(ioError)
            assertTrue(networkEvents.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertEquals("Connection refused", networkController.hudState.playbackError)

            networkController.retryPlayback()
            val retry = networkEvents.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertFalse(retry.forceTranscode)
            assertFalse(retry.forceSafeAudio)
            assertEquals(90_000L, retry.positionMs)
        } finally {
            detachNetwork()
        }
    }

    @Test
    fun videoAspectModeMapsExhaustivelyToContentScale() {
        assertEquals(ContentScale.Fit, VideoAspectMode.Fit.toContentScale())
        assertEquals(ContentScale.Crop, VideoAspectMode.Crop.toContentScale())
        assertEquals(ContentScale.FillBounds, VideoAspectMode.Stretch.toContentScale())
        assertEquals(3, VideoAspectMode.entries.size)
        assertEquals(
            listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f),
            PlaybackSpeed.entries.map { it.multiplier },
        )
    }

    @Test
    fun playbackSpeedAndAspectModeApplyLivePreserveAcrossReloadAndEpisodeSwitchAndResetOnNewItem() {
        val nextEp = sampleNextEpisode()
        val controller =
            createController(
                resumePositionMs = 30_000L,
                durationMs = 600_000L,
                nextEpisode = nextEp,
            )
        val detach = controller.attach()
        try {
            assertEquals(PlaybackSpeed.X1_0, controller.hudState.playbackSpeed)
            assertEquals(VideoAspectMode.Fit, controller.hudState.aspectMode)
            assertEquals(1.0f, controller.player.playbackParameters.speed, 0.001f)

            controller.selectPlaybackSpeed(PlaybackSpeed.X1_5)
            controller.selectAspectMode(VideoAspectMode.Crop)
            assertEquals(PlaybackSpeed.X1_5, controller.hudState.playbackSpeed)
            assertEquals(VideoAspectMode.Crop, controller.hudState.aspectMode)
            assertEquals(1.5f, controller.player.playbackParameters.speed, 0.001f)

            controller.applyPlan(
                controller.activePlan.copy(
                    playSessionId = "session-reload",
                    streamUrl = "http://127.0.0.1:1/video-transcode.m3u8",
                ),
            )
            assertEquals(PlaybackSpeed.X1_5, controller.hudState.playbackSpeed)
            assertEquals(VideoAspectMode.Crop, controller.hudState.aspectMode)
            assertEquals(1.5f, controller.player.playbackParameters.speed, 0.001f)

            controller.applyPlan(
                controller.activePlan.copy(
                    itemId = nextEp.id,
                    playSessionId = "session-next-ep",
                    streamUrl = "http://127.0.0.1:1/ep-2.mkv",
                    nextEpisode = null,
                ),
            )
            assertEquals(PlaybackSpeed.X1_5, controller.hudState.playbackSpeed)
            assertEquals(VideoAspectMode.Crop, controller.hudState.aspectMode)
            assertEquals(1.5f, controller.player.playbackParameters.speed, 0.001f)

            controller.selectAspectMode(VideoAspectMode.Fit)
            assertEquals(VideoAspectMode.Fit, controller.hudState.aspectMode)

            controller.selectAspectMode(VideoAspectMode.Stretch)
            controller.applyPlan(
                controller.activePlan.copy(
                    itemId = "mov-unrelated",
                    playSessionId = "session-unrelated",
                    streamUrl = "http://127.0.0.1:1/other-movie.mkv",
                ),
            )
            assertEquals(PlaybackSpeed.X1_0, controller.hudState.playbackSpeed)
            assertEquals(VideoAspectMode.Fit, controller.hudState.aspectMode)
            assertEquals(1.0f, controller.player.playbackParameters.speed, 0.001f)
        } finally {
            detach()
        }
    }

    @Test
    fun speedHoldBoostAppliesTwoXAndRestoresPriorSpeedOnReleaseAndInterruptions() {
        val controller = createController(resumePositionMs = 30_000L, durationMs = 600_000L)
        val detach = controller.attach()
        try {
            controller.selectPlaybackSpeed(PlaybackSpeed.X1_25)
            assertEquals(1.25f, controller.player.playbackParameters.speed, 0.001f)

            controller.setSpeedHoldBoost(true)
            assertTrue(controller.isSpeedBoostActive)
            assertEquals(PlaybackSpeed.X1_25, controller.hudState.playbackSpeed)
            assertEquals(PlaybackSpeed.X2_0, controller.effectivePlaybackSpeed())
            assertEquals(2.0f, controller.player.playbackParameters.speed, 0.001f)

            controller.setSpeedHoldBoost(false)
            assertFalse(controller.isSpeedBoostActive)
            assertEquals(PlaybackSpeed.X1_25, controller.effectivePlaybackSpeed())
            assertEquals(1.25f, controller.player.playbackParameters.speed, 0.001f)

            controller.setSpeedHoldBoost(true)
            assertTrue(controller.isSpeedBoostActive)
            controller.pauseIfPlaying()
            assertFalse(controller.isSpeedBoostActive)
            assertEquals(1.25f, controller.player.playbackParameters.speed, 0.001f)

            controller.setSpeedHoldBoost(true)
            controller.applyPlan(controller.activePlan.copy(playSessionId = "session-boost-reload"))
            assertFalse(controller.isSpeedBoostActive)
            assertEquals(1.25f, controller.player.playbackParameters.speed, 0.001f)

            controller.setSpeedHoldBoost(true)
            controller.beginTouchScrub(90_000L)
            assertFalse(controller.isSpeedBoostActive)
            assertEquals(1.25f, controller.player.playbackParameters.speed, 0.001f)
            controller.cancelScrub()

            controller.setSpeedHoldBoost(true)
            controller.stepScrub(1)
            assertFalse(controller.isSpeedBoostActive)
            assertEquals(1.25f, controller.player.playbackParameters.speed, 0.001f)
            controller.cancelScrub()

            controller.setSpeedHoldBoost(true)
            controller.openPicker(PlayerPicker.Options)
            assertFalse(controller.isSpeedBoostActive)
            assertEquals(1.25f, controller.player.playbackParameters.speed, 0.001f)
            controller.closePicker()

            prepareReadyPlayingMedia(controller, durationMs = 600_000L, positionMs = 30_000L)
            controller.setSpeedHoldBoost(true)
            assertTrue(controller.isSpeedBoostActive)
            controller.player.pause()
            waitUntilPaused(controller)
            assertFalse(controller.isSpeedBoostActive)
            assertEquals(1.25f, controller.player.playbackParameters.speed, 0.001f)
        } finally {
            detach()
        }
    }

    @Test
    fun mobileGestureZoneClassificationTapStackingAndVerticalFractionClamping() {
        assertEquals(TapSeekZone.Back, classifyTapSeekZone(100f, 900f))
        assertEquals(TapSeekZone.Center, classifyTapSeekZone(450f, 900f))
        assertEquals(TapSeekZone.Forward, classifyTapSeekZone(800f, 900f))
        assertEquals(TapSeekZone.Center, classifyTapSeekZone(100f, 0f))

        assertEquals(
            VerticalDragZone.None,
            classifyVerticalDragZone(10f, 200f, 900f, 500f, 32f, 48f),
        )
        assertEquals(
            VerticalDragZone.None,
            classifyVerticalDragZone(890f, 200f, 900f, 500f, 32f, 48f),
        )
        assertEquals(
            VerticalDragZone.None,
            classifyVerticalDragZone(200f, 20f, 900f, 500f, 32f, 48f),
        )
        assertEquals(
            VerticalDragZone.None,
            classifyVerticalDragZone(200f, 480f, 900f, 500f, 32f, 48f),
        )
        assertEquals(
            VerticalDragZone.Brightness,
            classifyVerticalDragZone(200f, 250f, 900f, 500f, 32f, 48f),
        )
        assertEquals(
            VerticalDragZone.Volume,
            classifyVerticalDragZone(700f, 250f, 900f, 500f, 32f, 48f),
        )

        val accumulator = DoubleTapSeekAccumulator(stackWindowMs = 750L)
        assertFalse(accumulator.isStackActive(TapSeekZone.Back, 1_000L))
        val tap1 = accumulator.recordSeekTap(TapSeekZone.Back, 10, 30, 1_000L)
        assertEquals(-10, tap1?.totalSeconds)
        assertTrue(accumulator.isStackActive(TapSeekZone.Back, 1_300L))
        assertFalse(accumulator.isStackActive(TapSeekZone.Forward, 1_300L))

        val tap2 = accumulator.recordSeekTap(TapSeekZone.Back, 10, 30, 1_300L)
        assertEquals(-20, tap2?.totalSeconds)

        val tap3 = accumulator.recordSeekTap(TapSeekZone.Back, 10, 30, 1_700L)
        assertEquals(-30, tap3?.totalSeconds)

        assertFalse(accumulator.isStackActive(TapSeekZone.Back, 2_600L))
        val afterExpiry = accumulator.recordSeekTap(TapSeekZone.Back, 10, 30, 2_600L)
        assertEquals(-10, afterExpiry?.totalSeconds)

        val switchedForward = accumulator.recordSeekTap(TapSeekZone.Forward, 10, 30, 2_700L)
        assertEquals(30, switchedForward?.totalSeconds)
        assertNull(accumulator.recordSeekTap(TapSeekZone.Center, 10, 30, 2_800L))

        assertEquals(0.75f, computeAdjustedFraction(0.5f, -100f, 400f), 0.001f)
        assertEquals(1.0f, computeAdjustedFraction(0.8f, -300f, 400f), 0.001f)
        assertEquals(0.0f, computeAdjustedFraction(0.2f, 300f, 400f), 0.001f)
        assertEquals(0.5f, computeAdjustedFraction(0.5f, -100f, 0f), 0.001f)
    }

    @Test
    fun mobileWidenedTapZonesStackCompletionWindowAndHorizontalSeekMathRespectBounds() {
        assertEquals(TapSeekZone.Back, classifyTapSeekZone(399f, 1_000f))
        assertEquals(TapSeekZone.Center, classifyTapSeekZone(400f, 1_000f))
        assertEquals(TapSeekZone.Center, classifyTapSeekZone(600f, 1_000f))
        assertEquals(TapSeekZone.Forward, classifyTapSeekZone(601f, 1_000f))

        val accumulator = DoubleTapSeekAccumulator(stackWindowMs = 750L)
        assertEquals(-10, accumulator.recordSeekTap(TapSeekZone.Back, 10, 30, nowMs = 1_120L)?.totalSeconds)
        assertTrue(accumulator.isStackActive(TapSeekZone.Back, 1_820L))
        assertEquals(
            -20,
            accumulator
                .recordSeekTap(
                    zone = TapSeekZone.Back,
                    seekBackSeconds = 10,
                    seekForwardSeconds = 30,
                    nowMs = 1_940L,
                    windowReferenceMs = 1_820L,
                )?.totalSeconds,
        )
        assertTrue(accumulator.isStackActive(TapSeekZone.Back, 2_640L))

        assertFalse(isWithinHorizontalSeekBounds(31.9f, 1_000f, 32f))
        assertFalse(isWithinHorizontalSeekBounds(968.1f, 1_000f, 32f))
        assertTrue(isWithinHorizontalSeekBounds(32f, 1_000f, 32f))
        assertTrue(isWithinHorizontalSeekBounds(968f, 1_000f, 32f))
        assertTrue(isWithinHorizontalSeekBounds(500f, 1_000f, 32f))
        assertFalse(isWithinHorizontalSeekBounds(50f, 0f, 32f))
        assertFalse(isWithinHorizontalSeekBounds(32f, 64f, 32f))

        assertEquals(
            120_000L + HORIZONTAL_SEEK_FULL_WIDTH_SPAN_MS / 2L,
            computeHorizontalSeekTargetMs(120_000L, 500f, 1_000f, 7_200_000L),
        )
        assertEquals(
            120_000L - HORIZONTAL_SEEK_FULL_WIDTH_SPAN_MS / 2L,
            computeHorizontalSeekTargetMs(120_000L, -500f, 1_000f, 7_200_000L),
        )
        assertEquals(0L, computeHorizontalSeekTargetMs(20_000L, -500f, 1_000f, 7_200_000L))
        assertEquals(7_200_000L, computeHorizontalSeekTargetMs(7_180_000L, 500f, 1_000f, 7_200_000L))
        assertEquals(25_000L, computeHorizontalSeekTargetMs(10_000L, 500f, 1_000f, 30_000L))
        assertEquals(0L, computeHorizontalSeekTargetMs(10_000L, -500f, 1_000f, 30_000L))
        assertEquals(10_000L, computeHorizontalSeekTargetMs(10_000L, 500f, 1_000f, 0L))
        assertEquals(10_000L, computeHorizontalSeekTargetMs(10_000L, 500f, 0f, 30_000L))
        assertEquals(10_000L, computeHorizontalSeekTargetMs(10_000L, Float.NaN, 1_000f, 30_000L))
    }

    @Test
    fun pipEligibilityAspectRatioClampingAndLifecycleStopSuppression() {
        val activeMobile =
            PlayerPipState(
                inPlayer = true,
                isPlaying = true,
                videoWidth = 1920,
                videoHeight = 1080,
            )
        assertTrue(isPipEligible(isTv = false, pipState = activeMobile))
        assertFalse(isPipEligible(isTv = true, pipState = activeMobile))
        assertFalse(isPipEligible(isTv = false, pipState = activeMobile.copy(isPlaying = false)))
        assertFalse(isPipEligible(isTv = false, pipState = activeMobile.copy(inPlayer = false)))

        assertEquals(Rational(16, 9), computePipAspectRatio(0, 0))
        assertEquals(Rational(16, 9), computePipAspectRatio(1920, 1080, Float.NaN))
        assertEquals(Rational(1920, 1080), computePipAspectRatio(1920, 1080))
        assertEquals(Rational(1080, 1920), computePipAspectRatio(1080, 1920))
        assertEquals(Rational(239, 100), computePipAspectRatio(3840, 1600))
        assertEquals(Rational(100, 239), computePipAspectRatio(1000, 3000))
        assertEquals(Rational(1024, 576), computePipAspectRatio(720, 576, 1.4222f))

        val events = mutableListOf<AppEvent>()
        val controller = createController(resumePositionMs = 60_000L, durationMs = 600_000L, events = events)
        val detach = controller.attach()
        try {
            prepareReadyPlayingMedia(controller, durationMs = 600_000L, positionMs = 60_000L)
            events.clear()

            controller.onLifecycleStop(suppressAutoPause = true)
            assertFalse(controller.isLifecycleStarted)
            assertTrue(controller.player.playWhenReady)

            controller.onLifecycleStop(suppressAutoPause = false)
            assertFalse(controller.player.playWhenReady)

            controller.finish()
            val close = events.filterIsInstance<AppEvent.ClosePlayback>().single()
            assertEquals("mov-scrub", close.plan.itemId)
        } finally {
            detach()
        }
    }

    @Test
    fun matchFrameRateConfiguresMedia3StrategyAppliesAndRestoresAcrossLifecycle() {
        val mode60 = DisplayModeCandidate(modeId = 1, physicalWidth = 3840, physicalHeight = 2160, refreshRateHz = 60.0f)
        val mode23976 = DisplayModeCandidate(modeId = 2, physicalWidth = 3840, physicalHeight = 2160, refreshRateHz = 23.976f)
        val mobileHost = FakePlayerDisplayModeHost(current = mode60, supported = listOf(mode60, mode23976))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mobileController =
            PlayerController(
                context = context,
                initialPlan = scrubTestPlan(resumePositionMs = 0L, durationMs = 600_000L),
                dispatch = {},
                isTv = false,
                matchFrameRateMode = MatchFrameRateMode.ALWAYS,
                displayRefreshRateController = DisplayRefreshRateController(mobileHost),
            )
        val detachMobile = mobileController.attach()
        try {
            assertEquals(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF, mobileController.player.videoChangeFrameRateStrategy)
            mobileController.onVideoFrameRateChanged(23.976f)
            assertEquals(emptyList<Int>(), mobileHost.writes)
        } finally {
            detachMobile()
        }

        val tvHost = FakePlayerDisplayModeHost(current = mode60, supported = listOf(mode60, mode23976))
        val tvController =
            PlayerController(
                context = context,
                initialPlan = scrubTestPlan(resumePositionMs = 0L, durationMs = 600_000L),
                dispatch = {},
                isTv = true,
                matchFrameRateMode = MatchFrameRateMode.OFF,
                displayRefreshRateController = DisplayRefreshRateController(tvHost),
            )
        val detachTv = tvController.attach()
        try {
            assertEquals(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF, tvController.player.videoChangeFrameRateStrategy)
            tvController.onVideoFrameRateChanged(23.976f)
            assertEquals(emptyList<Int>(), tvHost.writes)

            tvController.updateMatchFrameRateMode(MatchFrameRateMode.SEAMLESS_ONLY)
            assertEquals(
                C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS,
                tvController.player.videoChangeFrameRateStrategy,
            )
            assertEquals(emptyList<Int>(), tvHost.writes)

            tvHost.current = mode23976
            tvController.updateMatchFrameRateMode(MatchFrameRateMode.ALWAYS)
            assertEquals(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF, tvController.player.videoChangeFrameRateStrategy)
            assertEquals(listOf(mode23976.modeId), tvHost.writes)

            tvController.onLifecycleStop(suppressAutoPause = true)
            assertEquals(0, tvHost.preferredModeId)

            tvController.setLifecycleStarted(true)
            assertEquals(mode23976.modeId, tvHost.preferredModeId)

            tvController.onLifecycleStop(suppressAutoPause = false)
            assertEquals(0, tvHost.preferredModeId)

            tvController.setLifecycleStarted(true)
            assertEquals(0, tvHost.preferredModeId)

            tvController.player.playWhenReady = true
            tvController.onLifecycleResume()
            assertEquals(mode23976.modeId, tvHost.preferredModeId)

            tvController.onVideoFrameRateChanged(Format.NO_VALUE.toFloat())
            assertEquals(0, tvHost.preferredModeId)

            tvController.onVideoFrameRateChanged(23.976f)
            assertEquals(mode23976.modeId, tvHost.preferredModeId)

            tvController.applyPlan(
                scrubTestPlan(resumePositionMs = 0L, durationMs = 600_000L).copy(
                    itemId = "mov-other",
                    playSessionId = "session-other",
                ),
            )
            assertEquals(0, tvHost.preferredModeId)
            tvController.onLifecycleResume()
            assertEquals(0, tvHost.preferredModeId)

            tvController.onVideoFrameRateChanged(23.976f)
            assertEquals(mode23976.modeId, tvHost.preferredModeId)
            tvController.handlePlayerError(
                PlaybackException("decoder failed", null, PlaybackException.ERROR_CODE_DECODER_INIT_FAILED),
            )
            assertEquals(mode23976.modeId, tvHost.preferredModeId)
            tvController.setReloading(true)
            tvController.setReloading(false)
            assertEquals(0, tvHost.preferredModeId)

            tvController.applyPlan(
                scrubTestPlan(resumePositionMs = 0L, durationMs = 600_000L).copy(
                    itemId = "mov-fatal",
                    playSessionId = "session-fatal",
                ),
            )
            tvController.onVideoFrameRateChanged(23.976f)
            assertEquals(mode23976.modeId, tvHost.preferredModeId)
            tvController.handlePlayerError(
                PlaybackException("network failed", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED),
            )
            assertEquals(0, tvHost.preferredModeId)

            tvController.finish()
            assertEquals(0, tvHost.preferredModeId)
            tvController.updateMatchFrameRateMode(MatchFrameRateMode.SEAMLESS_ONLY)
            assertEquals(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF, tvController.player.videoChangeFrameRateStrategy)
        } finally {
            detachTv()
        }
        assertEquals(0, tvHost.preferredModeId)

        val disposeHost = FakePlayerDisplayModeHost(current = mode60, supported = listOf(mode60, mode23976))
        val disposeController =
            PlayerController(
                context = context,
                initialPlan = scrubTestPlan(resumePositionMs = 0L, durationMs = 600_000L),
                dispatch = {},
                isTv = true,
                matchFrameRateMode = MatchFrameRateMode.ALWAYS,
                displayRefreshRateController = DisplayRefreshRateController(disposeHost),
            )
        val detachDispose = disposeController.attach()
        disposeController.onVideoFrameRateChanged(23.976f)
        assertEquals(mode23976.modeId, disposeHost.preferredModeId)
        detachDispose()
        assertEquals(0, disposeHost.preferredModeId)
    }

    @Test
    fun scrubUpdatesTimelineHolderWithoutMutatingHudStateOrHudGeneration() {
        val controller = createController(resumePositionMs = 60_000L, durationMs = 600_000L)
        val detach = controller.attach()
        try {
            prepareReadyPlayingMedia(controller, durationMs = 600_000L, positionMs = 60_000L)

            controller.beginTouchScrub(100_000L)
            assertTrue(controller.hudState.isScrubbing)
            assertEquals(100_000L, controller.timeline.scrubPreviewMs)

            val touchHudSnapshot = controller.hudState
            val touchHudGeneration = controller.hudGeneration

            controller.updateTouchScrub(150_000L)
            controller.updateTouchScrub(220_000L)
            controller.updateTouchScrub(180_000L)

            assertEquals(180_000L, controller.timeline.scrubPreviewMs)
            assertSame(touchHudSnapshot, controller.hudState)
            assertEquals(touchHudGeneration, controller.hudGeneration)

            controller.cancelScrub()
            assertFalse(controller.hudState.isScrubbing)

            controller.stepScrub(1)
            assertTrue(controller.hudState.isScrubbing)
            val firstStepPreview = requireNotNull(controller.timeline.scrubPreviewMs)
            val stepHudSnapshot = controller.hudState
            val stepHudGeneration = controller.hudGeneration
            val stepScrubGeneration = controller.scrubGeneration

            controller.stepScrub(1)
            assertTrue(requireNotNull(controller.timeline.scrubPreviewMs) > firstStepPreview)
            assertSame(stepHudSnapshot, controller.hudState)
            assertEquals(stepHudGeneration, controller.hudGeneration)
            assertEquals(stepScrubGeneration + 1, controller.scrubGeneration)
        } finally {
            detach()
        }
    }

    @Test
    fun brightnessAndVolumeHelpersQuantizeAndSkipRedundantWrites() {
        assertEquals(0.01f, quantizeWindowBrightness(0f), 0.0001f)
        assertEquals(0.01f, quantizeWindowBrightness(-0.5f), 0.0001f)
        assertEquals(0.43f, quantizeWindowBrightness(0.426f), 0.0001f)
        assertEquals(1.0f, quantizeWindowBrightness(1.4f), 0.0001f)

        val window =
            Robolectric
                .buildActivity(Activity::class.java)
                .create()
                .get()
                .window
        val applied = applyWindowBrightness(window, 0.504f, Float.NaN)
        assertEquals(0.50f, applied!!, 0.0001f)
        assertEquals(0.50f, window.attributes.screenBrightness, 0.0001f)

        window.attributes =
            window.attributes.apply {
                screenBrightness = 0.99f
            }
        val skipped = applyWindowBrightness(window, 0.502f, applied)
        assertEquals(0.50f, skipped!!, 0.0001f)
        assertEquals(0.99f, window.attributes.screenBrightness, 0.0001f)

        val updated = applyWindowBrightness(window, 0.52f, skipped)
        assertEquals(0.52f, updated!!, 0.0001f)
        assertEquals(0.52f, window.attributes.screenBrightness, 0.0001f)

        val minBoundary = applyWindowBrightness(window, 0.0f, 0.013f)
        assertEquals(0.01f, minBoundary!!, 0.0001f)
        assertEquals(0.01f, window.attributes.screenBrightness, 0.0001f)

        val maxBoundary = applyWindowBrightness(window, 1.0f, 0.997f)
        assertEquals(1.0f, maxBoundary!!, 0.0001f)
        assertEquals(1.0f, window.attributes.screenBrightness, 0.0001f)

        window.attributes =
            window.attributes.apply {
                screenBrightness = 0.40f
            }
        val clampedMaxSkipped = applyWindowBrightness(window, 1.0f, maxBoundary)
        assertEquals(1.0f, clampedMaxSkipped!!, 0.0001f)
        assertEquals(0.40f, window.attributes.screenBrightness, 0.0001f)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val audioManager = context.getSystemService(AudioManager::class.java)
        val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        assertTrue(maxVolume >= 2)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)

        assertEquals(
            0,
            applyMediaVolume(
                audioManager = audioManager,
                fraction = 0.8f,
                maxVolume = maxVolume,
                isVolumeFixed = true,
                lastAppliedIndex = 0,
            ),
        )
        assertEquals(0, audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))

        val expectedTarget = (maxVolume / 2).coerceAtLeast(1)
        val targetFraction = expectedTarget.toFloat() / maxVolume.toFloat()
        val appliedIndex =
            applyMediaVolume(
                audioManager = audioManager,
                fraction = targetFraction,
                maxVolume = maxVolume,
                isVolumeFixed = false,
                lastAppliedIndex = 0,
            )
        assertEquals(expectedTarget, appliedIndex)
        assertEquals(expectedTarget, audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))

        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        assertEquals(
            expectedTarget,
            applyMediaVolume(
                audioManager = audioManager,
                fraction = targetFraction,
                maxVolume = maxVolume,
                isVolumeFixed = false,
                lastAppliedIndex = expectedTarget,
            ),
        )
        assertEquals(0, audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
    }

    @Test
    fun displayRefreshRateControllerShortCircuitsRepeatedSameFrameRateQueries() {
        val mode60 = DisplayModeCandidate(modeId = 1, physicalWidth = 3840, physicalHeight = 2160, refreshRateHz = 60.0f)
        val mode23976 = DisplayModeCandidate(modeId = 2, physicalWidth = 3840, physicalHeight = 2160, refreshRateHz = 23.976f)
        val host = FakePlayerDisplayModeHost(current = mode60, supported = listOf(mode60, mode23976))
        val controller = DisplayRefreshRateController(host)

        controller.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 23.976f)
        assertEquals(1, host.currentModeReads)
        assertEquals(1, host.supportedModesReads)
        assertEquals(listOf(mode23976.modeId), host.writes)

        repeat(4) {
            controller.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 23.976f)
        }
        assertEquals(1, host.currentModeReads)
        assertEquals(1, host.supportedModesReads)
        assertEquals(listOf(mode23976.modeId), host.writes)

        controller.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 23.976f, forceApply = true)
        assertEquals(2, host.currentModeReads)
        assertEquals(2, host.supportedModesReads)

        controller.restore()
        controller.applyForVideoFrameRate(MatchFrameRateMode.ALWAYS, 23.976f)
        assertEquals(3, host.currentModeReads)
        assertEquals(3, host.supportedModesReads)
        assertEquals(listOf(mode23976.modeId, 0, mode23976.modeId), host.writes)
    }

    private class FakePlayerDisplayModeHost(
        var current: DisplayModeCandidate,
        private val supported: List<DisplayModeCandidate>,
    ) : DisplayModeHost {
        var preferredModeId: Int = 0
        var currentModeReads: Int = 0
        var supportedModesReads: Int = 0
        val writes = mutableListOf<Int>()

        override fun currentMode(): DisplayModeCandidate {
            currentModeReads += 1
            return current
        }

        override fun supportedModes(): List<DisplayModeCandidate> {
            supportedModesReads += 1
            return supported
        }

        override fun preferredDisplayModeId(): Int = preferredModeId

        override fun setPreferredDisplayModeId(modeId: Int) {
            preferredModeId = modeId
            writes.add(modeId)
            current =
                if (modeId == 0) {
                    supported.first()
                } else {
                    supported.firstOrNull { it.modeId == modeId } ?: current
                }
        }
    }

    private fun playToEnd(
        controller: PlayerController,
        durationMs: Long,
        startPositionMs: Long,
    ) {
        controller.player.setMediaSource(SilenceMediaSource(durationMs * 1_000L), startPositionMs)
        controller.player.playWhenReady = true
        controller.player.prepare()
        waitUntilEnded(controller)
    }

    private fun waitUntilEnded(controller: PlayerController) {
        val playbackLooper = controller.player.playbackLooper
        val deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos()
        while (controller.player.playbackState != androidx.media3.common.Player.STATE_ENDED && System.nanoTime() < deadline) {
            shadowOf(playbackLooper).idle()
            shadowOf(Looper.getMainLooper()).idle()
            if (controller.player.playbackState == androidx.media3.common.Player.STATE_ENDED) break
            ShadowSystemClock.advanceBy(Duration.ofMillis(25L))
            Thread.sleep(1L)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(androidx.media3.common.Player.STATE_ENDED, controller.player.playbackState)
    }

    private fun sampleNextEpisode(): AdjacentEpisode =
        AdjacentEpisode(
            id = "ep-next",
            seasonNumber = 1u,
            episodeNumber = 2u,
            title = "Half Loop",
            imageUrl = "http://127.0.0.1:1/ep-next.jpg",
        )

    private fun settleSeekPlayback(controller: PlayerController) {
        val deadline = System.nanoTime() + Duration.ofMillis(100).toNanos()
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5L)
        }
        waitUntilPlaying(controller)
    }

    private fun preparePausedMedia(
        controller: PlayerController,
        durationMs: Long,
        positionMs: Long,
    ) {
        controller.player.playWhenReady = false
        controller.player.setMediaSource(SilenceMediaSource(durationMs * 1_000L), positionMs)
        controller.player.prepare()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun createController(
        resumePositionMs: Long,
        durationMs: Long,
        events: MutableList<AppEvent> = mutableListOf(),
        seekBackSeconds: Int = DEFAULT_SEEK_BACK_SECONDS,
        seekForwardSeconds: Int = DEFAULT_SEEK_FORWARD_SECONDS,
        chapters: List<PlaybackChapter> = emptyList(),
        segments: List<MediaSegment> = emptyList(),
        segmentSkipPreferences: SegmentSkipPreferences = DEFAULT_SEGMENT_SKIP_PREFERENCES,
        nextEpisode: AdjacentEpisode? = null,
        autoPlayNextEpisode: Boolean = true,
    ): PlayerController {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return PlayerController(
            context = context,
            initialPlan =
                scrubTestPlan(
                    resumePositionMs = resumePositionMs,
                    durationMs = durationMs,
                    chapters = chapters,
                    segments = segments,
                    nextEpisode = nextEpisode,
                ),
            dispatch = { events.add(it) },
            seekBackSeconds = seekBackSeconds,
            seekForwardSeconds = seekForwardSeconds,
            segmentSkipPreferences = segmentSkipPreferences,
            autoPlayNextEpisode = autoPlayNextEpisode,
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

    private fun waitUntilPaused(controller: PlayerController) {
        val deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos()
        while ((controller.player.isPlaying || controller.hudState.isPlaying) && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5L)
        }
        assertFalse(controller.player.isPlaying)
        assertFalse(controller.hudState.isPlaying)
    }
}

private fun scrubTestPlan(
    resumePositionMs: Long,
    durationMs: Long,
    chapters: List<PlaybackChapter> = emptyList(),
    segments: List<MediaSegment> = emptyList(),
    nextEpisode: AdjacentEpisode? = null,
): PlaybackPlan =
    PlaybackPlan(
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
        nextEpisode = nextEpisode,
        selectedAudioIndex = null,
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
        chapters = chapters,
        segments = segments,
    )
