package com.centralis.launcher.core.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Where the current headlight reading came from. */
enum class HeadlightSource { TOPWAY_ILL_WIRE, DOFUN_BROADCAST, UNAVAILABLE }

data class HeadlightState(
    /** null = no hardware signal available (non-Topway device / emulator). */
    val headlightsOn: Boolean? = null,
    val source: HeadlightSource = HeadlightSource.UNAVAILABLE
)

/**
 * Detects the car's headlight / illumination (ILL) wire on Topway T100 head units.
 *
 * Primary: `/sys/class/twctrl/panel_lights` (0 = off, 1 = on) — world-readable sysfs node driven by
 * the MCU (`twutil2: __Video_IlluminDet`). Polled once per second; a 1-byte read is negligible.
 * Fallback: the DoFun launcher broadcast `cn.cardoor.variety.intent.action.DAY_NIGHT_CHANGED`
 * (extra `isNight`), which the factory TWService uses to flip the system night mode.
 */
@Singleton
class HeadlightMonitor @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        const val PANEL_LIGHTS_PATH = "/sys/class/twctrl/panel_lights"
        const val DOFUN_DAY_NIGHT_ACTION = "cn.cardoor.variety.intent.action.DAY_NIGHT_CHANGED"
        private const val POLL_MS = 1_000L

        /** Pure parser for the sysfs value; exposed for unit tests. */
        fun parsePanelLights(raw: String?): Boolean? = when (raw?.trim()) {
            "1" -> true
            "0" -> false
            else -> null
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(HeadlightState())
    val state: StateFlow<HeadlightState> = _state.asStateFlow()

    @Volatile private var started = false
    @Volatile private var sysfsWorks = false

    private val dofunReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (sysfsWorks || intent?.hasExtra("isNight") != true) return
            _state.value = HeadlightState(
                headlightsOn = intent.getBooleanExtra("isNight", false),
                source = HeadlightSource.DOFUN_BROADCAST
            )
        }
    }

    fun start() {
        if (started) return
        started = true

        runCatching {
            val filter = IntentFilter(DOFUN_DAY_NIGHT_ACTION)
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(dofunReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(dofunReceiver, filter)
            }
        }

        val node = File(PANEL_LIGHTS_PATH)
        if (!node.exists()) return
        scope.launch {
            while (isActive) {
                val on = runCatching { parsePanelLights(node.readText()) }.getOrNull()
                if (on != null) {
                    sysfsWorks = true
                    val next = HeadlightState(on, HeadlightSource.TOPWAY_ILL_WIRE)
                    if (_state.value != next) _state.value = next
                }
                delay(POLL_MS)
            }
        }
    }
}
