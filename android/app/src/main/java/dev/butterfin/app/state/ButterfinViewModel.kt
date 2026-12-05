package dev.butterfin.app.state

import android.app.Application
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.Log
import android.view.Display
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.butterfin_core.ButterfinClient
import uniffi.butterfin_core.ButterfinException
import uniffi.butterfin_core.CardClickAction
import uniffi.butterfin_core.DisplayProfile
import uniffi.butterfin_core.HdrCapabilities
import uniffi.butterfin_core.LibrarySort
import uniffi.butterfin_core.MediaCard
import uniffi.butterfin_core.PlaybackEvent
import uniffi.butterfin_core.PlaybackPlan

private const val TAG = "ButterfinViewModel"
private const val LIBRARY_PAGE_SIZE: UInt = 60u
private const val SEARCH_LIMIT: UInt = 40u
private const val SEARCH_DEBOUNCE_MS: Long = 300L

private enum class LoadSlot {
    HOME,
    LIBRARY,
    LIBRARY_MORE,
    SERIES,
    SEASON,
    DETAIL,
    SEARCH,
}

class ButterfinViewModel(application: Application) : AndroidViewModel(application) {
    private var client: ButterfinClient? = null
    private var bootstrapped = false
    private var isTvProfile = false
    private val jobs = mutableMapOf<LoadSlot, Job>()

    private val _state = MutableStateFlow<AppUiState>(AppUiState.Booting)
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    fun dispatch(event: AppEvent) {
        when (event) {
            is AppEvent.SignIn -> signIn(event.serverUrl, event.username, event.password)
            AppEvent.SignOut -> signOut()
            is AppEvent.SelectNav -> selectNav(event.nav)
            AppEvent.NavigateBack -> navigateBack()
            AppEvent.RefreshHome -> refreshHome()
            is AppEvent.CardClick -> handleCardClick(event.card)
            is AppEvent.CardLongPress -> openDetail(event.card.id, event.card.title)
            is AppEvent.LibrarySortChange -> setLibrarySort(event.sort)
            is AppEvent.LibraryJumpLetter -> jumpLibraryLetter(event.letter)
            AppEvent.LibraryLoadMore -> loadMoreLibraryItems()
            is AppEvent.SelectSeason -> selectSeason(event.seriesId, event.seasonId)
            is AppEvent.PlayItem -> playItem(event.itemId, event.resume)
            is AppEvent.OpenSeries -> openSeries(event.seriesId, event.titleHint)
            is AppEvent.OpenDetail -> openDetail(event.itemId, event.titleHint)
            is AppEvent.TogglePlayed -> togglePlayed(event.itemId, event.played)
            is AppEvent.SearchQueryChange -> updateSearchQuery(event.query)
            is AppEvent.SubmitSearch -> runSearchNow(event.query)
            is AppEvent.ReportPlayback -> reportPlayback(event.plan, event.positionMs, event.event)
            is AppEvent.ClosePlayback -> closePlayback(event.plan, event.finalPositionMs)
        }
    }

    fun bootstrap(isTv: Boolean) {
        if (bootstrapped) return
        bootstrapped = true
        isTvProfile = isTv

        viewModelScope.launch {
            val created = try {
                ensureClient()
            } catch (e: ButterfinException) {
                _state.value = AppUiState.SignIn(error = e.displayMessage())
                return@launch
            }

            val session = try {
                withContext(Dispatchers.IO) { created.activeSession() }
            } catch (e: ButterfinException) {
                _state.value = AppUiState.SignIn(error = e.displayMessage())
                return@launch
            }

            if (session == null) {
                _state.value = AppUiState.SignIn()
                return@launch
            }

            var cacheError: String? = null
            val cached = try {
                withContext(Dispatchers.IO) { created.cachedHome() }
            } catch (e: ButterfinException) {
                cacheError = e.displayMessage()
                null
            }

            _state.value = AppUiState.Ready(
                ReadyState(
                    session = session,
                    home = HomeState(
                        libraries = cached?.libraries.orEmpty(),
                        rails = cached?.rails.orEmpty(),
                        isRefreshing = true,
                        error = cacheError,
                    ),
                ),
            )
            refreshHome(clearError = cacheError == null)
        }
    }

    private suspend fun ensureClient(): ButterfinClient {
        client?.let { return it }
        val app = getApplication<Application>()
        val profile = if (isTvProfile) DisplayProfile.TV else DisplayProfile.MOBILE
        val hdr = detectHdrCapabilities(app)
        val created = withContext(Dispatchers.IO) {
            ButterfinClient(
                dataDir = app.filesDir.absolutePath,
                deviceName = Build.MODEL ?: "Android",
                profile = profile,
                hdr = hdr,
            )
        }
        client = created
        return created
    }

    private fun launchSlot(slot: LoadSlot, block: suspend () -> Unit) {
        jobs[slot]?.cancel()
        jobs[slot] = viewModelScope.launch { block() }
    }

    private fun cancelSlot(slot: LoadSlot) {
        jobs.remove(slot)?.cancel()
    }

    private fun cancelAllSlots() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
    }

    private inline fun updateReady(transform: (ReadyState) -> ReadyState) {
        val current = _state.value as? AppUiState.Ready ?: return
        _state.value = AppUiState.Ready(transform(current.ready))
    }

    private fun currentReady(): ReadyState? = (_state.value as? AppUiState.Ready)?.ready

    private fun signIn(serverUrl: String, username: String, password: String) {
        if ((_state.value as? AppUiState.SignIn)?.isSubmitting == true) return
        viewModelScope.launch {
            _state.value = AppUiState.SignIn(
                serverUrl = serverUrl,
                username = username,
                isSubmitting = true,
            )
            try {
                val core = ensureClient()
                val session = core.signIn(serverUrl, username, password)
                _state.value = AppUiState.Ready(
                    ReadyState(
                        session = session,
                        home = HomeState(isRefreshing = true),
                    ),
                )
                refreshHome()
            } catch (e: ButterfinException) {
                _state.value = AppUiState.SignIn(
                    serverUrl = serverUrl,
                    username = username,
                    isSubmitting = false,
                    error = e.displayMessage(),
                )
            }
        }
    }

    private fun signOut() {
        val core = client ?: return
        val previous = currentReady()?.session
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { core.signOut() }
                cancelAllSlots()
                _state.value = AppUiState.SignIn(
                    serverUrl = previous?.serverUrl ?: DEFAULT_SERVER_URL,
                    username = previous?.username ?: "",
                )
            } catch (e: ButterfinException) {
                updateReady { it.copy(transientError = e.displayMessage()) }
            }
        }
    }

    private fun selectNav(nav: NavDestination) {
        cancelSlot(LoadSlot.SERIES)
        cancelSlot(LoadSlot.SEASON)
        cancelSlot(LoadSlot.DETAIL)
        when (nav) {
            NavDestination.Home -> updateReady { ready ->
                ready.copy(
                    backStack = listOf(AppDestination.Home),
                    transientError = null,
                ).pruneOffStackStates()
            }

            NavDestination.Search -> updateReady { ready ->
                ready.copy(
                    backStack = listOf(AppDestination.Search),
                    transientError = null,
                ).pruneOffStackStates()
            }

            is NavDestination.Library -> {
                val existing = currentReady()?.library?.takeIf { it.libraryId == nav.libraryId }
                updateReady { ready ->
                    ready.copy(
                        backStack = listOf(AppDestination.Library(nav.libraryId, nav.name)),
                        library = existing ?: LibraryState(
                            libraryId = nav.libraryId,
                            name = nav.name,
                            sort = LibrarySort.TITLE_ASC,
                            isLoading = true,
                        ),
                        transientError = null,
                    ).pruneOffStackStates()
                }
                if (existing == null) {
                    loadLibraryFirstPage(nav.libraryId, nav.name, LibrarySort.TITLE_ASC, null)
                } else if (existing.items.isEmpty() && !existing.isLoading) {
                    loadLibraryFirstPage(nav.libraryId, nav.name, existing.sort, existing.startsWith)
                }
            }
        }
    }

    private fun navigateBack() {
        val ready = currentReady() ?: return
        if (ready.backStack.size <= 1) return
        when (ready.backStack.last()) {
            is AppDestination.Series -> {
                cancelSlot(LoadSlot.SERIES)
                cancelSlot(LoadSlot.SEASON)
            }

            is AppDestination.Detail -> cancelSlot(LoadSlot.DETAIL)

            AppDestination.Home,
            is AppDestination.Library,
            AppDestination.Search,
            is AppDestination.Player -> Unit
        }
        updateReady { current ->
            current.copy(
                backStack = current.backStack.dropLast(1),
                transientError = null,
            ).pruneOffStackStates()
        }
    }

    private fun refreshHome(clearError: Boolean = true) {
        val core = client ?: return
        if (currentReady() == null) return
        launchSlot(LoadSlot.HOME) {
            updateReady {
                it.copy(
                    home = it.home.copy(
                        isRefreshing = true,
                        error = if (clearError) null else it.home.error,
                    ),
                )
            }
            try {
                val feed = core.refreshHome()
                updateReady {
                    it.copy(
                        home = HomeState(
                            libraries = feed.libraries,
                            rails = feed.rails,
                            isRefreshing = false,
                        ),
                    )
                }
            } catch (e: ButterfinException) {
                updateReady {
                    it.copy(
                        home = it.home.copy(
                            isRefreshing = false,
                            error = e.displayMessage(),
                        ),
                    )
                }
            }
        }
    }

    private fun handleCardClick(card: MediaCard) {
        when (card.clickAction) {
            CardClickAction.PLAY -> playItem(card.id, resume = true)
            CardClickAction.OPEN_SERIES -> openSeries(card.id, card.title)
        }
    }

    private fun setLibrarySort(sort: LibrarySort) {
        val lib = currentReady()?.library ?: return
        if (lib.sort == sort && !lib.isLoading) return
        val nextStartsWith = when (sort) {
            LibrarySort.RECENTLY_ADDED -> null
            LibrarySort.TITLE_ASC,
            LibrarySort.UNWATCHED -> lib.startsWith
        }
        loadLibraryFirstPage(lib.libraryId, lib.name, sort, nextStartsWith)
    }

    private fun jumpLibraryLetter(letter: String?) {
        val lib = currentReady()?.library ?: return
        val normalized = if (lib.startsWith == letter) null else letter
        loadLibraryFirstPage(lib.libraryId, lib.name, lib.sort, normalized)
    }

    private fun loadLibraryFirstPage(
        libraryId: String,
        name: String,
        sort: LibrarySort,
        startsWith: String?,
    ) {
        val core = client ?: return
        cancelSlot(LoadSlot.LIBRARY_MORE)
        updateReady { ready ->
            ready.copy(
                library = LibraryState(
                    libraryId = libraryId,
                    name = name,
                    sort = sort,
                    startsWith = startsWith,
                    isLoading = true,
                ),
            )
        }
        launchSlot(LoadSlot.LIBRARY) {
            try {
                val page = core.libraryPage(
                    libraryId = libraryId,
                    sort = sort,
                    startsWith = startsWith,
                    startIndex = 0u,
                    limit = LIBRARY_PAGE_SIZE,
                )
                updateReady { ready ->
                    val active = ready.library
                    if (active == null || !active.matchesQuery(libraryId, sort, startsWith)) {
                        return@updateReady ready
                    }
                    ready.copy(
                        library = active.copy(
                            items = page.items,
                            totalCount = page.totalCount,
                            nextStartIndex = page.nextStartIndex,
                            isLoading = false,
                            isLoadingMore = false,
                            error = null,
                        ),
                    )
                }
            } catch (e: ButterfinException) {
                updateReady { ready ->
                    val active = ready.library
                    if (active == null || !active.matchesQuery(libraryId, sort, startsWith)) {
                        return@updateReady ready
                    }
                    ready.copy(
                        library = active.copy(
                            isLoading = false,
                            isLoadingMore = false,
                            error = e.displayMessage(),
                        ),
                    )
                }
            }
        }
    }

    private fun loadMoreLibraryItems() {
        val core = client ?: return
        val lib = currentReady()?.library ?: return
        val nextStart = lib.nextStartIndex ?: return
        if (lib.isLoading || lib.isLoadingMore) return

        updateReady { ready ->
            ready.copy(library = ready.library?.copy(isLoadingMore = true, error = null))
        }
        launchSlot(LoadSlot.LIBRARY_MORE) {
            try {
                val page = core.libraryPage(
                    libraryId = lib.libraryId,
                    sort = lib.sort,
                    startsWith = lib.startsWith,
                    startIndex = nextStart,
                    limit = LIBRARY_PAGE_SIZE,
                )
                updateReady { ready ->
                    val active = ready.library
                    if (active == null || !active.matchesQuery(lib.libraryId, lib.sort, lib.startsWith)) {
                        return@updateReady ready
                    }
                    ready.copy(
                        library = active.copy(
                            items = active.items + page.items,
                            totalCount = page.totalCount,
                            nextStartIndex = page.nextStartIndex,
                            isLoadingMore = false,
                            error = null,
                        ),
                    )
                }
            } catch (e: ButterfinException) {
                updateReady { ready ->
                    val active = ready.library
                    if (active == null || !active.matchesQuery(lib.libraryId, lib.sort, lib.startsWith)) {
                        return@updateReady ready
                    }
                    ready.copy(
                        library = active.copy(
                            isLoadingMore = false,
                            error = e.displayMessage(),
                        ),
                    )
                }
            }
        }
    }

    private fun openSeries(seriesId: String, titleHint: String?) {
        val core = client ?: return
        cancelSlot(LoadSlot.SEASON)
        updateReady { ready ->
            val existing = ready.seriesById[seriesId]
            val next = existing?.copy(
                titleHint = titleHint ?: existing.titleHint,
                isLoading = existing.overview == null,
                error = null,
            ) ?: SeriesState(
                seriesId = seriesId,
                titleHint = titleHint,
                isLoading = true,
            )
            ready.copy(
                backStack = ready.backStack + AppDestination.Series(seriesId, titleHint),
                seriesById = ready.seriesById + (seriesId to next),
                transientError = null,
            )
        }
        launchSlot(LoadSlot.SERIES) {
            try {
                val overview = core.seriesOverview(seriesId)
                updateReady { ready ->
                    val current = ready.seriesById[seriesId] ?: return@updateReady ready
                    ready.copy(
                        seriesById = ready.seriesById + (
                            seriesId to current.copy(
                                overview = overview,
                                isLoading = false,
                                error = null,
                            )
                        ),
                    )
                }
            } catch (e: ButterfinException) {
                updateReady { ready ->
                    val current = ready.seriesById[seriesId] ?: return@updateReady ready
                    ready.copy(
                        seriesById = ready.seriesById + (
                            seriesId to current.copy(
                                isLoading = false,
                                error = e.displayMessage(),
                            )
                        ),
                    )
                }
            }
        }
    }

    private fun selectSeason(seriesId: String, seasonId: String) {
        val core = client ?: return
        val currentSeries = currentReady()?.seriesById?.get(seriesId) ?: return
        val overview = currentSeries.overview ?: return
        if (overview.selectedSeasonId == seasonId && !currentSeries.isLoadingSeason) return

        updateReady { ready ->
            val current = ready.seriesById[seriesId] ?: return@updateReady ready
            ready.copy(
                seriesById = ready.seriesById + (
                    seriesId to current.copy(
                        overview = current.overview?.copy(selectedSeasonId = seasonId),
                        isLoadingSeason = true,
                        error = null,
                    )
                ),
            )
        }
        launchSlot(LoadSlot.SEASON) {
            try {
                val episodes = core.seasonEpisodes(seriesId, seasonId)
                updateReady { ready ->
                    val current = ready.seriesById[seriesId] ?: return@updateReady ready
                    val currentOverview = current.overview
                    if (currentOverview == null || currentOverview.selectedSeasonId != seasonId) {
                        return@updateReady ready
                    }
                    ready.copy(
                        seriesById = ready.seriesById + (
                            seriesId to current.copy(
                                overview = currentOverview.copy(
                                    selectedSeasonId = seasonId,
                                    episodes = episodes,
                                ),
                                isLoadingSeason = false,
                                error = null,
                            )
                        ),
                    )
                }
            } catch (e: ButterfinException) {
                updateReady { ready ->
                    val current = ready.seriesById[seriesId] ?: return@updateReady ready
                    if (current.overview?.selectedSeasonId != seasonId) {
                        return@updateReady ready
                    }
                    ready.copy(
                        seriesById = ready.seriesById + (
                            seriesId to current.copy(
                                isLoadingSeason = false,
                                error = e.displayMessage(),
                            )
                        ),
                    )
                }
            }
        }
    }

    private fun openDetail(itemId: String, titleHint: String?) {
        val core = client ?: return
        updateReady { ready ->
            val existing = ready.detailById[itemId]
            val next = existing?.copy(
                titleHint = titleHint ?: existing.titleHint,
                isLoading = existing.detail == null,
                error = null,
            ) ?: DetailState(
                itemId = itemId,
                titleHint = titleHint,
                isLoading = true,
            )
            ready.copy(
                backStack = ready.backStack + AppDestination.Detail(itemId, titleHint),
                detailById = ready.detailById + (itemId to next),
                transientError = null,
            )
        }
        launchSlot(LoadSlot.DETAIL) {
            try {
                val detail = core.itemDetail(itemId)
                updateReady { ready ->
                    val current = ready.detailById[itemId] ?: return@updateReady ready
                    ready.copy(
                        detailById = ready.detailById + (
                            itemId to current.copy(
                                detail = detail,
                                isLoading = false,
                                error = null,
                            )
                        ),
                    )
                }
            } catch (e: ButterfinException) {
                updateReady { ready ->
                    val current = ready.detailById[itemId] ?: return@updateReady ready
                    ready.copy(
                        detailById = ready.detailById + (
                            itemId to current.copy(
                                isLoading = false,
                                error = e.displayMessage(),
                            )
                        ),
                    )
                }
            }
        }
    }

    private fun togglePlayed(itemId: String, played: Boolean) {
        val core = client ?: return
        if (currentReady()?.detailById?.get(itemId)?.isUpdatingPlayed == true) return
        updateReady { ready ->
            val current = ready.detailById[itemId] ?: return@updateReady ready
            ready.copy(
                detailById = ready.detailById + (
                    itemId to current.copy(isUpdatingPlayed = true, error = null)
                ),
            )
        }
        viewModelScope.launch {
            try {
                core.setPlayed(itemId, played)
                val refreshed = core.itemDetail(itemId)
                updateReady { ready ->
                    val current = ready.detailById[itemId] ?: return@updateReady ready
                    ready.copy(
                        detailById = ready.detailById + (
                            itemId to current.copy(
                                detail = refreshed,
                                isUpdatingPlayed = false,
                                error = null,
                            )
                        ),
                    )
                }
                refreshHome()
                refreshActiveBackStack(excludeDetailId = itemId)
            } catch (e: ButterfinException) {
                updateReady { ready ->
                    val current = ready.detailById[itemId] ?: return@updateReady ready
                    ready.copy(
                        detailById = ready.detailById + (
                            itemId to current.copy(
                                isUpdatingPlayed = false,
                                error = e.displayMessage(),
                            )
                        ),
                    )
                }
            }
        }
    }

    private fun updateSearchQuery(query: String) {
        updateReady { ready ->
            ready.copy(search = ready.search.copy(query = query, error = null))
        }
        cancelSlot(LoadSlot.SEARCH)
        if (query.trim().length < 2) {
            if (query.isBlank()) {
                updateReady { ready ->
                    ready.copy(search = SearchState(query = query))
                }
            }
            return
        }
        launchSlot(LoadSlot.SEARCH) {
            delay(SEARCH_DEBOUNCE_MS)
            executeSearch(query)
        }
    }

    private fun runSearchNow(query: String) {
        cancelSlot(LoadSlot.SEARCH)
        updateReady { ready ->
            ready.copy(search = ready.search.copy(query = query, error = null))
        }
        if (query.isBlank()) return
        launchSlot(LoadSlot.SEARCH) {
            executeSearch(query)
        }
    }

    private suspend fun executeSearch(query: String) {
        val core = client ?: return
        updateReady { ready ->
            ready.copy(search = ready.search.copy(isSearching = true, error = null))
        }
        try {
            val results = core.search(query, SEARCH_LIMIT)
            updateReady { ready ->
                if (ready.search.query != query) return@updateReady ready
                ready.copy(
                    search = ready.search.copy(
                        results = results,
                        isSearching = false,
                        hasSearched = true,
                        error = null,
                    ),
                )
            }
        } catch (e: ButterfinException) {
            updateReady { ready ->
                if (ready.search.query != query) return@updateReady ready
                ready.copy(
                    search = ready.search.copy(
                        isSearching = false,
                        hasSearched = true,
                        error = e.displayMessage(),
                    ),
                )
            }
        }
    }

    private fun playItem(itemId: String, resume: Boolean) {
        val core = client ?: return
        if (currentReady()?.isOpeningPlayback == true) return
        viewModelScope.launch {
            updateReady { it.copy(isOpeningPlayback = true, transientError = null) }
            try {
                val plan = core.resolvePlayback(itemId, resume)
                updateReady { ready ->
                    ready.copy(
                        isOpeningPlayback = false,
                        backStack = ready.backStack + AppDestination.Player(plan),
                        transientError = null,
                    )
                }
            } catch (e: ButterfinException) {
                updateReady { ready ->
                    ready.copy(
                        isOpeningPlayback = false,
                        transientError = e.displayMessage(),
                    )
                }
            }
        }
    }

    private fun reportPlayback(plan: PlaybackPlan, positionMs: Long, event: PlaybackEvent) {
        val core = client ?: return
        viewModelScope.launch {
            try {
                core.reportPlayback(
                    itemId = plan.itemId,
                    mediaSourceId = plan.mediaSourceId,
                    playSessionId = plan.playSessionId,
                    playMethod = plan.playMethod,
                    positionMs = positionMs.coerceAtLeast(0L).toULong(),
                    event = event,
                )
            } catch (e: ButterfinException) {
                Log.w(TAG, "Playback report ($event) failed for ${plan.itemId}: ${e.displayMessage()}")
            }
        }
    }

    private fun closePlayback(plan: PlaybackPlan, finalPositionMs: Long) {
        val core = client ?: return
        updateReady { ready ->
            val popped = if ((ready.currentDestination as? AppDestination.Player)?.plan?.playSessionId == plan.playSessionId) {
                ready.backStack.dropLast(1).ifEmpty { listOf(AppDestination.Home) }
            } else {
                ready.backStack
            }
            ready.copy(backStack = popped)
        }
        viewModelScope.launch {
            try {
                core.reportPlayback(
                    itemId = plan.itemId,
                    mediaSourceId = plan.mediaSourceId,
                    playSessionId = plan.playSessionId,
                    playMethod = plan.playMethod,
                    positionMs = finalPositionMs.coerceAtLeast(0L).toULong(),
                    event = PlaybackEvent.STOPPED,
                )
            } catch (e: ButterfinException) {
                Log.w(TAG, "Playback stop report failed for ${plan.itemId}: ${e.displayMessage()}")
                updateReady { it.copy(transientError = e.displayMessage()) }
            }
            refreshHome()
            refreshActiveBackStack()
        }
    }

    private fun refreshActiveBackStack(excludeDetailId: String? = null) {
        val ready = currentReady() ?: return
        val topDetail = ready.backStack.asReversed()
            .filterIsInstance<AppDestination.Detail>()
            .firstOrNull { it.itemId != excludeDetailId }
        if (topDetail != null) {
            refreshDetailSilently(topDetail.itemId)
        }

        val topSeries = ready.backStack.asReversed()
            .filterIsInstance<AppDestination.Series>()
            .firstOrNull()
        if (topSeries != null) {
            refreshSeriesSilently(topSeries.seriesId)
        }
    }

    private fun refreshDetailSilently(itemId: String) {
        val core = client ?: return
        val current = currentReady()?.detailById?.get(itemId) ?: return
        if (current.isLoading || current.isUpdatingPlayed) return
        launchSlot(LoadSlot.DETAIL) {
            try {
                val detail = core.itemDetail(itemId)
                updateReady { ready ->
                    val existing = ready.detailById[itemId] ?: return@updateReady ready
                    ready.copy(
                        detailById = ready.detailById + (
                            itemId to existing.copy(
                                detail = detail,
                                isLoading = false,
                            )
                        ),
                    )
                }
            } catch (e: ButterfinException) {
                Log.w(TAG, "Silent detail refresh failed for $itemId: ${e.displayMessage()}")
            }
        }
    }

    private fun refreshSeriesSilently(seriesId: String) {
        val core = client ?: return
        val current = currentReady()?.seriesById?.get(seriesId) ?: return
        if (current.isLoading || current.isLoadingSeason) return
        val selectedSeasonId = current.overview?.selectedSeasonId
        if (selectedSeasonId != null) {
            launchSlot(LoadSlot.SEASON) {
                try {
                    val episodes = core.seasonEpisodes(seriesId, selectedSeasonId)
                    updateReady { ready ->
                        val existing = ready.seriesById[seriesId] ?: return@updateReady ready
                        val currentOverview = existing.overview
                        if (currentOverview == null || currentOverview.selectedSeasonId != selectedSeasonId) {
                            return@updateReady ready
                        }
                        ready.copy(
                            seriesById = ready.seriesById + (
                                seriesId to existing.copy(
                                    overview = currentOverview.copy(episodes = episodes),
                                )
                            ),
                        )
                    }
                } catch (e: ButterfinException) {
                    Log.w(TAG, "Silent season refresh failed for $seriesId/$selectedSeasonId: ${e.displayMessage()}")
                }
            }
        } else {
            launchSlot(LoadSlot.SERIES) {
                try {
                    val overview = core.seriesOverview(seriesId)
                    updateReady { ready ->
                        val existing = ready.seriesById[seriesId] ?: return@updateReady ready
                        ready.copy(
                            seriesById = ready.seriesById + (
                                seriesId to existing.copy(
                                    overview = overview,
                                    isLoading = false,
                                )
                            ),
                        )
                    }
                } catch (e: ButterfinException) {
                    Log.w(TAG, "Silent series refresh failed for $seriesId: ${e.displayMessage()}")
                }
            }
        }
    }

    override fun onCleared() {
        cancelAllSlots()
        client?.close()
        client = null
    }
}

private fun ButterfinException.displayMessage(): String =
    message?.takeIf { it.isNotBlank() } ?: toString()

private fun LibraryState.matchesQuery(
    libraryId: String,
    sort: LibrarySort,
    startsWith: String?,
): Boolean = this.libraryId == libraryId && this.sort == sort && this.startsWith == startsWith

private fun ReadyState.pruneOffStackStates(): ReadyState {
    val activeSeriesIds = backStack.mapNotNull { (it as? AppDestination.Series)?.seriesId }.toSet()
    val activeDetailIds = backStack.mapNotNull { (it as? AppDestination.Detail)?.itemId }.toSet()
    return copy(
        seriesById = seriesById.filterKeys { it in activeSeriesIds },
        detailById = detailById.filterKeys { it in activeDetailIds },
    )
}

private fun detectHdrCapabilities(app: Application): HdrCapabilities {
    val displayManager = app.getSystemService(DisplayManager::class.java)
    val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        ?: return HdrCapabilities(
            hdr10 = false,
            hdr10Plus = false,
            hlg = false,
            dolbyVision = false,
        )

    val supportedTypes: IntArray = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        display.mode.supportedHdrTypes
    } else {
        @Suppress("DEPRECATION")
        display.hdrCapabilities?.supportedHdrTypes ?: IntArray(0)
    }

    return HdrCapabilities(
        hdr10 = Display.HdrCapabilities.HDR_TYPE_HDR10 in supportedTypes,
        hdr10Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS in supportedTypes,
        hlg = Display.HdrCapabilities.HDR_TYPE_HLG in supportedTypes,
        dolbyVision = Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in supportedTypes,
    )
}
