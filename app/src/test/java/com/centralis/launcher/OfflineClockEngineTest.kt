package com.centralis.launcher

import com.centralis.launcher.core.clock.NmeaUtcParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class OfflineClockEngineTest {

    @Test
    fun `parses valid GPRMC atomic UTC timestamp and date`() {
        // 27 Nov 2026 10:05:16 UTC
        val sentence = "\$GPRMC,100516.00,A,0343.914,S,03831.602,W,012.3,084.4,271126,,,A*6B"
        val utcMs = NmeaUtcParser.parseNmeaToUtcMillis(sentence)
        assertNotNull(utcMs)

        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMs!! }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.NOVEMBER, cal.get(Calendar.MONTH))
        assertEquals(27, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(10, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(5, cal.get(Calendar.MINUTE))
        assertEquals(16, cal.get(Calendar.SECOND))
    }

    @Test
    fun `rejects void GPRMC fix`() {
        val voidSentence = "\$GNRMC,100516.00,V,,,,,,,271126,,,N*7A"
        assertNull(NmeaUtcParser.parseNmeaToUtcMillis(voidSentence))
    }

    @Test
    fun `parses GPZDA sentence accurately`() {
        val zda = "\$GPZDA,214230.00,15,07,2026,-03,00*42"
        val utcMs = NmeaUtcParser.parseNmeaToUtcMillis(zda)
        assertNotNull(utcMs)

        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMs!! }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.JULY, cal.get(Calendar.MONTH))
        assertEquals(15, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(21, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(42, cal.get(Calendar.MINUTE))
        assertEquals(30, cal.get(Calendar.SECOND))
    }
}
