package dev.butterfin.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Typeface
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import androidx.annotation.OptIn
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.audioTracksGroup
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.testAudioTrack
import dev.butterfin.app.testPlaybackPlan
import dev.butterfin.app.testSubtitleTrack
import dev.butterfin.app.textTracksGroup
import dev.butterfin.app.tracksOf
import dev.butterfin.app.ui.player.PlaybackLoadTag
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.player.SubtitlePlaybackMode
import dev.butterfin.app.ui.player.SubtitleReconcileAction
import dev.butterfin.app.ui.player.audioCodecMatches
import dev.butterfin.app.ui.player.classifySubtitlePlaybackMode
import dev.butterfin.app.ui.player.computeBitmapCueRect
import dev.butterfin.app.ui.player.computeFittedFrameBounds
import dev.butterfin.app.ui.player.cueTextToAnnotatedString
import dev.butterfin.app.ui.player.isExternalSubtitleFormatId
import dev.butterfin.app.ui.player.isTopAnchoredCue
import dev.butterfin.app.ui.player.matchesExternalSubtitleFormatId
import dev.butterfin.app.ui.player.reconcileSubtitleSelection
import dev.butterfin.app.ui.player.subtitleCodecMatches
import dev.butterfin.app.videoTracksGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import uniffi.butterfin_core.AudioCodec
import uniffi.butterfin_core.DownloadQuality
import uniffi.butterfin_core.PlaybackMode
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.SubtitleCodec
import uniffi.butterfin_core.SubtitleDelivery
import uniffi.butterfin_core.SubtitleSelection
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration
import android.graphics.Color as AndroidColor

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayerSubtitlesTest {
    @Test
    fun cueTextToAnnotatedStringConvertsPlainTextAndSpannedStyles() {
        val empty = cueTextToAnnotatedString("")
        assertEquals("", empty.text)
        assertTrue(empty.spanStyles.isEmpty())

        val plain = cueTextToAnnotatedString("Simple subtitle line")
        assertEquals("Simple subtitle line", plain.text)
        assertTrue(plain.spanStyles.isEmpty())

        val spanned =
            SpannableString("Bold Italic Both Under Strike Color").apply {
                setSpan(StyleSpan(Typeface.BOLD), 0, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(StyleSpan(Typeface.ITALIC), 5, 11, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(StyleSpan(Typeface.BOLD_ITALIC), 12, 16, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(UnderlineSpan(), 17, 22, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(StrikethroughSpan(), 23, 29, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(AndroidColor.YELLOW), 30, 35, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }

        val annotated = cueTextToAnnotatedString(spanned)
        assertEquals(spanned.toString(), annotated.text)
        assertTrue(annotated.spanStyles.any { it.start == 0 && it.end == 4 && it.item.fontWeight == FontWeight.Bold })
        assertTrue(annotated.spanStyles.any { it.start == 5 && it.end == 11 && it.item.fontStyle == FontStyle.Italic })
        assertTrue(
            annotated.spanStyles.any {
                it.start == 12 &&
                    it.end == 16 &&
                    it.item.fontWeight == FontWeight.Bold &&
                    it.item.fontStyle == FontStyle.Italic
            },
        )
        assertTrue(
            annotated.spanStyles.any {
                it.start == 17 && it.end == 22 && it.item.textDecoration == TextDecoration.Underline
            },
        )
        assertTrue(
            annotated.spanStyles.any {
                it.start == 23 && it.end == 29 && it.item.textDecoration == TextDecoration.LineThrough
            },
        )
        assertTrue(
            annotated.spanStyles.any {
                it.start == 30 && it.end == 35 && it.item.color == Color(AndroidColor.YELLOW)
            },
        )
    }

    @Test
    fun codecMatchersMapNonTrivialSubtitleAndAudioCodecs() {
        val mp4VttFormat = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_MP4VTT).build()
        val transcodedPgs =
            Format
                .Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCodecs(MimeTypes.APPLICATION_PGS)
                .build()
        val transcodedVobsub =
            Format
                .Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCodecs(MimeTypes.APPLICATION_VOBSUB)
                .build()
        val transcodedAss =
            Format
                .Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCodecs(MimeTypes.TEXT_SSA)
                .build()
        val transcodedBlank =
            Format
                .Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCodecs("   ")
                .build()

        assertEquals(true, subtitleCodecMatches(mp4VttFormat, SubtitleCodec.VTT))
        assertEquals(true, subtitleCodecMatches(transcodedPgs, SubtitleCodec.PGS))
        assertEquals(true, subtitleCodecMatches(transcodedVobsub, SubtitleCodec.VOB_SUB))
        assertEquals(true, subtitleCodecMatches(transcodedAss, SubtitleCodec.ASS))
        assertEquals(false, subtitleCodecMatches(transcodedPgs, SubtitleCodec.ASS))
        assertNull(subtitleCodecMatches(transcodedBlank, SubtitleCodec.PGS))
        assertNull(subtitleCodecMatches(Format.Builder().build(), SubtitleCodec.SRT))

        val eac3JocFormat = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3_JOC).build()
        val dtsHdFormat = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_DTS_HD).build()
        val missingMimeFormat = Format.Builder().build()

        assertEquals(true, audioCodecMatches(eac3JocFormat, AudioCodec.EAC3))
        assertEquals(false, audioCodecMatches(eac3JocFormat, AudioCodec.AC3))
        assertEquals(true, audioCodecMatches(dtsHdFormat, AudioCodec.DTS))
        assertNull(audioCodecMatches(missingMimeFormat, AudioCodec.AAC))
    }

    @Test
    fun cuePlacementDistinguishesTopAnchoredTextAndPositionsBitmapsWithinVideoFrame() {
        assertTrue(
            isTopAnchoredCue(
                Cue
                    .Builder()
                    .setText("Top")
                    .setLine(0.12f, Cue.LINE_TYPE_FRACTION)
                    .build(),
            ),
        )
        assertTrue(
            isTopAnchoredCue(
                Cue
                    .Builder()
                    .setText("Line 0")
                    .setLine(0f, Cue.LINE_TYPE_NUMBER)
                    .build(),
            ),
        )
        assertFalse(
            isTopAnchoredCue(
                Cue
                    .Builder()
                    .setText("Bottom")
                    .setLine(-1f, Cue.LINE_TYPE_NUMBER)
                    .build(),
            ),
        )

        val letterboxed = computeFittedFrameBounds(1920f, 1080f, 2.4f)
        assertEquals(0f, letterboxed.left, 0.01f)
        assertEquals(140f, letterboxed.top, 0.01f)
        assertEquals(1920f, letterboxed.width, 0.01f)
        assertEquals(800f, letterboxed.height, 0.01f)

        val pillarboxed = computeFittedFrameBounds(1920f, 1080f, 4f / 3f)
        assertEquals(240f, pillarboxed.left, 0.01f)
        assertEquals(0f, pillarboxed.top, 0.01f)
        assertEquals(1440f, pillarboxed.width, 0.01f)
        assertEquals(1080f, pillarboxed.height, 0.01f)

        val bitmap = Bitmap.createBitmap(400, 100, Bitmap.Config.ARGB_8888)
        val pgsCue =
            Cue
                .Builder()
                .setBitmap(bitmap)
                .setPosition(0.25f)
                .setPositionAnchor(Cue.ANCHOR_TYPE_START)
                .setLine(0.80f, Cue.LINE_TYPE_FRACTION)
                .setLineAnchor(Cue.ANCHOR_TYPE_START)
                .setSize(0.50f)
                .setBitmapHeight(0.10f)
                .build()
        val rect = computeBitmapCueRect(pgsCue, letterboxed)
        assertEquals(480f, rect.left, 0.01f)
        assertEquals(780f, rect.top, 0.01f)
        assertEquals(960f, rect.width, 0.01f)
        assertEquals(80f, rect.height, 0.01f)

        val autoHeightCue =
            Cue
                .Builder()
                .setBitmap(bitmap)
                .setPosition(0.50f)
                .setPositionAnchor(Cue.ANCHOR_TYPE_MIDDLE)
                .setLine(0.50f, Cue.LINE_TYPE_FRACTION)
                .setLineAnchor(Cue.ANCHOR_TYPE_MIDDLE)
                .setSize(0.50f)
                .build()
        val autoHeightRect = computeBitmapCueRect(autoHeightCue, letterboxed)
        assertEquals(960f, autoHeightRect.width, 0.01f)
        assertEquals(240f, autoHeightRect.height, 0.01f)
        assertEquals(480f, autoHeightRect.left, 0.01f)
        assertEquals(420f, autoHeightRect.top, 0.01f)

        val tallBitmap = Bitmap.createBitmap(100, 400, Bitmap.Config.ARGB_8888)
        val tallRect =
            computeBitmapCueRect(
                Cue
                    .Builder()
                    .setBitmap(tallBitmap)
                    .setSize(0.50f)
                    .build(),
                letterboxed,
            )
        assertEquals(200f, tallRect.width, 0.01f)
        assertEquals(800f, tallRect.height, 0.01f)

        val clampedHighCue =
            Cue
                .Builder()
                .setBitmap(bitmap)
                .setPosition(0.99f)
                .setPositionAnchor(Cue.ANCHOR_TYPE_START)
                .setLine(0.99f, Cue.LINE_TYPE_FRACTION)
                .setLineAnchor(Cue.ANCHOR_TYPE_START)
                .setSize(0.25f)
                .setBitmapHeight(0.10f)
                .build()
        val clampedHighRect = computeBitmapCueRect(clampedHighCue, letterboxed)
        assertEquals(1440f, clampedHighRect.left, 0.01f)
        assertEquals(860f, clampedHighRect.top, 0.01f)
    }

    @Test
    fun playerControllerClearsCuesOnSubtitleDisableAndPlanChangeWithoutMutatingHudOnCueUpdate() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val events = mutableListOf<AppEvent>()
        val tracks =
            listOf(
                testSubtitleTrack(index = 2u, codec = "PGSSUB", codecKind = SubtitleCodec.PGS, isText = false),
                testSubtitleTrack(
                    index = 3u,
                    codec = "DVBSUB",
                    codecKind = null,
                    isText = false,
                    directPlaySupported = false,
                ),
            )
        val initialPlan =
            testPlaybackPlan(
                playSessionId = "session-1",
                subtitleTracks = tracks,
                selectedSubtitle = SubtitleSelection.Track(2u),
            )
        val controller =
            PlayerController(
                context = context,
                initialPlan = initialPlan,
                dispatch = { events.add(it) },
            )
        val detach = controller.attach()
        try {
            val hudBefore = controller.hudState
            val genBefore = controller.hudGeneration
            val sampleCue = Cue.Builder().setText("Active line").build()
            controller.subtitleCues.cues = listOf(sampleCue)
            assertEquals(listOf(sampleCue), controller.subtitleCues.cues)
            assertEquals(hudBefore, controller.hudState)
            assertEquals(genBefore, controller.hudGeneration)

            controller.selectSubtitleTrack(SubtitleSelection.Off)
            assertTrue(controller.subtitleCues.cues.isEmpty())
            assertEquals(SubtitleSelection.Off, controller.hudState.selectedSubtitle)
            assertTrue(C.TRACK_TYPE_TEXT in controller.player.trackSelectionParameters.disabledTrackTypes)
            assertEquals(
                listOf(SubtitleSelection.Off),
                events.filterIsInstance<AppEvent.ReportPlayback>().map { it.subtitleSelection },
            )

            controller.selectSubtitleTrack(SubtitleSelection.Track(3u))
            val reload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(SubtitleSelection.Track(3u), reload.subtitleSelection)
            assertTrue(reload.forceBurnInSubtitles)

            controller.subtitleCues.cues = listOf(sampleCue)
            controller.applyPlan(initialPlan.copy(playSessionId = "session-2"))
            assertTrue(controller.subtitleCues.cues.isEmpty())
        } finally {
            detach()
        }
    }

    @Test
    fun transcodeExternalSubripAppliesTrackSelectionOverrideAndHandlesBurnedInWithoutReloadingExternalOff() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val events = mutableListOf<AppEvent>()
        val transcodePlan =
            transcodeSubtitleTestPlan(
                sessionId = "transcode-1",
                selectedSubtitle = SubtitleSelection.Track(3u),
            )
        val controller =
            PlayerController(
                context = context,
                initialPlan = transcodePlan,
                dispatch = { events.add(it) },
            )
        val detach = controller.attach()
        try {
            val video = videoTracksGroup(mimeType = MimeTypes.VIDEO_H264)
            val sub3 = textTracksGroup("jf-sub-3", MimeTypes.APPLICATION_SUBRIP, language = "en", groupId = "sub-3")
            val sub4 = textTracksGroup("jf-sub-4", MimeTypes.APPLICATION_SUBRIP, language = "de", groupId = "sub-4")
            val videoOnlyTracks = tracksOf(video)
            val fullTracks = tracksOf(video, sub3, sub4)

            controller.onTracksAvailable(videoOnlyTracks)
            assertTrue(
                controller.player.trackSelectionParameters.overrides
                    .isEmpty(),
            )

            controller.onTracksAvailable(fullTracks)
            val params = controller.player.trackSelectionParameters
            assertFalse(C.TRACK_TYPE_TEXT in params.disabledTrackTypes)
            val appliedOverride = params.overrides[sub3.mediaTrackGroup]
            assertEquals(listOf(0), appliedOverride?.trackIndices)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())

            controller.selectSubtitleTrack(SubtitleSelection.Off)
            assertEquals(SubtitleSelection.Off, controller.hudState.selectedSubtitle)
            assertTrue(C.TRACK_TYPE_TEXT in controller.player.trackSelectionParameters.disabledTrackTypes)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertEquals(
                listOf(SubtitleSelection.Off),
                events.filterIsInstance<AppEvent.ReportPlayback>().map { it.subtitleSelection },
            )

            controller.selectSubtitleTrack(SubtitleSelection.Track(5u))
            val burnInReload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(SubtitleSelection.Track(5u), burnInReload.subtitleSelection)
            assertEquals(SubtitleSelection.Off, burnInReload.previousSubtitleSelection)
            assertEquals(1u, burnInReload.previousAudioStreamIndex)
            assertFalse(burnInReload.forceBurnInSubtitles)

            events.clear()
            controller.applyPlan(
                transcodeSubtitleTestPlan(
                    sessionId = "transcode-2",
                    selectedSubtitle = SubtitleSelection.Track(5u),
                ),
            )
            assertTrue(C.TRACK_TYPE_TEXT in controller.player.trackSelectionParameters.disabledTrackTypes)
            controller.onTracksAvailable(fullTracks)
            assertTrue(C.TRACK_TYPE_TEXT in controller.player.trackSelectionParameters.disabledTrackTypes)
            assertTrue(
                controller.player.trackSelectionParameters.overrides
                    .isEmpty(),
            )

            controller.selectSubtitleTrack(SubtitleSelection.Off)
            val disableBurnInReload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(SubtitleSelection.Off, disableBurnInReload.subtitleSelection)
            assertEquals(SubtitleSelection.Track(5u), disableBurnInReload.previousSubtitleSelection)
            assertFalse(disableBurnInReload.forceBurnInSubtitles)
        } finally {
            detach()
        }
    }

    @Test
    fun transcodeWaitsPastEarlyCea608TextGroupAndRespectsEarlyOff() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val video = videoTracksGroup(mimeType = MimeTypes.VIDEO_H264)
        val cea608 = textTracksGroup("cc1", MimeTypes.APPLICATION_CEA608, groupId = "cc-0")
        val sub3 = textTracksGroup("jf-sub-3", MimeTypes.APPLICATION_SUBRIP, language = "en", groupId = "sub-3")
        val videoOnlyTracks = tracksOf(video)
        val cea608Tracks = tracksOf(video, cea608)
        val fullTracks = tracksOf(video, cea608, sub3)

        val ceaEvents = mutableListOf<AppEvent>()
        val ceaController =
            PlayerController(
                context = context,
                initialPlan =
                    transcodeSubtitleTestPlan(
                        sessionId = "transcode-cea608",
                        selectedSubtitle = SubtitleSelection.Track(3u),
                    ),
                dispatch = { ceaEvents.add(it) },
            )
        val detachCea = ceaController.attach()
        try {
            ceaController.onTracksAvailable(cea608Tracks)
            assertTrue(
                ceaController.player.trackSelectionParameters.overrides
                    .isEmpty(),
            )
            assertTrue(ceaEvents.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertEquals(SubtitleSelection.Track(3u), ceaController.hudState.selectedSubtitle)

            ceaController.onTracksAvailable(fullTracks)
            val params = ceaController.player.trackSelectionParameters
            assertFalse(C.TRACK_TYPE_TEXT in params.disabledTrackTypes)
            assertEquals(listOf(0), params.overrides[sub3.mediaTrackGroup]?.trackIndices)
            assertNull(params.overrides[cea608.mediaTrackGroup])
            assertTrue(ceaEvents.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
        } finally {
            detachCea()
        }

        val earlyOffEvents = mutableListOf<AppEvent>()
        val earlyOffController =
            PlayerController(
                context = context,
                initialPlan =
                    transcodeSubtitleTestPlan(
                        sessionId = "transcode-early-off",
                        selectedSubtitle = SubtitleSelection.Track(3u),
                    ),
                dispatch = { earlyOffEvents.add(it) },
            )
        val detachEarlyOff = earlyOffController.attach()
        try {
            earlyOffController.onTracksAvailable(videoOnlyTracks)
            earlyOffController.selectSubtitleTrack(SubtitleSelection.Off)
            assertEquals(SubtitleSelection.Off, earlyOffController.hudState.selectedSubtitle)
            assertTrue(C.TRACK_TYPE_TEXT in earlyOffController.player.trackSelectionParameters.disabledTrackTypes)

            earlyOffController.onTracksAvailable(fullTracks)
            assertEquals(SubtitleSelection.Off, earlyOffController.hudState.selectedSubtitle)
            assertTrue(C.TRACK_TYPE_TEXT in earlyOffController.player.trackSelectionParameters.disabledTrackTypes)
            assertTrue(
                earlyOffController.player.trackSelectionParameters.overrides
                    .isEmpty(),
            )
            assertTrue(earlyOffEvents.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
        } finally {
            detachEarlyOff()
        }
    }

    @Test
    fun classifySubtitlePlaybackModeCoversFullPlaybackModeDeliveryAndCapabilityMatrix() {
        val embeddedSupported = testSubtitleTrack(index = 1u)
        val embeddedUnsupported = embeddedSupported.copy(index = 2u, directPlaySupported = false)
        val externalSupported =
            testSubtitleTrack(
                index = 3u,
                delivery = SubtitleDelivery.EXTERNAL,
                mimeType = MimeTypes.APPLICATION_SUBRIP,
                url = "http://127.0.0.1:1/sub.srt",
            )
        val externalUnsupported = externalSupported.copy(index = 4u, directPlaySupported = false)
        val externalMissingUrl = externalSupported.copy(index = 5u, url = null)
        val externalBlankUrl = externalSupported.copy(index = 6u, url = "   ")
        val externalMissingMime = externalSupported.copy(index = 7u, mimeType = null)
        val hlsSupported =
            testSubtitleTrack(
                index = 8u,
                codec = "VTT",
                codecKind = SubtitleCodec.VTT,
                delivery = SubtitleDelivery.HLS,
            )
        val hlsUnsupportedDirect = hlsSupported.copy(index = 9u, directPlaySupported = false)
        val burnedInSupportedDirect =
            testSubtitleTrack(
                index = 10u,
                codec = "PGSSUB",
                codecKind = SubtitleCodec.PGS,
                isText = false,
                delivery = SubtitleDelivery.BURNED_IN,
            )
        val burnedInUnsupportedDirect = burnedInSupportedDirect.copy(index = 11u, directPlaySupported = false)
        val direct = PlaybackMode.OnlineDirectPlay
        val transcode = PlaybackMode.OnlineTranscode(isHls = true)
        val offlineOrig = PlaybackMode.OfflineOriginal(downloadId = "dl-orig")
        val offlineHls = PlaybackMode.OfflineTranscoded(downloadId = "dl-hls", quality = DownloadQuality.HIGH1080P)

        val cases =
            listOf(
                Triple(direct, embeddedSupported, SubtitlePlaybackMode.ClientSide),
                Triple(direct, embeddedUnsupported, SubtitlePlaybackMode.Unsupported),
                Triple(direct, externalSupported, SubtitlePlaybackMode.ClientSide),
                Triple(direct, externalUnsupported, SubtitlePlaybackMode.Unsupported),
                Triple(direct, externalMissingUrl, SubtitlePlaybackMode.Unsupported),
                Triple(direct, externalBlankUrl, SubtitlePlaybackMode.Unsupported),
                Triple(direct, externalMissingMime, SubtitlePlaybackMode.Unsupported),
                Triple(direct, hlsSupported, SubtitlePlaybackMode.ClientSide),
                Triple(direct, hlsUnsupportedDirect, SubtitlePlaybackMode.Unsupported),
                Triple(direct, burnedInSupportedDirect, SubtitlePlaybackMode.Unsupported),
                Triple(direct, burnedInUnsupportedDirect, SubtitlePlaybackMode.Unsupported),
                Triple(transcode, embeddedSupported, SubtitlePlaybackMode.Unsupported),
                Triple(transcode, embeddedUnsupported, SubtitlePlaybackMode.Unsupported),
                Triple(transcode, externalSupported, SubtitlePlaybackMode.ClientSide),
                Triple(transcode, externalUnsupported, SubtitlePlaybackMode.Unsupported),
                Triple(transcode, externalMissingUrl, SubtitlePlaybackMode.Unsupported),
                Triple(transcode, externalMissingMime, SubtitlePlaybackMode.Unsupported),
                Triple(transcode, hlsSupported, SubtitlePlaybackMode.ClientSide),
                Triple(transcode, hlsUnsupportedDirect, SubtitlePlaybackMode.ClientSide),
                Triple(transcode, burnedInSupportedDirect, SubtitlePlaybackMode.ServerBurnIn),
                Triple(transcode, burnedInUnsupportedDirect, SubtitlePlaybackMode.ServerBurnIn),
                Triple(offlineOrig, embeddedSupported, SubtitlePlaybackMode.ClientSide),
                Triple(offlineOrig, embeddedUnsupported, SubtitlePlaybackMode.Unsupported),
                Triple(offlineOrig, externalSupported, SubtitlePlaybackMode.ClientSide),
                Triple(offlineOrig, hlsSupported, SubtitlePlaybackMode.Unsupported),
                Triple(offlineOrig, burnedInSupportedDirect, SubtitlePlaybackMode.Unsupported),
                Triple(offlineHls, embeddedSupported, SubtitlePlaybackMode.Unsupported),
                Triple(offlineHls, externalSupported, SubtitlePlaybackMode.ClientSide),
                Triple(offlineHls, hlsSupported, SubtitlePlaybackMode.Unsupported),
                Triple(offlineHls, burnedInSupportedDirect, SubtitlePlaybackMode.ServerBurnIn),
            )
        for ((mode, track, expected) in cases) {
            assertEquals(expected, classifySubtitlePlaybackMode(mode, track))
        }
    }

    @Test
    fun reconcileSubtitleSelectionCoversAllBranchesAndMediaSourceScopedBurnInAttempts() {
        val externalTrack =
            testSubtitleTrack(
                index = 3u,
                delivery = SubtitleDelivery.EXTERNAL,
                mimeType = MimeTypes.APPLICATION_SUBRIP,
                url = "http://127.0.0.1:1/sub3.srt",
            )
        val embeddedTrack = testSubtitleTrack(index = 4u)
        val burnedInTrack =
            testSubtitleTrack(
                index = 5u,
                codec = "PGSSUB",
                codecKind = SubtitleCodec.PGS,
                isText = false,
                delivery = SubtitleDelivery.BURNED_IN,
            )
        val unsupportedTrack =
            testSubtitleTrack(
                index = 6u,
                codec = "DVBSUB",
                codecKind = null,
                isText = false,
                directPlaySupported = false,
            )
        val planTracks = listOf(externalTrack, embeddedTrack, burnedInTrack, unsupportedTrack)

        val video = videoTracksGroup(mimeType = MimeTypes.VIDEO_H264)
        val externalSubUnselected =
            textTracksGroup("jf-sub-3", MimeTypes.APPLICATION_SUBRIP, language = "en", groupId = "sub-3")
        val videoOnlyTracks = tracksOf(video)
        val externalUnselectedTracks = tracksOf(video, externalSubUnselected)
        val externalSelectedTracks =
            tracksOf(
                video,
                textTracksGroup(
                    "jf-sub-3",
                    MimeTypes.APPLICATION_SUBRIP,
                    language = "en",
                    selected = true,
                    groupId = "sub-3",
                ),
            )
        val externalUnsupportedTracks =
            tracksOf(
                video,
                textTracksGroup(
                    "jf-sub-3",
                    MimeTypes.APPLICATION_SUBRIP,
                    language = "en",
                    support = C.FORMAT_UNSUPPORTED_SUBTYPE,
                    groupId = "sub-3",
                ),
            )

        fun reconcile(
            desired: SubtitleSelection,
            mode: PlaybackMode = PlaybackMode.OnlineDirectPlay,
            tracks: Tracks = videoOnlyTracks,
            disabled: Boolean = false,
            ready: Boolean = true,
            burnInAttempted: Boolean = false,
        ) = reconcileSubtitleSelection(desired, mode, planTracks, tracks, disabled, ready, burnInAttempted)

        val transcode = PlaybackMode.OnlineTranscode(isHls = true)
        val offlineOrig = PlaybackMode.OfflineOriginal(downloadId = "dl-orig")
        val offlineHls = PlaybackMode.OfflineTranscoded(downloadId = "dl-hls", quality = DownloadQuality.HIGH1080P)

        assertEquals(SubtitleReconcileAction.AlreadyBound, reconcile(SubtitleSelection.Off, disabled = true))
        assertEquals(SubtitleReconcileAction.DisableTextTracks, reconcile(SubtitleSelection.Off, disabled = false))
        assertEquals(SubtitleReconcileAction.ClearToOff, reconcile(SubtitleSelection.Track(99u)))
        assertEquals(
            SubtitleReconcileAction.AlreadyBound,
            reconcile(SubtitleSelection.Track(5u), mode = transcode, disabled = true, ready = false),
        )
        assertEquals(
            SubtitleReconcileAction.DisableTextTracks,
            reconcile(SubtitleSelection.Track(5u), mode = transcode, disabled = false, ready = false),
        )
        assertEquals(
            SubtitleReconcileAction.ReloadForBurnIn(SubtitleSelection.Track(6u)),
            reconcile(SubtitleSelection.Track(6u), disabled = true, ready = false),
        )
        assertEquals(
            SubtitleReconcileAction.ClearToOff,
            reconcile(SubtitleSelection.Track(6u), disabled = true, ready = false, burnInAttempted = true),
        )
        assertEquals(SubtitleReconcileAction.WaitForTracks, reconcile(SubtitleSelection.Track(3u), tracks = Tracks.EMPTY))
        assertEquals(SubtitleReconcileAction.WaitForTracks, reconcile(SubtitleSelection.Track(3u), ready = false))
        assertEquals(
            SubtitleReconcileAction.ReloadForBurnIn(SubtitleSelection.Track(3u)),
            reconcile(SubtitleSelection.Track(3u)),
        )
        assertEquals(
            SubtitleReconcileAction.ClearToOff,
            reconcile(SubtitleSelection.Track(3u), burnInAttempted = true),
        )
        assertEquals(
            SubtitleReconcileAction.ReloadForBurnIn(SubtitleSelection.Track(3u)),
            reconcile(SubtitleSelection.Track(3u), tracks = externalUnsupportedTracks, ready = false),
        )
        val boundUnselected =
            reconcile(SubtitleSelection.Track(3u), tracks = externalUnselectedTracks, ready = false)
                as SubtitleReconcileAction.BindTextTrack
        assertEquals(externalSubUnselected.mediaTrackGroup, boundUnselected.candidate.group.mediaTrackGroup)
        assertEquals(
            SubtitleReconcileAction.AlreadyBound,
            reconcile(SubtitleSelection.Track(3u), tracks = externalSelectedTracks),
        )
        assertTrue(
            reconcile(SubtitleSelection.Track(3u), tracks = externalSelectedTracks, disabled = true)
                is SubtitleReconcileAction.BindTextTrack,
        )
        assertEquals(SubtitleReconcileAction.WaitForTracks, reconcile(SubtitleSelection.Track(4u), ready = false))
        assertEquals(
            SubtitleReconcileAction.ReloadForBurnIn(SubtitleSelection.Track(4u)),
            reconcile(SubtitleSelection.Track(4u)),
        )
        assertEquals(
            SubtitleReconcileAction.ClearToOff,
            reconcile(SubtitleSelection.Track(6u), mode = offlineOrig, disabled = true),
        )
        assertEquals(SubtitleReconcileAction.ClearToOff, reconcile(SubtitleSelection.Track(3u), mode = offlineHls))
        assertEquals(SubtitleReconcileAction.DisableTextTracks, reconcile(SubtitleSelection.Track(5u), mode = offlineHls))

        val context = ApplicationProvider.getApplicationContext<Context>()
        val events = mutableListOf<AppEvent>()
        val source4kPlan =
            testPlaybackPlan(
                mediaSourceId = "src-4k",
                playSessionId = "session-4k",
                subtitleTracks =
                    listOf(
                        testSubtitleTrack(index = 2u, codec = "PGSSUB", codecKind = SubtitleCodec.PGS, isText = false),
                        testSubtitleTrack(
                            index = 3u,
                            codec = "DVBSUB",
                            codecKind = null,
                            isText = false,
                            directPlaySupported = false,
                        ),
                    ),
                selectedSubtitle = SubtitleSelection.Track(3u),
            )
        val controller =
            PlayerController(
                context = context,
                initialPlan = source4kPlan,
                dispatch = { events.add(it) },
            )
        val detach = controller.attach()
        try {
            controller.onTracksAvailable(videoOnlyTracks)
            val firstBurnIn = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertTrue(firstBurnIn.forceBurnInSubtitles)
            assertEquals("src-4k", firstBurnIn.mediaSourceId)

            events.clear()
            controller.retryPlayback()
            val retrySameSource = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertTrue(retrySameSource.forceBurnInSubtitles)

            events.clear()
            controller.applyPlan(source4kPlan.copy(playSessionId = "session-4k-repeat"))
            controller.onTracksAvailable(videoOnlyTracks)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertEquals(SubtitleSelection.Off, controller.hudState.selectedSubtitle)

            events.clear()
            val source1080pPlan =
                source4kPlan.copy(
                    mediaSourceId = "src-1080p",
                    playSessionId = "session-1080p",
                    streamUrl = "http://127.0.0.1:1/video-1080p.mkv",
                    selectedSubtitle = SubtitleSelection.Track(3u),
                )
            controller.applyPlan(source1080pPlan)
            controller.retryPlayback()
            val retryNewSource = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertFalse(retryNewSource.forceBurnInSubtitles)
            assertEquals("src-1080p", retryNewSource.mediaSourceId)

            events.clear()
            controller.onTracksAvailable(videoOnlyTracks)
            val burnInOnNewSource = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertTrue(burnInOnNewSource.forceBurnInSubtitles)
            assertEquals("src-1080p", burnInOnNewSource.mediaSourceId)
        } finally {
            detach()
        }
    }

    @Test
    fun playNextTagsMediaItemDetachesBeforeTrackParamMutationDropsStaleTracksAndBindsEpisode2() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val events = mutableListOf<AppEvent>()
        val ep1SubTrack =
            testSubtitleTrack(
                index = 2u,
                delivery = SubtitleDelivery.EXTERNAL,
                mimeType = MimeTypes.APPLICATION_SUBRIP,
                url = "http://127.0.0.1:1/ep1-en.srt",
            )
        val ep2SubTrack =
            testSubtitleTrack(
                index = 3u,
                delivery = SubtitleDelivery.EXTERNAL,
                mimeType = MimeTypes.APPLICATION_SUBRIP,
                url = "http://127.0.0.1:1/ep2-en.srt",
            )
        val ep1Plan =
            testPlaybackPlan(
                itemId = "ep-1",
                mediaSourceId = "src-ep-1",
                playSessionId = "session-ep-1",
                streamUrl = "http://127.0.0.1:1/ep1.mkv",
                subtitleTracks = listOf(ep1SubTrack),
                selectedSubtitle = SubtitleSelection.Off,
            )
        val ep2Plan =
            testPlaybackPlan(
                itemId = "ep-2",
                mediaSourceId = "src-ep-2",
                playSessionId = "session-ep-2",
                streamUrl = "http://127.0.0.1:1/ep2.mkv",
                subtitleTracks = listOf(ep2SubTrack),
                selectedSubtitle = SubtitleSelection.Track(3u),
            )

        val controller =
            PlayerController(
                context = context,
                initialPlan = ep1Plan,
                dispatch = { events.add(it) },
            )
        val detach = controller.attach()
        val transitionLog = mutableListOf<String>()
        val observer =
            object : Player.Listener {
                override fun onMediaItemTransition(
                    mediaItem: MediaItem?,
                    reason: Int,
                ) {
                    transitionLog.add("media:${mediaItem?.mediaId}")
                }

                override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
                    val currentId = controller.player.currentMediaItem?.mediaId
                    val textDisabled = C.TRACK_TYPE_TEXT in parameters.disabledTrackTypes
                    transitionLog.add("params:$currentId:textDisabled=$textDisabled")
                }
            }
        controller.player.addListener(observer)
        try {
            val ep1Tag =
                requireNotNull(
                    controller.player.currentMediaItem
                        ?.localConfiguration
                        ?.tag as? PlaybackLoadTag,
                )
            assertEquals("session-ep-1", ep1Tag.playSessionId)
            assertTrue(controller.isCurrentMediaItemActive())

            val video = videoTracksGroup(mimeType = MimeTypes.VIDEO_H264)
            val staleEp1Tracks =
                tracksOf(
                    video,
                    textTracksGroup(
                        "jf-sub-3",
                        MimeTypes.APPLICATION_SUBRIP,
                        language = "en",
                        support = C.FORMAT_UNSUPPORTED_SUBTYPE,
                        groupId = "ep1-sub-3",
                    ),
                )
            val ep2Sub3 =
                textTracksGroup("jf-sub-3", MimeTypes.APPLICATION_SUBRIP, language = "en", groupId = "ep2-sub-3")
            val ep2Tracks = tracksOf(video, ep2Sub3)

            transitionLog.clear()
            controller.applyPlan(ep2Plan)

            val ep2Tag =
                requireNotNull(
                    controller.player.currentMediaItem
                        ?.localConfiguration
                        ?.tag as? PlaybackLoadTag,
                )
            assertEquals("session-ep-2", ep2Tag.playSessionId)
            assertNotEquals(ep1Tag, ep2Tag)
            assertTrue(ep2Tag.sequence > ep1Tag.sequence)
            assertTrue(controller.isCurrentMediaItemActive())

            val mediaIdx = transitionLog.indexOf("media:ep-2")
            val paramsIdx = transitionLog.indexOf("params:ep-2:textDisabled=false")
            assertTrue("expected media item transition before track params mutation: $transitionLog", mediaIdx >= 0)
            assertTrue("expected track params update on ep-2: $transitionLog", paramsIdx > mediaIdx)

            controller.player.setMediaItem(
                MediaItem
                    .Builder()
                    .setMediaId("ep-1")
                    .setUri("http://127.0.0.1:1/ep1.mkv")
                    .setTag(ep1Tag)
                    .build(),
            )
            assertFalse(controller.isCurrentMediaItemActive())
            controller.onTracksAvailable(staleEp1Tracks, isMediaReady = true)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertEquals(SubtitleSelection.Track(3u), controller.hudState.selectedSubtitle)
            assertTrue(
                controller.player.trackSelectionParameters.overrides
                    .isEmpty(),
            )

            controller.applyPlan(ep2Plan.copy(playSessionId = "session-ep-2-active"))
            assertTrue(controller.isCurrentMediaItemActive())
            controller.onTracksAvailable(ep2Tracks)
            val boundParams = controller.player.trackSelectionParameters
            assertFalse(C.TRACK_TYPE_TEXT in boundParams.disabledTrackTypes)
            assertEquals(listOf(0), boundParams.overrides[ep2Sub3.mediaTrackGroup]?.trackIndices)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
        } finally {
            controller.player.removeListener(observer)
            detach()
        }
    }

    @Test
    fun directPlayLateExternalSubtitleWaitsAfterAudioInitAndBindsOnArrival() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val englishAudio =
            testAudioTrack(
                index = 1u,
                title = "English AC3 5.1",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
                channelLayout = "5.1",
                isDefault = true,
            )
        val externalSub =
            testSubtitleTrack(
                index = 3u,
                delivery = SubtitleDelivery.EXTERNAL,
                mimeType = MimeTypes.APPLICATION_SUBRIP,
                url = "http://127.0.0.1:1/sub3.srt",
            )
        val directExternalPlan =
            testPlaybackPlan(
                playSessionId = "direct-late-ext",
                audioTracks = listOf(englishAudio),
                selectedAudioIndex = 1u,
                subtitleTracks = listOf(externalSub),
                selectedSubtitle = SubtitleSelection.Track(3u),
            )
        val video = videoTracksGroup(mimeType = MimeTypes.VIDEO_H264)
        val audioFormat =
            Format
                .Builder()
                .setId("2")
                .setSampleMimeType(MimeTypes.AUDIO_AC3)
                .setLanguage("eng")
                .setChannelCount(6)
                .build()
        val audioUnselected = audioTracksGroup("audio-0", audioFormat)
        val sub3 = textTracksGroup("jf-sub-3", MimeTypes.APPLICATION_SUBRIP, language = "en", groupId = "sub-3")
        val videoAudioOnlyTracks = tracksOf(video, audioUnselected)
        val tracksWithExternalSub =
            tracksOf(video, audioTracksGroup("audio-0", audioFormat, selected = booleanArrayOf(true)), sub3)

        val events = mutableListOf<AppEvent>()
        val controller =
            PlayerController(
                context = context,
                initialPlan = directExternalPlan,
                dispatch = { events.add(it) },
            )
        val detach = controller.attach()
        try {
            controller.onTracksAvailable(videoAudioOnlyTracks, isMediaReady = false)
            val audioOnlyParams = controller.player.trackSelectionParameters
            assertEquals(listOf(0), audioOnlyParams.overrides[audioUnselected.mediaTrackGroup]?.trackIndices)
            assertNull(audioOnlyParams.overrides[sub3.mediaTrackGroup])
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertEquals(SubtitleSelection.Track(3u), controller.hudState.selectedSubtitle)

            controller.onTracksAvailable(tracksWithExternalSub, isMediaReady = false)
            val boundParams = controller.player.trackSelectionParameters
            assertFalse(C.TRACK_TYPE_TEXT in boundParams.disabledTrackTypes)
            assertEquals(listOf(0), boundParams.overrides[sub3.mediaTrackGroup]?.trackIndices)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
        } finally {
            detach()
        }
    }

    @Test
    fun earlySubtitleSelectionWaitsWithoutBurnInAndTranscodeHlsTogglesWithoutReload() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val earlyEvents = mutableListOf<AppEvent>()
        val embeddedSub = testSubtitleTrack(index = 2u)
        val earlyController =
            PlayerController(
                context = context,
                initialPlan =
                    testPlaybackPlan(
                        playSessionId = "early-toggle",
                        subtitleTracks = listOf(embeddedSub),
                        selectedSubtitle = SubtitleSelection.Off,
                    ),
                dispatch = { earlyEvents.add(it) },
            )
        val detachEarly = earlyController.attach()
        try {
            assertTrue(C.TRACK_TYPE_TEXT in earlyController.player.trackSelectionParameters.disabledTrackTypes)

            earlyController.selectSubtitleTrack(SubtitleSelection.Track(2u))
            assertEquals(SubtitleSelection.Track(2u), earlyController.hudState.selectedSubtitle)
            assertTrue(C.TRACK_TYPE_TEXT in earlyController.player.trackSelectionParameters.disabledTrackTypes)
            assertTrue(earlyEvents.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertTrue(earlyEvents.filterIsInstance<AppEvent.ReportPlayback>().isEmpty())

            val embeddedSubGroup =
                textTracksGroup("2", MimeTypes.APPLICATION_SUBRIP, language = "eng", groupId = "sub-embedded-2")
            earlyController.onTracksAvailable(tracksOf(embeddedSubGroup))
            val earlyBoundParams = earlyController.player.trackSelectionParameters
            assertFalse(C.TRACK_TYPE_TEXT in earlyBoundParams.disabledTrackTypes)
            assertEquals(listOf(0), earlyBoundParams.overrides[embeddedSubGroup.mediaTrackGroup]?.trackIndices)
            assertTrue(earlyEvents.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertTrue(earlyEvents.filterIsInstance<AppEvent.ReportPlayback>().isEmpty())
        } finally {
            detachEarly()
        }

        val hlsEvents = mutableListOf<AppEvent>()
        val hlsEnTrack =
            testSubtitleTrack(
                index = 4u,
                codec = "VTT",
                codecKind = SubtitleCodec.VTT,
                directPlaySupported = false,
                delivery = SubtitleDelivery.HLS,
            )
        val hlsDeTrack =
            testSubtitleTrack(
                index = 5u,
                codec = "VTT",
                codecKind = SubtitleCodec.VTT,
                directPlaySupported = false,
                delivery = SubtitleDelivery.HLS,
                title = "German",
                language = "GER",
                normalizedLanguage = "de",
            )
        val hlsPlan =
            transcodeSubtitleTestPlan(
                sessionId = "transcode-hls",
                selectedSubtitle = SubtitleSelection.Track(4u),
            ).copy(subtitleTracks = listOf(hlsEnTrack, hlsDeTrack))
        val hlsEn = textTracksGroup("vtt-en", MimeTypes.TEXT_VTT, language = "en", groupId = "hls-en")
        val hlsDe = textTracksGroup("vtt-de", MimeTypes.TEXT_VTT, language = "de", groupId = "hls-de")
        val hlsTracks = tracksOf(hlsEn, hlsDe)

        val hlsController =
            PlayerController(
                context = context,
                initialPlan = hlsPlan,
                dispatch = { hlsEvents.add(it) },
            )
        val detachHls = hlsController.attach()
        try {
            hlsController.onTracksAvailable(hlsTracks)
            val initialHlsParams = hlsController.player.trackSelectionParameters
            assertFalse(C.TRACK_TYPE_TEXT in initialHlsParams.disabledTrackTypes)
            assertEquals(listOf(0), initialHlsParams.overrides[hlsEn.mediaTrackGroup]?.trackIndices)
            assertTrue(hlsEvents.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())

            hlsController.selectSubtitleTrack(SubtitleSelection.Off)
            assertEquals(SubtitleSelection.Off, hlsController.hudState.selectedSubtitle)
            assertTrue(C.TRACK_TYPE_TEXT in hlsController.player.trackSelectionParameters.disabledTrackTypes)
            assertTrue(hlsEvents.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertEquals(
                listOf(SubtitleSelection.Off),
                hlsEvents.filterIsInstance<AppEvent.ReportPlayback>().map { it.subtitleSelection },
            )

            hlsController.selectSubtitleTrackWithTracks(
                selection = SubtitleSelection.Track(5u),
                tracks = hlsTracks,
                isMediaReady = true,
            )
            val deParams = hlsController.player.trackSelectionParameters
            assertEquals(SubtitleSelection.Track(5u), hlsController.hudState.selectedSubtitle)
            assertFalse(C.TRACK_TYPE_TEXT in deParams.disabledTrackTypes)
            assertEquals(listOf(0), deParams.overrides[hlsDe.mediaTrackGroup]?.trackIndices)
            assertNull(deParams.overrides[hlsEn.mediaTrackGroup])
            assertTrue(hlsEvents.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())

            hlsController.selectSubtitleTrackWithTracks(
                selection = SubtitleSelection.Track(4u),
                tracks = hlsTracks,
                isMediaReady = true,
            )
            val enParams = hlsController.player.trackSelectionParameters
            assertEquals(SubtitleSelection.Track(4u), hlsController.hudState.selectedSubtitle)
            assertEquals(listOf(0), enParams.overrides[hlsEn.mediaTrackGroup]?.trackIndices)
            assertNull(enParams.overrides[hlsDe.mediaTrackGroup])
            assertTrue(hlsEvents.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
        } finally {
            detachHls()
        }
    }

    @Test
    fun sameLoadTracksThenReadyDoesNotWipeSelectedSubtitleAndReloadingIgnoresTracks() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val events = mutableListOf<AppEvent>()
        val plan =
            transcodeSubtitleTestPlan(
                sessionId = "same-frame-burnin",
                selectedSubtitle = SubtitleSelection.Track(3u),
            )
        val video = videoTracksGroup(mimeType = MimeTypes.VIDEO_H264)
        val unsupportedSub3Tracks =
            tracksOf(
                video,
                textTracksGroup(
                    "jf-sub-3",
                    MimeTypes.APPLICATION_SUBRIP,
                    language = "en",
                    support = C.FORMAT_UNSUPPORTED_SUBTYPE,
                    groupId = "sub-3",
                ),
            )

        val controller =
            PlayerController(
                context = context,
                initialPlan = plan,
                dispatch = { events.add(it) },
            )
        val detach = controller.attach()
        try {
            controller.onTracksAvailable(unsupportedSub3Tracks, isMediaReady = false)
            controller.onTracksAvailable(unsupportedSub3Tracks, isMediaReady = true)
            val reloads = events.filterIsInstance<AppEvent.ReloadPlayback>()
            assertEquals(1, reloads.size)
            assertEquals(SubtitleSelection.Track(3u), reloads.single().subtitleSelection)
            assertTrue(reloads.single().forceBurnInSubtitles)
            assertEquals(SubtitleSelection.Track(3u), controller.hudState.selectedSubtitle)

            events.clear()
            controller.applyPlan(plan.copy(playSessionId = "same-frame-burnin-reloading"))
            controller.setReloading(true)
            controller.onTracksAvailable(unsupportedSub3Tracks, isMediaReady = true)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertEquals(SubtitleSelection.Track(3u), controller.hudState.selectedSubtitle)
        } finally {
            detach()
        }

        val dualEvents = mutableListOf<AppEvent>()
        val dtsAudio =
            testAudioTrack(
                index = 1u,
                title = "English DTS",
                codec = "DTS",
                codecKind = AudioCodec.DTS,
                channels = 6u,
                channelLayout = "5.1",
                isDefault = true,
            )
        val dualPlan =
            testPlaybackPlan(
                playSessionId = "same-frame-audio-and-sub",
                audioTracks = listOf(dtsAudio),
                selectedAudioIndex = 1u,
                subtitleTracks =
                    listOf(
                        testSubtitleTrack(index = 2u, codec = "PGSSUB", codecKind = SubtitleCodec.PGS, isText = false),
                        testSubtitleTrack(
                            index = 3u,
                            codec = "DVBSUB",
                            codecKind = null,
                            isText = false,
                            directPlaySupported = false,
                        ),
                    ),
                selectedSubtitle = SubtitleSelection.Track(3u),
            )
        val dualUnsupportedTracks =
            tracksOf(
                video,
                audioTracksGroup(
                    "audio-dts",
                    Format
                        .Builder()
                        .setId("1")
                        .setSampleMimeType(MimeTypes.AUDIO_DTS)
                        .setLanguage("eng")
                        .setChannelCount(6)
                        .build(),
                    support = intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE),
                ),
            )
        val dualController =
            PlayerController(
                context = context,
                initialPlan = dualPlan,
                dispatch = { dualEvents.add(it) },
            )
        val detachDual = dualController.attach()
        try {
            dualController.onTracksAvailable(dualUnsupportedTracks, isMediaReady = false)
            dualController.onTracksAvailable(dualUnsupportedTracks, isMediaReady = true)
            val dualReloads = dualEvents.filterIsInstance<AppEvent.ReloadPlayback>()
            assertEquals(1, dualReloads.size)
            assertTrue(dualReloads.single().forceSafeAudio)
            assertFalse(dualReloads.single().forceBurnInSubtitles)
            assertEquals(SubtitleSelection.Track(3u), dualController.hudState.selectedSubtitle)
        } finally {
            detachDual()
        }
    }

    @Test
    fun transcodeRenegotiatesEmbeddedTextAndMissingOrMismatchedHlsWithoutForcingBurnIn() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val embeddedTextTrack = testSubtitleTrack(index = 3u)
        val embeddedUnsupportedTrack =
            testSubtitleTrack(
                index = 4u,
                codec = "DVBSUB",
                codecKind = null,
                isText = false,
                directPlaySupported = false,
            )
        val hlsEnTrack =
            testSubtitleTrack(
                index = 5u,
                codec = "VTT",
                codecKind = SubtitleCodec.VTT,
                directPlaySupported = false,
                delivery = SubtitleDelivery.HLS,
            )
        val hlsDeTrack =
            testSubtitleTrack(
                index = 6u,
                codec = "VTT",
                codecKind = SubtitleCodec.VTT,
                directPlaySupported = false,
                delivery = SubtitleDelivery.HLS,
                title = "German",
                language = "GER",
                normalizedLanguage = "de",
            )
        val burnedInTrack =
            testSubtitleTrack(
                index = 7u,
                codec = "PGSSUB",
                codecKind = SubtitleCodec.PGS,
                isText = false,
                delivery = SubtitleDelivery.BURNED_IN,
                language = "JPN",
                normalizedLanguage = "ja",
            )
        val video = videoTracksGroup(mimeType = MimeTypes.VIDEO_H264)
        val hlsEn =
            textTracksGroup("vtt-en", MimeTypes.TEXT_VTT, language = "en", selected = true, groupId = "hls-en")
        val videoOnlyTracks = tracksOf(video)
        val singleEnglishHlsTracks = tracksOf(video, hlsEn)

        val embeddedEvents = mutableListOf<AppEvent>()
        val embeddedController =
            PlayerController(
                context = context,
                initialPlan =
                    transcodeSubtitleTestPlan(
                        sessionId = "transcode-embedded-renegotiate",
                        selectedSubtitle = SubtitleSelection.Off,
                    ).copy(
                        subtitleTracks =
                            listOf(
                                embeddedTextTrack,
                                embeddedUnsupportedTrack,
                                hlsEnTrack,
                                hlsDeTrack,
                                burnedInTrack,
                            ),
                    ),
                dispatch = { embeddedEvents.add(it) },
            )
        val detachEmbedded = embeddedController.attach()
        try {
            embeddedController.selectSubtitleTrackWithTracks(
                selection = SubtitleSelection.Track(3u),
                tracks = videoOnlyTracks,
                isMediaReady = true,
            )
            val embeddedTextReload = embeddedEvents.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(SubtitleSelection.Track(3u), embeddedTextReload.subtitleSelection)
            assertFalse(embeddedTextReload.forceBurnInSubtitles)

            embeddedEvents.clear()
            embeddedController.selectSubtitleTrackWithTracks(
                selection = SubtitleSelection.Track(4u),
                tracks = videoOnlyTracks,
                isMediaReady = true,
            )
            val embeddedUnsupportedReload = embeddedEvents.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(SubtitleSelection.Track(4u), embeddedUnsupportedReload.subtitleSelection)
            assertTrue(embeddedUnsupportedReload.forceBurnInSubtitles)

            embeddedEvents.clear()
            embeddedController.selectSubtitleTrackWithTracks(
                selection = SubtitleSelection.Track(5u),
                tracks = videoOnlyTracks,
                isMediaReady = true,
            )
            val missingHlsReload = embeddedEvents.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(SubtitleSelection.Track(5u), missingHlsReload.subtitleSelection)
            assertFalse(missingHlsReload.forceBurnInSubtitles)

            embeddedEvents.clear()
            embeddedController.applyPlan(
                transcodeSubtitleTestPlan(
                    sessionId = "transcode-leave-burnin",
                    selectedSubtitle = SubtitleSelection.Track(7u),
                ).copy(subtitleTracks = listOf(embeddedTextTrack, burnedInTrack)),
            )
            embeddedController.selectSubtitleTrackWithTracks(
                selection = SubtitleSelection.Track(3u),
                tracks = videoOnlyTracks,
                isMediaReady = true,
            )
            val leaveBurnInToEmbeddedReload = embeddedEvents.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(SubtitleSelection.Track(3u), leaveBurnInToEmbeddedReload.subtitleSelection)
            assertFalse(leaveBurnInToEmbeddedReload.forceBurnInSubtitles)
        } finally {
            detachEmbedded()
        }

        val mismatchEvents = mutableListOf<AppEvent>()
        val mismatchController =
            PlayerController(
                context = context,
                initialPlan =
                    transcodeSubtitleTestPlan(
                        sessionId = "transcode-hls-lang-veto",
                        selectedSubtitle = SubtitleSelection.Track(5u),
                    ).copy(subtitleTracks = listOf(hlsEnTrack, hlsDeTrack)),
                dispatch = { mismatchEvents.add(it) },
            )
        val detachMismatch = mismatchController.attach()
        try {
            mismatchController.onTracksAvailable(singleEnglishHlsTracks, isMediaReady = true)
            assertTrue(mismatchController.isActiveLoadMediaReady())
            assertTrue(mismatchEvents.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())

            mismatchController.selectSubtitleTrackWithTracks(
                selection = SubtitleSelection.Track(6u),
                tracks = singleEnglishHlsTracks,
            )
            val germanReload = mismatchEvents.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(SubtitleSelection.Track(6u), germanReload.subtitleSelection)
            assertEquals(SubtitleSelection.Track(5u), germanReload.previousSubtitleSelection)
            assertFalse(germanReload.forceBurnInSubtitles)
            assertEquals(SubtitleSelection.Track(5u), mismatchController.hudState.selectedSubtitle)
            assertNull(mismatchController.player.trackSelectionParameters.overrides[hlsEn.mediaTrackGroup])
        } finally {
            detachMismatch()
        }
    }

    @Test
    fun realMedia3MergingMediaSourceSelectsExternalSubtitlesEndToEnd() {
        assertTrue(matchesExternalSubtitleFormatId("jf-sub-2", "jf-sub-2"))
        assertTrue(matchesExternalSubtitleFormatId("1:jf-sub-2", "jf-sub-2"))
        assertFalse(matchesExternalSubtitleFormatId("1:jf-sub-20", "jf-sub-2"))
        assertFalse(matchesExternalSubtitleFormatId("1:other-2", "jf-sub-2"))
        assertTrue(isExternalSubtitleFormatId("1:jf-sub-2"))
        assertTrue(isExternalSubtitleFormatId("jf-sub-2"))
        assertFalse(isExternalSubtitleFormatId("1:embedded-2"))

        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "media3-subtitle-merge-test").apply { mkdirs() }
        val wavFile = File(tempDir, "sample.wav")
        val enSrtFile = File(tempDir, "sub-2.srt")
        val esSrtFile = File(tempDir, "sub-3.srt")
        try {
            writeSilentWavFile(wavFile, durationMs = 2_000)
            enSrtFile.writeText("1\n00:00:00,000 --> 00:00:01,500\nHello world\n\n")
            esSrtFile.writeText("1\n00:00:00,000 --> 00:00:01,500\nHola mundo\n\n")

            val enSub =
                testSubtitleTrack(
                    index = 2u,
                    codec = "SRT",
                    delivery = SubtitleDelivery.EXTERNAL,
                    mimeType = MimeTypes.APPLICATION_SUBRIP,
                    url = enSrtFile.toURI().toString(),
                )
            val esSub =
                testSubtitleTrack(
                    index = 3u,
                    codec = "SRT",
                    delivery = SubtitleDelivery.EXTERNAL,
                    mimeType = MimeTypes.APPLICATION_SUBRIP,
                    url = esSrtFile.toURI().toString(),
                    language = "SPA",
                    normalizedLanguage = "es",
                )
            val plan =
                testPlaybackPlan(
                    playSessionId = "offline-real-merge",
                    streamUrl = wavFile.toURI().toString(),
                    authHeader = "",
                    mode = PlaybackMode.OfflineOriginal(downloadId = "dl-real-merge"),
                    durationMs = 2_000UL,
                    subtitleTracks = listOf(enSub, esSub),
                    selectedSubtitle = SubtitleSelection.Off,
                )

            val events = mutableListOf<AppEvent>()
            val controller =
                PlayerController(
                    context = context,
                    initialPlan = plan,
                    dispatch = { events.add(it) },
                )
            val detach = controller.attach()
            try {
                controller.player.playWhenReady = false
                val deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos()
                while (
                    (
                        controller.player.playbackState != Player.STATE_READY ||
                            controller.player.currentTracks.groups
                                .none { it.type == C.TRACK_TYPE_TEXT }
                    ) &&
                    System.nanoTime() < deadline
                ) {
                    shadowOf(Looper.getMainLooper()).idle()
                    Thread.sleep(10L)
                }

                assertEquals(
                    "Unexpected player state=${controller.player.playbackState}, error=${controller.player.playerError}",
                    Player.STATE_READY,
                    controller.player.playbackState,
                )
                val textGroups =
                    controller.player.currentTracks.groups
                        .filter { it.type == C.TRACK_TYPE_TEXT }
                assertEquals(2, textGroups.size)
                val formatIds = textGroups.map { it.getTrackFormat(0).id }
                assertEquals(setOf("1:jf-sub-2", "2:jf-sub-3"), formatIds.toSet())
                assertTrue(formatIds.any { matchesExternalSubtitleFormatId(it, "jf-sub-2") })
                assertTrue(formatIds.any { matchesExternalSubtitleFormatId(it, "jf-sub-3") })

                controller.selectSubtitleTrack(SubtitleSelection.Track(2u))
                shadowOf(Looper.getMainLooper()).idle()
                assertEquals(SubtitleSelection.Track(2u), controller.hudState.selectedSubtitle)
                assertFalse(C.TRACK_TYPE_TEXT in controller.player.trackSelectionParameters.disabledTrackTypes)
                val enGroup =
                    textGroups.first { matchesExternalSubtitleFormatId(it.getTrackFormat(0).id, "jf-sub-2") }
                assertNotNull(controller.player.trackSelectionParameters.overrides[enGroup.mediaTrackGroup])
                assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())

                controller.selectSubtitleTrack(SubtitleSelection.Track(3u))
                shadowOf(Looper.getMainLooper()).idle()
                assertEquals(SubtitleSelection.Track(3u), controller.hudState.selectedSubtitle)
                val esGroup =
                    textGroups.first { matchesExternalSubtitleFormatId(it.getTrackFormat(0).id, "jf-sub-3") }
                assertNotNull(controller.player.trackSelectionParameters.overrides[esGroup.mediaTrackGroup])
                assertNull(controller.player.trackSelectionParameters.overrides[enGroup.mediaTrackGroup])

                controller.selectSubtitleTrack(SubtitleSelection.Off)
                shadowOf(Looper.getMainLooper()).idle()
                assertEquals(SubtitleSelection.Off, controller.hudState.selectedSubtitle)
                assertTrue(C.TRACK_TYPE_TEXT in controller.player.trackSelectionParameters.disabledTrackTypes)
            } finally {
                detach()
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }
}

private fun writeSilentWavFile(
    file: File,
    durationMs: Int,
    sampleRate: Int = 8_000,
) {
    val channels = 1
    val bitsPerSample = 16
    val numSamples = (sampleRate * durationMs) / 1_000
    val dataSize = numSamples * channels * (bitsPerSample / 8)
    val byteRate = sampleRate * channels * (bitsPerSample / 8)
    val blockAlign = channels * (bitsPerSample / 8)
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
    header.put("RIFF".toByteArray(Charsets.US_ASCII))
    header.putInt(36 + dataSize)
    header.put("WAVE".toByteArray(Charsets.US_ASCII))
    header.put("fmt ".toByteArray(Charsets.US_ASCII))
    header.putInt(16)
    header.putShort(1)
    header.putShort(channels.toShort())
    header.putInt(sampleRate)
    header.putInt(byteRate)
    header.putShort(blockAlign.toShort())
    header.putShort(bitsPerSample.toShort())
    header.put("data".toByteArray(Charsets.US_ASCII))
    header.putInt(dataSize)
    file.outputStream().use { out ->
        out.write(header.array())
        out.write(ByteArray(dataSize))
    }
}

private fun transcodeSubtitleTestPlan(
    sessionId: String,
    selectedSubtitle: SubtitleSelection,
): PlaybackPlan =
    testPlaybackPlan(
        playSessionId = sessionId,
        streamUrl = "http://127.0.0.1:1/master.m3u8",
        mode = PlaybackMode.OnlineTranscode(isHls = true),
        selectedAudioIndex = 1u,
        selectedSubtitle = selectedSubtitle,
        subtitleTracks =
            listOf(
                testSubtitleTrack(
                    index = 3u,
                    delivery = SubtitleDelivery.EXTERNAL,
                    mimeType = MimeTypes.APPLICATION_SUBRIP,
                ),
                testSubtitleTrack(
                    index = 4u,
                    delivery = SubtitleDelivery.EXTERNAL,
                    mimeType = MimeTypes.APPLICATION_SUBRIP,
                    language = "GER",
                    normalizedLanguage = "de",
                ),
                testSubtitleTrack(
                    index = 5u,
                    codec = "PGSSUB",
                    codecKind = SubtitleCodec.PGS,
                    isText = false,
                    delivery = SubtitleDelivery.BURNED_IN,
                ),
                testSubtitleTrack(
                    index = 6u,
                    codec = "DVBSUB",
                    codecKind = null,
                    isText = false,
                    directPlaySupported = false,
                    delivery = SubtitleDelivery.EXTERNAL,
                    mimeType = null,
                    url = null,
                ),
            ),
    )
