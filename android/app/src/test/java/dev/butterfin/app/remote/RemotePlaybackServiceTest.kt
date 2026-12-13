package dev.butterfin.app.remote

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.Clock
import androidx.media3.common.util.HandlerWrapper
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import com.google.common.collect.ImmutableList
import dev.butterfin.app.state.AppDestination
import dev.butterfin.app.state.AppUiState
import dev.butterfin.app.state.ReadyState
import dev.butterfin.app.state.RemoteControlState
import dev.butterfin.app.testPlaybackPlan
import dev.butterfin.app.testSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import uniffi.butterfin_core.ItemSubtitle
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.RemoteNowPlaying
import uniffi.butterfin_core.RemoteSession
import uniffi.butterfin_core.SubtitleSelection

@OptIn(UnstableApi::class)
private class MutableTestClock(
    var elapsedMs: Long = 1_000L,
) : Clock {
    override fun currentTimeMillis(): Long = elapsedMs

    override fun elapsedRealtime(): Long = elapsedMs

    override fun nanoTime(): Long = elapsedMs * 1_000_000L

    override fun uptimeMillis(): Long = elapsedMs

    override fun createHandler(
        looper: Looper,
        callback: Handler.Callback?,
    ): HandlerWrapper = Clock.DEFAULT.createHandler(looper, callback)

    override fun onThreadBlocked() = Unit
}

private class RecordingRemoteCommands : RemotePlaybackCommands {
    val events = mutableListOf<String>()

    override fun onPlay() {
        events.add("play")
    }

    override fun onPause(anchorPositionMs: Long) {
        events.add("pause:$anchorPositionMs")
    }

    override fun onSeekTo(positionMs: Long) {
        events.add("seek:$positionMs")
    }

    override fun onNextTrack() {
        events.add("next")
    }

    override fun onPreviousTrack() {
        events.add("previous")
    }

    override fun onStop() {
        events.add("stop")
    }
}

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RemotePlaybackServiceTest {
    @After
    fun resetBridge() {
        RemotePlaybackBridge.updateSnapshot(null)
    }

    @Test
    fun resolveSnapshotEnforcesMobileOnlyReadyStateAndSingleMediaSessionExclusion() {
        val target = sampleRemoteSession(nowPlaying = sampleNowPlaying(itemId = "mov-1", title = "Arrival"))
        val remote = RemoteControlState(activeTarget = target)
        val ready = ReadyState(session = testSession())
        val readyApp = AppUiState.Ready(ready)

        val resolved =
            requireNotNull(
                resolveRemotePlaybackSnapshot(isTv = false, appState = readyApp, remoteState = remote, capturedAtElapsedMs = 5_000L),
            )
        assertTrue(resolved.sameContentAs(resolved.copy(capturedAtElapsedMs = 99_000L)))

        val excludedCases =
            listOf(
                Triple(true, readyApp, remote),
                Triple(false, AppUiState.Booting(), remote),
                Triple(false, AppUiState.SignIn(), remote),
                Triple(false, AppUiState.ProfilePicker(accounts = emptyList()), remote),
                Triple(false, AppUiState.Ready(ready.copy(isOpeningPlayback = true)), remote),
                Triple(
                    false,
                    AppUiState.Ready(ready.copy(backStack = listOf(AppDestination.Player(testPlaybackPlan(mediaKind = MediaKind.MOVIE))))),
                    remote,
                ),
                Triple(false, readyApp, RemoteControlState(activeTarget = target.copy(nowPlaying = null))),
                Triple(false, readyApp, RemoteControlState(activeTarget = null)),
            )
        excludedCases.forEach { (isTv, appState, remoteState) ->
            assertNull(resolveRemotePlaybackSnapshot(isTv = isTv, appState = appState, remoteState = remoteState))
        }
    }

    @Test
    fun remoteSessionPlayerContractHandlesExtrapolationCommandsRollbackAndDetachedState() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val clock = MutableTestClock(elapsedMs = 10_000L)
        val commands = RecordingRemoteCommands()
        val player = RemoteSessionPlayer(context = app, commands = { commands }, looper = Looper.getMainLooper(), clock = clock)

        assertEquals(Player.STATE_IDLE, player.playbackState)
        assertFalse(player.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))

        val movie =
            sampleSnapshot(
                nowPlaying = sampleNowPlaying("mov-1", "Dune", positionMs = 60_000uL, durationMs = 120_000uL),
                capturedAtElapsedMs = 10_000L,
            )
        player.updateSnapshot(movie)
        assertEquals(Player.STATE_READY, player.playbackState)
        assertFalse(player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))

        clock.elapsedMs = 35_000L
        assertEquals(85_000L, player.currentPosition)
        clock.elapsedMs = 200_000L
        assertEquals(120_000L, player.currentPosition)

        clock.elapsedMs = 35_000L
        player.pause()
        assertFalse(player.playWhenReady)
        assertEquals(85_000L, player.currentPosition)
        clock.elapsedMs = 95_000L
        assertEquals(85_000L, player.currentPosition)

        player.clearOptimisticState()
        assertTrue(player.playWhenReady)

        player.seekBack()
        player.seekForward()
        player.seekTo(45_000L)
        player.stop()
        assertEquals(listOf("pause:85000", "seek:110000", "seek:120000", "seek:45000", "stop"), commands.events)

        val episode =
            sampleSnapshot(
                nowPlaying =
                    sampleNowPlaying(
                        "ep-2",
                        "Andor",
                        positionMs = 90_000uL,
                        durationMs = 2_400_000uL,
                        isPaused = true,
                        isEpisode = true,
                    ),
                capturedAtElapsedMs = 95_000L,
            )
        player.updateSnapshot(episode)
        assertTrue(player.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
        assertTrue(player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
        commands.events.clear()
        player.play()
        player.seekToPrevious()
        player.seekToNext()
        assertEquals(listOf("play", "previous", "next"), commands.events)

        val detached = RemoteSessionPlayer(context = app, commands = { null }, looper = Looper.getMainLooper(), clock = clock)
        detached.updateSnapshot(episode)
        detached.play()
        detached.seekTo(120_000L)
        assertFalse(detached.playWhenReady)
        assertEquals(90_000L, detached.currentPosition)
    }

    @Test
    fun serviceControllerGatesForegroundBindAndStopsAfterDeadBinding() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowApp = shadowOf(app)
        val controller = RemotePlaybackServiceController(app)
        val snapshot = sampleSnapshot(sampleNowPlaying("mov-1", "Dune"))

        controller.sync(snapshot = null, isForegrounded = true)
        assertFalse(controller.isBound)
        assertNull(shadowApp.nextStoppedService)

        controller.sync(snapshot = snapshot, isForegrounded = false)
        assertFalse(controller.isBound)

        controller.onForegrounded()
        assertTrue(controller.isBound)
        assertEquals(1, shadowApp.boundServiceConnections.size)

        controller.sync(snapshot = null, isForegrounded = false)
        assertFalse(controller.isBound)
        assertEquals(0, shadowApp.boundServiceConnections.size)
        assertEquals(RemotePlaybackService::class.java.name, shadowApp.nextStoppedService?.component?.className)

        controller.sync(snapshot = snapshot, isForegrounded = true)
        controller.serviceConnection.onBindingDied(ComponentName(app, RemotePlaybackService::class.java))
        assertFalse(controller.isBound)

        controller.sync(snapshot = null, isForegrounded = false)
        assertEquals(RemotePlaybackService::class.java.name, shadowApp.nextStoppedService?.component?.className)
    }

    @Test
    fun remotePlaybackServicePublishesEpisodeAndMovieControlsMetadataAndTeardown() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val commands = RecordingRemoteCommands()
        val episodeSnapshot =
            sampleSnapshot(
                nowPlaying =
                    sampleNowPlaying(
                        itemId = "ep-1",
                        title = "Severance",
                        subtitle = ItemSubtitle.Episode(1u, 4u, "The You You Are"),
                        isEpisode = true,
                        imageUrl = "https://jf.local/Items/ep-1/Images/Primary?maxWidth=320",
                    ),
            )
        val movieSnapshot =
            sampleSnapshot(
                nowPlaying =
                    sampleNowPlaying(
                        itemId = "mov-1",
                        title = "Dune",
                        subtitle = ItemSubtitle.Year(2021u),
                        isPaused = true,
                        imageUrl = "file:///etc/passwd",
                    ),
                seekBackSeconds = 15,
            )
        val notificationManager = requireNotNull(app.getSystemService(NotificationManager::class.java))
        val buttonInspector =
            object : DefaultMediaNotificationProvider(app) {
                fun resolveButtons(
                    session: MediaSession,
                    showPauseButton: Boolean,
                ): ImmutableList<CommandButton> =
                    getMediaButtons(session, session.player.availableCommands, session.mediaButtonPreferences, showPauseButton)
            }

        RemotePlaybackBridge.attachController(commands)
        RemotePlaybackBridge.updateSnapshot(episodeSnapshot)
        val serviceController = Robolectric.buildService(RemotePlaybackService::class.java).create()
        val service = serviceController.get()
        try {
            shadowOf(Looper.getMainLooper()).idle()
            val session = requireNotNull(service.mediaSession)
            assertEquals(REMOTE_MEDIA_SESSION_ID, session.id)
            assertTrue(service.isSessionAdded(session))

            val episodeMeta = session.player.mediaMetadata
            assertEquals("The You You Are", episodeMeta.title)
            assertEquals("Living Room TV · Severance · S1 E4", episodeMeta.subtitle)
            assertEquals("https://jf.local/Items/ep-1/Images/Primary?maxWidth=320".toUri(), episodeMeta.artworkUri)
            assertEquals(MediaMetadata.MEDIA_TYPE_TV_SHOW, episodeMeta.mediaType)

            val episodeButtons = buttonInspector.resolveButtons(session, showPauseButton = true)
            assertEquals(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, episodeButtons[0].playerCommand)
            assertEquals(Player.COMMAND_PLAY_PAUSE, episodeButtons[1].playerCommand)
            assertEquals(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, episodeButtons[2].playerCommand)
            assertTrue(CommandButton.ICON_SKIP_BACK_10 in episodeButtons.map { it.icon })
            assertTrue(CommandButton.ICON_SKIP_FORWARD_30 in episodeButtons.map { it.icon })

            RemotePlaybackBridge.updateSnapshot(movieSnapshot)
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(session.player.mediaMetadata.artworkUri)
            val movieButtons = buttonInspector.resolveButtons(session, showPauseButton = false)
            assertFalse(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM in movieButtons.map { it.playerCommand })
            assertEquals(CommandButton.ICON_SKIP_BACK_15, movieButtons[0].icon)
            assertEquals(Player.COMMAND_PLAY_PAUSE, movieButtons[1].playerCommand)
            assertEquals(CommandButton.ICON_SKIP_FORWARD_30, movieButtons[2].icon)
            assertEquals(CommandButton.ICON_STOP, movieButtons[3].icon)

            notificationManager.notify(REMOTE_NOTIFICATION_ID, Notification.Builder(app, REMOTE_NOTIFICATION_CHANNEL_ID).build())
            RemotePlaybackBridge.updateSnapshot(null)
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(service.mediaSession)
            assertNull(shadowOf(notificationManager).getNotification(REMOTE_NOTIFICATION_ID))

            RemotePlaybackBridge.updateSnapshot(movieSnapshot)
            shadowOf(Looper.getMainLooper()).idle()
            assertNotNull(service.mediaSession)
            notificationManager.notify(REMOTE_NOTIFICATION_ID, Notification.Builder(app, REMOTE_NOTIFICATION_CHANNEL_ID).build())
            service.onTaskRemoved(null)
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(RemotePlaybackBridge.snapshot.value)
            assertNull(service.mediaSession)
            assertNull(shadowOf(notificationManager).getNotification(REMOTE_NOTIFICATION_ID))
        } finally {
            RemotePlaybackBridge.detachController(commands)
            serviceController.destroy()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}

private fun sampleSnapshot(
    nowPlaying: RemoteNowPlaying,
    seekBackSeconds: Int = 10,
    seekForwardSeconds: Int = 30,
    capturedAtElapsedMs: Long = 1_000L,
): RemotePlaybackSnapshot =
    RemotePlaybackSnapshot("tv-1", "Living Room TV", nowPlaying, seekBackSeconds, seekForwardSeconds, capturedAtElapsedMs)

private fun sampleNowPlaying(
    itemId: String,
    title: String,
    positionMs: ULong = 30_000uL,
    durationMs: ULong? = 3_600_000uL,
    isPaused: Boolean = false,
    isEpisode: Boolean = false,
    subtitle: ItemSubtitle? = null,
    imageUrl: String? = null,
): RemoteNowPlaying =
    RemoteNowPlaying(
        itemId,
        title,
        subtitle,
        isEpisode,
        positionMs,
        durationMs,
        isPaused,
        imageUrl,
        emptyList(),
        emptyList(),
        null,
        SubtitleSelection.Off,
    )

private fun sampleRemoteSession(nowPlaying: RemoteNowPlaying?): RemoteSession =
    RemoteSession("sess-1", "tv-1", "Living Room TV", "Butterfin TV", "alice", true, true, nowPlaying)
