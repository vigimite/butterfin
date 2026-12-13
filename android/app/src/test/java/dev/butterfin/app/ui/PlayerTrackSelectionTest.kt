package dev.butterfin.app.ui

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.audioTracksGroup
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.testAudioTrack
import dev.butterfin.app.testMediaVersions
import dev.butterfin.app.testPlaybackPlan
import dev.butterfin.app.testSubtitleTrack
import dev.butterfin.app.textTracksGroup
import dev.butterfin.app.tracksOf
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.player.PlayerPicker
import dev.butterfin.app.ui.player.findMatchingAudioCandidate
import dev.butterfin.app.ui.player.normalizeFormatLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.butterfin_core.AudioCodec
import uniffi.butterfin_core.PlaybackMode
import uniffi.butterfin_core.SubtitleSelection

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayerTrackSelectionTest {
    @Test
    fun unsupportedLanguageHardVetoReturnsNullInsteadOfMatchingDifferentLanguage() {
        val englishAc3 =
            testAudioTrack(
                index = 1u,
                title = "English Dolby Digital 5.1",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
                isDefault = true,
            )
        val germanDts =
            testAudioTrack(
                index = 2u,
                title = "German DTS 5.1",
                language = "GER",
                normalizedLanguage = "de",
                codec = "DTS",
                codecKind = AudioCodec.DTS,
                channels = 6u,
            )
        val germanAc3 =
            testAudioTrack(
                index = 2u,
                title = "German Dolby Digital 5.1",
                language = "GER",
                normalizedLanguage = "de",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
            )

        val englishGroup =
            audioTracksGroup(
                "audio-0",
                audioFormat("2", MimeTypes.AUDIO_AC3, "eng", 6),
                selected = booleanArrayOf(true),
            )
        val unsupportedGermanDtsGroup =
            audioTracksGroup(
                "audio-1",
                audioFormat("3", MimeTypes.AUDIO_DTS, "ger", 6),
                support = intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE),
            )
        assertNull(
            findMatchingAudioCandidate(
                tracks = tracksOf(englishGroup, unsupportedGermanDtsGroup),
                planTracks = listOf(englishAc3, germanDts),
                target = germanDts,
            ),
        )

        val unsupportedGermanAc3Group =
            audioTracksGroup(
                "audio-1",
                audioFormat("3", MimeTypes.AUDIO_AC3, "ger", 6),
                support = intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE),
            )
        assertNull(
            findMatchingAudioCandidate(
                tracks = tracksOf(englishGroup, unsupportedGermanAc3Group),
                planTracks = listOf(englishAc3, germanAc3),
                target = germanAc3,
            ),
        )

        assertNull(
            findMatchingAudioCandidate(
                tracks = tracksOf(englishGroup),
                planTracks = listOf(englishAc3, germanAc3),
                target = germanAc3,
            ),
        )

        val mismatchedLangOrdinalTracks =
            tracksOf(
                audioTracksGroup(
                    "audio-0",
                    audioFormat("2", MimeTypes.AUDIO_AC3, "fre", 2),
                    selected = booleanArrayOf(true),
                ),
                audioTracksGroup("audio-1", audioFormat("3", MimeTypes.AUDIO_AC3, "spa", 2)),
            )
        assertNull(
            findMatchingAudioCandidate(
                tracks = mismatchedLangOrdinalTracks,
                planTracks = listOf(englishAc3, germanDts),
                target = germanDts,
            ),
        )

        val bothSupportedTracks =
            tracksOf(
                englishGroup,
                audioTracksGroup("audio-1", audioFormat("3", MimeTypes.AUDIO_AC3, "ger", 6)),
            )
        val matched =
            requireNotNull(
                findMatchingAudioCandidate(
                    tracks = bothSupportedTracks,
                    planTracks = listOf(englishAc3, germanAc3),
                    target = germanAc3,
                ),
            )
        assertEquals(1, matched.ordinal)
        assertEquals("3", matched.format.id)
        assertTrue(matched.isSupported)
        assertFalse(matched.isSelected)
    }

    @Test
    fun mkvOffByOneFormatIdsPreserveContainerOrdinalsAcrossIdenticalUntaggedAndMixedTracks() {
        val englishMain = testAudioTrack(index = 1u, title = "English Stereo", isDefault = true)
        val englishCommentary = testAudioTrack(index = 2u, title = "English Commentary")
        val identicalTracks =
            tracksOf(
                audioTracksGroup(
                    "audio-0",
                    audioFormat("2", MimeTypes.AUDIO_AAC, "eng", 2),
                    selected = booleanArrayOf(true),
                ),
                audioTracksGroup("audio-1", audioFormat("3", MimeTypes.AUDIO_AAC, "eng", 2)),
            )
        val matchedCommentary =
            requireNotNull(
                findMatchingAudioCandidate(
                    tracks = identicalTracks,
                    planTracks = listOf(englishMain, englishCommentary),
                    target = englishCommentary,
                ),
            )
        assertEquals(1, matchedCommentary.ordinal)
        assertEquals("3", matchedCommentary.format.id)

        val untagged1 = testAudioTrack(index = 1u, title = null, language = null, normalizedLanguage = null)
        val untagged2 = testAudioTrack(index = 2u, title = null, language = null, normalizedLanguage = null)
        val untaggedTracks =
            tracksOf(
                audioTracksGroup(
                    "audio-0",
                    audioFormat("2", MimeTypes.AUDIO_AAC, null, 2),
                    selected = booleanArrayOf(true),
                ),
                audioTracksGroup("audio-1", audioFormat("3", MimeTypes.AUDIO_AAC, null, 2)),
            )
        val matchedUntagged2 =
            requireNotNull(
                findMatchingAudioCandidate(
                    tracks = untaggedTracks,
                    planTracks = listOf(untagged1, untagged2),
                    target = untagged2,
                ),
            )
        assertEquals(1, matchedUntagged2.ordinal)
        assertEquals("3", matchedUntagged2.format.id)

        val trueHd =
            testAudioTrack(
                index = 1u,
                title = "English TrueHD 7.1",
                codec = "TRUEHD",
                codecKind = AudioCodec.TRUE_HD,
                channels = 8u,
                isDefault = true,
            )
        val ac3Main =
            testAudioTrack(
                index = 2u,
                title = "English AC3 5.1",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
            )
        val ac3Commentary =
            testAudioTrack(
                index = 3u,
                title = "English Commentary",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
            )
        val mixedPlanTracks = listOf(trueHd, ac3Main, ac3Commentary)
        val mixedTracks =
            tracksOf(
                audioTracksGroup(
                    "audio-0",
                    audioFormat("2", MimeTypes.AUDIO_TRUEHD, "eng", 8),
                    support = intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE),
                ),
                audioTracksGroup(
                    "audio-1",
                    audioFormat("3", MimeTypes.AUDIO_AC3, "eng", 6),
                    selected = booleanArrayOf(true),
                ),
                audioTracksGroup("audio-2", audioFormat("4", MimeTypes.AUDIO_AC3, "eng", 6)),
            )
        assertNull(findMatchingAudioCandidate(mixedTracks, mixedPlanTracks, trueHd))

        val matchedMain = requireNotNull(findMatchingAudioCandidate(mixedTracks, mixedPlanTracks, ac3Main))
        assertEquals(1, matchedMain.ordinal)
        assertEquals("3", matchedMain.format.id)
        assertTrue(matchedMain.isSelected)

        val matchedMixedCommentary =
            requireNotNull(findMatchingAudioCandidate(mixedTracks, mixedPlanTracks, ac3Commentary))
        assertEquals(2, matchedMixedCommentary.ordinal)
        assertEquals("4", matchedMixedCommentary.format.id)
        assertTrue(matchedMixedCommentary.isSupported)
        assertFalse(matchedMixedCommentary.isSelected)

        val untaggedSupported =
            testAudioTrack(
                index = 1u,
                title = null,
                language = null,
                normalizedLanguage = null,
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
            )
        val untaggedUnsupported =
            testAudioTrack(
                index = 2u,
                title = null,
                language = null,
                normalizedLanguage = null,
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
            )
        val untaggedMixedTracks =
            tracksOf(
                audioTracksGroup(
                    "u-0",
                    audioFormat("2", MimeTypes.AUDIO_AC3, null, 6),
                    selected = booleanArrayOf(true),
                ),
                audioTracksGroup(
                    "u-1",
                    audioFormat("3", MimeTypes.AUDIO_AC3, null, 6),
                    support = intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE),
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
                "fre" to "fr",
                "cze" to "cs",
                "rum" to "ro",
                "mol" to "ro",
                "iw" to "he",
                "in" to "id",
                "ji" to "yi",
                "cmn" to "cmn",
                "arb" to "arb",
                "hrv" to "hr",
                "nob" to "nb",
                "en-US" to "en",
                "zh-Hant" to "zh",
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
            testAudioTrack(
                index = 1u,
                title = "English AC3 5.1",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
                isDefault = true,
            )
        val german =
            testAudioTrack(
                index = 2u,
                title = "German AC3 5.1",
                language = "GER",
                normalizedLanguage = "de",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
            )
        val plan =
            testPlaybackPlan(
                playSessionId = "session-live-1",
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
            val englishTrackGroup =
                audioTracksGroup(
                    "audio-0",
                    audioFormat("2", MimeTypes.AUDIO_AC3, "eng", 6),
                    selected = booleanArrayOf(true),
                )
            val germanTrackGroup = audioTracksGroup("audio-1", audioFormat("3", MimeTypes.AUDIO_AC3, "ger", 6))
            val englishGroup = englishTrackGroup.mediaTrackGroup
            val germanGroup = germanTrackGroup.mediaTrackGroup
            val subGroup =
                textTracksGroup(
                    id = "jf-sub-3",
                    mimeType = MimeTypes.APPLICATION_SUBRIP,
                    language = "en",
                    groupId = "sub-0",
                ).mediaTrackGroup
            val tracks = tracksOf(englishTrackGroup, germanTrackGroup)

            controller.onTracksAvailable(tracks)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            val initialParams = controller.player.trackSelectionParameters
            assertFalse(C.TRACK_TYPE_AUDIO in initialParams.disabledTrackTypes)
            assertEquals(listOf(0), initialParams.overrides[englishGroup]?.trackIndices)
            assertEquals(1u, controller.hudState.selectedAudioIndex)

            controller.player.trackSelectionParameters =
                controller.player.trackSelectionParameters
                    .buildUpon()
                    .setOverrideForType(TrackSelectionOverride(subGroup, 0))
                    .build()

            events.clear()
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
                tracksOf(
                    audioTracksGroup(
                        "audio-0",
                        audioFormat("2", MimeTypes.AUDIO_AC3, "eng", 6),
                        support = intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE),
                    ),
                    audioTracksGroup(
                        "audio-1",
                        audioFormat("3", MimeTypes.AUDIO_AC3, "ger", 6),
                        support = intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE),
                    ),
                )
            controller.onTracksAvailable(allUnsupportedTracks)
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
            testAudioTrack(
                index = 1u,
                title = "English AC3 5.1",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
                isDefault = true,
            )
        val germanDts =
            testAudioTrack(
                index = 2u,
                title = "German DTS 5.1",
                language = "GER",
                normalizedLanguage = "de",
                codec = "DTS",
                codecKind = AudioCodec.DTS,
                channels = 6u,
            )
        val germanAac =
            testAudioTrack(
                index = 3u,
                title = "German AAC Stereo",
                language = "GER",
                normalizedLanguage = "de",
            )
        val germanMp3 =
            testAudioTrack(
                index = 4u,
                title = "German MP3 Stereo",
                language = "GER",
                normalizedLanguage = "de",
                codec = "MP3",
                codecKind = AudioCodec.MP3,
            )

        val dtsEvents = mutableListOf<AppEvent>()
        val dtsController =
            PlayerController(
                context = context,
                initialPlan =
                    testPlaybackPlan(
                        playSessionId = "session-dts-fallback",
                        audioTracks = listOf(englishAc3, germanDts),
                        selectedAudioIndex = 1u,
                    ),
                dispatch = { dtsEvents.add(it) },
            )
        val detachDts = dtsController.attach()
        try {
            val tracks =
                tracksOf(
                    audioTracksGroup(
                        "audio-0",
                        audioFormat("2", MimeTypes.AUDIO_AC3, "eng", 6),
                        selected = booleanArrayOf(true),
                    ),
                    audioTracksGroup(
                        "audio-1",
                        audioFormat("3", MimeTypes.AUDIO_DTS, "ger", 6),
                        support = intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE),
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
                testPlaybackPlan(
                    playSessionId = "session-dts-fallback-2",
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
            testAudioTrack(
                index = 1u,
                title = null,
                language = null,
                normalizedLanguage = null,
                isDefault = true,
            )
        val untaggedAac2 = testAudioTrack(index = 2u, title = null, language = null, normalizedLanguage = null)
        val aacController =
            PlayerController(
                context = context,
                initialPlan =
                    testPlaybackPlan(
                        playSessionId = "session-aac-fallback",
                        audioTracks = listOf(untaggedAac1, untaggedAac2, germanAac, germanMp3),
                        selectedAudioIndex = 1u,
                    ),
                dispatch = { aacEvents.add(it) },
            )
        val detachAac = aacController.attach()
        try {
            val singleSelectedAacTracks =
                tracksOf(
                    audioTracksGroup(
                        "audio-0",
                        audioFormat("2", MimeTypes.AUDIO_AAC, null, 2),
                        selected = booleanArrayOf(true),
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
                    testPlaybackPlan(
                        playSessionId = "session-transcode-switch",
                        streamUrl = "http://127.0.0.1:1/master.m3u8",
                        mode = PlaybackMode.OnlineTranscode(isHls = true),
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
    fun multiTrackSingleGroupPreservesOrdinalsAndAppliesTrackIndexOverride() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val events = mutableListOf<AppEvent>()
        val englishSurround =
            testAudioTrack(
                index = 1u,
                title = "English Surround",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
                isDefault = true,
            )
        val englishStereo = testAudioTrack(index = 2u, title = "English Stereo")
        val planTracks = listOf(englishSurround, englishStereo)
        val multiTrackGroup =
            audioTracksGroup(
                "audio-multi",
                audioFormat("2", MimeTypes.AUDIO_AC3, "eng", 6),
                audioFormat("3", MimeTypes.AUDIO_AAC, "eng", 2),
                selected = booleanArrayOf(true, false),
            )
        val multiGroup = multiTrackGroup.mediaTrackGroup
        val tracks = tracksOf(multiTrackGroup)

        val matched = requireNotNull(findMatchingAudioCandidate(tracks, planTracks, englishStereo))
        assertEquals(1, matched.ordinal)
        assertEquals(1, matched.trackIndex)
        assertTrue(matched.isSupported)
        assertFalse(matched.isSelected)

        val controller =
            PlayerController(
                context = context,
                initialPlan =
                    testPlaybackPlan(
                        playSessionId = "session-multi-track-group",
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
            testAudioTrack(
                index = 1u,
                title = "English AC3 5.1",
                codec = "AC3",
                codecKind = AudioCodec.AC3,
                channels = 6u,
            )
        val germanDts =
            testAudioTrack(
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
            testAudioTrack(
                index = 3u,
                title = "French TrueHD 7.1",
                language = "FRE",
                normalizedLanguage = "fr",
                codec = "TRUEHD",
                codecKind = AudioCodec.TRUE_HD,
                channels = 8u,
            )
        val subTrack = testSubtitleTrack(index = 4u)
        val subTrackGroup =
            textTracksGroup(
                id = "5",
                mimeType = MimeTypes.APPLICATION_SUBRIP,
                language = "eng",
                groupId = "sub-0",
            )
        val subGroup = subTrackGroup.mediaTrackGroup
        val allAudioTracks = listOf(englishAc3, germanDts, frenchTrueHd)
        val initialPlan =
            testPlaybackPlan(
                playSessionId = "session-initial-track-2",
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
                tracksOf(
                    audioTracksGroup(
                        "audio-0",
                        audioFormat("2", MimeTypes.AUDIO_AC3, "eng", 6),
                        selected = booleanArrayOf(true),
                    ),
                    audioTracksGroup(
                        "audio-1",
                        audioFormat("3", MimeTypes.AUDIO_DTS, "ger", 6),
                        support = intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE),
                    ),
                    audioTracksGroup(
                        "audio-2",
                        audioFormat("4", MimeTypes.AUDIO_TRUEHD, "fre", 8),
                        support = intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE),
                    ),
                    subTrackGroup,
                )

            controller.onTracksAvailable(mixedTracks)
            val firstReload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(2u, firstReload.audioStreamIndex)
            assertEquals(180_000L, firstReload.positionMs)
            assertTrue(firstReload.forceSafeAudio)
            assertFalse(firstReload.forceTranscode)
            assertNull(controller.player.trackSelectionParameters.overrides[subGroup])

            events.clear()
            controller.applyPlan(initialPlan.copy(playSessionId = "session-repeat-track-2"))
            controller.onTracksAvailable(mixedTracks)
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            assertEquals(
                listOf(0),
                controller.player.trackSelectionParameters.overrides[subGroup]
                    ?.trackIndices,
            )

            events.clear()
            controller.applyPlan(
                testPlaybackPlan(
                    playSessionId = "session-transcode-track-2",
                    streamUrl = "http://127.0.0.1:1/master.m3u8",
                    mode = PlaybackMode.OnlineTranscode(isHls = true),
                    audioTracks = allAudioTracks,
                    selectedAudioIndex = 2u,
                    resumePositionMs = 185_000UL,
                ),
            )
            controller.applyPlan(
                testPlaybackPlan(
                    playSessionId = "session-direct-track-3",
                    audioTracks = allAudioTracks,
                    selectedAudioIndex = 3u,
                    resumePositionMs = 185_000UL,
                    subtitleTracks = listOf(subTrack),
                    selectedSubtitle = SubtitleSelection.Track(4u),
                ),
            )
            controller.onTracksAvailable(mixedTracks)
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
            testAudioTrack(
                index = 2u,
                title = "German AAC",
                language = "GER",
                normalizedLanguage = "de",
                isDefault = true,
            )
        val aacAllUnsupportedPlan =
            testPlaybackPlan(
                playSessionId = "session-all-unsupported-aac",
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
                tracksOf(
                    audioTracksGroup(
                        "audio-0",
                        audioFormat("2", MimeTypes.AUDIO_AAC, "ger", 2),
                        support = intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE),
                    ),
                    subTrackGroup,
                )
            allUnsupportedController.onTracksAvailable(allUnsupportedTracks)
            val reload = allUnsupportedEvents.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals(2u, reload.audioStreamIndex)
            assertEquals(95_000L, reload.positionMs)
            assertTrue(reload.forceSafeAudio)
            assertTrue(reload.forceTranscode)

            allUnsupportedEvents.clear()
            allUnsupportedController.applyPlan(aacAllUnsupportedPlan.copy(playSessionId = "session-all-unsupported-aac-2"))
            allUnsupportedController.onTracksAvailable(allUnsupportedTracks)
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
    fun selectMediaVersionNoOpsOnActiveGuardsReloadingResetsTracksAndClearsFallbackOnNewSource() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val events = mutableListOf<AppEvent>()
        val versions = testMediaVersions()
        val version4k = versions[0]
        val version1080p = versions[1]
        val dtsTrack =
            testAudioTrack(
                index = 2u,
                title = "English DTS",
                codec = "DTS",
                codecKind = AudioCodec.DTS,
                channels = 6u,
                isDefault = true,
            )
        val subTrack = testSubtitleTrack(index = 5u, mimeType = MimeTypes.APPLICATION_SUBRIP)
        val initialPlan =
            testPlaybackPlan(
                mediaSourceId = "src-4k",
                playSessionId = "session-version-1",
                audioTracks = listOf(dtsTrack),
                selectedAudioIndex = 2u,
                resumePositionMs = 95_000UL,
                subtitleTracks = listOf(subTrack),
                selectedSubtitle = SubtitleSelection.Track(5u),
                maxBitrateBps = 20_000_000u,
                mediaVersions = versions,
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

            controller.onTracksAvailable(
                tracksOf(
                    audioTracksGroup(
                        "g-dts",
                        audioFormat("2", MimeTypes.AUDIO_DTS, "en", 6),
                        support = intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE),
                    ),
                ),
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
            controller.openPicker(PlayerPicker.Quality)
            controller.selectMediaVersion(version1080p)
            assertNull(controller.hudState.activePicker)
            val versionReload = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals("src-1080p", versionReload.mediaSourceId)
            assertEquals(95_000L, versionReload.positionMs)
            assertEquals(20_000_000u, versionReload.maxBitrateBps)
            assertNull(versionReload.audioStreamIndex)
            assertNull(versionReload.subtitleSelection)
            assertFalse(versionReload.persistBitrate)
            assertEquals(2u, versionReload.previousAudioStreamIndex)
            assertEquals(SubtitleSelection.Track(5u), versionReload.previousSubtitleSelection)

            events.clear()
            controller.retryPlayback()
            val retryAfterFailedSwitch = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals("src-4k", retryAfterFailedSwitch.mediaSourceId)
            assertTrue(retryAfterFailedSwitch.forceSafeAudio)

            val aacTrack = testAudioTrack(index = 2u, title = "English AAC", isDefault = true)
            val switchedPlan =
                testPlaybackPlan(
                    mediaSourceId = "src-1080p",
                    playSessionId = "session-version-2",
                    streamUrl = "http://127.0.0.1:1/video-1080p.mp4",
                    audioTracks = listOf(aacTrack),
                    selectedAudioIndex = 2u,
                    resumePositionMs = 95_000UL,
                    mediaVersions = versions,
                )
            events.clear()
            controller.applyPlan(switchedPlan)

            controller.retryPlayback()
            val retryOnNewSource = events.filterIsInstance<AppEvent.ReloadPlayback>().single()
            assertEquals("src-1080p", retryOnNewSource.mediaSourceId)
            assertFalse(retryOnNewSource.forceSafeAudio)

            val newAacTrackGroup = audioTracksGroup("g-aac", audioFormat("2", MimeTypes.AUDIO_AAC, "en", 2))
            controller.onTracksAvailable(tracksOf(newAacTrackGroup))
            assertEquals(
                listOf(0),
                controller.player.trackSelectionParameters.overrides[newAacTrackGroup.mediaTrackGroup]
                    ?.trackIndices,
            )
        } finally {
            detach()
        }
    }
}

@OptIn(UnstableApi::class)
private fun audioFormat(
    id: String,
    mimeType: String,
    language: String?,
    channels: Int,
): Format =
    Format
        .Builder()
        .setId(id)
        .setSampleMimeType(mimeType)
        .setLanguage(language)
        .setChannelCount(channels)
        .build()
