package com.centralis.launcher.core.telemetry

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PerfPhase { IDLE, ARMED, RUNNING, DONE, ABORTED }

data class PerfState(
    val phase: PerfPhase = PerfPhase.IDLE,
    val elapsedSec: Float = 0f,
    val speedKmh: Float = 0f,
    val t0to60: Float? = null,
    val t0to100: Float? = null,
    val best0to60: Float? = null,
    val best0to100: Float? = null,
    val message: String = "Pare o carro e toque em Armar."
)

/**
 * 0–60 and 0–100 km/h timer on the ECU vehicle speed (PID 0D, ~10 samples/s). Crossings are
 * interpolated between samples, so the resolution is well under the sample period.
 * Armed with the car stopped; the clock starts on the first sample above 0; a lift (speed
 * dropping 8 km/h under the best) or 30 s without reaching 100 aborts the run.
 */
class PerformanceTimer(context: Context) {
    private val prefs = context.getSharedPreferences("performance_timer", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        PerfState(
            best0to60 = prefs.getFloat("best60", -1f).takeIf { it > 0f },
            best0to100 = prefs.getFloat("best100", -1f).takeIf { it > 0f }
        )
    )
    val state: StateFlow<PerfState> = _state.asStateFlow()

    private var startMs = 0L
    private var lastMs = 0L
    private var lastKmh = 0f
    private var peakKmh = 0f

    @Synchronized
    fun arm() {
        val s = _state.value
        _state.value = s.copy(
            phase = PerfPhase.ARMED, elapsedSec = 0f, t0to60 = null, t0to100 = null,
            message = if (s.speedKmh < 1f) "Pronto: acelere quando quiser." else "Pare o carro para começar."
        )
    }

    @Synchronized
    fun cancel() {
        _state.value = _state.value.copy(phase = PerfPhase.IDLE, message = "Pare o carro e toque em Armar.")
    }

    /** Called with every ECU speed sample. */
    @Synchronized
    fun onSpeed(kmh: Float, nowMs: Long) {
        val s = _state.value
        when (s.phase) {
            PerfPhase.ARMED -> {
                if (kmh >= 1f && lastKmh < 1f && lastMs > 0L) {
                    // Started between the last zero sample and this one: assume mid-way.
                    startMs = (lastMs + nowMs) / 2
                    peakKmh = kmh
                    _state.value = s.copy(phase = PerfPhase.RUNNING, speedKmh = kmh, message = "Valendo!")
                } else {
                    _state.value = s.copy(
                        speedKmh = kmh,
                        message = if (kmh < 1f) "Pronto: acelere quando quiser." else "Pare o carro para começar."
                    )
                }
            }
            PerfPhase.RUNNING -> {
                peakKmh = maxOf(peakKmh, kmh)
                var st = s.copy(speedKmh = kmh, elapsedSec = (nowMs - startMs) / 1000f)
                if (st.t0to60 == null && lastKmh < 60f && kmh >= 60f) st = st.copy(t0to60 = crossing(60f, nowMs, kmh))
                if (lastKmh < 100f && kmh >= 100f) {
                    val t100 = crossing(100f, nowMs, kmh)
                    val best60 = listOfNotNull(st.best0to60, st.t0to60).minOrNull()
                    val best100 = listOfNotNull(st.best0to100, t100).minOrNull()
                    prefs.edit().putFloat("best60", best60 ?: -1f).putFloat("best100", best100 ?: -1f).apply()
                    st = st.copy(
                        phase = PerfPhase.DONE, t0to100 = t100, elapsedSec = t100,
                        best0to60 = best60, best0to100 = best100,
                        message = if (best100 == t100) "Novo recorde!" else "Concluído."
                    )
                } else if (kmh < peakKmh - 8f || st.elapsedSec > 30f) {
                    st = st.copy(phase = PerfPhase.ABORTED, message = "Interrompido (tirou o pé ou passou de 30 s).")
                }
                _state.value = st
            }
            else -> _state.value = s.copy(speedKmh = kmh)
        }
        lastMs = nowMs
        lastKmh = kmh
    }

    private fun crossing(target: Float, nowMs: Long, kmh: Float): Float {
        val frac = if (kmh > lastKmh) (target - lastKmh) / (kmh - lastKmh) else 1f
        val atMs = lastMs + (nowMs - lastMs) * frac.coerceIn(0f, 1f)
        return (atMs - startMs) / 1000f
    }
}
