package dev.butterfin.app.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.butterfin_core.CardAspect
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.ItemMetadata
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.SearchScope
import uniffi.butterfin_core.ServerEndpointKind
import uniffi.butterfin_core.SessionSummary

class SearchStateTest {
    @Test
    fun searchByPersonPushesSearchAndScopeChangePreservesPersonId() {
        val initial =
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
                backStack =
                    listOf(
                        AppDestination.Home,
                        AppDestination.Detail(itemId = "mov-1", titleHint = "Arrival"),
                    ),
                transientError = "stale error",
            )

        val opened = initial.openPersonSearch(personId = "act-1", personName = "Amy Adams")
        assertEquals(
            listOf(
                AppDestination.Home,
                AppDestination.Detail(itemId = "mov-1", titleHint = "Arrival"),
                AppDestination.Search,
            ),
            opened.backStack,
        )
        assertNull(opened.contextMenu)
        assertNull(opened.transientError)
        assertEquals(SearchScope.ALL, opened.search.scope)
        assertEquals("Amy Adams", opened.search.query)
        assertEquals("act-1", opened.search.personId)
        assertTrue(opened.search.isSearching)
        assertFalse(opened.search.hasSearched)
        assertTrue(opened.search.results.isEmpty())

        val loaded =
            opened.search.copy(
                results = listOf(sampleCard("mov-1", "Arrival")),
                isSearching = false,
                hasSearched = true,
            )

        val sameScope = loaded.withScope(SearchScope.ALL)
        assertEquals(loaded, sameScope)

        val moviesScope = loaded.withScope(SearchScope.MOVIES)
        assertEquals(SearchScope.MOVIES, moviesScope.scope)
        assertEquals("Amy Adams", moviesScope.query)
        assertEquals("act-1", moviesScope.personId)
        assertTrue(moviesScope.isSearching)
        assertFalse(moviesScope.hasSearched)
        assertTrue(moviesScope.results.isEmpty())

        val showsScope = moviesScope.withScope(SearchScope.SHOWS)
        assertEquals(SearchScope.SHOWS, showsScope.scope)
        assertEquals("act-1", showsScope.personId)
        assertTrue(showsScope.isSearching)
    }

    @Test
    fun editingOrSubmittingSearchQueryClearsPersonIdAndTransitionsToFreeText() {
        val loadedPersonSearch =
            SearchState(
                scope = SearchScope.MOVIES,
                query = "Amy Adams",
                personId = "act-1",
                results = listOf(sampleCard("mov-1", "Arrival")),
                isSearching = false,
                hasSearched = true,
                error = "network",
            )

        val edited = loadedPersonSearch.withEditedQuery("Amy")
        assertEquals(SearchScope.MOVIES, edited.scope)
        assertEquals("Amy", edited.query)
        assertNull(edited.personId)
        assertFalse(edited.isSearching)
        assertNull(edited.error)

        val scopedAfterEdit = edited.withScope(SearchScope.SHOWS)
        assertEquals(SearchScope.SHOWS, scopedAfterEdit.scope)
        assertEquals("Amy", scopedAfterEdit.query)
        assertNull(scopedAfterEdit.personId)
        assertTrue(scopedAfterEdit.isSearching)

        val cleared = loadedPersonSearch.withEditedQuery("")
        assertEquals(SearchScope.MOVIES, cleared.scope)
        assertEquals("", cleared.query)
        assertNull(cleared.personId)
        assertFalse(cleared.isSearching)
        assertFalse(cleared.hasSearched)
        assertTrue(cleared.results.isEmpty())

        assertEquals(
            listOf(SearchScope.ALL, SearchScope.MOVIES, SearchScope.SHOWS),
            SearchScope.entries,
        )

        val scopedBlank = cleared.withScope(SearchScope.SHOWS)
        assertEquals(SearchScope.SHOWS, scopedBlank.scope)
        assertNull(scopedBlank.personId)
        assertFalse(scopedBlank.isSearching)

        val submitted = loadedPersonSearch.withSubmittedQuery("Amy Adams")
        assertEquals(SearchScope.MOVIES, submitted.scope)
        assertEquals("Amy Adams", submitted.query)
        assertNull(submitted.personId)
        assertTrue(submitted.isSearching)
        assertNull(submitted.error)

        val submittedBlank = loadedPersonSearch.withSubmittedQuery("   ")
        assertNull(submittedBlank.personId)
        assertFalse(submittedBlank.isSearching)
        assertFalse(submittedBlank.hasSearched)
        assertTrue(submittedBlank.results.isEmpty())
    }
}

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
        isPlayed = false,
        isFavorite = false,
    )
