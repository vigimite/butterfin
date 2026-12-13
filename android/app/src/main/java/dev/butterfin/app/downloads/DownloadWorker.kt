package dev.butterfin.app.downloads

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.butterfin.app.ButterfinRuntime
import dev.butterfin.app.state.toSafeLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import uniffi.butterfin_core.AudioNormalizationMode
import uniffi.butterfin_core.ButterfinClient
import uniffi.butterfin_core.ButterfinException
import uniffi.butterfin_core.DisplayProfile
import uniffi.butterfin_core.DownloadDeleteScope
import uniffi.butterfin_core.DownloadFailureReason
import uniffi.butterfin_core.DownloadItem
import uniffi.butterfin_core.DownloadStatus
import uniffi.butterfin_core.DownloadStepOutcome
import uniffi.butterfin_core.OfflineSyncOutcome
import kotlin.math.roundToLong

private const val TAG = "DownloadWorker"
private const val PROGRESS_POLL_INTERVAL_MS = 500L
private const val GRACEFUL_INTERRUPT_WAIT_MS = 2_500L
private const val ACTION_RECEIVER_TIMEOUT_MS = 8_000L
private const val SPEED_EWMA_ALPHA = 0.35
private const val SPEED_STALL_RESET_MS = 12_000L
private const val MIN_RATE_FOR_ETA_BPS = 1024.0

internal class DownloadSpeedEstimator {
    private var trackedDownloadId: String? = null
    private var lastBytes: Long = 0L
    private var lastSampleAtMs: Long = Long.MIN_VALUE
    private var smoothedBytesPerSec: Double = 0.0

    fun sample(
        item: DownloadItem,
        nowMs: Long,
    ): DownloadTransferMetrics? {
        if (item.status != DownloadStatus.DOWNLOADING) {
            if (trackedDownloadId == item.downloadId) reset()
            return null
        }
        val bytes = item.bytesDownloaded.toSafeLong()
        if (trackedDownloadId != item.downloadId || bytes < lastBytes) {
            trackedDownloadId = item.downloadId
            lastBytes = bytes
            lastSampleAtMs = nowMs
            smoothedBytesPerSec = 0.0
            return null
        }
        val deltaBytes = bytes - lastBytes
        val elapsedMs = nowMs - lastSampleAtMs
        if (deltaBytes > 0L && elapsedMs > 0L) {
            val instantRate = (deltaBytes.toDouble() * 1000.0) / elapsedMs.toDouble()
            smoothedBytesPerSec =
                if (smoothedBytesPerSec <= 0.0) {
                    instantRate
                } else {
                    SPEED_EWMA_ALPHA * instantRate + (1.0 - SPEED_EWMA_ALPHA) * smoothedBytesPerSec
                }
            lastBytes = bytes
            lastSampleAtMs = nowMs
        } else if (lastSampleAtMs != Long.MIN_VALUE && nowMs - lastSampleAtMs >= SPEED_STALL_RESET_MS) {
            smoothedBytesPerSec = 0.0
            return null
        }
        val rate = smoothedBytesPerSec.roundToLong()
        if (rate <= 0L) return null
        return DownloadTransferMetrics(rate, estimateRemainingSeconds(item, bytes, smoothedBytesPerSec))
    }

    fun reset() {
        trackedDownloadId = null
        lastBytes = 0L
        lastSampleAtMs = Long.MIN_VALUE
        smoothedBytesPerSec = 0.0
    }

    private fun estimateRemainingSeconds(
        item: DownloadItem,
        downloadedBytes: Long,
        bytesPerSec: Double,
    ): Long? {
        if (bytesPerSec < MIN_RATE_FOR_ETA_BPS) return null
        val estimatedTotal = item.estimatedTotalBytes?.toSafeLong()
        val remainingBytes =
            when {
                estimatedTotal != null && estimatedTotal > downloadedBytes -> {
                    (estimatedTotal - downloadedBytes).toDouble()
                }

                item.progressFraction > 0.01f && item.progressFraction < 1f && downloadedBytes > 0L -> {
                    (downloadedBytes.toDouble() / item.progressFraction.toDouble() - downloadedBytes.toDouble())
                        .coerceAtLeast(0.0)
                }

                else -> return null
            }
        return (remainingBytes / bytesPerSec).roundToLong().coerceAtLeast(1L)
    }
}

internal enum class DownloadLoopDirective {
    Continue,
    Retry,
    Stop,
}

internal fun evaluateDownloadLoopStep(outcome: DownloadStepOutcome): DownloadLoopDirective =
    when (outcome) {
        DownloadStepOutcome.Completed,
        DownloadStepOutcome.Paused,
        DownloadStepOutcome.Cancelled,
        -> DownloadLoopDirective.Continue

        DownloadStepOutcome.RetryableFailure -> DownloadLoopDirective.Retry

        is DownloadStepOutcome.FatalFailure -> {
            when (outcome.reason) {
                DownloadFailureReason.INSUFFICIENT_STORAGE,
                DownloadFailureReason.AUTH,
                -> DownloadLoopDirective.Stop

                DownloadFailureReason.NETWORK,
                DownloadFailureReason.MISSING_FILES,
                DownloadFailureReason.SERVER_ERROR,
                -> DownloadLoopDirective.Continue
            }
        }
    }

internal fun isRetryableDownloadWorkerError(error: Throwable): Boolean =
    when (error) {
        is ButterfinException.Network -> true

        is ButterfinException.Http -> {
            error.status >= 500u.toUShort() ||
                error.status == 408u.toUShort() ||
                error.status == 429u.toUShort()
        }

        is ButterfinException.Storage,
        is ButterfinException.Auth,
        is ButterfinException.PermissionDenied,
        is ButterfinException.InvalidUrl,
        is ButterfinException.InvalidInput,
        is ButterfinException.Decode,
        is ButterfinException.NotSignedIn,
        is ButterfinException.ServerMismatch,
        -> false

        else -> false
    }

internal fun shouldRetryOfflineSync(outcome: OfflineSyncOutcome): Boolean = outcome.hasRetryableFailures

class DownloadWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        val runtime = ButterfinRuntime.from(applicationContext)
        if (runtime.isTv) return Result.success()
        val coordinator = runtime.downloadCoordinator
        val notificationManager = DownloadNotificationManager(applicationContext)
        return coordinator.workerMutex.withLock { runQueueLocked(runtime, coordinator, notificationManager) }
    }

    private suspend fun runQueueLocked(
        runtime: ButterfinRuntime,
        coordinator: DownloadCoordinator,
        notificationManager: DownloadNotificationManager,
    ): Result {
        try {
            val client = runtime.ensureClient(DisplayProfile.MOBILE).second
            withContext(Dispatchers.IO) { client.reconcileDownloads() }
            coordinator.refreshStateSuspending()

            val initialItems = withContext(Dispatchers.IO) { client.listDownloads() }
            val initialActive =
                initialItems.firstOrNull { it.status == DownloadStatus.DOWNLOADING }
                    ?: initialItems.firstOrNull { it.status == DownloadStatus.QUEUED }
                    ?: return Result.success()
            val promotedToForeground = promoteToForegroundSafely(notificationManager, initialActive)

            var shouldRetry = false
            while (true) {
                val nextId = withContext(Dispatchers.IO) { client.nextQueuedDownloadId() } ?: break
                val outcome =
                    runSingleDownload(runtime, coordinator, notificationManager, client, nextId, promotedToForeground)
                coordinator.refreshStateSuspending()
                when (evaluateDownloadLoopStep(outcome)) {
                    DownloadLoopDirective.Continue -> {}

                    DownloadLoopDirective.Retry -> {
                        shouldRetry = true
                        break
                    }

                    DownloadLoopDirective.Stop -> break
                }
            }
            return if (shouldRetry) Result.retry() else Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Log.w(TAG, "DownloadWorker terminated unexpectedly", t)
            return if (isRetryableDownloadWorkerError(t)) Result.retry() else Result.failure()
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                coordinator.refreshStateSuspending()
                notificationManager.cancel()
            }
        }
    }

    private suspend fun runSingleDownload(
        runtime: ButterfinRuntime,
        coordinator: DownloadCoordinator,
        notificationManager: DownloadNotificationManager,
        client: ButterfinClient,
        downloadId: String,
        promotedToForeground: Boolean,
    ): DownloadStepOutcome =
        coroutineScope {
            val targetItem =
                withContext(Dispatchers.IO) { client.listDownloads() }.firstOrNull { it.downloadId == downloadId }
            if (targetItem != null &&
                (targetItem.status == DownloadStatus.DOWNLOADING || targetItem.status == DownloadStatus.QUEUED)
            ) {
                notificationManager.notifyProgressIfPermitted(targetItem, ongoing = promotedToForeground)
            }

            val progressJob =
                launch(Dispatchers.IO) {
                    val speedEstimator = DownloadSpeedEstimator()
                    val throttler = NotificationProgressThrottler()
                    while (isActive) {
                        delay(PROGRESS_POLL_INTERVAL_MS)
                        try {
                            val nowMs = SystemClock.elapsedRealtime()
                            var active: DownloadItem? = null
                            var metrics: DownloadTransferMetrics? = null

                            fun sampleSnapshot(snapshot: List<DownloadItem>): Map<String, DownloadTransferMetrics> {
                                val current =
                                    snapshot.firstOrNull { it.downloadId == downloadId }
                                        ?: snapshot.firstOrNull { it.status == DownloadStatus.DOWNLOADING }
                                active = current
                                val sampled = current?.let { speedEstimator.sample(it, nowMs) }
                                metrics = sampled
                                return if (current != null && sampled != null) {
                                    mapOf(current.downloadId to sampled)
                                } else {
                                    emptyMap()
                                }
                            }
                            val published = coordinator.pollAndPublishProgress(client, ::sampleSnapshot)
                            if (published.isEmpty() && active == null && client.activeSession() != null) {
                                val fallbackSnapshot = client.listDownloads()
                                val current =
                                    fallbackSnapshot.firstOrNull { it.downloadId == downloadId }
                                        ?: fallbackSnapshot.firstOrNull { it.status == DownloadStatus.DOWNLOADING }
                                active = current
                                metrics = current?.let { speedEstimator.sample(it, nowMs) }
                            }
                            ensureActive()
                            val current = active
                            if (current != null && current.status == DownloadStatus.DOWNLOADING) {
                                val key = "${current.downloadId}:${current.status}"
                                if (throttler.shouldEmit(key, downloadProgressPercent(current), nowMs)) {
                                    notificationManager.notifyProgressIfPermitted(
                                        activeItem = current,
                                        metrics = metrics,
                                        ongoing = promotedToForeground,
                                    )
                                }
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (t: Throwable) {
                            Log.w(TAG, "Progress poll failed during active download", t)
                        }
                    }
                }

            val transferJob = SupervisorJob()
            val runDeferred =
                async(Dispatchers.IO + transferJob) {
                    val allowPassthrough = client.settings().audioNormalizationMode == AudioNormalizationMode.OFF
                    val (audioCodecs, videoCodecs) = runtime.detectDeviceCodecs(allowPassthrough = allowPassthrough)
                    client.runDownload(
                        downloadId = downloadId,
                        audioCodecs = audioCodecs,
                        videoCodecs = videoCodecs,
                        availableBytesAtStart = runtime.availableDownloadStorageBytes()?.toULong(),
                        minFreeBytes = null,
                    )
                }

            try {
                runDeferred.await()
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { client.interruptActiveDownload(downloadId) }
                        .onFailure { Log.w(TAG, "Failed to interrupt active download $downloadId", it) }
                    runCatching { withTimeoutOrNull(GRACEFUL_INTERRUPT_WAIT_MS) { runDeferred.await() } }
                        .onFailure { Log.w(TAG, "Interrupted download ended with error", it) }
                }
                throw cancelled
            } finally {
                withContext(NonCancellable) {
                    if (runDeferred.isActive) runDeferred.cancel()
                    transferJob.cancel()
                    progressJob.cancelAndJoin()
                }
            }
        }

    private suspend fun promoteToForegroundSafely(
        notificationManager: DownloadNotificationManager,
        activeItem: DownloadItem?,
    ): Boolean =
        try {
            setForeground(notificationManager.createForegroundInfo(activeItem))
            true
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Foreground promotion unavailable; running as standard worker", e)
            notificationManager.notifyProgressIfPermitted(activeItem, ongoing = false)
            false
        }
}

class OfflineSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        val runtime = ButterfinRuntime.from(applicationContext)
        if (runtime.isTv) return Result.success()
        return try {
            val client = runtime.ensureClient(DisplayProfile.MOBILE).second
            val outcome = withContext(Dispatchers.IO) { client.flushPendingPlaybackReports() }
            if (outcome.syncedCount > 0u) runtime.downloadCoordinator.refreshStateSuspending()
            if (shouldRetryOfflineSync(outcome)) Result.retry() else Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            val retryable = isRetryableDownloadWorkerError(t)
            Log.w(TAG, "OfflineSyncWorker ${if (retryable) "hit retryable" else "aborted on non-retryable"} error", t)
            if (retryable) Result.retry() else Result.success()
        }
    }
}

class DownloadActionReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent?,
    ) {
        val action = intent?.action ?: return
        val downloadId = intent.getStringExtra(EXTRA_DOWNLOAD_ID)?.takeIf { it.isNotBlank() } ?: return
        val runtime = ButterfinRuntime.from(context)
        if (runtime.isTv) return
        val pendingResult = goAsync()
        val coordinator = runtime.downloadCoordinator
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeout(ACTION_RECEIVER_TIMEOUT_MS) {
                    when (action) {
                        ACTION_PAUSE_DOWNLOAD -> coordinator.setPaused(downloadId = downloadId, paused = true)
                        ACTION_CANCEL_DOWNLOAD -> coordinator.delete(DownloadDeleteScope.Item(downloadId = downloadId))
                        else -> return@withTimeout
                    }
                    if (!coordinator.state.value.hasActiveOrQueued) {
                        DownloadNotificationManager(context.applicationContext).cancel()
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Download notification action $action failed for $downloadId", t)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
