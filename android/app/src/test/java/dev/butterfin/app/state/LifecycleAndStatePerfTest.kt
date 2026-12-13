package dev.butterfin.app.state

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.R
import dev.butterfin.app.downloads.DownloadTransferMetrics
import dev.butterfin.app.downloads.DownloadsState
import dev.butterfin.app.prepareReadyPlayingMedia
import dev.butterfin.app.resolveCoilMemoryCachePercent
import dev.butterfin.app.testDetailState
import dev.butterfin.app.testEpisodeItem
import dev.butterfin.app.testMediaCard
import dev.butterfin.app.testPlaybackPlan
import dev.butterfin.app.testSavedServer
import dev.butterfin.app.testSeriesState
import dev.butterfin.app.testSession
import dev.butterfin.app.ui.player.PlayerController
import dev.butterfin.app.waitUntilPaused
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import uniffi.butterfin_core.CardBadge
import uniffi.butterfin_core.DiscoveredServer
import uniffi.butterfin_core.DownloadItem
import uniffi.butterfin_core.DownloadQuality
import uniffi.butterfin_core.DownloadStatus
import uniffi.butterfin_core.EpisodeItem
import uniffi.butterfin_core.FavoritesFeed
import uniffi.butterfin_core.LanguagePreferences
import uniffi.butterfin_core.LibraryKind
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaRail
import uniffi.butterfin_core.RailKind
import uniffi.butterfin_core.SeriesOverview
import uniffi.butterfin_core.SeriesSubtitlePreference
import uniffi.butterfin_core.SeriesTrackPreference
import uniffi.butterfin_core.ServerEndpointKind
import uniffi.butterfin_core.SubtitleMode
import uniffi.butterfin_core.WatchStatusFilter
import java.time.Duration

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LifecycleAndStatePerfTest {
    @Test
    fun mapItemStateAndSeriesTrackPreferencePropagateMutationsAndPreserveUntouchedReferences() {
        val cwCard = testMediaCard(id = "mov-1", title = "Arrival", isFavorite = true)
        val latestCard = testMediaCard(id = "mov-2", title = "Dune")
        val otherCard = testMediaCard(id = "mov-3", title = "Blade Runner")
        val extraCard = testMediaCard(id = "ext-1", title = "Behind the Scenes")
        val otherSeriesState =
            SeriesState(
                seriesId = "ser-other",
                overview = sampleSeriesOverview(seriesId = "ser-other", episodes = listOf(testEpisodeItem(id = "ep-2", title = "Two"))),
            )
        val initial =
            sampleReadyState(
                cwItems = listOf(cwCard),
                latestItems = listOf(latestCard),
                cachedLibrariesById =
                    mapOf(
                        "lib-other" to LibraryState(libraryId = "lib-other", name = "Other", items = listOf(otherCard)),
                    ),
                seriesById =
                    mapOf(
                        "ser-1" to SeriesState(seriesId = "ser-1", overview = sampleSeriesOverview("ser-1", listOf(testEpisodeItem()))),
                        "ser-other" to otherSeriesState,
                    ),
                detailById =
                    mapOf(
                        "mov-4" to
                            testDetailState(
                                itemId = "mov-4",
                                title = "Interstellar",
                                similar = listOf(latestCard, otherCard),
                                extras = listOf(extraCard),
                            ),
                    ),
                collectionById = mapOf("col-1" to CollectionState(collectionId = "col-1", items = listOf(latestCard, otherCard))),
                genreByName = mapOf("Sci-Fi" to GenreState(genre = "Sci-Fi", items = listOf(latestCard, extraCard, otherCard))),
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
        assertTrue(
            updatedCw.home.rails[0]
                .items
                .single()
                .isPlayed,
        )
        assertSame(initial.home.rails[1], updatedCw.home.rails[1])
        assertSame(initial.library, updatedCw.library)
        assertSame(initial.cachedLibrariesById, updatedCw.cachedLibrariesById)
        assertSame(initial.search, updatedCw.search)
        assertSame(initial.seriesById, updatedCw.seriesById)
        assertSame(initial.collectionById, updatedCw.collectionById)
        assertSame(initial.genreByName, updatedCw.genreByName)

        val noopFavorite = initial.withItemFavorite("mov-1", favorite = true)
        assertSame(initial.home, noopFavorite.home)
        assertSame(initial.home.rails, noopFavorite.home.rails)

        val afterPlayed = initial.withItemPlayed("mov-2", played = true)
        val playedDetail = requireNotNull(afterPlayed.detailById.getValue("mov-4").detail)
        assertTrue(playedDetail.similar[0].isPlayed)
        assertFalse(playedDetail.similar[1].isPlayed)
        assertTrue(
            afterPlayed.collectionById
                .getValue("col-1")
                .items[0]
                .isPlayed,
        )
        assertFalse(
            afterPlayed.collectionById
                .getValue("col-1")
                .items[1]
                .isPlayed,
        )
        assertTrue(
            afterPlayed.genreByName
                .getValue("Sci-Fi")
                .items[0]
                .isPlayed,
        )
        assertFalse(
            afterPlayed.genreByName
                .getValue("Sci-Fi")
                .items[2]
                .isPlayed,
        )

        val afterFavorite = afterPlayed.withItemFavorite("ext-1", favorite = true)
        val favoritedDetail = requireNotNull(afterFavorite.detailById.getValue("mov-4").detail)
        assertTrue(favoritedDetail.extras[0].isFavorite)
        assertTrue(
            afterFavorite.genreByName
                .getValue("Sci-Fi")
                .items[1]
                .isFavorite,
        )
        assertFalse(
            afterFavorite.genreByName
                .getValue("Sci-Fi")
                .items[2]
                .isFavorite,
        )

        val afterCleared = afterFavorite.withItemPlayed("mov-2", played = false).withItemFavorite("ext-1", favorite = false)
        val clearedDetail = requireNotNull(afterCleared.detailById.getValue("mov-4").detail)
        assertFalse(clearedDetail.similar[0].isPlayed)
        assertFalse(
            afterCleared.collectionById
                .getValue("col-1")
                .items[0]
                .isPlayed,
        )
        assertFalse(
            afterCleared.genreByName
                .getValue("Sci-Fi")
                .items[0]
                .isPlayed,
        )
        assertFalse(clearedDetail.extras[0].isFavorite)
        assertFalse(
            afterCleared.genreByName
                .getValue("Sci-Fi")
                .items[1]
                .isFavorite,
        )

        val none: SeriesTrackPreference? = null
        assertFalse(none.hasSavedTracks())
        assertFalse(SeriesTrackPreference(audioLanguage = null, subtitle = SeriesSubtitlePreference.Unset).hasSavedTracks())
        assertTrue(SeriesTrackPreference(audioLanguage = "ja", subtitle = SeriesSubtitlePreference.Unset).hasSavedTracks())
        assertTrue(SeriesTrackPreference(audioLanguage = null, subtitle = SeriesSubtitlePreference.Off).hasSavedTracks())
        assertTrue(
            SeriesTrackPreference(
                audioLanguage = null,
                subtitle = SeriesSubtitlePreference.Track(language = "en", forced = true),
            ).hasSavedTracks(),
        )

        val trackPref =
            SeriesTrackPreference(
                audioLanguage = "ja",
                subtitle = SeriesSubtitlePreference.Track(language = "en", forced = false),
            )
        assertSame(initial, initial.withSeriesTrackPreference("ser-missing", trackPref))

        val savedTrackPref = initial.withSeriesTrackPreference("ser-1", trackPref)
        assertEquals(trackPref, savedTrackPref.seriesById["ser-1"]?.overview?.savedTrackPreference)
        assertSame(otherSeriesState, savedTrackPref.seriesById["ser-other"])
        assertSame(savedTrackPref, savedTrackPref.withSeriesTrackPreference("ser-1", trackPref))

        val clearedTrackPref =
            savedTrackPref.withSeriesTrackPreference(
                "ser-1",
                SeriesTrackPreference(audioLanguage = null, subtitle = SeriesSubtitlePreference.Unset),
            )
        assertNull(clearedTrackPref.seriesById["ser-1"]?.overview?.savedTrackPreference)

        val rolledBackTrackPref = clearedTrackPref.withSeriesTrackPreference("ser-1", trackPref)
        assertEquals(trackPref, rolledBackTrackPref.seriesById["ser-1"]?.overview?.savedTrackPreference)
    }

    @Test
    fun removeFromContinueWatchingClearsResumePreservesIdentityAndRollsBackCleanly() {
        val resumableMovie =
            testMediaCard(
                id = "mov-1",
                title = "Arrival",
                isFavorite = true,
                canResume = true,
                progressFraction = 0.45f,
                badge = CardBadge.RemainingMinutes(64u),
            )
        val cwSibling =
            testMediaCard(
                id = "mov-2",
                title = "Dune",
                canResume = true,
                progressFraction = 0.25f,
                badge = CardBadge.RemainingMinutes(110u),
            )
        val untouchedCard = testMediaCard(id = "mov-3", title = "Blade Runner")
        val nextUpCard = testMediaCard(id = "ep-next", title = "Episode 2", badge = CardBadge.NextUp)
        val resumableEpisode =
            testEpisodeItem(
                id = "ep-1",
                title = "Pilot",
                progressFraction = 0.35f,
                resumePositionMs = 900_000UL,
                remainingMinutes = 30u,
                canResume = true,
                isFavorite = true,
            )
        val untouchedEpisode = testEpisodeItem(id = "ep-2", title = "Two")
        val resumableDetail =
            requireNotNull(testDetailState(itemId = "mov-1", title = "Arrival", similar = listOf(untouchedCard)).detail).copy(
                progressFraction = 0.45f,
                resumePositionMs = 2_400_000UL,
                canStartOver = true,
                isFavorite = true,
            )
        val referencingDetailState = testDetailState(itemId = "mov-other", title = "Interstellar", similar = listOf(resumableMovie))
        val untouchedDetailState = testDetailState(itemId = "mov-3", title = "Blade Runner", similar = listOf(untouchedCard))

        val initial =
            sampleReadyState(
                cwItems = listOf(resumableMovie, cwSibling),
                latestItems = listOf(resumableMovie, untouchedCard),
                extraRails =
                    listOf(
                        MediaRail(
                            id = "latest-shows",
                            kind = RailKind.Latest(libraryId = "lib-shows", libraryName = "TV Shows"),
                            items = listOf(nextUpCard),
                        ),
                    ),
                favoritesMovies = listOf(resumableMovie),
                favoritesSeries = listOf(untouchedCard),
                cachedLibrariesById =
                    mapOf(
                        "lib-cached" to LibraryState(libraryId = "lib-cached", name = "Cached", items = listOf(resumableMovie)),
                        "lib-untouched" to LibraryState(libraryId = "lib-untouched", name = "Untouched", items = listOf(untouchedCard)),
                    ),
                seriesById =
                    mapOf(
                        "ser-1" to SeriesState(seriesId = "ser-1", overview = sampleSeriesOverview("ser-1", listOf(resumableEpisode))),
                        "ser-untouched" to
                            SeriesState(
                                seriesId = "ser-untouched",
                                overview = sampleSeriesOverview("ser-untouched", listOf(untouchedEpisode)),
                            ),
                    ),
                detailById =
                    mapOf(
                        "mov-1" to DetailState(itemId = "mov-1", detail = resumableDetail),
                        "mov-other" to referencingDetailState,
                        "mov-3" to untouchedDetailState,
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
        assertEquals(
            CardBadge.NextUp,
            initial.home.rails[2]
                .items
                .single()
                .badge,
        )

        val movieRollback = initial.captureResumeRollback("mov-1")
        val cleared = initial.withItemResumeCleared("mov-1")

        assertEquals(listOf(cwSibling), cleared.home.rails[0].items)
        assertSame(
            cwSibling,
            cleared.home.rails[0]
                .items
                .single(),
        )
        assertSame(initial.home.rails[2], cleared.home.rails[2])
        assertSame(initial.seriesById, cleared.seriesById)
        assertSame(initial.favorites.feed.series, cleared.favorites.feed.series)
        assertSame(initial.cachedLibrariesById.getValue("lib-untouched"), cleared.cachedLibrariesById.getValue("lib-untouched"))
        assertSame(initial.detailById.getValue("mov-3"), cleared.detailById.getValue("mov-3"))
        assertSame(initial.collectionById.getValue("col-untouched"), cleared.collectionById.getValue("col-untouched"))
        assertSame(initial.genreByName.getValue("Drama"), cleared.genreByName.getValue("Drama"))

        val clearedCards =
            listOf(
                cleared.home.rails[1].items[0],
                cleared.favorites.feed.movies
                    .single(),
                requireNotNull(cleared.detailById.getValue("mov-other").detail).similar.single(),
                cleared.collectionById
                    .getValue("col-1")
                    .items
                    .single(),
                cleared.genreByName
                    .getValue("Sci-Fi")
                    .items
                    .single(),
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
        assertTrue(clearedDetail.isFavorite)

        val rolledBack = cleared.restoreResumeProgress(movieRollback)
        assertEquals(listOf(resumableMovie, cwSibling), rolledBack.home.rails[0].items)
        assertSame(cleared.home.rails[2], rolledBack.home.rails[2])
        assertSame(cleared.seriesById, rolledBack.seriesById)
        assertEquals(resumableMovie, rolledBack.home.rails[1].items[0])
        assertEquals(resumableDetail, rolledBack.detailById.getValue("mov-1").detail)
        assertEquals(
            resumableMovie,
            rolledBack.collectionById
                .getValue("col-1")
                .items
                .single(),
        )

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
        val clearedEp = requireNotNull(clearedEpisodeState.seriesById.getValue("ser-1").overview).episodes.single()
        assertFalse(clearedEp.canResume)
        assertNull(clearedEp.progressFraction)
        assertEquals(0UL, clearedEp.resumePositionMs)
        assertNull(clearedEp.remainingMinutes)
        assertTrue(clearedEp.isFavorite)
        assertEquals(
            resumableEpisode,
            requireNotNull(
                clearedEpisodeState
                    .restoreResumeProgress(episodeRollback)
                    .seriesById
                    .getValue("ser-1")
                    .overview,
            ).episodes
                .single(),
        )

        val markedWatchedInFlight = cleared.withItemPlayed("mov-1", played = true)
        val rolledBackAfterWatched = markedWatchedInFlight.restoreResumeProgress(movieRollback)
        assertSame(markedWatchedInFlight, rolledBackAfterWatched)
        assertTrue(
            rolledBackAfterWatched.home.rails[0]
                .items
                .none { it.id == "mov-1" },
        )
        assertTrue(
            rolledBackAfterWatched.home.rails[1]
                .items[0]
                .isPlayed,
        )
        assertFalse(
            rolledBackAfterWatched.home.rails[1]
                .items[0]
                .canResume,
        )

        val unfavoritedInFlight = cleared.withItemFavorite("mov-1", favorite = false)
        val rolledBackAfterUnfavorite = unfavoritedInFlight.restoreResumeProgress(movieRollback)
        val restoredCwAfterUnfavorite =
            rolledBackAfterUnfavorite.home.rails[0]
                .items
                .first { it.id == "mov-1" }
        assertFalse(restoredCwAfterUnfavorite.isFavorite)
        assertTrue(restoredCwAfterUnfavorite.canResume)
        assertEquals(0.45f, restoredCwAfterUnfavorite.progressFraction)
        assertFalse(
            rolledBackAfterUnfavorite.home.rails[1]
                .items[0]
                .isFavorite,
        )
        assertTrue(
            rolledBackAfterUnfavorite.home.rails[1]
                .items[0]
                .canResume,
        )

        val rewatchedMovie =
            testMediaCard(
                id = "mov-rewatch",
                title = "Heat",
                isPlayed = true,
                canResume = true,
                progressFraction = 0.35f,
                badge = CardBadge.RemainingMinutes(50u),
            )
        val rewatchedDetail =
            requireNotNull(testDetailState(itemId = "mov-rewatch", title = "Heat").detail).copy(
                progressFraction = 0.35f,
                resumePositionMs = 1_800_000UL,
                canStartOver = true,
                isPlayed = true,
            )
        val rewatchInitial =
            sampleReadyState(
                cwItems = listOf(rewatchedMovie),
                latestItems = listOf(rewatchedMovie),
                detailById = mapOf("mov-rewatch" to DetailState(itemId = "mov-rewatch", detail = rewatchedDetail)),
            )
        val rewatchRollback = rewatchInitial.captureResumeRollback("mov-rewatch")
        assertTrue(rewatchRollback.wasPlayed)
        val rewatchCleared = rewatchInitial.withItemResumeCleared("mov-rewatch")
        assertTrue(rewatchCleared.home.rails.none { it.kind == RailKind.ContinueWatching })
        val clearedRewatchLatest =
            rewatchCleared.home.rails
                .single()
                .items
                .single()
        assertTrue(clearedRewatchLatest.isPlayed)
        assertFalse(clearedRewatchLatest.canResume)
        assertNull(clearedRewatchLatest.badge)
        val clearedRewatchDetail = requireNotNull(rewatchCleared.detailById.getValue("mov-rewatch").detail)
        assertTrue(clearedRewatchDetail.isPlayed)
        assertFalse(clearedRewatchDetail.canStartOver)
        assertEquals(0UL, clearedRewatchDetail.resumePositionMs)

        val rewatchRestored = rewatchCleared.restoreResumeProgress(rewatchRollback)
        assertEquals(RailKind.ContinueWatching, rewatchRestored.home.rails[0].kind)
        assertEquals(
            rewatchedMovie,
            rewatchRestored.home.rails[0]
                .items
                .single(),
        )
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
        val evicted =
            initial
                .copy(cachedLibrariesById = mapOf("lib-all" to allCached, "lib-resumable" to resumableCached))
                .withoutCachedResumableLibraries()
        assertEquals(setOf("lib-all"), evicted.cachedLibrariesById.keys)
        assertSame(allCached, evicted.cachedLibrariesById.getValue("lib-all"))
    }

    @Test
    fun normalizedForSuspendClearsTransientLoadingAndScanFlagsWhilePreservingData() {
        val defaultReady = ReadyState(session = testSession())
        assertSame(defaultReady, defaultReady.normalizedForSuspend())

        val card = testMediaCard(id = "mov-1", title = "Arrival")
        val plan = testPlaybackPlan(title = "Arrival")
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
        val base =
            sampleReadyState(
                cwItems = emptyList(),
                latestItems = listOf(card),
                favoritesMovies = listOf(card),
                seriesById = mapOf("ser-1" to SeriesState(seriesId = "ser-1", isLoading = true, isLoadingSeason = true)),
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
                collectionById = mapOf("col-1" to CollectionState(collectionId = "col-1", items = listOf(card), isLoading = true)),
                genreByName = mapOf("Sci-Fi" to GenreState(genre = "Sci-Fi", items = listOf(card), isLoading = true)),
            )
        val busy =
            base.copy(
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
                quickConnectAuthorize = QuickConnectAuthorizeState(isSubmitting = true),
                removingServerId = "srv-1",
                backStack = listOf(AppDestination.Home, AppDestination.Player(plan = plan, isReloading = true)),
                home = base.home.copy(isRefreshing = true),
                favorites = base.favorites.copy(isLoading = true),
                library =
                    requireNotNull(base.library).copy(
                        isLoading = true,
                        isRefreshing = true,
                        isLoadingMore = true,
                        isLoadingFilterOptions = true,
                    ),
                search = base.search.copy(isSearching = true),
                contextMenu = ItemContextMenu(itemId = card.id, title = card.title, kind = card.kind),
                isOpeningPlayback = true,
            )

        val suspended = busy.normalizedForSuspend()
        assertFalse(suspended.isOpeningPlayback)
        assertNull(suspended.accountPin)
        assertNull(suspended.serverEndpointsEditor)
        assertNull(suspended.removingServerId)
        assertNull(suspended.contextMenu)
        assertEquals(QuickConnectAuthorizeState(), suspended.quickConnectAuthorize)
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
    fun playbackLoopStopsWhenLifecycleStoppedAndPausedButRemainsActiveInPipAndForeground() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller =
            PlayerController(
                context = context,
                initialPlan = testPlaybackPlan(title = "Arrival"),
                dispatch = {},
            )
        val detach = controller.attach()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var ticks = 0
        try {
            prepareReadyPlayingMedia(controller, durationMs = 600_000L, positionMs = 30_000L)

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
            waitUntilPaused(controller)
            assertFalse(controller.isLifecycleStarted)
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
    fun serverEndpointValidationAndDiscoveredServerDeduplication() {
        val app = ApplicationProvider.getApplicationContext<Application>()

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

        val signIn =
            AppUiState.SignIn(
                savedServers =
                    listOf(
                        testSavedServer(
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
            testSession(
                serverUrl = "http://192.168.1.50:8096",
                localUrl = "http://192.168.1.50:8096",
                remoteUrl = "https://jellyfin.example.com",
                activeEndpointKind = ServerEndpointKind.LOCAL,
            )
        val cachedLibrary =
            LibraryState(
                libraryId = "lib-movies",
                name = "Movies",
                items = listOf(testMediaCard(id = "mov-1", title = "Arrival")),
                totalCount = 1u,
            )
        val ready =
            ReadyState(
                session = localSession,
                cachedLibrariesById = mapOf(cachedLibrary.libraryId to cachedLibrary),
                favorites = FavoritesState(isStale = false),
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
    }

    @Test
    fun isLikelyLocalServerInputClassifiesLanAndPublicAddresses() {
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
    }

    @Test
    fun coilMemoryCachePercentUsesLowRamTierForConstrainedHeapDevices() {
        assertEquals(0.14, resolveCoilMemoryCachePercent(isLowRamDevice = true, memoryClassMb = 256), 0.0001)
        assertEquals(0.14, resolveCoilMemoryCachePercent(isLowRamDevice = false, memoryClassMb = 192), 0.0001)
        assertEquals(0.14, resolveCoilMemoryCachePercent(isLowRamDevice = false, memoryClassMb = 128), 0.0001)
        assertEquals(0.22, resolveCoilMemoryCachePercent(isLowRamDevice = false, memoryClassMb = 256), 0.0001)
        assertEquals(0.22, resolveCoilMemoryCachePercent(isLowRamDevice = false, memoryClassMb = 0), 0.0001)
    }

    @Test
    fun downloadsStateWithUpdatedSkipsRebuildOnUnchangedPoll() {
        val activeItem =
            DownloadItem(
                downloadId = "dl-mov",
                itemId = "mov-1",
                mediaKind = MediaKind.MOVIE,
                title = "Arrival",
                subtitle = null,
                seriesId = null,
                seriesName = null,
                seasonNumber = null,
                episodeNumber = null,
                quality = DownloadQuality.HIGH1080P,
                status = DownloadStatus.DOWNLOADING,
                failureReason = null,
                progressFraction = 0.25f,
                bytesDownloaded = 250_000uL,
                estimatedTotalBytes = 1_000_000uL,
                posterPath = null,
                resumePositionMs = 0uL,
            )
        val initialMetrics = mapOf("dl-mov" to DownloadTransferMetrics(bytesPerSecond = 500_000L, remainingSeconds = 10L))
        val initial = DownloadsState(items = listOf(activeItem), activeMetricsByDownloadId = initialMetrics)

        assertSame(initial, initial.withUpdated(initial.items, initialMetrics))

        val progressed =
            initial.withUpdated(
                items = listOf(activeItem.copy(progressFraction = 0.5f, bytesDownloaded = 500_000uL)),
                activeMetricsByDownloadId = initialMetrics,
            )
        assertNotSame(initial, progressed)
        assertEquals(500_000uL, progressed.activeDownloadingItem?.bytesDownloaded)
    }

    @Test
    fun playbackLoopTicksUpdateTimelineWithoutMutatingHudState() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller =
            PlayerController(
                context = context,
                initialPlan = testPlaybackPlan(title = "Arrival"),
                dispatch = {},
            )
        val detach = controller.attach()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var ticks = 0
        try {
            prepareReadyPlayingMedia(controller, durationMs = 600_000L, positionMs = 30_000L)
            controller.bumpHud()
            if (!controller.hudState.showStatsForNerds) {
                controller.toggleStatsForNerds()
            }
            val stableHudState = controller.hudState

            val loopJob = scope.launch { controller.runPlaybackLoop(onTick = { ticks += 1 }) }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_600))

            assertTrue(ticks >= 3)
            assertEquals(600_000L, controller.timeline.durationMs)
            assertTrue(controller.timeline.positionMs >= 30_000L)
            assertSame(stableHudState, controller.hudState)
            loopJob.cancel()
        } finally {
            scope.cancel()
            detach()
        }
    }
}

private fun sampleReadyState(
    cwItems: List<MediaCard>,
    latestItems: List<MediaCard>,
    extraRails: List<MediaRail> = emptyList(),
    favoritesMovies: List<MediaCard> = emptyList(),
    favoritesSeries: List<MediaCard> = emptyList(),
    cachedLibrariesById: Map<String, LibraryState> = emptyMap(),
    seriesById: Map<String, SeriesState> = emptyMap(),
    detailById: Map<String, DetailState> = emptyMap(),
    collectionById: Map<String, CollectionState> = emptyMap(),
    genreByName: Map<String, GenreState> = emptyMap(),
): ReadyState {
    val rails =
        buildList {
            if (cwItems.isNotEmpty()) {
                add(MediaRail(id = "continue-watching", kind = RailKind.ContinueWatching, items = cwItems))
            }
            add(
                MediaRail(
                    id = "latest-movies",
                    kind = RailKind.Latest(libraryId = "lib-movies", libraryName = "Movies"),
                    items = latestItems,
                ),
            )
            addAll(extraRails)
        }
    return ReadyState(
        session = testSession(),
        home = HomeState(rails = rails),
        favorites =
            FavoritesState(
                feed = FavoritesFeed(movies = favoritesMovies, series = favoritesSeries, episodes = emptyList()),
                hasLoaded = favoritesMovies.isNotEmpty() || favoritesSeries.isNotEmpty(),
            ),
        library = LibraryState(libraryId = "lib-movies", name = "Movies", kind = LibraryKind.MOVIES, items = latestItems),
        cachedLibrariesById = cachedLibrariesById,
        search = SearchState(query = "Arrival", results = latestItems, hasSearched = true),
        seriesById = seriesById,
        detailById = detailById,
        collectionById = collectionById,
        genreByName = genreByName,
    )
}

private fun sampleSeriesOverview(
    seriesId: String,
    episodes: List<EpisodeItem>,
): SeriesOverview = requireNotNull(testSeriesState().overview).copy(id = seriesId, episodes = episodes)
