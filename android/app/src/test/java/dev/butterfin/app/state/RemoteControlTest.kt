package dev.butterfin.app.state

import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.R
import dev.butterfin.app.ui.mobile.MOBILE_REMOTE_CONTROLS_SHEET_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_REMOTE_MINI_BAR_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_REMOTE_PICKER_SHEET_TEST_TAG
import dev.butterfin.app.ui.mobile.MOBILE_REMOTE_TRACK_PICKER_SHEET_TEST_TAG
import dev.butterfin.app.ui.mobile.MobileRemoteMiniBar
import dev.butterfin.app.ui.mobile.MobileRemoteOverlays
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.shared.ButterfinTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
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
import uniffi.butterfin_core.AudioTrack
import uniffi.butterfin_core.ButterfinException
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaStreamInfo
import uniffi.butterfin_core.PlayMethod
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.RemoteGeneralCommand
import uniffi.butterfin_core.RemoteNowPlaying
import uniffi.butterfin_core.RemotePlaystateCommand
import uniffi.butterfin_core.RemoteSession
import uniffi.butterfin_core.ServerEndpointKind
import uniffi.butterfin_core.ServerPushEvent
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.SubtitleDelivery
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.SubtitleTrack
import java.time.Duration

private class FakeRemoteControlGateway : RemoteControlGateway {
    var connectCalls = 0
    var disconnectCalls = 0
    var listCalls = 0
    val lifecycleOrder = mutableListOf<String>()
    var disconnectGate: CompletableDeferred<Unit>? = null
    val listGates = ArrayDeque<CompletableDeferred<Unit>>()
    val listResponses = ArrayDeque<Result<List<RemoteSession>>>()
    var defaultSessions: List<RemoteSession> = emptyList()
    val playstateGates = ArrayDeque<CompletableDeferred<Unit>>()
    val playstateResults = ArrayDeque<Result<Unit>>()
    val playCalls = mutableListOf<List<Any?>>()
    val playstateCalls = mutableListOf<Triple<String, RemotePlaystateCommand, ULong?>>()
    val commandCalls = mutableListOf<Pair<String, RemoteGeneralCommand>>()
    private var eventChannel = Channel<Result<ServerPushEvent>>(Channel.UNLIMITED)

    fun pushEvent(event: ServerPushEvent) {
        eventChannel.trySend(Result.success(event))
    }

    fun pushError(error: Throwable) {
        eventChannel.trySend(Result.failure(error))
    }

    override suspend fun connectRemoteSession() {
        connectCalls += 1
        lifecycleOrder.add("connect")
        eventChannel = Channel(Channel.UNLIMITED)
    }

    override suspend fun disconnectRemoteSession() {
        disconnectCalls += 1
        lifecycleOrder.add("disconnect-start")
        val gate = disconnectGate
        disconnectGate = null
        gate?.await()
        eventChannel.close()
        lifecycleOrder.add("disconnect-end")
    }

    override suspend fun reconnectRemoteSession() = Unit

    override suspend fun nextRemoteEvent(): ServerPushEvent? = eventChannel.receiveCatching().getOrNull()?.getOrThrow()

    override suspend fun listRemoteSessions(): List<RemoteSession> {
        listCalls += 1
        val response = listResponses.removeFirstOrNull()
        listGates.removeFirstOrNull()?.await()
        return response?.getOrThrow() ?: defaultSessions
    }

    override suspend fun sendRemotePlay(
        targetDeviceId: String,
        itemId: String,
        startPositionMs: ULong?,
        mediaSourceId: String?,
    ) {
        playCalls.add(listOf(targetDeviceId, itemId, startPositionMs, mediaSourceId))
    }

    override suspend fun sendRemotePlaystate(
        targetDeviceId: String,
        command: RemotePlaystateCommand,
        seekPositionMs: ULong?,
    ) {
        playstateCalls.add(Triple(targetDeviceId, command, seekPositionMs))
        playstateGates.removeFirstOrNull()?.await()
        playstateResults.removeFirstOrNull()?.getOrThrow()
    }

    override suspend fun sendRemoteCommand(
        targetDeviceId: String,
        command: RemoteGeneralCommand,
    ) {
        commandCalls.add(targetDeviceId to command)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RemoteControlTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun stopReceiverSerializesAndForwardsAuthErrorWithCapturedGeneration() {
        var generation = 7L
        val authErrors = mutableListOf<Pair<Throwable, Long>>()
        withCoordinator(
            currentGeneration = { generation },
            onAuthError = { err, gen -> authErrors.add(err to gen) },
        ) { scope, gw, coord ->
            val actions = mutableListOf<RemotePlaystateAction>()
            val collector = scope.launch { coord.remotePlaystateEvents.collect(actions::add) }
            coord.syncReceiver(isReady = true, isForegrounded = true)
            val gate = CompletableDeferred<Unit>().also { gw.disconnectGate = it }
            coord.onAppBackgrounded()
            coord.onAppForegrounded(isReady = true)
            delay(25L)
            assertEquals(listOf("connect", "disconnect-start"), gw.lifecycleOrder)
            gate.complete(Unit)
            waitUntil { gw.connectCalls == 2 }
            assertEquals(listOf("connect", "disconnect-start", "disconnect-end", "connect"), gw.lifecycleOrder)
            gw.pushEvent(ServerPushEvent.RemotePlaystate(RemotePlaystateCommand.PAUSE, null))
            gw.pushEvent(ServerPushEvent.RemoteCommand(RemoteGeneralCommand.SetAudioStreamIndex(2u)))
            gw.pushEvent(ServerPushEvent.RemoteCommand(RemoteGeneralCommand.SetSubtitleStreamIndex(SubtitleSelection.Off)))
            waitUntil { actions.size == 3 }
            assertEquals(
                listOf(
                    RemotePlaystateAction.Pause,
                    RemotePlaystateAction.SetAudioStreamIndex(2u),
                    RemotePlaystateAction.SetSubtitleStreamIndex(SubtitleSelection.Off),
                ),
                actions,
            )
            generation = 8L
            gw.pushError(ButterfinException.Auth("expired"))
            waitUntil { authErrors.size == 1 }
            assertEquals(7L, authErrors.single().second)
            collector.cancel()
        }
    }

    @Test
    fun deviceSwitchKeepsPollerAliveAndNotSignedInClearsLoading() =
        withCoordinator(pollIntervalMs = 25L) { _, gw, coord ->
            val tv1 = sampleSession("s1", "tv-1")
            val tv2Initial = sampleSession("s2", "tv-2")
            val tv2Updated = sampleSession("s2", "tv-2", sampleNowPlaying("mov-2", "Blade Runner", 45_000uL))
            gw.defaultSessions = listOf(tv1, tv2Initial)
            coord.openDevicePicker()
            waitUntil { coord.remoteControl.value.availableSessions.size == 2 }
            coord.selectDevice("tv-1")
            coord.selectDevice("tv-2")
            gw.defaultSessions = listOf(tv1, tv2Updated)
            waitUntil {
                coord.remoteControl.value.activeTarget
                    ?.nowPlaying
                    ?.itemId == "mov-2"
            }

            gw.listResponses.addLast(Result.failure(ButterfinException.NotSignedIn()))
            coord.openDevicePicker()
            waitUntil { !coord.remoteControl.value.isLoadingSessions }
        }

    @Test
    fun stalePollCannotRevertSubtitleOrSeekAndSettlingSyncConverges() =
        withCoordinator(commandSyncDelaysMs = listOf(15L, 25L)) { _, gw, coord ->
            val baseNp = sampleNowPlaying("ep-1", "Andor", 60_000uL, isEpisode = true, selectedSubtitle = SubtitleSelection.Off)
            val staleSession = sampleSession("sess-1", "tv-1", baseNp)
            val settledSession =
                sampleSession(
                    "sess-1",
                    "tv-1",
                    baseNp.copy(positionMs = 120_000uL, selectedSubtitle = SubtitleSelection.Track(3u)),
                )
            gw.defaultSessions = listOf(staleSession)
            coord.refreshSessions()
            waitUntil { coord.remoteControl.value.availableSessions.size == 1 }
            coord.selectDevice("tv-1")

            val stalePollGate = CompletableDeferred<Unit>()
            gw.listGates.addLast(stalePollGate)
            gw.listResponses.addLast(Result.success(listOf(staleSession)))
            coord.refreshSessions(showLoading = false)
            waitUntil { gw.listCalls >= 2 }

            gw.listResponses.addLast(Result.success(listOf(staleSession)))
            gw.listResponses.addLast(Result.success(listOf(settledSession)))
            coord.sendSelectSubtitleTrack(SubtitleSelection.Track(3u))
            waitUntil {
                coord.remoteControl.value.activeTarget
                    ?.nowPlaying
                    ?.selectedSubtitle == SubtitleSelection.Track(3u)
            }

            stalePollGate.complete(Unit)
            delay(20L)
            assertEquals(
                SubtitleSelection.Track(3u),
                coord.remoteControl.value.activeTarget
                    ?.nowPlaying
                    ?.selectedSubtitle,
            )

            waitUntil {
                coord.remoteControl.value.activeTarget
                    ?.nowPlaying
                    ?.positionMs == 120_000uL
            }
        }

    @Test
    fun rapidSeekAndPlayPauseAccumulateWithoutOverflowAndDozeWakeKeepsPolling() =
        withCoordinator(pollIntervalMs = 30L) { _, gw, coord ->
            val tvInitial = sampleSession("sess-1", "tv-1", sampleNowPlaying("mov-1", "Arrival", 60_000uL))
            gw.defaultSessions = listOf(tvInitial)
            coord.refreshSessions()
            waitUntil { coord.remoteControl.value.availableSessions.size == 1 }
            coord.selectDevice("tv-1")

            val gate1 = CompletableDeferred<Unit>().also { gw.playstateGates.addLast(it) }
            coord.sendPlayPause()
            coord.sendPlayPause()
            coord.sendSeekBy(30_000L)
            coord.sendSeekBy(30_000L)
            coord.sendSeekBy(Long.MAX_VALUE)
            gate1.complete(Unit)
            waitUntil { gw.playstateCalls.size == 5 }
            assertEquals(
                listOf(
                    Triple("tv-1", RemotePlaystateCommand.PAUSE, null),
                    Triple("tv-1", RemotePlaystateCommand.UNPAUSE, null),
                    Triple("tv-1", RemotePlaystateCommand.SEEK, 90_000uL),
                    Triple("tv-1", RemotePlaystateCommand.SEEK, 120_000uL),
                    Triple("tv-1", RemotePlaystateCommand.SEEK, 180_000uL),
                ),
                gw.playstateCalls,
            )

            coord.onAppBackgrounded()
            gw.listResponses.addLast(Result.failure(ButterfinException.Network("wifi waking")))
            val tvRotated = sampleSession("sess-2", "tv-1", sampleNowPlaying("mov-2", "Dune", 10_000uL))
            gw.defaultSessions = listOf(tvRotated)
            coord.onAppForegrounded(isReady = true)
            coord.openDevicePicker()
            waitUntil {
                coord.remoteControl.value.activeTarget
                    ?.sessionId == "sess-2"
            }

            coord.sendSeekBy(30_000L)
            coord.disconnectReceiver()
            val listCallsBefore = gw.listCalls
            delay(80L)
            assertEquals(listCallsBefore, gw.listCalls)

            val tvLater = sampleSession("sess-2", "tv-1", sampleNowPlaying("mov-2", "Dune", 120_000uL))
            gw.defaultSessions = listOf(tvLater)
            coord.onAppForegrounded(isReady = true)
            waitUntil {
                coord.remoteControl.value.activeTarget
                    ?.nowPlaying
                    ?.positionMs == 120_000uL
            }
            coord.sendSeekBy(10_000L)
            waitUntil { gw.playstateCalls.lastOrNull() == Triple("tv-1", RemotePlaystateCommand.SEEK, 130_000uL) }
        }

    @Test
    fun remotePlayReplacesActivePlayerAndClearsOutgoingTarget() {
        val launched = mutableListOf<ServerPushEvent.RemotePlay>()
        withCoordinator(onLaunch = launched::add) { _, gw, coord ->
            gw.defaultSessions = listOf(sampleSession("sess-1", "tv-1"))
            coord.refreshSessions()
            waitUntil { coord.remoteControl.value.availableSessions.size == 1 }
            coord.selectDevice("tv-1")
            coord.syncReceiver(isReady = true, isForegrounded = true)
            val push = ServerPushEvent.RemotePlay("ep-9", 42_000uL, 1, -1, "src-9")
            gw.pushEvent(push)
            waitUntil { launched == listOf(push) }
            assertNull(coord.remoteControl.value.activeTarget)
        }

        val ready =
            ReadyState(
                session = sampleSessionSummary(),
                backStack = listOf(AppDestination.Home, AppDestination.Player(samplePlan("m1", "s1"))),
            )
        val reloading = ready.withTopPlayerReloading("s1", reloading = true)
        assertTrue((reloading.backStack.last() as AppDestination.Player).isReloading)
        val failed = reloading.withTopPlayerReloading("s1", reloading = false, error = "net")
        assertFalse((failed.backStack.last() as AppDestination.Player).isReloading)
        assertEquals("net", failed.transientError)
        val replaced = reloading.withReplacedOrPushedPlayer(samplePlan("m2", "s2"))
        assertEquals(2, replaced.backStack.size)
        val top = replaced.backStack.last() as AppDestination.Player
        assertEquals("s2", top.plan.playSessionId)
        assertFalse(top.isReloading)
    }

    @OptIn(UnstableApi::class)
    @Test
    fun playerControllerIgnoresRemotePlayPauseWhileReloading() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val events = mutableListOf<AppEvent>()
        val controller = PlayerController(context, samplePlan("m1", "s1"), dispatch = events::add)
        val detach = controller.attach()
        try {
            controller.player.setMediaSource(SilenceMediaSource(600_000_000L), 10_000L)
            controller.player.playWhenReady = true
            controller.player.prepare()
            waitUntilPlayerState(controller, playing = true)

            controller.setReloading(true)
            controller.handleRemotePlaystate(RemotePlaystateAction.PlayPause)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(controller.player.playWhenReady)

            controller.setReloading(false)
            controller.handleRemotePlaystate(RemotePlaystateAction.PlayPause)
            waitUntilPlayerState(controller, playing = false)
            assertFalse(controller.player.playWhenReady)

            controller.handleRemotePlaystate(RemotePlaystateAction.Stop)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, events.filterIsInstance<AppEvent.ClosePlayback>().size)
        } finally {
            detach()
        }
    }

    @Test
    fun mobileRemoteUiHidesPrevNextForMoviesAndOpensControlsAndSubtitlePicker() {
        val events = mutableListOf<AppEvent>()
        val subTrack =
            SubtitleTrack(
                index = 3u,
                title = "English",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "SRT",
                codecKind = null,
                mimeType = null,
                url = null,
                isDefault = false,
                isForced = false,
                isText = true,
                directPlaySupported = true,
                delivery = SubtitleDelivery.EMBEDDED,
            )
        val audioTrack =
            AudioTrack(
                index = 1u,
                title = "English 5.1",
                language = "ENG",
                normalizedLanguage = "en",
                codec = "EAC3",
                codecKind = null,
                channels = 6u,
                channelLayout = "5.1",
                isDefault = true,
            )
        val movieTarget =
            sampleSession(
                "s1",
                "tv-1",
                sampleNowPlaying(
                    "mov-1",
                    "Arrival",
                    60_000uL,
                    isEpisode = false,
                    audioTracks = listOf(audioTrack),
                    subtitleTracks = listOf(subTrack),
                ),
            )
        val flow = MutableStateFlow(RemoteControlState(activeTarget = movieTarget, activeSheet = RemoteControlSheet.None))

        composeRule.setContent {
            ButterfinTheme {
                MobileRemoteMiniBar(remoteControl = flow, dispatch = events::add)
                MobileRemoteOverlays(remoteControl = flow, seekBackSeconds = 10, seekForwardSeconds = 30, dispatch = events::add)
            }
        }

        val ctx = composeRule.activity
        composeRule.onNodeWithTag(MOBILE_REMOTE_MINI_BAR_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("Arrival").performClick()
        assertEquals(listOf(AppEvent.OpenRemoteControls), events)

        flow.value = flow.value.copy(activeSheet = RemoteControlSheet.Controls)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_REMOTE_CONTROLS_SHEET_TEST_TAG).assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription(ctx.getString(R.string.remote_control_previous)).assertCountEquals(0)
        composeRule.onAllNodesWithContentDescription(ctx.getString(R.string.remote_control_next)).assertCountEquals(0)
        composeRule.onNodeWithContentDescription(ctx.getString(R.string.player_subtitles)).performClick()
        composeRule.onNodeWithTag(MOBILE_REMOTE_TRACK_PICKER_SHEET_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(MOBILE_REMOTE_TRACK_PICKER_SHEET_TEST_TAG).performTouchInput {
            click(Offset(centerX, 16f))
        }
        composeRule.onAllNodesWithTag(MOBILE_REMOTE_TRACK_PICKER_SHEET_TEST_TAG).assertCountEquals(0)
        assertEquals(listOf(AppEvent.OpenRemoteControls), events)
        composeRule.onNodeWithTag(MOBILE_REMOTE_CONTROLS_SHEET_TEST_TAG).assertIsDisplayed()

        composeRule.onNodeWithContentDescription(ctx.getString(R.string.player_subtitles)).performClick()
        composeRule.onNodeWithText("English").performClick()
        assertEquals(AppEvent.RemoteSelectSubtitleTrack(SubtitleSelection.Track(3u)), events.last())

        val epTarget = movieTarget.copy(nowPlaying = movieTarget.nowPlaying?.copy(isEpisode = true))
        flow.value = flow.value.copy(activeTarget = epTarget)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(ctx.getString(R.string.remote_control_previous)).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(ctx.getString(R.string.remote_control_next)).assertIsDisplayed()

        flow.value = flow.value.copy(activeSheet = RemoteControlSheet.DevicePicker)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(MOBILE_REMOTE_PICKER_SHEET_TEST_TAG).assertIsDisplayed()
    }

    @Test
    fun lockScreenCommandsAvoidBackgroundPollingHandleFailureAndOneShotTrackSkip() {
        var failedCalls = 0
        withCoordinator(
            onCommandFailed = { failedCalls += 1 },
            pollIntervalMs = 20L,
            commandSyncDelaysMs = listOf(10L),
        ) { _, gw, coord ->
            val ep1 = sampleSession("sess-1", "tv-1", sampleNowPlaying("ep-1", "Andor", 60_000uL, isEpisode = true))
            val ep2 = sampleSession("sess-1", "tv-1", sampleNowPlaying("ep-2", "Andor", 0uL, isEpisode = true))
            gw.defaultSessions = listOf(ep1)
            coord.syncReceiver(isReady = true, isForegrounded = true)
            coord.openDevicePicker()
            coord.selectDevice("tv-1")
            coord.onAppBackgrounded()
            val listCallsAtLock = gw.listCalls

            coord.sendPause(anchorPositionMs = 145_000L)
            waitUntil {
                coord.remoteControl.value.activeTarget
                    ?.nowPlaying
                    ?.isPaused == true
            }
            assertEquals(
                145_000uL,
                coord.remoteControl.value.activeTarget
                    ?.nowPlaying
                    ?.positionMs,
            )
            assertEquals(listCallsAtLock, gw.listCalls)

            gw.playstateResults.addLast(Result.failure(ButterfinException.Network("offline")))
            coord.sendPlay()
            waitUntil { failedCalls == 1 }
            assertEquals(
                true,
                coord.remoteControl.value.activeTarget
                    ?.nowPlaying
                    ?.isPaused,
            )

            coord.sendPlay()
            waitUntil {
                coord.remoteControl.value.activeTarget
                    ?.nowPlaying
                    ?.isPaused == false
            }
            assertEquals(listCallsAtLock, gw.listCalls)

            gw.defaultSessions = listOf(ep2)
            coord.sendNextTrack()
            waitUntil {
                coord.remoteControl.value.activeTarget
                    ?.nowPlaying
                    ?.itemId == "ep-2"
            }
            val listCallsAfterNext = gw.listCalls
            delay(50L)
            assertEquals(listCallsAfterNext, gw.listCalls)

            coord.sendStop()
            waitUntil {
                coord.remoteControl.value.activeTarget
                    ?.nowPlaying == null
            }
            assertEquals(listCallsAfterNext, gw.listCalls)
        }
    }

    private fun withCoordinator(
        isTv: () -> Boolean = { false },
        currentGeneration: () -> Long = { 1L },
        onLaunch: (ServerPushEvent.RemotePlay) -> Unit = {},
        onAuthError: (Throwable, Long) -> Unit = { _, _ -> },
        onCommandFailed: () -> Unit = {},
        pollIntervalMs: Long = 5_000L,
        commandSyncDelaysMs: List<Long> = emptyList(),
        block: suspend (CoroutineScope, FakeRemoteControlGateway, RemoteControlCoordinator) -> Unit,
    ) {
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                val gw = FakeRemoteControlGateway()
                val coord =
                    RemoteControlCoordinator(
                        scope = scope,
                        gateway = { gw },
                        isTv = isTv,
                        currentGeneration = currentGeneration,
                        onLaunchLocalPlayback = onLaunch,
                        onSessionAuthError = onAuthError,
                        onCommandFailed = onCommandFailed,
                        pollIntervalMs = pollIntervalMs,
                        foregroundRetryDelayMs = 20L,
                        commandSyncDelaysMs = commandSyncDelaysMs,
                    )
                block(scope, gw, coord)
            } finally {
                scope.cancel()
            }
        }
    }

    private suspend fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 1_000L
        while (!condition() && System.currentTimeMillis() < deadline) delay(5L)
        assertTrue("Condition timed out", condition())
    }

    @OptIn(UnstableApi::class)
    private fun waitUntilPlayerState(
        controller: PlayerController,
        playing: Boolean,
    ) {
        val deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos()
        while (System.nanoTime() < deadline) {
            if (controller.player.isPlaying == playing && controller.hudState.isPlaying == playing) return
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5L)
        }
        assertEquals(playing, controller.player.isPlaying)
    }

    private fun sampleSession(
        sessionId: String,
        deviceId: String,
        nowPlaying: RemoteNowPlaying? = null,
    ): RemoteSession =
        RemoteSession(
            sessionId = sessionId,
            deviceId = deviceId,
            deviceName = "Living Room TV",
            clientName = "Butterfin",
            userName = "alice",
            supportsAudioStreamSelection = true,
            supportsSubtitleStreamSelection = true,
            nowPlaying = nowPlaying,
        )

    private fun sampleNowPlaying(
        itemId: String,
        title: String,
        positionMs: ULong,
        isEpisode: Boolean = false,
        audioTracks: List<AudioTrack> = emptyList(),
        subtitleTracks: List<SubtitleTrack> = emptyList(),
        selectedSubtitle: SubtitleSelection = SubtitleSelection.Off,
    ): RemoteNowPlaying =
        RemoteNowPlaying(
            itemId = itemId,
            title = title,
            subtitle = null,
            isEpisode = isEpisode,
            positionMs = positionMs,
            durationMs = 180_000uL,
            isPaused = false,
            imageUrl = null,
            audioTracks = audioTracks,
            subtitleTracks = subtitleTracks,
            selectedAudioIndex = null,
            selectedSubtitle = selectedSubtitle,
        )

    private fun sampleSessionSummary(): SessionSummary =
        SessionSummary(
            accountId = "acc-1",
            serverId = "srv-1",
            serverUrl = "http://jf.local:8096",
            localUrl = "http://jf.local:8096",
            remoteUrl = null,
            activeEndpointKind = ServerEndpointKind.LOCAL,
            serverName = "Home",
            userId = "user-1",
            username = "alice",
            avatarUrl = null,
            hasPin = false,
        )

    private fun samplePlan(
        itemId: String,
        playSessionId: String,
    ): PlaybackPlan =
        PlaybackPlan(
            itemId = itemId,
            mediaSourceId = "src-$itemId",
            playSessionId = playSessionId,
            title = "Title",
            subtitle = null,
            streamUrl = "http://127.0.0.1:1/$itemId.mkv",
            authHeader = "MediaBrowser Token=\"test\"",
            playMethod = PlayMethod.DIRECT_PLAY,
            isHls = false,
            resumePositionMs = 0uL,
            durationMs = 600_000uL,
            audioTracks = emptyList(),
            subtitleTracks = emptyList(),
            previousEpisode = null,
            nextEpisode = null,
            selectedAudioIndex = null,
            selectedSubtitle = SubtitleSelection.Off,
            maxBitrateBps = null,
            bitrateOptions = emptyList(),
            mediaVersions = emptyList(),
            mediaInfo = MediaStreamInfo("MKV", 8_000_000u, "H264", 1920u, 1080u, 24f, null, "AAC", 2u, "ENG"),
            trickplay = null,
            chapters = emptyList(),
            segments = emptyList(),
            artworkUrl = null,
            mediaKind = MediaKind.MOVIE,
        )
}
