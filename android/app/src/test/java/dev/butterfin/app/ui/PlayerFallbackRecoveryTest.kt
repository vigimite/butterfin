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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.SilenceMediaSource
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.detectSupportedVideoCodecs
import dev.butterfin.app.state.resolveHdrCapabilities
import dev.butterfin.app.state.videoCodecMimeType
import dev.butterfin.app.ui.player.PLAYER_BUFFERING_INDICATOR_TEST_TAG
import dev.butterfin.app.ui.player.PLAYER_STATS_OVERLAY_TEST_TAG
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.player.PlayerPicker
import dev.butterfin.app.ui.player.PlayerScreenContent
import dev.butterfin.app.ui.player.VerticalAdjustmentFeedback
import dev.butterfin.app.ui.player.VerticalAdjustmentPill
import dev.butterfin.app.ui.player.VerticalDragZone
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
import uniffi.butterfin_core.MediaStreamInfo
import uniffi.butterfin_core.MediaVersionOption
import uniffi.butterfin_core.PlayMethod
import uniffi.butterfin_core.PlaybackEvent
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.SubtitleCodec
import uniffi.butterfin_core.SubtitleDelivery
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.SubtitleTrack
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

        val directPlayPlan = fallbackTestPlan()
        var currentPlan by mutableStateOf(directPlayPlan)
        var isReloading by mutableStateOf(false)
        val events = mutableListOf<AppEvent>()
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                Box(modifier = Modifier.size(width = 800.dp, height = 360.dp)) {
                    val controller =
                        rememberPlayerController(
                            plan = currentPlan,
                            isReloading = isReloading,
                            dispatch = { events.add(it) },
                            reloadError = null,
                            isTv = false,
                        )
                    controllerRef = controller
                    PlayerScreenContent(
                        plan = currentPlan,
                        controller = controller,
                        isReloading = isReloading,
                        reloadError = null,
                        isTv = false,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        prepareReadyPlayingMedia(controllerRef, durationMs = 600_000L, positionMs = 30_000L)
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
                playMethod = PlayMethod.TRANSCODE,
                isHls = true,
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
                    playMethod = PlayMethod.DIRECT_PLAY,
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
                    playMethod = PlayMethod.DIRECT_PLAY,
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
                    playMethod = PlayMethod.TRANSCODE,
                    isHls = true,
                )
        }
        composeRule.waitForIdle()
        assertNull(controllerRef.hudState.telemetry.directPlayFallbackReason)
        composeRule.onNodeWithText(fallbackLabel).assertDoesNotExist()
    }

    @Test
    fun fallbackReloadFailurePromotesErrorCardForTransitionCoalescedAndSameErrorFailures() {
        val retryLabel = composeRule.activity.getString(R.string.action_retry)
        val initialPlan = fallbackTestPlan()
        var currentPlan by mutableStateOf(initialPlan)
        var isReloading by mutableStateOf(false)
        var reloadError by mutableStateOf<String?>(null)
        val events = mutableListOf<AppEvent>()
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                Box(modifier = Modifier.size(width = 800.dp, height = 360.dp)) {
                    val controller =
                        rememberPlayerController(
                            plan = currentPlan,
                            isReloading = isReloading,
                            dispatch = { events.add(it) },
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
        val initialPlan = fallbackTestPlan()
        var currentPlan by mutableStateOf(initialPlan)
        val events = mutableListOf<AppEvent>()
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                Box(modifier = Modifier.size(width = 800.dp, height = 360.dp)) {
                    val controller =
                        rememberPlayerController(
                            plan = currentPlan,
                            isReloading = false,
                            dispatch = { events.add(it) },
                            reloadError = null,
                            isTv = false,
                        )
                    controllerRef = controller
                    PlayerScreenContent(
                        plan = currentPlan,
                        controller = controller,
                        isReloading = false,
                        reloadError = null,
                        isTv = false,
                    )
                }
            }
        }
        composeRule.waitForIdle()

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

        composeRule.runOnIdle {
            currentPlan =
                initialPlan.copy(
                    playSessionId = "session-transcode-terminal",
                    playMethod = PlayMethod.TRANSCODE,
                    isHls = true,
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
        assertEquals(MimeTypes.VIDEO_H264, videoCodecMimeType(VideoCodec.H264))
        assertEquals(MimeTypes.VIDEO_H265, videoCodecMimeType(VideoCodec.HEVC))
        assertEquals(MimeTypes.VIDEO_VP9, videoCodecMimeType(VideoCodec.VP9))
        assertEquals(MimeTypes.VIDEO_AV1, videoCodecMimeType(VideoCodec.AV1))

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
                codecName = "c2.qti.hevc.decoder.secure",
                isEncoder = false,
                mimeType = MimeTypes.VIDEO_H265,
                requiresSecurePlayback = false,
            ),
        )
        assertFalse(
            isUsableLocalDecoder(
                codecName = "c2.vendor.dv.decoder",
                isEncoder = false,
                mimeType = MimeTypes.VIDEO_DOLBY_VISION,
                requiresSecurePlayback = true,
            ),
        )
        assertFalse(
            isUsableLocalDecoder(
                codecName = "c2.android.avc.encoder",
                isEncoder = true,
                mimeType = MimeTypes.VIDEO_H264,
                requiresSecurePlayback = false,
            ),
        )
        assertFalse(
            isUsableLocalDecoder(
                codecName = "c2.vendor.broken.ac3.decoder",
                isEncoder = false,
                mimeType = MimeTypes.AUDIO_AC3,
                requiresSecurePlayback = false,
                maxAudioInputChannelCount = 1,
            ),
        )
        assertTrue(
            isUsableLocalDecoder(
                codecName = "c2.android.aac.decoder",
                isEncoder = false,
                mimeType = MimeTypes.AUDIO_AAC,
                requiresSecurePlayback = false,
                maxAudioInputChannelCount = 6,
            ),
        )

        val h264Decoder =
            buildVideoCodecInfo(
                name = "c2.android.avc.decoder",
                mimeType = MimeTypes.VIDEO_H264,
                isEncoder = false,
                requiresSecure = false,
            )
        val secureNameDvDecoder =
            buildVideoCodecInfo(
                name = "c2.qti.dv.decoder.secure",
                mimeType = MimeTypes.VIDEO_DOLBY_VISION,
                isEncoder = false,
                requiresSecure = false,
            )
        val secureFeatureAv1Decoder =
            buildVideoCodecInfo(
                name = "c2.vendor.av1.decoder",
                mimeType = MimeTypes.VIDEO_AV1,
                isEncoder = false,
                requiresSecure = true,
            )
        val vp9Encoder =
            buildVideoCodecInfo(
                name = "c2.android.vp9.encoder",
                mimeType = MimeTypes.VIDEO_VP9,
                isEncoder = true,
                requiresSecure = false,
            )
        val aacDecoder =
            buildAudioCodecInfo(
                name = "c2.android.aac.decoder",
                mimeType = MimeTypes.AUDIO_AAC,
                isEncoder = false,
                requiresSecure = false,
            )
        val secureEac3Decoder =
            buildAudioCodecInfo(
                name = "c2.vendor.eac3.decoder.secure",
                mimeType = MimeTypes.AUDIO_E_AC3,
                isEncoder = false,
                requiresSecure = false,
            )

        val collected =
            collectLocalDecoderMimeTypes(
                arrayOf(
                    h264Decoder,
                    secureNameDvDecoder,
                    secureFeatureAv1Decoder,
                    vp9Encoder,
                    aacDecoder,
                    secureEac3Decoder,
                ),
            )
        assertEquals(setOf(MimeTypes.VIDEO_H264, MimeTypes.AUDIO_AAC), collected)
    }

    @Test
    fun subtitleSwitchAfterDirectPlayFallbackPreservesForceTranscodeAndSafeAudio() {
        val events = mutableListOf<AppEvent>()
        val engSub =
            SubtitleTrack(
                index = 3u,
                title = "English",
                language = "eng",
                normalizedLanguage = "en",
                codec = "SUBRIP",
                codecKind = SubtitleCodec.SRT,
                mimeType = null,
                url = null,
                isDefault = false,
                isForced = false,
                isText = true,
                directPlaySupported = true,
                delivery = SubtitleDelivery.EMBEDDED,
            )
        val directPlan =
            fallbackTestPlan().copy(
                subtitleTracks = listOf(engSub),
                mediaVersions =
                    listOf(
                        MediaVersionOption(
                            id = "src-fallback",
                            name = "4K HDR",
                            resolution = null,
                            videoRange = "HDR10",
                            videoCodec = "HEVC",
                            container = "MKV",
                            bitrateBps = 12_000_000u,
                        ),
                        MediaVersionOption(
                            id = "src-alt",
                            name = "1080p SDR",
                            resolution = null,
                            videoRange = null,
                            videoCodec = "H264",
                            container = "MKV",
                            bitrateBps = 5_000_000u,
                        ),
                    ),
            )
        val transcodePlan =
            directPlan.copy(
                playSessionId = "session-transcode",
                streamUrl = "http://127.0.0.1:1/master.m3u8",
                playMethod = PlayMethod.TRANSCODE,
                isHls = true,
            )

        var activePlan by mutableStateOf(directPlan)
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                controllerRef =
                    rememberPlayerController(
                        plan = activePlan,
                        isReloading = false,
                        dispatch = { events.add(it) },
                        isTv = false,
                    )
            }
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            controllerRef.handlePlayerError(
                PlaybackException(
                    "MediaCodecAudioRenderer error",
                    null,
                    PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
                ),
            )
        }
        composeRule.waitForIdle()
        val fallbackReload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
        assertTrue(fallbackReload.forceTranscode)
        assertTrue(fallbackReload.forceSafeAudio)

        events.clear()
        composeRule.runOnIdle {
            activePlan = transcodePlan
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            controllerRef.selectSubtitleTrack(SubtitleSelection.Track(index = 3u))
        }
        composeRule.waitForIdle()
        val subtitleReload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
        assertEquals(SubtitleSelection.Track(index = 3u), subtitleReload.subtitleSelection)
        assertTrue(subtitleReload.forceTranscode)
        assertTrue(subtitleReload.forceSafeAudio)
        assertFalse(subtitleReload.forceBurnInSubtitles)

        events.clear()
        composeRule.runOnIdle {
            controllerRef.selectMediaVersion(directPlan.mediaVersions[1])
        }
        composeRule.waitForIdle()
        val versionReload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
        assertEquals("src-alt", versionReload.mediaSourceId)
        assertFalse(versionReload.forceTranscode)
        assertFalse(versionReload.forceSafeAudio)
    }

    @Test
    fun verticalAdjustmentPillKeepsStableWidthAcrossOneTwoAndThreeDigitPercentages() {
        var fraction by mutableStateOf(0.05f)
        val pillTag = "vertical-adjustment-pill"

        composeRule.setContent {
            ButterfinTheme {
                VerticalAdjustmentPill(
                    feedback =
                        VerticalAdjustmentFeedback(
                            zone = VerticalDragZone.Volume,
                            fraction = fraction,
                        ),
                    modifier = Modifier.testTag(pillTag),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("5%").assertIsDisplayed()
        val singleDigitWidth = composeRule.onNodeWithTag(pillTag).getUnclippedBoundsInRoot().width

        composeRule.runOnIdle {
            fraction = 0.50f
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("50%").assertIsDisplayed()
        val twoDigitWidth = composeRule.onNodeWithTag(pillTag).getUnclippedBoundsInRoot().width

        composeRule.runOnIdle {
            fraction = 1.0f
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("100%").assertIsDisplayed()
        val threeDigitWidth = composeRule.onNodeWithTag(pillTag).getUnclippedBoundsInRoot().width

        assertEquals(singleDigitWidth, twoDigitWidth)
        assertEquals(twoDigitWidth, threeDigitWidth)
    }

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

    private fun buildVideoCodecInfo(
        name: String,
        mimeType: String,
        isEncoder: Boolean,
        requiresSecure: Boolean,
    ): MediaCodecInfo {
        val capBuilder =
            MediaCodecInfoBuilder.CodecCapabilitiesBuilder
                .newBuilder()
                .setMediaFormat(MediaFormat.createVideoFormat(mimeType, 1920, 1080))
                .setIsEncoder(isEncoder)
                .setProfileLevels(emptyArray())
                .setColorFormats(intArrayOf(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible))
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

    private fun buildAudioCodecInfo(
        name: String,
        mimeType: String,
        isEncoder: Boolean,
        requiresSecure: Boolean,
    ): MediaCodecInfo {
        val capBuilder =
            MediaCodecInfoBuilder.CodecCapabilitiesBuilder
                .newBuilder()
                .setMediaFormat(MediaFormat.createAudioFormat(mimeType, 48_000, 2))
                .setIsEncoder(isEncoder)
                .setProfileLevels(emptyArray())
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

private fun fallbackTestPlan(): PlaybackPlan =
    PlaybackPlan(
        itemId = "mov-fallback",
        mediaSourceId = "src-fallback",
        playSessionId = "session-direct",
        title = "Fallback Test",
        subtitle = null,
        streamUrl = "http://127.0.0.1:1/video.mkv",
        authHeader = "MediaBrowser Token=\"test\"",
        playMethod = PlayMethod.DIRECT_PLAY,
        isHls = false,
        resumePositionMs = 120_000uL,
        durationMs = 3_600_000uL,
        audioTracks = emptyList(),
        subtitleTracks = emptyList(),
        previousEpisode = null,
        nextEpisode = null,
        selectedAudioIndex = null,
        selectedSubtitle = SubtitleSelection.Off,
        maxBitrateBps = null,
        bitrateOptions = emptyList(),
        mediaVersions = emptyList(),
        mediaInfo =
            MediaStreamInfo(
                container = "MKV",
                sourceBitrateBps = 12_000_000u,
                videoCodec = "HEVC",
                videoWidth = 3840u,
                videoHeight = 2160u,
                videoFps = 24f,
                videoRange = "HDR10",
                audioCodec = "EAC3",
                audioChannels = 6u,
                audioLanguage = "ENG",
            ),
        trickplay = null,
        chapters = emptyList(),
        segments = emptyList(),
    )
