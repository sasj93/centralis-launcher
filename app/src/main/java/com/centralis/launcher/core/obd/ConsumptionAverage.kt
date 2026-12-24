package com.centralis.launcher.core.obd

/**
 * The trip computer's long average: fuel and distance added up across drives (idling included, as
 * the car's own computer does) until the driver zeroes it. Kept on disk by [Obd2Manager].
 */
data class ConsumptionAverage(val liters: Double = 0.0, val km: Double = 0.0, val sinceMs: Long = 0L) {
    fun add(dLiters: Double, dKm: Double): ConsumptionAverage =
        if (dLiters < 0.0 || dKm < 0.0 || dLiters.isNaN() || dKm.isNaN()) this else copy(liters = liters + dLiters, km = km + dKm)

    /** Null until there is enough road for the number to mean something. */
    val kmPerLiter: Float?
        get() = if (km >= MIN_KM && liters >= MIN_LITERS) (km / liters).toFloat().coerceIn(1f, 40f) else null

    companion object {
        const val MIN_KM = 0.5
        const val MIN_LITERS = 0.02
    }
}
