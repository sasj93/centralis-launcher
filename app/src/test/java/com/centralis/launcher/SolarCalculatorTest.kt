package com.centralis.launcher

import com.centralis.launcher.core.clock.SolarCalculator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class SolarCalculatorTest {

    @Test
    fun `computes daylight true at noon and false at midnight in Brasilia`() {
        val tz = TimeZone.getTimeZone("America/Sao_Paulo")
        val noonCal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.NOVEMBER, 27, 12, 0, 0)
        }
        val midnightCal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.NOVEMBER, 27, 23, 30, 0)
        }

        val noonSolar = SolarCalculator.computeSolarWindow(-15.7939, -47.8828, noonCal.timeInMillis, tz)
        val nightSolar = SolarCalculator.computeSolarWindow(-15.7939, -47.8828, midnightCal.timeInMillis, tz)

        assertTrue("Expected sunrise before 06:30 in Brasilia", noonSolar.sunriseMinuteOfDay in 280..400)
        assertTrue("Expected sunset between 17:00 and 18:30 in Brasilia", noonSolar.sunsetMinuteOfDay in 1020..1110)
        assertTrue(noonSolar.isDaylight)
        assertFalse(nightSolar.isDaylight)
    }

    @Test
    fun `computes seasonal variation in Sao Paulo`() {
        val tz = TimeZone.getTimeZone("America/Sao_Paulo")
        val summer = Calendar.getInstance(tz).apply { set(2026, Calendar.DECEMBER, 21, 12, 0, 0) }
        val winter = Calendar.getInstance(tz).apply { set(2026, Calendar.JUNE, 21, 12, 0, 0) }

        val summerWindow = SolarCalculator.computeSolarWindow(-23.5505, -46.6333, summer.timeInMillis, tz)
        val winterWindow = SolarCalculator.computeSolarWindow(-23.5505, -46.6333, winter.timeInMillis, tz)

        assertTrue(
            "Summer sunrise should be earlier than winter sunrise in SP",
            summerWindow.sunriseMinuteOfDay < winterWindow.sunriseMinuteOfDay
        )
        assertTrue(
            "Summer sunset should be later than winter sunset in SP",
            summerWindow.sunsetMinuteOfDay > winterWindow.sunsetMinuteOfDay
        )
    }
}
