package dev.butterfin.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Typeface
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
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.player.audioCodecMatches
import dev.butterfin.app.ui.player.computeBitmapCueRect
import dev.butterfin.app.ui.player.computeFittedFrameBounds
import dev.butterfin.app.ui.player.cueTextToAnnotatedString
import dev.butterfin.app.ui.player.isTopAnchoredCue
import dev.butterfin.app.ui.player.normalizeFormatLanguage
import dev.butterfin.app.ui.player.subtitleCodecMatches
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.butterfin_core.AudioCodec
import uniffi.butterfin_core.MediaStreamInfo
import uniffi.butterfin_core.PlayMethod
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.SubtitleCodec
import uniffi.butterfin_core.SubtitleDelivery
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.SubtitleTrack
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

            controller.applyInitialTracksIfNeeded(videoOnlyTracks)
            assertTrue(
                controller.player.trackSelectionParameters.overrides
                    .isEmpty(),
            )

            controller.applyInitialTracksIfNeeded(fullTracks)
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
            controller.applyInitialTracksIfNeeded(fullTracks)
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
            ceaController.applyInitialTracksIfNeeded(cea608Tracks)
            assertTrue(
                ceaController.player.trackSelectionParameters.overrides
                    .isEmpty(),
            )
            assertTrue(ceaEvents.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertEquals(SubtitleSelection.Track(3u), ceaController.hudState.selectedSubtitle)

            ceaController.applyInitialTracksIfNeeded(fullTracks)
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
            earlyOffController.applyInitialTracksIfNeeded(videoOnlyTracks)
            earlyOffController.selectSubtitleTrack(SubtitleSelection.Off)
            assertEquals(SubtitleSelection.Off, earlyOffController.hudState.selectedSubtitle)
            assertTrue(C.TRACK_TYPE_TEXT in earlyOffController.player.trackSelectionParameters.disabledTrackTypes)

            earlyOffController.applyInitialTracksIfNeeded(fullTracks)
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
            fallbackController.applyInitialTracksIfNeeded(unsupportedSub3Tracks)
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
        playMethod = PlayMethod.TRANSCODE,
        isHls = true,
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
        playMethod = PlayMethod.DIRECT_PLAY,
        isHls = false,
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
