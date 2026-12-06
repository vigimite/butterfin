package dev.butterfin.app

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Instant

private const val TAG = "CrashLog"
private const val CRASH_LOG_FILENAME = "last_crash.txt"
private const val MAX_CRASH_LOG_CHARS = 16_384

internal class CrashLogHandler(
    private val file: File,
    private val versionName: String,
    private val deviceSummary: String,
    private val previous: Thread.UncaughtExceptionHandler?,
    private val nowProvider: () -> String = { Instant.now().toString() },
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(
        thread: Thread,
        throwable: Throwable,
    ) {
        try {
            val report =
                formatCrashReport(
                    timestamp = nowProvider(),
                    versionName = versionName,
                    device = deviceSummary,
                    threadName = thread.name,
                    throwable = throwable,
                )
            writeCrashReport(file, report)
        } catch (_: Throwable) {
        } finally {
            previous?.uncaughtException(thread, throwable)
        }
    }
}

object CrashLog {
    fun install(context: Context) {
        val current = Thread.getDefaultUncaughtExceptionHandler()
        if (current is CrashLogHandler) return
        val appContext = context.applicationContext
        val handler =
            CrashLogHandler(
                file = crashLogFile(appContext),
                versionName = resolveVersionName(appContext),
                deviceSummary = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})",
                previous = current,
            )
        Thread.setDefaultUncaughtExceptionHandler(handler)
    }

    fun read(context: Context): String? = readCrashReport(crashLogFile(context.applicationContext))

    fun clear(context: Context) {
        clearCrashReport(crashLogFile(context.applicationContext))
    }

    internal fun crashLogFile(context: Context): File = File(context.filesDir, CRASH_LOG_FILENAME)
}

internal fun formatCrashReport(
    timestamp: String,
    versionName: String,
    device: String,
    threadName: String,
    throwable: Throwable,
    maxChars: Int = MAX_CRASH_LOG_CHARS,
): String {
    val header =
        buildString {
            appendLine("Time: $timestamp")
            appendLine("Version: $versionName")
            appendLine("Device: $device")
            appendLine("Thread: $threadName")
            appendLine()
        }
    val full = header + throwable.stackTraceToString().trimEnd()
    return if (full.length <= maxChars) {
        full
    } else {
        full.take(maxChars.coerceAtLeast(1))
    }
}

internal fun writeCrashReport(
    file: File,
    report: String,
) {
    file.parentFile?.mkdirs()
    FileOutputStream(file).use { stream ->
        stream.write(report.toByteArray(Charsets.UTF_8))
        stream.flush()
        try {
            stream.fd.sync()
        } catch (_: IOException) {
        }
    }
}

internal fun readCrashReport(file: File): String? {
    if (!file.isFile) return null
    return try {
        file
            .readText(Charsets.UTF_8)
            .take(MAX_CRASH_LOG_CHARS)
            .trim()
            .takeIf { it.isNotEmpty() }
    } catch (e: IOException) {
        Log.w(TAG, "Failed to read crash log", e)
        null
    }
}

internal fun clearCrashReport(file: File) {
    try {
        if (file.exists() && !file.delete()) {
            Log.w(TAG, "Failed to delete crash log at ${file.absolutePath}")
        }
    } catch (e: SecurityException) {
        Log.w(TAG, "Failed to delete crash log", e)
    }
}

private fun resolveVersionName(context: Context): String =
    try {
        val info =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
        info.versionName?.takeIf { it.isNotBlank() } ?: "unknown"
    } catch (_: Exception) {
        "unknown"
    }
