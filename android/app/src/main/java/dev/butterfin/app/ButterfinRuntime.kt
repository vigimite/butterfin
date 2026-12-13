package dev.butterfin.app

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.StatFs
import android.util.Log
import dev.butterfin.app.downloads.DownloadCoordinator
import dev.butterfin.app.state.detectHdrCapabilities
import dev.butterfin.app.state.detectSupportedAudioCodecs
import dev.butterfin.app.state.detectSupportedVideoCodecs
import dev.butterfin.app.state.loadPlatformTrustedRootCertsDer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import uniffi.butterfin_core.AudioCodecPreference
import uniffi.butterfin_core.ButterfinClient
import uniffi.butterfin_core.DisplayProfile
import uniffi.butterfin_core.HdrCapabilities
import uniffi.butterfin_core.VideoCodecPreference
import java.io.File
import java.util.WeakHashMap

private const val TAG = "ButterfinRuntime"
private const val DOWNLOADS_DIR_NAME = "downloads"

class ButterfinRuntime(
    val application: Application,
) {
    private val clientMutex = Mutex()

    @Volatile
    private var clientState: Pair<HdrCapabilities, ButterfinClient>? = null

    val isTv: Boolean
        get() = isTelevisionUiMode(application.resources.configuration.uiMode)

    val downloadsDirPath: String?
        get() = if (isTv) null else resolveMobileDownloadsDirPath()

    val downloadCoordinator: DownloadCoordinator by lazy {
        DownloadCoordinator(runtime = this)
    }

    private fun resolveMobileDownloadsDirPath(): String =
        (application.getExternalFilesDir(DOWNLOADS_DIR_NAME) ?: File(application.filesDir, DOWNLOADS_DIR_NAME))
            .absolutePath

    suspend fun ensureClient(
        profile: DisplayProfile = if (isTv) DisplayProfile.TV else DisplayProfile.MOBILE,
    ): Pair<HdrCapabilities, ButterfinClient> {
        clientState?.let { return it }
        return clientMutex.withLock {
            clientState?.let { return@withLock it }
            val created =
                withContext(Dispatchers.IO) {
                    val hdr = detectHdrCapabilities(application)
                    val downloadsDir = if (profile == DisplayProfile.TV) null else resolveMobileDownloadsDirPath()
                    val client =
                        ButterfinClient(
                            dataDir = application.filesDir.absolutePath,
                            downloadsDir = downloadsDir,
                            deviceName = Build.MODEL ?: "Android",
                            profile = profile,
                            hdr = hdr,
                            extraRootCertsDer = loadPlatformTrustedRootCertsDer(),
                        )
                    hdr to client
                }
            clientState = created
            created
        }
    }

    fun currentClientOrNull(): ButterfinClient? = clientState?.second

    fun detectDeviceCodecs(allowPassthrough: Boolean = false): Pair<AudioCodecPreference, VideoCodecPreference> =
        detectSupportedAudioCodecs(
            app = application,
            allowPassthrough = allowPassthrough,
        ) to detectSupportedVideoCodecs()

    suspend fun availableDownloadStorageBytes(): Long? =
        withContext(Dispatchers.IO) {
            val dirPath = downloadsDirPath ?: return@withContext null
            val target = File(dirPath)
            val parent = target.parentFile
            val existingPath =
                when {
                    target.exists() -> target.absolutePath
                    parent != null && parent.exists() -> parent.absolutePath
                    else -> application.filesDir.absolutePath
                }
            try {
                StatFs(existingPath).availableBytes
            } catch (e: RuntimeException) {
                Log.w(TAG, "Unable to query available download storage for $existingPath", e)
                null
            }
        }

    companion object {
        private val fallbackLock = Any()
        private val fallbackRuntimes = WeakHashMap<Application, ButterfinRuntime>()

        fun from(context: Context): ButterfinRuntime {
            val app =
                context.applicationContext as? Application
                    ?: (context as? Application)
                    ?: error("Context has no Application")
            if (app is ButterfinApplication) {
                return app.runtime
            }
            synchronized(fallbackLock) {
                return fallbackRuntimes.getOrPut(app) { ButterfinRuntime(app) }
            }
        }
    }
}
