package dev.butterfin.app.ui

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.BaseRenderer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.text.TextRenderer
import androidx.media3.extractor.text.CueEncoder
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.ui.player.MSG_SET_AUDIO_OFFSET
import dev.butterfin.app.ui.player.MSG_SET_SUBTITLE_OFFSET
import dev.butterfin.app.ui.player.OffsetForwardingRenderer
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.player.SyncAdjusterKind
import dev.butterfin.app.ui.player.SyncOffsetTextRenderer
import dev.butterfin.app.ui.player.computeOffsetRenderPositionUs
import dev.butterfin.app.ui.player.isAdjustableSubtitleSelection
import dev.butterfin.app.ui.shared.AUDIO_OFFSET_MAX_MS
import dev.butterfin.app.ui.shared.AUDIO_OFFSET_MIN_MS
import dev.butterfin.app.ui.shared.SUBTITLE_OFFSET_MAX_MS
import dev.butterfin.app.ui.shared.SUBTITLE_OFFSET_MIN_MS
import dev.butterfin.app.ui.shared.formatSyncSecondsMagnitude
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.butterfin_core.AdjacentEpisode
import uniffi.butterfin_core.MediaStreamInfo
import uniffi.butterfin_core.PlayMethod
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.SubtitleCodec
import uniffi.butterfin_core.SubtitleDelivery
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.SubtitleTrack

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayerSyncOffsetTest {
    @Test
    fun computeOffsetRenderPositionUsMatchesAudioAndSubtitleSignConventionsAndClamps() {
        val baseUs = 10_000_000L

        assertEquals(baseUs, computeOffsetRenderPositionUs(baseUs, 0, 0, isTextRenderer = false))
        assertEquals(baseUs, computeOffsetRenderPositionUs(baseUs, 0, 0, isTextRenderer = true))

        assertEquals(10_200_000L, computeOffsetRenderPositionUs(baseUs, 200, 0, isTextRenderer = false))
        assertEquals(10_200_000L, computeOffsetRenderPositionUs(baseUs, 200, 0, isTextRenderer = true))

        assertEquals(9_800_000L, computeOffsetRenderPositionUs(baseUs, -200, 0, isTextRenderer = false))
        assertEquals(9_800_000L, computeOffsetRenderPositionUs(baseUs, -200, 0, isTextRenderer = true))

        assertEquals(baseUs, computeOffsetRenderPositionUs(baseUs, 0, 200, isTextRenderer = false))
        assertEquals(9_800_000L, computeOffsetRenderPositionUs(baseUs, 0, 200, isTextRenderer = true))

        assertEquals(baseUs, computeOffsetRenderPositionUs(baseUs, 0, -200, isTextRenderer = false))
        assertEquals(10_200_000L, computeOffsetRenderPositionUs(baseUs, 0, -200, isTextRenderer = true))

        assertEquals(10_150_000L, computeOffsetRenderPositionUs(baseUs, 150, 500, isTextRenderer = false))
        assertEquals(9_650_000L, computeOffsetRenderPositionUs(baseUs, 150, 500, isTextRenderer = true))

        assertEquals(0L, computeOffsetRenderPositionUs(50_000L, -200, 0, isTextRenderer = false))
        assertEquals(0L, computeOffsetRenderPositionUs(100_000L, 0, 30_000, isTextRenderer = true))

        assertEquals("1.0", formatSyncSecondsMagnitude(1_000))
        assertEquals("1.2", formatSyncSecondsMagnitude(1_200))
        assertEquals("1.05", formatSyncSecondsMagnitude(1_050))
        assertEquals("1.025", formatSyncSecondsMagnitude(1_025))
        assertEquals("30.0", formatSyncSecondsMagnitude(30_000))
    }

    @Test
    fun offsetForwardingRendererWrapsVideoOnlyAndInstallsSyncOffsetTextRendererFirst() {
        val videoDelegate = RecordingRenderer(C.TRACK_TYPE_VIDEO)
        val videoWrapper = OffsetForwardingRenderer(videoDelegate)

        videoWrapper.handleMessage(MSG_SET_AUDIO_OFFSET, 200)
        videoWrapper.handleMessage(999, "passthrough")

        videoWrapper.render(10_000_000L, 1_000L)
        videoWrapper.getDurationToProgressUs(10_000_000L, 1_000L)

        assertEquals(listOf(10_200_000L), videoDelegate.renderedPositionsUs)
        assertEquals(listOf(10_200_000L), videoDelegate.progressPositionsUs)
        assertEquals(listOf(999 to "passthrough"), videoDelegate.forwardedMessages)

        videoWrapper.handleMessage(MSG_SET_AUDIO_OFFSET, -300)
        videoWrapper.render(200_000L, 2_000L)

        assertEquals(0L, videoDelegate.renderedPositionsUs.last())

        val textRenderer =
            SyncOffsetTextRenderer(
                output =
                    object : TextOutput {
                        override fun onCues(cueGroup: CueGroup) = Unit
                    },
                outputLooper = null,
            )
        val cuesFormat = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES).build()
        val cea608Format = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_CEA608).build()
        val videoFormat = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).build()
        assertEquals(
            C.FORMAT_HANDLED,
            RendererCapabilities.getFormatSupport(textRenderer.supportsFormat(cuesFormat)),
        )
        assertEquals(
            C.FORMAT_UNSUPPORTED_SUBTYPE,
            RendererCapabilities.getFormatSupport(textRenderer.supportsFormat(cea608Format)),
        )
        assertEquals(
            C.FORMAT_UNSUPPORTED_TYPE,
            RendererCapabilities.getFormatSupport(textRenderer.supportsFormat(videoFormat)),
        )

        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller =
            PlayerController(
                context = context,
                initialPlan = syncTestPlan(itemId = "ep-1", sessionId = "s-1"),
                dispatch = {},
            )
        val detach = controller.attach()
        try {
            var videoCount = 0
            var audioCount = 0
            val textRenderers = mutableListOf<Any>()
            for (index in 0 until controller.player.rendererCount) {
                val renderer = controller.player.getRenderer(index)
                when (renderer.trackType) {
                    C.TRACK_TYPE_VIDEO -> {
                        videoCount += 1
                        assertTrue(renderer is OffsetForwardingRenderer)
                    }

                    C.TRACK_TYPE_TEXT -> {
                        assertFalse(renderer is OffsetForwardingRenderer)
                        textRenderers.add(renderer)
                    }

                    C.TRACK_TYPE_AUDIO -> {
                        audioCount += 1
                        assertFalse(renderer is OffsetForwardingRenderer)
                        assertFalse(renderer is SyncOffsetTextRenderer)
                    }
                }
            }
            assertTrue(videoCount > 0)
            assertTrue(audioCount > 0)
            assertTrue(textRenderers.size >= 2)
            assertTrue(textRenderers[0] is SyncOffsetTextRenderer)
            assertTrue(textRenderers[1] is TextRenderer)
        } finally {
            detach()
        }
    }

    @Test
    fun syncOffsetTextRendererSupportsForwardAndBackwardLiveShiftsWhilePausedAndDoesNotStallEnd() {
        val encoder = CueEncoder()
        val emitted = mutableListOf<List<String>>()
        val renderer =
            SyncOffsetTextRenderer(
                output =
                    object : TextOutput {
                        override fun onCues(cueGroup: CueGroup) {
                            emitted.add(cueGroup.cues.map { it.text?.toString().orEmpty() })
                        }
                    },
                outputLooper = null,
            )
        val format =
            Format
                .Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build()
        val stream =
            FakeCueSampleStream(
                format = format,
                packets =
                    listOf(
                        EncodedCuePacket(
                            timeUs = 2_000_000L,
                            bytes = encoder.encode(listOf(Cue.Builder().setText("Earlier line").build()), 2_000_000L),
                        ),
                        EncodedCuePacket(
                            timeUs = 5_000_000L,
                            bytes = encoder.encode(listOf(Cue.Builder().setText("Open ended").build()), C.TIME_UNSET),
                        ),
                        EncodedCuePacket(
                            timeUs = 8_000_000L,
                            bytes = encoder.encode(listOf(Cue.Builder().setText("Current line").build()), 3_000_000L),
                        ),
                        EncodedCuePacket(
                            timeUs = 13_000_000L,
                            bytes = encoder.encode(listOf(Cue.Builder().setText("Future line").build()), 2_000_000L),
                        ),
                        EncodedCuePacket(
                            timeUs = 22_000_000L,
                            bytes = encoder.encode(listOf(Cue.Builder().setText("Far future line").build()), 2_000_000L),
                        ),
                    ),
            )

        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT)
        renderer.enable(
            RendererConfiguration.DEFAULT,
            arrayOf(format),
            stream,
            0L,
            false,
            true,
            0L,
            0L,
            MediaSource.MediaPeriodId("period-1"),
        )
        renderer.start()
        renderer.setCurrentStreamFinal()

        renderer.render(3_000_000L, 0L)
        assertEquals(listOf("Earlier line"), emitted.last())

        renderer.render(6_000_000L, 0L)
        assertEquals(listOf("Open ended"), emitted.last())

        renderer.render(9_000_000L, 0L)
        assertEquals(listOf("Current line"), emitted.last())

        renderer.handleMessage(MSG_SET_SUBTITLE_OFFSET, 6_000)
        assertEquals(listOf("Earlier line"), emitted.last())

        renderer.handleMessage(MSG_SET_SUBTITLE_OFFSET, 3_000)
        assertEquals(listOf("Open ended"), emitted.last())

        renderer.handleMessage(MSG_SET_SUBTITLE_OFFSET, 4_500)
        assertEquals(emptyList<String>(), emitted.last())

        renderer.handleMessage(MSG_SET_SUBTITLE_OFFSET, -5_000)
        assertEquals(listOf("Future line"), emitted.last())

        renderer.handleMessage(MSG_SET_SUBTITLE_OFFSET, -14_000)
        assertEquals(listOf("Far future line"), emitted.last())

        renderer.handleMessage(MSG_SET_SUBTITLE_OFFSET, -5_000)
        renderer.handleMessage(MSG_SET_AUDIO_OFFSET, -3_500)
        assertEquals(listOf("Current line"), emitted.last())

        renderer.handleMessage(MSG_SET_AUDIO_OFFSET, 0)
        renderer.handleMessage(MSG_SET_SUBTITLE_OFFSET, 0)
        assertEquals(listOf("Current line"), emitted.last())

        renderer.handleMessage(MSG_SET_SUBTITLE_OFFSET, 30_000)
        assertEquals(emptyList<String>(), emitted.last())

        renderer.render(10_000_000L, 0L)
        assertFalse(renderer.isEnded())

        renderer.render(24_000_000L, 0L)
        assertTrue(renderer.isEnded())
    }

    @Test
    fun isAdjustableSubtitleSelectionDisablesBurnedInAndResetsOffsetOnBurnInFallback() {
        val externalDirectPlayPlan =
            syncTestPlan(
                itemId = "ep-burn",
                sessionId = "s-direct",
                selectedSubtitle = SubtitleSelection.Track(3u),
            )
        assertFalse(isAdjustableSubtitleSelection(externalDirectPlayPlan, SubtitleSelection.Off))
        assertTrue(isAdjustableSubtitleSelection(externalDirectPlayPlan, SubtitleSelection.Track(3u)))

        val unsupportedDirectPlayPlan =
            externalDirectPlayPlan.copy(
                subtitleTracks =
                    externalDirectPlayPlan.subtitleTracks.map { track ->
                        if (track.index == 3u) track.copy(directPlaySupported = false) else track
                    },
            )
        assertFalse(isAdjustableSubtitleSelection(unsupportedDirectPlayPlan, SubtitleSelection.Track(3u)))

        val hlsTranscodePlan =
            externalDirectPlayPlan.copy(
                playMethod = PlayMethod.TRANSCODE,
                subtitleTracks =
                    externalDirectPlayPlan.subtitleTracks.map { track ->
                        if (track.index == 3u) {
                            track.copy(delivery = SubtitleDelivery.HLS, directPlaySupported = false)
                        } else {
                            track
                        }
                    },
            )
        assertTrue(isAdjustableSubtitleSelection(hlsTranscodePlan, SubtitleSelection.Track(3u)))

        val burnedInTranscodePlan =
            externalDirectPlayPlan.copy(
                playSessionId = "s-burn",
                playMethod = PlayMethod.TRANSCODE,
                subtitleTracks =
                    externalDirectPlayPlan.subtitleTracks.map { track ->
                        if (track.index == 3u) {
                            track.copy(delivery = SubtitleDelivery.BURNED_IN, directPlaySupported = false)
                        } else {
                            track
                        }
                    },
            )
        assertFalse(isAdjustableSubtitleSelection(burnedInTranscodePlan, SubtitleSelection.Track(3u)))

        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller =
            PlayerController(
                context = context,
                initialPlan = externalDirectPlayPlan,
                dispatch = {},
            )
        val detach = controller.attach()
        try {
            controller.openSyncAdjuster(SyncAdjusterKind.Subtitle)
            assertEquals(SyncAdjusterKind.Subtitle, controller.hudState.activeSyncAdjuster)
            controller.stepSyncOffset(4)
            assertEquals(400, controller.hudState.subtitleOffsetMs)

            controller.applyPlan(burnedInTranscodePlan)
            assertEquals(0, controller.hudState.subtitleOffsetMs)
            assertNull(controller.hudState.activeSyncAdjuster)

            controller.openSyncAdjuster(SyncAdjusterKind.Subtitle)
            assertNull(controller.hudState.activeSyncAdjuster)
        } finally {
            detach()
        }
    }

    @Test
    fun playerControllerSyncOffsetLifecyclePreservesAndResetsAcrossReloadsTracksAndEpisodes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val events = mutableListOf<AppEvent>()
        val plan =
            syncTestPlan(
                itemId = "ep-1",
                sessionId = "s-1",
                selectedSubtitle = SubtitleSelection.Track(3u),
            )
        val controller =
            PlayerController(
                context = context,
                initialPlan = plan,
                dispatch = { events.add(it) },
                defaultAudioOffsetMs = -75,
            )
        val detach = controller.attach()
        try {
            assertEquals(-75, controller.hudState.audioOffsetMs)
            assertEquals(0, controller.hudState.subtitleOffsetMs)
            assertEquals(-75, controller.defaultAudioOffsetMs)
            assertNull(controller.hudState.activeSyncAdjuster)

            controller.openSyncAdjuster(SyncAdjusterKind.Audio)
            assertEquals(SyncAdjusterKind.Audio, controller.hudState.activeSyncAdjuster)
            assertFalse(controller.hudState.showHud)

            controller.stepSyncOffset(10)
            assertEquals(175, controller.hudState.audioOffsetMs)

            controller.stepSyncOffset(500)
            assertEquals(AUDIO_OFFSET_MAX_MS, controller.hudState.audioOffsetMs)
            controller.stepSyncOffset(-1_000)
            assertEquals(AUDIO_OFFSET_MIN_MS, controller.hudState.audioOffsetMs)
            controller.resetSyncOffset()
            assertEquals(0, controller.hudState.audioOffsetMs)
            controller.stepSyncOffset(6)
            assertEquals(150, controller.hudState.audioOffsetMs)

            controller.openSyncAdjuster(SyncAdjusterKind.Subtitle)
            assertEquals(SyncAdjusterKind.Subtitle, controller.hudState.activeSyncAdjuster)
            controller.stepSyncOffset(4)
            assertEquals(400, controller.hudState.subtitleOffsetMs)
            controller.stepSyncOffset(500)
            assertEquals(SUBTITLE_OFFSET_MAX_MS, controller.hudState.subtitleOffsetMs)
            controller.stepSyncOffset(-1_000)
            assertEquals(SUBTITLE_OFFSET_MIN_MS, controller.hudState.subtitleOffsetMs)
            controller.resetSyncOffset()
            assertEquals(0, controller.hudState.subtitleOffsetMs)
            controller.stepSyncOffset(3)
            assertEquals(300, controller.hudState.subtitleOffsetMs)

            controller.applyPlan(
                syncTestPlan(
                    itemId = "ep-1",
                    sessionId = "s-2",
                    selectedSubtitle = SubtitleSelection.Track(3u),
                ),
            )
            assertEquals(150, controller.hudState.audioOffsetMs)
            assertEquals(300, controller.hudState.subtitleOffsetMs)
            assertNull(controller.hudState.activeSyncAdjuster)

            controller.applyPlan(
                syncTestPlan(
                    itemId = "ep-1",
                    sessionId = "s-3",
                    selectedSubtitle = SubtitleSelection.Track(4u),
                ),
            )
            assertEquals(150, controller.hudState.audioOffsetMs)
            assertEquals(0, controller.hudState.subtitleOffsetMs)

            controller.openSyncAdjuster(SyncAdjusterKind.Subtitle)
            controller.stepSyncOffset(-2)
            assertEquals(-200, controller.hudState.subtitleOffsetMs)
            controller.selectSubtitleTrack(SubtitleSelection.Off)
            assertEquals(SubtitleSelection.Off, controller.hudState.selectedSubtitle)
            assertEquals(0, controller.hudState.subtitleOffsetMs)

            controller.openSyncAdjuster(SyncAdjusterKind.Subtitle)
            assertNull(controller.hudState.activeSyncAdjuster)

            controller.applyPlan(
                syncTestPlan(
                    itemId = "ep-2",
                    sessionId = "s-4",
                    selectedSubtitle = SubtitleSelection.Track(3u),
                ),
            )
            assertEquals(-75, controller.hudState.audioOffsetMs)
            assertEquals(0, controller.hudState.subtitleOffsetMs)

            controller.openSyncAdjuster(SyncAdjusterKind.Audio)
            controller.stepSyncOffset(8)
            assertEquals(125, controller.hudState.audioOffsetMs)
            controller.saveDefaultAudioOffset()
            assertEquals(125, controller.defaultAudioOffsetMs)
            assertTrue(events.contains(AppEvent.SetAudioOffsetMs(125)))

            controller.applyPlan(
                syncTestPlan(
                    itemId = "ep-3",
                    sessionId = "s-5",
                    selectedSubtitle = SubtitleSelection.Off,
                ),
            )
            assertEquals(125, controller.hudState.audioOffsetMs)
            assertEquals(0, controller.hudState.subtitleOffsetMs)
        } finally {
            detach()
        }
    }

    private class EncodedCuePacket(
        val timeUs: Long,
        val bytes: ByteArray,
    )

    private class FakeCueSampleStream(
        private val format: Format,
        private val packets: List<EncodedCuePacket>,
    ) : SampleStream {
        private var formatRead = false
        private var index = 0

        override fun isReady(): Boolean = true

        override fun maybeThrowError() = Unit

        override fun readData(
            formatHolder: FormatHolder,
            buffer: DecoderInputBuffer,
            readFlags: Int,
        ): Int {
            if (!formatRead || (readFlags and SampleStream.FLAG_REQUIRE_FORMAT) != 0) {
                formatRead = true
                formatHolder.format = format
                return C.RESULT_FORMAT_READ
            }
            if (index >= packets.size) {
                buffer.setFlags(C.BUFFER_FLAG_END_OF_STREAM)
                return C.RESULT_BUFFER_READ
            }
            val packet = packets[index]
            index += 1
            buffer.timeUs = packet.timeUs
            buffer.ensureSpaceForWrite(packet.bytes.size)
            buffer.data?.put(packet.bytes)
            return C.RESULT_BUFFER_READ
        }

        override fun skipData(positionUs: Long): Int = 0
    }

    private class RecordingRenderer(
        trackType: Int,
    ) : BaseRenderer(trackType) {
        val renderedPositionsUs = mutableListOf<Long>()
        val progressPositionsUs = mutableListOf<Long>()
        val forwardedMessages = mutableListOf<Pair<Int, Any?>>()

        override fun getName(): String = "RecordingRenderer-$trackType"

        override fun supportsFormat(format: Format): Int = RendererCapabilities.create(C.FORMAT_HANDLED)

        override fun render(
            positionUs: Long,
            elapsedRealtimeUs: Long,
        ) {
            renderedPositionsUs.add(positionUs)
        }

        override fun getDurationToProgressUs(
            positionUs: Long,
            elapsedRealtimeUs: Long,
        ): Long {
            progressPositionsUs.add(positionUs)
            return super.getDurationToProgressUs(positionUs, elapsedRealtimeUs)
        }

        override fun handleMessage(
            messageType: Int,
            message: Any?,
        ) {
            forwardedMessages.add(messageType to message)
        }

        override fun isReady(): Boolean = true

        override fun isEnded(): Boolean = false
    }

    private fun syncTestPlan(
        itemId: String,
        sessionId: String,
        selectedSubtitle: SubtitleSelection = SubtitleSelection.Off,
    ): PlaybackPlan =
        PlaybackPlan(
            itemId = itemId,
            mediaSourceId = "src-$itemId",
            playSessionId = sessionId,
            title = "Episode $itemId",
            subtitle = null,
            streamUrl = "http://127.0.0.1:1/$itemId.mkv",
            authHeader = "MediaBrowser Token=\"test\"",
            playMethod = PlayMethod.DIRECT_PLAY,
            isHls = false,
            resumePositionMs = 0UL,
            durationMs = 2_700_000UL,
            audioTracks = emptyList(),
            subtitleTracks =
                listOf(
                    SubtitleTrack(
                        index = 3u,
                        title = "English",
                        language = "ENG",
                        normalizedLanguage = "en",
                        codec = "SRT",
                        codecKind = SubtitleCodec.SRT,
                        isDefault = true,
                        isForced = false,
                        isText = true,
                        delivery = SubtitleDelivery.EXTERNAL,
                        url = "http://127.0.0.1:1/$itemId-en.srt",
                        mimeType = "application/x-subrip",
                        directPlaySupported = true,
                    ),
                    SubtitleTrack(
                        index = 4u,
                        title = "German",
                        language = "GER",
                        normalizedLanguage = "de",
                        codec = "SRT",
                        codecKind = SubtitleCodec.SRT,
                        isDefault = false,
                        isForced = false,
                        isText = true,
                        delivery = SubtitleDelivery.EXTERNAL,
                        url = "http://127.0.0.1:1/$itemId-de.srt",
                        mimeType = "application/x-subrip",
                        directPlaySupported = true,
                    ),
                ),
            previousEpisode = null,
            nextEpisode =
                AdjacentEpisode(
                    id = "ep-next",
                    title = "Next Episode",
                    seasonNumber = 1u,
                    episodeNumber = 2u,
                    imageUrl = null,
                ),
            selectedAudioIndex = null,
            selectedSubtitle = selectedSubtitle,
            maxBitrateBps = null,
            bitrateOptions = emptyList(),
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
            chapters = emptyList(),
            segments = emptyList(),
            mediaVersions = emptyList(),
        )
}
