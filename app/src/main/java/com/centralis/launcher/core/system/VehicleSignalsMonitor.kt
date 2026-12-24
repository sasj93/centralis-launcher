package com.centralis.launcher.core.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Message
import android.os.SystemClock
import android.util.Log
import com.centralis.launcher.core.media.MediaResumeManager
import com.centralis.launcher.core.obd.ObdConnectionStatus
import com.centralis.launcher.core.obd.Obd2Manager
import com.centralis.launcher.core.telemetry.TelemetryEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.lang.reflect.Method
import javax.inject.Inject
import javax.inject.Singleton

data class VehicleSignals(
    /** Supply voltage measured by the head unit MCU (works without the OBD scanner). */
    val batteryVolts: Float? = null,
    val handbrakeOn: Boolean? = null
)

/**
 * Car signals wired to the Topway MCU (no CAN box needed) plus what the factory Dofun apps did:
 *  - MCU event 1292 (0x050C): supply voltage, bytes [hi, lo] in 10 mV (05 70 = 13.92 V)
 *  - MCU event 517 (0x0205): handbrake wire, arg1 = 1 engaged
 *  - ignition off (com.unisound ACC_OFF, sent by com.tw.service): remember where the car was parked
 * Alerts: handbrake engaged while moving; weak battery / alternator not charging.
 */
@Singleton
class VehicleSignalsMonitor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val telemetry: TelemetryEngine,
    private val obd: Obd2Manager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(VehicleSignals())
    val state: StateFlow<VehicleSignals> = _state.asStateFlow()

    private var started = false
    private val prefs = context.getSharedPreferences("vehicle_signals", Context.MODE_PRIVATE)
    private var tw: Any? = null
    private var writeTwo: Method? = null
    private val dismissed = HashSet<String>()

    fun start() {
        if (started) return
        started = true
        scope.launch { connectMcu() }
        registerIgnition()
        scope.launch { while (scope.isActive) { query(); delay(30_000L) } }   // keeps the MCU voltage fresh; no warnings are raised
    }

    // ------------------------------------------------------------------ MCU

    private fun connectMcu() {
        runCatching {
            val clazz = Class.forName("android.tw.john.TWUtil")
            val inst = runCatching { clazz.getConstructor(Int::class.javaPrimitiveType).newInstance(1) }
                .getOrElse { clazz.getConstructor().newInstance() }
            val rc = clazz.getMethod("open", ShortArray::class.java)
                .invoke(inst, shortArrayOf(EV_VOLTAGE.toShort(), EV_HANDBRAKE.toShort())) as? Int ?: -1
            if (rc != 0) {
                Log.w(TAG, "TWUtil.open sinais retornou $rc")
                return
            }
            val ht = HandlerThread("CentralisMcuSignals").apply { start() }
            val h = Handler(ht.looper) { msg -> onMcu(msg); true }
            clazz.getMethod("addHandler", String::class.java, Handler::class.java).invoke(inst, "CentralisSignals", h)
            clazz.getMethod("start").invoke(inst)
            writeTwo = clazz.getMethod("write", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            tw = inst
            query()
            Log.i(TAG, "MCU sinais conectado (tensao + freio de mao)")
        }.onFailure { Log.d(TAG, "MCU indisponivel: ${it.javaClass.simpleName}") }
    }

    /** write(what, 255) asks the MCU to re-send the current value. */
    private fun query() {
        val inst = tw ?: return
        runCatching { writeTwo?.invoke(inst, EV_VOLTAGE, 255) }
        runCatching { writeTwo?.invoke(inst, EV_HANDBRAKE, 255) }
    }

    private fun onMcu(msg: Message) {
        when (msg.what) {
            EV_VOLTAGE -> {
                val b = msg.obj as? ByteArray ?: return
                if (b.size < 2) return
                val raw = ((b[0].toInt() and 0xFF) shl 8) or (b[1].toInt() and 0xFF)
                if (raw in 500..1800) {
                    val v = raw / 100f
                    val prev = _state.value.batteryVolts
                    if (prev == null || kotlin.math.abs(prev - v) >= 0.3f) Log.i(TAG, "tensao MCU: $v V")
                    _state.update { it.copy(batteryVolts = v) }
                }
            }
            EV_HANDBRAKE -> {
                val on = msg.arg1 == 1
                // Many installs ground the head unit's brake wire (to allow video while moving):
                // the signal then reads "engaged" forever. Only trust it once it has toggled.
                val seen = prefs.getInt("hb_seen", 0) or (if (on) 1 else 2)
                if (seen != prefs.getInt("hb_seen", 0)) prefs.edit().putInt("hb_seen", seen).apply()
                if (_state.value.handbrakeOn != on) Log.i(TAG, "freio de mao: ${if (on) "puxado" else "solto"}")
                _state.update { it.copy(handbrakeOn = on) }
            }
        }
    }

    // ------------------------------------------------------------------ parking spot

    private fun registerIgnition() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action == MediaResumeManager.ACC_OFF) saveParkingSpot()
                if (i.action == MediaResumeManager.ACC_ON) dismissed.clear()
            }
        }
        val f = IntentFilter().apply {
            addAction(MediaResumeManager.ACC_OFF); addAction(MediaResumeManager.ACC_ON)
        }
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, f, Context.RECEIVER_EXPORTED)
        else context.registerReceiver(receiver, f)
    }

    private fun saveParkingSpot() {
        val t = telemetry.state.value
        if (!t.hasGpsFix || t.accuracyMeters > 60f) return
        Log.i(TAG, "vaga salva: ${t.latitude}, ${t.longitude} (±${t.accuracyMeters.toInt()} m)")
    }

    companion object {
        private const val TAG = "CentralisSignals"
        const val EV_VOLTAGE = 1292
        const val EV_HANDBRAKE = 517
        const val PARKED_ID = "parked"
    }
}
