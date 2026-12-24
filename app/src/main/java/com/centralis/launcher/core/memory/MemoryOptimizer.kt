package com.centralis.launcher.core.memory

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class MemorySnapshot(
    val appPssMb: Float = 0f,
    val jvmUsedMb: Float = 0f,
    val jvmMaxMb: Float = 0f,
    val deviceFreeMb: Long = 0L,
    val deviceTotalMb: Long = 0L,
    val lowRamDevice: Boolean = false
) {
    val deviceUsedPercent: Int
        get() = if (deviceTotalMb > 0L) {
            (((deviceTotalMb - deviceFreeMb).toDouble() / deviceTotalMb.toDouble()) * 100.0)
                .toInt()
                .coerceIn(0, 100)
        } else 0
}

@Singleton
class MemoryOptimizer @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val _snapshot = MutableStateFlow(sample())
    val snapshot: StateFlow<MemorySnapshot> = _snapshot.asStateFlow()

    private val trimListeners = mutableListOf<() -> Unit>()

    fun registerTrimListener(listener: () -> Unit) {
        synchronized(trimListeners) {
            if (!trimListeners.contains(listener)) {
                trimListeners.add(listener)
            }
        }
    }

    fun refresh(): MemorySnapshot {
        val next = sample()
        _snapshot.value = next
        return next
    }

    fun trimNow(): MemorySnapshot {
        synchronized(trimListeners) {
            trimListeners.forEach { runCatching { it.invoke() } }
        }
        System.gc()
        return refresh()
    }

    private fun sample(): MemorySnapshot {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)

        val pssKb = runCatching {
            val dbg = Debug.MemoryInfo()
            Debug.getMemoryInfo(dbg)
            dbg.totalPss
        }.getOrDefault(0)

        val rt = Runtime.getRuntime()
        val jvmUsedBytes = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
        val jvmMaxBytes = rt.maxMemory().coerceAtLeast(1L)

        return MemorySnapshot(
            appPssMb = pssKb / 1024f,
            jvmUsedMb = jvmUsedBytes / (1024f * 1024f),
            jvmMaxMb = jvmMaxBytes / (1024f * 1024f),
            deviceFreeMb = memInfo.availMem / (1024L * 1024L),
            deviceTotalMb = memInfo.totalMem / (1024L * 1024L),
            lowRamDevice = am?.isLowRamDevice == true || (memInfo.totalMem in 1L..(2400L * 1024L * 1024L))
        )
    }
}
