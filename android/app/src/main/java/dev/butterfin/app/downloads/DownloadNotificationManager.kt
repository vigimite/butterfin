package dev.butterfin.app.downloads

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import dev.butterfin.app.MainActivity
import dev.butterfin.app.R
import dev.butterfin.app.state.toSafeLong
import uniffi.butterfin_core.DownloadItem
import java.util.Locale
import kotlin.math.roundToInt

internal const val DOWNLOAD_NOTIFICATION_CHANNEL_ID = "butterfin_downloads"
internal const val DOWNLOAD_NOTIFICATION_ID = 4201
internal const val DOWNLOAD_NOTIFICATION_THROTTLE_MS = 750L
internal const val ACTION_PAUSE_DOWNLOAD = "dev.butterfin.app.action.PAUSE_DOWNLOAD"
internal const val ACTION_CANCEL_DOWNLOAD = "dev.butterfin.app.action.CANCEL_DOWNLOAD"
internal const val EXTRA_DOWNLOAD_ID = "dev.butterfin.app.extra.DOWNLOAD_ID"
internal const val EXTRA_OPEN_DOWNLOADS = "dev.butterfin.app.extra.OPEN_DOWNLOADS"

private const val PROGRESS_MAX = 100
private const val BYTES_PER_KB = 1024.0
private const val BYTES_PER_MB = BYTES_PER_KB * 1024.0
private const val BYTES_PER_GB = BYTES_PER_MB * 1024.0
private const val REQUEST_CODE_OPEN_DOWNLOADS = 4201
private const val REQUEST_CODE_PAUSE_DOWNLOAD = 4202
private const val REQUEST_CODE_CANCEL_DOWNLOAD = 4203
private const val PENDING_INTENT_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

internal class NotificationProgressThrottler(
    private val minIntervalMs: Long = DOWNLOAD_NOTIFICATION_THROTTLE_MS,
) {
    private var lastKey: String? = null
    private var lastProgressPercent: Int = -1
    private var lastEmittedAtMs: Long = Long.MIN_VALUE

    fun shouldEmit(
        key: String,
        progressPercent: Int,
        nowMs: Long,
    ): Boolean {
        val elapsed = if (lastEmittedAtMs == Long.MIN_VALUE) Long.MAX_VALUE else nowMs - lastEmittedAtMs
        val shouldSend =
            lastKey != key ||
                (elapsed >= minIntervalMs && progressPercent != lastProgressPercent) ||
                elapsed >= minIntervalMs * 2L
        if (!shouldSend) return false
        lastKey = key
        lastProgressPercent = progressPercent
        lastEmittedAtMs = nowMs
        return true
    }
}

internal fun formatBytesCompact(bytes: Long): String = formatSizeUnit(bytes, mbDecimals = 0, suffix = "")

internal fun formatTransferRate(bytesPerSecond: Long): String = formatSizeUnit(bytesPerSecond, mbDecimals = 1, suffix = "/s")

private fun formatSizeUnit(
    value: Long,
    mbDecimals: Int,
    suffix: String,
): String {
    val clamped = value.coerceAtLeast(0L)
    val safe = clamped.toDouble()
    val locale = Locale.getDefault()
    return when {
        safe >= BYTES_PER_GB -> String.format(locale, "%.1f GB%s", safe / BYTES_PER_GB, suffix)
        safe >= BYTES_PER_MB -> String.format(locale, "%.${mbDecimals}f MB%s", safe / BYTES_PER_MB, suffix)
        safe >= BYTES_PER_KB -> String.format(locale, "%.0f KB%s", safe / BYTES_PER_KB, suffix)
        else -> "$clamped B$suffix"
    }
}

internal fun formatRemainingDuration(
    context: Context,
    remainingSeconds: Long,
): String {
    val safeSeconds = remainingSeconds.coerceAtLeast(1L)
    val hours = safeSeconds / 3600L
    val minutes = (safeSeconds % 3600L) / 60L
    val seconds = safeSeconds % 60L
    return when {
        hours > 0L -> context.getString(R.string.download_eta_hours_minutes, hours.toInt(), minutes.toInt())
        minutes > 0L -> context.getString(R.string.download_eta_minutes_seconds, minutes.toInt(), seconds.toInt())
        else -> context.getString(R.string.download_eta_seconds, seconds.toInt())
    }
}

internal fun downloadProgressPercent(item: DownloadItem?): Int {
    if (item == null) return 0
    return (item.progressFraction.coerceIn(0f, 1f) * PROGRESS_MAX).roundToInt().coerceIn(0, PROGRESS_MAX)
}

internal fun formatActiveTransferProgress(
    context: Context,
    item: DownloadItem,
    metrics: DownloadTransferMetrics?,
): String {
    val percent = downloadProgressPercent(item)
    val downloaded = formatBytesCompact(item.bytesDownloaded.toSafeLong())
    val total = item.estimatedTotalBytes?.toSafeLong()
    val base =
        if (total != null && total > 0L) {
            context.getString(
                R.string.download_notification_progress_with_total,
                percent,
                downloaded,
                formatBytesCompact(total),
            )
        } else {
            context.getString(R.string.download_notification_progress, percent, downloaded)
        }
    if (metrics == null || metrics.bytesPerSecond <= 0L) return base
    val separator = context.getString(R.string.metadata_separator)
    val rate = formatTransferRate(metrics.bytesPerSecond)
    val eta = metrics.remainingSeconds?.let { formatRemainingDuration(context, it) }
    return if (eta != null) "$base$separator$rate$separator$eta" else "$base$separator$rate"
}

internal class DownloadNotificationManager(
    private val context: Context,
) {
    private val notificationManager: NotificationManager? =
        context.getSystemService(NotificationManager::class.java)

    @Volatile
    private var channelEnsured = false

    fun ensureChannel() {
        if (channelEnsured) return
        val manager = notificationManager ?: return
        if (manager.getNotificationChannel(DOWNLOAD_NOTIFICATION_CHANNEL_ID) == null) {
            val channel =
                NotificationChannel(
                    DOWNLOAD_NOTIFICATION_CHANNEL_ID,
                    context.getString(R.string.download_notification_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            manager.createNotificationChannel(channel)
        }
        channelEnsured = true
    }

    fun createForegroundInfo(
        activeItem: DownloadItem?,
        metrics: DownloadTransferMetrics? = null,
    ): ForegroundInfo {
        ensureChannel()
        val notification = buildNotification(activeItem, metrics, ongoing = true)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(DOWNLOAD_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(DOWNLOAD_NOTIFICATION_ID, notification)
        }
    }

    fun notifyProgressIfPermitted(
        activeItem: DownloadItem?,
        metrics: DownloadTransferMetrics? = null,
        ongoing: Boolean = false,
    ) {
        if (!hasNotificationPermission()) return
        ensureChannel()
        notificationManager?.notify(
            DOWNLOAD_NOTIFICATION_ID,
            buildNotification(activeItem, metrics, ongoing = ongoing),
        )
    }

    fun cancel() {
        notificationManager?.cancel(DOWNLOAD_NOTIFICATION_ID)
    }

    internal fun buildNotification(
        activeItem: DownloadItem?,
        metrics: DownloadTransferMetrics?,
        ongoing: Boolean,
    ): Notification {
        val preparing = context.getString(R.string.download_notification_preparing)
        val title = activeItem?.title ?: preparing
        val percent = downloadProgressPercent(activeItem)
        val indeterminate = activeItem == null || (percent == 0 && activeItem.bytesDownloaded == 0uL)
        val contentText = activeItem?.let { formatActiveTransferProgress(context, it, metrics) } ?: preparing

        val builder =
            NotificationCompat
                .Builder(context, DOWNLOAD_NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_download)
                .setContentTitle(title)
                .setContentText(contentText)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setOngoing(ongoing)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setProgress(PROGRESS_MAX, percent, indeterminate)
                .setContentIntent(buildOpenDownloadsPendingIntent())

        if (activeItem != null) {
            val id = activeItem.downloadId
            builder
                .addAction(
                    0,
                    context.getString(R.string.action_pause),
                    buildActionPendingIntent(ACTION_PAUSE_DOWNLOAD, id, REQUEST_CODE_PAUSE_DOWNLOAD),
                ).addAction(
                    0,
                    context.getString(R.string.action_cancel),
                    buildActionPendingIntent(ACTION_CANCEL_DOWNLOAD, id, REQUEST_CODE_CANCEL_DOWNLOAD),
                )
        }

        return builder.build()
    }

    private fun buildOpenDownloadsPendingIntent(): PendingIntent {
        val intent =
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_DOWNLOADS, true)
            }
        return PendingIntent.getActivity(context, REQUEST_CODE_OPEN_DOWNLOADS, intent, PENDING_INTENT_FLAGS)
    }

    private fun buildActionPendingIntent(
        action: String,
        downloadId: String,
        requestCode: Int,
    ): PendingIntent {
        val intent =
            Intent(context, DownloadActionReceiver::class.java).apply {
                this.action = action
                putExtra(EXTRA_DOWNLOAD_ID, downloadId)
            }
        return PendingIntent.getBroadcast(context, requestCode, intent, PENDING_INTENT_FLAGS)
    }

    private fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
}
