package dev.butterfin.app.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.butterfin_core.CardAspect
import uniffi.butterfin_core.CardBadge
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.FavoritesFeed
import uniffi.butterfin_core.ItemMetadata
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.ServerEndpointKind
import uniffi.butterfin_core.SessionSummary

class FavoritesStateTest {
    @Test
    fun unfavoritingRemovesCardImmediatelyFallsBackTabAndRestoresOnRollback() {
        val movie = sampleFavoriteCard("mov-1", "Arrival", MediaKind.MOVIE, CardAspect.POSTER)
        val series = sampleFavoriteCard("ser-1", "Andor", MediaKind.SERIES, CardAspect.POSTER)
        val episode = sampleFavoriteCard("ep-1", "One Way Out", MediaKind.EPISODE, CardAspect.BACKDROP)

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

        val removedSnapshot = requireNotNull(initial.favorites.findCard("mov-1"))
        val afterUnfavorite = initial.withItemFavorite("mov-1", favorite = false)

        assertTrue(
            afterUnfavorite.favorites.feed.movies
                .isEmpty(),
        )
        assertEquals(listOf(series), afterUnfavorite.favorites.feed.series)
        assertEquals(listOf(episode), afterUnfavorite.favorites.feed.episodes)
        assertEquals(FavoritesSection.All, afterUnfavorite.favorites.selectedTab)
        assertEquals(
            listOf(FavoritesSection.All, FavoritesSection.Series, FavoritesSection.Episodes),
            afterUnfavorite.favorites.availableSections,
        )

        val restored = afterUnfavorite.favorites.restoreCard(removedSnapshot)
        assertEquals(listOf(movie), restored.feed.movies)
    }

    @Test
    fun favoritingElsewhereMarksFavoritesStaleForNextVisit() {
        val movie = sampleFavoriteCard("mov-1", "Arrival", MediaKind.MOVIE, CardAspect.POSTER)
        val initial =
            sampleFavoritesReadyState(
                favorites =
                    FavoritesState(
                        feed =
                            FavoritesFeed(
                                movies = listOf(movie),
                                series = emptyList(),
                                episodes = emptyList(),
                            ),
                        hasLoaded = true,
                        isStale = false,
                    ),
            )

        val updated = initial.withItemFavorite("mov-99", favorite = true)
        assertTrue(updated.favorites.isStale)
        assertEquals(listOf(movie), updated.favorites.feed.movies)
    }

    @Test
    fun markingWatchedRemovesInUnwatchedWatchlistAndUpdatesInPlaceWhenUnfiltered() {
        val inProgressMovie =
            sampleFavoriteCard(
                id = "mov-1",
                title = "Dune",
                kind = MediaKind.MOVIE,
                aspect = CardAspect.POSTER,
                canResume = true,
                progressFraction = 0.45f,
                badge = CardBadge.RemainingMinutes(minutes = 75u),
            )
        val episode =
            sampleFavoriteCard(
                id = "ep-1",
                title = "Andor",
                kind = MediaKind.EPISODE,
                aspect = CardAspect.BACKDROP,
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
        assertEquals(1, watchedUnfiltered.favorites.feed.movies.size)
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

        val markedUnwatchedInWatchlist = watchedInWatchlist.withItemPlayed("mov-1", played = false)
        assertTrue(markedUnwatchedInWatchlist.favorites.isStale)
    }

    @Test
    fun markingParentSeriesOrChildEpisodeWatchedMarksLoadedFavoritesStale() {
        val series = sampleFavoriteCard("ser-1", "Andor", MediaKind.SERIES, CardAspect.POSTER)
        val episode = sampleFavoriteCard("ep-1", "One Way Out", MediaKind.EPISODE, CardAspect.BACKDROP)

        val withEpisode =
            sampleFavoritesReadyState(
                favorites =
                    FavoritesState(
                        feed =
                            FavoritesFeed(
                                movies = emptyList(),
                                series = emptyList(),
                                episodes = listOf(episode),
                            ),
                        hasLoaded = true,
                    ),
            )
        assertEquals(
            listOf(FavoritesSection.Episodes to listOf(episode)),
            withEpisode.favorites.nonEmptySections,
        )
        assertTrue(withEpisode.withItemPlayed("ser-1", played = true).favorites.isStale)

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
        backStack = listOf(AppDestination.Favorites),
        favorites = favorites,
    )

private fun sampleFavoriteCard(
    id: String,
    title: String,
    kind: MediaKind,
    aspect: CardAspect,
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
                year = 2021u,
                runtimeMinutes = 120u,
                communityRating = null,
                officialRating = null,
            ),
        overview = null,
        badge = badge,
        kind = kind,
        aspect = aspect,
        clickAction = if (kind == MediaKind.SERIES) CardClickAction.OPEN_SERIES else CardClickAction.PLAY,
        seriesId = if (kind == MediaKind.EPISODE) "ser-1" else null,
        seriesName = if (kind == MediaKind.EPISODE) "Andor" else null,
        imageUrl = null,
        backdropUrl = null,
        progressFraction = progressFraction,
        canResume = canResume,
        isPlayed = false,
        isFavorite = true,
    )
