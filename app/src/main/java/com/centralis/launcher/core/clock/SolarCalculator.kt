package com.centralis.launcher.core.clock

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/**
 * Pure-offline NOAA astronomical sunrise/sunset calculator for automatic
 * Day / Night cockpit theme switching without requiring internet access.
 */
object SolarCalculator {

    data class SolarWindow(
        val sunriseMinuteOfDay: Int,
        val sunsetMinuteOfDay: Int,
        val isDaylight: Boolean
    )

    fun computeSolarWindow(
        latitude: Double,
        longitude: Double,
        epochMillis: Long,
        timeZone: TimeZone
    ): SolarWindow {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = epochMillis }
        val dayOfYear = cal.get(Calendar.DAY_OF_YEAR)
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val tzOffsetHours = timeZone.getOffset(epochMillis) / 3_600_000.0

        val sunrise = calcEventMinutes(
            dayOfYear = dayOfYear,
            latDeg = latitude,
            lonDeg = longitude,
            tzOffsetHours = tzOffsetHours,
            isSunrise = true
        )
        val sunset = calcEventMinutes(
            dayOfYear = dayOfYear,
            latDeg = latitude,
            lonDeg = longitude,
            tzOffsetHours = tzOffsetHours,
            isSunrise = false
        )

        val isDay = if (sunrise <= sunset) {
            minuteOfDay in sunrise until sunset
        } else {
            minuteOfDay >= sunrise || minuteOfDay < sunset
        }

        return SolarWindow(
            sunriseMinuteOfDay = sunrise,
            sunsetMinuteOfDay = sunset,
            isDaylight = isDay
        )
    }

    private fun calcEventMinutes(
        dayOfYear: Int,
        latDeg: Double,
        lonDeg: Double,
        tzOffsetHours: Double,
        isSunrise: Boolean
    ): Int {
        // NOAA Solar Equations approximation
        val zenithRad = Math.toRadians(90.833)
        val lngHour = lonDeg / 15.0
        val t = dayOfYear + ((if (isSunrise) 6.0 else 18.0) - lngHour) / 24.0

        val m = (0.9856 * t) - 3.289
        var l = m + (1.916 * sin(Math.toRadians(m))) + (0.020 * sin(Math.toRadians(2 * m))) + 282.634
        l = normalizeDegrees(l)

        var ra = Math.toDegrees(kotlin.math.atan(0.91764 * tan(Math.toRadians(l))))
        ra = normalizeDegrees(ra)

        val lQuadrant = floor(l / 90.0) * 90.0
        val raQuadrant = floor(ra / 90.0) * 90.0
        ra = (ra + (lQuadrant - raQuadrant)) / 15.0

        val sinDec = 0.39782 * sin(Math.toRadians(l))
        val cosDec = cos(kotlin.math.asin(sinDec))

        val cosH = (cos(zenithRad) - (sinDec * sin(Math.toRadians(latDeg)))) /
            (cosDec * cos(Math.toRadians(latDeg)))

        if (cosH > 1.0) return 12 * 60 // polar night fallback
        if (cosH < -1.0) return if (isSunrise) 0 else 23 * 60 + 59 // polar day fallback

        val hDeg = if (isSunrise) {
            360.0 - Math.toDegrees(acos(cosH))
        } else {
            Math.toDegrees(acos(cosH))
        }
        val h = hDeg / 15.0

        val localMeanTime = h + ra - (0.06571 * t) - 6.622
        var utcHours = localMeanTime - lngHour
        utcHours = ((utcHours % 24.0) + 24.0) % 24.0
        val localHours = ((utcHours + tzOffsetHours) % 24.0 + 24.0) % 24.0

        return (localHours * 60.0).toInt().coerceIn(0, 1439)
    }

    private fun normalizeDegrees(deg: Double): Double {
        var r = deg % 360.0
        if (r < 0.0) r += 360.0
        return r
    }
}
