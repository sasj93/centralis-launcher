package com.centralis.launcher.core.obd

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** A fill-up the car noticed by itself: the driver only confirms price and corrects the litres. */
data class RefuelPrompt(
    val levelBefore: Float,
    val levelAfter: Float,
    val estimatedLiters: Double,
    val looksFull: Boolean,
    val detectedAtMs: Long = System.currentTimeMillis()
)

/**
 * Detects fill-ups from the fuel level PID (012F). The tank sender sloshes, so decisions use the
 * median of recent readings taken while stopped. Two cases:
 *  - ignition switched off at the pump: the level remembered at the end of the last session is
 *    compared with the first stable readings of the next one;
 *  - engine/ignition kept on at the pump: while stopped, the level rising >= 8 % over the level
 *    seen when the car stopped.
 */
@Singleton
class RefuelDetector @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("refuel_detector", Context.MODE_PRIVATE)

    private val _prompt = MutableStateFlow<RefuelPrompt?>(null)
    val prompt: StateFlow<RefuelPrompt?> = _prompt.asStateFlow()

    private val window = ArrayDeque<Float>()
    private val sessionWindow = ArrayDeque<Float>()
    private var sessionChecked = false
    private var stoppedLevel: Float? = null
    private var promptedThisStop = false
    private var wasMoving = false
    private var tankLiters = 47f

    fun setTankLiters(l: Float) { if (l in 20f..100f) tankLiters = l }

    /** A new OBD session started (ignition on): compare with the level stored at the last one. */
    @Synchronized
    fun onSessionStart() {
        window.clear()
        sessionWindow.clear()
        sessionChecked = false
        stoppedLevel = null
        wasMoving = false
        promptedThisStop = false
    }

    @Synchronized
    fun onFuelLevel(level: Float, speedKmh: Int) {
        if (level !in 0f..100f) return
        // Ignition was off (e.g. at the pump): compare the first readings of this session with the
        // level remembered at the end of the last one, before anything overwrites that memory.
        if (!sessionChecked) {
            sessionWindow.addLast(level)
            if (sessionWindow.size < 3) return
            sessionChecked = true
            val first = sessionWindow.sorted()[1]
            sessionWindow.clear()
            val before = prefs.getFloat("last_level", -1f)
            if (before >= 0f) check(before, first)
        }
        if (speedKmh > 3) {
            // Moving: keep a short running window only for the "last known level" memory.
            stoppedLevel = null
            promptedThisStop = false
            wasMoving = true
            push(level, max = 9)
            remember()
            return
        }
        // Just stopped: the reference is what the tank read while still driving, so filling up
        // right away cannot leak into the "before" level.
        if (wasMoving && window.size >= 3) {
            stoppedLevel = median()
            window.clear()
        }
        wasMoving = false
        push(level, max = 7)
        if (window.size < 5) return
        val med = median()

        val base = stoppedLevel ?: med.also { stoppedLevel = it }
        if (!promptedThisStop) check(base, med)
        remember()
    }

    private fun check(before: Float, after: Float) {
        val rise = after - before
        if (rise >= MIN_RISE_PERCENT) {
            promptedThisStop = true
            val liters = (rise / 100.0) * tankLiters
            val p = RefuelPrompt(before, after, liters, looksFull = after >= 96f)
            Log.i("CentralisRefuel", "abastecimento detectado: ${before.toInt()}% -> ${after.toInt()}% (~${"%.1f".format(liters)} L)")
            _prompt.value = p
            stoppedLevel = after
        }
    }

    fun dismissPrompt() { _prompt.value = null }

    private fun push(v: Float, max: Int) {
        window.addLast(v)
        while (window.size > max) window.removeFirst()
    }

    private fun median(): Float = window.sorted()[window.size / 2]

    private fun remember() {
        if (window.size >= 3) prefs.edit().putFloat("last_level", median()).apply()
    }

    companion object {
        /** 8 % of 47 L ~ 3.8 L: above the sender's slosh/temperature noise. */
        const val MIN_RISE_PERCENT = 8f
    }
}
