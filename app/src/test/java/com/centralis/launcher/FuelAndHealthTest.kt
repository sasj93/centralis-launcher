package com.centralis.launcher

import com.centralis.launcher.core.obd.DtcCategory
import com.centralis.launcher.core.obd.DtcDatabase
import com.centralis.launcher.core.obd.FuelConsumptionCalculator
import com.centralis.launcher.core.obd.HealthSeverity
import com.centralis.launcher.core.obd.HealthStatus
import com.centralis.launcher.core.obd.ObdConnectionStatus
import com.centralis.launcher.core.obd.ObdState
import com.centralis.launcher.core.obd.VehicleHealthAnalyzer
import com.centralis.launcher.core.prefs.FuelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FuelAndHealthTest {

    @Test
    fun `computes MAF gasoline vs ethanol fuel flow accurately`() {
        val gasLph = FuelConsumptionCalculator.mafToLitersPerHour(10f, FuelType.GASOLINE)
        val ethLph = FuelConsumptionCalculator.mafToLitersPerHour(10f, FuelType.ETHANOL)
        // Brazilian gasolina C (E30, AFR 12.85, 759 g/L): 10 g/s of air -> 3.69 L/h.
        // (Pure gasoline 14.7 would give 3.29 L/h: 12% too optimistic.)
        assertEquals(3.69f, gasLph, 0.03f)
        // Etanol hidratado (AFR 8.39, 809 g/L) burns ~44% more volume than E30.
        assertEquals(5.30f, ethLph, 0.03f)
        assertTrue(ethLph > gasLph * 1.4f)
    }

    @Test
    fun `flex blend and lambda drive the fuel estimate`() {
        val (afr0, d0) = FuelConsumptionCalculator.brazilianBlend(0.0)
        val (afr1, d1) = FuelConsumptionCalculator.brazilianBlend(1.0)
        val (afrHalf, _) = FuelConsumptionCalculator.brazilianBlend(0.5)
        assertEquals(12.85f, afr0, 0.01f); assertEquals(759f, d0, 0.5f)
        assertEquals(8.39f, afr1, 0.01f); assertEquals(809f, d1, 0.5f)
        assertTrue(afrHalf in 10.3f..10.8f)

        fun lph(lambda: Float?, trims: Float = 0f) = FuelConsumptionCalculator.computeInstantFuelRateLph(
            ecuFuelRateLph = null, mafGramsPerSec = 10f, mapKpa = null, rpm = 3000, intakeAirTempC = 30,
            engineDisplacementL = 1.339f, fuelType = FuelType.GASOLINE, stftPercent = trims, lambda = lambda
        ).first
        // Trims are the ECU's own correction: they must not change the estimate any more.
        assertEquals(lph(null), lph(null, trims = 8f), 0.001f)
        // Enrichment (commanded lambda 0.85) burns 1/0.85 more fuel for the same air.
        assertEquals(lph(1f) / 0.85f, lph(0.85f), 0.01f)
        // Real car at idle (log 28/11): MAF 1.5 g/s on E30 -> ~0.55 L/h.
        val idle = FuelConsumptionCalculator.computeInstantFuelRateLph(
            null, 1.5f, 34, 777, 51, 1.339f, FuelType.GASOLINE, lambda = 1.0f
        ).first
        assertEquals(0.55f, idle, 0.03f)
    }

    @Test
    fun `computes Speed-Density MAP consumption for Honda Fit 1_4 without MAF and honors DFCO`() {
        val (mapLph, method) = FuelConsumptionCalculator.computeInstantFuelRateLph(
            ecuFuelRateLph = null,
            mafGramsPerSec = null,
            mapKpa = 55,
            rpm = 2400,
            intakeAirTempC = 32,
            engineDisplacementL = 1.339f,
            fuelType = FuelType.GASOLINE
        )
        assertTrue("Expected positive fuel flow from MAP Speed-Density, got $mapLph", mapLph in 1.5f..12.0f)
        assertTrue(method.contains("MAP"))

        val (dfcoLph, dfcoMethod) = FuelConsumptionCalculator.computeInstantFuelRateLph(
            ecuFuelRateLph = null,
            mafGramsPerSec = 6.0f,
            mapKpa = 22,
            rpm = 2200,
            intakeAirTempC = 30,
            engineDisplacementL = 1.339f,
            fuelType = FuelType.GASOLINE,
            isDecelFuelCut = true,
            throttlePercent = 1
        )
        assertEquals(0f, dfcoLph, 0.001f)
        assertTrue(dfcoMethod.contains("DFCO"))
    }

    @Test
    fun `computes autonomy for 47L Honda Fit tank`() {
        val range = FuelConsumptionCalculator.computeRangeKm(
            fuelLevelPercent = 50f,
            tankCapacityLiters = 47f,
            avgKmPerLiter = 13.0f,
            instantKmPerLiter = 14.0f
        )
        // 23.5 L * 13 km/L = 305.5 -> 306 km
        assertEquals(306, range)
    }

    @Test
    fun `VehicleHealthAnalyzer detects critical overheating, alternator fault, and healthy baseline`() {
        val healthy = ObdState(
            status = ObdConnectionStatus.CONNECTED,
            rpm = 2100,
            coolantTempC = 90,
            batteryVoltage = 14.1f,
            ecuVoltage = 14.1f,
            stftB1Percent = 1.2f,
            ltftB1Percent = 2.0f,
            catalystTempC = 610f,
            fuelLevelPercent = 70f
        )
        val healthyReport = VehicleHealthAnalyzer.analyze(healthy)
        assertEquals(100, healthyReport.overallScore)
        assertEquals(HealthStatus.EXCELLENT, healthyReport.overallStatus)
        assertTrue(healthyReport.alerts.isEmpty())

        val critical = healthy.copy(
            coolantTempC = 115,
            ecuVoltage = 12.1f,
            catalystTempC = 945f,
            milOn = true,
            confirmedDtcs = listOf(DtcDatabase.resolve("P0301", DtcCategory.CONFIRMED))
        )
        val critReport = VehicleHealthAnalyzer.analyze(critical)
        assertEquals(HealthStatus.CRITICAL, critReport.overallStatus)
        assertTrue(critReport.overallScore < 40)
        assertTrue(critReport.alerts.any { it.severity == HealthSeverity.CRITICAL && it.subsystem == "Arrefecimento" })
        assertTrue(critReport.alerts.any { it.id == "alt_low" })
        assertTrue(critReport.alerts.any { it.id == "cat_overheat" })
    }
}
