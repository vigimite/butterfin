package dev.butterfin.app.state

import androidx.compose.runtime.Immutable
import dev.butterfin.app.ui.shared.AppAboutInfo
import uniffi.butterfin_core.AccentPalette
import uniffi.butterfin_core.AppSettings
import uniffi.butterfin_core.AudioNormalizationMode
import uniffi.butterfin_core.BitrateOption
import uniffi.butterfin_core.DateFormatPreference
import uniffi.butterfin_core.DiscoveredServer
import uniffi.butterfin_core.DownloadDeleteScope
import uniffi.butterfin_core.DownloadPrepareResult
import uniffi.butterfin_core.DownloadQuality
import uniffi.butterfin_core.DownloadTarget
import uniffi.butterfin_core.EnqueueDownloadRequest
import uniffi.butterfin_core.EpisodeItem
import uniffi.butterfin_core.FavoritesFeed
import uniffi.butterfin_core.HomeLayoutPreferences
import uniffi.butterfin_core.HomeSectionConfig
import uniffi.butterfin_core.HomeSectionId
import uniffi.butterfin_core.IdleTimeoutOption
import uniffi.butterfin_core.ItemDetail
import uniffi.butterfin_core.ItemSubtitle
import uniffi.butterfin_core.LanguageOption
import uniffi.butterfin_core.LanguagePreferences
import uniffi.butterfin_core.LibraryFilterOptions
import uniffi.butterfin_core.LibraryFilters
import uniffi.butterfin_core.LibraryKind
import uniffi.butterfin_core.LibrarySortBy
import uniffi.butterfin_core.LibrarySummary
import uniffi.butterfin_core.LibraryViewPreferences
import uniffi.butterfin_core.MatchFrameRateMode
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.MediaKind
import uniffi.butterfin_core.MediaRail
import uniffi.butterfin_core.PlaybackEvent
import uniffi.butterfin_core.PlaybackMode
import uniffi.butterfin_core.PlaybackPlan
import uniffi.butterfin_core.PlaybackPreference
import uniffi.butterfin_core.PublicUser
import uniffi.butterfin_core.QuickConnectSession
import uniffi.butterfin_core.RemotePlaystateCommand
import uniffi.butterfin_core.RemoteSession
import uniffi.butterfin_core.RemoteSubtitleResult
import uniffi.butterfin_core.SavedAccount
import uniffi.butterfin_core.SavedServer
import uniffi.butterfin_core.SearchScope
import uniffi.butterfin_core.SegmentSkipMode
import uniffi.butterfin_core.SegmentSkipPreferences
import uniffi.butterfin_core.SeriesOverview
import uniffi.butterfin_core.SeriesSubtitlePreference
import uniffi.butterfin_core.SeriesTrackPreference
import uniffi.butterfin_core.ServerConnectionInfo
import uniffi.butterfin_core.SessionSummary
import uniffi.butterfin_core.SortOrder
import uniffi.butterfin_core.StartupBehavior
import uniffi.butterfin_core.SubtitleBackground
import uniffi.butterfin_core.SubtitleColor
import uniffi.butterfin_core.SubtitleDelivery
import uniffi.butterfin_core.SubtitleEdge
import uniffi.butterfin_core.SubtitlePosition
import uniffi.butterfin_core.SubtitleSelection
import uniffi.butterfin_core.SubtitleSize
import uniffi.butterfin_core.SubtitleStyle
import uniffi.butterfin_core.SubtitleTrack
import uniffi.butterfin_core.TimeFormatPreference
import uniffi.butterfin_core.WatchStatusFilter
import java.util.Locale

internal const val DEFAULT_SERVER_URL = ""
internal const val DEFAULT_REMOTE_SUBTITLE_LANGUAGE = "eng"
private const val MAX_CACHED_LIBRARIES = 4
internal val DEFAULT_SUBTITLE_STYLE =
    SubtitleStyle(
        size = SubtitleSize.MEDIUM,
        color = SubtitleColor.WHITE,
        background = SubtitleBackground.SEMI_TRANSPARENT,
        edge = SubtitleEdge.DROP_SHADOW,
        position = SubtitlePosition.DEFAULT,
    )
internal val DEFAULT_SEGMENT_SKIP_PREFERENCES =
    SegmentSkipPreferences(
        intro = SegmentSkipMode.ASK,
        recap = SegmentSkipMode.ASK,
        outro = SegmentSkipMode.ASK,
        preview = SegmentSkipMode.ASK,
        commercial = SegmentSkipMode.ASK,
    )
internal const val DEFAULT_IDLE_TIMEOUT_MINUTES: UInt = 5u
internal val DEFAULT_APP_SETTINGS =
    AppSettings(
        accent = AccentPalette.LAVENDER,
        maxBitrateBps = null,
        seekBackSeconds = 10u,
        seekForwardSeconds = 30u,
        subtitleStyle = DEFAULT_SUBTITLE_STYLE,
        segmentSkipPreferences = DEFAULT_SEGMENT_SKIP_PREFERENCES,
        autoPlayNextEpisode = true,
        idleTimeoutMinutes = DEFAULT_IDLE_TIMEOUT_MINUTES,
        startupBehavior = StartupBehavior.AUTO_SIGN_IN_LAST_USER,
        matchFrameRateMode = MatchFrameRateMode.OFF,
        audioOffsetMs = 0,
        audioNormalizationMode = AudioNormalizationMode.OFF,
        timeFormat = TimeFormatPreference.SYSTEM,
        dateFormat = DateFormatPreference.SYSTEM,
        downloadQuality = DownloadQuality.BALANCED720P,
        downloadWifiOnly = true,
        deleteDownloadAfterWatching = false,
    )
internal val DEFAULT_LIBRARY_FILTERS =
    LibraryFilters(
        watchStatus = WatchStatusFilter.ALL,
        favoritesOnly = false,
        genres = emptyList(),
        years = emptyList(),
        officialRatings = emptyList(),
        tags = emptyList(),
        startsWith = null,
    )
internal val DEFAULT_LIBRARY_VIEW_PREFERENCES =
    LibraryViewPreferences(
        sortBy = LibrarySortBy.TITLE,
        sortOrder = SortOrder.ASCENDING,
        filters = DEFAULT_LIBRARY_FILTERS,
    )
internal val DEFAULT_FAVORITES_FEED =
    FavoritesFeed(
        movies = emptyList(),
        series = emptyList(),
        episodes = emptyList(),
    )
internal val DEFAULT_HOME_LAYOUT_PREFERENCES = HomeLayoutPreferences(sections = emptyList())

internal fun supportsLatestHomeRail(kind: LibraryKind): Boolean =
    when (kind) {
        LibraryKind.MOVIES,
        LibraryKind.TV_SHOWS,
        LibraryKind.OTHER,
        -> true

        LibraryKind.COLLECTIONS -> false
    }

internal fun homeSectionKey(id: HomeSectionId): String =
    when (id) {
        HomeSectionId.ContinueWatching -> "continue-watching"
        HomeSectionId.Downloads -> "downloads"
        HomeSectionId.Favorites -> "favorites"
        HomeSectionId.Collections -> "collections"
        is HomeSectionId.LatestLibrary -> "latest-${id.libraryId}"
    }

internal fun defaultHomeLayoutSections(
    libraries: List<LibrarySummary>,
    includeDownloads: Boolean = false,
): List<HomeSectionConfig> =
    buildList {
        add(HomeSectionConfig(id = HomeSectionId.ContinueWatching, visible = true))
        if (includeDownloads) {
            add(HomeSectionConfig(id = HomeSectionId.Downloads, visible = true))
        }
        val seenIds = HashSet<String>()
        for (library in libraries) {
            if (!supportsLatestHomeRail(library.kind)) continue
            val trimmedId = library.id.trim()
            if (trimmedId.isEmpty() || !seenIds.add(trimmedId)) continue
            add(
                HomeSectionConfig(
                    id = HomeSectionId.LatestLibrary(libraryId = trimmedId),
                    visible = true,
                ),
            )
        }
        add(HomeSectionConfig(id = HomeSectionId.Favorites, visible = false))
        add(HomeSectionConfig(id = HomeSectionId.Collections, visible = false))
    }

internal fun reconcileHomeLayoutSections(
    preferences: HomeLayoutPreferences,
    libraries: List<LibrarySummary>,
    includeDownloads: Boolean = false,
): List<HomeSectionConfig> {
    if (preferences.sections.isEmpty()) {
        return defaultHomeLayoutSections(libraries, includeDownloads = includeDownloads)
    }
    val preserveUnknownLibraries = libraries.isEmpty()
    val eligibleLibraries =
        libraries.filter { supportsLatestHomeRail(it.kind) && it.id.trim().isNotEmpty() }
    val validLibraryIds = eligibleLibraries.mapTo(HashSet()) { it.id.trim() }
    val seen = HashSet<HomeSectionId>()
    val result = ArrayList<HomeSectionConfig>(preferences.sections.size + eligibleLibraries.size + 4)
    for (section in preferences.sections) {
        val normalizedId =
            when (val id = section.id) {
                HomeSectionId.ContinueWatching -> HomeSectionId.ContinueWatching

                HomeSectionId.Downloads -> {
                    if (!includeDownloads) continue
                    HomeSectionId.Downloads
                }

                HomeSectionId.Favorites -> HomeSectionId.Favorites

                HomeSectionId.Collections -> HomeSectionId.Collections

                is HomeSectionId.LatestLibrary -> {
                    val trimmed = id.libraryId.trim()
                    if (trimmed.isEmpty()) continue
                    if (!preserveUnknownLibraries && trimmed !in validLibraryIds) continue
                    HomeSectionId.LatestLibrary(libraryId = trimmed)
                }
            }
        if (seen.add(normalizedId)) {
            result.add(HomeSectionConfig(id = normalizedId, visible = section.visible))
        }
    }
    for (library in eligibleLibraries) {
        val id = HomeSectionId.LatestLibrary(libraryId = library.id.trim())
        if (seen.add(id)) {
            result.add(HomeSectionConfig(id = id, visible = true))
        }
    }
    val builtins =
        buildList {
            add(HomeSectionConfig(id = HomeSectionId.ContinueWatching, visible = true))
            if (includeDownloads) {
                add(HomeSectionConfig(id = HomeSectionId.Downloads, visible = true))
            }
            add(HomeSectionConfig(id = HomeSectionId.Favorites, visible = false))
            add(HomeSectionConfig(id = HomeSectionId.Collections, visible = false))
        }
    for (builtin in builtins) {
        if (seen.add(builtin.id)) {
            result.add(builtin)
        }
    }
    return result
}

internal fun isDefaultHomeLayout(
    preferences: HomeLayoutPreferences,
    libraries: List<LibrarySummary>,
    includeDownloads: Boolean = false,
): Boolean {
    if (preferences.sections.isEmpty()) return true
    val resolved = reconcileHomeLayoutSections(preferences, libraries, includeDownloads = includeDownloads)
    if (libraries.isEmpty() && resolved.any { it.id is HomeSectionId.LatestLibrary }) {
        return false
    }
    return resolved == defaultHomeLayoutSections(libraries, includeDownloads = includeDownloads)
}

internal fun moveHomeSection(
    sections: List<HomeSectionConfig>,
    fromIndex: Int,
    toIndex: Int,
): List<HomeSectionConfig> {
    if (fromIndex == toIndex || fromIndex !in sections.indices || toIndex !in sections.indices) {
        return sections
    }
    val mutable = sections.toMutableList()
    val moved = mutable.removeAt(fromIndex)
    mutable.add(toIndex, moved)
    return mutable
}

enum class FavoritesSection {
    All,
    Movies,
    Series,
    Episodes,
}

internal data class RemovedFavoriteCard(
    val section: FavoritesSection,
    val index: Int,
    val card: MediaCard,
)

@Immutable
data class FavoritesState(
    val feed: FavoritesFeed = DEFAULT_FAVORITES_FEED,
    val unwatchedOnly: Boolean = false,
    val selectedTab: FavoritesSection = FavoritesSection.All,
    val isLoading: Boolean = false,
    val error: String? = null,
    val hasLoaded: Boolean = false,
    val isStale: Boolean = false,
) {
    val totalCount: Int
        get() = feed.movies.size + feed.series.size + feed.episodes.size

    val isEmpty: Boolean
        get() = totalCount == 0

    val availableSections: List<FavoritesSection> =
        buildList {
            add(FavoritesSection.All)
            if (feed.movies.isNotEmpty()) add(FavoritesSection.Movies)
            if (feed.series.isNotEmpty()) add(FavoritesSection.Series)
            if (feed.episodes.isNotEmpty()) add(FavoritesSection.Episodes)
        }

    val nonEmptySections: List<Pair<FavoritesSection, List<MediaCard>>> =
        buildList {
            if (feed.movies.isNotEmpty()) add(FavoritesSection.Movies to feed.movies)
            if (feed.series.isNotEmpty()) add(FavoritesSection.Series to feed.series)
            if (feed.episodes.isNotEmpty()) add(FavoritesSection.Episodes to feed.episodes)
        }

    val effectiveTab: FavoritesSection =
        if (selectedTab in availableSections) selectedTab else FavoritesSection.All

    fun itemsFor(section: FavoritesSection): List<MediaCard> =
        when (section) {
            FavoritesSection.All -> feed.movies + feed.series + feed.episodes
            FavoritesSection.Movies -> feed.movies
            FavoritesSection.Series -> feed.series
            FavoritesSection.Episodes -> feed.episodes
        }

    fun withFeed(nextFeed: FavoritesFeed): FavoritesState {
        val updated =
            copy(
                feed = nextFeed,
                isLoading = false,
                error = null,
                hasLoaded = true,
                isStale = false,
            )
        return updated.copy(selectedTab = updated.effectiveTab)
    }

    fun withoutItem(itemId: String): FavoritesState {
        val hasMovie = feed.movies.any { it.id == itemId }
        val hasSeries = feed.series.any { it.id == itemId }
        val hasEpisode = feed.episodes.any { it.id == itemId }
        if (!hasMovie && !hasSeries && !hasEpisode) return this
        val nextFeed =
            FavoritesFeed(
                movies = if (hasMovie) feed.movies.filterNot { it.id == itemId } else feed.movies,
                series = if (hasSeries) feed.series.filterNot { it.id == itemId } else feed.series,
                episodes = if (hasEpisode) feed.episodes.filterNot { it.id == itemId } else feed.episodes,
            )
        val updated = copy(feed = nextFeed)
        return updated.copy(selectedTab = updated.effectiveTab)
    }

    fun mapCards(
        itemId: String,
        updateCard: (MediaCard) -> MediaCard,
    ): FavoritesState {
        val nextMovies = feed.movies.mapMatchingCard(itemId, updateCard)
        val nextSeries = feed.series.mapMatchingCard(itemId, updateCard)
        val nextEpisodes = feed.episodes.mapMatchingCard(itemId, updateCard)
        if (nextMovies === feed.movies && nextSeries === feed.series && nextEpisodes === feed.episodes) {
            return this
        }
        return copy(
            feed =
                FavoritesFeed(
                    movies = nextMovies,
                    series = nextSeries,
                    episodes = nextEpisodes,
                ),
        )
    }

    internal fun findCard(itemId: String): RemovedFavoriteCard? {
        val movieIdx = feed.movies.indexOfFirst { it.id == itemId }
        if (movieIdx >= 0) {
            return RemovedFavoriteCard(FavoritesSection.Movies, movieIdx, feed.movies[movieIdx])
        }
        val seriesIdx = feed.series.indexOfFirst { it.id == itemId }
        if (seriesIdx >= 0) {
            return RemovedFavoriteCard(FavoritesSection.Series, seriesIdx, feed.series[seriesIdx])
        }
        val episodeIdx = feed.episodes.indexOfFirst { it.id == itemId }
        if (episodeIdx >= 0) {
            return RemovedFavoriteCard(FavoritesSection.Episodes, episodeIdx, feed.episodes[episodeIdx])
        }
        return null
    }

    internal fun restoreCard(removed: RemovedFavoriteCard): FavoritesState {
        if (findCard(removed.card.id) != null) return this

        fun insertAt(list: List<MediaCard>): List<MediaCard> =
            buildList(list.size + 1) {
                addAll(list)
                add(removed.index.coerceIn(0, list.size), removed.card)
            }
        val nextFeed =
            when (removed.section) {
                FavoritesSection.Movies -> feed.copy(movies = insertAt(feed.movies))
                FavoritesSection.Series -> feed.copy(series = insertAt(feed.series))
                FavoritesSection.Episodes -> feed.copy(episodes = insertAt(feed.episodes))
                FavoritesSection.All -> feed
            }
        return copy(feed = nextFeed)
    }
}

@Immutable
data class HomeState(
    val libraries: List<LibrarySummary> = emptyList(),
    val rails: List<MediaRail> = emptyList(),
    val isRefreshing: Boolean = false,
    val isOffline: Boolean = false,
    val error: String? = null,
)

@Immutable
data class LibraryState(
    val libraryId: String,
    val name: String,
    val kind: LibraryKind = LibraryKind.OTHER,
    val sortBy: LibrarySortBy = LibrarySortBy.TITLE,
    val sortOrder: SortOrder = SortOrder.ASCENDING,
    val filters: LibraryFilters = DEFAULT_LIBRARY_FILTERS,
    val downloadedOnly: Boolean = false,
    val filterOptions: LibraryFilterOptions? = null,
    val isLoadingFilterOptions: Boolean = false,
    val items: List<MediaCard> = emptyList(),
    val totalCount: UInt = 0u,
    val nextStartIndex: UInt? = null,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val error: String? = null,
) {
    val activeFilterCount: Int
        get() =
            (if (filters.watchStatus != WatchStatusFilter.ALL) 1 else 0) +
                (if (filters.favoritesOnly) 1 else 0) +
                filters.genres.size +
                filters.years.size +
                filters.officialRatings.size +
                filters.tags.size +
                (if (filters.startsWith != null) 1 else 0)

    val viewPreferences: LibraryViewPreferences
        get() =
            LibraryViewPreferences(
                sortBy = sortBy,
                sortOrder = sortOrder,
                filters = filters,
            )

    fun matchesQuery(
        libraryId: String,
        sortBy: LibrarySortBy,
        sortOrder: SortOrder,
        filters: LibraryFilters,
        downloadedOnly: Boolean = false,
    ): Boolean =
        this.libraryId == libraryId &&
            this.sortBy == sortBy &&
            this.sortOrder == sortOrder &&
            this.filters == filters &&
            this.downloadedOnly == downloadedOnly

    fun nextLetterJump(letter: String?): LibraryViewPreferences {
        val nextLetter = if (filters.startsWith == letter) null else letter
        val nextFilters = filters.copy(startsWith = nextLetter)
        val switchFromRandom = nextLetter != null && sortBy == LibrarySortBy.RANDOM
        return LibraryViewPreferences(
            sortBy = if (switchFromRandom) LibrarySortBy.TITLE else sortBy,
            sortOrder = if (switchFromRandom) SortOrder.ASCENDING else sortOrder,
            filters = nextFilters,
        )
    }

    internal fun normalizedForCache(): LibraryState =
        if (!isLoading && !isRefreshing && !isLoadingMore) {
            this
        } else {
            copy(
                isLoading = false,
                isRefreshing = false,
                isLoadingMore = false,
            )
        }
}

@Immutable
data class SeriesState(
    val seriesId: String,
    val titleHint: String? = null,
    val overview: SeriesOverview? = null,
    val isLoading: Boolean = false,
    val isLoadingSeason: Boolean = false,
    val error: String? = null,
)

internal fun SeriesTrackPreference?.hasSavedTracks(): Boolean {
    if (this == null) return false
    if (!audioLanguage.isNullOrBlank()) return true
    return when (val sub = subtitle) {
        SeriesSubtitlePreference.Unset -> false
        SeriesSubtitlePreference.Off -> true
        is SeriesSubtitlePreference.Track -> sub.language.isNotBlank()
    }
}

@Immutable
data class DetailState(
    val itemId: String,
    val titleHint: String? = null,
    val detail: ItemDetail? = null,
    val isLoading: Boolean = false,
    val isUpdatingPlayed: Boolean = false,
    val isUpdatingFavorite: Boolean = false,
    val error: String? = null,
)

@Immutable
data class CollectionState(
    val collectionId: String,
    val titleHint: String? = null,
    val items: List<MediaCard> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
)

@Immutable
data class GenreState(
    val genre: String,
    val items: List<MediaCard> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
)

@Immutable
data class AnchorBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

@Immutable
data class ItemContextMenu(
    val itemId: String,
    val title: String,
    val subtitle: ItemSubtitle? = null,
    val kind: MediaKind,
    val seriesId: String? = null,
    val seriesName: String? = null,
    val imageUrl: String? = null,
    val anchorBounds: AnchorBounds? = null,
    val canResume: Boolean = false,
    val isPlayed: Boolean = false,
    val isFavorite: Boolean = false,
    val showGoToSeries: Boolean = false,
)

@Immutable
data class SearchState(
    val scope: SearchScope = SearchScope.ALL,
    val query: String = "",
    val personId: String? = null,
    val results: List<MediaCard> = emptyList(),
    val isSearching: Boolean = false,
    val hasSearched: Boolean = false,
    val error: String? = null,
) {
    fun withScope(nextScope: SearchScope): SearchState {
        if (scope == nextScope) return this
        val activePersonId = personId
        return SearchState(
            scope = nextScope,
            query = query,
            personId = activePersonId,
            isSearching = activePersonId != null || query.isNotBlank(),
        )
    }

    fun withEditedQuery(nextQuery: String): SearchState =
        if (nextQuery.isBlank()) {
            SearchState(scope = scope, query = nextQuery)
        } else {
            copy(
                query = nextQuery,
                personId = null,
                isSearching = false,
                error = null,
            )
        }

    fun withSubmittedQuery(nextQuery: String): SearchState =
        if (nextQuery.isBlank()) {
            SearchState(scope = scope, query = nextQuery)
        } else {
            copy(
                query = nextQuery,
                personId = null,
                isSearching = true,
                error = null,
            )
        }
}

@Immutable
data class LanguageSettingsState(
    val preferences: LanguagePreferences? = null,
    val availableLanguages: List<LanguageOption> = emptyList(),
    val isLoading: Boolean = false,
    val isUpdating: Boolean = false,
    val error: String? = null,
)

@Immutable
data class LibraryScanState(
    val canScan: Boolean = false,
    val isTriggering: Boolean = false,
    val isRunning: Boolean = false,
    val progressPercent: Float? = null,
    val completedRecently: Boolean = false,
    val error: String? = null,
) {
    val isBusy: Boolean
        get() = isTriggering || isRunning
}

@Immutable
data class AccountPinState(
    val flow: AccountPinFlow,
    val step: AccountPinStep,
    val isVerifying: Boolean = false,
    val error: String? = null,
    val errorNonce: Int = 0,
)

enum class LocalNetworkPermissionStatus {
    Granted,
    Required,
    Denied,
}

internal fun isLikelyLocalServerInput(raw: String): Boolean {
    val trimmed = raw.trim().trimEnd('/')
    if (trimmed.isEmpty()) return false
    val withoutScheme =
        trimmed
            .indexOf("://")
            .takeIf { it >= 0 }
            ?.let { trimmed.substring(it + 3) }
            ?: trimmed
    val authority =
        withoutScheme
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
    val hostPort = authority.substringAfterLast('@')
    if (hostPort.isEmpty()) return false
    val host =
        when {
            hostPort.startsWith("[") -> {
                hostPort.substring(1).substringBefore(']').substringBefore('%')
            }

            hostPort.count { it == ':' } > 1 -> {
                hostPort.substringBefore('%')
            }

            else -> {
                hostPort.substringBefore(':')
            }
        }.trimEnd('.').lowercase(Locale.ROOT)
    if (host.isEmpty()) return false
    if (host.contains(':')) {
        return isLocalIpv6Host(host)
    }
    if (isLocalIpv4Host(host)) return true
    return host == "localhost" ||
        host.endsWith(".localhost") ||
        host.endsWith(".local") ||
        host.endsWith(".lan") ||
        host.endsWith(".home") ||
        host.endsWith(".internal") ||
        !host.contains('.')
}

private fun isLocalIpv4Host(host: String): Boolean {
    val parts = host.split('.')
    if (parts.size != 4) return false
    val octets =
        parts.map { part ->
            val value = part.toIntOrNull() ?: return false
            if (value !in 0..255) return false
            value
        }
    val a = octets[0]
    val b = octets[1]
    return a == 10 ||
        a == 127 ||
        (a == 169 && b == 254) ||
        (a == 172 && b in 16..31) ||
        (a == 192 && b == 168)
}

private fun isLocalIpv6Host(host: String): Boolean =
    host == "::1" ||
        host == "0:0:0:0:0:0:0:1" ||
        host.startsWith("fc") ||
        host.startsWith("fd") ||
        host.startsWith("fe8") ||
        host.startsWith("fe9") ||
        host.startsWith("fea") ||
        host.startsWith("feb") ||
        (host.startsWith("::ffff:") && isLocalIpv4Host(host.removePrefix("::ffff:")))

@Immutable
data class ServerEndpointsEditorState(
    val serverId: String,
    val serverName: String,
    val localUrl: String,
    val remoteUrl: String,
    val isSaving: Boolean = false,
    val error: String? = null,
)

@Immutable
data class QuickConnectAuthorizeState(
    val isSubmitting: Boolean = false,
    val isAuthorized: Boolean = false,
    val error: String? = null,
)

internal fun SessionSummary.hasDualEndpoints(): Boolean = !localUrl.isNullOrBlank() && !remoteUrl.isNullOrBlank() && localUrl != remoteUrl

internal fun SavedServer.hasDualEndpoints(): Boolean = !localUrl.isNullOrBlank() && !remoteUrl.isNullOrBlank() && localUrl != remoteUrl

internal fun canDismissServerEndpointsEditor(editor: ServerEndpointsEditorState?): Boolean = editor != null && !editor.isSaving

enum class RemoteSubtitleSource {
    Player,
    Detail,
}

@Immutable
data class RemoteSubtitleSearchState(
    val itemId: String,
    val itemTitle: String,
    val languageCode: String,
    val results: List<RemoteSubtitleResult> = emptyList(),
    val isSearching: Boolean = false,
    val hasSearched: Boolean = false,
    val downloadingSubtitleId: String? = null,
    val error: String? = null,
    val isPermissionDenied: Boolean = false,
    val statusMessage: String? = null,
    val source: RemoteSubtitleSource,
)

internal fun canDismissRemoteSubtitleSearch(state: RemoteSubtitleSearchState?): Boolean =
    state != null && state.downloadingSubtitleId == null

internal fun resolveDefaultRemoteSubtitleLanguage(preferences: LanguagePreferences?): String =
    preferences
        ?.subtitleLanguage
        ?.trim()
        ?.lowercase(Locale.ROOT)
        ?.takeIf { it.isNotEmpty() }
        ?: DEFAULT_REMOTE_SUBTITLE_LANGUAGE

internal fun selectDownloadedSubtitleTrack(
    previousTrackIndices: Set<UInt>,
    updatedTracks: List<SubtitleTrack>,
    searchedLanguageCode: String,
    downloadedSubtitle: RemoteSubtitleResult? = null,
): SubtitleTrack? {
    if (updatedTracks.isEmpty()) return null
    val targetRaw =
        (downloadedSubtitle?.language ?: searchedLanguageCode)
            .trim()
            .lowercase(Locale.ROOT)
    val targetNormalized =
        downloadedSubtitle
            ?.normalizedLanguage
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() }
            ?: normalizeRemoteSubtitleLanguageCode(downloadedSubtitle?.language ?: searchedLanguageCode)
    val addedTracks = updatedTracks.filter { it.index !in previousTrackIndices }
    if (addedTracks.isNotEmpty()) {
        addedTracks
            .firstOrNull {
                it.delivery == SubtitleDelivery.EXTERNAL &&
                    it.isText &&
                    trackMatchesRemoteLanguage(it, targetRaw, targetNormalized)
            }?.let { return it }
        addedTracks
            .firstOrNull { it.delivery == SubtitleDelivery.EXTERNAL && it.isText }
            ?.let { return it }
        addedTracks
            .firstOrNull { it.delivery == SubtitleDelivery.EXTERNAL }
            ?.let { return it }
        return addedTracks.first()
    }
    val languageMatches =
        updatedTracks.filter { trackMatchesRemoteLanguage(it, targetRaw, targetNormalized) }
    if (languageMatches.isEmpty()) return null
    val wantForced = downloadedSubtitle?.isForced
    if (wantForced != null) {
        languageMatches
            .lastOrNull {
                it.isForced == wantForced &&
                    it.delivery == SubtitleDelivery.EXTERNAL &&
                    it.isText
            }?.let { return it }
        languageMatches
            .lastOrNull { it.isForced == wantForced }
            ?.let { return it }
    }
    languageMatches
        .lastOrNull { it.delivery == SubtitleDelivery.EXTERNAL && it.isText }
        ?.let { return it }
    return languageMatches.lastOrNull()
}

internal fun canApplyDownloadedSubtitleLocally(
    resolvedPlan: PlaybackPlan,
    downloadedTrack: SubtitleTrack,
): Boolean {
    if (!downloadedTrack.directPlaySupported) return false
    return when (resolvedPlan.mode) {
        PlaybackMode.OnlineDirectPlay -> {
            true
        }

        is PlaybackMode.OnlineTranscode -> {
            if (downloadedTrack.delivery != SubtitleDelivery.EXTERNAL) return false
            when (val existingSelection = resolvedPlan.selectedSubtitle) {
                SubtitleSelection.Off -> true

                is SubtitleSelection.Track -> {
                    val existingTrack =
                        resolvedPlan.subtitleTracks.firstOrNull { it.index == existingSelection.index }
                    existingTrack?.delivery == SubtitleDelivery.EXTERNAL
                }
            }
        }

        is PlaybackMode.OfflineOriginal,
        is PlaybackMode.OfflineTranscoded,
        -> {
            false
        }
    }
}

private val ISO_639_2_B_AND_LEGACY_TO_1: Map<String, String> =
    mapOf(
        "alb" to "sq",
        "arm" to "hy",
        "baq" to "eu",
        "bur" to "my",
        "chi" to "zh",
        "cze" to "cs",
        "dut" to "nl",
        "fre" to "fr",
        "geo" to "ka",
        "ger" to "de",
        "gre" to "el",
        "ice" to "is",
        "mac" to "mk",
        "mao" to "mi",
        "may" to "ms",
        "mol" to "ro",
        "per" to "fa",
        "rum" to "ro",
        "scc" to "sr",
        "scr" to "hr",
        "slo" to "sk",
        "tib" to "bo",
        "wel" to "cy",
        "iw" to "he",
        "in" to "id",
        "ji" to "yi",
        "mo" to "ro",
    )

private val ISO_639_2_TO_1: Map<String, String> by lazy {
    buildMap {
        for (iso1 in Locale.getISOLanguages()) {
            val canonicalIso1 = ISO_639_2_B_AND_LEGACY_TO_1[iso1] ?: iso1
            val iso3 = runCatching { Locale.forLanguageTag(canonicalIso1).isO3Language }.getOrNull()
            if (!iso3.isNullOrBlank()) {
                put(iso3.lowercase(Locale.ROOT), canonicalIso1)
            }
        }
        putAll(ISO_639_2_B_AND_LEGACY_TO_1)
    }
}

private fun normalizeRemoteSubtitleLanguageCode(raw: String?): String? {
    val trimmed = raw?.trim()?.lowercase(Locale.ROOT) ?: return null
    val primary = trimmed.substringBefore('-').substringBefore('_')
    if (primary.isEmpty() || primary == "und" || primary == "unknown") return null
    return ISO_639_2_TO_1[primary] ?: primary
}

private fun trackMatchesRemoteLanguage(
    track: SubtitleTrack,
    targetRaw: String,
    targetNormalized: String?,
): Boolean {
    if (targetRaw.isEmpty() && targetNormalized == null) return false
    val trackNormalized =
        track.normalizedLanguage
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() }
            ?.let { ISO_639_2_B_AND_LEGACY_TO_1[it] ?: it }
            ?: normalizeRemoteSubtitleLanguageCode(track.language)
    if (targetNormalized != null && trackNormalized != null && trackNormalized == targetNormalized) {
        return true
    }
    if (targetRaw.isNotEmpty()) {
        val targetPrimary = targetRaw.substringBefore('-').substringBefore('_')
        val rawLanguage = track.language?.trim()?.lowercase(Locale.ROOT)
        if (rawLanguage != null) {
            if (rawLanguage == targetRaw || rawLanguage == targetPrimary) return true
            val rawPrimary = rawLanguage.substringBefore('-').substringBefore('_')
            if (rawPrimary == targetPrimary) return true
        }
        if (trackNormalized != null && (trackNormalized == targetRaw || trackNormalized == targetPrimary)) {
            return true
        }
    }
    return false
}

enum class AccountPinFlow {
    Set,
    Change,
    Remove,
}

@Immutable
sealed interface AccountPinStep {
    data object VerifyCurrent : AccountPinStep

    data object EnterNew : AccountPinStep

    @Immutable
    data class ConfirmNew(
        val firstPin: String,
    ) : AccountPinStep
}

@Immutable
data class ProfilePinPrompt(
    val account: SavedAccount,
    val isVerifying: Boolean = false,
    val error: String? = null,
    val errorNonce: Int = 0,
)

internal sealed interface AccountPinStepOutcome {
    data class Updated(
        val nextState: AccountPinState,
    ) : AccountPinStepOutcome

    data class PersistPin(
        val pin: String,
    ) : AccountPinStepOutcome

    data class VerifyCurrentPin(
        val pin: String,
    ) : AccountPinStepOutcome
}

internal fun resolveColdStartUiState(
    accounts: List<SavedAccount>,
    servers: List<SavedServer>,
    session: SessionSummary?,
    settings: AppSettings,
): AppUiState? {
    if (accounts.isEmpty()) {
        return AppUiState.SignIn(
            savedServers = servers,
            settings = settings,
        )
    }
    if (settings.startupBehavior == StartupBehavior.SHOW_PROFILE_PICKER || session == null) {
        return AppUiState.ProfilePicker(
            accounts = accounts,
            servers = servers,
            canCancel = false,
            settings = settings,
        )
    }
    if (session.hasPin) {
        val lockedAccount =
            accounts.firstOrNull { it.accountId == session.accountId } ?: accounts.first()
        return AppUiState.ProfilePicker(
            accounts = accounts,
            servers = servers,
            canCancel = false,
            pinPrompt = ProfilePinPrompt(account = lockedAccount),
            settings = settings,
        )
    }
    return null
}

internal fun resolveAccountPinStep(
    current: AccountPinState,
    enteredPin: String,
    mismatchError: String,
): AccountPinStepOutcome =
    when (val step = current.step) {
        AccountPinStep.EnterNew -> {
            AccountPinStepOutcome.Updated(
                current.copy(
                    step = AccountPinStep.ConfirmNew(firstPin = enteredPin),
                    error = null,
                ),
            )
        }

        is AccountPinStep.ConfirmNew -> {
            if (enteredPin != step.firstPin) {
                AccountPinStepOutcome.Updated(
                    current.copy(
                        step = AccountPinStep.EnterNew,
                        error = mismatchError,
                        errorNonce = current.errorNonce + 1,
                    ),
                )
            } else {
                AccountPinStepOutcome.PersistPin(enteredPin)
            }
        }

        AccountPinStep.VerifyCurrent -> {
            AccountPinStepOutcome.VerifyCurrentPin(enteredPin)
        }
    }

internal fun canCancelSignInToProfiles(state: AppUiState.SignIn): Boolean =
    state.canCancelToProfiles && !state.isSubmitting && state.removingServerId == null

@Immutable
data class DownloadSheetState(
    val target: DownloadTarget,
    val preparedTarget: DownloadTarget? = null,
    val isLoading: Boolean = true,
    val isEnqueuing: Boolean = false,
    val prepare: DownloadPrepareResult? = null,
    val availableFreeBytes: Long? = null,
    val minFreeBytes: Long = 0L,
    val error: String? = null,
)

@Immutable
data class ReadyState(
    val session: SessionSummary,
    val settings: AppSettings = DEFAULT_APP_SETTINGS,
    val languageSettings: LanguageSettingsState = LanguageSettingsState(),
    val libraryScan: LibraryScanState = LibraryScanState(),
    val accountPin: AccountPinState? = null,
    val savedServers: List<SavedServer> = emptyList(),
    val removingServerId: String? = null,
    val localNetworkPermission: LocalNetworkPermissionStatus = LocalNetworkPermissionStatus.Granted,
    val serverEndpointsEditor: ServerEndpointsEditorState? = null,
    val quickConnectAuthorize: QuickConnectAuthorizeState = QuickConnectAuthorizeState(),
    val bitrateOptions: List<BitrateOption> = emptyList(),
    val seekIntervalOptions: List<UInt> = emptyList(),
    val idleTimeoutOptions: List<IdleTimeoutOption> = emptyList(),
    val backStack: List<AppDestination> = listOf(AppDestination.Home),
    val home: HomeState = HomeState(),
    val homeLayout: HomeLayoutPreferences = DEFAULT_HOME_LAYOUT_PREFERENCES,
    val favorites: FavoritesState = FavoritesState(),
    val library: LibraryState? = null,
    val cachedLibrariesById: Map<String, LibraryState> = emptyMap(),
    val libraryPrefsById: Map<String, LibraryViewPreferences> = emptyMap(),
    val seriesById: Map<String, SeriesState> = emptyMap(),
    val detailById: Map<String, DetailState> = emptyMap(),
    val collectionById: Map<String, CollectionState> = emptyMap(),
    val genreByName: Map<String, GenreState> = emptyMap(),
    val search: SearchState = SearchState(),
    val contextMenu: ItemContextMenu? = null,
    val remoteSubtitleSearch: RemoteSubtitleSearchState? = null,
    val downloadSheet: DownloadSheetState? = null,
    val isOpeningPlayback: Boolean = false,
    val transientError: String? = null,
    val lastCrashLog: String? = null,
    val aboutInfo: AppAboutInfo? = null,
) {
    val currentDestination: AppDestination
        get() = backStack.lastOrNull() ?: AppDestination.Home

    val activeNav: NavDestination
        get() =
            backStack.asReversed().firstNotNullOfOrNull { dest ->
                when (dest) {
                    AppDestination.Home -> NavDestination.Home

                    AppDestination.Favorites -> NavDestination.Favorites

                    is AppDestination.Library -> NavDestination.Library(dest.libraryId, dest.name)

                    AppDestination.Settings -> NavDestination.Settings

                    AppDestination.Search,
                    AppDestination.Downloads,
                    is AppDestination.Series,
                    is AppDestination.Detail,
                    is AppDestination.Collection,
                    is AppDestination.Genre,
                    is AppDestination.Player,
                    -> null
                }
            } ?: NavDestination.Home

    fun seriesState(
        seriesId: String,
        titleHint: String? = null,
    ): SeriesState =
        seriesById[seriesId] ?: SeriesState(
            seriesId = seriesId,
            titleHint = titleHint,
            isLoading = true,
        )

    fun detailState(
        itemId: String,
        titleHint: String? = null,
    ): DetailState =
        detailById[itemId] ?: DetailState(
            itemId = itemId,
            titleHint = titleHint,
            isLoading = true,
        )

    fun collectionState(
        collectionId: String,
        titleHint: String? = null,
    ): CollectionState =
        collectionById[collectionId] ?: CollectionState(
            collectionId = collectionId,
            titleHint = titleHint,
            isLoading = true,
        )

    fun genreState(genre: String): GenreState =
        genreByName[genre] ?: GenreState(
            genre = genre,
            isLoading = true,
        )

    fun libraryKind(libraryId: String): LibraryKind = home.libraries.firstOrNull { it.id == libraryId }?.kind ?: LibraryKind.OTHER

    fun libraryState(
        libraryId: String,
        name: String,
    ): LibraryState {
        val kind = libraryKind(libraryId)
        library?.takeIf { it.libraryId == libraryId }?.let { return it.copy(name = name, kind = kind) }
        val saved = libraryPrefsById[libraryId] ?: DEFAULT_LIBRARY_VIEW_PREFERENCES
        cachedLibrariesById[libraryId]
            ?.takeIf { !it.downloadedOnly && it.viewPreferences == saved && it.items.isNotEmpty() }
            ?.let { return it.copy(name = name, kind = kind) }
        return LibraryState(
            libraryId = libraryId,
            name = name,
            kind = kind,
            sortBy = saved.sortBy,
            sortOrder = saved.sortOrder,
            filters = saved.filters,
            isLoading = true,
        )
    }

    fun withLibraryState(next: LibraryState): ReadyState {
        val updatedCache = LinkedHashMap(cachedLibrariesById)
        library?.takeIf { it.libraryId != next.libraryId && !it.downloadedOnly && it.items.isNotEmpty() }?.let { prev ->
            updatedCache.remove(prev.libraryId)
            updatedCache[prev.libraryId] = prev.normalizedForCache()
        }
        if (!next.downloadedOnly) {
            updatedCache.remove(next.libraryId)
            if (next.items.isNotEmpty()) {
                updatedCache[next.libraryId] = next.normalizedForCache()
            }
        }
        while (updatedCache.size > MAX_CACHED_LIBRARIES) {
            val oldest = updatedCache.keys.firstOrNull() ?: break
            updatedCache.remove(oldest)
        }
        return copy(
            library = next,
            cachedLibrariesById = updatedCache,
        )
    }

    fun withLibraryPreferences(
        libraryId: String,
        preferences: LibraryViewPreferences,
    ): ReadyState =
        copy(
            libraryPrefsById =
                if (preferences == DEFAULT_LIBRARY_VIEW_PREFERENCES) {
                    libraryPrefsById - libraryId
                } else {
                    libraryPrefsById + (libraryId to preferences)
                },
            cachedLibrariesById =
                cachedLibrariesById[libraryId]
                    ?.takeIf { it.viewPreferences != preferences }
                    ?.let { cachedLibrariesById - libraryId }
                    ?: cachedLibrariesById,
        )

    fun openLibrary(
        libraryId: String,
        name: String,
    ): ReadyState {
        val target = libraryState(libraryId, name).copy(name = name)
        return withLibraryState(target).copy(
            backStack = listOf(AppDestination.Library(libraryId, name)),
            contextMenu = null,
            remoteSubtitleSearch = null,
            downloadSheet = null,
            transientError = null,
        )
    }

    fun openSearch(scope: SearchScope): ReadyState {
        val nextBackStack =
            if (backStack.lastOrNull() == AppDestination.Search) {
                backStack
            } else {
                backStack + AppDestination.Search
            }
        return copy(
            backStack = nextBackStack,
            search = SearchState(scope = scope),
            contextMenu = null,
            remoteSubtitleSearch = null,
            downloadSheet = null,
            transientError = null,
        )
    }

    fun openPersonSearch(
        personId: String,
        personName: String,
    ): ReadyState {
        val nextBackStack =
            if (backStack.lastOrNull() == AppDestination.Search) {
                backStack
            } else {
                backStack + AppDestination.Search
            }
        return copy(
            backStack = nextBackStack,
            search =
                SearchState(
                    scope = SearchScope.ALL,
                    query = personName,
                    personId = personId,
                    isSearching = true,
                ),
            contextMenu = null,
            remoteSubtitleSearch = null,
            downloadSheet = null,
            transientError = null,
        )
    }

    fun defaultSearchScope(libraryId: String): SearchScope =
        when (home.libraries.firstOrNull { it.id == libraryId }?.kind) {
            LibraryKind.MOVIES -> SearchScope.MOVIES

            LibraryKind.TV_SHOWS -> SearchScope.SHOWS

            LibraryKind.COLLECTIONS,
            LibraryKind.OTHER,
            null,
            -> SearchScope.ALL
        }

    fun withSyncedSession(latest: SessionSummary): Pair<ReadyState, Boolean> {
        if (latest.accountId != session.accountId || latest == session) {
            return this to false
        }
        val endpointFlipped = latest.serverUrl != session.serverUrl
        val syncedServers =
            savedServers.map { saved ->
                if (saved.serverId == latest.serverId) {
                    saved.copy(
                        serverName = latest.serverName,
                        serverUrl = latest.serverUrl,
                        localUrl = latest.localUrl,
                        remoteUrl = latest.remoteUrl,
                        activeEndpointKind = latest.activeEndpointKind,
                    )
                } else {
                    saved
                }
            }
        val updated =
            copy(
                session = latest,
                savedServers = syncedServers,
                cachedLibrariesById = if (endpointFlipped) emptyMap() else cachedLibrariesById,
                favorites = if (endpointFlipped) favorites.copy(isStale = true) else favorites,
            )
        return updated to endpointFlipped
    }

    internal fun withTopPlayerReloading(
        playSessionId: String,
        reloading: Boolean,
        error: String? = null,
    ): ReadyState {
        val top = backStack.lastOrNull() as? AppDestination.Player
        if (top == null || top.plan.playSessionId != playSessionId) {
            return copy(
                isOpeningPlayback = false,
                transientError = error ?: transientError,
            )
        }
        return copy(
            isOpeningPlayback = false,
            backStack = backStack.dropLast(1) + top.copy(isReloading = reloading),
            transientError = error,
        )
    }

    internal fun withReplacedOrPushedPlayer(plan: PlaybackPlan): ReadyState {
        val nextBackStack =
            if (backStack.lastOrNull() is AppDestination.Player) {
                backStack.dropLast(1) + AppDestination.Player(plan)
            } else {
                backStack + AppDestination.Player(plan)
            }
        return copy(
            isOpeningPlayback = false,
            backStack = nextBackStack,
            transientError = null,
        )
    }

    internal fun withSeriesTrackPreference(
        seriesId: String,
        preference: SeriesTrackPreference?,
    ): ReadyState {
        val current = seriesById[seriesId] ?: return this
        val overview = current.overview ?: return this
        val normalized = preference?.takeIf { it.hasSavedTracks() }
        if (overview.savedTrackPreference == normalized) return this
        val updated = current.copy(overview = overview.copy(savedTrackPreference = normalized))
        return copy(seriesById = seriesById + (seriesId to updated))
    }
}

@Immutable
sealed interface SignInAuthMode {
    data object Picker : SignInAuthMode

    @Immutable
    data class Password(
        val username: String = "",
        val selectedUser: PublicUser? = null,
    ) : SignInAuthMode

    @Immutable
    data class QuickConnect(
        val session: QuickConnectSession? = null,
        val isStarting: Boolean = false,
        val isCompleting: Boolean = false,
        val isExpired: Boolean = false,
    ) : SignInAuthMode
}

@Immutable
sealed interface AppUiState {
    val settings: AppSettings

    @Immutable
    data class Booting(
        override val settings: AppSettings = DEFAULT_APP_SETTINGS,
    ) : AppUiState

    @Immutable
    data class ProfilePicker(
        val accounts: List<SavedAccount>,
        val servers: List<SavedServer> = emptyList(),
        val isBusy: Boolean = false,
        val error: String? = null,
        val canCancel: Boolean = false,
        val pinPrompt: ProfilePinPrompt? = null,
        override val settings: AppSettings = DEFAULT_APP_SETTINGS,
    ) : AppUiState

    @Immutable
    data class SignIn(
        val serverUrl: String = DEFAULT_SERVER_URL,
        val username: String = "",
        val savedServers: List<SavedServer> = emptyList(),
        val removingServerId: String? = null,
        val discoveredServers: List<DiscoveredServer> = emptyList(),
        val isDiscovering: Boolean = false,
        val localNetworkPermission: LocalNetworkPermissionStatus = LocalNetworkPermissionStatus.Granted,
        val isConnecting: Boolean = false,
        val connection: ServerConnectionInfo? = null,
        val authMode: SignInAuthMode = SignInAuthMode.Picker,
        val isSubmitting: Boolean = false,
        val canCancelToProfiles: Boolean = false,
        val error: String? = null,
        override val settings: AppSettings = DEFAULT_APP_SETTINGS,
    ) : AppUiState {
        val hasAccountChoices: Boolean
            get() =
                connection != null &&
                    (connection.publicUsers.isNotEmpty() || connection.quickConnectEnabled)

        val uniqueDiscoveredServers: List<DiscoveredServer>
            get() {
                if (savedServers.isEmpty()) return discoveredServers
                val savedIds = savedServers.mapTo(HashSet()) { it.serverId }
                val savedUrls =
                    savedServers.flatMapTo(HashSet()) { server ->
                        listOfNotNull(server.serverUrl, server.localUrl, server.remoteUrl).map { url ->
                            url
                                .trim()
                                .trimEnd('/')
                                .lowercase(Locale.ROOT)
                        }
                    }
                return discoveredServers.filterNot { server ->
                    server.id in savedIds ||
                        server.url
                            .trim()
                            .trimEnd('/')
                            .lowercase(Locale.ROOT) in savedUrls
                }
            }
    }

    @Immutable
    data class Ready(
        val ready: ReadyState,
    ) : AppUiState {
        override val settings: AppSettings
            get() = ready.settings
    }
}

@Immutable
sealed interface AppEvent {
    data object OpenProfilePicker : AppEvent

    data object CancelProfilePicker : AppEvent

    data class SelectProfile(
        val accountId: String,
    ) : AppEvent

    data class SubmitProfilePin(
        val accountId: String,
        val pin: String,
    ) : AppEvent

    data object DismissProfilePin : AppEvent

    data class RecoverForgottenPin(
        val accountId: String,
    ) : AppEvent

    data class RemoveProfile(
        val accountId: String,
    ) : AppEvent

    data class StartAccountPinFlow(
        val flow: AccountPinFlow,
    ) : AppEvent

    data class SubmitAccountPin(
        val pin: String,
    ) : AppEvent

    data object DismissAccountPinFlow : AppEvent

    data class EditServerEndpoints(
        val serverId: String? = null,
    ) : AppEvent

    data object DismissServerEndpointsEditor : AppEvent

    data class SaveServerEndpoints(
        val localUrl: String,
        val remoteUrl: String,
        val verifyConnectivity: Boolean,
    ) : AppEvent

    data object RecheckServerEndpoint : AppEvent

    data class RemoveServer(
        val serverId: String,
    ) : AppEvent

    data object RequestLocalNetworkPermission : AppEvent

    data object OpenAddAccount : AppEvent

    data object OpenAddServer : AppEvent

    data object CancelAddAccount : AppEvent

    data object DiscoverServers : AppEvent

    data class ConnectServer(
        val serverUrl: String,
    ) : AppEvent

    data object SignInBack : AppEvent

    data object SignInChangeServer : AppEvent

    data class SignInSelectUser(
        val user: PublicUser,
    ) : AppEvent

    data object SignInUsePassword : AppEvent

    data object SignInBackToPicker : AppEvent

    data object StartQuickConnect : AppEvent

    data object CancelQuickConnect : AppEvent

    data class AuthorizeQuickConnect(
        val code: String,
    ) : AppEvent

    data object ResetQuickConnectAuthorize : AppEvent

    data class SignIn(
        val serverUrl: String,
        val username: String,
        val password: String,
    ) : AppEvent

    data object SignOut : AppEvent

    data class SetAccent(
        val accent: AccentPalette,
    ) : AppEvent

    data class SetMaxBitrate(
        val maxBitrateBps: UInt?,
    ) : AppEvent

    data class SetSeekBackSeconds(
        val seconds: UInt,
    ) : AppEvent

    data class SetSeekForwardSeconds(
        val seconds: UInt,
    ) : AppEvent

    data class SetSubtitleStyle(
        val style: SubtitleStyle,
    ) : AppEvent

    data class SetSegmentSkipPreferences(
        val preferences: SegmentSkipPreferences,
    ) : AppEvent

    data object LoadLanguageSettings : AppEvent

    data class UpdateLanguagePreferences(
        val preferences: LanguagePreferences,
    ) : AppEvent

    data class TriggerLibraryScan(
        val libraryId: String?,
    ) : AppEvent

    data object ClearCrashLog : AppEvent

    data class SetAutoPlayNextEpisode(
        val enabled: Boolean,
    ) : AppEvent

    data class SetIdleTimeoutMinutes(
        val minutes: UInt?,
    ) : AppEvent

    data class SetStartupBehavior(
        val behavior: StartupBehavior,
    ) : AppEvent

    data class SetMatchFrameRateMode(
        val mode: MatchFrameRateMode,
    ) : AppEvent

    data class SetAudioOffsetMs(
        val offsetMs: Int,
    ) : AppEvent

    data class SetAudioNormalizationMode(
        val mode: AudioNormalizationMode,
    ) : AppEvent

    data class SetTimeFormat(
        val format: TimeFormatPreference,
    ) : AppEvent

    data class SetDateFormat(
        val format: DateFormatPreference,
    ) : AppEvent

    data class SaveHomeLayout(
        val preferences: HomeLayoutPreferences,
    ) : AppEvent

    data object ResetHomeLayout : AppEvent

    data class SelectNav(
        val nav: NavDestination,
    ) : AppEvent

    data object NavigateBack : AppEvent

    data object RefreshHome : AppEvent

    data class FavoritesSelectSection(
        val section: FavoritesSection,
    ) : AppEvent

    data class FavoritesSetUnwatchedOnly(
        val unwatchedOnly: Boolean,
    ) : AppEvent

    data object RefreshFavorites : AppEvent

    data class CardClick(
        val card: MediaCard,
    ) : AppEvent

    data class CardLongPress(
        val card: MediaCard,
        val anchorBounds: AnchorBounds? = null,
    ) : AppEvent

    data class EpisodeLongPress(
        val seriesId: String,
        val episode: EpisodeItem,
        val anchorBounds: AnchorBounds? = null,
    ) : AppEvent

    data object DismissContextMenu : AppEvent

    data class LibraryUpdateQuery(
        val sortBy: LibrarySortBy,
        val sortOrder: SortOrder,
        val filters: LibraryFilters,
    ) : AppEvent

    data object LibraryResetFilters : AppEvent

    data object LibraryLoadFilterOptions : AppEvent

    data class LibraryJumpLetter(
        val letter: String?,
    ) : AppEvent

    data object LibraryLoadMore : AppEvent

    data object RefreshLibrary : AppEvent

    data class SelectSeason(
        val seriesId: String,
        val seasonId: String,
    ) : AppEvent

    data class SaveSeriesTrackPreference(
        val seriesId: String,
        val audioLanguage: String?,
        val subtitle: SeriesSubtitlePreference?,
    ) : AppEvent

    data class ClearSeriesTrackPreference(
        val seriesId: String,
    ) : AppEvent

    data class PlayItem(
        val itemId: String,
        val resume: Boolean,
        val mediaSourceId: String? = null,
        val preference: PlaybackPreference = PlaybackPreference.PREFER_OFFLINE,
    ) : AppEvent

    data class OpenSeries(
        val seriesId: String,
        val titleHint: String?,
    ) : AppEvent

    data class OpenDetail(
        val itemId: String,
        val titleHint: String?,
    ) : AppEvent

    data class OpenCollection(
        val collectionId: String,
        val titleHint: String?,
    ) : AppEvent

    data class OpenGenre(
        val genre: String,
    ) : AppEvent

    data class TogglePlayed(
        val itemId: String,
        val played: Boolean,
    ) : AppEvent

    data class ToggleFavorite(
        val itemId: String,
        val favorite: Boolean,
    ) : AppEvent

    data class RemoveFromContinueWatching(
        val itemId: String,
    ) : AppEvent

    data class OpenSearch(
        val scope: SearchScope,
    ) : AppEvent

    data class SearchByPerson(
        val personId: String,
        val personName: String,
    ) : AppEvent

    data class SearchScopeChange(
        val scope: SearchScope,
    ) : AppEvent

    data class SearchQueryChange(
        val query: String,
    ) : AppEvent

    data class SubmitSearch(
        val query: String,
    ) : AppEvent

    data class ReportPlayback(
        val plan: PlaybackPlan,
        val positionMs: Long,
        val audioStreamIndex: UInt?,
        val subtitleSelection: SubtitleSelection,
        val event: PlaybackEvent,
    ) : AppEvent

    data class ReloadPlayback(
        val currentPlan: PlaybackPlan,
        val positionMs: Long,
        val maxBitrateBps: UInt?,
        val audioStreamIndex: UInt?,
        val subtitleSelection: SubtitleSelection?,
        val persistBitrate: Boolean,
        val mediaSourceId: String? = currentPlan.mediaSourceId,
        val forceSafeAudio: Boolean = false,
        val forceBurnInSubtitles: Boolean = false,
        val forceTranscode: Boolean = false,
        val previousAudioStreamIndex: UInt? = currentPlan.selectedAudioIndex,
        val previousSubtitleSelection: SubtitleSelection = currentPlan.selectedSubtitle,
    ) : AppEvent

    data class SwitchEpisode(
        val currentPlan: PlaybackPlan,
        val currentPositionMs: Long,
        val targetEpisodeId: String,
        val audioStreamIndex: UInt? = currentPlan.selectedAudioIndex,
        val subtitleSelection: SubtitleSelection = currentPlan.selectedSubtitle,
    ) : AppEvent

    data class ClosePlayback(
        val plan: PlaybackPlan,
        val finalPositionMs: Long,
        val audioStreamIndex: UInt? = plan.selectedAudioIndex,
        val subtitleSelection: SubtitleSelection = plan.selectedSubtitle,
    ) : AppEvent

    data class OpenRemoteSubtitleSearch(
        val itemId: String,
        val itemTitle: String,
        val source: RemoteSubtitleSource,
    ) : AppEvent

    data class SearchRemoteSubtitles(
        val languageCode: String,
    ) : AppEvent

    data class DownloadRemoteSubtitle(
        val subtitleId: String,
        val playerPositionMs: Long? = null,
        val playerAudioStreamIndex: UInt? = null,
        val playerSubtitleSelection: SubtitleSelection? = null,
        val forceTranscode: Boolean = false,
        val forceSafeAudio: Boolean = false,
    ) : AppEvent

    data object DismissRemoteSubtitleSearch : AppEvent

    data object OpenRemoteDevicePicker : AppEvent

    data object OpenRemoteControls : AppEvent

    data object DismissRemoteSheet : AppEvent

    data object RefreshRemoteSessions : AppEvent

    data class SelectRemoteDevice(
        val deviceId: String?,
    ) : AppEvent

    data object RemotePlayPause : AppEvent

    data class RemoteSeekBy(
        val deltaMs: Long,
    ) : AppEvent

    data class RemoteSeekTo(
        val positionMs: Long,
    ) : AppEvent

    data object RemotePreviousTrack : AppEvent

    data object RemoteNextTrack : AppEvent

    data object RemoteStop : AppEvent

    data class RemoteSelectAudioTrack(
        val index: UInt,
    ) : AppEvent

    data class RemoteSelectSubtitleTrack(
        val selection: SubtitleSelection,
    ) : AppEvent

    data object DismissRemoteControlError : AppEvent

    data object OpenDownloads : AppEvent

    data class ReorderDownloadQueue(
        val orderedDownloadIds: List<String>,
    ) : AppEvent

    data object LibraryToggleDownloadedOnly : AppEvent

    data class OpenDownloadSheet(
        val target: DownloadTarget,
    ) : AppEvent

    data object DismissDownloadSheet : AppEvent

    data class ConfirmDownload(
        val request: EnqueueDownloadRequest,
    ) : AppEvent

    data class SetDownloadPaused(
        val downloadId: String? = null,
        val paused: Boolean,
    ) : AppEvent

    data class DeleteDownloads(
        val scope: DownloadDeleteScope,
    ) : AppEvent

    data class SetDownloadQuality(
        val quality: DownloadQuality,
    ) : AppEvent

    data class SetDownloadWifiOnly(
        val enabled: Boolean,
    ) : AppEvent

    data class SetDeleteDownloadAfterWatching(
        val enabled: Boolean,
    ) : AppEvent
}

@Immutable
enum class RemoteControlSheet {
    None,
    DevicePicker,
    Controls,
}

@Immutable
data class RemoteControlState(
    val activeTarget: RemoteSession? = null,
    val availableSessions: List<RemoteSession> = emptyList(),
    val activeSheet: RemoteControlSheet = RemoteControlSheet.None,
    val isLoadingSessions: Boolean = false,
    val error: String? = null,
) {
    val isPickerOpen: Boolean
        get() = activeSheet == RemoteControlSheet.DevicePicker

    fun withRefreshedSessions(sessions: List<RemoteSession>): RemoteControlState {
        val updatedTarget = activeTarget?.let { target -> sessions.firstOrNull { it.deviceId == target.deviceId } }
        val nextSheet =
            if (activeSheet == RemoteControlSheet.Controls && updatedTarget == null) {
                RemoteControlSheet.None
            } else {
                activeSheet
            }
        return copy(
            activeTarget = updatedTarget,
            availableSessions = sessions,
            activeSheet = nextSheet,
            isLoadingSessions = false,
            error = null,
        )
    }
}

@Immutable
sealed interface RemotePlaystateAction {
    data object PlayPause : RemotePlaystateAction

    data object Pause : RemotePlaystateAction

    data object Unpause : RemotePlaystateAction

    data object Stop : RemotePlaystateAction

    @Immutable
    data class Seek(
        val positionMs: Long,
    ) : RemotePlaystateAction

    data object NextTrack : RemotePlaystateAction

    data object PreviousTrack : RemotePlaystateAction

    @Immutable
    data class SetAudioStreamIndex(
        val index: UInt,
    ) : RemotePlaystateAction

    @Immutable
    data class SetSubtitleStreamIndex(
        val selection: SubtitleSelection,
    ) : RemotePlaystateAction
}

internal fun ULong.toSafeLong(): Long = coerceAtMost(Long.MAX_VALUE.toULong()).toLong()

internal fun mapRemotePlaystateAction(
    command: RemotePlaystateCommand,
    seekPositionMs: ULong?,
): RemotePlaystateAction? {
    val seekMs = seekPositionMs?.toSafeLong()
    return when (command) {
        RemotePlaystateCommand.PLAY_PAUSE -> RemotePlaystateAction.PlayPause
        RemotePlaystateCommand.PAUSE -> RemotePlaystateAction.Pause
        RemotePlaystateCommand.UNPAUSE -> RemotePlaystateAction.Unpause
        RemotePlaystateCommand.STOP -> RemotePlaystateAction.Stop
        RemotePlaystateCommand.SEEK -> seekMs?.let(RemotePlaystateAction::Seek)
        RemotePlaystateCommand.NEXT_TRACK -> RemotePlaystateAction.NextTrack
        RemotePlaystateCommand.PREVIOUS_TRACK -> RemotePlaystateAction.PreviousTrack
    }
}
