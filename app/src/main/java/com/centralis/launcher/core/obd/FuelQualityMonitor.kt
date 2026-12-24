package com.centralis.launcher.core.obd

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

enum class FuelVerdict(val label: String) {
    NO_BASELINE("Sem referência"),
    ANALYZING("Analisando"),
    NORMAL("Normal"),
    SUSPECT("Suspeito")
}

data class FuelQualityState(
    val verdict: FuelVerdict = FuelVerdict.NO_BASELINE,
    val detail: String = "Registre um abastecimento para começar a comparar tanques.",
    val kmSinceRefuel: Double = 0.0,
    val stftShift: Float? = null,
    val timingShift: Float? = null
)

/**
 * Fuel-quality fingerprint per tank. OBD has no octane/ethanol sensor on the Fit GE6 (no PID 0152),
 * but the ECU reacts to bad fuel in two measurable ways, compared at the SAME rpm/load:
 *  - short-term fuel trim (0106) goes positive when the fuel carries less energy than expected
 *    (water, excess ethanol in "gasolina" -> the ECU adds fuel);
 *  - ignition advance (010E) drops when knock appears (low octane gasoline -> the ECU retards).
 * Only warm, closed-loop, steady cruise samples are used, binned by rpm x load so city/highway mix
 * doesn't bias the comparison. The flex ECU re-learns for a while after a refuel, so the first
 * kilometres are skipped.
 */
@Singleton
class FuelQualityMonitor @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("fuel_quality", Context.MODE_PRIVATE)

    private class Bin(var n: Int = 0, var stft: Double = 0.0, var timing: Double = 0.0) {
        fun add(s: Float, t: Float) {
            n++
            stft += (s - stft) / n
            timing += (t - timing) / n
        }
    }

    private var current = Array(BINS) { Bin() }
    private var baseline: Array<Bin>? = null
    private var odoAtRefuel: Double? = null
    private var sameFuelAsBaseline = true
    private var lastSaveN = 0

    private val _state = MutableStateFlow(FuelQualityState())
    val state: StateFlow<FuelQualityState> = _state.asStateFlow()

    init { load() }

    /** A refuel was registered: the tank that ended becomes the reference for the new one. */
    @Synchronized
    fun onRefuel(odometerKm: Double, fuel: PumpFuel, previousFuel: PumpFuel?) {
        val enough = current.sumOf { it.n } >= MIN_SAMPLES
        if (enough) baseline = current
        current = Array(BINS) { Bin() }
        odoAtRefuel = odometerKm
        sameFuelAsBaseline = previousFuel == null || previousFuel == fuel
        save()
        evaluate(odometerKm)
    }

    /** One OBD polling cycle. */
    @Synchronized
    fun onSample(
        rpm: Int, loadPercent: Int, speedKmh: Int, coolantC: Int,
        stftPercent: Float, timingDeg: Float, closedLoop: Boolean, odometerKm: Double
    ) {
        if (!closedLoop || coolantC < 80 || speedKmh < 25) return
        val r = when (rpm) { in 1500..1999 -> 0; in 2000..2499 -> 1; in 2500..3199 -> 2; else -> return }
        val l = when (loadPercent) { in 20..39 -> 0; in 40..65 -> 1; else -> return }
        if (abs(stftPercent) > 25f) return
        current[r * 2 + l].add(stftPercent, timingDeg)
        val total = current.sumOf { it.n }
        if (total - lastSaveN >= 200) { lastSaveN = total; save() }
        if (total % 50 == 0) evaluate(odometerKm)
    }

    private fun evaluate(odometerKm: Double) {
        val base = baseline
        val km = odoAtRefuel?.let { (odometerKm - it).coerceAtLeast(0.0) } ?: 0.0
        if (base == null) {
            _state.value = FuelQualityState(
                FuelVerdict.NO_BASELINE,
                if (odoAtRefuel == null) "Registre um abastecimento para começar a comparar tanques."
                else "Juntando a referência deste tanque; a comparação começa no próximo abastecimento.",
                km
            )
            return
        }
        // Compare only bins seen in both tanks, weighted by the smaller sample count.
        var w = 0.0; var dS = 0.0; var dT = 0.0
        for (i in 0 until BINS) {
            val a = base[i]; val b = current[i]
            if (a.n < 20 || b.n < 20) continue
            val wi = minOf(a.n, b.n).toDouble()
            w += wi; dS += (b.stft - a.stft) * wi; dT += (b.timing - a.timing) * wi
        }
        if (km < MIN_KM || w < MIN_SAMPLES / 2) {
            _state.value = FuelQualityState(
                FuelVerdict.ANALYZING,
                "Rodando para comparar com o tanque anterior (${km.toInt()}/${MIN_KM.toInt()} km em velocidade de cruzeiro).",
                km
            )
            return
        }
        val stftShift = (dS / w).toFloat()
        val timingShift = (dT / w).toFloat()
        val problems = buildList {
            if (stftShift > 6f && sameFuelAsBaseline)
                add("a injeção está compensando +${"%.1f".format(stftShift)}% de combustível (combustível com menos energia: água ou etanol a mais)")
            if (timingShift < -2.5f)
                add("o ponto de ignição caiu ${"%.1f".format(-timingShift)}° para evitar batida de pino (octanagem baixa)")
        }
        _state.value = if (problems.isEmpty()) {
            FuelQualityState(
                FuelVerdict.NORMAL,
                "Comportamento igual ao tanque anterior" + if (!sameFuelAsBaseline) " (trocou de combustível: só o ponto de ignição foi comparado)." else ".",
                km, stftShift, timingShift
            )
        } else {
            FuelQualityState(
                FuelVerdict.SUSPECT,
                "Comparado ao tanque anterior, " + problems.joinToString(" e ") + ". Evite esse posto.",
                km, stftShift, timingShift
            )
        }
    }

    private fun save() {
        fun ser(a: Array<Bin>) = JSONArray().apply { a.forEach { put(JSONObject().put("n", it.n).put("s", it.stft).put("t", it.timing)) } }
        prefs.edit()
            .putString("current", ser(current).toString())
            .putString("baseline", baseline?.let { ser(it).toString() })
            .putString("odo", odoAtRefuel?.toString())
            .putBoolean("same", sameFuelAsBaseline)
            .apply()
    }

    private fun load() {
        fun de(raw: String?): Array<Bin>? = raw?.let {
            runCatching {
                val arr = JSONArray(it)
                Array(BINS) { i -> arr.optJSONObject(i)?.let { o -> Bin(o.getInt("n"), o.getDouble("s"), o.getDouble("t")) } ?: Bin() }
            }.getOrNull()
        }
        current = de(prefs.getString("current", null)) ?: Array(BINS) { Bin() }
        baseline = de(prefs.getString("baseline", null))
        odoAtRefuel = prefs.getString("odo", null)?.toDoubleOrNull()
        sameFuelAsBaseline = prefs.getBoolean("same", true)
        lastSaveN = current.sumOf { it.n }
    }

    companion object {
        private const val BINS = 6
        private const val MIN_SAMPLES = 300
        private const val MIN_KM = 20.0
    }
}
