package com.centralis.launcher

import com.centralis.launcher.core.obd.DtcCategory
import com.centralis.launcher.core.obd.DtcDatabase
import com.centralis.launcher.core.obd.HealthSeverity
import com.centralis.launcher.core.obd.Obd2ProtocolParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Obd2ParserTest {

    @Test
    fun `parses Mode 01 core and extended Honda Fit PIDs`() {
        assertEquals(1726, Obd2ProtocolParser.parseRpm("41 0C 1A F8\r>"))
        assertEquals(80, Obd2ProtocolParser.parseSpeedKmh("41 0D 50\r>"))
        assertEquals(90, Obd2ProtocolParser.parseCoolantTempC("41 05 82\r>"))
        assertEquals(50, Obd2ProtocolParser.parseEngineLoadPercent("41 04 80\r>"))
        assertEquals(20, Obd2ProtocolParser.parseThrottlePercent("41 11 33\r>"))
        assertEquals(48, Obd2ProtocolParser.parseMapKpa("41 0B 30\r>"))
        assertEquals(32, Obd2ProtocolParser.parseIntakeAirTempC("41 0F 48\r>"))
        assertEquals(12.5f, Obd2ProtocolParser.parseMafGramsPerSec("41 10 04 E2\r>")!!, 0.01f)
        assertEquals(14.1f, Obd2ProtocolParser.parseEcuVoltage("41 42 37 14\r>")!!, 0.01f)
        assertEquals(13.8f, Obd2ProtocolParser.parseBatteryVoltage("13.8V\r>")!!, 0.01f)
        assertEquals(27.45f, Obd2ProtocolParser.parseEthanolPercent0152("41 52 46\r>")!!, 0.2f)
        assertEquals(615.0f, Obd2ProtocolParser.parseCatalystTempB1S1C("41 3C 19 96\r>")!!, 0.1f)
        assertEquals("OBDBr-2 (Brasil)", Obd2ProtocolParser.parseObdStandard011C("41 1C 1D\r>"))
    }

    @Test
    fun `parses Fuel System Status 0103 including DFCO`() {
        val closed = Obd2ProtocolParser.parseFuelSystemStatus0103("41 03 02 00\r>")
        assertNotNull(closed)
        assertFalse(closed!!.isDecelFuelCut)
        assertFalse(closed.hasSystemFault)

        val dfco = Obd2ProtocolParser.parseFuelSystemStatus0103("41 03 04 00\r>")
        assertNotNull(dfco)
        assertTrue(dfco!!.isDecelFuelCut)
    }

    @Test
    fun `parses supported PID bitmask 0100 and readiness 0101`() {
        // Bitmask BE 3F A8 13 -> PIDs 01,03,04,05,06,07, 0B,0C,0D,0E,0F,10,11, 13,15, 1C, 1F, 20
        val pids = Obd2ProtocolParser.parseSupportedPids("41 00 BE 3F A8 13\r>", 0x00)
        assertTrue(pids.contains(0x0C)) // RPM
        assertTrue(pids.contains(0x0D)) // Speed
        assertTrue(pids.contains(0x0B)) // MAP
        assertTrue(pids.contains(0x20)) // Next PID block supported

        val readiness = Obd2ProtocolParser.parseMonitorStatus0101("41 01 82 07 65 00\r>")
        assertNotNull(readiness)
        assertTrue(readiness!!.milOn)
        assertEquals(2, readiness.confirmedDtcCount)
        assertTrue(readiness.monitors.any { it.name.contains("Catalisador") && it.supported && it.complete })
    }

    @Test
    fun `parses multi-frame ISO-TP VIN 0902 and Mode 03 07 0A DTCs`() {
        val rawVin = "014\r0: 49 02 01 31 48 47\r1: 42 48 34 31 4A 58 4D\r2: 4E 31 30 39 31 38 36\r>"
        assertEquals("1HGBH41JXMN109186", Obd2ProtocolParser.parseVin0902(rawVin))

        val dtcs = Obd2ProtocolParser.parseDtcCodes("43 01 33 04 20 00 00\r>", "43", DtcCategory.CONFIRMED)
        assertEquals(2, dtcs.size)
        assertEquals("P0133", dtcs[0].code)
        assertEquals("P0420", dtcs[1].code)

        val hondaVtec = DtcDatabase.resolve("P2646", DtcCategory.CONFIRMED)
        assertEquals(HealthSeverity.CRITICAL, hondaVtec.severity)
        assertTrue(hondaVtec.description.contains("VTEC"))
    }

    @Test
    fun `returns null on NO DATA or error`() {
        assertNull(Obd2ProtocolParser.parseRpm("NO DATA\r>"))
        assertNull(Obd2ProtocolParser.parseSpeedKmh("UNABLE TO CONNECT\r>"))
    }

    @Test
    fun `parses wideband lambda 0124 and 0134`() {
        // 41 24 80 00 40 00 -> lambda = (32768*2)/65536 = 1.0, voltage = (16384*8)/65536 = 2.0V
        val wb24 = Obd2ProtocolParser.parseO2WidebandLambda0124("41 24 80 00 40 00\r>")
        assertNotNull(wb24)
        assertEquals(1.0f, wb24!!.first, 0.01f)
        assertEquals(2.0f, wb24.second, 0.01f)

        // 41 34 80 00 80 00 -> lambda = 1.0, current = 0.0 mA
        val wb34 = Obd2ProtocolParser.parseO2WidebandLambda0134("41 34 80 00 80 00\r>")
        assertNotNull(wb34)
        assertEquals(1.0f, wb34!!.first, 0.01f)
        assertEquals(0.0f, wb34.second, 0.01f)
    }

    @Test
    fun `estimates 2013 Honda Fit 1_4 LX manual gear`() {
        assertEquals("--", Obd2ProtocolParser.estimateHondaFitGear(0, 0))
        assertEquals("N", Obd2ProtocolParser.estimateHondaFitGear(780, 0))
        assertEquals("1ª", Obd2ProtocolParser.estimateHondaFitGear(2500, 18))
        assertEquals("2ª", Obd2ProtocolParser.estimateHondaFitGear(3000, 40))
        assertEquals("3ª", Obd2ProtocolParser.estimateHondaFitGear(2500, 50))
        assertEquals("4ª", Obd2ProtocolParser.estimateHondaFitGear(2500, 65))
        assertEquals("5ª", Obd2ProtocolParser.estimateHondaFitGear(3250, 100))
    }
}
