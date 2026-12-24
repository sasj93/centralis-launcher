package com.centralis.launcher

import com.centralis.launcher.core.obd.CylinderMisfire
import com.centralis.launcher.core.obd.ObdConnectionStatus
import com.centralis.launcher.core.obd.ObdState
import com.centralis.launcher.core.obd.Obd2ProtocolParser
import com.centralis.launcher.core.obd.VehicleHealthAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Mode06Test {
    @Test
    fun `parses multi-frame misfire records`() {
        // 46 A4 0B 24 0012 0000 FFFF A4 0C 24 0019 0000 FFFF  (ISO-TP, 19 bytes)
        val raw = "013\r0: 46 A4 0B 24 00 12\r1: 00 00 FF FF A4 0C 24\r2: 00 19 00 00 FF FF 00\r>"
        val tests = Obd2ProtocolParser.parseMode06(raw, 0xA4)
        assertEquals(2, tests.size)
        assertEquals(0x0B, tests[0].tid); assertEquals(18, tests[0].value)
        assertEquals(0x0C, tests[1].tid); assertEquals(25, tests[1].value)
    }

    @Test
    fun `parses supported MID bitmap`() {
        assertEquals(setOf(0xA1, 0xA2, 0xA3, 0xA4, 0xA5), Obd2ProtocolParser.parseMode06SupportedA0("46 A0 F8 00 00 00\r>"))
    }

    @Test
    fun `flags the single misfiring cylinder`() {
        val st = ObdState(
            status = ObdConnectionStatus.CONNECTED, rpm = 800, coolantTempC = 90, ecuVoltage = 14f,
            misfires = listOf(CylinderMisfire(1, 1, 0), CylinderMisfire(2, 0, 0), CylinderMisfire(3, 25, 18), CylinderMisfire(4, 0, 0))
        )
        val a = VehicleHealthAnalyzer.analyze(st).alerts
        assertTrue(a.any { it.id == "misfire_cyl_3" })
        val healthy = st.copy(misfires = listOf(CylinderMisfire(1, 1, 0), CylinderMisfire(2, 0, 0), CylinderMisfire(3, 2, 1), CylinderMisfire(4, 0, 0)))
        assertTrue(VehicleHealthAnalyzer.analyze(healthy).alerts.none { it.id.startsWith("misfire") })
    }
}
