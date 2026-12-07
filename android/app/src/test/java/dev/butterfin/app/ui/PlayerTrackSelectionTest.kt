package dev.butterfin.app.ui

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.player.PlayerPicker
import dev.butterfin.app.ui.player.findMatchingAudioCandidate
import dev.butterfin.app.ui.player.normalizeFormatLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.butterfin_core.AudioCodec
import uniffi.butterfin_core.AudioTrack
import uniffi.butterfin_core.MediaStreamInfo
import uniffi.butterfin_core.MediaVersionOption
import uniffi.butterfin_core.PlayMethod
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.SubtitleCodec
import uniffi.butterfin_core.SubtitleDelivery
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.SubtitleTrack
import uniffi.butterfin_core.VideoResolutionTier

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayerTrackSelectionTest {
    @Test
    fun unsupportedLanguageHardVetoReturnsNullInsteadOfMatchingDifferentLanguage() {
        val englishAc3 =
            sampleAudioTrack(
                index = 1u,
                title = "English Dolby Digital 5.1",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
                isDefault = true,
            )
        val germanDts =
            sampleAudioTrack(
                index = 2u,
                title = "German DTS 5.1",
                language = "GER",
                normalizedLanguage = "de",
                codec = "DTS",
                codecKind = AudioCodec.DTS,
                channels = 6u,
            )
        val germanAc3 =
            sampleAudioTrack(
                index = 2u,
                title = "German Dolby Digital 5.1",
                language = "GER",
                normalizedLanguage = "de",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
            )

        val englishGroup =
            audioGroup(
                groupId = "audio-0",
                formatId = "2",
                mimeType = MimeTypes.AUDIO_AC3,
                language = "eng",
                channels = 6,
            )
        val unsupportedGermanDtsGroup =
            audioGroup(
                groupId = "audio-1",
                formatId = "3",
                mimeType = MimeTypes.AUDIO_DTS,
                language = "ger",
                channels = 6,
            )
        val mixedSupportTracks =
            Tracks(
                listOf(
                    audioTrackGroup(englishGroup, supported = true, selected = true),
                    audioTrackGroup(unsupportedGermanDtsGroup, supported = false, selected = false),
                ),
            )

        assertNull(
            findMatchingAudioCandidate(
                tracks = mixedSupportTracks,
                planTracks = listOf(englishAc3, germanDts),
                target = germanDts,
            ),
        )

        val unsupportedGermanAc3Group =
            audioGroup(
                groupId = "audio-1",
                formatId = "3",
                mimeType = MimeTypes.AUDIO_AC3,
                language = "ger",
                channels = 6,
            )
        val sameCodecUnsupportedTracks =
            Tracks(
                listOf(
                    audioTrackGroup(englishGroup, supported = true, selected = true),
                    audioTrackGroup(unsupportedGermanAc3Group, supported = false, selected = false),
                ),
            )
        assertNull(
            findMatchingAudioCandidate(
                tracks = sameCodecUnsupportedTracks,
                planTracks = listOf(englishAc3, germanAc3),
                target = germanAc3,
            ),
        )

        val englishOnlyTracks =
            Tracks(
                listOf(audioTrackGroup(englishGroup, supported = true, selected = true)),
            )
        assertNull(
            findMatchingAudioCandidate(
                tracks = englishOnlyTracks,
                planTracks = listOf(englishAc3, germanAc3),
                target = germanAc3,
            ),
        )

        val frenchGroup =
            audioGroup(
                groupId = "audio-0",
                formatId = "2",
                mimeType = MimeTypes.AUDIO_AC3,
                language = "fre",
                channels = 2,
            )
        val spanishGroup =
            audioGroup(
                groupId = "audio-1",
                formatId = "3",
                mimeType = MimeTypes.AUDIO_AC3,
                language = "spa",
                channels = 2,
            )
        val mismatchedLangOrdinalTracks =
            Tracks(
                listOf(
                    audioTrackGroup(frenchGroup, supported = true, selected = true),
                    audioTrackGroup(spanishGroup, supported = true, selected = false),
                ),
            )
        assertNull(
            findMatchingAudioCandidate(
                tracks = mismatchedLangOrdinalTracks,
                planTracks = listOf(englishAc3, germanDts),
                target = germanDts,
            ),
        )

        val bothSupportedTracks =
            Tracks(
                listOf(
                    audioTrackGroup(englishGroup, supported = true, selected = true),
                    audioTrackGroup(unsupportedGermanAc3Group, supported = true, selected = false),
                ),
            )
        val matched =
            findMatchingAudioCandidate(
                tracks = bothSupportedTracks,
                planTracks = listOf(englishAc3, germanAc3),
                target = germanAc3,
            )
        assertNotNull(matched)
        assertEquals(1, matched!!.ordinal)
        assertEquals("3", matched.format.id)
        assertTrue(matched.isSupported)
        assertFalse(matched.isSelected)
    }

    @Test
    fun mkvOffByOneFormatIdDoesNotMisrouteTrackSelection() {
        val englishMain =
            sampleAudioTrack(
                index = 1u,
                title = "English Stereo",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "AAC",
                codecKind = AudioCodec.AAC,
                channels = 2u,
                isDefault = true,
            )
        val englishCommentary =
            sampleAudioTrack(
                index = 2u,
                title = "English Commentary",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "AAC",
                codecKind = AudioCodec.AAC,
                channels = 2u,
            )

        val group1 =
            audioGroup(
                groupId = "audio-0",
                formatId = "2",
                mimeType = MimeTypes.AUDIO_AAC,
                language = "eng",
                channels = 2,
            )
        val group2 =
            audioGroup(
                groupId = "audio-1",
                formatId = "3",
                mimeType = MimeTypes.AUDIO_AAC,
                language = "eng",
                channels = 2,
            )
        val tracks =
            Tracks(
                listOf(
                    audioTrackGroup(group1, supported = true, selected = true),
                    audioTrackGroup(group2, supported = true, selected = false),
                ),
            )

        val matchedCommentary =
            findMatchingAudioCandidate(
                tracks = tracks,
                planTracks = listOf(englishMain, englishCommentary),
                target = englishCommentary,
            )
        assertNotNull(matchedCommentary)
        assertEquals(1, matchedCommentary!!.ordinal)
        assertEquals("3", matchedCommentary.format.id)

        val untagged1 =
            sampleAudioTrack(
                index = 1u,
                title = null,
                language = null,
                normalizedLanguage = null,
                codec = "AAC",
                codecKind = AudioCodec.AAC,
                channels = 2u,
            )
        val untagged2 =
            sampleAudioTrack(
                index = 2u,
                title = null,
                language = null,
                normalizedLanguage = null,
                codec = "AAC",
                codecKind = AudioCodec.AAC,
                channels = 2u,
            )
        val untaggedGroup1 =
            audioGroup(
                groupId = "audio-0",
                formatId = "2",
                mimeType = MimeTypes.AUDIO_AAC,
                language = null,
                channels = 2,
            )
        val untaggedGroup2 =
            audioGroup(
                groupId = "audio-1",
                formatId = "3",
                mimeType = MimeTypes.AUDIO_AAC,
                language = null,
                channels = 2,
            )
        val untaggedTracks =
            Tracks(
                listOf(
                    audioTrackGroup(untaggedGroup1, supported = true, selected = true),
                    audioTrackGroup(untaggedGroup2, supported = true, selected = false),
                ),
            )

        val matchedUntagged2 =
            findMatchingAudioCandidate(
                tracks = untaggedTracks,
                planTracks = listOf(untagged1, untagged2),
                target = untagged2,
            )
        assertNotNull(matchedUntagged2)
        assertEquals(1, matchedUntagged2!!.ordinal)
        assertEquals("3", matchedUntagged2.format.id)
    }

    @Test
    fun preservesContainerOrdinalsAcrossMixedSupportedAndUnsupportedTracks() {
        val trueHd =
            sampleAudioTrack(
                index = 1u,
                title = "English TrueHD 7.1",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "TRUEHD",
                codecKind = AudioCodec.TRUE_HD,
                channels = 8u,
                isDefault = true,
            )
        val ac3Main =
            sampleAudioTrack(
                index = 2u,
                title = "English AC3 5.1",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
            )
        val ac3Commentary =
            sampleAudioTrack(
                index = 3u,
                title = "English Commentary",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
            )
        val planTracks = listOf(trueHd, ac3Main, ac3Commentary)

        val group0 =
            audioGroup(
                groupId = "audio-0",
                formatId = "2",
                mimeType = MimeTypes.AUDIO_TRUEHD,
                language = "eng",
                channels = 8,
            )
        val group1 =
            audioGroup(
                groupId = "audio-1",
                formatId = "3",
                mimeType = MimeTypes.AUDIO_AC3,
                language = "eng",
                channels = 6,
            )
        val group2 =
            audioGroup(
                groupId = "audio-2",
                formatId = "4",
                mimeType = MimeTypes.AUDIO_AC3,
                language = "eng",
                channels = 6,
            )
        val tracks =
            Tracks(
                listOf(
                    audioTrackGroup(group0, supported = false, selected = false),
                    audioTrackGroup(group1, supported = true, selected = true),
                    audioTrackGroup(group2, supported = true, selected = false),
                ),
            )

        assertNull(findMatchingAudioCandidate(tracks, planTracks, trueHd))

        val matchedMain = findMatchingAudioCandidate(tracks, planTracks, ac3Main)
        assertNotNull(matchedMain)
        assertEquals(1, matchedMain!!.ordinal)
        assertEquals("3", matchedMain.format.id)
        assertTrue(matchedMain.isSelected)

        val matchedCommentary = findMatchingAudioCandidate(tracks, planTracks, ac3Commentary)
        assertNotNull(matchedCommentary)
        assertEquals(2, matchedCommentary!!.ordinal)
        assertEquals("4", matchedCommentary.format.id)
        assertTrue(matchedCommentary.isSupported)
        assertFalse(matchedCommentary.isSelected)

        val untaggedSupported =
            sampleAudioTrack(
                index = 1u,
                title = null,
                language = null,
                normalizedLanguage = null,
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
            )
        val untaggedUnsupported =
            sampleAudioTrack(
                index = 2u,
                title = null,
                language = null,
                normalizedLanguage = null,
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
            )
        val untaggedMixedTracks =
            Tracks(
                listOf(
                    audioTrackGroup(
                        audioGroup("u-0", "2", MimeTypes.AUDIO_AC3, null, 6),
                        supported = true,
                        selected = true,
                    ),
                    audioTrackGroup(
                        audioGroup("u-1", "3", MimeTypes.AUDIO_AC3, null, 6),
                        supported = false,
                        selected = false,
                    ),
                ),
            )
        assertNull(
            findMatchingAudioCandidate(
                tracks = untaggedMixedTracks,
                planTracks = listOf(untaggedSupported, untaggedUnsupported),
                target = untaggedUnsupported,
            ),
        )
    }

    @Test
    fun normalizeFormatLanguageMatchesRustIso639Normalization() {
        val pairs =
            listOf(
                "ger" to "de",
                "deu" to "de",
                "fre" to "fr",
                "fra" to "fr",
                "dut" to "nl",
                "nld" to "nl",
                "chi" to "zh",
                "zho" to "zh",
                "cze" to "cs",
                "ces" to "cs",
                "slo" to "sk",
                "slk" to "sk",
                "rum" to "ro",
                "ron" to "ro",
                "mo" to "ro",
                "mol" to "ro",
                "gre" to "el",
                "ell" to "el",
                "alb" to "sq",
                "sqi" to "sq",
                "arm" to "hy",
                "hye" to "hy",
                "baq" to "eu",
                "eus" to "eu",
                "bur" to "my",
                "mya" to "my",
                "geo" to "ka",
                "kat" to "ka",
                "ice" to "is",
                "isl" to "is",
                "mac" to "mk",
                "mkd" to "mk",
                "mao" to "mi",
                "mri" to "mi",
                "may" to "ms",
                "msa" to "ms",
                "per" to "fa",
                "fas" to "fa",
                "tib" to "bo",
                "bod" to "bo",
                "wel" to "cy",
                "cym" to "cy",
                "jpn" to "ja",
                "eng" to "en",
                "en-US" to "en",
                "pt-BR" to "pt",
                "iw" to "he",
                "in" to "id",
                "ind" to "id",
                "ji" to "yi",
                "hrv" to "hr",
                "scr" to "hr",
                "srp" to "sr",
                "scc" to "sr",
                "bos" to "bs",
                "nob" to "nb",
                "nno" to "nn",
                "twi" to "tw",
                "cmn" to "cmn",
                "arb" to "arb",
                "hak" to "hak",
                "nan" to "nan",
                "hsn" to "hsn",
                "zh-CN" to "zh",
                "zh-Hant" to "zh",
                "ar-001" to "ar",
            )
        for ((raw, expected) in pairs) {
            assertEquals("raw=$raw", expected, normalizeFormatLanguage(raw))
            val formatLang =
                Format
                    .Builder()
                    .setLanguage(raw)
                    .build()
                    .language
            assertEquals("format.language for $raw ($formatLang)", expected, normalizeFormatLanguage(formatLang))
        }

        assertEquals("pt", normalizeFormatLanguage("pt_BR"))
        assertNull(normalizeFormatLanguage("und"))
        assertNull(normalizeFormatLanguage("unknown"))
        assertNull(normalizeFormatLanguage(""))
        assertNull(normalizeFormatLanguage("   "))
        assertNull(normalizeFormatLanguage(null))
    }

    @Test
    fun liveAudioSwitchAppliesOverrideUpdatesHudReportsAndBlocksStaleInitialTracks() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val events = mutableListOf<AppEvent>()
        val english =
            sampleAudioTrack(
                index = 1u,
                title = "English AC3 5.1",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
                isDefault = true,
            )
        val german =
            sampleAudioTrack(
                index = 2u,
                title = "German AC3 5.1",
                language = "GER",
                normalizedLanguage = "de",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
            )
        val plan =
            audioTestPlan(
                sessionId = "session-live-1",
                audioTracks = listOf(english, german),
                selectedAudioIndex = 1u,
            )

        val controller =
            PlayerController(
                context = context,
                initialPlan = plan,
                dispatch = { events.add(it) },
            )
        val detach = controller.attach()
        try {
            val englishGroup = audioGroup("audio-0", "2", MimeTypes.AUDIO_AC3, "eng", 6)
            val germanGroup = audioGroup("audio-1", "3", MimeTypes.AUDIO_AC3, "ger", 6)
            val subGroup =
                TrackGroup(
                    "sub-0",
                    Format
                        .Builder()
                        .setId("jf-sub-3")
                        .setSampleMimeType(MimeTypes.APPLICATION_SUBRIP)
                        .setLanguage("en")
                        .build(),
                )
            controller.player.trackSelectionParameters =
                controller.player.trackSelectionParameters
                    .buildUpon()
                    .setOverrideForType(TrackSelectionOverride(englishGroup, 0))
                    .setOverrideForType(TrackSelectionOverride(subGroup, 0))
                    .build()

            val tracks =
                Tracks(
                    listOf(
                        audioTrackGroup(englishGroup, supported = true, selected = true),
                        audioTrackGroup(germanGroup, supported = true, selected = false),
                    ),
                )

            controller.selectAudioTrackWithTracks(german, tracks)

            val params = controller.player.trackSelectionParameters
            assertFalse(C.TRACK_TYPE_AUDIO in params.disabledTrackTypes)
            assertEquals(listOf(0), params.overrides[germanGroup]?.trackIndices)
            assertNull(params.overrides[englishGroup])
            assertEquals(listOf(0), params.overrides[subGroup]?.trackIndices)
            assertEquals(2u, controller.hudState.selectedAudioIndex)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertEquals(
                listOf<UInt?>(2u),
                events.filterIsInstance<AppEvent.ReportPlayback>().map { it.audioStreamIndex },
            )

            events.clear()
            val allUnsupportedTracks =
                Tracks(
                    listOf(
                        audioTrackGroup(englishGroup, supported = false, selected = false),
                        audioTrackGroup(germanGroup, supported = false, selected = false),
                    ),
                )
            controller.applyInitialTracksIfNeeded(allUnsupportedTracks)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertEquals(2u, controller.hudState.selectedAudioIndex)

            controller.selectAudioTrackWithTracks(german, tracks)
            assertTrue(events.isEmpty())
        } finally {
            detach()
        }
    }

    @Test
    fun audioSwitchFallbackReloadsWithSafeAudioAndForcesTranscodeForAacAndMp3() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val englishAc3 =
            sampleAudioTrack(
                index = 1u,
                title = "English AC3 5.1",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
                isDefault = true,
            )
        val germanDts =
            sampleAudioTrack(
                index = 2u,
                title = "German DTS 5.1",
                language = "GER",
                normalizedLanguage = "de",
                codec = "DTS",
                codecKind = AudioCodec.DTS,
                channels = 6u,
            )
        val germanAac =
            sampleAudioTrack(
                index = 3u,
                title = "German AAC Stereo",
                language = "GER",
                normalizedLanguage = "de",
                codec = "AAC",
                codecKind = AudioCodec.AAC,
                channels = 2u,
            )
        val germanMp3 =
            sampleAudioTrack(
                index = 4u,
                title = "German MP3 Stereo",
                language = "GER",
                normalizedLanguage = "de",
                codec = "MP3",
                codecKind = AudioCodec.MP3,
                channels = 2u,
            )

        val dtsEvents = mutableListOf<AppEvent>()
        val dtsController =
            PlayerController(
                context = context,
                initialPlan =
                    audioTestPlan(
                        sessionId = "session-dts-fallback",
                        audioTracks = listOf(englishAc3, germanDts),
                        selectedAudioIndex = 1u,
                    ),
                dispatch = { dtsEvents.add(it) },
            )
        val detachDts = dtsController.attach()
        try {
            val tracks =
                Tracks(
                    listOf(
                        audioTrackGroup(
                            audioGroup("audio-0", "2", MimeTypes.AUDIO_AC3, "eng", 6),
                            supported = true,
                            selected = true,
                        ),
                        audioTrackGroup(
                            audioGroup("audio-1", "3", MimeTypes.AUDIO_DTS, "ger", 6),
                            supported = false,
                            selected = false,
                        ),
                    ),
                )
            dtsController.selectAudioTrackWithTracks(germanDts, tracks)

            assertEquals(1u, dtsController.hudState.selectedAudioIndex)
            val reload = dtsEvents.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(2u, reload.audioStreamIndex)
            assertEquals(1u, reload.previousAudioStreamIndex)
            assertTrue(reload.forceSafeAudio)
            assertFalse(reload.forceTranscode)

            dtsEvents.clear()
            dtsController.applyPlan(
                audioTestPlan(
                    sessionId = "session-dts-fallback-2",
                    audioTracks = listOf(englishAc3, germanDts),
                    selectedAudioIndex = 2u,
                ),
            )
            dtsController.retryPlayback()
            val retryReload = dtsEvents.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(2u, retryReload.audioStreamIndex)
            assertTrue(retryReload.forceSafeAudio)
        } finally {
            detachDts()
        }

        val aacEvents = mutableListOf<AppEvent>()
        val untaggedAac1 =
            sampleAudioTrack(
                index = 1u,
                title = null,
                language = null,
                normalizedLanguage = null,
                codec = "AAC",
                codecKind = AudioCodec.AAC,
                channels = 2u,
                isDefault = true,
            )
        val untaggedAac2 =
            sampleAudioTrack(
                index = 2u,
                title = null,
                language = null,
                normalizedLanguage = null,
                codec = "AAC",
                codecKind = AudioCodec.AAC,
                channels = 2u,
            )
        val aacController =
            PlayerController(
                context = context,
                initialPlan =
                    audioTestPlan(
                        sessionId = "session-aac-fallback",
                        audioTracks = listOf(untaggedAac1, untaggedAac2, germanAac, germanMp3),
                        selectedAudioIndex = 1u,
                    ),
                dispatch = { aacEvents.add(it) },
            )
        val detachAac = aacController.attach()
        try {
            val singleSelectedAacTracks =
                Tracks(
                    listOf(
                        audioTrackGroup(
                            audioGroup("audio-0", "2", MimeTypes.AUDIO_AAC, null, 2),
                            supported = true,
                            selected = true,
                        ),
                    ),
                )
            aacController.selectAudioTrackWithTracks(untaggedAac2, singleSelectedAacTracks)
            val alreadySelectedReload = aacEvents.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(2u, alreadySelectedReload.audioStreamIndex)
            assertEquals(1u, alreadySelectedReload.previousAudioStreamIndex)
            assertTrue(alreadySelectedReload.forceSafeAudio)
            assertTrue(alreadySelectedReload.forceTranscode)

            aacEvents.clear()
            aacController.selectAudioTrackWithTracks(germanAac, Tracks.EMPTY)
            val emptyAacReload = aacEvents.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(3u, emptyAacReload.audioStreamIndex)
            assertTrue(emptyAacReload.forceSafeAudio)
            assertTrue(emptyAacReload.forceTranscode)

            aacEvents.clear()
            aacController.selectAudioTrackWithTracks(germanMp3, Tracks.EMPTY)
            val mp3Reload = aacEvents.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(4u, mp3Reload.audioStreamIndex)
            assertTrue(mp3Reload.forceSafeAudio)
            assertTrue(mp3Reload.forceTranscode)
        } finally {
            detachAac()
        }

        val transcodeEvents = mutableListOf<AppEvent>()
        val transcodeController =
            PlayerController(
                context = context,
                initialPlan =
                    audioTestPlan(
                        sessionId = "session-transcode-switch",
                        playMethod = PlayMethod.TRANSCODE,
                        audioTracks = listOf(englishAc3, germanDts),
                        selectedAudioIndex = 1u,
                    ),
                dispatch = { transcodeEvents.add(it) },
            )
        val detachTranscode = transcodeController.attach()
        try {
            transcodeController.selectAudioTrack(germanDts)
            val transcodeReload = transcodeEvents.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(2u, transcodeReload.audioStreamIndex)
            assertFalse(transcodeReload.forceSafeAudio)
            assertFalse(transcodeReload.forceTranscode)
        } finally {
            detachTranscode()
        }
    }

    @Test
    fun initialDirectPlayAlreadySelectedAudioTrackDoesNotReload() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val events = mutableListOf<AppEvent>()
        val englishAc3 =
            sampleAudioTrack(
                index = 1u,
                title = "English AC3 5.1",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
                isDefault = true,
            )
        val germanAc3 =
            sampleAudioTrack(
                index = 2u,
                title = "German AC3 5.1",
                language = "GER",
                normalizedLanguage = "de",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
            )
        val controller =
            PlayerController(
                context = context,
                initialPlan =
                    audioTestPlan(
                        sessionId = "session-initial-selected",
                        audioTracks = listOf(englishAc3, germanAc3),
                        selectedAudioIndex = 1u,
                    ),
                dispatch = { events.add(it) },
            )
        val detach = controller.attach()
        try {
            val englishGroup = audioGroup("audio-0", "2", MimeTypes.AUDIO_AC3, "eng", 6)
            val germanGroup = audioGroup("audio-1", "3", MimeTypes.AUDIO_AC3, "ger", 6)
            val tracks =
                Tracks(
                    listOf(
                        audioTrackGroup(englishGroup, supported = true, selected = true),
                        audioTrackGroup(germanGroup, supported = true, selected = false),
                    ),
                )
            controller.applyInitialTracksIfNeeded(tracks)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            val params = controller.player.trackSelectionParameters
            assertFalse(C.TRACK_TYPE_AUDIO in params.disabledTrackTypes)
            assertEquals(listOf(0), params.overrides[englishGroup]?.trackIndices)
            assertEquals(1u, controller.hudState.selectedAudioIndex)
        } finally {
            detach()
        }
    }

    @Test
    fun multiTrackSingleGroupPreservesOrdinalsAndAppliesTrackIndexOverride() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val events = mutableListOf<AppEvent>()
        val englishSurround =
            sampleAudioTrack(
                index = 1u,
                title = "English Surround",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
                isDefault = true,
            )
        val englishStereo =
            sampleAudioTrack(
                index = 2u,
                title = "English Stereo",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "AAC",
                codecKind = AudioCodec.AAC,
                channels = 2u,
            )
        val planTracks = listOf(englishSurround, englishStereo)
        val multiGroup =
            TrackGroup(
                "audio-multi",
                Format
                    .Builder()
                    .setId("2")
                    .setSampleMimeType(MimeTypes.AUDIO_AC3)
                    .setLanguage("eng")
                    .setChannelCount(6)
                    .build(),
                Format
                    .Builder()
                    .setId("3")
                    .setSampleMimeType(MimeTypes.AUDIO_AAC)
                    .setLanguage("eng")
                    .setChannelCount(2)
                    .build(),
            )
        val tracks =
            Tracks(
                listOf(
                    Tracks.Group(
                        multiGroup,
                        true,
                        intArrayOf(C.FORMAT_HANDLED, C.FORMAT_HANDLED),
                        booleanArrayOf(true, false),
                    ),
                ),
            )

        val matched = findMatchingAudioCandidate(tracks, planTracks, englishStereo)
        assertNotNull(matched)
        assertEquals(1, matched!!.ordinal)
        assertEquals(1, matched.trackIndex)
        assertTrue(matched.isSupported)
        assertFalse(matched.isSelected)

        val controller =
            PlayerController(
                context = context,
                initialPlan =
                    audioTestPlan(
                        sessionId = "session-multi-track-group",
                        audioTracks = planTracks,
                        selectedAudioIndex = 1u,
                    ),
                dispatch = { events.add(it) },
            )
        val detach = controller.attach()
        try {
            controller.selectAudioTrackWithTracks(englishStereo, tracks)
            val params = controller.player.trackSelectionParameters
            assertFalse(C.TRACK_TYPE_AUDIO in params.disabledTrackTypes)
            assertEquals(listOf(1), params.overrides[multiGroup]?.trackIndices)
            assertEquals(2u, controller.hudState.selectedAudioIndex)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertEquals(
                listOf<UInt?>(2u),
                events.filterIsInstance<AppEvent.ReportPlayback>().map { it.audioStreamIndex },
            )
        } finally {
            detach()
        }
    }

    @Test
    fun initialDirectPlayAudioTrackUnsupportedTriggersPerTrackFallbackPreservingResumeAndSubtitles() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val events = mutableListOf<AppEvent>()
        val englishAc3 =
            sampleAudioTrack(
                index = 1u,
                title = "English AC3 5.1",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
            )
        val germanDts =
            sampleAudioTrack(
                index = 2u,
                title = "German DTS 5.1",
                language = "GER",
                normalizedLanguage = "de",
                codec = "DTS",
                codecKind = AudioCodec.DTS,
                channels = 6u,
                isDefault = true,
            )
        val frenchTrueHd =
            sampleAudioTrack(
                index = 3u,
                title = "French TrueHD 7.1",
                language = "FRE",
                normalizedLanguage = "fr",
                codec = "TRUEHD",
                codecKind = AudioCodec.TRUE_HD,
                channels = 8u,
            )
        val subTrack =
            SubtitleTrack(
                index = 4u,
                title = "English",
                language = "ENG",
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
        val subGroup =
            TrackGroup(
                "sub-0",
                Format
                    .Builder()
                    .setId("5")
                    .setSampleMimeType(MimeTypes.APPLICATION_SUBRIP)
                    .setLanguage("eng")
                    .build(),
            )
        val allAudioTracks = listOf(englishAc3, germanDts, frenchTrueHd)
        val initialPlan =
            audioTestPlan(
                sessionId = "session-initial-track-2",
                audioTracks = allAudioTracks,
                selectedAudioIndex = 2u,
                resumePositionMs = 180_000UL,
                subtitleTracks = listOf(subTrack),
                selectedSubtitle = SubtitleSelection.Track(4u),
            )
        val controller =
            PlayerController(
                context = context,
                initialPlan = initialPlan,
                dispatch = { events.add(it) },
            )
        val detach = controller.attach()
        try {
            val mixedTracks =
                Tracks(
                    listOf(
                        audioTrackGroup(
                            audioGroup("audio-0", "2", MimeTypes.AUDIO_AC3, "eng", 6),
                            supported = true,
                            selected = true,
                        ),
                        audioTrackGroup(
                            audioGroup("audio-1", "3", MimeTypes.AUDIO_DTS, "ger", 6),
                            supported = false,
                            selected = false,
                        ),
                        audioTrackGroup(
                            audioGroup("audio-2", "4", MimeTypes.AUDIO_TRUEHD, "fre", 8),
                            supported = false,
                            selected = false,
                        ),
                        Tracks.Group(
                            subGroup,
                            false,
                            intArrayOf(C.FORMAT_HANDLED),
                            booleanArrayOf(false),
                        ),
                    ),
                )

            controller.applyInitialTracksIfNeeded(mixedTracks)
            val firstReload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(2u, firstReload.audioStreamIndex)
            assertEquals(180_000L, firstReload.positionMs)
            assertTrue(firstReload.forceSafeAudio)
            assertFalse(firstReload.forceTranscode)
            assertNull(controller.player.trackSelectionParameters.overrides[subGroup])

            events.clear()
            controller.applyPlan(initialPlan.copy(playSessionId = "session-repeat-track-2"))
            controller.applyInitialTracksIfNeeded(mixedTracks)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertEquals(
                listOf(0),
                controller.player.trackSelectionParameters.overrides[subGroup]
                    ?.trackIndices,
            )

            events.clear()
            controller.applyPlan(
                audioTestPlan(
                    sessionId = "session-transcode-track-2",
                    audioTracks = allAudioTracks,
                    selectedAudioIndex = 2u,
                    playMethod = PlayMethod.TRANSCODE,
                    resumePositionMs = 185_000UL,
                ),
            )
            controller.applyPlan(
                audioTestPlan(
                    sessionId = "session-direct-track-3",
                    audioTracks = allAudioTracks,
                    selectedAudioIndex = 3u,
                    playMethod = PlayMethod.DIRECT_PLAY,
                    resumePositionMs = 185_000UL,
                    subtitleTracks = listOf(subTrack),
                    selectedSubtitle = SubtitleSelection.Track(4u),
                ),
            )
            controller.applyInitialTracksIfNeeded(mixedTracks)
            val secondTrackReload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(3u, secondTrackReload.audioStreamIndex)
            assertEquals(185_000L, secondTrackReload.positionMs)
            assertTrue(secondTrackReload.forceSafeAudio)
            assertFalse(secondTrackReload.forceTranscode)

            events.clear()
            controller.retryPlayback()
            val retryReload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(3u, retryReload.audioStreamIndex)
            assertEquals(185_000L, retryReload.positionMs)
            assertTrue(retryReload.forceSafeAudio)
        } finally {
            detach()
        }

        val allUnsupportedEvents = mutableListOf<AppEvent>()
        val germanAac =
            sampleAudioTrack(
                index = 2u,
                title = "German AAC",
                language = "GER",
                normalizedLanguage = "de",
                codec = "AAC",
                codecKind = AudioCodec.AAC,
                channels = 2u,
                isDefault = true,
            )
        val aacAllUnsupportedPlan =
            audioTestPlan(
                sessionId = "session-all-unsupported-aac",
                audioTracks = listOf(germanAac),
                selectedAudioIndex = 2u,
                resumePositionMs = 95_000UL,
                subtitleTracks = listOf(subTrack),
                selectedSubtitle = SubtitleSelection.Track(4u),
            )
        val allUnsupportedController =
            PlayerController(
                context = context,
                initialPlan = aacAllUnsupportedPlan,
                dispatch = { allUnsupportedEvents.add(it) },
            )
        val detachAllUnsupported = allUnsupportedController.attach()
        try {
            val allUnsupportedTracks =
                Tracks(
                    listOf(
                        audioTrackGroup(
                            audioGroup("audio-0", "2", MimeTypes.AUDIO_AAC, "ger", 2),
                            supported = false,
                            selected = false,
                        ),
                        Tracks.Group(
                            subGroup,
                            false,
                            intArrayOf(C.FORMAT_HANDLED),
                            booleanArrayOf(false),
                        ),
                    ),
                )
            allUnsupportedController.applyInitialTracksIfNeeded(allUnsupportedTracks)
            val reload = allUnsupportedEvents.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(2u, reload.audioStreamIndex)
            assertEquals(95_000L, reload.positionMs)
            assertTrue(reload.forceSafeAudio)
            assertTrue(reload.forceTranscode)

            allUnsupportedEvents.clear()
            allUnsupportedController.applyPlan(aacAllUnsupportedPlan.copy(playSessionId = "session-all-unsupported-aac-2"))
            allUnsupportedController.applyInitialTracksIfNeeded(allUnsupportedTracks)
            assertTrue(allUnsupportedEvents.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertEquals(
                listOf(0),
                allUnsupportedController.player.trackSelectionParameters.overrides[subGroup]
                    ?.trackIndices,
            )
        } finally {
            detachAllUnsupported()
        }
    }

    @Test
    fun selectMediaVersionNoOpsOnActiveSourceAndReloadsWithResetTracksOnDifferentSource() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val events = mutableListOf<AppEvent>()
        val version4k =
            MediaVersionOption(
                id = "src-4k",
                name = "4K HDR",
                resolution = VideoResolutionTier.Uhd4k,
                videoRange = "HDR10",
                videoCodec = "HEVC",
                container = "MKV",
                bitrateBps = 24_500_000u,
            )
        val version1080p =
            MediaVersionOption(
                id = "src-1080p",
                name = "1080p SDR",
                resolution = VideoResolutionTier.Hd1080p,
                videoRange = null,
                videoCodec = "H264",
                container = "MP4",
                bitrateBps = 8_000_000u,
            )
        val subTrack =
            SubtitleTrack(
                index = 5u,
                title = "English",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "SRT",
                codecKind = SubtitleCodec.SRT,
                mimeType = MimeTypes.APPLICATION_SUBRIP,
                url = null,
                isDefault = false,
                isForced = false,
                isText = true,
                directPlaySupported = true,
                delivery = SubtitleDelivery.EMBEDDED,
            )
        val initialPlan =
            audioTestPlan(
                sessionId = "session-version-1",
                audioTracks =
                    listOf(
                        sampleAudioTrack(
                            index = 2u,
                            title = "English",
                            language = "ENG",
                            normalizedLanguage = "en",
                            codec = "EAC3",
                            codecKind = AudioCodec.EAC3,
                            channels = 6u,
                            isDefault = true,
                        ),
                    ),
                selectedAudioIndex = 2u,
                resumePositionMs = 95_000UL,
                subtitleTracks = listOf(subTrack),
                selectedSubtitle = SubtitleSelection.Track(5u),
            ).copy(
                mediaSourceId = "src-4k",
                maxBitrateBps = 20_000_000u,
                mediaVersions = listOf(version4k, version1080p),
            )
        val controller =
            PlayerController(
                context = context,
                initialPlan = initialPlan,
                dispatch = { events.add(it) },
            )
        val detach = controller.attach()
        try {
            controller.openPicker(PlayerPicker.Quality)
            assertEquals(PlayerPicker.Quality, controller.hudState.activePicker)

            controller.selectMediaVersion(version4k)
            assertNull(controller.hudState.activePicker)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())

            controller.openPicker(PlayerPicker.Quality)
            controller.selectMediaVersion(version1080p)
            assertNull(controller.hudState.activePicker)

            val reload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals("src-1080p", reload.mediaSourceId)
            assertEquals(95_000L, reload.positionMs)
            assertEquals(20_000_000u, reload.maxBitrateBps)
            assertNull(reload.audioStreamIndex)
            assertNull(reload.subtitleSelection)
            assertFalse(reload.persistBitrate)
            assertEquals(2u, reload.previousAudioStreamIndex)
            assertEquals(SubtitleSelection.Track(5u), reload.previousSubtitleSelection)
        } finally {
            detach()
        }
    }

    @Test
    fun selectMediaVersionGuardsReloadingPreservesFallbackOnFailureAndResetsOnNewSource() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val events = mutableListOf<AppEvent>()
        val version4k =
            MediaVersionOption(
                id = "src-4k",
                name = "4K HDR",
                resolution = VideoResolutionTier.Uhd4k,
                videoRange = "HDR10",
                videoCodec = "HEVC",
                container = "MKV",
                bitrateBps = 24_500_000u,
            )
        val version1080p =
            MediaVersionOption(
                id = "src-1080p",
                name = "1080p SDR",
                resolution = VideoResolutionTier.Hd1080p,
                videoRange = null,
                videoCodec = "H264",
                container = "MP4",
                bitrateBps = 8_000_000u,
            )
        val dtsTrack =
            sampleAudioTrack(
                index = 2u,
                title = "English DTS",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "DTS",
                codecKind = AudioCodec.DTS,
                channels = 6u,
                isDefault = true,
            )
        val initialPlan =
            audioTestPlan(
                sessionId = "session-fallback-v1",
                audioTracks = listOf(dtsTrack),
                selectedAudioIndex = 2u,
                resumePositionMs = 60_000UL,
            ).copy(
                mediaSourceId = "src-4k",
                mediaVersions = listOf(version4k, version1080p),
            )
        val controller =
            PlayerController(
                context = context,
                initialPlan = initialPlan,
                dispatch = { events.add(it) },
            )
        val detach = controller.attach()
        try {
            val unsupportedDtsGroup = audioGroup("g-dts", "2", MimeTypes.AUDIO_DTS, "en", 6)
            controller.applyInitialTracksIfNeeded(
                Tracks(listOf(audioTrackGroup(unsupportedDtsGroup, supported = false, selected = false))),
            )
            val initialFallback = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertTrue(initialFallback.forceSafeAudio)

            events.clear()
            controller.setReloading(true)
            controller.openPicker(PlayerPicker.Quality)
            controller.selectMediaVersion(version1080p)
            assertNull(controller.hudState.activePicker)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())

            controller.setReloading(false)
            controller.selectMediaVersion(version1080p)
            val versionReload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals("src-1080p", versionReload.mediaSourceId)
            assertNull(versionReload.audioStreamIndex)
            assertNull(versionReload.subtitleSelection)

            events.clear()
            controller.retryPlayback()
            val retryAfterFailedSwitch = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals("src-4k", retryAfterFailedSwitch.mediaSourceId)
            assertTrue(retryAfterFailedSwitch.forceSafeAudio)

            val aacTrack =
                sampleAudioTrack(
                    index = 2u,
                    title = "English AAC",
                    language = "ENG",
                    normalizedLanguage = "en",
                    codec = "AAC",
                    codecKind = AudioCodec.AAC,
                    channels = 2u,
                    isDefault = true,
                )
            val switchedPlan =
                audioTestPlan(
                    sessionId = "session-fallback-v2",
                    audioTracks = listOf(aacTrack),
                    selectedAudioIndex = 2u,
                    resumePositionMs = 60_000UL,
                ).copy(
                    mediaSourceId = "src-1080p",
                    streamUrl = "http://127.0.0.1:1/video-1080p.mp4",
                    mediaVersions = listOf(version4k, version1080p),
                )
            events.clear()
            controller.applyPlan(switchedPlan)

            controller.retryPlayback()
            val retryOnNewSource = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals("src-1080p", retryOnNewSource.mediaSourceId)
            assertFalse(retryOnNewSource.forceSafeAudio)

            val newAacGroup = audioGroup("g-aac", "2", MimeTypes.AUDIO_AAC, "en", 2)
            controller.applyInitialTracksIfNeeded(
                Tracks(listOf(audioTrackGroup(newAacGroup, supported = true, selected = false))),
            )
            assertEquals(
                listOf(0),
                controller.player.trackSelectionParameters.overrides[newAacGroup]
                    ?.trackIndices,
            )
        } finally {
            detach()
        }
    }
}

@OptIn(UnstableApi::class)
private fun audioGroup(
    groupId: String,
    formatId: String,
    mimeType: String,
    language: String?,
    channels: Int,
): TrackGroup =
    TrackGroup(
        groupId,
        Format
            .Builder()
            .setId(formatId)
            .setSampleMimeType(mimeType)
            .setLanguage(language)
            .setChannelCount(channels)
            .build(),
    )

@OptIn(UnstableApi::class)
private fun audioTrackGroup(
    group: TrackGroup,
    supported: Boolean,
    selected: Boolean,
): Tracks.Group =
    Tracks.Group(
        group,
        false,
        intArrayOf(if (supported) C.FORMAT_HANDLED else C.FORMAT_UNSUPPORTED_SUBTYPE),
        booleanArrayOf(selected),
    )

private fun sampleAudioTrack(
    index: UInt,
    title: String?,
    language: String?,
    normalizedLanguage: String?,
    codec: String?,
    codecKind: AudioCodec?,
    channels: UInt?,
    isDefault: Boolean = false,
): AudioTrack =
    AudioTrack(
        index = index,
        title = title,
        language = language,
        normalizedLanguage = normalizedLanguage,
        codec = codec,
        codecKind = codecKind,
        channels = channels,
        channelLayout = null,
        isDefault = isDefault,
    )

private fun audioTestPlan(
    sessionId: String,
    audioTracks: List<AudioTrack>,
    selectedAudioIndex: UInt?,
    playMethod: PlayMethod = PlayMethod.DIRECT_PLAY,
    resumePositionMs: ULong = 0UL,
    subtitleTracks: List<SubtitleTrack> = emptyList(),
    selectedSubtitle: SubtitleSelection = SubtitleSelection.Off,
): PlaybackPlan =
    PlaybackPlan(
        itemId = "mov-audio",
        mediaSourceId = "src-audio",
        playSessionId = sessionId,
        title = "Audio Test",
        subtitle = null,
        streamUrl =
            if (playMethod == PlayMethod.TRANSCODE) {
                "http://127.0.0.1:1/master.m3u8"
            } else {
                "http://127.0.0.1:1/video.mkv"
            },
        authHeader = "MediaBrowser Token=\"test\"",
        playMethod = playMethod,
        isHls = playMethod == PlayMethod.TRANSCODE,
        resumePositionMs = resumePositionMs,
        durationMs = 600_000UL,
        audioTracks = audioTracks,
        subtitleTracks = subtitleTracks,
        previousEpisode = null,
        nextEpisode = null,
        selectedAudioIndex = selectedAudioIndex,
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
                audioCodec = "AC3",
                audioChannels = 6u,
                audioLanguage = "ENG",
            ),
        trickplay = null,
        chapters = emptyList(),
        segments = emptyList(),
    )
