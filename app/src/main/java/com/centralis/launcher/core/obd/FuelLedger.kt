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

/** Brazilian pump fuels: what goes into the Fit's flex tank. */
enum class PumpFuel(val label: String) { GASOLINA("Gasolina"), ETANOL("Etanol") }

data class Refuel(
    val atMs: Long,
    val liters: Double,
    val fuel: PumpFuel,
    val fullTank: Boolean,
    val pricePerLiter: Double?,
    val odometerKm: Double,
    /** Litres the OBD model estimated since the previous full tank (null when not comparable). */
    val estimatedLiters: Double?,
    /** Real km/L of the tank that just ended (full-to-full), when known. */
    val realKmPerLiter: Double?
)

data class FuelLedgerState(
    /** Volume fraction of hydrous ethanol (etanol hidratado) currently in the tank, 0..1. */
    val ethanolFraction: Double? = null,
    /** Real litres / OBD-estimated litres, learned from full-to-full fill-ups (1.0 = no correction). */
    val calibrationFactor: Double = 1.0,
    val calibrationSamples: Int = 0,
    val litersSinceFull: Double = 0.0,
    val kmAtLastFull: Double? = null,
    val lastRealKmPerLiter: Double? = null,
    val history: List<Refuel> = emptyList()
)

/**
 * Fill-up log that turns the OBD consumption *estimate* into a measured one:
 *  - tank-to-tank: liters pumped to refill / km driven = the car's real km/L;
 *  - calibration: pumped liters / liters the MAF model integrated over the same tank corrects
 *    every systematic error at once (MAF scaling, ethanol content, density);
 *  - flex blend: mixing what was left in the tank (fuel level PID 012F) with what was pumped
 *    gives the gasoline/ethanol ratio, i.e. the right stoichiometric air/fuel ratio.
 */
@Singleton
class FuelLedger @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("fuel_ledger", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<FuelLedgerState> = _state.asStateFlow()
    private var unsavedLiters = 0.0

    /** Called by the consumption integrator with the *uncorrected* model litres. */
    @Synchronized
    fun addModelLiters(liters: Double) {
        if (liters <= 0.0) return
        _state.value = _state.value.copy(litersSinceFull = _state.value.litersSinceFull + liters)
        unsavedLiters += liters
        if (unsavedLiters >= 0.05) { unsavedLiters = 0.0; save() }
    }

    @Synchronized
    fun registerRefuel(
        liters: Double,
        fuel: PumpFuel,
        fullTank: Boolean,
        pricePerLiter: Double?,
        odometerKm: Double,
        fuelLevelPercentBefore: Float?,
        tankLiters: Float
    ): Refuel {
        val st = _state.value
        // Blend: what was left (from the level sensor) + what was pumped.
        val left = fuelLevelPercentBefore?.let { (it / 100.0) * tankLiters }
            ?: if (fullTank) (tankLiters - liters).coerceAtLeast(0.0) else null
        val pumpedEth = if (fuel == PumpFuel.ETANOL) 1.0 else 0.0
        val prev = st.ethanolFraction
        val newFraction = when {
            prev == null -> pumpedEth                                   // first record: tank ≈ what was pumped
            left == null -> (prev * tankLiters / 2 + liters * pumpedEth) / (tankLiters / 2 + liters)
            else -> (left * prev + liters * pumpedEth) / (left + liters)
        }

        var factor = st.calibrationFactor
        var samples = st.calibrationSamples
        var estimated: Double? = null
        var realKmL: Double? = null
        var kmAtFull = st.kmAtLastFull
        var since = st.litersSinceFull
        if (fullTank) {
            if (st.kmAtLastFull != null && since > 4.0) {
                estimated = since * factor
                val ratio = liters / since
                if (ratio in 0.6..1.6) {
                    factor = if (samples == 0) ratio else (factor * 0.6 + ratio * 0.4)
                    samples++
                }
                val km = odometerKm - st.kmAtLastFull
                if (km > 30.0 && liters > 3.0) realKmL = km / liters
            }
            kmAtFull = odometerKm
            since = 0.0
        }
        val r = Refuel(System.currentTimeMillis(), liters, fuel, fullTank, pricePerLiter, odometerKm, estimated, realKmL)
        _state.value = st.copy(
            ethanolFraction = newFraction.coerceIn(0.0, 1.0),
            calibrationFactor = factor.coerceIn(0.7, 1.4),
            calibrationSamples = samples,
            litersSinceFull = since,
            kmAtLastFull = kmAtFull,
            lastRealKmPerLiter = realKmL ?: st.lastRealKmPerLiter,
            history = (listOf(r) + st.history).take(40)
        )
        save()
        return r
    }

    private fun save() {
        val s = _state.value
        val arr = JSONArray()
        s.history.forEach { r ->
            arr.put(JSONObject().apply {
                put("at", r.atMs); put("l", r.liters); put("f", r.fuel.name); put("full", r.fullTank)
                r.pricePerLiter?.let { put("p", it) }; put("odo", r.odometerKm)
                r.estimatedLiters?.let { put("est", it) }; r.realKmPerLiter?.let { put("kml", it) }
            })
        }
        prefs.edit()
            .putString("eth", s.ethanolFraction?.toString())
            .putString("factor", s.calibrationFactor.toString())
            .putInt("samples", s.calibrationSamples)
            .putString("since", s.litersSinceFull.toString())
            .putString("kmFull", s.kmAtLastFull?.toString())
            .putString("lastKml", s.lastRealKmPerLiter?.toString())
            .putString("history", arr.toString())
            .apply()
    }

    private fun load(): FuelLedgerState {
        val hist = runCatching {
            val arr = JSONArray(prefs.getString("history", "[]"))
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Refuel(
                    o.getLong("at"), o.getDouble("l"), PumpFuel.valueOf(o.getString("f")), o.getBoolean("full"),
                    if (o.has("p")) o.getDouble("p") else null, o.getDouble("odo"),
                    if (o.has("est")) o.getDouble("est") else null, if (o.has("kml")) o.getDouble("kml") else null
                )
            }
        }.getOrDefault(emptyList())
        return FuelLedgerState(
            ethanolFraction = prefs.getString("eth", null)?.toDoubleOrNull(),
            calibrationFactor = prefs.getString("factor", null)?.toDoubleOrNull() ?: 1.0,
            calibrationSamples = prefs.getInt("samples", 0),
            litersSinceFull = prefs.getString("since", null)?.toDoubleOrNull() ?: 0.0,
            kmAtLastFull = prefs.getString("kmFull", null)?.toDoubleOrNull(),
            lastRealKmPerLiter = prefs.getString("lastKml", null)?.toDoubleOrNull(),
            history = hist
        )
    }
}
