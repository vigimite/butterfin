package dev.butterfin.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.butterfin.app.state.asCoreErrorOrRethrow
import dev.butterfin.app.state.detectHdrCapabilities
import dev.butterfin.app.state.detectSupportedAudioCodecs
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.butterfin_core.AudioCodecPreference
import uniffi.butterfin_core.ButterfinException
import uniffi.butterfin_core.HdrCapabilities
import uniffi.butterfin_core.InternalException
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CrashAndBoundaryGuardTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun crashLogHandlerPersistsTruncatedReportDelegatesAndClears() {
        val logFile = File(tempFolder.root, "nested/last_crash.txt")
        var delegatedThread: Thread? = null
        var delegatedThrowable: Throwable? = null
        val previous =
            Thread.UncaughtExceptionHandler { thread, throwable ->
                delegatedThread = thread
                delegatedThrowable = throwable
            }
        val handler =
            CrashLogHandler(
                file = logFile,
                versionName = "0.1.0",
                deviceSummary = "Test TV (Android 14, API 34)",
                previous = previous,
                nowProvider = { "2026-12-06T19:45:00Z" },
            )
        val boom = IllegalStateException("boom on playback")
        handler.uncaughtException(Thread.currentThread(), boom)

        assertSame(Thread.currentThread(), delegatedThread)
        assertSame(boom, delegatedThrowable)

        val persisted = readCrashReport(logFile)
        assertTrue(persisted != null)
        assertTrue(persisted!!.contains("Time: 2026-12-06T19:45:00Z"))
        assertTrue(persisted.contains("Version: 0.1.0"))
        assertTrue(persisted.contains("IllegalStateException: boom on playback"))

        val truncated =
            formatCrashReport(
                timestamp = "2026-12-06T19:45:00Z",
                versionName = "0.1.0",
                device = "Test TV",
                threadName = "main",
                throwable = RuntimeException("x".repeat(500)),
                maxChars = 128,
            )
        assertEquals(128, truncated.length)

        clearCrashReport(logFile)
        assertNull(readCrashReport(logFile))
    }

    @Test
    fun crashLogHandlerStillDelegatesWhenWriteFails() {
        val unwritableTarget = tempFolder.newFolder("directory-as-file")
        var delegated = false
        val handler =
            CrashLogHandler(
                file = unwritableTarget,
                versionName = "0.1.0",
                deviceSummary = "Test TV",
                previous = Thread.UncaughtExceptionHandler { _, _ -> delegated = true },
                nowProvider = { "2026-12-06T19:45:00Z" },
            )
        handler.uncaughtException(Thread.currentThread(), RuntimeException("fatal"))
        assertTrue(delegated)
    }

    @Test
    fun coreErrorGuardHandlesBridgeFailuresAndRethrowsCancellationOrBugs() {
        val domainError = ButterfinException.Network("offline")
        assertSame(domainError, domainError.asCoreErrorOrRethrow())

        val panicError = InternalException("Rust panic")
        assertSame(panicError, panicError.asCoreErrorOrRethrow())

        val destroyedError = IllegalStateException("ButterfinClient object has already been destroyed")
        assertSame(destroyedError, destroyedError.asCoreErrorOrRethrow())

        val linkError = UnsatisfiedLinkError("libbutterfin_core.so not found")
        assertSame(linkError, linkError.asCoreErrorOrRethrow())

        var rethrewCancellation = false
        try {
            CancellationException("cancelled").asCoreErrorOrRethrow()
        } catch (_: CancellationException) {
            rethrewCancellation = true
        }
        assertTrue(rethrewCancellation)

        var rethrewBug = false
        try {
            IllegalArgumentException("bug").asCoreErrorOrRethrow()
        } catch (_: IllegalArgumentException) {
            rethrewBug = true
        }
        assertTrue(rethrewBug)
    }

    @Test
    fun deviceCapabilityQueriesFallBackSafelyOnOemRuntimeExceptions() {
        val app = ApplicationProvider.getApplicationContext<Application>()

        val hdr =
            detectHdrCapabilities(app) {
                throw RuntimeException("binder died")
            }
        assertEquals(
            HdrCapabilities(
                hdr10 = false,
                hdr10Plus = false,
                hlg = false,
                dolbyVision = false,
            ),
            hdr,
        )

        val audio =
            detectSupportedAudioCodecs(app) {
                throw IllegalStateException("codec service unavailable")
            }
        assertEquals(AudioCodecPreference.SafeFallback, audio)
    }
}
