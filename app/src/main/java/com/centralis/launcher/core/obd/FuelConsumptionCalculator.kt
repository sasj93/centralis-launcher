package com.centralis.launcher.core.obd

import com.centralis.launcher.core.prefs.FuelType
import kotlin.math.roundToInt

data class FuelMetrics(
    val instantLitersPerHour: Float = 0f,
    val instantKmPerLiter: Float = 0f,
    val instantLitersPer100Km: Float = 0f,
    val tripLitersUsed: Double = 0.0,
    val tripDistanceKm: Double = 0.0,
    val tripAvgKmPerLiter: Float = 0f,
    val tripEstimatedCostBrl: Double = 0.0,
    /** Long average kept across drives until the driver zeroes it (0 = not enough road yet). */
    val avgKmPerLiter: Float = 0f,
    val avgDistanceKm: Double = 0.0,
    val avgLitersUsed: Double = 0.0,
    val avgSinceMs: Long = 0L,
    val estimatedRangeKm: Int? = null,
    val ecoScore: Int = 85,
    val calculationMethod: String = "Aguardando dados"
)

/**
 * Real-time OBD-II Fuel Consumption Calculator supporting:
 * 1) Direct ECU Fuel Rate (PID 015E)
 * 2) Mass Air Flow (PID 0110) with STFT/LTFT adjustment
 * 3) Speed-Density (MAP 010B + RPM 010C + IAT 010F + Engine Displacement) for Brazilian flex cars without MAF
 */
object FuelConsumptionCalculator {

    private const val GAS_CONSTANT_R = 8.31447f
    private const val AIR_MOLAR_MASS = 28.97f
    private const val VOLUMETRIC_EFFICIENCY = 0.85f

    fun computeInstantFuelRateLph(
        ecuFuelRateLph: Float?,
        mafGramsPerSec: Float?,
        mapKpa: Int?,
        rpm: Int,
        intakeAirTempC: Int?,
        engineDisplacementL: Float,
        fuelType: FuelType,
        stftPercent: Float = 0f,
        ltftPercent: Float = 0f,
        ethanolPercent: Float? = null,
        isDecelFuelCut: Boolean = false,
        throttlePercent: Int = 15,
        /** Measured (0134) or commanded (0144) lambda; fuel = air / (stoich AFR x lambda). */
        lambda: Float? = null,
        /** Ethanol fraction of the tank from the fill-up log; overrides [fuelType] when known. */
        tankEthanolFraction: Double? = null
    ): Pair<Float, String> {
        if (isDecelFuelCut && rpm > 1050 && throttlePercent <= 4) {
            return 0f to "Corte DFCO (0.0 L/h)"
        }

        if (ecuFuelRateLph != null && ecuFuelRateLph >= 0f) {
            return ecuFuelRateLph to "ECU Direto (PID 015E)"
        }

        val (effAfr, effDensity) = when {
            ethanolPercent != null -> resolveAfrAndDensity(fuelType, ethanolPercent)
            tankEthanolFraction != null -> brazilianBlend(tankEthanolFraction)
            else -> resolveAfrAndDensity(fuelType, null)
        }
        // The MAF measures the real air. In closed loop the mixture is held at lambda 1, so fuel =
        // air / stoich. Fuel trims only correct the ECU's own injector model and must NOT be applied
        // again (that double-counted them). Power enrichment / catalyst protection runs rich
        // (lambda < 1): the commanded/measured lambda covers that.
        val trimMultiplier = lambda?.takeIf { it in 0.6f..1.3f }?.let { 1f / it } ?: 1f

        if (mafGramsPerSec != null && mafGramsPerSec > 0.1f) {
            val lph = mafToLitersPerHour(mafGramsPerSec, effAfr, effDensity) * trimMultiplier
            val ethLabel = ethanolPercent?.let { " • E${it.roundToInt()}" } ?: ""
            return lph to "Sensor MAF (0110)$ethLabel"
        }

        if (mapKpa != null && mapKpa > 5 && rpm > 200) {
            val iatKelvin = ((intakeAirTempC ?: 30) + 273.15f).coerceIn(230f, 390f)
            val imap = (rpm * mapKpa.toFloat()) / iatKelvin
            val estimatedMaf = (imap / 120f) * VOLUMETRIC_EFFICIENCY * engineDisplacementL * (AIR_MOLAR_MASS / GAS_CONSTANT_R)
            val lph = mafToLitersPerHour(estimatedMaf.coerceAtLeast(0f), effAfr, effDensity) * trimMultiplier
            val ethLabel = ethanolPercent?.let { " • E${it.roundToInt()}" } ?: ""
            return lph to "Speed-Density (MAP)$ethLabel"
        }

        return 0f to "Aguardando MAF/MAP"
    }

    /**
     * Stoichiometric AFR and density of a Brazilian flex tank holding [ethanolVolFraction] of
     * etanol hidratado and the rest gasolina C (E30). Mass-weighted AFR, volume-weighted density.
     */
    fun brazilianBlend(ethanolVolFraction: Double): Pair<Float, Float> {
        val v = ethanolVolFraction.coerceIn(0.0, 1.0)
        val mEth = v * FuelType.ETHANOL.densityGramsPerLiter
        val mGas = (1 - v) * FuelType.GASOLINE.densityGramsPerLiter
        val afr = (mGas * FuelType.GASOLINE.stoichAfr + mEth * FuelType.ETHANOL.stoichAfr) / (mGas + mEth)
        return afr.toFloat() to (mGas + mEth).toFloat()
    }

    fun resolveAfrAndDensity(fuelType: FuelType, ethanolPercent: Float?): Pair<Float, Float> {
        if (ethanolPercent != null && fuelType != FuelType.DIESEL) {
            val frac = (ethanolPercent / 100f).coerceIn(0f, 1f)
            // Interpolate from pure Gasoline (14.7 / 745) to Hydrous Ethanol (9.0 / 789)
            val afr = 14.7f + (9.0f - 14.7f) * frac
            val density = 745f + (789f - 745f) * frac
            return afr to density
        }
        return fuelType.stoichAfr to fuelType.densityGramsPerLiter
    }

    fun mafToLitersPerHour(
        mafGramsPerSec: Float,
        fuelType: FuelType
    ): Float = mafToLitersPerHour(mafGramsPerSec, fuelType.stoichAfr, fuelType.densityGramsPerLiter)

    fun mafToLitersPerHour(
        mafGramsPerSec: Float,
        stoichAfr: Float,
        densityGramsPerLiter: Float
    ): Float {
        return (mafGramsPerSec * 3600f) / (stoichAfr * densityGramsPerLiter)
    }

    fun computeEcoScore(
        rpm: Int,
        throttlePercent: Int,
        engineLoadPercent: Int,
        speedKmh: Int,
        coolantTempC: Int
    ): Int {
        var score = 95
        if (throttlePercent > 65) score -= 22
        else if (throttlePercent > 40) score -= 10
        if (rpm > 3800) score -= 24
        else if (rpm > 2800) score -= 10
        if (engineLoadPercent > 80) score -= 12
        if (coolantTempC in 1..60 && rpm > 2600) score -= 15
        if (speedKmh in 50..95 && rpm in 1400..2400 && throttlePercent < 32) score += 5
        return score.coerceIn(10, 100)
    }

    fun computeRangeKm(
        fuelLevelPercent: Float?,
        tankCapacityLiters: Float,
        avgKmPerLiter: Float,
        instantKmPerLiter: Float
    ): Int? {
        val level = fuelLevelPercent ?: return null
        val refKmL = when {
            avgKmPerLiter in 2f..35f -> avgKmPerLiter
            instantKmPerLiter in 2f..35f -> instantKmPerLiter
            else -> 10.5f
        }
        val remainingLiters = (level.coerceIn(0f, 100f) / 100f) * tankCapacityLiters
        return (remainingLiters * refKmL).roundToInt().coerceAtLeast(0)
    }
}
