package dev.butterfin.app.downloads

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import dev.butterfin.app.ButterfinRuntime
import dev.butterfin.app.state.toSafeLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import uniffi.butterfin_core.ButterfinClient
import uniffi.butterfin_core.DisplayProfile
import uniffi.butterfin_core.DownloadDeleteScope
import uniffi.butterfin_core.DownloadItem
import uniffi.butterfin_core.DownloadStatus
import uniffi.butterfin_core.MediaKind
import java.util.concurrent.TimeUnit

private const val TAG = "DownloadCoordinator"
internal const val UNIQUE_DOWNLOAD_WORK_NAME = "butterfin-downloads"
internal const val UNIQUE_OFFLINE_SYNC_WORK_NAME = "butterfin-offline-sync"
private const val WORK_BACKOFF_DELAY_SECONDS = 30L
private val COMPLETED_EPISODE_COMPARATOR =
    compareBy<DownloadItem>({ it.seasonNumber ?: UInt.MAX_VALUE }, { it.episodeNumber ?: UInt.MAX_VALUE }, { it.title })

@Immutable
data class DownloadTransferMetrics(
    val bytesPerSecond: Long,
    val remainingSeconds: Long?,
)

@Immutable
data class SeriesDownloadSummary(
    val completedCount: Int,
    val activeCount: Int,
    val pausedCount: Int,
    val failedCount: Int,
    val downloadingProgressPercent: Int?,
)

@Immutable
data class CompletedSeriesGroup(
    val seriesId: String,
    val title: String,
    val posterPath: String?,
    val episodes: List<DownloadItem>,
    val totalBytes: Long,
)

@Immutable
data class DownloadsState(
    val items: List<DownloadItem> = emptyList(),
    val activeMetricsByDownloadId: Map<String, DownloadTransferMetrics> = emptyMap(),
) {
    val byItemId: Map<String, DownloadItem>
    val bySeriesId: Map<String, SeriesDownloadSummary>
    val activeDownloadingItem: DownloadItem?
    val upNextItems: List<DownloadItem>
    val completedStandalone: List<DownloadItem>
    val completedSeriesGroups: List<CompletedSeriesGroup>
    val hasPausedOrFailed: Boolean
    val activeDownloadCount: Int
    val completedCount: Int
    val completedBytes: Long
    val hasRunningOrQueued: Boolean
        get() = activeDownloadCount > 0

    val hasActiveOrQueued: Boolean
        get() = activeDownloadCount > 0

    init {
        val itemMap = LinkedHashMap<String, DownloadItem>(items.size)
        val seriesCounts = HashMap<String, IntArray>()
        val upNext = mutableListOf<DownloadItem>()
        val standalone = mutableListOf<DownloadItem>()
        val completedBySeries = LinkedHashMap<String, MutableList<DownloadItem>>()
        var downloading: DownloadItem? = null
        var pausedOrFailed = false
        var activeCount = 0
        var doneCount = 0
        var doneBytes = 0L

        for (item in items) {
            itemMap[item.itemId] = item
            val sid = item.seriesId?.takeIf { it.isNotBlank() }
            val counts = sid?.let { seriesCounts.getOrPut(it) { intArrayOf(0, 0, 0, 0, -1) } }
            when (item.status) {
                DownloadStatus.DOWNLOADING -> {
                    activeCount += 1
                    if (downloading == null) downloading = item
                    if (counts != null) {
                        counts[1] += 1
                        counts[4] = downloadProgressPercent(item)
                    }
                }

                DownloadStatus.QUEUED -> {
                    activeCount += 1
                    upNext.add(item)
                    if (counts != null) counts[1] += 1
                }

                DownloadStatus.PAUSED -> {
                    pausedOrFailed = true
                    upNext.add(item)
                    if (counts != null) counts[2] += 1
                }

                DownloadStatus.FAILED -> {
                    pausedOrFailed = true
                    upNext.add(item)
                    if (counts != null) counts[3] += 1
                }

                DownloadStatus.COMPLETED -> {
                    doneCount += 1
                    doneBytes += item.bytesDownloaded.toSafeLong()
                    if (counts != null) counts[0] += 1
                    if (item.mediaKind == MediaKind.EPISODE && sid != null) {
                        completedBySeries.getOrPut(sid) { mutableListOf() }.add(item)
                    } else {
                        standalone.add(item)
                    }
                }
            }
        }

        byItemId = itemMap
        bySeriesId =
            seriesCounts.mapValues { (_, c) ->
                SeriesDownloadSummary(c[0], c[1], c[2], c[3], c[4].takeIf { it >= 0 })
            }
        activeDownloadingItem = downloading
        upNextItems = upNext
        completedStandalone = standalone
        completedSeriesGroups =
            completedBySeries
                .map { (seriesId, episodes) ->
                    episodes.sortWith(COMPLETED_EPISODE_COMPARATOR)
                    val first = episodes.first()
                    CompletedSeriesGroup(
                        seriesId = seriesId,
                        title = first.seriesName?.takeIf { it.isNotBlank() } ?: first.title,
                        posterPath = episodes.firstNotNullOfOrNull { it.posterPath },
                        episodes = episodes,
                        totalBytes = episodes.sumOf { it.bytesDownloaded.toSafeLong() },
                    )
                }.sortedBy { it.title.lowercase() }
        hasPausedOrFailed = pausedOrFailed
        activeDownloadCount = activeCount
        completedCount = doneCount
        completedBytes = doneBytes
    }

    internal fun withUpdated(
        items: List<DownloadItem>,
        activeMetricsByDownloadId: Map<String, DownloadTransferMetrics>,
    ): DownloadsState =
        if (this.items == items && this.activeMetricsByDownloadId == activeMetricsByDownloadId) {
            this
        } else {
            DownloadsState(items = items, activeMetricsByDownloadId = activeMetricsByDownloadId)
        }
}

internal fun buildDownloadWorkConstraints(wifiOnly: Boolean): Constraints =
    Constraints
        .Builder()
        .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .setRequiresStorageNotLow(true)
        .build()

internal fun buildOfflineSyncWorkConstraints(): Constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

internal fun downloadWorkPolicy(replace: Boolean): ExistingWorkPolicy =
    if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE

internal open class DownloadWorkScheduler(
    private val context: Context?,
) {
    private fun manager(): WorkManager? =
        context?.let {
            try {
                WorkManager.getInstance(it)
            } catch (e: IllegalStateException) {
                Log.w(TAG, "WorkManager is unavailable; skipping work scheduling", e)
                null
            }
        }

    private inline fun <reified W : ListenableWorker> oneTimeRequest(constraints: Constraints) =
        OneTimeWorkRequestBuilder<W>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, WORK_BACKOFF_DELAY_SECONDS, TimeUnit.SECONDS)
            .build()

    open fun enqueueDownloads(
        wifiOnly: Boolean,
        replace: Boolean,
    ) {
        val request = oneTimeRequest<DownloadWorker>(buildDownloadWorkConstraints(wifiOnly))
        manager()?.enqueueUniqueWork(UNIQUE_DOWNLOAD_WORK_NAME, downloadWorkPolicy(replace), request)
    }

    open fun cancelDownloads() {
        manager()?.cancelUniqueWork(UNIQUE_DOWNLOAD_WORK_NAME)
    }

    open fun enqueueOfflineSync() {
        val request = oneTimeRequest<OfflineSyncWorker>(buildOfflineSyncWorkConstraints())
        manager()?.enqueueUniqueWork(UNIQUE_OFFLINE_SYNC_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }
}

class DownloadCoordinator internal constructor(
    private val runtime: ButterfinRuntime,
    private val scheduler: DownloadWorkScheduler = DownloadWorkScheduler(runtime.application),
    private val ensureClient: suspend () -> ButterfinClient = { runtime.ensureClient(DisplayProfile.MOBILE).second },
    private val currentClientOrNull: () -> ButterfinClient? = runtime::currentClientOrNull,
) {
    internal val workerMutex = Mutex()
    private val stateMutex = Mutex()

    @Volatile
    private var isSessionActive: Boolean = false

    @Volatile
    private var startupJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(DownloadsState())
    val state: StateFlow<DownloadsState> = _state.asStateFlow()
    private val _isHydrated = MutableStateFlow(false)
    val isHydrated: StateFlow<Boolean> = _isHydrated.asStateFlow()

    fun onAppStarted() {
        if (runtime.isTv) return
        startupJob?.cancel()
        startupJob = scope.launch { startSessionSuspending() }
    }

    internal suspend fun startSessionSuspending() {
        if (runtime.isTv) return
        runSafely("Download startup reconciliation failed") {
            val core = ensureClient()
            stateMutex.withLock { isSessionActive = true }
            core.reconcileDownloads()
            val active =
                stateMutex.withLock {
                    if (!isSessionActive) return@withLock false
                    val items = refreshStateLocked(core)
                    if (!isSessionActive) return@withLock false
                    _isHydrated.value = true
                    syncWorkScheduleLocked(core, items, replace = false)
                    true
                }
            if (active) flushPendingReportsSilently(core)
        }
    }

    fun onAppForegrounded() {
        if (runtime.isTv || !isSessionActive) return
        scope.launch {
            val core = currentClientOrNull() ?: return@launch
            refreshStateSuspending()
            if (isSessionActive) flushPendingReportsSilently(core)
        }
    }

    fun refreshState() {
        if (!runtime.isTv && isSessionActive) scope.launch { refreshStateSuspending() }
    }

    suspend fun refreshStateSuspending() {
        if (runtime.isTv || !isSessionActive) return
        withContext(Dispatchers.IO) {
            val core = currentClientOrNull() ?: return@withContext
            runSafely("Failed to refresh download state") { stateMutex.withLock { refreshStateLocked(core) } }
        }
    }

    suspend fun refreshAndSyncWork() {
        if (runtime.isTv || !isSessionActive) return
        withContext(Dispatchers.IO) {
            val core = currentClientOrNull() ?: return@withContext
            stateMutex.withLock { refreshAndSyncInternal(core, replace = false) }
        }
    }

    internal suspend fun pollAndPublishProgress(
        core: ButterfinClient,
        computeMetrics: (List<DownloadItem>) -> Map<String, DownloadTransferMetrics>,
    ): List<DownloadItem> {
        if (runtime.isTv || !isSessionActive) return emptyList()
        return withContext(Dispatchers.IO) {
            stateMutex.withLock {
                if (!isSessionActive) return@withLock emptyList()
                val items = core.listDownloads()
                currentCoroutineContext().ensureActive()
                if (!isSessionActive) return@withLock emptyList()
                val nextState =
                    _state.value.withUpdated(
                        items = items,
                        activeMetricsByDownloadId = computeMetrics(items),
                    )
                if (!isSessionActive) return@withLock emptyList()
                _state.value = nextState
                items
            }
        }
    }

    fun onWifiOnlySettingChanged() {
        if (!runtime.isTv) scope.launch { syncWorkScheduleForSettingsChange() }
    }

    internal suspend fun syncWorkScheduleForSettingsChange() {
        if (runtime.isTv || !isSessionActive) return
        val core = currentClientOrNull() ?: return
        runSafely("Failed to update download worker constraints") {
            withContext(Dispatchers.IO) { stateMutex.withLock { refreshAndSyncInternal(core, replace = true) } }
        }
    }

    fun scheduleOfflineSync() {
        if (!runtime.isTv) scheduler.enqueueOfflineSync()
    }

    suspend fun setPaused(
        downloadId: String?,
        paused: Boolean,
    ) = mutateAndSync { it.setDownloadPaused(downloadId, paused) }

    suspend fun reorderQueue(orderedDownloadIds: List<String>) {
        if (orderedDownloadIds.isNotEmpty()) mutateAndSync { it.reorderDownloadQueue(orderedDownloadIds) }
    }

    suspend fun delete(scope: DownloadDeleteScope) = mutateAndSync(holdLock = false) { it.deleteDownloads(scope) }

    fun clearForSignedOut() {
        if (runtime.isTv) return
        isSessionActive = false
        _isHydrated.value = false
        startupJob?.cancel()
        startupJob = null
        _state.value = DownloadsState()
        scheduler.cancelDownloads()
        scope.launch {
            stateMutex.withLock {
                if (!isSessionActive) _state.value = DownloadsState()
            }
        }
    }

    internal suspend fun flushPendingReportsSilently(core: ButterfinClient) {
        if (!isSessionActive) return
        runSafely("Best-effort offline playback sync failed") {
            val outcome = core.flushPendingPlaybackReports()
            if (outcome.syncedCount > 0u && isSessionActive) stateMutex.withLock { refreshStateLocked(core) }
            if (outcome.hasRetryableFailures && isSessionActive) scheduler.enqueueOfflineSync()
        }
    }

    private suspend fun mutateAndSync(
        holdLock: Boolean = true,
        action: (ButterfinClient) -> Unit,
    ) {
        if (runtime.isTv) return
        withContext(Dispatchers.IO) {
            val core = ensureClient()
            if (!holdLock) action(core)
            stateMutex.withLock {
                if (holdLock) action(core)
                refreshAndSyncInternal(core, replace = false)
            }
        }
    }

    private fun refreshAndSyncInternal(
        core: ButterfinClient,
        replace: Boolean,
    ) {
        if (!isSessionActive) return
        syncWorkScheduleLocked(core, refreshStateLocked(core), replace)
    }

    private fun refreshStateLocked(core: ButterfinClient): List<DownloadItem> {
        if (!isSessionActive) return emptyList()
        val items = core.listDownloads()
        if (!isSessionActive) return emptyList()
        val activeIds =
            items.mapNotNullTo(HashSet()) { item ->
                item.downloadId.takeIf { item.status == DownloadStatus.DOWNLOADING }
            }
        val nextState =
            _state.value.withUpdated(
                items = items,
                activeMetricsByDownloadId = _state.value.activeMetricsByDownloadId.filterKeys { it in activeIds },
            )
        if (!isSessionActive) return emptyList()
        _state.value = nextState
        return items
    }

    private fun syncWorkScheduleLocked(
        core: ButterfinClient,
        items: List<DownloadItem>,
        replace: Boolean,
    ) {
        if (!isSessionActive) return
        val hasPending = items.any { it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING }
        if (hasPending) {
            scheduler.enqueueDownloads(core.settings().downloadWifiOnly, replace)
        } else {
            scheduler.cancelDownloads()
        }
    }

    private inline fun runSafely(
        message: String,
        block: () -> Unit,
    ) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Log.w(TAG, message, t)
        }
    }
}
