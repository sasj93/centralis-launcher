package com.centralis.launcher.core.media

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log
import com.centralis.launcher.core.radio.CarRadioEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Turn the key and it keeps playing": remembers whether the FM/AM tuner was playing and turns it
 * back on when the head unit wakes (ignition on) or boots. The Topway unit sleeps on ignition off
 * (com.unisound ACC_OFF / screen off); state changes caused by that shutdown are ignored so they
 * don't overwrite what the driver was listening to.
 */
@Singleton
class MediaResumeManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val radioEngine: CarRadioEngine
) {
    enum class Source { NONE, RADIO }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val prefs = context.getSharedPreferences("media_resume", Context.MODE_PRIVATE)
    @Volatile private var sleeping = false
    /** False until the boot-time restore ran: the empty player state of a fresh process must not
     *  overwrite "was playing" before we had the chance to resume it. */
    @Volatile private var ready = false
    private var started = false

    val lastSource: Source get() = runCatching { Source.valueOf(prefs.getString("source", "NONE")!!) }.getOrDefault(Source.NONE)
    val wasPlaying: Boolean get() = prefs.getBoolean("playing", false)

    /** Called once by the cockpit. */
    fun start() {
        if (started) return
        started = true
        val filter = IntentFilter().apply {
            addAction(ACC_OFF); addAction(ACC_ON)
            addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SHUTDOWN)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.action) {
                    ACC_OFF, Intent.ACTION_SCREEN_OFF, Intent.ACTION_SHUTDOWN -> onSleep(i.action.orEmpty())
                    ACC_ON, Intent.ACTION_SCREEN_ON -> onWake(i.action.orEmpty())
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        else context.registerReceiver(receiver, filter)
        // Cold boot: bring back what was playing when the car was switched off.
        scope.launch {
            delay(3_000)
            Log.i(TAG, "boot: source=$lastSource playing=$wasPlaying")
            runCatching { resume("boot") }
            delay(4_000)  // let the restored player report "playing" before tracking again
            ready = true
        }
    }

    /** Fed with every "now playing" change from the cockpit. */
    fun onNowPlaying(np: NowPlaying) {
        if (sleeping || !ready) return
        val (source, playing) = when (np.kind) {
            NowPlayingKind.RADIO -> Source.RADIO to np.isPlaying
            NowPlayingKind.NONE -> lastSource to false
            // Phone Bluetooth audio or another app took over: don't fight it on the next start.
            else -> if (np.isPlaying) Source.NONE to false else lastSource to wasPlaying
        }
        if (source != lastSource || playing != wasPlaying) {
            prefs.edit().putString("source", source.name).putBoolean("playing", playing).apply()
        }
    }

    private fun onSleep(why: String) {
        if (sleeping) return
        sleeping = true
        Log.i(TAG, "sleep ($why): source=$lastSource playing=$wasPlaying")
    }

    private fun onWake(why: String) {
        if (!sleeping) return
        Log.i(TAG, "wake ($why): source=$lastSource playing=$wasPlaying")
        scope.launch {
            delay(2_500)  // let the MCU route audio again
            ready = false
            sleeping = false
            runCatching { resume("wake") }
            delay(4_000)
            ready = true
        }
    }

    private suspend fun resume(reason: String) {
        if (!wasPlaying) return
        when (lastSource) {
            Source.RADIO -> {
                Log.i(TAG, "retomando radio ($reason)")
                radioEngine.resumeLastStation()
            }
            Source.NONE -> Unit
        }
    }

    companion object {
        private const val TAG = "MediaResume"
        const val ACC_OFF = "com.unisound.intent.action.ACC_OFF"
        const val ACC_ON = "com.unisound.intent.action.ACC_ON"
    }
}
