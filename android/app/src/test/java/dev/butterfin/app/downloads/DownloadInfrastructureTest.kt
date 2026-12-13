package dev.butterfin.app.downloads

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.ButterfinRuntime
import dev.butterfin.app.R
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.state.DEFAULT_APP_SETTINGS
import dev.butterfin.app.ui.player.PLAYER_DOWNLOADED_BADGE_TEST_TAG
import dev.butterfin.app.ui.player.PLAYER_SEARCH_SUBTITLES_ROW_TEST_TAG
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.player.PlayerPicker
import dev.butterfin.app.ui.player.PlayerScreenContent
import dev.butterfin.app.ui.player.rememberPlayerController
import dev.butterfin.app.ui.shared.ButterfinTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
import uniffi.butterfin_core.AppSettings
import uniffi.butterfin_core.AudioCodec
import uniffi.butterfin_core.AudioNormalizationMode
import uniffi.butterfin_core.AudioTrack
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.ButterfinClient
import uniffi.butterfin_core.DownloadItem
import uniffi.butterfin_core.DownloadQuality
import uniffi.butterfin_core.DownloadStatus
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaStreamInfo
import uniffi.butterfin_core.MediaVersionOption
import uniffi.butterfin_core.NoHandle
import uniffi.butterfin_core.OfflineSyncOutcome
import uniffi.butterfin_core.PlaybackMode
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.PlaybackPreference
import uniffi.butterfin_core.SubtitleCodec
import uniffi.butterfin_core.SubtitleDelivery
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.SubtitleTrack
import java.io.FileNotFoundException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w960dp-h540dp-land-xhdpi")
class DownloadInfrastructureTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun speedEstimatorComputesEwmaRateEtaAndResetsOnStallAndItemSwitch() {
        val estimator = DownloadSpeedEstimator()
        val base = sampleItem("dl-1", DownloadStatus.DOWNLOADING, 0.1f, 10_000_000uL, 100_000_000uL)

        assertNull(estimator.sample(base, nowMs = 1_000L))
        val first = estimator.sample(base.copy(progressFraction = 0.2f, bytesDownloaded = 20_000_000uL), 2_000L)
        assertEquals(10_000_000L to 8L, first?.bytesPerSecond to first?.remainingSeconds)

        val mid = base.copy(progressFraction = 0.5f, bytesDownloaded = 30_000_000uL, estimatedTotalBytes = null)
        val fallback = estimator.sample(mid, nowMs = 3_000L)
        assertEquals(10_000_000L to 3L, fallback?.bytesPerSecond to fallback?.remainingSeconds)

        assertNull(estimator.sample(mid, nowMs = 16_000L))
        assertNull(estimator.sample(base.copy(downloadId = "dl-2", bytesDownloaded = 5_000_000uL), nowMs = 17_000L))
    }

    @Test
    fun notificationChannelLockscreenVisibilityProgressAndOngoingFlags() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(NotificationManager::class.java)
        val notifications = DownloadNotificationManager(app)
        notifications.ensureChannel()

        val channel = manager.getNotificationChannel(DOWNLOAD_NOTIFICATION_CHANNEL_ID)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, channel?.importance)
        assertEquals(Notification.VISIBILITY_PUBLIC, channel?.lockscreenVisibility)
        assertNull(channel?.sound)
        assertFalse(channel?.shouldVibrate() ?: true)

        val active = sampleItem("dl-1", DownloadStatus.DOWNLOADING, 0.5f, 500_000_000uL, 1_000_000_000uL)
        val metrics = DownloadTransferMetrics(bytesPerSecond = 10 * 1024 * 1024L, remainingSeconds = 95L)
        val formatted = formatActiveTransferProgress(app, active, metrics)
        assertTrue(formatted.contains("MB/s") && formatted.contains("1m 35s") && formatted.contains("50%"))

        val fgInfo = notifications.createForegroundInfo(activeItem = active, metrics = metrics)
        assertEquals(Notification.VISIBILITY_PUBLIC, fgInfo.notification.visibility)
        assertEquals(
            formatted,
            fgInfo.notification.extras
                .getCharSequence(Notification.EXTRA_TEXT)
                ?.toString(),
        )
        assertTrue((fgInfo.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)

        notifications.notifyProgressIfPermitted(active, metrics, ongoing = true)
        assertTrue((shadowOf(manager).getNotification(DOWNLOAD_NOTIFICATION_ID).flags and Notification.FLAG_ONGOING_EVENT) != 0)

        notifications.notifyProgressIfPermitted(active, metrics, ongoing = false)
        assertEquals(0, shadowOf(manager).getNotification(DOWNLOAD_NOTIFICATION_ID).flags and Notification.FLAG_ONGOING_EVENT)
    }

    @Test
    fun coordinatorSignOutGuardPreventsStaleRefreshFromRepopulatingState() =
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val scheduler = RecordingDownloadWorkScheduler()
            val fakeClient = StubDownloadClient(listOf(sampleItem("dl-1", DownloadStatus.COMPLETED, 1f, 100_000_000uL)))
            val coordinator =
                DownloadCoordinator(
                    runtime = ButterfinRuntime.from(app),
                    scheduler = scheduler,
                    ensureClient = { fakeClient },
                    currentClientOrNull = { fakeClient },
                )

            coordinator.refreshStateSuspending()
            assertTrue(
                coordinator.state.value.items
                    .isEmpty(),
            )

            coordinator.startSessionSuspending()
            assertEquals(
                listOf("dl-1"),
                coordinator.state.value.items
                    .map { it.downloadId },
            )

            val enteredList = CountDownLatch(1)
            val allowReturn = CountDownLatch(1)
            fakeClient.onListDownloads = {
                enteredList.countDown()
                assertTrue(allowReturn.await(5, TimeUnit.SECONDS))
            }

            val refreshJob = launch(Dispatchers.Default) { coordinator.refreshStateSuspending() }
            assertTrue(enteredList.await(5, TimeUnit.SECONDS))
            val cancelsBeforeSignOut = scheduler.cancelCount
            coordinator.clearForSignedOut()
            assertEquals(cancelsBeforeSignOut + 1, scheduler.cancelCount)
            allowReturn.countDown()
            refreshJob.join()
            fakeClient.onListDownloads = null

            assertTrue(
                coordinator.state.value.items
                    .isEmpty(),
            )
            assertTrue(coordinator.pollAndPublishProgress(fakeClient) { emptyMap() }.isEmpty())
            fakeClient.syncOutcome = OfflineSyncOutcome(syncedCount = 1u, hasRetryableFailures = true)
            coordinator.flushPendingReportsSilently(fakeClient)
            assertEquals(0, scheduler.offlineSyncCount)

            coordinator.startSessionSuspending()
            assertEquals(1, scheduler.offlineSyncCount)
        }

    @Test
    fun offlinePlayerEnforcesBurnedInLockMissingFileFallbackAndPassthroughNormalization() {
        val qualityContentDesc = composeRule.activity.getString(R.string.player_quality)
        val subtitlesOffText = composeRule.activity.getString(R.string.player_subtitles_off)
        val aacTrack = sampleAudioTrack(1u, "English Stereo", "AAC", AudioCodec.AAC)
        val otherTrack = sampleAudioTrack(2u, "Japanese Stereo", "AAC", AudioCodec.AAC)
        val offlinePlan = sampleOfflinePlan(audioTracks = listOf(aacTrack))
        val events = mutableListOf<AppEvent>()
        lateinit var controllerRef: PlayerController

        composeRule.setContent {
            ButterfinTheme {
                Box(modifier = Modifier.size(width = 800.dp, height = 360.dp)) {
                    val controller = rememberPlayerController(offlinePlan, false, { events.add(it) }, null, isTv = false)
                    controllerRef = controller
                    PlayerScreenContent(offlinePlan, controller, isReloading = false, reloadError = null, isTv = false)
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(PLAYER_DOWNLOADED_BADGE_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(qualityContentDesc).assertDoesNotExist()

        composeRule.runOnIdle {
            controllerRef.openPicker(PlayerPicker.Quality)
            assertNull(controllerRef.hudState.activePicker)
            controllerRef.openPicker(PlayerPicker.Subtitles)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(PLAYER_SEARCH_SUBTITLES_ROW_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithText(subtitlesOffText).assertDoesNotExist()

        composeRule.runOnIdle {
            controllerRef.selectBitrate(BitrateOption(maxBitrateBps = 4_000_000u))
            controllerRef.selectMediaVersion(offlinePlan.mediaVersions[1])
            controllerRef.openRemoteSubtitleSearch()
            controllerRef.selectAudioTrackWithTracks(otherTrack, Tracks.EMPTY)
            controllerRef.selectSubtitleTrackWithTracks(SubtitleSelection.Off, Tracks.EMPTY)
            controllerRef.handlePlayerError(PlaybackException("Decode", null, PlaybackException.ERROR_CODE_DECODING_FAILED))
            controllerRef.retryPlayback()
            assertNull(controllerRef.hudState.playbackError)
            assertTrue(controllerRef.hudState.isBuffering)
            assertTrue(events.filterIsInstance<AppEvent.PlayItem>().isEmpty())

            controllerRef.handlePlayerError(
                PlaybackException("Missing", FileNotFoundException("/tmp/m.m3u8"), PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND),
            )
            controllerRef.retryPlayback()
        }
        composeRule.waitForIdle()

        assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
        assertTrue(events.filterIsInstance<AppEvent.SaveSeriesTrackPreference>().isEmpty())
        val fallbackPlay = events.filterIsInstance<AppEvent.PlayItem>().single()
        assertEquals("ep-offline" to "src-offline", fallbackPlay.itemId to fallbackPlay.mediaSourceId)
        assertEquals(PlaybackPreference.FORCE_ONLINE, fallbackPlay.preference)

        val dtsPlan =
            sampleOfflinePlan(
                mode = PlaybackMode.OfflineOriginal(downloadId = "dl-orig"),
                audioTracks = listOf(sampleAudioTrack(1u, "DTS 5.1", "DTS", AudioCodec.DTS)),
            )
        lateinit var dtsController: PlayerController
        composeRule.runOnUiThread {
            dtsController =
                PlayerController(
                    context = composeRule.activity,
                    initialPlan = dtsPlan,
                    dispatch = {},
                    audioNormalizationMode = AudioNormalizationMode.DIALOGUE_BOOST,
                    localAudioDecoderMimeTypes = { setOf(MimeTypes.AUDIO_AAC) },
                )
        }
        try {
            composeRule.runOnUiThread {
                assertEquals(AudioNormalizationMode.OFF, dtsController.effectiveAudioNormalizationMode)
                dtsController.setAudioNormalizationMode(AudioNormalizationMode.NIGHT_MODE)
                assertEquals(AudioNormalizationMode.OFF, dtsController.effectiveAudioNormalizationMode)
            }
        } finally {
            composeRule.runOnUiThread { dtsController.player.release() }
        }
    }
}

private fun sampleAudioTrack(
    index: UInt,
    title: String,
    codec: String,
    codecKind: AudioCodec,
): AudioTrack = AudioTrack(index, title, "ENG", "en", codec, codecKind, 2u, "2.0", index == 1u)

private fun sampleOfflinePlan(
    mode: PlaybackMode = PlaybackMode.OfflineTranscoded(downloadId = "dl-1", quality = DownloadQuality.BALANCED720P),
    audioTracks: List<AudioTrack>,
): PlaybackPlan {
    val sub =
        SubtitleTrack(
            3u,
            "English",
            "ENG",
            "en",
            "ASS",
            SubtitleCodec.ASS,
            null,
            null,
            true,
            false,
            true,
            false,
            SubtitleDelivery.BURNED_IN,
        )
    return PlaybackPlan(
        itemId = "ep-offline",
        mediaSourceId = "src-offline",
        playSessionId = "offline-dl-1",
        title = "Dune: Part Two",
        subtitle = null,
        streamUrl = "file:///tmp/butterfin/dl-1/hls/playlist.m3u8",
        authHeader = "",
        mode = mode,
        resumePositionMs = 0uL,
        durationMs = 600_000uL,
        audioTracks = audioTracks,
        subtitleTracks = listOf(sub),
        previousEpisode = null,
        nextEpisode = null,
        selectedAudioIndex = 1u,
        selectedSubtitle = SubtitleSelection.Track(3u),
        maxBitrateBps = null,
        bitrateOptions = listOf(BitrateOption(maxBitrateBps = 4_000_000u)),
        mediaVersions =
            listOf(
                MediaVersionOption("src-offline", "4K", null, null, "HEVC", "MKV", 20_000_000u),
                MediaVersionOption("src-alt", "1080p", null, null, "H264", "MKV", 8_000_000u),
            ),
        mediaInfo = MediaStreamInfo("TS", 4_000_000u, "H264", 1280u, 720u, 24f, null, "AAC", 2u, "ENG"),
        trickplay = null,
        chapters = emptyList(),
        segments = emptyList(),
        seriesId = "ser-1",
    )
}

private fun sampleItem(
    downloadId: String,
    status: DownloadStatus,
    progressFraction: Float,
    bytesDownloaded: ULong,
    estimatedTotalBytes: ULong? = 100_000_000uL,
): DownloadItem =
    DownloadItem(
        downloadId = downloadId,
        itemId = "mov-$downloadId",
        mediaKind = MediaKind.MOVIE,
        title = "Arrival",
        subtitle = null,
        seriesId = null,
        seriesName = null,
        seasonNumber = null,
        episodeNumber = null,
        quality = DownloadQuality.HIGH1080P,
        status = status,
        failureReason = null,
        progressFraction = progressFraction,
        bytesDownloaded = bytesDownloaded,
        estimatedTotalBytes = estimatedTotalBytes,
        posterPath = null,
        resumePositionMs = 0uL,
    )

private class RecordingDownloadWorkScheduler : DownloadWorkScheduler(context = null) {
    var cancelCount = 0
    var offlineSyncCount = 0

    override fun enqueueDownloads(
        wifiOnly: Boolean,
        replace: Boolean,
    ) = Unit

    override fun cancelDownloads() {
        cancelCount += 1
    }

    override fun enqueueOfflineSync() {
        offlineSyncCount += 1
    }
}

private class StubDownloadClient(
    private val items: List<DownloadItem>,
) : ButterfinClient(NoHandle) {
    var syncOutcome: OfflineSyncOutcome = OfflineSyncOutcome(syncedCount = 0u, hasRetryableFailures = false)
    var onListDownloads: (() -> Unit)? = null

    override fun reconcileDownloads() = Unit

    override fun listDownloads(): List<DownloadItem> {
        onListDownloads?.invoke()
        return items
    }

    override fun settings(): AppSettings = DEFAULT_APP_SETTINGS

    override suspend fun flushPendingPlaybackReports(): OfflineSyncOutcome = syncOutcome
}
