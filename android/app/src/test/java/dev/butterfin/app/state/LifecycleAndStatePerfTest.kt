package dev.butterfin.app.state

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.R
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
import uniffi.butterfin_core.ButterfinException
import uniffi.butterfin_core.CardAspect
import uniffi.butterfin_core.CardBadge
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.DiscoveredServer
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
import uniffi.butterfin_core.SavedServer
import uniffi.butterfin_core.SeriesOverview
import uniffi.butterfin_core.ServerConnectionInfo
import uniffi.butterfin_core.ServerEndpointKind
import uniffi.butterfin_core.ServerInfo
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.SubtitleMode
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.WatchStatusFilter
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
                                    kind = RailKind.Latest(libraryId = "lib-movies", libraryName = "Movies"),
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
    fun removeFromContinueWatchingClearsResumePreservesIdentityAndRollsBackCleanly() {
        val resumableMovie =
            sampleCard(
                id = "mov-1",
                title = "Arrival",
                isPlayed = false,
                isFavorite = true,
                canResume = true,
                progressFraction = 0.45f,
                badge = CardBadge.RemainingMinutes(64u),
            )
        val cwSibling =
            sampleCard(
                id = "mov-2",
                title = "Dune",
                isPlayed = false,
                isFavorite = false,
                canResume = true,
                progressFraction = 0.25f,
                badge = CardBadge.RemainingMinutes(110u),
            )
        val untouchedCard =
            sampleCard(
                id = "mov-3",
                title = "Blade Runner",
                isPlayed = false,
                isFavorite = false,
            )
        val nextUpCard =
            sampleCard(
                id = "ep-next",
                title = "Episode 2",
                isPlayed = false,
                isFavorite = false,
                canResume = false,
                progressFraction = null,
                badge = CardBadge.NextUp,
            )
        val resumableEpisode =
            sampleEpisode(
                id = "ep-1",
                title = "Pilot",
                progressFraction = 0.35f,
                resumePositionMs = 900_000UL,
                remainingMinutes = 30u,
                canResume = true,
                isFavorite = true,
            )
        val untouchedEpisode = sampleEpisode(id = "ep-2", title = "Two")
        val resumableDetail =
            sampleDetail(
                id = "mov-1",
                title = "Arrival",
                similar = listOf(untouchedCard),
                progressFraction = 0.45f,
                resumePositionMs = 2_400_000UL,
                canStartOver = true,
                isFavorite = true,
            )
        val referencingDetail =
            sampleDetail(
                id = "mov-other",
                title = "Interstellar",
                similar = listOf(resumableMovie),
            )
        val untouchedDetail =
            sampleDetail(
                id = "mov-3",
                title = "Blade Runner",
                similar = listOf(untouchedCard),
            )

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
                                    items = listOf(resumableMovie, cwSibling),
                                ),
                                MediaRail(
                                    id = "latest-movies",
                                    kind = RailKind.Latest(libraryId = "lib-movies", libraryName = "Movies"),
                                    items = listOf(resumableMovie, untouchedCard),
                                ),
                                MediaRail(
                                    id = "latest-shows",
                                    kind = RailKind.Latest(libraryId = "lib-shows", libraryName = "TV Shows"),
                                    items = listOf(nextUpCard),
                                ),
                            ),
                    ),
                favorites =
                    FavoritesState(
                        feed =
                            FavoritesFeed(
                                movies = listOf(resumableMovie),
                                series = listOf(untouchedCard),
                                episodes = emptyList(),
                            ),
                        hasLoaded = true,
                    ),
                library =
                    LibraryState(
                        libraryId = "lib-movies",
                        name = "Movies",
                        kind = LibraryKind.MOVIES,
                        items = listOf(resumableMovie, untouchedCard),
                    ),
                cachedLibrariesById =
                    mapOf(
                        "lib-cached" to
                            LibraryState(
                                libraryId = "lib-cached",
                                name = "Cached",
                                items = listOf(resumableMovie),
                            ),
                        "lib-untouched" to
                            LibraryState(
                                libraryId = "lib-untouched",
                                name = "Untouched",
                                items = listOf(untouchedCard),
                            ),
                    ),
                search = SearchState(query = "Arrival", results = listOf(resumableMovie, untouchedCard), hasSearched = true),
                seriesById =
                    mapOf(
                        "ser-1" to
                            SeriesState(
                                seriesId = "ser-1",
                                overview = sampleSeriesOverview("ser-1", listOf(resumableEpisode)),
                            ),
                        "ser-untouched" to
                            SeriesState(
                                seriesId = "ser-untouched",
                                overview = sampleSeriesOverview("ser-untouched", listOf(untouchedEpisode)),
                            ),
                    ),
                detailById =
                    mapOf(
                        "mov-1" to DetailState(itemId = "mov-1", detail = resumableDetail),
                        "mov-other" to DetailState(itemId = "mov-other", detail = referencingDetail),
                        "mov-3" to DetailState(itemId = "mov-3", detail = untouchedDetail),
                    ),
                collectionById =
                    mapOf(
                        "col-1" to CollectionState(collectionId = "col-1", items = listOf(resumableMovie)),
                        "col-untouched" to CollectionState(collectionId = "col-untouched", items = listOf(untouchedCard)),
                    ),
                genreByName =
                    mapOf(
                        "Sci-Fi" to GenreState(genre = "Sci-Fi", items = listOf(resumableMovie)),
                        "Drama" to GenreState(genre = "Drama", items = listOf(untouchedCard)),
                    ),
            )

        assertSame(initial, initial.withItemResumeCleared("mov-missing"))
        assertSame(initial, initial.withItemResumeCleared("ep-next"))
        val untouchedShowsRail = initial.home.rails[2]
        assertEquals(CardBadge.NextUp, untouchedShowsRail.items.single().badge)

        val movieRollback = initial.captureResumeRollback("mov-1")
        val cleared = initial.withItemResumeCleared("mov-1")

        val clearedCwRail = cleared.home.rails[0]
        assertEquals(listOf(cwSibling), clearedCwRail.items)
        assertSame(cwSibling, clearedCwRail.items.single())
        assertSame(initial.home.rails[2], cleared.home.rails[2])
        assertSame(initial.seriesById, cleared.seriesById)
        assertSame(initial.favorites.feed.series, cleared.favorites.feed.series)
        assertSame(initial.cachedLibrariesById.getValue("lib-untouched"), cleared.cachedLibrariesById.getValue("lib-untouched"))
        assertSame(initial.detailById.getValue("mov-3"), cleared.detailById.getValue("mov-3"))
        assertSame(initial.collectionById.getValue("col-untouched"), cleared.collectionById.getValue("col-untouched"))
        assertSame(initial.genreByName.getValue("Drama"), cleared.genreByName.getValue("Drama"))

        val clearedCached = cleared.cachedLibrariesById.getValue("lib-cached")
        val clearedFavorites = cleared.favorites.feed
        val clearedOtherDetail = requireNotNull(cleared.detailById.getValue("mov-other").detail)
        val clearedCollection = cleared.collectionById.getValue("col-1")
        val clearedGenre = cleared.genreByName.getValue("Sci-Fi")
        val clearedCards =
            listOf(
                cleared.home.rails[1].items[0],
                requireNotNull(cleared.library).items[0],
                clearedCached.items.single(),
                clearedFavorites.movies.single(),
                cleared.search.results[0],
                clearedOtherDetail.similar.single(),
                clearedCollection.items.single(),
                clearedGenre.items.single(),
            )
        for (card in clearedCards) {
            assertFalse(card.canResume)
            assertNull(card.progressFraction)
            assertNull(card.badge)
            assertFalse(card.isPlayed)
            assertTrue(card.isFavorite)
        }
        val clearedDetail = requireNotNull(cleared.detailById.getValue("mov-1").detail)
        assertNull(clearedDetail.progressFraction)
        assertEquals(0UL, clearedDetail.resumePositionMs)
        assertFalse(clearedDetail.canStartOver)
        assertFalse(clearedDetail.isPlayed)
        assertTrue(clearedDetail.isFavorite)

        val rolledBack = cleared.restoreResumeProgress(movieRollback)
        val rolledBackFavorites = rolledBack.favorites.feed
        val rolledBackOtherDetail = requireNotNull(rolledBack.detailById.getValue("mov-other").detail)
        val rolledBackCollection = rolledBack.collectionById.getValue("col-1")
        val rolledBackGenre = rolledBack.genreByName.getValue("Sci-Fi")
        assertEquals(listOf(resumableMovie, cwSibling), rolledBack.home.rails[0].items)
        assertSame(cleared.home.rails[2], rolledBack.home.rails[2])
        assertSame(cleared.seriesById, rolledBack.seriesById)
        assertEquals(resumableMovie, rolledBack.home.rails[1].items[0])
        assertEquals(resumableMovie, requireNotNull(rolledBack.library).items[0])
        assertEquals(resumableMovie, rolledBackFavorites.movies.single())
        assertEquals(resumableMovie, rolledBack.search.results[0])
        assertEquals(resumableDetail, rolledBack.detailById.getValue("mov-1").detail)
        assertEquals(resumableMovie, rolledBackOtherDetail.similar.single())
        assertEquals(resumableMovie, rolledBackCollection.items.single())
        assertEquals(resumableMovie, rolledBackGenre.items.single())

        val lastCwRollback = cleared.captureResumeRollback("mov-2")
        val withoutCwRail = cleared.withItemResumeCleared("mov-2")
        assertEquals(2, withoutCwRail.home.rails.size)
        assertTrue(withoutCwRail.home.rails.none { it.kind == RailKind.ContinueWatching })
        assertSame(cleared.home.rails[1], withoutCwRail.home.rails[0])
        assertSame(cleared.home.rails[2], withoutCwRail.home.rails[1])

        val restoredCwRail = withoutCwRail.restoreResumeProgress(lastCwRollback)
        assertEquals(3, restoredCwRail.home.rails.size)
        assertEquals(RailKind.ContinueWatching, restoredCwRail.home.rails[0].kind)
        assertEquals(listOf(cwSibling), restoredCwRail.home.rails[0].items)
        assertSame(withoutCwRail.home.rails[0], restoredCwRail.home.rails[1])
        assertSame(withoutCwRail.home.rails[1], restoredCwRail.home.rails[2])

        val episodeRollback = initial.captureResumeRollback("ep-1")
        val clearedEpisodeState = initial.withItemResumeCleared("ep-1")
        assertSame(initial.home, clearedEpisodeState.home)
        assertSame(initial.seriesById.getValue("ser-untouched"), clearedEpisodeState.seriesById.getValue("ser-untouched"))
        val clearedEp =
            requireNotNull(clearedEpisodeState.seriesById.getValue("ser-1").overview)
                .episodes
                .single()
        assertFalse(clearedEp.canResume)
        assertNull(clearedEp.progressFraction)
        assertEquals(0UL, clearedEp.resumePositionMs)
        assertNull(clearedEp.remainingMinutes)
        assertFalse(clearedEp.isPlayed)
        assertTrue(clearedEp.isFavorite)

        val restoredEpisodeState = clearedEpisodeState.restoreResumeProgress(episodeRollback)
        assertEquals(
            resumableEpisode,
            requireNotNull(restoredEpisodeState.seriesById.getValue("ser-1").overview).episodes.single(),
        )

        val markedWatchedInFlight = cleared.withItemPlayed("mov-1", played = true)
        val rolledBackAfterWatched = markedWatchedInFlight.restoreResumeProgress(movieRollback)
        assertSame(markedWatchedInFlight, rolledBackAfterWatched)
        val watchedCwRail = rolledBackAfterWatched.home.rails[0]
        assertTrue(watchedCwRail.items.none { it.id == "mov-1" })
        val watchedLatestCard = rolledBackAfterWatched.home.rails[1].items[0]
        assertTrue(watchedLatestCard.isPlayed)
        assertFalse(watchedLatestCard.canResume)
        assertNull(watchedLatestCard.progressFraction)

        val unfavoritedInFlight = cleared.withItemFavorite("mov-1", favorite = false)
        val rolledBackAfterUnfavorite = unfavoritedInFlight.restoreResumeProgress(movieRollback)
        val unfavoritedCwRail = rolledBackAfterUnfavorite.home.rails[0]
        val restoredCwAfterUnfavorite = unfavoritedCwRail.items.first { it.id == "mov-1" }
        assertFalse(restoredCwAfterUnfavorite.isFavorite)
        assertTrue(restoredCwAfterUnfavorite.canResume)
        assertEquals(0.45f, restoredCwAfterUnfavorite.progressFraction)
        val restoredLatestAfterUnfavorite = rolledBackAfterUnfavorite.home.rails[1].items[0]
        assertFalse(restoredLatestAfterUnfavorite.isFavorite)
        assertTrue(restoredLatestAfterUnfavorite.canResume)

        val rewatchedMovie =
            sampleCard(
                id = "mov-rewatch",
                title = "Heat",
                isPlayed = true,
                isFavorite = false,
                canResume = true,
                progressFraction = 0.35f,
                badge = CardBadge.RemainingMinutes(50u),
            )
        val rewatchedDetail =
            sampleDetail(
                id = "mov-rewatch",
                title = "Heat",
                similar = emptyList(),
                progressFraction = 0.35f,
                resumePositionMs = 1_800_000UL,
                canStartOver = true,
                isPlayed = true,
            )
        val rewatchInitial =
            ReadyState(
                session = sampleSession(),
                home =
                    HomeState(
                        rails =
                            listOf(
                                MediaRail(
                                    id = "continue-watching",
                                    kind = RailKind.ContinueWatching,
                                    items = listOf(rewatchedMovie),
                                ),
                                MediaRail(
                                    id = "latest-movies",
                                    kind = RailKind.Latest(libraryId = "lib-movies", libraryName = "Movies"),
                                    items = listOf(rewatchedMovie),
                                ),
                            ),
                    ),
                detailById = mapOf("mov-rewatch" to DetailState(itemId = "mov-rewatch", detail = rewatchedDetail)),
            )
        val rewatchRollback = rewatchInitial.captureResumeRollback("mov-rewatch")
        assertTrue(rewatchRollback.wasPlayed)
        val rewatchCleared = rewatchInitial.withItemResumeCleared("mov-rewatch")
        assertTrue(rewatchCleared.home.rails.none { it.kind == RailKind.ContinueWatching })
        val rewatchClearedRail = rewatchCleared.home.rails.single()
        val clearedRewatchLatest = rewatchClearedRail.items.single()
        assertTrue(clearedRewatchLatest.isPlayed)
        assertFalse(clearedRewatchLatest.canResume)
        assertNull(clearedRewatchLatest.progressFraction)
        assertNull(clearedRewatchLatest.badge)
        val clearedRewatchDetail = requireNotNull(rewatchCleared.detailById.getValue("mov-rewatch").detail)
        assertTrue(clearedRewatchDetail.isPlayed)
        assertFalse(clearedRewatchDetail.canStartOver)
        assertEquals(0UL, clearedRewatchDetail.resumePositionMs)

        val rewatchRestored = rewatchCleared.restoreResumeProgress(rewatchRollback)
        val rewatchRestoredRails = rewatchRestored.home.rails
        assertEquals(RailKind.ContinueWatching, rewatchRestoredRails[0].kind)
        assertEquals(rewatchedMovie, rewatchRestoredRails[0].items.single())
        assertEquals(rewatchedMovie, rewatchRestoredRails[1].items.single())
        assertEquals(rewatchedDetail, rewatchRestored.detailById.getValue("mov-rewatch").detail)

        assertSame(initial, initial.withoutCachedResumableLibraries())
        val allCached =
            LibraryState(
                libraryId = "lib-all",
                name = "Movies",
                filters = DEFAULT_LIBRARY_FILTERS,
                items = listOf(untouchedCard),
            )
        val resumableCached =
            LibraryState(
                libraryId = "lib-resumable",
                name = "In Progress",
                filters = DEFAULT_LIBRARY_FILTERS.copy(watchStatus = WatchStatusFilter.RESUMABLE),
                items = listOf(resumableMovie),
            )
        val withResumableCache =
            initial.copy(
                cachedLibrariesById =
                    mapOf(
                        "lib-all" to allCached,
                        "lib-resumable" to resumableCached,
                    ),
            )
        val evicted = withResumableCache.withoutCachedResumableLibraries()
        assertEquals(setOf("lib-all"), evicted.cachedLibrariesById.keys)
        assertSame(allCached, evicted.cachedLibrariesById.getValue("lib-all"))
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
                serverEndpointsEditor =
                    ServerEndpointsEditorState(
                        serverId = "srv-1",
                        serverName = "Jellyfin",
                        localUrl = "http://192.168.1.50:8096",
                        remoteUrl = "https://jellyfin.example.com",
                        isSaving = true,
                    ),
                backStack = listOf(AppDestination.Home, AppDestination.Player(plan = plan, isReloading = true)),
                home =
                    HomeState(
                        rails =
                            listOf(
                                MediaRail(
                                    id = "latest",
                                    kind = RailKind.Latest(libraryId = "lib-movies", libraryName = "Movies"),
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
        assertNull(suspended.serverEndpointsEditor)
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

    @Test
    fun serverEndpointValidationErrorsDeduplicationAndDualEndpointDetection() {
        val app = ApplicationProvider.getApplicationContext<Application>()

        val singleLocal = sampleSession()
        assertFalse(singleLocal.hasDualEndpoints())

        val dual =
            singleLocal.copy(
                serverUrl = "https://jellyfin.example.com",
                localUrl = "http://192.168.1.50:8096",
                remoteUrl = "https://jellyfin.example.com",
                activeEndpointKind = ServerEndpointKind.REMOTE,
            )
        assertTrue(dual.hasDualEndpoints())

        assertEquals(
            app.getString(R.string.settings_server_urls_error_both_empty),
            resolveServerEndpointsValidationError(app, "  ", ""),
        )
        assertEquals(
            app.getString(R.string.settings_server_urls_error_duplicate),
            resolveServerEndpointsValidationError(
                app,
                "http://192.168.1.50:8096/",
                "HTTP://192.168.1.50:8096",
            ),
        )
        assertEquals(
            app.getString(R.string.settings_server_urls_error_duplicate),
            resolveServerEndpointsValidationError(
                app,
                "HTTPS://Jellyfin.Example.COM/Jellyfin/",
                "https://jellyfin.example.com/Jellyfin",
            ),
        )
        assertNull(
            resolveServerEndpointsValidationError(
                app,
                "https://jellyfin.example.com/Jellyfin",
                "https://jellyfin.example.com/jellyfin",
            ),
        )
        assertNull(
            resolveServerEndpointsValidationError(
                app,
                "http://192.168.1.50:8096",
                "https://jellyfin.example.com",
            ),
        )

        val editor =
            ServerEndpointsEditorState(
                serverId = "srv-1",
                serverName = "Home",
                localUrl = "http://192.168.1.50:8096",
                remoteUrl = "https://jellyfin.example.com",
            )
        assertFalse(canDismissServerEndpointsEditor(null))
        assertTrue(canDismissServerEndpointsEditor(editor))
        assertFalse(canDismissServerEndpointsEditor(editor.copy(isSaving = true)))

        assertEquals(
            app.getString(R.string.settings_server_urls_error_mismatch_named, "Other Server"),
            formatServerEndpointsError(
                app,
                ButterfinException.ServerMismatch("srv-1", "srv-2", "Other Server"),
            ),
        )
        assertEquals(
            app.getString(R.string.settings_server_urls_error_mismatch),
            formatServerEndpointsError(
                app,
                ButterfinException.ServerMismatch("srv-1", "srv-2", " "),
            ),
        )
        assertEquals(
            app.getString(R.string.settings_server_urls_error_invalid_url),
            formatServerEndpointsError(app, ButterfinException.InvalidUrl("bad scheme")),
        )
        assertEquals(
            app.getString(R.string.settings_server_urls_error_unreachable),
            formatServerEndpointsError(app, ButterfinException.Network("timeout")),
        )

        val signIn =
            AppUiState.SignIn(
                savedServers =
                    listOf(
                        SavedServer(
                            serverId = "srv-1",
                            serverName = "Home",
                            serverUrl = "https://jellyfin.example.com",
                            localUrl = "http://192.168.1.50:8096",
                            remoteUrl = "https://jellyfin.example.com",
                            activeEndpointKind = ServerEndpointKind.REMOTE,
                        ),
                    ),
                discoveredServers =
                    listOf(
                        DiscoveredServer(
                            id = "srv-other-id",
                            name = "Home LAN",
                            url = "http://192.168.1.50:8096/",
                        ),
                        DiscoveredServer(
                            id = "srv-2",
                            name = "Studio",
                            url = "http://192.168.1.60:8096",
                        ),
                    ),
            )
        assertEquals(listOf("srv-2"), signIn.uniqueDiscoveredServers.map { it.id })
    }

    @Test
    fun withSyncedSessionInvalidatesCachesOnlyOnEndpointFlip() {
        val localSession =
            sampleSession().copy(
                serverUrl = "http://192.168.1.50:8096",
                localUrl = "http://192.168.1.50:8096",
                remoteUrl = "https://jellyfin.example.com",
                activeEndpointKind = ServerEndpointKind.LOCAL,
            )
        val cachedLibrary =
            LibraryState(
                libraryId = "lib-movies",
                name = "Movies",
                items = listOf(sampleCard(id = "mov-1", title = "Arrival")),
                totalCount = 1u,
            )
        val ready =
            ReadyState(
                session = localSession,
                cachedLibrariesById = mapOf(cachedLibrary.libraryId to cachedLibrary),
                favorites = FavoritesState(isStale = false),
                serverEndpointsEditor =
                    ServerEndpointsEditorState(
                        serverId = localSession.serverId,
                        serverName = localSession.serverName,
                        localUrl = localSession.localUrl.orEmpty(),
                        remoteUrl = localSession.remoteUrl.orEmpty(),
                    ),
            )

        val (unchanged, unchangedFlipped) = ready.withSyncedSession(localSession)
        assertSame(ready, unchanged)
        assertFalse(unchangedFlipped)

        val (otherAccount, otherFlipped) =
            ready.withSyncedSession(localSession.copy(accountId = "srv-1:usr-2", serverUrl = "https://jellyfin.example.com"))
        assertSame(ready, otherAccount)
        assertFalse(otherFlipped)

        val renamedSameUrl = localSession.copy(serverName = "Updated Home")
        val (metadataUpdated, metadataFlipped) = ready.withSyncedSession(renamedSameUrl)
        assertFalse(metadataFlipped)
        assertEquals(renamedSameUrl, metadataUpdated.session)
        assertEquals(ready.cachedLibrariesById, metadataUpdated.cachedLibrariesById)
        assertFalse(metadataUpdated.favorites.isStale)

        val remoteSession =
            localSession.copy(
                serverUrl = "https://jellyfin.example.com",
                activeEndpointKind = ServerEndpointKind.REMOTE,
            )
        val (flippedState, endpointFlipped) = ready.withSyncedSession(remoteSession)
        assertTrue(endpointFlipped)
        assertEquals(remoteSession, flippedState.session)
        assertTrue(flippedState.cachedLibrariesById.isEmpty())
        assertTrue(flippedState.favorites.isStale)

        val suspended = ready.normalizedForSuspend()
        assertNull(suspended.serverEndpointsEditor)
    }

    @Test
    fun localServerInputClassifierAndExceptionDisplayMessagesHandleCommonCases() {
        assertTrue(isLikelyLocalServerInput("192.168.1.66:8096"))
        assertTrue(isLikelyLocalServerInput("http://192.168.1.66:8096"))
        assertTrue(isLikelyLocalServerInput("https://10.0.0.5/jellyfin"))
        assertTrue(isLikelyLocalServerInput("172.16.4.2"))
        assertTrue(isLikelyLocalServerInput("jellyfin.local"))
        assertTrue(isLikelyLocalServerInput("nas"))
        assertTrue(isLikelyLocalServerInput("[::1]:8096"))
        assertTrue(isLikelyLocalServerInput("fd12::1"))
        assertFalse(isLikelyLocalServerInput("2001:4860:4860::8888"))
        assertFalse(isLikelyLocalServerInput("[2606:4700:4700::1111]:8920"))
        assertFalse(isLikelyLocalServerInput("jellyfin.example.com"))
        assertFalse(isLikelyLocalServerInput("https://media.example.com:8920"))
        assertFalse(isLikelyLocalServerInput("8.8.8.8:8096"))
        assertFalse(isLikelyLocalServerInput("   "))

        assertFalse(
            canCancelSignInToProfiles(
                AppUiState.SignIn(
                    canCancelToProfiles = true,
                    removingServerId = "srv-1",
                ),
            ),
        )
        assertNull(
            ReadyState(
                session = sampleSession(),
                removingServerId = "srv-1",
            ).normalizedForSuspend().removingServerId,
        )

        assertEquals(
            "Connection refused",
            ButterfinException.Network("Connection refused").displayMessage(),
        )
        assertEquals(
            "expected a valid server address",
            ButterfinException.InvalidUrl("expected a valid server address").displayMessage(),
        )
        assertEquals(
            "HTTP 502: Bad Gateway",
            ButterfinException.Http(502u, "Bad Gateway").displayMessage(),
        )
        assertEquals(
            "Not signed in",
            ButterfinException.NotSignedIn().displayMessage(),
        )
    }
}

private fun sampleSession(): SessionSummary =
    SessionSummary(
        accountId = "srv-1:usr-1",
        serverId = "srv-1",
        serverUrl = "https://jf.local",
        localUrl = "https://jf.local",
        remoteUrl = null,
        activeEndpointKind = ServerEndpointKind.LOCAL,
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
    canResume: Boolean = false,
    progressFraction: Float? = null,
    badge: CardBadge? = null,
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
        badge = badge,
        kind = MediaKind.MOVIE,
        aspect = CardAspect.POSTER,
        clickAction = CardClickAction.PLAY,
        seriesId = null,
        seriesName = null,
        imageUrl = null,
        backdropUrl = null,
        progressFraction = progressFraction,
        canResume = canResume,
        isPlayed = isPlayed,
        isFavorite = isFavorite,
    )

private fun sampleEpisode(
    id: String,
    title: String,
    progressFraction: Float? = null,
    resumePositionMs: ULong = 0UL,
    remainingMinutes: UInt? = null,
    canResume: Boolean = false,
    isFavorite: Boolean = false,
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
        progressFraction = progressFraction,
        resumePositionMs = resumePositionMs,
        remainingMinutes = remainingMinutes,
        canResume = canResume,
        isPlayed = false,
        isFavorite = isFavorite,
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
    progressFraction: Float? = null,
    resumePositionMs: ULong = 0UL,
    canStartOver: Boolean = false,
    isPlayed: Boolean = false,
    isFavorite: Boolean = false,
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
        progressFraction = progressFraction,
        canStartOver = canStartOver,
        isPlayed = isPlayed,
        isFavorite = isFavorite,
        resumePositionMs = resumePositionMs,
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
