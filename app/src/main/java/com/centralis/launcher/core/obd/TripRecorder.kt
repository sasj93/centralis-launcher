package com.centralis.launcher.core.obd

import com.centralis.launcher.core.telemetry.TelemetryEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** One second of the trip. */
data class TripSample(
    val tSec: Int,
    val speedKmh: Float,
    val rpm: Float,
    val coolantC: Float,
    val litersPerHour: Float,
    val volts: Float,
    val stftPercent: Float
)

enum class TripSeries(val label: String, val unit: String, val pick: (TripSample) -> Float) {
    SPEED("Velocidade", "km/h", { it.speedKmh }),
    RPM("Rotação", "rpm", { it.rpm }),
    COOLANT("Temp. motor", "°C", { it.coolantC }),
    FUEL("Consumo", "L/h", { it.litersPerHour }),
    VOLTS("Tensão", "V", { it.volts }),
    STFT("Correção mistura", "%", { it.stftPercent })
}

/**
 * Records the current trip once per second (up to 2 h, in memory) while the scanner is connected,
 * for the "Gráficos" tab: seeing rpm, temperature and consumption over time explains a lot more
 * than a single live value (e.g. temperature rising only in traffic = radiator fan).
 */
@Singleton
class TripRecorder @Inject constructor(
    private val obd: Obd2Manager,
    private val telemetry: TelemetryEngine
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _samples = MutableStateFlow<List<TripSample>>(emptyList())
    val samples: StateFlow<List<TripSample>> = _samples.asStateFlow()
    private var started = false
    private val buffer = ArrayDeque<TripSample>()
    private var t = 0

    fun start() {
        if (started) return
        started = true
        scope.launch {
            var lastPublish = 0
            while (isActive) {
                delay(1_000)
                val o = obd.state.value
                if (o.status != ObdConnectionStatus.CONNECTED && o.status != ObdConnectionStatus.SIMULATING) continue
                t++
                buffer.addLast(
                    TripSample(
                        tSec = t,
                        speedKmh = telemetry.state.value.speedKmh,
                        rpm = o.rpm.toFloat(),
                        coolantC = o.coolantTempC.toFloat(),
                        litersPerHour = o.fuelMetrics.instantLitersPerHour,
                        volts = o.ecuVoltage ?: o.batteryVoltage,
                        stftPercent = o.stftB1Percent
                    )
                )
                while (buffer.size > MAX_SAMPLES) buffer.removeFirst()
                if (t - lastPublish >= 2) {  // the chart doesn't need 1 Hz recompositions
                    lastPublish = t
                    _samples.value = buffer.toList()
                }
            }
        }
    }

    fun clear() {
        buffer.clear(); t = 0
        _samples.value = emptyList()
    }

    companion object { const val MAX_SAMPLES = 7_200 }
}
