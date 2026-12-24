package com.centralis.launcher

import android.app.Application
import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.centralis.launcher.core.memory.MemoryOptimizer
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class CentralisApplication : Application(), ImageLoaderFactory {

    @Inject lateinit var memoryOptimizer: MemoryOptimizer

    override fun onCreate() {
        super.onCreate()
        if (!isMainProcess()) return
        Coil.setImageLoader(newImageLoader())
    }

    private fun isMainProcess(): Boolean = runCatching {
        val name = if (android.os.Build.VERSION.SDK_INT >= 28) getProcessName()
        else java.io.File("/proc/self/cmdline").readText().trim { it <= ' ' }
        name == packageName
    }.getOrDefault(true)

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.10)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("centralis_img_cache"))
                    .maxSizeBytes(32L * 1024L * 1024L)
                    .build()
            }
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowHardware(false)
            .crossfade(150)
            .build()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW && isMainProcess()) {
            runCatching { Coil.imageLoader(this).memoryCache?.clear() }
            memoryOptimizer.trimNow()
        }
    }
}
