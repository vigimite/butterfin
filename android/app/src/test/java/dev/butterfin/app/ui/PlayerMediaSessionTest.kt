package dev.butterfin.app.ui

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.state.AppEvent
import dev.butterfin.app.ui.player.MEDIA_SESSION_ID
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.player.buildPlaybackMediaMetadata
import dev.butterfin.app.ui.player.parseArtworkUri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import uniffi.butterfin_core.AdjacentEpisode
import uniffi.butterfin_core.DownloadQuality
import uniffi.butterfin_core.ItemSubtitle
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaStreamInfo
import uniffi.butterfin_core.PlaybackEvent
import uniffi.butterfin_core.PlaybackMode
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.SubtitleSelection
import java.time.Duration

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayerMediaSessionTest {
    @Test
    fun buildsRichMediaMetadataForMoviesEpisodesAndNullOrInvalidArtwork() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val movieArtUrl = "https://jf.local/Items/mov-1/Images/Primary?maxWidth=320&quality=85&format=webp&tag=abc"
        val moviePlan =
            mediaSessionTestPlan(
                itemId = "mov-1",
                playSessionId = "sess-mov-1",
                title = "Blade Runner 2049",
                subtitle = ItemSubtitle.Year(2017u),
                durationMs = 9_800_000L,
                artworkUrl = movieArtUrl,
                mediaKind = MediaKind.MOVIE,
            )
        val movieMetadata = buildPlaybackMediaMetadata(context, moviePlan)
        assertEquals("Blade Runner 2049", movieMetadata.title)
        assertEquals("Blade Runner 2049", movieMetadata.displayTitle)
        assertEquals("2017", movieMetadata.subtitle)
        assertEquals("2017", movieMetadata.artist)
        assertNull(movieMetadata.albumTitle)
        assertEquals(2017, movieMetadata.recordingYear)
        assertEquals(9_800_000L, movieMetadata.durationMs)
        assertEquals(movieArtUrl.toUri(), movieMetadata.artworkUri)
        assertEquals(MediaMetadata.MEDIA_TYPE_MOVIE, movieMetadata.mediaType)

        val episodeArtUrl =
            "http://192.168.1.10:8096/Items/ep-4/Images/Primary?maxWidth=560&quality=85&format=webp&tag=e4"
        val episodePlan =
            mediaSessionTestPlan(
                itemId = "ep-4",
                playSessionId = "sess-ep-4",
                title = "Severance",
                subtitle =
                    ItemSubtitle.Episode(
                        seasonNumber = 1u,
                        episodeNumber = 4u,
                        episodeTitle = "The You You Are",
                    ),
                artworkUrl = episodeArtUrl,
                mediaKind = MediaKind.EPISODE,
            )
        val episodeMetadata = buildPlaybackMediaMetadata(context, episodePlan)
        assertEquals("The You You Are", episodeMetadata.title)
        assertEquals("The You You Are", episodeMetadata.displayTitle)
        assertEquals("Severance · S1 E4", episodeMetadata.subtitle)
        assertEquals("Severance · S1 E4", episodeMetadata.artist)
        assertEquals("Severance", episodeMetadata.albumTitle)
        assertEquals(episodeArtUrl.toUri(), episodeMetadata.artworkUri)
        assertEquals(MediaMetadata.MEDIA_TYPE_TV_SHOW, episodeMetadata.mediaType)

        val untitledEpisodeMetadata =
            buildPlaybackMediaMetadata(
                context,
                episodePlan.copy(
                    subtitle = ItemSubtitle.Episode(seasonNumber = 2u, episodeNumber = 1u, episodeTitle = null),
                    artworkUrl = null,
                ),
            )
        assertEquals("Severance", untitledEpisodeMetadata.title)
        assertEquals("S2 E1", untitledEpisodeMetadata.subtitle)
        assertEquals("S2 E1", untitledEpisodeMetadata.artist)
        assertEquals("Severance", untitledEpisodeMetadata.albumTitle)
        assertNull(untitledEpisodeMetadata.artworkUri)
        assertEquals(MediaMetadata.MEDIA_TYPE_TV_SHOW, untitledEpisodeMetadata.mediaType)

        val invalidArtworkMetadata =
            buildPlaybackMediaMetadata(
                context,
                moviePlan.copy(
                    subtitle = null,
                    artworkUrl = "file:///data/local/poster.jpg",
                    mediaKind = MediaKind.OTHER,
                ),
            )
        assertNull(invalidArtworkMetadata.artworkUri)
        assertNull(invalidArtworkMetadata.subtitle)
        assertEquals(MediaMetadata.MEDIA_TYPE_VIDEO, invalidArtworkMetadata.mediaType)

        val blankArtworkFallbackMetadata =
            buildPlaybackMediaMetadata(
                context,
                episodePlan.copy(
                    artworkUrl = "   ",
                    mediaKind = null,
                ),
            )
        assertNull(blankArtworkFallbackMetadata.artworkUri)
        assertEquals(MediaMetadata.MEDIA_TYPE_TV_SHOW, blankArtworkFallbackMetadata.mediaType)
    }

    @Test
    fun parseArtworkUriAllowsLocalFilesOnlyForOfflinePlayback() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val localPoster = "file:///data/user/0/dev.butterfin.app/files/downloads/dl-1/poster.webp"
        val httpPoster = "https://jf.local/Items/mov-1/Images/Primary"

        assertEquals(httpPoster.toUri(), parseArtworkUri(httpPoster, allowLocalFile = false))
        assertEquals(httpPoster.toUri(), parseArtworkUri(httpPoster, allowLocalFile = true))
        assertNull(parseArtworkUri(localPoster, allowLocalFile = false))
        assertEquals(localPoster.toUri(), parseArtworkUri(localPoster, allowLocalFile = true))
        assertNull(parseArtworkUri("content://media/external/images/1", allowLocalFile = true))
        assertNull(parseArtworkUri("   ", allowLocalFile = true))

        val basePlan =
            mediaSessionTestPlan(
                itemId = "mov-offline",
                playSessionId = "sess-offline",
                title = "Dune",
                artworkUrl = localPoster,
                mediaKind = MediaKind.MOVIE,
            )
        assertNull(buildPlaybackMediaMetadata(context, basePlan).artworkUri)
        assertEquals(
            localPoster.toUri(),
            buildPlaybackMediaMetadata(
                context,
                basePlan.copy(mode = PlaybackMode.OfflineOriginal(downloadId = "dl-1")),
            ).artworkUri,
        )
        assertEquals(
            localPoster.toUri(),
            buildPlaybackMediaMetadata(
                context,
                basePlan.copy(
                    mode =
                        PlaybackMode.OfflineTranscoded(
                            downloadId = "dl-1",
                            quality = DownloadQuality.HIGH1080P,
                        ),
                ),
            ).artworkUri,
        )
    }

    @Test
    fun mediaItemPopulatesMetadataOnAttachAndUpdatesAcrossApplyPlan() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val moviePlan =
            mediaSessionTestPlan(
                itemId = "mov-1",
                playSessionId = "sess-mov-1",
                title = "Arrival",
                subtitle = ItemSubtitle.Year(2016u),
                artworkUrl = "https://jf.local/Items/mov-1/Images/Primary?maxWidth=320&quality=85&format=webp&tag=m1",
                mediaKind = MediaKind.MOVIE,
            )
        val episodePlan =
            mediaSessionTestPlan(
                itemId = "ep-2",
                playSessionId = "sess-ep-2",
                title = "Severance",
                subtitle = ItemSubtitle.Episode(seasonNumber = 1u, episodeNumber = 2u, episodeTitle = "Half Loop"),
                artworkUrl = "https://jf.local/Items/ep-2/Images/Primary?maxWidth=560&quality=85&format=webp&tag=e2",
                mediaKind = MediaKind.EPISODE,
            )

        val controller =
            PlayerController(
                context = context,
                initialPlan = moviePlan,
                dispatch = {},
            )
        val detach = controller.attach()
        try {
            val initialItem = controller.player.currentMediaItem
            assertNotNull(initialItem)
            assertEquals("mov-1", initialItem!!.mediaId)
            assertEquals("Arrival", initialItem.mediaMetadata.title)
            assertEquals("2016", initialItem.mediaMetadata.subtitle)
            assertEquals(MediaMetadata.MEDIA_TYPE_MOVIE, initialItem.mediaMetadata.mediaType)
            assertEquals(moviePlan.artworkUrl!!.toUri(), initialItem.mediaMetadata.artworkUri)

            controller.applyPlan(episodePlan)
            val updatedItem = controller.player.currentMediaItem
            assertNotNull(updatedItem)
            assertEquals("ep-2", updatedItem!!.mediaId)
            assertEquals("Half Loop", updatedItem.mediaMetadata.title)
            assertEquals("Severance · S1 E2", updatedItem.mediaMetadata.subtitle)
            assertEquals(MediaMetadata.MEDIA_TYPE_TV_SHOW, updatedItem.mediaMetadata.mediaType)
            assertEquals(episodePlan.artworkUrl!!.toUri(), updatedItem.mediaMetadata.artworkUri)
        } finally {
            detach()
        }
    }

    @Test
    fun forwardingPlayerAdvertisesNextAndPreviousCommandsAccuratelyAcrossApplyPlan() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val ep1 = AdjacentEpisode(id = "ep-1", seasonNumber = 1u, episodeNumber = 1u, title = "Ep 1", imageUrl = null)
        val ep2 = AdjacentEpisode(id = "ep-2", seasonNumber = 1u, episodeNumber = 2u, title = "Ep 2", imageUrl = null)
        val ep3 = AdjacentEpisode(id = "ep-3", seasonNumber = 1u, episodeNumber = 3u, title = "Ep 3", imageUrl = null)

        val moviePlan =
            mediaSessionTestPlan(
                itemId = "mov-1",
                playSessionId = "sess-mov",
                title = "Dune",
                previousEpisode = null,
                nextEpisode = null,
                mediaKind = MediaKind.MOVIE,
            )
        val episode1Plan =
            mediaSessionTestPlan(
                itemId = "ep-1",
                playSessionId = "sess-ep-1",
                title = "Show",
                previousEpisode = null,
                nextEpisode = ep2,
                mediaKind = MediaKind.EPISODE,
            )
        val episode2Plan =
            mediaSessionTestPlan(
                itemId = "ep-2",
                playSessionId = "sess-ep-2",
                title = "Show",
                previousEpisode = ep1,
                nextEpisode = ep3,
                mediaKind = MediaKind.EPISODE,
            )
        val finalePlan =
            mediaSessionTestPlan(
                itemId = "ep-3",
                playSessionId = "sess-ep-3",
                title = "Show",
                previousEpisode = ep2,
                nextEpisode = null,
                mediaKind = MediaKind.EPISODE,
            )

        val controller =
            PlayerController(
                context = context,
                initialPlan = moviePlan,
                dispatch = {},
            )
        val observedCommands = mutableListOf<Player.Commands>()
        val observedCommandEvents = mutableListOf<Player.Events>()
        val listener =
            object : Player.Listener {
                override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
                    observedCommands.add(availableCommands)
                }

                override fun onEvents(
                    player: Player,
                    events: Player.Events,
                ) {
                    if (events.contains(Player.EVENT_AVAILABLE_COMMANDS_CHANGED)) {
                        observedCommandEvents.add(events)
                    }
                }
            }
        controller.sessionPlayer.addListener(listener)
        val detach = controller.attach()
        try {
            prepareReadyPlayingMedia(controller, durationMs = 600_000L, positionMs = 30_000L)

            assertTrue(controller.player.availableCommands.contains(Player.COMMAND_SEEK_TO_PREVIOUS))
            assertFalse(controller.sessionPlayer.isCommandAvailable(Player.COMMAND_SET_REPEAT_MODE))
            assertFalse(controller.sessionPlayer.isCommandAvailable(Player.COMMAND_SET_SHUFFLE_MODE))
            assertFalse(controller.sessionPlayer.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH))
            assertFalse(controller.sessionPlayer.availableCommands.contains(Player.COMMAND_SET_REPEAT_MODE))
            assertFalse(controller.sessionPlayer.availableCommands.contains(Player.COMMAND_SET_SHUFFLE_MODE))
            assertFalse(controller.sessionPlayer.availableCommands.contains(Player.COMMAND_SET_SPEED_AND_PITCH))
            controller.sessionPlayer.setRepeatMode(Player.REPEAT_MODE_ONE)
            controller.sessionPlayer.setShuffleModeEnabled(true)
            controller.sessionPlayer.setPlaybackSpeed(2.0f)
            controller.sessionPlayer.setPlaybackParameters(PlaybackParameters(1.5f))
            assertEquals(Player.REPEAT_MODE_OFF, controller.player.repeatMode)
            assertFalse(controller.player.shuffleModeEnabled)
            assertEquals(1.0f, controller.player.playbackParameters.speed, 0.001f)

            assertFalse(controller.sessionPlayer.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
            assertFalse(controller.sessionPlayer.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM))
            assertFalse(controller.sessionPlayer.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
            assertFalse(controller.sessionPlayer.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
            assertFalse(controller.sessionPlayer.availableCommands.contains(Player.COMMAND_SEEK_TO_PREVIOUS))
            assertFalse(controller.sessionPlayer.availableCommands.contains(Player.COMMAND_SEEK_TO_NEXT))
            assertFalse(controller.sessionPlayer.hasPreviousMediaItem())
            assertFalse(controller.sessionPlayer.hasNextMediaItem())

            observedCommands.clear()
            observedCommandEvents.clear()
            controller.applyPlan(episode1Plan)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(controller.sessionPlayer.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
            assertTrue(controller.sessionPlayer.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
            assertFalse(controller.sessionPlayer.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
            assertFalse(controller.sessionPlayer.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM))
            assertTrue(controller.sessionPlayer.hasNextMediaItem())
            assertFalse(controller.sessionPlayer.hasPreviousMediaItem())
            assertTrue(observedCommands.isNotEmpty())
            assertTrue(observedCommands.last().contains(Player.COMMAND_SEEK_TO_NEXT))
            assertFalse(observedCommands.last().contains(Player.COMMAND_SEEK_TO_PREVIOUS))
            assertTrue(observedCommandEvents.isNotEmpty())

            observedCommands.clear()
            observedCommandEvents.clear()
            controller.applyPlan(episode2Plan)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(controller.sessionPlayer.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
            assertTrue(controller.sessionPlayer.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
            assertTrue(controller.sessionPlayer.hasNextMediaItem())
            assertTrue(controller.sessionPlayer.hasPreviousMediaItem())
            assertTrue(observedCommands.isNotEmpty())
            assertTrue(observedCommands.last().contains(Player.COMMAND_SEEK_TO_NEXT))
            assertTrue(observedCommands.last().contains(Player.COMMAND_SEEK_TO_PREVIOUS))
            assertTrue(observedCommandEvents.isNotEmpty())

            observedCommands.clear()
            observedCommandEvents.clear()
            controller.applyPlan(finalePlan)
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(controller.sessionPlayer.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
            assertFalse(controller.sessionPlayer.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
            assertTrue(controller.sessionPlayer.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
            assertTrue(controller.sessionPlayer.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM))
            assertFalse(controller.sessionPlayer.hasNextMediaItem())
            assertTrue(controller.sessionPlayer.hasPreviousMediaItem())
            assertTrue(observedCommands.isNotEmpty())
            assertFalse(observedCommands.last().contains(Player.COMMAND_SEEK_TO_NEXT))
            assertTrue(observedCommands.last().contains(Player.COMMAND_SEEK_TO_PREVIOUS))
            assertTrue(observedCommandEvents.isNotEmpty())
        } finally {
            controller.sessionPlayer.removeListener(listener)
            detach()
        }
    }

    @Test
    fun sessionPlayerForwardsCoreListenerCallbacksAndEvents() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nextEpisode =
            AdjacentEpisode(id = "ep-3", seasonNumber = 1u, episodeNumber = 3u, title = "Ep 3", imageUrl = null)
        val moviePlan =
            mediaSessionTestPlan(
                itemId = "mov-1",
                playSessionId = "sess-mov-1",
                title = "Dune",
                subtitle = ItemSubtitle.Year(2021u),
                mediaKind = MediaKind.MOVIE,
            )
        val episodePlan =
            mediaSessionTestPlan(
                itemId = "ep-2",
                playSessionId = "sess-ep-2",
                title = "Severance",
                subtitle = ItemSubtitle.Episode(seasonNumber = 1u, episodeNumber = 2u, episodeTitle = "Half Loop"),
                nextEpisode = nextEpisode,
                mediaKind = MediaKind.EPISODE,
            )

        val controller =
            PlayerController(
                context = context,
                initialPlan = moviePlan,
                dispatch = {},
            )
        val playingStates = mutableListOf<Boolean>()
        val playbackStates = mutableListOf<Int>()
        val metadataTitles = mutableListOf<CharSequence?>()
        val commandSnapshots = mutableListOf<Player.Commands>()
        val eventFlags = mutableSetOf<Int>()
        val eventPlayers = mutableListOf<Player>()
        val listener =
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    playingStates.add(isPlaying)
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    playbackStates.add(playbackState)
                }

                override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                    metadataTitles.add(mediaMetadata.title)
                }

                override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
                    commandSnapshots.add(availableCommands)
                }

                override fun onEvents(
                    player: Player,
                    events: Player.Events,
                ) {
                    eventPlayers.add(player)
                    for (index in 0 until events.size()) {
                        eventFlags.add(events.get(index))
                    }
                }
            }
        controller.sessionPlayer.addListener(listener)
        val detach = controller.attach()
        try {
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Dune" in metadataTitles)
            assertTrue(commandSnapshots.isNotEmpty())
            assertTrue(eventPlayers.isNotEmpty())
            assertTrue(eventPlayers.all { it === controller.sessionPlayer })

            prepareReadyPlayingMedia(controller, durationMs = 600_000L, positionMs = 30_000L)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(Player.STATE_READY in playbackStates)
            assertTrue(true in playingStates)

            controller.sessionPlayer.pause()
            waitUntilPaused(controller)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(false in playingStates)
            assertTrue(Player.EVENT_IS_PLAYING_CHANGED in eventFlags)
            assertTrue(Player.EVENT_PLAYBACK_STATE_CHANGED in eventFlags)

            eventFlags.clear()
            commandSnapshots.clear()
            controller.applyPlan(episodePlan)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Half Loop" in metadataTitles)
            assertTrue(Player.EVENT_MEDIA_METADATA_CHANGED in eventFlags)
            assertTrue(Player.EVENT_AVAILABLE_COMMANDS_CHANGED in eventFlags)
            assertTrue(commandSnapshots.last().contains(Player.COMMAND_SEEK_TO_NEXT))
        } finally {
            controller.sessionPlayer.removeListener(listener)
            detach()
        }
    }

    @Test
    fun forwardingPlayerRoutesTransportSeekAndEpisodeSwitchesWithJellyfinReporting() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val events = mutableListOf<AppEvent>()
        val prevEpisode =
            AdjacentEpisode(id = "ep-1", seasonNumber = 1u, episodeNumber = 1u, title = "Ep 1", imageUrl = null)
        val nextEpisode =
            AdjacentEpisode(id = "ep-3", seasonNumber = 1u, episodeNumber = 3u, title = "Ep 3", imageUrl = null)
        val plan =
            mediaSessionTestPlan(
                itemId = "ep-2",
                playSessionId = "sess-ep-2",
                title = "Severance",
                subtitle = ItemSubtitle.Episode(seasonNumber = 1u, episodeNumber = 2u, episodeTitle = "Half Loop"),
                resumePositionMs = 60_000L,
                durationMs = 600_000L,
                previousEpisode = prevEpisode,
                nextEpisode = nextEpisode,
                mediaKind = MediaKind.EPISODE,
            )

        val controller =
            PlayerController(
                context = context,
                initialPlan = plan,
                dispatch = { events.add(it) },
                seekBackSeconds = 15,
                seekForwardSeconds = 45,
            )
        val detach = controller.attach()
        try {
            prepareReadyPlayingMedia(controller, durationMs = 600_000L, positionMs = 60_000L)
            assertEquals(15_000L, controller.sessionPlayer.seekBackIncrement)
            assertEquals(45_000L, controller.sessionPlayer.seekForwardIncrement)

            events.clear()
            controller.sessionPlayer.pause()
            waitUntilPaused(controller)
            assertTrue(
                events
                    .filterIsInstance<AppEvent.ReportPlayback>()
                    .any { it.event == PlaybackEvent.PAUSED },
            )

            controller.onLifecycleStop(suppressAutoPause = false)
            events.clear()
            controller.sessionPlayer.play()
            waitUntilPlaying(controller)
            assertTrue(
                events
                    .filterIsInstance<AppEvent.ReportPlayback>()
                    .any { it.event == PlaybackEvent.UNPAUSED },
            )

            events.clear()
            controller.sessionPlayer.seekTo(180_000L)
            shadowOf(Looper.getMainLooper()).idle()
            val seekReport = events.filterIsInstance<AppEvent.ReportPlayback>().lastOrNull()
            assertNotNull(seekReport)
            assertEquals(180_000L, seekReport!!.positionMs)
            assertEquals(PlaybackEvent.PROGRESS, seekReport.event)
            assertTrue(controller.player.currentPosition in 179_000L..185_000L)

            events.clear()
            controller.sessionPlayer.seekForward()
            shadowOf(Looper.getMainLooper()).idle()
            val forwardReport = events.filterIsInstance<AppEvent.ReportPlayback>().lastOrNull()
            assertNotNull(forwardReport)
            assertTrue(forwardReport!!.positionMs in 224_000L..230_000L)
            assertEquals(PlaybackEvent.PROGRESS, forwardReport.event)

            events.clear()
            controller.sessionPlayer.seekBack()
            shadowOf(Looper.getMainLooper()).idle()
            val backReport = events.filterIsInstance<AppEvent.ReportPlayback>().lastOrNull()
            assertNotNull(backReport)
            assertTrue(backReport!!.positionMs in 209_000L..216_000L)
            assertEquals(PlaybackEvent.PROGRESS, backReport.event)

            var notifiedBackMs: Long? = null
            var notifiedForwardMs: Long? = null
            var sawSeekIncrementEvents = false
            val seekListener =
                object : Player.Listener {
                    override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) {
                        notifiedBackMs = seekBackIncrementMs
                    }

                    override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) {
                        notifiedForwardMs = seekForwardIncrementMs
                    }

                    override fun onEvents(
                        player: Player,
                        events: Player.Events,
                    ) {
                        if (
                            events.contains(Player.EVENT_SEEK_BACK_INCREMENT_CHANGED) &&
                            events.contains(Player.EVENT_SEEK_FORWARD_INCREMENT_CHANGED)
                        ) {
                            sawSeekIncrementEvents = true
                        }
                    }
                }
            controller.sessionPlayer.addListener(seekListener)
            try {
                controller.updateSeekIntervals(seekBackSeconds = 5, seekForwardSeconds = 20)
                assertEquals(5_000L, controller.sessionPlayer.seekBackIncrement)
                assertEquals(20_000L, controller.sessionPlayer.seekForwardIncrement)
                assertEquals(5_000L, notifiedBackMs)
                assertEquals(20_000L, notifiedForwardMs)
                assertTrue(sawSeekIncrementEvents)
            } finally {
                controller.sessionPlayer.removeListener(seekListener)
            }

            events.clear()
            controller.sessionPlayer.seekTo(99, 120_000L)
            controller.sessionPlayer.seekToDefaultPosition(99)
            assertTrue(events.filterIsInstance<AppEvent.ReportPlayback>().isEmpty())

            events.clear()
            controller.sessionPlayer.seekToDefaultPosition()
            shadowOf(Looper.getMainLooper()).idle()
            val resetReport = events.filterIsInstance<AppEvent.ReportPlayback>().lastOrNull()
            assertNotNull(resetReport)
            assertEquals(0L, resetReport!!.positionMs)
            assertEquals(PlaybackEvent.PROGRESS, resetReport.event)

            events.clear()
            controller.setReloading(true)
            controller.sessionPlayer.pause()
            controller.sessionPlayer.play()
            controller.sessionPlayer.prepare()
            controller.sessionPlayer.seekTo(120_000L)
            controller.sessionPlayer.seekBack()
            controller.sessionPlayer.seekForward()
            controller.sessionPlayer.seekToDefaultPosition()
            controller.sessionPlayer.seekToNext()
            controller.sessionPlayer.seekToPrevious()
            assertTrue(events.isEmpty())
            controller.setReloading(false)

            events.clear()
            controller.handlePlayerError(
                PlaybackException(
                    "Connection refused",
                    null,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                ),
            )
            controller.sessionPlayer.seekTo(120_000L)
            controller.sessionPlayer.seekBack()
            controller.sessionPlayer.seekForward()
            controller.sessionPlayer.seekToDefaultPosition()
            assertTrue(events.filterIsInstance<AppEvent.ReportPlayback>().isEmpty())
            assertTrue(events.filterIsInstance<AppEvent.ReloadPlayback>().isEmpty())
            controller.sessionPlayer.play()
            assertEquals(1, events.filterIsInstance<AppEvent.ReloadPlayback>().size)

            events.clear()
            controller.sessionPlayer.seekToNext()
            assertEquals("ep-3", events.filterIsInstance<AppEvent.SwitchEpisode>().single().targetEpisodeId)

            events.clear()
            controller.sessionPlayer.seekToPrevious()
            assertEquals("ep-1", events.filterIsInstance<AppEvent.SwitchEpisode>().single().targetEpisodeId)

            events.clear()
            controller.sessionPlayer.seekToNextMediaItem()
            assertEquals("ep-3", events.filterIsInstance<AppEvent.SwitchEpisode>().single().targetEpisodeId)

            events.clear()
            controller.sessionPlayer.seekToPreviousMediaItem()
            assertEquals("ep-1", events.filterIsInstance<AppEvent.SwitchEpisode>().single().targetEpisodeId)

            controller.applyPlan(plan.copy(playSessionId = "sess-no-adj", previousEpisode = null, nextEpisode = null))
            events.clear()
            controller.sessionPlayer.seekToNext()
            controller.sessionPlayer.seekToPrevious()
            assertTrue(events.filterIsInstance<AppEvent.SwitchEpisode>().isEmpty())
        } finally {
            detach()
        }
    }

    @Test
    fun mediaSessionAttachesReleasesBeforePlayerAndAllowsImmediateRecreation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val plan = mediaSessionTestPlan(itemId = "mov-life", playSessionId = "sess-life", title = "Dune")

        val unattachedController =
            PlayerController(
                context = context,
                initialPlan = plan,
                dispatch = {},
            )
        assertNull(unattachedController.mediaSession)
        unattachedController.player.release()

        val firstController =
            PlayerController(
                context = context,
                initialPlan = plan,
                dispatch = {},
            )
        val detachFirst = firstController.attach()
        val firstSession = firstController.mediaSession
        assertNotNull(firstSession)
        assertEquals(MEDIA_SESSION_ID, firstSession!!.id)
        assertSame(firstController.sessionPlayer, firstSession.player)
        val sessionActivity = firstSession.sessionActivity
        assertNotNull(sessionActivity)
        val launchFlags = shadowOf(sessionActivity!!).savedIntent.flags
        assertTrue((launchFlags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertTrue((launchFlags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0)
        assertTrue((launchFlags and Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0)
        assertFalse(firstController.player.isReleased)

        detachFirst()
        assertNull(firstController.mediaSession)
        assertTrue(firstController.player.isReleased)

        val secondEvents = mutableListOf<AppEvent>()
        val secondController =
            PlayerController(
                context = context,
                initialPlan = plan.copy(playSessionId = "sess-life-2"),
                dispatch = { secondEvents.add(it) },
            )
        val detachSecond = secondController.attach()
        try {
            val secondSession = secondController.mediaSession
            assertNotNull(secondSession)
            assertEquals(MEDIA_SESSION_ID, secondSession!!.id)
            assertSame(secondController.sessionPlayer, secondSession.player)

            secondController.sessionPlayer.stop()
            assertEquals(1, secondEvents.filterIsInstance<AppEvent.ClosePlayback>().size)
            assertNull(secondController.mediaSession)
            assertFalse(secondController.player.playWhenReady)

            secondEvents.clear()
            secondController.player.stop()
            secondController.sessionPlayer.stop()
            secondController.sessionPlayer.prepare()
            secondController.sessionPlayer.seekTo(120_000L)
            secondController.sessionPlayer.seekBack()
            secondController.sessionPlayer.seekForward()
            secondController.sessionPlayer.play()
            assertTrue(secondEvents.isEmpty())
            assertEquals(Player.STATE_IDLE, secondController.player.playbackState)
        } finally {
            detachSecond()
        }
        assertNull(secondController.mediaSession)
        assertTrue(secondController.player.isReleased)
    }

    private fun prepareReadyPlayingMedia(
        controller: PlayerController,
        durationMs: Long,
        positionMs: Long,
    ) {
        controller.player.setMediaSource(SilenceMediaSource(durationMs * 1_000L), positionMs)
        controller.player.playWhenReady = true
        controller.player.prepare()
        waitUntilPlaying(controller)
    }

    private fun waitUntilPlaying(controller: PlayerController) {
        val deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos()
        while (!(controller.player.isPlaying && controller.hudState.isPlaying) && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5L)
        }
        assertTrue(controller.player.isPlaying)
        assertTrue(controller.hudState.isPlaying)
    }

    private fun waitUntilPaused(controller: PlayerController) {
        val deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos()
        while ((controller.player.isPlaying || controller.hudState.isPlaying) && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5L)
        }
        assertFalse(controller.player.isPlaying)
        assertFalse(controller.hudState.isPlaying)
    }
}

private fun mediaSessionTestPlan(
    itemId: String,
    playSessionId: String,
    title: String,
    subtitle: ItemSubtitle? = null,
    resumePositionMs: Long = 0L,
    durationMs: Long? = 600_000L,
    previousEpisode: AdjacentEpisode? = null,
    nextEpisode: AdjacentEpisode? = null,
    artworkUrl: String? = null,
    mediaKind: MediaKind? = null,
): PlaybackPlan =
    PlaybackPlan(
        itemId = itemId,
        mediaSourceId = "src-$itemId",
        playSessionId = playSessionId,
        title = title,
        subtitle = subtitle,
        streamUrl = "http://127.0.0.1:1/$itemId.mkv",
        authHeader = "MediaBrowser Token=\"test\"",
        mode = PlaybackMode.OnlineDirectPlay,
        resumePositionMs = resumePositionMs.toULong(),
        durationMs = durationMs?.toULong(),
        audioTracks = emptyList(),
        subtitleTracks = emptyList(),
        previousEpisode = previousEpisode,
        nextEpisode = nextEpisode,
        selectedAudioIndex = null,
        selectedSubtitle = SubtitleSelection.Off,
        maxBitrateBps = null,
        bitrateOptions = emptyList(),
        mediaVersions = emptyList(),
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
        artworkUrl = artworkUrl,
        mediaKind = mediaKind,
    )
