package dev.butterfin.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import dev.butterfin.app.R
import dev.butterfin.app.downloads.DownloadTransferMetrics
import dev.butterfin.app.downloads.DownloadsState
import dev.butterfin.app.downloads.formatBytesCompact
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DetailState
import dev.butterfin.app.state.DownloadSheetState
import dev.butterfin.app.state.ItemContextMenu
import dev.butterfin.app.ui.mobile.DownloadsStateHolder
import dev.butterfin.app.ui.mobile.LocalDownloadsStateHolder
import dev.butterfin.app.ui.mobile.MOBILE_DETAIL_MORE_BUTTON_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_DOWNLOADS_LIST_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_DOWNLOAD_BURN_IN_ROW_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_DOWNLOAD_CONFIRM_BUTTON_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_DOWNLOAD_DELETE_TAG_PREFIX
import dev.butterfin.app.ui.mobile.MOBILE_DOWNLOAD_MOVE_DOWN_TAG_PREFIX
import dev.butterfin.app.ui.mobile.MOBILE_DOWNLOAD_MOVE_UP_TAG_PREFIX
import dev.butterfin.app.ui.mobile.MOBILE_DOWNLOAD_SHEET_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_DOWNLOAD_STEPPER_DECREASE_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_DOWNLOAD_STEPPER_INCREASE_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_DOWNLOAD_WARNING_TEST_TAG
import dev.butterfin.app.ui.mobile.MobileContextMenuOverlay
import dev.butterfin.app.ui.mobile.MobileDetailScreen
import dev.butterfin.app.ui.mobile.MobileDownloadBottomSheet
import dev.butterfin.app.ui.mobile.MobileDownloadsScreen
import dev.butterfin.app.ui.mobile.aggregateBatchQualityOptions
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.DETAIL_SUBTITLES_BUTTON_TEST_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.butterfin_core.AudioCodec
import uniffi.butterfin_core.AudioTrack
import uniffi.butterfin_core.DownloadBatchEpisode
import uniffi.butterfin_core.DownloadCompatibilityWarning
import uniffi.butterfin_core.DownloadDeleteScope
import uniffi.butterfin_core.DownloadItem
import uniffi.butterfin_core.DownloadPrepareResult
import uniffi.butterfin_core.DownloadQuality
import uniffi.butterfin_core.DownloadQualityOption
import uniffi.butterfin_core.DownloadStatus
import uniffi.butterfin_core.DownloadTarget
import uniffi.butterfin_core.EnqueueDownloadRequest
import uniffi.butterfin_core.ItemDetail
import uniffi.butterfin_core.ItemMetadata
import uniffi.butterfin_core.ItemSubtitle
import uniffi.butterfin_core.MediaBadges
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.PlaybackPreference
import uniffi.butterfin_core.SubtitleCodec
import uniffi.butterfin_core.SubtitleDelivery
import uniffi.butterfin_core.SubtitleTrack

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h915dp-port-xhdpi")
class MobileDownloadsUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun aggregateBatchQualityOptionsHandlesHeterogeneousTiersFallbackBytesAndWarnings() {
        assertEquals(emptyList<DownloadQualityOption>(), aggregateBatchQualityOptions(emptyList()))

        val warn = DownloadCompatibilityWarning.UNSUPPORTED_AUDIO
        val ep1 =
            batchEp("ep-1", opt(DownloadQuality.ORIGINAL, 1_000_000_000uL, true, warn), opt(DownloadQuality.BALANCED720P, 400_000_000uL))
        val ep2 =
            batchEp(
                "ep-2",
                opt(DownloadQuality.ORIGINAL, 2_000_000_000uL, true),
                opt(DownloadQuality.HIGH1080P, 1_200_000_000uL),
                opt(DownloadQuality.BALANCED720P, 600_000_000uL),
            )
        val ep3 = batchEp("ep-3", opt(DownloadQuality.ORIGINAL, null), opt(DownloadQuality.BALANCED720P, 500_000_000uL))

        assertEquals(
            listOf(
                opt(DownloadQuality.ORIGINAL, 3_000_000_000uL, false, warn),
                opt(DownloadQuality.HIGH1080P, 2_200_000_000uL, false, warn),
                opt(DownloadQuality.BALANCED720P, 1_500_000_000uL),
            ),
            aggregateBatchQualityOptions(listOf(ep1, ep2, ep3)),
        )
    }

    @Test
    fun singleDownloadSheetEnforcesSpaceEnqueueRetryAndTargetGuards() {
        val events = mutableListOf<AppEvent>()
        val target = DownloadTarget.SingleItem("mov-1", "src-1")
        val pgs1 =
            SubtitleTrack(
                5u,
                "Undefined - PGSSUB",
                null,
                null,
                "PGSSUB",
                SubtitleCodec.PGS,
                null,
                null,
                false,
                false,
                false,
                true,
                SubtitleDelivery.EMBEDDED,
            )
        val pgs2 = pgs1.copy(index = 6u)
        val prepare =
            DownloadPrepareResult.Single(
                itemId = "mov-1",
                title = "Dune: Part Two",
                selectedMediaSourceId = "src-1",
                audioTracks =
                    listOf(
                        AudioTrack(1u, "English", "eng", "en", "DTS", AudioCodec.DTS, 6u, "5.1", true),
                        AudioTrack(2u, "Japanese", "jpn", "ja", "AAC", AudioCodec.AAC, 2u, "stereo", false),
                    ),
                defaultAudioStreamIndex = 1u,
                textSubtitleCount = 4u,
                imageSubtitleTracks = listOf(pgs1, pgs2),
                qualityOptions =
                    listOf(
                        opt(DownloadQuality.ORIGINAL, 18_000_000_000uL, true, DownloadCompatibilityWarning.UNSUPPORTED_AUDIO),
                        opt(DownloadQuality.BALANCED720P, 1_700_000_000uL),
                        opt(DownloadQuality.DATA_SAVER480P, null),
                    ),
                recommendedQuality = DownloadQuality.BALANCED720P,
            )
        var sheetState by mutableStateOf(
            DownloadSheetState(target, target, false, prepare = prepare, availableFreeBytes = 40_000_000_000L, minFreeBytes = 500_000_000L),
        )

        composeRule.setContent { ButterfinTheme { MobileDownloadBottomSheet(sheetState) { events.add(it) } } }
        composeRule.waitForIdle()

        tag(MOBILE_DOWNLOAD_SHEET_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(MOBILE_DOWNLOAD_WARNING_TEST_TAG, useUnmergedTree = true).assertIsDisplayed()
        text("Japanese").performScrollTo().performClick()
        text("Undefined - PGSSUB (#2)").assertDoesNotExist()
        tag(MOBILE_DOWNLOAD_BURN_IN_ROW_TEST_TAG).performScrollTo().performClick()
        composeRule.waitForIdle()
        text("Undefined - PGSSUB (#1)").assertIsDisplayed()
        text("Undefined - PGSSUB (#2)").performClick()
        composeRule.waitForIdle()
        tag(MOBILE_DOWNLOAD_CONFIRM_BUTTON_TEST_TAG).performScrollTo().performClick()
        composeRule.waitForIdle()

        val confirm = events.filterIsInstance<AppEvent.ConfirmDownload>().single().request as EnqueueDownloadRequest.Single
        assertEquals(
            Triple(DownloadQuality.BALANCED720P, 2u, 6u),
            Triple(confirm.quality, confirm.audioStreamIndex, confirm.burnInSubtitleIndex),
        )

        text(str(R.string.download_quality_original)).performScrollTo().performClick()
        composeRule.waitForIdle()
        tag(MOBILE_DOWNLOAD_BURN_IN_ROW_TEST_TAG).assertDoesNotExist()
        tag(MOBILE_DOWNLOAD_CONFIRM_BUTTON_TEST_TAG).performScrollTo().performClick()
        composeRule.waitForIdle()
        val original = events.filterIsInstance<AppEvent.ConfirmDownload>().last().request as EnqueueDownloadRequest.Single
        assertEquals(DownloadQuality.ORIGINAL, original.quality)
        assertNull(original.audioStreamIndex)
        assertNull(original.burnInSubtitleIndex)

        events.clear()
        updateState { sheetState = sheetState.copy(error = "Queue write failed") }
        text(str(R.string.action_retry)).assertDoesNotExist()
        tag(MOBILE_DOWNLOAD_CONFIRM_BUTTON_TEST_TAG).performScrollTo().assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(1, events.filterIsInstance<AppEvent.ConfirmDownload>().size)

        text(str(R.string.download_quality_data_saver)).performScrollTo().performClick()
        updateState { sheetState = sheetState.copy(error = null, availableFreeBytes = 400_000_000L, minFreeBytes = 500_000_000L) }
        tag(MOBILE_DOWNLOAD_CONFIRM_BUTTON_TEST_TAG).assertIsNotEnabled()

        updateState { sheetState = sheetState.copy(availableFreeBytes = 40_000_000_000L, isEnqueuing = true) }
        tag(MOBILE_DOWNLOAD_CONFIRM_BUTTON_TEST_TAG).assertIsNotEnabled()

        updateState { sheetState = sheetState.copy(isEnqueuing = false, preparedTarget = DownloadTarget.SingleItem("mov-other", null)) }
        tag(MOBILE_DOWNLOAD_CONFIRM_BUTTON_TEST_TAG).assertIsNotEnabled()
    }

    @Test
    fun seriesBatchSheetSupportsLocalStepperPartiallyWatchedEntireSeasonAndEmptyBatch() {
        val events = mutableListOf<AppEvent>()
        val target = DownloadTarget.SeriesBatch("ser-1", "s-2")
        val partialSeason =
            DownloadPrepareResult.SeriesBatch(
                "ser-1",
                "s-2",
                "Malcolm in the Middle",
                listOf(batchEp("w-1", true), batchEp("w-2", true), batchEp("u-1", false), batchEp("u-2", false)),
                10u,
                DownloadQuality.HIGH1080P,
            )
        var sheetState by mutableStateOf(
            DownloadSheetState(target, target, false, prepare = partialSeason, availableFreeBytes = 20_000_000_000L),
        )

        composeRule.setContent { ButterfinTheme { MobileDownloadBottomSheet(sheetState) { events.add(it) } } }
        composeRule.waitForIdle()

        tag(MOBILE_DOWNLOAD_STEPPER_DECREASE_TEST_TAG).performClick()
        composeRule.waitForIdle()
        text(plural(R.plurals.download_confirm_episodes, 1)).assertIsDisplayed()
        tag(MOBILE_DOWNLOAD_STEPPER_INCREASE_TEST_TAG).performClick()
        composeRule.waitForIdle()
        assertTrue(events.isEmpty())

        text(str(R.string.download_batch_entire_season)).performClick()
        composeRule.waitForIdle()
        text(str(R.string.download_size_approx, formatBytesCompact(4 * 800_000_000L))).assertIsDisplayed()
        tag(MOBILE_DOWNLOAD_CONFIRM_BUTTON_TEST_TAG).performScrollTo().performClick()
        composeRule.waitForIdle()
        val confirm = events.filterIsInstance<AppEvent.ConfirmDownload>().single().request as EnqueueDownloadRequest.SeriesBatch
        assertEquals(listOf("w-1", "w-2", "u-1", "u-2"), confirm.itemIds)

        val emptyTarget = DownloadTarget.SeriesBatch("ser-3", "s-1")
        updateState {
            sheetState =
                DownloadSheetState(
                    emptyTarget,
                    emptyTarget,
                    false,
                    prepare = DownloadPrepareResult.SeriesBatch("ser-3", "s-1", "Empty", emptyList(), 10u, DownloadQuality.HIGH1080P),
                    availableFreeBytes = 20_000_000_000L,
                )
        }
        text(str(R.string.download_batch_none_available)).assertIsDisplayed()
        tag(MOBILE_DOWNLOAD_STEPPER_INCREASE_TEST_TAG).assertDoesNotExist()
        tag(MOBILE_DOWNLOAD_CONFIRM_BUTTON_TEST_TAG).assertIsNotEnabled()
    }

    @Test
    fun downloadsScreenQueueReorderCompletedOnlyDeleteAndOfflineResumeInvariants() {
        val events = mutableListOf<AppEvent>()
        val queuedEp =
            downloadItem(
                "dl-q2",
                "ep-malcolm-q",
                "Malcolm in the Middle",
                DownloadStatus.QUEUED,
                kind = MediaKind.EPISODE,
                subtitle = ItemSubtitle.Episode(2u, 1u, "Traffic Jam"),
                seriesId = "ser-malcolm",
                seriesName = "Malcolm in the Middle",
                seasonNumber = 2u,
                episodeNumber = 1u,
            )
        val completedEp =
            downloadItem(
                "dl-done-ep",
                "ep-sev-1",
                "Good News About Hell",
                DownloadStatus.COMPLETED,
                bytes = 410_000_000uL,
                kind = MediaKind.EPISODE,
                subtitle = ItemSubtitle.Episode(1u, 1u, "Good News About Hell"),
                seriesId = "ser-sev",
                seriesName = "Severance",
                seasonNumber = 1u,
                episodeNumber = 1u,
            )
        val completedMovie =
            downloadItem("dl-done-mov", "mov-1", "Arrival", DownloadStatus.COMPLETED, bytes = 685_000_000uL, resumeMs = 90_000uL)
        val holder =
            DownloadsStateHolder(
                DownloadsState(
                    items =
                        listOf(
                            downloadItem("dl-q1", "mov-fockers", "Meet the Fockers", DownloadStatus.QUEUED),
                            downloadItem(
                                "dl-active",
                                "mov-patch",
                                "Patch Adams",
                                DownloadStatus.DOWNLOADING,
                                0.82f,
                                722_000_000uL,
                                878_000_000uL,
                            ),
                            queuedEp,
                            completedMovie,
                            downloadItem(
                                "dl-standalone-ep",
                                "ep-orphan",
                                "Holiday Special",
                                DownloadStatus.COMPLETED,
                                bytes = 210_000_000uL,
                                kind = MediaKind.EPISODE,
                            ),
                            completedEp,
                        ),
                    activeMetricsByDownloadId = mapOf("dl-active" to DownloadTransferMetrics(12 * 1024 * 1024L, 14L)),
                ),
            )
        var screenMode by mutableStateOf(0)

        setDownloadsContent(holder) {
            when (screenMode) {
                0 -> MobileDownloadsScreen(dispatch = { events.add(it) })

                1 ->
                    MobileContextMenuOverlay(
                        ItemContextMenu("mov-1", "Arrival", kind = MediaKind.MOVIE, canResume = false),
                    ) { events.add(it) }

                else -> MobileDetailScreen(DetailState("mov-1", detail = sampleDetail("mov-1", "Arrival")), false, null, { events.add(it) })
            }
        }

        composeRule.onNodeWithText("12.0 MB/s", substring = true).assertIsDisplayed()
        tag("${MOBILE_DOWNLOAD_MOVE_UP_TAG_PREFIX}dl-q1").assertIsNotEnabled()
        tag("${MOBILE_DOWNLOAD_MOVE_DOWN_TAG_PREFIX}dl-q1").performClick()
        composeRule.waitForIdle()
        assertEquals(
            AppEvent.ReorderDownloadQueue(listOf("dl-active", "dl-q2", "dl-q1")),
            events.filterIsInstance<AppEvent.ReorderDownloadQueue>().single(),
        )

        tag(MOBILE_DOWNLOADS_LIST_TEST_TAG).performScrollToKey("standalone-dl-standalone-ep")
        tag("${MOBILE_DOWNLOAD_DELETE_TAG_PREFIX}dl-standalone-ep").performClick()
        tag(MOBILE_DOWNLOADS_LIST_TEST_TAG).performScrollToKey("series-ser-sev")
        tag("${MOBILE_DOWNLOAD_DELETE_TAG_PREFIX}ser-sev").performClick()
        composeRule.waitForIdle()
        assertTrue(AppEvent.DeleteDownloads(DownloadDeleteScope.Item("dl-standalone-ep")) in events)
        assertTrue(AppEvent.DeleteDownloads(DownloadDeleteScope.Series("ser-sev", completedOnly = true)) in events)
        tag("${MOBILE_DOWNLOAD_DELETE_TAG_PREFIX}ser-malcolm").assertDoesNotExist()

        composeRule.onNodeWithContentDescription(str(R.string.downloads_action_delete_all)).performClick()
        composeRule.waitForIdle()
        text(str(R.string.action_remove)).performClick()
        composeRule.waitForIdle()
        assertTrue(AppEvent.DeleteDownloads(DownloadDeleteScope.All) in events)

        events.clear()
        updateState { screenMode = 1 }
        text(str(R.string.action_resume_plain)).assertIsDisplayed()
        text(str(R.string.action_start_over)).performClick()
        text(str(R.string.action_stream_from_server)).performClick()
        composeRule.waitForIdle()
        assertTrue(AppEvent.PlayItem("mov-1", resume = false) in events)
        assertTrue(AppEvent.PlayItem("mov-1", resume = true, preference = PlaybackPreference.FORCE_ONLINE) in events)

        events.clear()
        updateState { screenMode = 2 }
        text(str(R.string.action_resume_downloaded)).assertIsDisplayed()
        tag(DETAIL_SUBTITLES_BUTTON_TEST_TAG).assertDoesNotExist()
        tag(MOBILE_DETAIL_MORE_BUTTON_TEST_TAG).performClick()
        composeRule.waitForIdle()
        tag(DETAIL_SUBTITLES_BUTTON_TEST_TAG).assertIsDisplayed()
        text(str(R.string.action_start_over)).performClick()
        composeRule.waitForIdle()
        assertTrue(events.filterIsInstance<AppEvent.PlayItem>().any { !it.resume && it.preference == PlaybackPreference.PREFER_OFFLINE })
    }

    private fun str(
        resId: Int,
        vararg args: Any,
    ): String = composeRule.activity.getString(resId, *args)

    private fun plural(
        resId: Int,
        count: Int,
    ): String = composeRule.activity.resources.getQuantityString(resId, count, count)

    private fun tag(value: String) = composeRule.onNodeWithTag(value)

    private fun text(value: String) = composeRule.onNodeWithText(value)

    private fun updateState(block: () -> Unit) {
        composeRule.runOnIdle(block)
        composeRule.waitForIdle()
    }

    private fun setDownloadsContent(
        holder: DownloadsStateHolder,
        content: @Composable () -> Unit,
    ) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDownloadsStateHolder provides holder) { ButterfinTheme { content() } }
        }
        composeRule.waitForIdle()
    }

    private fun opt(
        quality: DownloadQuality,
        bytes: ULong?,
        exact: Boolean = false,
        warning: DownloadCompatibilityWarning? = null,
    ): DownloadQualityOption = DownloadQualityOption(quality, bytes, exact, warning)

    private fun batchEp(
        itemId: String,
        vararg options: DownloadQualityOption,
    ): DownloadBatchEpisode = DownloadBatchEpisode(itemId, false, options.toList())

    private fun batchEp(
        itemId: String,
        isPlayed: Boolean,
        bytes: ULong = 800_000_000uL,
    ): DownloadBatchEpisode = DownloadBatchEpisode(itemId, isPlayed, listOf(opt(DownloadQuality.HIGH1080P, bytes)))

    private fun downloadItem(
        downloadId: String,
        itemId: String,
        title: String,
        status: DownloadStatus,
        progress: Float = if (status == DownloadStatus.COMPLETED) 1f else 0f,
        bytes: ULong = 0uL,
        totalBytes: ULong? = if (status == DownloadStatus.COMPLETED && bytes > 0uL) bytes else 500_000_000uL,
        kind: MediaKind = MediaKind.MOVIE,
        subtitle: ItemSubtitle? = null,
        seriesId: String? = null,
        seriesName: String? = null,
        seasonNumber: UInt? = null,
        episodeNumber: UInt? = null,
        resumeMs: ULong = 0uL,
    ): DownloadItem =
        DownloadItem(
            downloadId,
            itemId,
            kind,
            title,
            subtitle,
            seriesId,
            seriesName,
            seasonNumber,
            episodeNumber,
            DownloadQuality.HIGH1080P,
            status,
            null,
            progress,
            bytes,
            totalBytes,
            null,
            resumeMs,
        )

    private fun sampleDetail(
        id: String,
        title: String,
    ): ItemDetail =
        ItemDetail(
            id = id,
            title = title,
            subtitle = null,
            metadata = ItemMetadata(2016u, 116u, 7.9f, null, "PG-13"),
            overview = "Linguist meets aliens.",
            tagline = null,
            genres = emptyList(),
            directors = emptyList(),
            writers = emptyList(),
            cast = emptyList(),
            mediaBadges = MediaBadges(null, null, null, null, false),
            mediaVersions = emptyList(),
            kind = MediaKind.MOVIE,
            backdropUrl = null,
            posterUrl = null,
            seriesId = null,
            seriesName = null,
            progressFraction = null,
            canStartOver = false,
            isPlayed = false,
            isFavorite = false,
            resumePositionMs = 0uL,
            similar = emptyList(),
            extras = emptyList(),
            localTrailerId = null,
        )
}
