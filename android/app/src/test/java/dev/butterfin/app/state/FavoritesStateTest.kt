package dev.butterfin.app.state

import dev.butterfin.app.testMediaCard
import dev.butterfin.app.testSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.butterfin_core.CardAspect
import uniffi.butterfin_core.CardBadge
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.FavoritesFeed
import uniffi.butterfin_core.MediaKind

class FavoritesStateTest {
    @Test
    fun favoriteMutationsRemoveRestoreFallbackTabAndMarkStaleFromElsewhere() {
        val movie = testMediaCard(id = "mov-1", title = "Arrival", isFavorite = true)
        val series =
            testMediaCard(
                id = "ser-1",
                title = "Andor",
                kind = MediaKind.SERIES,
                clickAction = CardClickAction.OPEN_SERIES,
                isFavorite = true,
            )
        val episode =
            testMediaCard(
                id = "ep-1",
                title = "One Way Out",
                kind = MediaKind.EPISODE,
                aspect = CardAspect.BACKDROP,
                seriesId = "ser-1",
                seriesName = "Andor",
                isFavorite = true,
            )

        val initial =
            sampleFavoritesReadyState(
                favorites =
                    FavoritesState(
                        feed =
                            FavoritesFeed(
                                movies = listOf(movie),
                                series = listOf(series),
                                episodes = listOf(episode),
                            ),
                        selectedTab = FavoritesSection.Movies,
                        hasLoaded = true,
                    ),
            )
        assertEquals(
            listOf(
                FavoritesSection.All,
                FavoritesSection.Movies,
                FavoritesSection.Series,
                FavoritesSection.Episodes,
            ),
            initial.favorites.availableSections,
        )
        assertEquals(FavoritesSection.Movies, initial.favorites.effectiveTab)

        val removedSnapshot = requireNotNull(initial.favorites.findCard("mov-1"))
        val afterUnfavorite = initial.withItemFavorite("mov-1", favorite = false)

        assertTrue(
            afterUnfavorite.favorites.feed.movies
                .isEmpty(),
        )
        assertEquals(listOf(series), afterUnfavorite.favorites.feed.series)
        assertEquals(listOf(episode), afterUnfavorite.favorites.feed.episodes)
        assertEquals(FavoritesSection.All, afterUnfavorite.favorites.selectedTab)
        assertEquals(FavoritesSection.All, initial.favorites.copy(feed = afterUnfavorite.favorites.feed).effectiveTab)
        assertEquals(
            listOf(FavoritesSection.All, FavoritesSection.Series, FavoritesSection.Episodes),
            afterUnfavorite.favorites.availableSections,
        )

        val restored = afterUnfavorite.favorites.restoreCard(removedSnapshot)
        assertEquals(listOf(movie), restored.feed.movies)

        val favoritedElsewhere = initial.withItemFavorite("mov-99", favorite = true)
        assertTrue(favoritedElsewhere.favorites.isStale)
        assertEquals(listOf(movie), favoritedElsewhere.favorites.feed.movies)
    }

    @Test
    fun markingWatchedUpdatesUnfilteredRemovesFromWatchlistAndMarksRelatedSeriesStale() {
        val inProgressMovie =
            testMediaCard(
                id = "mov-1",
                title = "Dune",
                canResume = true,
                progressFraction = 0.45f,
                badge = CardBadge.RemainingMinutes(minutes = 75u),
                isFavorite = true,
            )
        val series =
            testMediaCard(
                id = "ser-1",
                title = "Andor",
                kind = MediaKind.SERIES,
                clickAction = CardClickAction.OPEN_SERIES,
                isFavorite = true,
            )
        val episode =
            testMediaCard(
                id = "ep-1",
                title = "One Way Out",
                kind = MediaKind.EPISODE,
                aspect = CardAspect.BACKDROP,
                seriesId = "ser-1",
                seriesName = "Andor",
                isFavorite = true,
            )

        val unfiltered =
            sampleFavoritesReadyState(
                favorites =
                    FavoritesState(
                        feed =
                            FavoritesFeed(
                                movies = listOf(inProgressMovie),
                                series = emptyList(),
                                episodes = listOf(episode),
                            ),
                        unwatchedOnly = false,
                        hasLoaded = true,
                    ),
            )
        val watchedUnfiltered = unfiltered.withItemPlayed("mov-1", played = true)
        val updatedMovie =
            watchedUnfiltered.favorites.feed.movies
                .single()
        assertTrue(updatedMovie.isPlayed)
        assertFalse(updatedMovie.canResume)
        assertNull(updatedMovie.progressFraction)
        assertNull(updatedMovie.badge)
        assertFalse(watchedUnfiltered.favorites.isStale)

        val watchlist =
            sampleFavoritesReadyState(
                favorites =
                    FavoritesState(
                        feed =
                            FavoritesFeed(
                                movies = listOf(inProgressMovie),
                                series = emptyList(),
                                episodes = listOf(episode),
                            ),
                        unwatchedOnly = true,
                        selectedTab = FavoritesSection.Movies,
                        hasLoaded = true,
                    ),
            )
        val watchedInWatchlist = watchlist.withItemPlayed("mov-1", played = true)
        assertTrue(
            watchedInWatchlist.favorites.feed.movies
                .isEmpty(),
        )
        assertEquals(listOf(episode), watchedInWatchlist.favorites.feed.episodes)
        assertEquals(FavoritesSection.All, watchedInWatchlist.favorites.selectedTab)
        assertEquals(FavoritesSection.All, watchedInWatchlist.favorites.effectiveTab)

        val markedUnwatchedInWatchlist = watchedInWatchlist.withItemPlayed("mov-1", played = false)
        assertTrue(markedUnwatchedInWatchlist.favorites.isStale)

        assertTrue(unfiltered.withItemPlayed("ser-1", played = true).favorites.isStale)

        val withSeries =
            sampleFavoritesReadyState(
                favorites =
                    FavoritesState(
                        feed =
                            FavoritesFeed(
                                movies = emptyList(),
                                series = listOf(series),
                                episodes = emptyList(),
                            ),
                        hasLoaded = true,
                    ),
            )
        assertTrue(withSeries.withItemPlayed("ep-99", played = true).favorites.isStale)
    }
}

private fun sampleFavoritesReadyState(favorites: FavoritesState): ReadyState =
    ReadyState(
        session = testSession(),
        backStack = listOf(AppDestination.Favorites),
        favorites = favorites,
    )
