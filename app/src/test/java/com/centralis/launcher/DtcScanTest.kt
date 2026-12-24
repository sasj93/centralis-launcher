package com.centralis.launcher

import com.centralis.launcher.core.obd.DtcCategory
import com.centralis.launcher.core.obd.Obd2ProtocolParser
import com.centralis.launcher.core.obd.Obd2ProtocolParser.DtcReadOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DTC path on CAN (Honda Fit GE 2013, ISO 15765-4 29/500, headers off) with realistic ELM327 answers.
 */
class DtcScanTest {

    private fun codes(raw: String, mode: String = "43") =
        Obd2ProtocolParser.readDtcResponse(raw, mode, DtcCategory.CONFIRMED).codes.map { it.code }

    private fun outcome(raw: String, mode: String = "43") =
        Obd2ProtocolParser.readDtcResponse(raw, mode, DtcCategory.CONFIRMED).outcome

    @Test
    fun `real car answers with no faults`() {
        assertEquals(DtcReadOutcome.NONE, outcome("4300\r\r>"))
        assertEquals(DtcReadOutcome.NONE, outcome("47 00\r\r>", "47"))
        assertEquals(DtcReadOutcome.NONE, outcome("SEARCHING...\r43 00\r\r>"))
        assertTrue(codes("4300\r\r>").isEmpty())
    }

    @Test
    fun `mode 0A NO DATA is not an error`() {
        val r = Obd2ProtocolParser.readDtcResponse("NO DATA\r\r>", "4A", DtcCategory.PERMANENT)
        assertEquals(DtcReadOutcome.NO_DATA, r.outcome)
        assertTrue(r.codes.isEmpty())
        assertEquals(DtcReadOutcome.NO_DATA, outcome("SEARCHING...\rNO DATA\r>", "4A"))
        // Negative response "service not supported"
        assertEquals(DtcReadOutcome.NO_DATA, outcome("7F 0A 11\r>", "4A"))
    }

    @Test
    fun `transport errors are reported as errors not as zero faults`() {
        listOf("", ">", "?\r>", "CAN ERROR\r>", "BUFFER FULL\r>", "STOPPED\r>", "UNABLE TO CONNECT\r>",
            "SEARCHING...\rBUS ERROR\r>", "41 0C 1A F8\r>").forEach { raw ->
            assertEquals("raw=$raw", DtcReadOutcome.ERROR, outcome(raw))
        }
    }

    @Test
    fun `single frame with count byte`() {
        assertEquals(listOf("P0133"), codes("43 01 01 33\r\r>"))
        assertEquals(listOf("P0133"), codes("\u000043 01 01 33\t\r>")) // stray NUL/tab from BLE clone
        assertEquals(listOf("P0133", "P0420"), codes("43 02 01 33 04 20\r>"))
        assertEquals(listOf("P0133", "P0420", "P0171"), codes("430301330420 0171\r>")) // no spaces / mixed
        val r = Obd2ProtocolParser.readDtcResponse("43 02 01 33 04 20\r>", "43", DtcCategory.CONFIRMED)
        assertEquals(2, r.reportedCount)
    }

    @Test
    fun `missing count byte and K-line style padding`() {
        assertEquals(listOf("P0133", "P0420", "P0171"), codes("43 01 33 04 20 01 71\r>"))
        assertEquals(listOf("P0133", "P0420"), codes("43 01 33 04 20 00 00\r>"))
        assertEquals(listOf("P0133"), codes("4301330000 0000\r>"))
    }

    @Test
    fun `multi-frame ISO-TP with 4 and 5 codes and padded last frame`() {
        // 43 04 + 4 pairs = 10 bytes ("00A"); the consecutive frame is padded to 7 bytes.
        val four = "00A\r0: 43 04 01 33 04 20\r1: 01 71 03 01 00 00 00\r\r>"
        assertEquals(listOf("P0133", "P0420", "P0171", "P0301"), codes(four))
        // Padding with AA must not become a fake DTC thanks to the length line.
        val fourAa = "00A\r0:430401330420\r1:01710301AAAAAA\r\r>"
        assertEquals(listOf("P0133", "P0420", "P0171", "P0301"), codes(fourAa))
        // 6 codes = 14 bytes ("00E"): three frames, last one padded.
        val six = "00E\r0: 43 06 01 33 04 20\r1: 01 71 03 01 03 02 26\r2: 46 00 00 00 00 00 00\r>"
        assertEquals(listOf("P0133", "P0420", "P0171", "P0301", "P0302", "P2646"), codes(six))
    }

    @Test
    fun `multi-frame 5 codes exact`() {
        // 43 05 + 5 pairs = 12 bytes = 0x00C: FF 6 bytes + CF 6 bytes.
        val five = "00C\r0: 43 05 01 33 04 20\r1: 01 71 03 01 26 46\r>"
        assertEquals(listOf("P0133", "P0420", "P0171", "P0301", "P2646"), codes(five))
    }

    @Test
    fun `multi-frame without length line trusts the count byte`() {
        val raw = "0: 43 04 01 33 04 20\r1: 01 71 03 01 55 55 55\r>"
        assertEquals(listOf("P0133", "P0420", "P0171", "P0301"), codes(raw))
    }

    @Test
    fun `echo line and second ECU answer are not read as DTCs`() {
        assertEquals(listOf("P0133"), codes("03\r43 01 01 33\r\r>"))
        assertEquals(listOf("P0133"), codes("43 01 01 33\r43 00\r\r>"))
    }

    @Test
    fun `decodes P C B U from the two high bits`() {
        assertEquals(listOf("C0123"), codes("43 01 41 23\r>"))
        assertEquals(listOf("B0100"), codes("43 01 81 00\r>"))
        assertEquals(listOf("U0100"), codes("43 01 C1 00\r>"))
        assertEquals(listOf("U1001"), codes("43 01 D0 01\r>"))
        assertEquals(listOf("P3123"), codes("43 01 31 23\r>"))
        assertEquals(listOf("P2646"), codes("43 01 26 46\r>"))
        assertEquals(listOf("P1457"), codes("43 01 14 57\r>"))
    }

    @Test
    fun `duplicates inside one mode are collapsed`() {
        assertEquals(listOf("P0133"), codes("43 02 01 33 01 33\r>"))
    }

    @Test
    fun `pending and permanent categories are kept`() {
        val p = Obd2ProtocolParser.readDtcResponse("47 01 01 71\r>", "47", DtcCategory.PENDING)
        assertEquals(DtcCategory.PENDING, p.codes.single().category)
        val a = Obd2ProtocolParser.readDtcResponse("4A 01 04 20\r>", "4A", DtcCategory.PERMANENT)
        assertEquals("P0420", a.codes.single().code)
        assertEquals(DtcCategory.PERMANENT, a.codes.single().category)
        // A 43 answer is never accepted as a 47 answer
        assertEquals(DtcReadOutcome.ERROR, outcome("43 01 01 33\r>", "47"))
    }

    @Test
    fun `freeze frame 0202 and data PIDs`() {
        assertNull(Obd2ProtocolParser.parseFreezeFrameDtc0202("4202000000\r>")) // real car: none stored
        assertEquals("P0133", Obd2ProtocolParser.parseFreezeFrameDtc0202("42 02 00 01 33\r>"))
        assertEquals(667, Obd2ProtocolParser.parseFreezeFrameRpm("42 0C 00 0A 6C\r>"))
        assertEquals(83, Obd2ProtocolParser.parseFreezeFrameCoolant("42 05 00 7B\r>"))
        assertEquals(54, Obd2ProtocolParser.parseFreezeFrameSpeed("42 0D 00 36\r>"))
        assertEquals(61, Obd2ProtocolParser.parseFreezeFrameLoad("42 04 00 9C\r>"))
        assertNull(Obd2ProtocolParser.parseFreezeFrameRpm("NO DATA\r>"))
    }

    @Test
    fun `readiness of the real Honda Fit 0101 = 00 05 61 00`() {
        val r = Obd2ProtocolParser.parseMonitorStatus0101("410100056100\r>")!!
        assertFalse(r.milOn)
        assertEquals(0, r.confirmedDtcCount)
        assertTrue(r.isSparkIgnition)
        val m = r.monitors.associateBy { it.name }
        assertTrue(m.getValue("Falha Ignição (Misfire)").supported)
        assertFalse(m.getValue("Sistema Combustível").supported)
        assertTrue(m.getValue("Componentes Gerais").supported)
        assertTrue(m.getValue("Catalisador").let { it.supported && it.complete })
        assertFalse(m.getValue("Sistema EVAP").supported)
        assertTrue(m.getValue("Sonda Lambda (O2)").let { it.supported && it.complete })
        assertTrue(m.getValue("Aquecedor Sonda O2").let { it.supported && it.complete })
        assertFalse(m.getValue("Sistema EGR / VVT").supported)
        assertFalse(m.getValue("Ar Secundário").supported)

        // Right after a mode 04: catalyst/O2/heater not complete yet; MIL on with 2 codes.
        val after = Obd2ProtocolParser.parseMonitorStatus0101("41 01 82 05 61 61\r>")!!
        assertTrue(after.milOn)
        assertEquals(2, after.confirmedDtcCount)
        assertFalse(after.monitors.first { it.name == "Catalisador" }.complete)
        assertFalse(after.monitors.first { it.name == "Sonda Lambda (O2)" }.complete)
    }

    @Test
    fun `distance with MIL and since clear`() {
        assertEquals(0, Obd2ProtocolParser.parseDistanceWithMilKm("41210000\r>"))
        assertEquals(3670, Obd2ProtocolParser.parseDistanceSinceClearKm("41310E56\r>"))
        assertNull(Obd2ProtocolParser.parseDistanceSinceClearKm("NO DATA\r>"))
    }

    @Test
    fun `vin multi-frame`() {
        val raw = "014\r0: 49 02 01 31 48 47\r1: 42 48 34 31 4A 58 4D\r2: 4E 31 30 39 31 38 36\r\r>"
        assertEquals("1HGBH41JXMN109186", Obd2ProtocolParser.parseVin0902(raw))
    }

    @Test
    fun `split messages truncates ISO-TP padding`() {
        val msgs = Obd2ProtocolParser.splitMessages("00A\r0: 43 04 01 33 04 20\r1: 01 71 03 01 00 00 00\r>")
        assertEquals(1, msgs.size)
        assertEquals(10, msgs[0].payload.size)
        assertEquals(13, msgs[0].bytes.size)
    }

    @Test
    fun `raw answers captured from tools elm327_sim py`() {
        assertEquals(listOf("P0133", "P0420"), codes("430201330420\r\r>"))
        assertEquals(listOf("P0171"), codes("47010171\r\r>", "47"))
        assertEquals(DtcReadOutcome.NONE, outcome("4A00\r\r>", "4A"))
        assertEquals("P0133", Obd2ProtocolParser.parseFreezeFrameDtc0202("4202000133\r\r>"))
        assertEquals(2450, Obd2ProtocolParser.parseFreezeFrameRpm("420C002648\r\r>"))
        assertEquals(88, Obd2ProtocolParser.parseFreezeFrameCoolant("42050080\r\r>"))
        val r = Obd2ProtocolParser.parseMonitorStatus0101("410182076500\r\r>")!!
        assertTrue(r.milOn)
        assertEquals(2, r.confirmedDtcCount)
        assertEquals(37, Obd2ProtocolParser.parseDistanceWithMilKm("41210025\r\r>"))
    }
}
