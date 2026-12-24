package com.centralis.launcher.core.radio

import com.centralis.launcher.core.OwnerDefaults
import kotlin.math.abs
import kotlin.math.roundToInt

enum class StationCategory(val label: String) {
    MUSIC("Música"),
    NEWS("Notícias"),
    RELIGIOUS("Religiosas"),
    PUBLIC("Públicas")
}

data class DirectoryStation(
    /** MHz for FM, kHz for AM. */
    val frequency: Float,
    val name: String,
    val category: StationCategory,
    val isAm: Boolean = false,
    /** City of the station, shown after the frequency; blank for none. */
    val locality: String = ""
) {
    val id: String get() = if (isAm) "am_${frequency.roundToInt()}" else "fm_${(frequency * 10).roundToInt()}"
    val frequencyLabel: String
        get() = if (isAm) "${frequency.roundToInt()} kHz" else String.format(java.util.Locale.US, "%.1f", frequency)
}

/**
 * Station directory built from [OwnerDefaults]. Names learned live from RDS override these at
 * runtime (see [CarRadioEngine]).
 */
object RadioDirectory {
    val fm: List<DirectoryStation> =
        OwnerDefaults.fmStations.map { (f, n) -> DirectoryStation(f, n, StationCategory.MUSIC) }

    val am: List<DirectoryStation> =
        OwnerDefaults.amStations.map { (k, n) -> DirectoryStation(k, n, StationCategory.MUSIC, isAm = true) }

    /** Factory FM1 bank. */
    val defaultFm1: List<Float> = OwnerDefaults.presetsFm1

    /** Factory FM2 bank. */
    val defaultFm2: List<Float> = OwnerDefaults.presetsFm2

    fun find(isAm: Boolean, frequency: Float): DirectoryStation? {
        val list = if (isAm) am else fm
        val tol = if (isAm) 2.5f else 0.05f
        return list.firstOrNull { abs(it.frequency - frequency) < tol }
    }

    fun nameFor(isAm: Boolean, frequency: Float): String? = find(isAm, frequency)?.name
}
