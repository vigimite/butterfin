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
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.state.AppEvent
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
import dev.butterfin.app.ui.player.normalizeFormatLanguage
import dev.butterfin.app.ui.player.reconcileSubtitleSelection
import dev.butterfin.app.ui.player.subtitleCodecMatches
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
import uniffi.butterfin_core.AudioTrack
import uniffi.butterfin_core.DownloadQuality
import uniffi.butterfin_core.MediaStreamInfo
import uniffi.butterfin_core.PlaybackMode
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.SubtitleCodec
import uniffi.butterfin_core.SubtitleDelivery
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.SubtitleTrack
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
    fun codecAndLanguageMatchersMapTypedCodecsAndMedia3FormatLanguages() {
        val pgsFormat = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_PGS).build()
        val vobsubFormat = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_VOBSUB).build()
        val assFormat = Format.Builder().setSampleMimeType(MimeTypes.TEXT_SSA).build()
        val srtFormat = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_SUBRIP).build()
        val mp4VttFormat = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_MP4VTT).build()
        val ttmlFormat = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_TTML).build()
        val tx3gFormat = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_TX3G).build()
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

        assertEquals(true, subtitleCodecMatches(pgsFormat, SubtitleCodec.PGS))
        assertEquals(false, subtitleCodecMatches(pgsFormat, SubtitleCodec.VOB_SUB))

        assertEquals(true, subtitleCodecMatches(vobsubFormat, SubtitleCodec.VOB_SUB))
        assertEquals(false, subtitleCodecMatches(vobsubFormat, SubtitleCodec.PGS))

        assertEquals(true, subtitleCodecMatches(assFormat, SubtitleCodec.ASS))
        assertEquals(true, subtitleCodecMatches(srtFormat, SubtitleCodec.SRT))
        assertEquals(true, subtitleCodecMatches(mp4VttFormat, SubtitleCodec.VTT))
        assertEquals(true, subtitleCodecMatches(ttmlFormat, SubtitleCodec.TTML))
        assertEquals(true, subtitleCodecMatches(tx3gFormat, SubtitleCodec.TX3G))

        assertEquals(true, subtitleCodecMatches(transcodedPgs, SubtitleCodec.PGS))
        assertEquals(true, subtitleCodecMatches(transcodedVobsub, SubtitleCodec.VOB_SUB))
        assertEquals(true, subtitleCodecMatches(transcodedAss, SubtitleCodec.ASS))
        assertEquals(false, subtitleCodecMatches(transcodedPgs, SubtitleCodec.ASS))
        assertNull(subtitleCodecMatches(transcodedBlank, SubtitleCodec.PGS))

        val eac3JocFormat = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3_JOC).build()
        val dtsHdFormat = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_DTS_HD).build()
        val aacFormat = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build()
        val missingMimeFormat = Format.Builder().build()

        assertEquals(true, audioCodecMatches(eac3JocFormat, AudioCodec.EAC3))
        assertEquals(false, audioCodecMatches(eac3JocFormat, AudioCodec.AC3))
        assertEquals(true, audioCodecMatches(dtsHdFormat, AudioCodec.DTS))
        assertEquals(true, audioCodecMatches(aacFormat, AudioCodec.AAC))
        assertNull(audioCodecMatches(missingMimeFormat, AudioCodec.AAC))

        assertEquals("en", normalizeFormatLanguage("eng"))
        assertEquals("en", normalizeFormatLanguage("en-US"))
        assertEquals("pt", normalizeFormatLanguage("pt_BR"))
        assertEquals("de", normalizeFormatLanguage("deu"))
        assertEquals("de", normalizeFormatLanguage("ger"))
        assertEquals("fr", normalizeFormatLanguage("fra"))
        assertEquals("fr", normalizeFormatLanguage("fre"))
        assertEquals("zh", normalizeFormatLanguage("chi"))
        assertNull(normalizeFormatLanguage("und"))
        assertNull(normalizeFormatLanguage("unknown"))
        assertNull(normalizeFormatLanguage("   "))
        assertNull(normalizeFormatLanguage(null))
    }

    @Test
    fun cuePlacementDistinguishesTopAnchoredTextAndPositionsBitmapsWithinVideoFrame() {
        val defaultCue = Cue.Builder().setText("Bottom default").build()
        val topFractionCue =
            Cue
                .Builder()
                .setText("Top sign")
                .setLine(0.12f, Cue.LINE_TYPE_FRACTION)
                .build()
        val bottomFractionCue =
            Cue
                .Builder()
                .setText("Bottom line")
                .setLine(0.85f, Cue.LINE_TYPE_FRACTION)
                .build()
        val topLineCue =
            Cue
                .Builder()
                .setText("Line zero")
                .setLine(0f, Cue.LINE_TYPE_NUMBER)
                .build()
        val bottomLineCue =
            Cue
                .Builder()
                .setText("Last line")
                .setLine(-1f, Cue.LINE_TYPE_NUMBER)
                .build()

        assertFalse(isTopAnchoredCue(defaultCue))
        assertTrue(isTopAnchoredCue(topFractionCue))
        assertFalse(isTopAnchoredCue(bottomFractionCue))
        assertTrue(isTopAnchoredCue(topLineCue))
        assertFalse(isTopAnchoredCue(bottomLineCue))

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
        val tallCue =
            Cue
                .Builder()
                .setBitmap(tallBitmap)
                .setSize(0.50f)
                .build()
        val tallRect = computeBitmapCueRect(tallCue, letterboxed)
        assertEquals(200f, tallRect.width, 0.01f)
        assertEquals(800f, tallRect.height, 0.01f)

        val endAnchoredCue =
            Cue
                .Builder()
                .setBitmap(bitmap)
                .setPosition(0.90f)
                .setPositionAnchor(Cue.ANCHOR_TYPE_END)
                .setLine(0.90f, Cue.LINE_TYPE_FRACTION)
                .setLineAnchor(Cue.ANCHOR_TYPE_END)
                .setSize(0.25f)
                .setBitmapHeight(0.10f)
                .build()
        val endRect = computeBitmapCueRect(endAnchoredCue, letterboxed)
        assertEquals(480f, endRect.width, 0.01f)
        assertEquals(80f, endRect.height, 0.01f)
        assertEquals(1248f, endRect.left, 0.01f)
        assertEquals(780f, endRect.top, 0.01f)

        val fallbackPositionCue =
            Cue
                .Builder()
                .setBitmap(bitmap)
                .build()
        val fallbackRect = computeBitmapCueRect(fallbackPositionCue, letterboxed)
        assertEquals(400f, fallbackRect.width, 0.01f)
        assertEquals(100f, fallbackRect.height, 0.01f)
        assertEquals(760f, fallbackRect.left, 0.01f)
        assertEquals(776f, fallbackRect.top, 0.01f)

        val clampedLowCue =
            Cue
                .Builder()
                .setBitmap(bitmap)
                .setPosition(-0.25f)
                .setPositionAnchor(Cue.ANCHOR_TYPE_START)
                .setLine(-0.10f, Cue.LINE_TYPE_FRACTION)
                .setLineAnchor(Cue.ANCHOR_TYPE_START)
                .setSize(0.25f)
                .setBitmapHeight(0.10f)
                .build()
        val clampedLowRect = computeBitmapCueRect(clampedLowCue, letterboxed)
        assertEquals(0f, clampedLowRect.left, 0.01f)
        assertEquals(140f, clampedLowRect.top, 0.01f)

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
        val initialPlan =
            subtitleTestPlan(
                sessionId = "session-1",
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
            controller.applyPlan(
                subtitleTestPlan(
                    sessionId = "session-2",
                    selectedSubtitle = SubtitleSelection.Track(2u),
                ),
            )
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
            val videoGroup =
                TrackGroup(
                    "video-0",
                    Format
                        .Builder()
                        .setId("0")
                        .setSampleMimeType(MimeTypes.VIDEO_H264)
                        .build(),
                )
            val subGroup3 =
                TrackGroup(
                    "sub-3",
                    Format
                        .Builder()
                        .setId("jf-sub-3")
                        .setSampleMimeType(MimeTypes.APPLICATION_SUBRIP)
                        .setLanguage("en")
                        .build(),
                )
            val subGroup4 =
                TrackGroup(
                    "sub-4",
                    Format
                        .Builder()
                        .setId("jf-sub-4")
                        .setSampleMimeType(MimeTypes.APPLICATION_SUBRIP)
                        .setLanguage("de")
                        .build(),
                )
            val videoOnlyTracks =
                Tracks(
                    listOf(
                        Tracks.Group(
                            videoGroup,
                            false,
                            intArrayOf(C.FORMAT_HANDLED),
                            booleanArrayOf(true),
                        ),
                    ),
                )
            val fullTracks =
                Tracks(
                    listOf(
                        Tracks.Group(
                            videoGroup,
                            false,
                            intArrayOf(C.FORMAT_HANDLED),
                            booleanArrayOf(true),
                        ),
                        Tracks.Group(
                            subGroup3,
                            false,
                            intArrayOf(C.FORMAT_HANDLED),
                            booleanArrayOf(false),
                        ),
                        Tracks.Group(
                            subGroup4,
                            false,
                            intArrayOf(C.FORMAT_HANDLED),
                            booleanArrayOf(false),
                        ),
                    ),
                )

            controller.onTracksAvailable(videoOnlyTracks)
            assertTrue(
                controller.player.trackSelectionParameters.overrides
                    .isEmpty(),
            )

            controller.onTracksAvailable(fullTracks)
            val params = controller.player.trackSelectionParameters
            assertFalse(C.TRACK_TYPE_TEXT in params.disabledTrackTypes)
            val appliedOverride = params.overrides[subGroup3]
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
    fun transcodeWaitsPastEarlyCea608TextGroupRespectsEarlyOffAndFallsBackOnUnrenderableExternal() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val videoGroup =
            TrackGroup(
                "video-0",
                Format
                    .Builder()
                    .setId("0")
                    .setSampleMimeType(MimeTypes.VIDEO_H264)
                    .build(),
            )
        val cea608Group =
            TrackGroup(
                "cc-0",
                Format
                    .Builder()
                    .setId("cc1")
                    .setSampleMimeType(MimeTypes.APPLICATION_CEA608)
                    .build(),
            )
        val subGroup3 =
            TrackGroup(
                "sub-3",
                Format
                    .Builder()
                    .setId("jf-sub-3")
                    .setSampleMimeType(MimeTypes.APPLICATION_SUBRIP)
                    .setLanguage("en")
                    .build(),
            )
        val videoOnlyTracks =
            Tracks(
                listOf(
                    Tracks.Group(videoGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                ),
            )
        val cea608Tracks =
            Tracks(
                listOf(
                    Tracks.Group(videoGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                    Tracks.Group(cea608Group, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false)),
                ),
            )
        val fullTracks =
            Tracks(
                listOf(
                    Tracks.Group(videoGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                    Tracks.Group(cea608Group, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false)),
                    Tracks.Group(subGroup3, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false)),
                ),
            )
        val unsupportedSub3Tracks =
            Tracks(
                listOf(
                    Tracks.Group(videoGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                    Tracks.Group(
                        subGroup3,
                        false,
                        intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE),
                        booleanArrayOf(false),
                    ),
                ),
            )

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
            assertEquals(listOf(0), params.overrides[subGroup3]?.trackIndices)
            assertNull(params.overrides[cea608Group])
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

        val fallbackEvents = mutableListOf<AppEvent>()
        val fallbackController =
            PlayerController(
                context = context,
                initialPlan =
                    transcodeSubtitleTestPlan(
                        sessionId = "transcode-fallback",
                        selectedSubtitle = SubtitleSelection.Track(3u),
                    ),
                dispatch = { fallbackEvents.add(it) },
            )
        val detachFallback = fallbackController.attach()
        try {
            fallbackController.onTracksAvailable(unsupportedSub3Tracks)
            val initialFallback = fallbackEvents.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(SubtitleSelection.Track(3u), initialFallback.subtitleSelection)
            assertEquals(SubtitleSelection.Track(3u), initialFallback.previousSubtitleSelection)
            assertEquals(1u, initialFallback.previousAudioStreamIndex)
            assertTrue(initialFallback.forceBurnInSubtitles)

            fallbackEvents.clear()
            fallbackController.selectSubtitleTrack(SubtitleSelection.Off)
            fallbackController.selectSubtitleTrack(SubtitleSelection.Track(6u))
            val switchFallback = fallbackEvents.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(SubtitleSelection.Track(6u), switchFallback.subtitleSelection)
            assertEquals(SubtitleSelection.Off, switchFallback.previousSubtitleSelection)
            assertTrue(switchFallback.forceBurnInSubtitles)
        } finally {
            detachFallback()
        }
    }

    @Test
    fun classifySubtitlePlaybackModeCoversFullPlaybackModeDeliveryAndCapabilityMatrix() {
        val embeddedSupported =
            sampleSubtitleTrack(
                index = 1u,
                codec = "SUBRIP",
                codecKind = SubtitleCodec.SRT,
                isText = true,
                directPlaySupported = true,
                delivery = SubtitleDelivery.EMBEDDED,
            )
        val embeddedUnsupported = embeddedSupported.copy(index = 2u, directPlaySupported = false)
        val externalSupported =
            sampleSubtitleTrack(
                index = 3u,
                codec = "SUBRIP",
                codecKind = SubtitleCodec.SRT,
                isText = true,
                directPlaySupported = true,
                delivery = SubtitleDelivery.EXTERNAL,
                mimeType = MimeTypes.APPLICATION_SUBRIP,
                url = "http://127.0.0.1:1/sub.srt",
            )
        val externalUnsupported = externalSupported.copy(index = 4u, directPlaySupported = false)
        val externalMissingUrl = externalSupported.copy(index = 5u, url = null)
        val externalBlankUrl = externalSupported.copy(index = 6u, url = "   ")
        val externalMissingMime = externalSupported.copy(index = 7u, mimeType = null)
        val hlsSupported =
            sampleSubtitleTrack(
                index = 8u,
                codec = "VTT",
                codecKind = SubtitleCodec.VTT,
                isText = true,
                directPlaySupported = true,
                delivery = SubtitleDelivery.HLS,
            )
        val hlsUnsupportedDirect = hlsSupported.copy(index = 9u, directPlaySupported = false)
        val burnedInSupportedDirect =
            sampleSubtitleTrack(
                index = 10u,
                codec = "PGSSUB",
                codecKind = SubtitleCodec.PGS,
                isText = false,
                directPlaySupported = true,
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
            sampleSubtitleTrack(
                index = 3u,
                codec = "SUBRIP",
                codecKind = SubtitleCodec.SRT,
                isText = true,
                directPlaySupported = true,
                delivery = SubtitleDelivery.EXTERNAL,
                mimeType = MimeTypes.APPLICATION_SUBRIP,
                url = "http://127.0.0.1:1/sub3.srt",
            )
        val embeddedTrack =
            sampleSubtitleTrack(
                index = 4u,
                codec = "SUBRIP",
                codecKind = SubtitleCodec.SRT,
                isText = true,
                directPlaySupported = true,
                delivery = SubtitleDelivery.EMBEDDED,
            )
        val burnedInTrack =
            sampleSubtitleTrack(
                index = 5u,
                codec = "PGSSUB",
                codecKind = SubtitleCodec.PGS,
                isText = false,
                directPlaySupported = true,
                delivery = SubtitleDelivery.BURNED_IN,
            )
        val unsupportedTrack =
            sampleSubtitleTrack(
                index = 6u,
                codec = "DVBSUB",
                codecKind = null,
                isText = false,
                directPlaySupported = false,
                delivery = SubtitleDelivery.EMBEDDED,
            )
        val planTracks = listOf(externalTrack, embeddedTrack, burnedInTrack, unsupportedTrack)

        val videoGroup =
            TrackGroup(
                "video-0",
                Format
                    .Builder()
                    .setId("0")
                    .setSampleMimeType(MimeTypes.VIDEO_H264)
                    .build(),
            )
        val externalSubGroup =
            TrackGroup(
                "sub-3",
                Format
                    .Builder()
                    .setId("jf-sub-3")
                    .setSampleMimeType(MimeTypes.APPLICATION_SUBRIP)
                    .setLanguage("en")
                    .build(),
            )
        val videoOnlyTracks =
            Tracks(
                listOf(
                    Tracks.Group(videoGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                ),
            )
        val externalUnselectedTracks =
            Tracks(
                listOf(
                    Tracks.Group(videoGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                    Tracks.Group(externalSubGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false)),
                ),
            )
        val externalSelectedTracks =
            Tracks(
                listOf(
                    Tracks.Group(videoGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                    Tracks.Group(externalSubGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                ),
            )
        val externalUnsupportedTracks =
            Tracks(
                listOf(
                    Tracks.Group(videoGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                    Tracks.Group(
                        externalSubGroup,
                        false,
                        intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE),
                        booleanArrayOf(false),
                    ),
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
        assertEquals(externalSubGroup, boundUnselected.candidate.group.mediaTrackGroup)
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
            subtitleTestPlan(
                sessionId = "session-4k",
                selectedSubtitle = SubtitleSelection.Track(3u),
            ).copy(mediaSourceId = "src-4k")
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
            sampleSubtitleTrack(
                index = 2u,
                codec = "SUBRIP",
                codecKind = SubtitleCodec.SRT,
                isText = true,
                directPlaySupported = true,
                delivery = SubtitleDelivery.EXTERNAL,
                mimeType = MimeTypes.APPLICATION_SUBRIP,
                url = "http://127.0.0.1:1/ep1-en.srt",
            )
        val ep2SubTrack =
            sampleSubtitleTrack(
                index = 3u,
                codec = "SUBRIP",
                codecKind = SubtitleCodec.SRT,
                isText = true,
                directPlaySupported = true,
                delivery = SubtitleDelivery.EXTERNAL,
                mimeType = MimeTypes.APPLICATION_SUBRIP,
                url = "http://127.0.0.1:1/ep2-en.srt",
            )
        val ep1Plan =
            subtitleTestPlan(
                sessionId = "session-ep-1",
                selectedSubtitle = SubtitleSelection.Off,
            ).copy(
                itemId = "ep-1",
                mediaSourceId = "src-ep-1",
                streamUrl = "http://127.0.0.1:1/ep1.mkv",
                subtitleTracks = listOf(ep1SubTrack),
            )
        val ep2Plan =
            subtitleTestPlan(
                sessionId = "session-ep-2",
                selectedSubtitle = SubtitleSelection.Track(3u),
            ).copy(
                itemId = "ep-2",
                mediaSourceId = "src-ep-2",
                streamUrl = "http://127.0.0.1:1/ep2.mkv",
                subtitleTracks = listOf(ep2SubTrack),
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
            val ep1Item = controller.player.currentMediaItem
            val ep1Tag = ep1Item?.localConfiguration?.tag as? PlaybackLoadTag
            assertNotNull(ep1Tag)
            assertEquals("session-ep-1", ep1Tag!!.playSessionId)
            assertTrue(controller.isCurrentMediaItemActive())

            val videoGroup =
                TrackGroup(
                    "video-0",
                    Format
                        .Builder()
                        .setId("0")
                        .setSampleMimeType(MimeTypes.VIDEO_H264)
                        .build(),
                )
            val ep1UnsupportedSub3Group =
                TrackGroup(
                    "ep1-sub-3",
                    Format
                        .Builder()
                        .setId("jf-sub-3")
                        .setSampleMimeType(MimeTypes.APPLICATION_SUBRIP)
                        .setLanguage("en")
                        .build(),
                )
            val ep2Sub3Group =
                TrackGroup(
                    "ep2-sub-3",
                    Format
                        .Builder()
                        .setId("jf-sub-3")
                        .setSampleMimeType(MimeTypes.APPLICATION_SUBRIP)
                        .setLanguage("en")
                        .build(),
                )
            val staleEp1Tracks =
                Tracks(
                    listOf(
                        Tracks.Group(videoGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                        Tracks.Group(
                            ep1UnsupportedSub3Group,
                            false,
                            intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE),
                            booleanArrayOf(false),
                        ),
                    ),
                )
            val ep2Tracks =
                Tracks(
                    listOf(
                        Tracks.Group(videoGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                        Tracks.Group(ep2Sub3Group, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false)),
                    ),
                )

            transitionLog.clear()
            controller.applyPlan(ep2Plan)

            val ep2Item = controller.player.currentMediaItem
            val ep2Tag = ep2Item?.localConfiguration?.tag as? PlaybackLoadTag
            assertNotNull(ep2Tag)
            assertEquals("session-ep-2", ep2Tag!!.playSessionId)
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
            assertEquals(listOf(0), boundParams.overrides[ep2Sub3Group]?.trackIndices)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
        } finally {
            controller.player.removeListener(observer)
            detach()
        }
    }

    @Test
    fun directPlayLateExternalSubtitleWaitsAfterAudioInitAndBindsOnArrivalOrFallsBackWhenReady() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val englishAudio =
            AudioTrack(
                index = 1u,
                title = "English AC3 5.1",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
                channelLayout = "5.1",
                isDefault = true,
            )
        val externalSub =
            sampleSubtitleTrack(
                index = 3u,
                codec = "SUBRIP",
                codecKind = SubtitleCodec.SRT,
                isText = true,
                directPlaySupported = true,
                delivery = SubtitleDelivery.EXTERNAL,
                mimeType = MimeTypes.APPLICATION_SUBRIP,
                url = "http://127.0.0.1:1/sub3.srt",
            )
        val directExternalPlan =
            subtitleTestPlan(
                sessionId = "direct-late-ext",
                selectedSubtitle = SubtitleSelection.Track(3u),
            ).copy(
                audioTracks = listOf(englishAudio),
                selectedAudioIndex = 1u,
                subtitleTracks = listOf(externalSub),
            )
        val videoGroup =
            TrackGroup(
                "video-0",
                Format
                    .Builder()
                    .setId("0")
                    .setSampleMimeType(MimeTypes.VIDEO_H264)
                    .build(),
            )
        val audioGroup =
            TrackGroup(
                "audio-0",
                Format
                    .Builder()
                    .setId("2")
                    .setSampleMimeType(MimeTypes.AUDIO_AC3)
                    .setLanguage("eng")
                    .setChannelCount(6)
                    .build(),
            )
        val subGroup3 =
            TrackGroup(
                "sub-3",
                Format
                    .Builder()
                    .setId("jf-sub-3")
                    .setSampleMimeType(MimeTypes.APPLICATION_SUBRIP)
                    .setLanguage("en")
                    .build(),
            )
        val videoAudioOnlyTracks =
            Tracks(
                listOf(
                    Tracks.Group(videoGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                    Tracks.Group(audioGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false)),
                ),
            )
        val tracksWithExternalSub =
            Tracks(
                listOf(
                    Tracks.Group(videoGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                    Tracks.Group(audioGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                    Tracks.Group(subGroup3, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false)),
                ),
            )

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
            assertEquals(listOf(0), audioOnlyParams.overrides[audioGroup]?.trackIndices)
            assertNull(audioOnlyParams.overrides[subGroup3])
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertEquals(SubtitleSelection.Track(3u), controller.hudState.selectedSubtitle)

            controller.onTracksAvailable(tracksWithExternalSub, isMediaReady = false)
            val boundParams = controller.player.trackSelectionParameters
            assertFalse(C.TRACK_TYPE_TEXT in boundParams.disabledTrackTypes)
            assertEquals(listOf(0), boundParams.overrides[subGroup3]?.trackIndices)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
        } finally {
            detach()
        }

        val missingEvents = mutableListOf<AppEvent>()
        val missingController =
            PlayerController(
                context = context,
                initialPlan = directExternalPlan.copy(playSessionId = "direct-missing-ext"),
                dispatch = { missingEvents.add(it) },
            )
        val detachMissing = missingController.attach()
        try {
            missingController.onTracksAvailable(videoAudioOnlyTracks, isMediaReady = false)
            assertTrue(missingEvents.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())

            missingController.onTracksAvailable(videoAudioOnlyTracks, isMediaReady = true)
            val fallback = missingEvents.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(SubtitleSelection.Track(3u), fallback.subtitleSelection)
            assertTrue(fallback.forceBurnInSubtitles)
        } finally {
            detachMissing()
        }
    }

    @Test
    fun earlySubtitleSelectionWaitsWithoutBurnInAndTranscodeHlsTogglesWithoutReload() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val earlyEvents = mutableListOf<AppEvent>()
        val embeddedSub =
            sampleSubtitleTrack(
                index = 2u,
                codec = "SUBRIP",
                codecKind = SubtitleCodec.SRT,
                isText = true,
                directPlaySupported = true,
                delivery = SubtitleDelivery.EMBEDDED,
            )
        val earlyController =
            PlayerController(
                context = context,
                initialPlan =
                    subtitleTestPlan(
                        sessionId = "early-toggle",
                        selectedSubtitle = SubtitleSelection.Off,
                    ).copy(subtitleTracks = listOf(embeddedSub)),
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

            val embeddedGroup =
                TrackGroup(
                    "sub-embedded-2",
                    Format
                        .Builder()
                        .setId("2")
                        .setSampleMimeType(MimeTypes.APPLICATION_SUBRIP)
                        .setLanguage("eng")
                        .build(),
                )
            earlyController.onTracksAvailable(
                Tracks(
                    listOf(
                        Tracks.Group(embeddedGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false)),
                    ),
                ),
            )
            val earlyBoundParams = earlyController.player.trackSelectionParameters
            assertFalse(C.TRACK_TYPE_TEXT in earlyBoundParams.disabledTrackTypes)
            assertEquals(listOf(0), earlyBoundParams.overrides[embeddedGroup]?.trackIndices)
            assertTrue(earlyEvents.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertTrue(earlyEvents.filterIsInstance<AppEvent.ReportPlayback>().isEmpty())
        } finally {
            detachEarly()
        }

        val hlsEvents = mutableListOf<AppEvent>()
        val hlsEnTrack =
            sampleSubtitleTrack(
                index = 4u,
                codec = "VTT",
                codecKind = SubtitleCodec.VTT,
                isText = true,
                directPlaySupported = false,
                delivery = SubtitleDelivery.HLS,
                language = "ENG",
                normalizedLanguage = "en",
            )
        val hlsDeTrack =
            sampleSubtitleTrack(
                index = 5u,
                codec = "VTT",
                codecKind = SubtitleCodec.VTT,
                isText = true,
                directPlaySupported = false,
                delivery = SubtitleDelivery.HLS,
                language = "GER",
                normalizedLanguage = "de",
            ).copy(title = "German")
        val hlsPlan =
            transcodeSubtitleTestPlan(
                sessionId = "transcode-hls",
                selectedSubtitle = SubtitleSelection.Track(4u),
            ).copy(subtitleTracks = listOf(hlsEnTrack, hlsDeTrack))
        val hlsEnGroup =
            TrackGroup(
                "hls-en",
                Format
                    .Builder()
                    .setId("vtt-en")
                    .setSampleMimeType(MimeTypes.TEXT_VTT)
                    .setLanguage("en")
                    .setLabel("English")
                    .build(),
            )
        val hlsDeGroup =
            TrackGroup(
                "hls-de",
                Format
                    .Builder()
                    .setId("vtt-de")
                    .setSampleMimeType(MimeTypes.TEXT_VTT)
                    .setLanguage("de")
                    .setLabel("German")
                    .build(),
            )
        val hlsTracks =
            Tracks(
                listOf(
                    Tracks.Group(hlsEnGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false)),
                    Tracks.Group(hlsDeGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false)),
                ),
            )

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
            assertEquals(listOf(0), initialHlsParams.overrides[hlsEnGroup]?.trackIndices)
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
            assertEquals(listOf(0), deParams.overrides[hlsDeGroup]?.trackIndices)
            assertNull(deParams.overrides[hlsEnGroup])
            assertTrue(hlsEvents.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())

            hlsController.selectSubtitleTrackWithTracks(
                selection = SubtitleSelection.Track(4u),
                tracks = hlsTracks,
                isMediaReady = true,
            )
            val enParams = hlsController.player.trackSelectionParameters
            assertEquals(SubtitleSelection.Track(4u), hlsController.hudState.selectedSubtitle)
            assertEquals(listOf(0), enParams.overrides[hlsEnGroup]?.trackIndices)
            assertNull(enParams.overrides[hlsDeGroup])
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
        val videoGroup =
            TrackGroup(
                "video-0",
                Format
                    .Builder()
                    .setId("0")
                    .setSampleMimeType(MimeTypes.VIDEO_H264)
                    .build(),
            )
        val subGroup3 =
            TrackGroup(
                "sub-3",
                Format
                    .Builder()
                    .setId("jf-sub-3")
                    .setSampleMimeType(MimeTypes.APPLICATION_SUBRIP)
                    .setLanguage("en")
                    .build(),
            )
        val unsupportedSub3Tracks =
            Tracks(
                listOf(
                    Tracks.Group(videoGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                    Tracks.Group(
                        subGroup3,
                        false,
                        intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE),
                        booleanArrayOf(false),
                    ),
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
            AudioTrack(
                index = 1u,
                title = "English DTS",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "DTS",
                codecKind = AudioCodec.DTS,
                channels = 6u,
                channelLayout = "5.1",
                isDefault = true,
            )
        val dualPlan =
            subtitleTestPlan(
                sessionId = "same-frame-audio-and-sub",
                selectedSubtitle = SubtitleSelection.Track(3u),
            ).copy(
                audioTracks = listOf(dtsAudio),
                selectedAudioIndex = 1u,
            )
        val unsupportedAudioGroup =
            TrackGroup(
                "audio-dts",
                Format
                    .Builder()
                    .setId("1")
                    .setSampleMimeType(MimeTypes.AUDIO_DTS)
                    .setLanguage("eng")
                    .setChannelCount(6)
                    .build(),
            )
        val dualUnsupportedTracks =
            Tracks(
                listOf(
                    Tracks.Group(videoGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                    Tracks.Group(
                        unsupportedAudioGroup,
                        false,
                        intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE),
                        booleanArrayOf(false),
                    ),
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
        val embeddedTextTrack =
            sampleSubtitleTrack(
                index = 3u,
                codec = "SUBRIP",
                codecKind = SubtitleCodec.SRT,
                isText = true,
                directPlaySupported = true,
                delivery = SubtitleDelivery.EMBEDDED,
                language = "ENG",
                normalizedLanguage = "en",
            )
        val embeddedUnsupportedTrack =
            sampleSubtitleTrack(
                index = 4u,
                codec = "DVBSUB",
                codecKind = null,
                isText = false,
                directPlaySupported = false,
                delivery = SubtitleDelivery.EMBEDDED,
                language = "ENG",
                normalizedLanguage = "en",
            )
        val hlsEnTrack =
            sampleSubtitleTrack(
                index = 5u,
                codec = "VTT",
                codecKind = SubtitleCodec.VTT,
                isText = true,
                directPlaySupported = false,
                delivery = SubtitleDelivery.HLS,
                language = "ENG",
                normalizedLanguage = "en",
            )
        val hlsDeTrack =
            sampleSubtitleTrack(
                index = 6u,
                codec = "VTT",
                codecKind = SubtitleCodec.VTT,
                isText = true,
                directPlaySupported = false,
                delivery = SubtitleDelivery.HLS,
                language = "GER",
                normalizedLanguage = "de",
            ).copy(title = "German")
        val burnedInTrack =
            sampleSubtitleTrack(
                index = 7u,
                codec = "PGSSUB",
                codecKind = SubtitleCodec.PGS,
                isText = false,
                directPlaySupported = true,
                delivery = SubtitleDelivery.BURNED_IN,
                language = "JPN",
                normalizedLanguage = "ja",
            )
        val videoGroup =
            TrackGroup(
                "video-0",
                Format
                    .Builder()
                    .setId("0")
                    .setSampleMimeType(MimeTypes.VIDEO_H264)
                    .build(),
            )
        val hlsEnGroup =
            TrackGroup(
                "hls-en",
                Format
                    .Builder()
                    .setId("vtt-en")
                    .setSampleMimeType(MimeTypes.TEXT_VTT)
                    .setLanguage("en")
                    .setLabel("English")
                    .build(),
            )
        val videoOnlyTracks =
            Tracks(
                listOf(
                    Tracks.Group(videoGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                ),
            )
        val singleEnglishHlsTracks =
            Tracks(
                listOf(
                    Tracks.Group(videoGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                    Tracks.Group(hlsEnGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                ),
            )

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
            assertNull(mismatchController.player.trackSelectionParameters.overrides[hlsEnGroup])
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
                sampleSubtitleTrack(
                    index = 2u,
                    codec = "SRT",
                    codecKind = SubtitleCodec.SRT,
                    isText = true,
                    directPlaySupported = true,
                    delivery = SubtitleDelivery.EXTERNAL,
                    mimeType = MimeTypes.APPLICATION_SUBRIP,
                    url = enSrtFile.toURI().toString(),
                    language = "ENG",
                    normalizedLanguage = "en",
                )
            val esSub =
                sampleSubtitleTrack(
                    index = 3u,
                    codec = "SRT",
                    codecKind = SubtitleCodec.SRT,
                    isText = true,
                    directPlaySupported = true,
                    delivery = SubtitleDelivery.EXTERNAL,
                    mimeType = MimeTypes.APPLICATION_SUBRIP,
                    url = esSrtFile.toURI().toString(),
                    language = "SPA",
                    normalizedLanguage = "es",
                )
            val plan =
                subtitleTestPlan(
                    sessionId = "offline-real-merge",
                    selectedSubtitle = SubtitleSelection.Off,
                ).copy(
                    streamUrl = wavFile.toURI().toString(),
                    authHeader = "",
                    mode = PlaybackMode.OfflineOriginal(downloadId = "dl-real-merge"),
                    durationMs = 2_000UL,
                    subtitleTracks = listOf(enSub, esSub),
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
                val deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos()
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

                assertEquals(Player.STATE_READY, controller.player.playbackState)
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

private fun sampleSubtitleTrack(
    index: UInt,
    codec: String,
    codecKind: SubtitleCodec?,
    isText: Boolean,
    directPlaySupported: Boolean,
    delivery: SubtitleDelivery = SubtitleDelivery.EMBEDDED,
    mimeType: String? = if (delivery == SubtitleDelivery.EXTERNAL && isText) "text/x-ssa" else null,
    url: String? = if (delivery == SubtitleDelivery.EXTERNAL) "http://127.0.0.1:1/sub.$codec" else null,
    language: String = "ENG",
    normalizedLanguage: String = "en",
): SubtitleTrack =
    SubtitleTrack(
        index = index,
        title = "English",
        language = language,
        normalizedLanguage = normalizedLanguage,
        codec = codec,
        codecKind = codecKind,
        mimeType = mimeType,
        url = url,
        isDefault = false,
        isForced = false,
        isText = isText,
        directPlaySupported = directPlaySupported,
        delivery = delivery,
    )

private fun transcodeSubtitleTestPlan(
    sessionId: String,
    selectedSubtitle: SubtitleSelection,
): PlaybackPlan =
    subtitleTestPlan(
        sessionId = sessionId,
        selectedSubtitle = selectedSubtitle,
    ).copy(
        streamUrl = "http://127.0.0.1:1/master.m3u8",
        mode = PlaybackMode.OnlineTranscode(isHls = true),
        selectedAudioIndex = 1u,
        subtitleTracks =
            listOf(
                sampleSubtitleTrack(
                    index = 3u,
                    codec = "SUBRIP",
                    codecKind = SubtitleCodec.SRT,
                    isText = true,
                    directPlaySupported = true,
                    delivery = SubtitleDelivery.EXTERNAL,
                    mimeType = MimeTypes.APPLICATION_SUBRIP,
                    language = "ENG",
                    normalizedLanguage = "en",
                ),
                sampleSubtitleTrack(
                    index = 4u,
                    codec = "SUBRIP",
                    codecKind = SubtitleCodec.SRT,
                    isText = true,
                    directPlaySupported = true,
                    delivery = SubtitleDelivery.EXTERNAL,
                    mimeType = MimeTypes.APPLICATION_SUBRIP,
                    language = "GER",
                    normalizedLanguage = "de",
                ),
                sampleSubtitleTrack(
                    index = 5u,
                    codec = "PGSSUB",
                    codecKind = SubtitleCodec.PGS,
                    isText = false,
                    directPlaySupported = true,
                    delivery = SubtitleDelivery.BURNED_IN,
                    mimeType = null,
                ),
                sampleSubtitleTrack(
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

private fun subtitleTestPlan(
    sessionId: String,
    selectedSubtitle: SubtitleSelection,
): PlaybackPlan =
    PlaybackPlan(
        itemId = "mov-sub",
        mediaSourceId = "src-sub",
        playSessionId = sessionId,
        title = "Subtitle Test",
        subtitle = null,
        streamUrl = "http://127.0.0.1:1/video.mkv",
        authHeader = "MediaBrowser Token=\"test\"",
        mode = PlaybackMode.OnlineDirectPlay,
        resumePositionMs = 0UL,
        durationMs = 600_000UL,
        audioTracks = emptyList(),
        subtitleTracks =
            listOf(
                sampleSubtitleTrack(
                    index = 2u,
                    codec = "PGSSUB",
                    codecKind = SubtitleCodec.PGS,
                    isText = false,
                    directPlaySupported = true,
                ),
                sampleSubtitleTrack(
                    index = 3u,
                    codec = "DVBSUB",
                    codecKind = null,
                    isText = false,
                    directPlaySupported = false,
                ),
            ),
        previousEpisode = null,
        nextEpisode = null,
        selectedAudioIndex = null,
        selectedSubtitle = selectedSubtitle,
        maxBitrateBps = null,
        bitrateOptions = emptyList(),
        mediaVersions = emptyList(),
        mediaInfo =
            MediaStreamInfo(
                container = "MKV",
                sourceBitrateBps = 8_000_000u,
                videoCodec = "HEVC",
                videoWidth = 3840u,
                videoHeight = 1600u,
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
