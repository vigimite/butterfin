package dev.butterfin.app

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.res.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.allowHardware
import coil3.request.allowRgb565
import dev.butterfin.app.ui.shared.AppLocaleManager
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

private const val LOW_RAM_MEMORY_CACHE_PERCENT = 0.14
private const val STANDARD_MEMORY_CACHE_PERCENT = 0.22
internal const val CONSTRAINED_MEMORY_CLASS_MB = 192
private const val DISK_CACHE_MAX_BYTES = 128L * 1024L * 1024L
internal const val COIL_MAX_REQUESTS_PER_HOST = 16
private const val COIL_CONNECTION_POOL_KEEP_ALIVE_MINUTES = 5L

internal fun resolveCoilMemoryCachePercent(
    isLowRamDevice: Boolean,
    memoryClassMb: Int,
): Double =
    if (isLowRamDevice || memoryClassMb in 1..CONSTRAINED_MEMORY_CLASS_MB) {
        LOW_RAM_MEMORY_CACHE_PERCENT
    } else {
        STANDARD_MEMORY_CACHE_PERCENT
    }

internal fun createCoilOkHttpClient(): OkHttpClient {
    val dispatcher =
        Dispatcher().apply {
            maxRequestsPerHost = COIL_MAX_REQUESTS_PER_HOST
        }
    return OkHttpClient
        .Builder()
        .dispatcher(dispatcher)
        .connectionPool(
            ConnectionPool(
                COIL_MAX_REQUESTS_PER_HOST,
                COIL_CONNECTION_POOL_KEEP_ALIVE_MINUTES,
                TimeUnit.MINUTES,
            ),
        ).build()
}

class ButterfinApplication :
    Application(),
    SingletonImageLoader.Factory {
    val runtime: ButterfinRuntime by lazy { ButterfinRuntime(this) }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocaleManager.wrapBaseContext(base))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppLocaleManager.onApplicationConfigurationChanged(this)
    }

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val activityManager = getSystemService(ActivityManager::class.java)
        val memPercent =
            resolveCoilMemoryCachePercent(
                isLowRamDevice = activityManager?.isLowRamDevice == true,
                memoryClassMb = activityManager?.memoryClass ?: 0,
            )
        return ImageLoader
            .Builder(context)
            .allowHardware(true)
            .allowRgb565(true)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = ::createCoilOkHttpClient,
                    ),
                )
            }.memoryCache {
                MemoryCache
                    .Builder()
                    .maxSizePercent(context, memPercent)
                    .build()
            }.diskCache {
                DiskCache
                    .Builder()
                    .directory(cacheDir.resolve("coil_images"))
                    .maxSizeBytes(DISK_CACHE_MAX_BYTES)
                    .build()
            }.build()
    }
}
