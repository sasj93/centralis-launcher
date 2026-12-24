package com.centralis.launcher.core.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.centralis.launcher.core.prefs.CentralisPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.atan2
import kotlin.math.sqrt

data class GForceSample(
    val lateralG: Float,
    val longitudinalG: Float
)

data class DynamicsState(
    val pitchDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val lateralG: Float = 0f,
    val longitudinalG: Float = 0f,
    val peakTotalG: Float = 0f,
    val trail: List<GForceSample> = emptyList(),
    val sensorsAvailable: Boolean = false
)

/**
 * Lazy-lifecycle Vehicle Dynamics Engine (4x4 Inclinometer + 2D G-Force Meter).
 * Registers hardware sensors ONLY while the Dynamics UI tab is open to keep CPU/RAM idle on other screens.
 */
@Singleton
class DynamicsSensorEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: CentralisPreferences
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(
        DynamicsState(sensorsAvailable = accelSensor != null)
    )
    val state: StateFlow<DynamicsState> = _state.asStateFlow()

    @Volatile private var active = false
    @Volatile private var rawPitch = 0f
    @Volatile private var rawRoll = 0f
    @Volatile private var pitchOffset = 0f
    @Volatile private var rollOffset = 0f

    private var gx = 0f
    private var gy = 0f
    private var gz = SensorManager.GRAVITY_EARTH
    private val trailRing = ArrayDeque<GForceSample>(24)

    init {
        scope.launch {
            preferences.settingsFlow.collect { s ->
                pitchOffset = s.pitchZeroOffset
                rollOffset = s.rollZeroOffset
            }
        }
    }

    fun start() {
        if (active || sensorManager == null || accelSensor == null) return
        active = true
        sensorManager.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        if (!active || sensorManager == null) return
        active = false
        sensorManager.unregisterListener(this)
    }

    fun calibrateZero() {
        val p = rawPitch
        val r = rawRoll
        pitchOffset = p
        rollOffset = r
        scope.launch {
            preferences.setInclinometerZero(p, r)
        }
        _state.update { it.copy(pitchDeg = 0f, rollDeg = 0f) }
    }

    fun resetPeakG() {
        trailRing.clear()
        _state.update { it.copy(peakTotalG = 0f, trail = emptyList()) }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_ACCELEROMETER) return
        val ax = event.values[0]
        val ay = event.values[1]
        val az = event.values[2]

        // Low-pass filter separates gravity from dynamic acceleration
        val alpha = 0.85f
        gx = alpha * gx + (1f - alpha) * ax
        gy = alpha * gy + (1f - alpha) * ay
        gz = alpha * gz + (1f - alpha) * az

        val linX = (ax - gx) / SensorManager.GRAVITY_EARTH
        val linY = (ay - gy) / SensorManager.GRAVITY_EARTH

        val normPitch = Math.toDegrees(atan2(gy.toDouble(), sqrt((gx * gx + gz * gz).toDouble()))).toFloat()
        val normRoll = Math.toDegrees(atan2(gx.toDouble(), gz.toDouble())).toFloat()
        rawPitch = normPitch
        rawRoll = normRoll

        val totalG = sqrt(linX * linX + linY * linY)
        val sample = GForceSample(lateralG = linX, longitudinalG = linY)
        if (trailRing.size >= 24) trailRing.removeFirst()
        trailRing.addLast(sample)

        _state.update { cur ->
            cur.copy(
                pitchDeg = (normPitch - pitchOffset).coerceIn(-45f, 45f),
                rollDeg = (normRoll - rollOffset).coerceIn(-45f, 45f),
                lateralG = linX,
                longitudinalG = linY,
                peakTotalG = maxOf(cur.peakTotalG, totalG),
                trail = trailRing.toList()
            )
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
