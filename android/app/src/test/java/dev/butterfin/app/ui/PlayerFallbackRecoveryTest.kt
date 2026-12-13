package dev.butterfin.app.ui

import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Looper
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import dev.butterfin.app.R
import dev.butterfin.app.prepareReadyPlayingMedia
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.detectSupportedVideoCodecs
import dev.butterfin.app.state.resolveHdrCapabilities
import dev.butterfin.app.testPlaybackPlan
import dev.butterfin.app.testSubtitleTrack
import dev.butterfin.app.ui.player.PLAYER_BUFFERING_INDICATOR_TEST_TAG
import dev.butterfin.app.ui.player.PLAYER_STATS_OVERLAY_TEST_TAG
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.player.PlayerPicker
import dev.butterfin.app.ui.player.PlayerScreenContent
import dev.butterfin.app.ui.player.collectLocalDecoderMimeTypes
import dev.butterfin.app.ui.player.isUsableLocalDecoder
import dev.butterfin.app.ui.player.rememberPlayerController
import dev.butterfin.app.ui.shared.ButterfinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.MediaCodecInfoBuilder
import uniffi.butterfin_core.HdrCapabilities
import uniffi.butterfin_core.PlaybackEvent
import uniffi.butterfin_core.PlaybackMode
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.VideoCodec
import uniffi.butterfin_core.VideoCodecPreference
import java.time.Duration

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w960dp-h540dp-land-xhdpi")
class PlayerFallbackRecoveryTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun directPlayFallbackRecoversSilentlyThroughStateIdleAndSurfacesStatsDiagnosticsUntilCleared() {
        val fallbackLabel = composeRule.activity.getString(R.string.player_stats_fallback)
        val failedTitle = composeRule.activity.getString(R.string.player_playback_failed)
        val retryLabel = composeRule.activity.getString(R.string.action_retry)

        val directPlayPlan =
            testPlaybackPlan(
                itemId = "mov-fallback",
                mediaSourceId = "src-fallback",
                playSessionId = "session-direct",
                resumePositionMs = 120_000UL,
                durationMs = 3_600_000UL,
            )
        var currentPlan by mutableStateOf(directPlayPlan)
        var isReloading by mutableStateOf(false)
        val events = mutableListOf<AppEvent>()
        val controllerRef =
            setPlayerScreenContent(
                planProvider = { currentPlan },
                isReloadingProvider = { isReloading },
                dispatch = { events.add(it) },
            )

        prepareReadyPlayingMedia(controllerRef, durationMs = 600_000L, positionMs = 30_000L)
        composeRule.waitForIdle()
        composeRule.runOnIdle { controllerRef.hideHud() }
        composeRule.waitForIdle()
        assertFalse(controllerRef.hudState.showHud)
        events.clear()

        val audioTrackError =
            PlaybackException(
                "AudioTrack init failed",
                null,
                PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            )
        composeRule.runOnIdle {
            controllerRef.handlePlayerError(audioTrackError)
            controllerRef.player.stop()
        }
        waitUntilIdleState(controllerRef)

        val reload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
        assertTrue(reload.forceTranscode)
        assertTrue(reload.forceSafeAudio)
        assertNull(controllerRef.hudState.playbackError)
        assertTrue(controllerRef.hudState.isBuffering)
        assertFalse(controllerRef.hudState.showHud)
        assertNull(controllerRef.hudState.activePicker)
        assertTrue(events.filterIsInstance<AppEvent.ReportPlayback>().none { it.event == PlaybackEvent.PAUSED })
        assertEquals(
            audioTrackError.errorCodeName,
            controllerRef.hudState.telemetry.directPlayFallbackReason,
        )
        composeRule.onNodeWithText(failedTitle).assertDoesNotExist()
        composeRule.onNodeWithText(retryLabel).assertDoesNotExist()
        composeRule.onNodeWithTag(PLAYER_BUFFERING_INDICATOR_TEST_TAG).assertIsDisplayed()

        composeRule.runOnIdle { controllerRef.togglePlayPause() }
        composeRule.waitForIdle()
        assertEquals(1, events.count { it is AppEvent.ReloadPlayback })
        assertFalse(controllerRef.hudState.showHud)

        val transcodePlan =
            directPlayPlan.copy(
                playSessionId = "session-transcode",
                mode = PlaybackMode.OnlineTranscode(isHls = true),
                streamUrl = "http://127.0.0.1:1/master.m3u8",
            )
        composeRule.runOnIdle {
            isReloading = true
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            currentPlan = transcodePlan
            isReloading = false
        }
        composeRule.waitForIdle()

        assertNull(controllerRef.hudState.playbackError)
        assertEquals(
            audioTrackError.errorCodeName,
            controllerRef.hudState.telemetry.directPlayFallbackReason,
        )

        composeRule.runOnIdle { controllerRef.toggleStatsForNerds() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(PLAYER_STATS_OVERLAY_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText(fallbackLabel).assertIsDisplayed()
        composeRule.onNodeWithText(audioTrackError.errorCodeName).assertIsDisplayed()

        composeRule.runOnIdle {
            currentPlan =
                transcodePlan.copy(
                    playSessionId = "session-source-2",
                    mediaSourceId = "src-alt",
                )
        }
        composeRule.waitForIdle()
        assertNull(controllerRef.hudState.telemetry.directPlayFallbackReason)
        composeRule.onNodeWithText(fallbackLabel).assertDoesNotExist()

        composeRule.runOnIdle {
            currentPlan =
                directPlayPlan.copy(
                    playSessionId = "session-direct-2",
                    mediaSourceId = "src-direct-2",
                )
        }
        composeRule.waitForIdle()

        val decoderError =
            PlaybackException(
                "Decoder init failed",
                null,
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            )
        composeRule.runOnIdle { controllerRef.handlePlayerError(decoderError) }
        composeRule.waitForIdle()
        assertEquals(
            decoderError.errorCodeName,
            controllerRef.hudState.telemetry.directPlayFallbackReason,
        )

        composeRule.runOnIdle {
            currentPlan =
                directPlayPlan.copy(
                    playSessionId = "session-direct-3",
                    mediaSourceId = "src-direct-2",
                    mode = PlaybackMode.OnlineDirectPlay,
                )
        }
        composeRule.waitForIdle()
        assertNull(controllerRef.hudState.telemetry.directPlayFallbackReason)
        composeRule.onNodeWithText(fallbackLabel).assertDoesNotExist()

        composeRule.runOnIdle {
            currentPlan =
                directPlayPlan.copy(
                    playSessionId = "session-direct-4",
                    mediaSourceId = "src-direct-3",
                    mode = PlaybackMode.OnlineDirectPlay,
                )
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle { controllerRef.handlePlayerError(decoderError) }
        composeRule.waitForIdle()
        assertEquals(
            decoderError.errorCodeName,
            controllerRef.hudState.telemetry.directPlayFallbackReason,
        )

        composeRule.runOnIdle {
            currentPlan =
                directPlayPlan.copy(
                    itemId = "mov-next",
                    mediaSourceId = "src-next",
                    playSessionId = "session-next",
                    mode = PlaybackMode.OnlineTranscode(isHls = true),
                )
        }
        composeRule.waitForIdle()
        assertNull(controllerRef.hudState.telemetry.directPlayFallbackReason)
        composeRule.onNodeWithText(fallbackLabel).assertDoesNotExist()
    }

    @Test
    fun fallbackReloadFailurePromotesErrorCardForTransitionCoalescedAndSameErrorFailures() {
        val retryLabel = composeRule.activity.getString(R.string.action_retry)
        val initialPlan =
            testPlaybackPlan(
                itemId = "mov-fallback",
                mediaSourceId = "src-fallback",
                playSessionId = "session-direct",
                resumePositionMs = 120_000UL,
                durationMs = 3_600_000UL,
            )
        var currentPlan by mutableStateOf(initialPlan)
        var isReloading by mutableStateOf(false)
        var reloadError by mutableStateOf<String?>(null)
        val events = mutableListOf<AppEvent>()
        val controllerRef =
            setPlayerScreenContent(
                planProvider = { currentPlan },
                isReloadingProvider = { isReloading },
                reloadErrorProvider = { reloadError },
                dispatch = { events.add(it) },
            )

        composeRule.runOnIdle { controllerRef.hideHud() }
        composeRule.waitForIdle()

        val decoderError =
            PlaybackException(
                "Hardware decoder failed",
                null,
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            )
        composeRule.runOnIdle { controllerRef.handlePlayerError(decoderError) }
        composeRule.waitForIdle()
        assertNull(controllerRef.hudState.playbackError)
        assertFalse(controllerRef.hudState.showHud)

        composeRule.runOnIdle { isReloading = true }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            isReloading = false
            reloadError = "Server transcode unavailable"
        }
        composeRule.waitForIdle()

        assertFalse(controllerRef.hudState.isBuffering)
        assertTrue(controllerRef.hudState.showHud)
        assertNull(controllerRef.hudState.activePicker)
        assertEquals("Server transcode unavailable", controllerRef.hudState.playbackError)
        composeRule.onNodeWithText("Server transcode unavailable").assertIsDisplayed()
        composeRule.onNodeWithText(retryLabel).assertIsDisplayed()

        events.clear()
        composeRule.runOnIdle { controllerRef.retryPlayback() }
        composeRule.waitForIdle()
        val retryReload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
        assertTrue(retryReload.forceTranscode)
        assertTrue(retryReload.forceSafeAudio)

        composeRule.runOnIdle {
            reloadError = null
            currentPlan =
                initialPlan.copy(
                    itemId = "mov-coalesced",
                    mediaSourceId = "src-coalesced",
                    playSessionId = "session-coalesced",
                )
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle { controllerRef.hideHud() }
        composeRule.waitForIdle()

        composeRule.runOnIdle { controllerRef.handlePlayerError(decoderError) }
        composeRule.waitForIdle()
        assertNull(controllerRef.hudState.playbackError)
        assertFalse(controllerRef.hudState.showHud)

        composeRule.runOnIdle { reloadError = "Instant reload failure" }
        composeRule.waitForIdle()

        assertFalse(controllerRef.hudState.isBuffering)
        assertTrue(controllerRef.hudState.showHud)
        assertEquals("Instant reload failure", controllerRef.hudState.playbackError)
        composeRule.onNodeWithText("Instant reload failure").assertIsDisplayed()
        composeRule.onNodeWithText(retryLabel).assertIsDisplayed()

        composeRule.runOnIdle {
            currentPlan =
                initialPlan.copy(
                    itemId = "mov-same-error",
                    mediaSourceId = "src-same-error",
                    playSessionId = "session-same-error",
                )
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle { controllerRef.hideHud() }
        composeRule.waitForIdle()

        composeRule.runOnIdle { controllerRef.handlePlayerError(decoderError) }
        composeRule.waitForIdle()

        assertFalse(controllerRef.hudState.isBuffering)
        assertTrue(controllerRef.hudState.showHud)
        assertEquals("Instant reload failure", controllerRef.hudState.playbackError)
        composeRule.onNodeWithText("Instant reload failure").assertIsDisplayed()
        composeRule.onNodeWithText(retryLabel).assertIsDisplayed()
    }

    @Test
    fun terminalAndSecondFailureErrorsDisplayImmediatelyAndClearActivePicker() {
        val retryLabel = composeRule.activity.getString(R.string.action_retry)
        val initialPlan =
            testPlaybackPlan(
                itemId = "mov-fallback",
                mediaSourceId = "src-fallback",
                playSessionId = "session-direct",
                resumePositionMs = 120_000UL,
                durationMs = 3_600_000UL,
            )
        var currentPlan by mutableStateOf(initialPlan)
        val events = mutableListOf<AppEvent>()
        val controllerRef =
            setPlayerScreenContent(
                planProvider = { currentPlan },
                dispatch = { events.add(it) },
            )

        composeRule.runOnIdle { controllerRef.openPicker(PlayerPicker.Quality) }
        composeRule.waitForIdle()
        assertEquals(PlayerPicker.Quality, controllerRef.hudState.activePicker)
        events.clear()

        val networkError =
            PlaybackException(
                "Connection reset",
                null,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            )
        composeRule.runOnIdle { controllerRef.handlePlayerError(networkError) }
        composeRule.waitForIdle()

        assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
        assertFalse(controllerRef.hudState.isBuffering)
        assertTrue(controllerRef.hudState.showHud)
        assertNull(controllerRef.hudState.activePicker)
        assertEquals("Connection reset", controllerRef.hudState.playbackError)
        composeRule.onNodeWithText("Connection reset").assertIsDisplayed()
        composeRule.onNodeWithText(retryLabel).assertIsDisplayed()

        composeRule.runOnIdle { controllerRef.retryPlayback() }
        composeRule.waitForIdle()
        val networkRetry = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
        assertFalse(networkRetry.forceTranscode)
        assertFalse(networkRetry.forceSafeAudio)
        assertEquals(120_000L, networkRetry.positionMs)
        events.clear()

        composeRule.runOnIdle {
            currentPlan =
                initialPlan.copy(
                    playSessionId = "session-transcode-terminal",
                    mode = PlaybackMode.OnlineTranscode(isHls = true),
                )
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle { controllerRef.hideHud() }
        composeRule.waitForIdle()

        val decoderError =
            PlaybackException(
                "Transcode decoder failed",
                null,
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            )
        composeRule.runOnIdle { controllerRef.handlePlayerError(decoderError) }
        composeRule.waitForIdle()

        assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
        assertFalse(controllerRef.hudState.isBuffering)
        assertTrue(controllerRef.hudState.showHud)
        assertNull(controllerRef.hudState.activePicker)
        assertEquals("Transcode decoder failed", controllerRef.hudState.playbackError)
        composeRule.onNodeWithText("Transcode decoder failed").assertIsDisplayed()
        composeRule.onNodeWithText(retryLabel).assertIsDisplayed()
    }

    @Test
    fun detectsVideoCodecsGatesDolbyVisionAndFiltersSecureOrInvalidDecoders() {
        assertEquals(
            VideoCodecPreference.DeviceSupported(listOf(VideoCodec.H264, VideoCodec.HEVC)),
            detectSupportedVideoCodecs { setOf(MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H265) },
        )
        assertEquals(
            VideoCodecPreference.DeviceSupported(VideoCodec.entries),
            detectSupportedVideoCodecs {
                setOf(
                    MimeTypes.VIDEO_H264,
                    MimeTypes.VIDEO_H265,
                    MimeTypes.VIDEO_VP9,
                    MimeTypes.VIDEO_AV1,
                )
            },
        )
        assertEquals(
            VideoCodecPreference.SafeFallback,
            detectSupportedVideoCodecs { emptySet() },
        )
        assertEquals(
            VideoCodecPreference.SafeFallback,
            detectSupportedVideoCodecs { throw IllegalStateException("media service died") },
        )

        val allHdrDisplayTypes =
            intArrayOf(
                Display.HdrCapabilities.HDR_TYPE_HDR10,
                Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS,
                Display.HdrCapabilities.HDR_TYPE_HLG,
                Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION,
            )
        assertEquals(
            HdrCapabilities(
                hdr10 = true,
                hdr10Plus = true,
                hlg = true,
                dolbyVision = false,
            ),
            resolveHdrCapabilities(
                supportedTypes = allHdrDisplayTypes,
                hasDolbyVisionDecoder = { false },
            ),
        )
        assertEquals(
            HdrCapabilities(
                hdr10 = true,
                hdr10Plus = true,
                hlg = true,
                dolbyVision = true,
            ),
            resolveHdrCapabilities(
                supportedTypes = allHdrDisplayTypes,
                hasDolbyVisionDecoder = { true },
            ),
        )
        var decoderProbeCalled = false
        assertEquals(
            HdrCapabilities(
                hdr10 = true,
                hdr10Plus = false,
                hlg = false,
                dolbyVision = false,
            ),
            resolveHdrCapabilities(
                supportedTypes = intArrayOf(Display.HdrCapabilities.HDR_TYPE_HDR10),
                hasDolbyVisionDecoder = {
                    decoderProbeCalled = true
                    true
                },
            ),
        )
        assertFalse(decoderProbeCalled)

        assertFalse(
            isUsableLocalDecoder(
                codecName = "c2.vendor.broken.ac3.decoder",
                isEncoder = false,
                mimeType = MimeTypes.AUDIO_AC3,
                requiresSecurePlayback = false,
                maxAudioInputChannelCount = 1,
            ),
        )

        val collected =
            collectLocalDecoderMimeTypes(
                arrayOf(
                    buildCodecInfo(name = "c2.android.avc.decoder", mimeType = MimeTypes.VIDEO_H264),
                    buildCodecInfo(name = "c2.qti.dv.decoder.secure", mimeType = MimeTypes.VIDEO_DOLBY_VISION),
                    buildCodecInfo(name = "c2.vendor.av1.decoder", mimeType = MimeTypes.VIDEO_AV1, requiresSecure = true),
                    buildCodecInfo(name = "c2.android.vp9.encoder", mimeType = MimeTypes.VIDEO_VP9, isEncoder = true),
                    buildCodecInfo(name = "c2.android.aac.decoder", mimeType = MimeTypes.AUDIO_AAC),
                    buildCodecInfo(name = "c2.vendor.eac3.decoder.secure", mimeType = MimeTypes.AUDIO_E_AC3),
                ),
            )
        assertEquals(setOf(MimeTypes.VIDEO_H264, MimeTypes.AUDIO_AAC), collected)
    }

    @Test
    fun subtitleSwitchAfterDirectPlayFallbackPreservesForceTranscodeAndSafeAudio() {
        val events = mutableListOf<AppEvent>()
        val directPlan =
            testPlaybackPlan(
                itemId = "mov-fallback",
                mediaSourceId = "src-fallback",
                playSessionId = "session-direct",
                resumePositionMs = 120_000UL,
                durationMs = 3_600_000UL,
                subtitleTracks = listOf(testSubtitleTrack(index = 3u, language = "eng")),
            )
        val transcodePlan =
            directPlan.copy(
                playSessionId = "session-transcode",
                streamUrl = "http://127.0.0.1:1/master.m3u8",
                mode = PlaybackMode.OnlineTranscode(isHls = true),
            )

        val controller =
            PlayerController(
                context = composeRule.activity,
                initialPlan = directPlan,
                dispatch = { events.add(it) },
            )
        val detach = controller.attach()
        try {
            controller.handlePlayerError(
                PlaybackException(
                    "MediaCodecAudioRenderer error",
                    null,
                    PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
                ),
            )
            val fallbackReload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertTrue(fallbackReload.forceTranscode)
            assertTrue(fallbackReload.forceSafeAudio)

            events.clear()
            controller.applyPlan(transcodePlan)
            controller.selectSubtitleTrack(SubtitleSelection.Track(index = 3u))
            val subtitleReload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(SubtitleSelection.Track(index = 3u), subtitleReload.subtitleSelection)
            assertTrue(subtitleReload.forceTranscode)
            assertTrue(subtitleReload.forceSafeAudio)
            assertFalse(subtitleReload.forceBurnInSubtitles)
        } finally {
            detach()
        }
    }

    private fun setPlayerScreenContent(
        planProvider: () -> PlaybackPlan,
        isReloadingProvider: () -> Boolean = { false },
        reloadErrorProvider: () -> String? = { null },
        dispatch: (AppEvent) -> Unit,
    ): PlayerController {
        lateinit var controllerRef: PlayerController
        composeRule.setContent {
            ButterfinTheme {
                Box(modifier = Modifier.size(width = 800.dp, height = 360.dp)) {
                    val currentPlan = planProvider()
                    val isReloading = isReloadingProvider()
                    val reloadError = reloadErrorProvider()
                    val controller =
                        rememberPlayerController(
                            plan = currentPlan,
                            isReloading = isReloading,
                            dispatch = dispatch,
                            reloadError = reloadError,
                            isTv = false,
                        )
                    controllerRef = controller
                    PlayerScreenContent(
                        plan = currentPlan,
                        controller = controller,
                        isReloading = isReloading,
                        reloadError = reloadError,
                        isTv = false,
                    )
                }
            }
        }
        composeRule.waitForIdle()
        return controllerRef
    }

    private fun waitUntilIdleState(controller: PlayerController) {
        val deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos()
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            var idle = false
            composeRule.runOnUiThread {
                idle = controller.player.playbackState == Player.STATE_IDLE && !controller.hudState.isPlaying
            }
            if (idle) {
                composeRule.waitForIdle()
                return
            }
            Thread.sleep(5L)
        }
        composeRule.runOnUiThread {
            assertEquals(Player.STATE_IDLE, controller.player.playbackState)
            assertFalse(controller.hudState.isPlaying)
        }
    }

    private fun buildCodecInfo(
        name: String,
        mimeType: String,
        isEncoder: Boolean = false,
        requiresSecure: Boolean = false,
    ): MediaCodecInfo {
        val isVideo = MimeTypes.isVideo(mimeType)
        val format =
            if (isVideo) {
                MediaFormat.createVideoFormat(mimeType, 1920, 1080)
            } else {
                MediaFormat.createAudioFormat(mimeType, 48_000, 2)
            }
        val capBuilder =
            MediaCodecInfoBuilder.CodecCapabilitiesBuilder
                .newBuilder()
                .setMediaFormat(format)
                .setIsEncoder(isEncoder)
                .setProfileLevels(emptyArray())
        if (isVideo) {
            capBuilder.setColorFormats(intArrayOf(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible))
        }
        if (requiresSecure) {
            capBuilder.setRequiredFeatures(arrayOf(MediaCodecInfo.CodecCapabilities.FEATURE_SecurePlayback))
        }
        return MediaCodecInfoBuilder
            .newBuilder()
            .setName(name)
            .setIsEncoder(isEncoder)
            .setCapabilities(capBuilder.build())
            .build()
    }
}
