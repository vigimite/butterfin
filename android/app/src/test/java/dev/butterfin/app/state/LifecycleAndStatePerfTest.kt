package dev.butterfin.app.state

import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.ui.player.PlaybackLoopMode
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.ui.player.resolvePlaybackLoopMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import uniffi.butterfin_core.CardAspect
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.EpisodeItem
import uniffi.butterfin_core.FavoritesFeed
import uniffi.butterfin_core.ItemDetail
import uniffi.butterfin_core.ItemMetadata
import uniffi.butterfin_core.LanguagePreferences
import uniffi.butterfin_core.LibraryKind
import uniffi.butterfin_core.MediaBadges
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaRail
import uniffi.butterfin_core.MediaStreamInfo
import uniffi.butterfin_core.PlayMethod
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.QuickConnectSession
import uniffi.butterfin_core.RailKind
import uniffi.butterfin_core.SeriesOverview
import uniffi.butterfin_core.ServerConnectionInfo
import uniffi.butterfin_core.ServerInfo
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.SubtitleMode
import uniffi.butterfin_core.SubtitleSelection
import java.time.Duration

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LifecycleAndStatePerfTest {
    @Test
    fun mapItemStatePreservesReferencesForUntouchedRailsAndMaps() {
        val cwCard = sampleCard(id = "mov-1", title = "Arrival", isPlayed = false, isFavorite = true)
        val latestCard = sampleCard(id = "mov-2", title = "Dune", isPlayed = false, isFavorite = false)
        val otherCard = sampleCard(id = "mov-3", title = "Blade Runner", isPlayed = false, isFavorite = false)
        val episode = sampleEpisode(id = "ep-1", title = "Pilot")
        val detail = sampleDetail(id = "mov-2", title = "Dune", similar = listOf(otherCard))

        val initial =
            ReadyState(
                session = sampleSession(),
                home =
                    HomeState(
                        rails =
                            listOf(
                                MediaRail(
                                    id = "continue-watching",
                                    kind = RailKind.ContinueWatching,
                                    items = listOf(cwCard),
                                ),
                                MediaRail(
                                    id = "latest-movies",
                                    kind = RailKind.Latest("Movies"),
                                    items = listOf(latestCard),
                                ),
                            ),
                    ),
                library =
                    LibraryState(
                        libraryId = "lib-movies",
                        name = "Movies",
                        kind = LibraryKind.MOVIES,
                        items = listOf(latestCard),
                    ),
                cachedLibrariesById =
                    mapOf(
                        "lib-other" to
                            LibraryState(
                                libraryId = "lib-other",
                                name = "Other",
                                items = listOf(otherCard),
                            ),
                    ),
                search = SearchState(query = "Dune", results = listOf(latestCard), hasSearched = true),
                seriesById =
                    mapOf(
                        "ser-1" to
                            SeriesState(
                                seriesId = "ser-1",
                                overview = sampleSeriesOverview("ser-1", listOf(episode)),
                            ),
                    ),
                detailById =
                    mapOf(
                        "mov-2" to DetailState(itemId = "mov-2", detail = detail),
                    ),
                collectionById =
                    mapOf(
                        "col-1" to CollectionState(collectionId = "col-1", items = listOf(otherCard)),
                    ),
                genreByName =
                    mapOf(
                        "Sci-Fi" to GenreState(genre = "Sci-Fi", items = listOf(otherCard)),
                    ),
            )

        val untouched = initial.withItemPlayed("mov-missing", played = true)
        assertSame(initial.home, untouched.home)
        assertSame(initial.home.rails, untouched.home.rails)
        assertSame(initial.library, untouched.library)
        assertSame(initial.cachedLibrariesById, untouched.cachedLibrariesById)
        assertSame(initial.search, untouched.search)
        assertSame(initial.seriesById, untouched.seriesById)
        assertSame(initial.detailById, untouched.detailById)
        assertSame(initial.collectionById, untouched.collectionById)
        assertSame(initial.genreByName, untouched.genreByName)

        val updatedCw = initial.withItemPlayed("mov-1", played = true)
        val updatedCwRail = updatedCw.home.rails[0]
        assertTrue(updatedCwRail.items.single().isPlayed)
        assertSame(initial.home.rails[1], updatedCw.home.rails[1])
        assertSame(initial.library, updatedCw.library)
        assertSame(initial.cachedLibrariesById, updatedCw.cachedLibrariesById)
        assertSame(initial.search, updatedCw.search)
        assertSame(initial.seriesById, updatedCw.seriesById)
        assertSame(initial.detailById, updatedCw.detailById)
        assertSame(initial.collectionById, updatedCw.collectionById)
        assertSame(initial.genreByName, updatedCw.genreByName)

        val noopFavorite = initial.withItemFavorite("mov-1", favorite = true)
        assertSame(initial.home, noopFavorite.home)
        assertSame(initial.home.rails, noopFavorite.home.rails)
    }

    @Test
    fun normalizedForSuspendClearsTransientLoadingAndScanFlagsWhilePreservingData() {
        val card = sampleCard(id = "mov-1", title = "Arrival")
        val plan = samplePlaybackPlan()
        val optimisticLanguagePrefs =
            LanguagePreferences(
                audioLanguage = "jpn",
                subtitleLanguage = "eng",
                subtitleMode = SubtitleMode.SMART,
                rememberAudioSelections = true,
                rememberSubtitleSelections = true,
            )
        val confirmedLanguagePrefs =
            LanguagePreferences(
                audioLanguage = "eng",
                subtitleLanguage = null,
                subtitleMode = SubtitleMode.DEFAULT,
                rememberAudioSelections = true,
                rememberSubtitleSelections = false,
            )
        val busy =
            ReadyState(
                session = sampleSession(),
                languageSettings =
                    LanguageSettingsState(
                        preferences = optimisticLanguagePrefs,
                        isLoading = true,
                        isUpdating = true,
                    ),
                libraryScan =
                    LibraryScanState(
                        canScan = true,
                        isTriggering = true,
                        isRunning = true,
                        progressPercent = 42.5f,
                        completedRecently = false,
                    ),
                accountPin = AccountPinState(flow = AccountPinFlow.Set, step = AccountPinStep.EnterNew),
                backStack = listOf(AppDestination.Home, AppDestination.Player(plan = plan, isReloading = true)),
                home =
                    HomeState(
                        rails =
                            listOf(
                                MediaRail(
                                    id = "latest",
                                    kind = RailKind.Latest("Movies"),
                                    items = listOf(card),
                                ),
                            ),
                        isRefreshing = true,
                    ),
                favorites =
                    FavoritesState(
                        feed = FavoritesFeed(movies = listOf(card), series = emptyList(), episodes = emptyList()),
                        isLoading = true,
                        hasLoaded = true,
                    ),
                library =
                    LibraryState(
                        libraryId = "lib-movies",
                        name = "Movies",
                        items = listOf(card),
                        isLoading = true,
                        isRefreshing = true,
                        isLoadingMore = true,
                        isLoadingFilterOptions = true,
                    ),
                seriesById =
                    mapOf(
                        "ser-1" to SeriesState(seriesId = "ser-1", isLoading = true, isLoadingSeason = true),
                    ),
                detailById =
                    mapOf(
                        "mov-1" to
                            DetailState(
                                itemId = "mov-1",
                                isLoading = true,
                                isUpdatingPlayed = true,
                                isUpdatingFavorite = true,
                            ),
                    ),
                collectionById =
                    mapOf(
                        "col-1" to CollectionState(collectionId = "col-1", items = listOf(card), isLoading = true),
                    ),
                genreByName =
                    mapOf(
                        "Sci-Fi" to GenreState(genre = "Sci-Fi", items = listOf(card), isLoading = true),
                    ),
                search = SearchState(query = "Arrival", results = listOf(card), isSearching = true),
                contextMenu =
                    ItemContextMenu(
                        itemId = card.id,
                        title = card.title,
                        kind = card.kind,
                    ),
                isOpeningPlayback = true,
            )

        val suspended = busy.normalizedForSuspend()
        assertFalse(suspended.isOpeningPlayback)
        assertNull(suspended.accountPin)
        assertNull(suspended.contextMenu)
        assertFalse(suspended.home.isRefreshing)
        assertEquals(busy.home.rails, suspended.home.rails)
        assertFalse(suspended.favorites.isLoading)
        assertEquals(busy.favorites.feed, suspended.favorites.feed)
        val suspendedLibrary = requireNotNull(suspended.library)
        assertFalse(suspendedLibrary.isLoading)
        assertFalse(suspendedLibrary.isRefreshing)
        assertFalse(suspendedLibrary.isLoadingMore)
        assertFalse(suspendedLibrary.isLoadingFilterOptions)
        assertEquals(listOf(card), suspendedLibrary.items)
        assertFalse(suspended.search.isSearching)
        assertFalse(suspended.languageSettings.isLoading)
        assertFalse(suspended.languageSettings.isUpdating)
        assertEquals(optimisticLanguagePrefs, suspended.languageSettings.preferences)
        assertTrue(suspended.libraryScan.canScan)
        assertFalse(suspended.libraryScan.isTriggering)
        assertFalse(suspended.libraryScan.isRunning)
        assertNull(suspended.libraryScan.progressPercent)
        assertFalse(suspended.seriesById.getValue("ser-1").isLoading)
        assertFalse(suspended.seriesById.getValue("ser-1").isLoadingSeason)
        assertFalse(suspended.detailById.getValue("mov-1").isLoading)
        assertFalse(suspended.detailById.getValue("mov-1").isUpdatingPlayed)
        assertFalse(suspended.detailById.getValue("mov-1").isUpdatingFavorite)
        assertFalse(suspended.collectionById.getValue("col-1").isLoading)
        assertFalse(suspended.genreByName.getValue("Sci-Fi").isLoading)
        assertFalse((suspended.backStack.last() as AppDestination.Player).isReloading)

        assertSame(suspended, suspended.normalizedForSuspend())

        val reconciledDone =
            suspended.reconcileLanguageSettings(
                confirmedPrefs = confirmedLanguagePrefs,
                hasPendingUpdates = false,
            )
        assertEquals(confirmedLanguagePrefs, reconciledDone.languageSettings.preferences)
        assertFalse(reconciledDone.languageSettings.isUpdating)
        assertSame(
            reconciledDone,
            reconciledDone.reconcileLanguageSettings(
                confirmedPrefs = confirmedLanguagePrefs,
                hasPendingUpdates = false,
            ),
        )

        val reconciledInFlight =
            suspended.reconcileLanguageSettings(
                confirmedPrefs = confirmedLanguagePrefs,
                hasPendingUpdates = true,
            )
        assertEquals(optimisticLanguagePrefs, reconciledInFlight.languageSettings.preferences)
        assertTrue(reconciledInFlight.languageSettings.isUpdating)
    }

    @Test
    fun libraryScanAndQuickConnectPollingPoliciesRespectLifecycleAndBounds() {
        val settingsSearchStack = listOf(AppDestination.Settings, AppDestination.Search)
        assertFalse(shouldPollLibraryScan(isAppForegrounded = true, currentDestination = settingsSearchStack.last()))
        assertTrue(
            shouldPollLibraryScan(
                isAppForegrounded = true,
                currentDestination = settingsSearchStack.dropLast(1).last(),
            ),
        )
        assertTrue(shouldPollLibraryScan(isAppForegrounded = true, currentDestination = AppDestination.Settings))
        assertFalse(shouldPollLibraryScan(isAppForegrounded = false, currentDestination = AppDestination.Settings))
        assertFalse(shouldPollLibraryScan(isAppForegrounded = true, currentDestination = AppDestination.Home))
        assertFalse(
            shouldPollLibraryScan(
                isAppForegrounded = true,
                currentDestination = AppDestination.Player(samplePlaybackPlan()),
            ),
        )
        assertFalse(shouldPollLibraryScan(isAppForegrounded = true, currentDestination = null))

        assertFalse(
            isQuickConnectPollExhausted(
                attempts = QUICK_CONNECT_MAX_POLL_ATTEMPTS - 1,
                elapsedMs = QUICK_CONNECT_MAX_DURATION_MS - 1L,
            ),
        )
        assertTrue(
            isQuickConnectPollExhausted(
                attempts = QUICK_CONNECT_MAX_POLL_ATTEMPTS,
                elapsedMs = 1_000L,
            ),
        )
        assertTrue(
            isQuickConnectPollExhausted(
                attempts = 1,
                elapsedMs = QUICK_CONNECT_MAX_DURATION_MS,
            ),
        )

        val connection =
            ServerConnectionInfo(
                info =
                    ServerInfo(
                        id = "srv-1",
                        serverName = "Jellyfin",
                        version = "10.10.0",
                        productName = "Jellyfin Server",
                        startupWizardCompleted = true,
                    ),
                serverUrl = "https://jf.local",
                quickConnectEnabled = true,
                publicUsers = emptyList(),
            )
        val qcSession = QuickConnectSession(secret = "sec-1", code = "123456")
        val activeQcSignIn =
            AppUiState.SignIn(
                connection = connection,
                authMode = SignInAuthMode.QuickConnect(session = qcSession),
            )

        assertTrue(shouldResumeQuickConnectPolling(isAppForegrounded = true, state = activeQcSignIn))
        assertFalse(shouldResumeQuickConnectPolling(isAppForegrounded = false, state = activeQcSignIn))
        assertFalse(
            shouldResumeQuickConnectPolling(
                isAppForegrounded = true,
                state = activeQcSignIn.copy(authMode = SignInAuthMode.QuickConnect(session = qcSession, isExpired = true)),
            ),
        )
        assertFalse(
            shouldResumeQuickConnectPolling(
                isAppForegrounded = true,
                state = activeQcSignIn.copy(authMode = SignInAuthMode.QuickConnect(session = qcSession, isCompleting = true)),
            ),
        )
        assertFalse(
            shouldResumeQuickConnectPolling(
                isAppForegrounded = true,
                state = activeQcSignIn.copy(authMode = SignInAuthMode.QuickConnect(isStarting = true)),
            ),
        )
        assertFalse(
            shouldResumeQuickConnectPolling(
                isAppForegrounded = true,
                state = activeQcSignIn.copy(connection = null),
            ),
        )
        assertFalse(
            shouldResumeQuickConnectPolling(
                isAppForegrounded = true,
                state = AppUiState.Ready(ReadyState(session = sampleSession())),
            ),
        )
    }

    @Test
    fun playbackLoopStopsWhenLifecycleStoppedAndPausedButRemainsActiveInPipAndForeground() {
        assertEquals(
            PlaybackLoopMode.Active,
            resolvePlaybackLoopMode(closed = false, isLifecycleStarted = true, isPlaying = true),
        )
        assertEquals(
            PlaybackLoopMode.Active,
            resolvePlaybackLoopMode(closed = false, isLifecycleStarted = true, isPlaying = false),
        )
        assertEquals(
            PlaybackLoopMode.Active,
            resolvePlaybackLoopMode(closed = false, isLifecycleStarted = false, isPlaying = true),
        )
        assertEquals(
            PlaybackLoopMode.Paused,
            resolvePlaybackLoopMode(closed = false, isLifecycleStarted = false, isPlaying = false),
        )
        assertEquals(
            PlaybackLoopMode.Closed,
            resolvePlaybackLoopMode(closed = true, isLifecycleStarted = true, isPlaying = true),
        )

        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller =
            PlayerController(
                context = context,
                initialPlan = samplePlaybackPlan(),
                dispatch = {},
            )
        val detach = controller.attach()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var ticks = 0
        try {
            controller.player.setMediaSource(SilenceMediaSource(600_000L * 1_000L), 30_000L)
            controller.player.playWhenReady = true
            controller.player.prepare()
            val playDeadline = System.nanoTime() + Duration.ofSeconds(3).toNanos()
            while (!(controller.player.isPlaying && controller.hudState.isPlaying) && System.nanoTime() < playDeadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(5L)
            }
            assertTrue(controller.player.isPlaying)

            val loopJob = scope.launch { controller.runPlaybackLoop(onTick = { ticks += 1 }) }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
            val startedTicks = ticks
            assertTrue(startedTicks >= 1)
            assertTrue(loopJob.isActive)

            controller.onLifecycleStop(suppressAutoPause = true)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
            val pipTransitionTicks = ticks
            assertTrue(pipTransitionTicks > startedTicks)
            assertTrue(loopJob.isActive)

            controller.onLifecycleStop(suppressAutoPause = false)
            val pauseDeadline = System.nanoTime() + Duration.ofSeconds(3).toNanos()
            while ((controller.player.isPlaying || controller.hudState.isPlaying) && System.nanoTime() < pauseDeadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(5L)
            }
            assertFalse(controller.isLifecycleStarted)
            assertFalse(controller.player.isPlaying)
            shadowOf(Looper.getMainLooper()).idle()

            val pausedTicks = ticks
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2_000))
            assertEquals(pausedTicks, ticks)
            assertTrue(loopJob.isActive)

            controller.setLifecycleStarted(true)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
            assertTrue(ticks > pausedTicks)
            assertTrue(loopJob.isActive)

            controller.finish()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(loopJob.isCompleted)
        } finally {
            scope.cancel()
            detach()
        }
    }
}

private fun sampleSession(): SessionSummary =
    SessionSummary(
        accountId = "srv-1:usr-1",
        serverUrl = "https://jf.local",
        serverName = "Jellyfin",
        userId = "usr-1",
        username = "alice",
        avatarUrl = null,
        hasPin = false,
    )

private fun sampleCard(
    id: String,
    title: String,
    isPlayed: Boolean = false,
    isFavorite: Boolean = false,
): MediaCard =
    MediaCard(
        id = id,
        title = title,
        subtitle = null,
        metadata =
            ItemMetadata(
                year = 2016u,
                runtimeMinutes = 116u,
                communityRating = null,
                officialRating = null,
            ),
        overview = null,
        badge = null,
        kind = MediaKind.MOVIE,
        aspect = CardAspect.POSTER,
        clickAction = CardClickAction.PLAY,
        seriesId = null,
        seriesName = null,
        imageUrl = null,
        backdropUrl = null,
        progressFraction = null,
        canResume = false,
        isPlayed = isPlayed,
        isFavorite = isFavorite,
    )

private fun sampleEpisode(
    id: String,
    title: String,
): EpisodeItem =
    EpisodeItem(
        id = id,
        title = title,
        seasonNumber = 1u,
        episodeNumber = 1u,
        metadata =
            ItemMetadata(
                year = 2022u,
                runtimeMinutes = 45u,
                communityRating = null,
                officialRating = null,
            ),
        overview = null,
        imageUrl = null,
        progressFraction = null,
        resumePositionMs = 0UL,
        remainingMinutes = null,
        canResume = false,
        isPlayed = false,
        isFavorite = false,
    )

private fun sampleSeriesOverview(
    seriesId: String,
    episodes: List<EpisodeItem>,
): SeriesOverview =
    SeriesOverview(
        id = seriesId,
        title = "Andor",
        metadata =
            ItemMetadata(
                year = 2022u,
                runtimeMinutes = null,
                communityRating = null,
                officialRating = null,
            ),
        overview = null,
        backdropUrl = null,
        seasons = emptyList(),
        selectedSeasonId = "season-1",
        focusEpisodeId = null,
        episodes = episodes,
    )

private fun sampleDetail(
    id: String,
    title: String,
    similar: List<MediaCard>,
): ItemDetail =
    ItemDetail(
        id = id,
        title = title,
        subtitle = null,
        metadata =
            ItemMetadata(
                year = 2021u,
                runtimeMinutes = 155u,
                communityRating = null,
                officialRating = null,
            ),
        overview = null,
        tagline = null,
        genres = emptyList(),
        directors = emptyList(),
        writers = emptyList(),
        cast = emptyList(),
        mediaBadges =
            MediaBadges(
                resolution = null,
                videoRange = null,
                audioCodec = null,
                audioChannels = null,
                hasSubtitles = false,
            ),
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
        resumePositionMs = 0UL,
        similar = similar,
        extras = emptyList(),
        localTrailerId = null,
    )

private fun samplePlaybackPlan(): PlaybackPlan =
    PlaybackPlan(
        itemId = "mov-1",
        mediaSourceId = "src-1",
        playSessionId = "session-1",
        title = "Arrival",
        subtitle = null,
        streamUrl = "http://127.0.0.1:1/video.mkv",
        authHeader = "MediaBrowser Token=\"test\"",
        playMethod = PlayMethod.DIRECT_PLAY,
        isHls = false,
        resumePositionMs = 0UL,
        durationMs = 600_000UL,
        audioTracks = emptyList(),
        subtitleTracks = emptyList(),
        previousEpisode = null,
        nextEpisode = null,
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
    )
