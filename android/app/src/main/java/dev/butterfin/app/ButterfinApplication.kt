package dev.butterfin.app

import android.app.ActivityManager
import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.request.allowHardware

private const val LOW_RAM_MEMORY_CACHE_PERCENT = 0.14
private const val STANDARD_MEMORY_CACHE_PERCENT = 0.22
private const val DISK_CACHE_MAX_BYTES = 128L * 1024L * 1024L

class ButterfinApplication :
    Application(),
    SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val activityManager = getSystemService(ActivityManager::class.java)
        val isLowRam = activityManager?.isLowRamDevice == true
        val memPercent =
            if (isLowRam) {
                LOW_RAM_MEMORY_CACHE_PERCENT
            } else {
                STANDARD_MEMORY_CACHE_PERCENT
            }
        return ImageLoader
            .Builder(context)
            .allowHardware(true)
            .memoryCache {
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
