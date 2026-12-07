package dev.butterfin.app.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.butterfin_core.CardAspect
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.ItemMetadata
import uniffi.butterfin_core.LibraryFilterOptions
import uniffi.butterfin_core.LibraryKind
import uniffi.butterfin_core.LibrarySortBy
import uniffi.butterfin_core.LibrarySummary
import uniffi.butterfin_core.LibraryViewPreferences
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.ServerEndpointKind
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.SortOrder
import uniffi.butterfin_core.WatchStatusFilter

class LibraryPreferencesTest {
    @Test
    fun switchingBetweenLibrariesPreservesEachLibrarySortAndFiltersWithoutDefaultFlash() {
        val moviesPrefs =
            LibraryViewPreferences(
                sortBy = LibrarySortBy.DATE_ADDED,
                sortOrder = SortOrder.DESCENDING,
                filters =
                    DEFAULT_LIBRARY_FILTERS.copy(
                        watchStatus = WatchStatusFilter.UNWATCHED,
                        genres = listOf("Sci-Fi"),
                    ),
            )
        val showsPrefs =
            LibraryViewPreferences(
                sortBy = LibrarySortBy.COMMUNITY_RATING,
                sortOrder = SortOrder.DESCENDING,
                filters =
                    DEFAULT_LIBRARY_FILTERS.copy(
                        favoritesOnly = true,
                        startsWith = "A",
                    ),
            )
        val loadedOptions =
            LibraryFilterOptions(
                genres = listOf("Sci-Fi", "Drama"),
                years = listOf(2024u),
                officialRatings = listOf("PG-13"),
                tags = listOf("4k"),
            )

        var ready =
            sampleReadyState(
                libraryPrefsById =
                    mapOf(
                        "lib-movies" to moviesPrefs,
                        "lib-shows" to showsPrefs,
                    ),
            )

        val fallbackMovies = ready.libraryState("lib-movies", "Movies")
        assertEquals(moviesPrefs, fallbackMovies.viewPreferences)
        assertTrue(fallbackMovies.isLoading)

        ready = ready.openLibrary("lib-movies", "Movies")
        val openedMovies = requireNotNull(ready.library)
        assertEquals(moviesPrefs, openedMovies.viewPreferences)
        assertNull(openedMovies.filterOptions)
        assertTrue(openedMovies.isLoading)

        val movieItem = sampleCard("mov-1", "Dune")
        ready =
            ready.copy(
                library =
                    openedMovies.copy(
                        filterOptions = loadedOptions,
                        items = listOf(movieItem),
                        totalCount = 1u,
                        isLoading = false,
                    ),
            )

        ready = ready.copy(backStack = listOf(AppDestination.Home))
        ready = ready.openLibrary("lib-movies", "Movies")
        val returnedMovies = requireNotNull(ready.library)
        assertEquals(moviesPrefs, returnedMovies.viewPreferences)
        assertEquals(loadedOptions, returnedMovies.filterOptions)
        assertEquals(listOf(movieItem), returnedMovies.items)
        assertFalse(returnedMovies.isLoading)

        ready = ready.openLibrary("lib-shows", "Shows")
        val openedShows = requireNotNull(ready.library)
        assertEquals("lib-shows", openedShows.libraryId)
        assertEquals(showsPrefs, openedShows.viewPreferences)
        assertTrue(openedShows.isLoading)

        ready = ready.openLibrary("lib-movies", "Movies")
        val switchedBackMovies = requireNotNull(ready.library)
        assertEquals("lib-movies", switchedBackMovies.libraryId)
        assertEquals(moviesPrefs, switchedBackMovies.viewPreferences)
        assertEquals(listOf(movieItem), switchedBackMovies.items)
        assertFalse(switchedBackMovies.isLoading)

        ready = ready.openLibrary("lib-anime", "Anime")
        val openedAnime = requireNotNull(ready.library)
        assertEquals("lib-anime", openedAnime.libraryId)
        assertEquals(DEFAULT_LIBRARY_VIEW_PREFERENCES, openedAnime.viewPreferences)
    }

    @Test
    fun updatingAndClearingPreferencesIsolatesLibrariesAndPrunesDefaultEntries() {
        val moviesPrefs =
            LibraryViewPreferences(
                sortBy = LibrarySortBy.RELEASE_DATE,
                sortOrder = SortOrder.DESCENDING,
                filters = DEFAULT_LIBRARY_FILTERS.copy(watchStatus = WatchStatusFilter.WATCHED),
            )
        val showsPrefs =
            LibraryViewPreferences(
                sortBy = LibrarySortBy.RUNTIME,
                sortOrder = SortOrder.ASCENDING,
                filters = DEFAULT_LIBRARY_FILTERS.copy(favoritesOnly = true),
            )

        var ready =
            sampleReadyState()
                .withLibraryPreferences("lib-movies", moviesPrefs)
                .withLibraryPreferences("lib-shows", showsPrefs)

        assertEquals(moviesPrefs, ready.libraryPrefsById["lib-movies"])
        assertEquals(showsPrefs, ready.libraryPrefsById["lib-shows"])

        val moviesSortOnly = moviesPrefs.copy(filters = DEFAULT_LIBRARY_FILTERS)
        ready = ready.withLibraryPreferences("lib-movies", moviesSortOnly)
        assertEquals(moviesSortOnly, ready.libraryPrefsById["lib-movies"])
        assertEquals(showsPrefs, ready.libraryPrefsById["lib-shows"])

        ready = ready.withLibraryPreferences("lib-movies", DEFAULT_LIBRARY_VIEW_PREFERENCES)
        assertNull(ready.libraryPrefsById["lib-movies"])
        assertEquals(showsPrefs, ready.libraryPrefsById["lib-shows"])

        val reopenedMovies = ready.openLibrary("lib-movies", "Movies")
        assertEquals(DEFAULT_LIBRARY_VIEW_PREFERENCES, reopenedMovies.library!!.viewPreferences)

        val reopenedShows = reopenedMovies.openLibrary("lib-shows", "Shows")
        assertEquals(showsPrefs, reopenedShows.library!!.viewPreferences)
    }

    @Test
    fun letterJumpTogglesActiveLetterAndSwitchesRandomSortToTitleAscending() {
        val randomLib =
            LibraryState(
                libraryId = "lib-movies",
                name = "Movies",
                sortBy = LibrarySortBy.RANDOM,
                sortOrder = SortOrder.DESCENDING,
                filters = DEFAULT_LIBRARY_FILTERS,
            )

        val jumped = randomLib.nextLetterJump("M")
        assertEquals(LibrarySortBy.TITLE, jumped.sortBy)
        assertEquals(SortOrder.ASCENDING, jumped.sortOrder)
        assertEquals("M", jumped.filters.startsWith)

        val toggledOff =
            randomLib
                .copy(
                    sortBy = jumped.sortBy,
                    sortOrder = jumped.sortOrder,
                    filters = jumped.filters,
                ).nextLetterJump("M")
        assertEquals(DEFAULT_LIBRARY_VIEW_PREFERENCES, toggledOff)

        val dateSortedLib =
            LibraryState(
                libraryId = "lib-shows",
                name = "Shows",
                sortBy = LibrarySortBy.DATE_ADDED,
                sortOrder = SortOrder.DESCENDING,
                filters = DEFAULT_LIBRARY_FILTERS.copy(favoritesOnly = true),
            )
        val filteredJump = dateSortedLib.nextLetterJump("D")
        assertEquals(LibrarySortBy.DATE_ADDED, filteredJump.sortBy)
        assertEquals(SortOrder.DESCENDING, filteredJump.sortOrder)
        assertEquals("D", filteredJump.filters.startsWith)
        assertTrue(filteredJump.filters.favoritesOnly)
    }

    @Test
    fun switchingAwayFromRefreshingLibraryClearsRefreshingFlagInCache() {
        val movieCard = sampleCard("mov-1", "Dune")
        val showCard = sampleCard("show-1", "Andor")
        var ready = sampleReadyState().openLibrary("lib-movies", "Movies")
        ready =
            ready.withLibraryState(
                ready.library!!.copy(
                    items = listOf(movieCard),
                    totalCount = 1u,
                    isLoading = false,
                    isRefreshing = true,
                ),
            )
        assertTrue(ready.library!!.isRefreshing)
        assertFalse(ready.cachedLibrariesById["lib-movies"]!!.isRefreshing)

        ready =
            ready.withLibraryState(
                LibraryState(
                    libraryId = "lib-shows",
                    name = "Shows",
                    items = listOf(showCard),
                    totalCount = 1u,
                    isLoading = false,
                ),
            )

        val cachedMovies = ready.cachedLibrariesById["lib-movies"]
        assertTrue(cachedMovies != null)
        assertFalse(cachedMovies!!.isRefreshing)
        assertFalse(cachedMovies.isLoading)
    }
}

private fun sampleReadyState(libraryPrefsById: Map<String, LibraryViewPreferences> = emptyMap()): ReadyState =
    ReadyState(
        session =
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
            ),
        home =
            HomeState(
                libraries =
                    listOf(
                        LibrarySummary(id = "lib-movies", name = "Movies", kind = LibraryKind.MOVIES),
                        LibrarySummary(id = "lib-shows", name = "Shows", kind = LibraryKind.TV_SHOWS),
                        LibrarySummary(id = "lib-anime", name = "Anime", kind = LibraryKind.OTHER),
                    ),
            ),
        libraryPrefsById = libraryPrefsById,
    )

private fun sampleCard(
    id: String,
    title: String,
): MediaCard =
    MediaCard(
        id = id,
        title = title,
        subtitle = null,
        metadata =
            ItemMetadata(
                year = 2021u,
                runtimeMinutes = 120u,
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
        isPlayed = false,
        isFavorite = false,
    )
