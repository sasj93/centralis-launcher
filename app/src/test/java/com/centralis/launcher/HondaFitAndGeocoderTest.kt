package com.centralis.launcher

import com.centralis.launcher.core.maintenance.HondaFit2013Plan
import com.centralis.launcher.core.obd.ObdConnectionStatus
import com.centralis.launcher.core.obd.ObdState
import com.centralis.launcher.core.obd.Obd2ProtocolParser
import com.centralis.launcher.core.obd.VehicleHealthAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HondaFitAndGeocoderTest {






    @Test
    fun `gear estimate uses Fit 5MT ratios and detects clutch or neutral`() {
        val k = Obd2ProtocolParser.HONDA_FIT_KMH_PER_1000RPM
        assertEquals(7.37f, k[0], 0.1f)
        assertEquals(31.8f, k[4], 0.2f)
        assertEquals("5ª", Obd2ProtocolParser.estimateHondaFitGear(3000, 95))
        assertEquals("3ª", Obd2ProtocolParser.estimateHondaFitGear(2000, 40))
        // 50 km/h at 800 rpm matches no gear: clutch pressed / rolling in neutral.
        assertEquals("N", Obd2ProtocolParser.estimateHondaFitGear(800, 50))
    }

    @Test
    fun `honda ELD economy charging is not reported as alternator failure`() {
        val cruising = ObdState(status = ObdConnectionStatus.CONNECTED, rpm = 2200, speedKmh = 60, coolantTempC = 90, ecuVoltage = 12.7f)
        val report = VehicleHealthAnalyzer.analyze(cruising)
        assertFalse(report.alerts.any { it.id == "alt_low" })
        assertTrue(report.subsystems.any { it.summary.contains("ELD") })

        val dead = cruising.copy(ecuVoltage = 11.9f)
        assertTrue(VehicleHealthAnalyzer.analyze(dead).alerts.any { it.id == "alt_low" })
    }

    @Test
    fun `stuck open thermostat and warm idle checks`() {
        val cold = ObdState(status = ObdConnectionStatus.CONNECTED, rpm = 2300, speedKmh = 70, coolantTempC = 68, runTimeSeconds = 1500, ecuVoltage = 14f)
        assertTrue(VehicleHealthAnalyzer.analyze(cold).alerts.any { it.id == "thermostat_open" })

        val idle = ObdState(status = ObdConnectionStatus.CONNECTED, rpm = 1200, speedKmh = 0, coolantTempC = 90, throttlePercent = 0, ecuVoltage = 14f)
        assertTrue(VehicleHealthAnalyzer.analyze(idle).alerts.any { it.id == "idle_high" })
        val normal = idle.copy(rpm = 720, mapKpa = 32)
        assertTrue(VehicleHealthAnalyzer.analyze(normal).alerts.none { it.subsystem == "Marcha Lenta" || it.id == "idle_map_high" })
    }

    @Test
    fun `maintenance plan starts unknown and counts km or months`() {
        val plan = HondaFit2013Plan.items()
        assertTrue(plan.all { !it.isKnown })
        val oil = plan.first { it.id == "oil" }
        assertEquals(10_000, oil.intervalKm)
        assertEquals(12, oil.intervalMonths)
        assertTrue(oil.remainingKm(50_000.0).isNaN())

        val now = 1_800_000_000_000L
        val done = oil.copy(lastServiceKm = 40_000.0, lastServiceAtMs = now - 400L * 86_400_000L)
        assertEquals(5_000.0, done.remainingKm(45_000.0), 0.01)
        // 400 days > 12 months: overdue by time even with km left.
        assertTrue(done.remainingDays(now)!! < 0)
        assertTrue(done.progressFraction(45_000.0, now) >= 1f)
    }
}
