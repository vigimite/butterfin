package dev.butterfin.app.state

import dev.butterfin.app.testMediaCard
import dev.butterfin.app.testSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.butterfin_core.LibraryFilterOptions
import uniffi.butterfin_core.LibraryKind
import uniffi.butterfin_core.LibrarySortBy
import uniffi.butterfin_core.LibrarySummary
import uniffi.butterfin_core.LibraryViewPreferences
import uniffi.butterfin_core.SortOrder
import uniffi.butterfin_core.WatchStatusFilter

class LibraryPreferencesTest {
    @Test
    fun switchingUpdatingAndClearingLibraryPreferencesIsolatesLibrariesAndPrunesDefaults() {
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

        val movieItem = testMediaCard(id = "mov-1", title = "Dune")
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

        val moviesSortOnly = moviesPrefs.copy(filters = DEFAULT_LIBRARY_FILTERS)
        ready = ready.withLibraryPreferences("lib-movies", moviesSortOnly)
        assertEquals(moviesSortOnly, ready.libraryPrefsById["lib-movies"])
        assertEquals(showsPrefs, ready.libraryPrefsById["lib-shows"])

        ready = ready.withLibraryPreferences("lib-movies", DEFAULT_LIBRARY_VIEW_PREFERENCES)
        assertNull(ready.libraryPrefsById["lib-movies"])
        assertEquals(showsPrefs, ready.libraryPrefsById["lib-shows"])
        assertEquals(
            DEFAULT_LIBRARY_VIEW_PREFERENCES,
            requireNotNull(ready.openLibrary("lib-movies", "Movies").library).viewPreferences,
        )
        assertEquals(
            showsPrefs,
            requireNotNull(ready.openLibrary("lib-shows", "Shows").library).viewPreferences,
        )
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
        val movieCard = testMediaCard(id = "mov-1", title = "Dune")
        val showCard = testMediaCard(id = "show-1", title = "Andor")
        var ready = sampleReadyState().openLibrary("lib-movies", "Movies")
        val openedLibrary = requireNotNull(ready.library)
        ready =
            ready.withLibraryState(
                openedLibrary.copy(
                    items = listOf(movieCard),
                    totalCount = 1u,
                    isLoading = false,
                    isRefreshing = true,
                ),
            )
        assertTrue(requireNotNull(ready.library).isRefreshing)
        assertFalse(ready.cachedLibrariesById.getValue("lib-movies").isRefreshing)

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

        val cachedMovies = requireNotNull(ready.cachedLibrariesById["lib-movies"])
        assertFalse(cachedMovies.isRefreshing)
        assertFalse(cachedMovies.isLoading)
    }
}

private fun sampleReadyState(libraryPrefsById: Map<String, LibraryViewPreferences> = emptyMap()): ReadyState =
    ReadyState(
        session = testSession(),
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
