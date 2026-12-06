package dev.butterfin.app.ui

import android.content.Context
import android.os.Looper
import android.view.KeyEvent as AndroidKeyEvent
import androidx.annotation.OptIn
import androidx.compose.ui.input.key.KeyEvent
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.ui.player.DEFAULT_SEEK_BACK_SECONDS
import dev.butterfin.app.ui.player.DEFAULT_SEEK_FORWARD_SECONDS
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.player.ScrubAccelerator
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            assertTrue(
                events.filterIsInstance<AppEvent.ReportPlayback>()
                    .none { it.event == PlaybackEvent.PAUSED },
            )

            assertTrue(controller.commitPendingScrub())
            waitUntilPlaying(controller)

            assertTrue(controller.player.playWhenReady)
            assertNull(controller.hudState.scrubPreviewMs)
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

            controller.updateTouchScrub(240_000L)
            assertFalse(controller.player.playWhenReady)
            assertEquals(240_000L, controller.hudState.scrubPreviewMs)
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
)
